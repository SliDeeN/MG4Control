package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Clic central du joystick sur un module de l'écran conducteur (issue #295). */
class ClusterPressTest {

    private fun def(type: ClusterModule, vararg slots: ClusterBlock?) =
        ClusterModuleDef("m", "M", type.key, layout = ClusterLayout(slots = slots.toList() + List(4 - slots.size) { null }))

    @Test
    fun `actions par defaut - vue au court, detail au long`() {
        val d = def(ClusterModule.TYRES)
        assertEquals(ClusterPressKind.VIEW, ClusterPress.of(d, long = false).kind)
        assertEquals(ClusterPressKind.DETAIL, ClusterPress.of(d, long = true).kind)
    }

    @Test
    fun `codage et decodage, raccourci et identifiant perso compris`() {
        for (p in listOf(ClusterPress(ClusterPressKind.NONE), ClusterPress(ClusterPressKind.RESET),
            ClusterPress(ClusterPressKind.SHORTCUT, "STEERING_HEAT_TOGGLE"), ClusterPress(ClusterPressKind.SHORTCUT, "CUSTOM", "ab:12")))
            assertEquals(p, ClusterPress.decode(p.encode(), ClusterPress.DEFAULT_SHORT))
        assertEquals(ClusterPress.DEFAULT_LONG, ClusterPress.decode(null, ClusterPress.DEFAULT_LONG))
        assertEquals(ClusterPress.DEFAULT_SHORT, ClusterPress.decode("n'importe quoi", ClusterPress.DEFAULT_SHORT))
        assertEquals(ClusterPress.DEFAULT_SHORT, ClusterPress.decode("shortcut:", ClusterPress.DEFAULT_SHORT))
        val d = def(ClusterModule.POWER).copy(pressLong = ClusterPress(ClusterPressKind.RESET).encode())
        assertEquals(ClusterPressKind.RESET, ClusterPress.of(d, long = true).kind)
    }

    private val B = TyrePressure.PressureUnit.BAR
    private val trajet = ClusterInfo.TRIP_KEYS.first()

    @Test
    fun `vue suivante sur la jauge - graphique, consommation, pneus`() {
        val g = def(ClusterModule.GRAPH)
        val g1 = ClusterModuleViews.nextFor(g, B, listOf(ClusterPressTargets.GAUGE)).def
        assertEquals(100, g1.graphKm)
        assertEquals(20, ClusterModuleViews.nextFor(g1, B, listOf(ClusterPressTargets.GAUGE)).def.graphKm)

        val c = ClusterModuleViews.nextFor(def(ClusterModule.CONSUMPTION), B, listOf(ClusterPressTargets.GAUGE)).def
        assertEquals(ConsumptionUnit.KWH_PER_100KM.key, c.unit)

        assertEquals(TyrePressure.PressureUnit.PSI, ClusterModuleViews.nextFor(def(ClusterModule.TYRES), B, listOf(ClusterPressTargets.GAUGE)).pression)
        assertEquals(TyrePressure.PressureUnit.BAR,
            ClusterModuleViews.nextFor(def(ClusterModule.TYRES), TyrePressure.PressureUnit.KPA, listOf(ClusterPressTargets.GAUGE)).pression)
    }

    @Test
    fun `vue suivante sur des cases - seules les cases visees changent de periode`() {
        val d = def(ClusterModule.POWER, ClusterBlock(info = trajet), ClusterBlock(info = "POWER_KW"), ClusterBlock(info = trajet, period = "boot"))
        // Toutes les cases de trajet (le comportement d'avant) : elles suivent la première.
        val v = ClusterModuleViews.nextFor(d, B, listOf("0", "2"))
        assertEquals(TripPeriod.BOOT, v.periode)
        assertEquals(listOf("boot", null, "boot"), v.def.layout!!.slots!!.take(3).map { it!!.period })
        // Une seule case : l'autre ne bouge pas.
        val seule = ClusterModuleViews.nextFor(d, B, listOf("2"))
        assertEquals(TripPeriod.CHARGE, seule.periode)
        assertEquals(listOf(null, null, "charge"), seule.def.layout!!.slots!!.take(3).map { it!!.period })
        // Retour à READY : null, comme avant l'option.
        assertNull(ClusterModuleViews.nextFor(seule.def, B, listOf("2")).def.layout!!.slots!![2]!!.period)
        // Rien de visé : rien ne change.
        val rien = ClusterModuleViews.nextFor(d, B, emptyList())
        assertEquals(d, rien.def); assertNull(rien.periode); assertNull(rien.pression)
    }

    @Test
    fun `jauge et cases a la fois`() {
        val d = def(ClusterModule.CONSUMPTION, ClusterBlock(info = trajet))
        val v = ClusterModuleViews.nextFor(d, B, listOf(ClusterPressTargets.GAUGE, "0"))
        assertEquals(ConsumptionUnit.KWH_PER_100KM.key, v.def.unit)
        assertEquals(TripPeriod.BOOT, v.periode)
        assertEquals("boot", v.def.layout!!.slots!![0]!!.period)
    }

    // ── Blocs visés (issue #295, refonte du 2026-12-04, maquette validée) ─────────

    @Test
    fun `blocs vises - codage, decodage, cles inconnues ecartees`() {
        val p = ClusterPress(ClusterPressKind.RESET, targets = listOf("2", "3"))
        assertEquals("reset/2,3", p.encode())
        assertEquals(p, ClusterPress.decode(p.encode(), ClusterPress.DEFAULT_LONG))
        assertEquals(emptyList<String>(), ClusterPress.decode("view/", ClusterPress.DEFAULT_SHORT).targets)
        assertEquals(listOf("g"), ClusterPress.decode("reset/9,x,g", ClusterPress.DEFAULT_LONG).targets)
        assertNull("sans liste : le choix par défaut", ClusterPress.decode("reset", ClusterPress.DEFAULT_LONG).targets)
        // Le raccourci n'a pas de blocs.
        val r = ClusterPress(ClusterPressKind.SHORTCUT, "CUSTOM", "ab:12")
        assertEquals(r, ClusterPress.decode(r.encode(), ClusterPress.DEFAULT_SHORT))
        assertNull(ClusterPress.store(ClusterPress.DEFAULT_SHORT, long = false))
        assertEquals("view/g", ClusterPress.store(ClusterPress(ClusterPressKind.VIEW, targets = listOf("g")), long = false))
    }

    @Test
    fun `blocs possibles selon l'action et le module`() {
        val d = def(ClusterModule.CONSUMPTION, ClusterBlock(info = trajet), ClusterBlock(info = "SOC"), null,
            ClusterBlock(info = RuleSignal.DRIVE_MINUTES.name))
        assertEquals(listOf("g", "0", "3"), ClusterPressTargets.eligible(d, ClusterPressKind.VIEW))
        assertEquals(listOf("g", "0", "3"), ClusterPressTargets.eligible(d, ClusterPressKind.RESET))
        assertEquals(emptyList<String>(), ClusterPressTargets.eligible(d, ClusterPressKind.DETAIL))
        val p = def(ClusterModule.POWER, ClusterBlock(info = trajet))
        assertEquals("la jauge de puissance n'a ni vue ni compteur", listOf("0"), ClusterPressTargets.eligible(p, ClusterPressKind.VIEW))
        assertEquals(listOf("0"), ClusterPressTargets.eligible(p, ClusterPressKind.RESET))
        assertEquals(listOf("g"), ClusterPressTargets.eligible(def(ClusterModule.TYRES), ClusterPressKind.VIEW))
        assertEquals(emptyList<String>(), ClusterPressTargets.eligible(def(ClusterModule.TYRES), ClusterPressKind.RESET))
    }

    @Test
    fun `sans choix, les blocs d'avant - modules deja regles inchanges`() {
        val c = def(ClusterModule.CONSUMPTION, ClusterBlock(info = trajet, period = "charge"))
        assertEquals("vue : l'unité seule, comme avant", listOf("g"), ClusterPressTargets.resolve(ClusterPress(ClusterPressKind.VIEW), c))
        assertEquals("remise à zéro : tout", listOf("g", "0"), ClusterPressTargets.resolve(ClusterPress(ClusterPressKind.RESET), c))
        val p = def(ClusterModule.POWER, ClusterBlock(info = trajet), ClusterBlock(info = trajet))
        assertEquals("puissance : ses cases de trajet", listOf("0", "1"), ClusterPressTargets.resolve(ClusterPress(ClusterPressKind.VIEW), p))
        // Choisis : seulement ceux qui sont possibles, dans l'ordre de l'écran.
        assertEquals(listOf("0"), ClusterPressTargets.resolve(ClusterPress(ClusterPressKind.RESET, targets = listOf("0", "3", "g")), p))
        assertEquals(emptyList<String>(), ClusterPressTargets.resolve(ClusterPress(ClusterPressKind.RESET, targets = emptyList()), c))
    }

    @Test
    fun `remise a zero par bloc - les autres blocs et les autres periodes gardent leur compte`() {
        val r = ClusterBlockResets()
        val avant = TripTotals(consumedKwh = 3.0, regenKwh = 0.5, km = 20.0, readyMs = 1_800_000L)
        r.set("m#0", TripPeriod.CHARGE, avant)
        val maintenant = TripTotals(consumedKwh = 4.0, regenKwh = 0.6, km = 26.0, readyMs = 2_400_000L)
        val reste = r.apply("m#0", TripPeriod.CHARGE, maintenant)
        assertEquals(6.0, reste.km, 1e-9)
        assertEquals(1.0, reste.consumedKwh, 1e-9)
        assertEquals(10.0, reste.minutes, 1e-9)
        assertEquals("autre bloc", maintenant, r.apply("m#1", TripPeriod.CHARGE, maintenant))
        assertEquals("période changée depuis", maintenant, r.apply("m#0", TripPeriod.BOOT, maintenant))
        r.dropPeriod(TripPeriod.CHARGE)
        assertEquals("la période est repartie d'elle-même", maintenant, r.apply("m#0", TripPeriod.CHARGE, maintenant))
        // Gardée et relue (préférences).
        r.set("m#g", TripPeriod.BOOT, avant)
        val copie = ClusterBlockResets.decode(r.encode())
        assertEquals(avant, copie.of("m#g", TripPeriod.BOOT))
        assertEquals(ClusterBlockResets.key("m", "g"), "m#g")
    }

    @Test
    fun `appui court au relachement, appui long une fois, doublon ignore`() {
        val c = ClusterCenterPress()
        assertNull(c.press(ClusterCenterPress.CENTER, down = true, longPress = false, nowMs = 0))
        assertEquals(false, c.press(ClusterCenterPress.CENTER, down = false, longPress = false, nowMs = 200))
        assertNull("même relâchement livré deux fois", c.press(ClusterCenterPress.CENTER, down = false, longPress = false, nowMs = 250))

        assertNull(c.press(ClusterCenterPress.CENTER, down = true, longPress = false, nowMs = 1000))
        assertEquals(true, c.press(ClusterCenterPress.CENTER, down = true, longPress = true, nowMs = 1800))
        assertNull("un appui long répété", c.press(ClusterCenterPress.CENTER, down = true, longPress = true, nowMs = 2300))
        assertNull("relâchement après un appui long", c.press(ClusterCenterPress.CENTER, down = false, longPress = false, nowMs = 2500))

        assertNull("autre touche", c.press(298, down = false, longPress = false, nowMs = 5000))
        assertTrue(ClusterCenterPress.handles(ClusterCenterPress.CENTER))
        assertFalse(ClusterCenterPress.handles(297))
    }

    @Test
    fun `remise a zero - un second appui dans les 3 s confirme`() {
        val r = ClusterResetConfirm()
        assertFalse(r.press("m", 0))
        assertTrue(r.press("m", 2_000))
        assertFalse("déjà faite : il faut réarmer", r.press("m", 2_500))
        assertFalse(r.press("m", 10_000))
        assertFalse("trop tard", r.press("m", 13_500))
        assertFalse(r.press("a", 20_000))
        assertFalse("autre module", r.press("b", 20_500))
    }
}
