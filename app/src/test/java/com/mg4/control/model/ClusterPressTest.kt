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
    fun `par defaut aucun appui ne fait rien`() {
        // 2026-12-04, sa demande : ni l'appui court ni l'appui long n'ont d'action tant qu'on n'en règle pas.
        for (m in ClusterModule.entries) {
            assertEquals(m.name, ClusterPressKind.NONE, ClusterPress.of(def(m), long = false).kind)
            assertEquals(m.name, ClusterPressKind.NONE, ClusterPress.of(def(m), long = true).kind)
        }
        val g = def(ClusterModule.GRAPH)
        assertEquals("vue réglée sur le graphique", ClusterPressKind.VIEW, ClusterPress.of(g.copy(pressShort = "view"), long = false).kind)
        assertEquals("vue réglée sur les pneus : plus rien", ClusterPressKind.NONE,
            ClusterPress.of(def(ClusterModule.TYRES).copy(pressShort = "view"), long = false).kind)
        // Détail et raccourci retirés : un réglage d'une beta précédente redevient le défaut.
        assertEquals(ClusterPressKind.NONE, ClusterPress.of(g.copy(pressLong = "shortcut:AA_CARPLAY"), long = true).kind)
        assertEquals(ClusterPressKind.NONE, ClusterPress.of(g.copy(pressShort = "detail"), long = false).kind)
        // Choisir « Vue suivante » s'enregistre, « Rien » non.
        assertEquals("view", ClusterPress.store(ClusterPress(ClusterPressKind.VIEW), long = false))
        assertNull(ClusterPress.store(ClusterPress(ClusterPressKind.NONE), long = false))
    }

    @Test
    fun `codage et decodage`() {
        for (p in listOf(ClusterPress(ClusterPressKind.NONE), ClusterPress(ClusterPressKind.RESET), ClusterPress(ClusterPressKind.VIEW)))
            assertEquals(p, ClusterPress.decode(p.encode(), ClusterPress.DEFAULT_SHORT))
        assertEquals(ClusterPress.DEFAULT_LONG, ClusterPress.decode(null, ClusterPress.DEFAULT_LONG))
        assertEquals(ClusterPress.DEFAULT_SHORT, ClusterPress.decode("n'importe quoi", ClusterPress.DEFAULT_SHORT))
        val d = def(ClusterModule.POWER).copy(pressLong = ClusterPress(ClusterPressKind.RESET).encode())
        assertEquals(ClusterPressKind.RESET, ClusterPress.of(d, long = true).kind)
    }

    private val trajet = ClusterInfo.TRIP_KEYS.first()

    @Test
    fun `vue suivante - la distance du graphique seule`() {
        val g = def(ClusterModule.GRAPH)
        val g1 = ClusterModuleViews.next(g)
        assertEquals(100, g1.graphKm)
        assertEquals(20, ClusterModuleViews.next(g1).graphKm)
        assertEquals(50, ClusterModuleViews.next(g1.copy(graphKm = 20)).graphKm)
        assertTrue(ClusterModuleViews.hasView(g))
        for (m in listOf(ClusterModule.TYRES, ClusterModule.CONSUMPTION, ClusterModule.POWER)) {
            val d = def(m, ClusterBlock(info = trajet))
            assertFalse(m.name, ClusterModuleViews.hasView(d))
            assertEquals(m.name, d, ClusterModuleViews.next(d))
        }
    }

    // ── Informations remises à zéro (issue #295, 2026-12-04) ──────────────────────

    @Test
    fun `informations visees - codage, decodage, cles inconnues ecartees`() {
        val p = ClusterPress(ClusterPressKind.RESET, targets = listOf("2", "3"))
        assertEquals("reset/2,3", p.encode())
        assertEquals(p, ClusterPress.decode(p.encode(), ClusterPress.DEFAULT_LONG))
        assertEquals(emptyList<String>(), ClusterPress.decode("reset/", ClusterPress.DEFAULT_LONG).targets)
        assertEquals(listOf("g"), ClusterPress.decode("reset/12,x,g", ClusterPress.DEFAULT_LONG).targets)
        assertNull("sans liste : toutes", ClusterPress.decode("reset", ClusterPress.DEFAULT_LONG).targets)
        // Vue suivante : plus de choix ; une liste enregistrée par la beta précédente est ignorée.
        assertEquals(ClusterPress(ClusterPressKind.VIEW), ClusterPress.decode("view/g,0", ClusterPress.DEFAULT_SHORT))
        assertEquals("view", ClusterPress(ClusterPressKind.VIEW, targets = listOf("g")).encode())
        assertNull(ClusterPress.store(ClusterPress.DEFAULT_SHORT, long = false))
    }

    @Test
    fun `informations que la remise a zero peut viser`() {
        val d = def(ClusterModule.CONSUMPTION, ClusterBlock(info = trajet), ClusterBlock(info = "SOC"), null,
            ClusterBlock(info = RuleSignal.DRIVE_MINUTES.name))
        assertEquals(listOf("g", "0", "3"), ClusterPressTargets.eligible(d, ClusterPressKind.RESET))
        assertEquals(emptyList<String>(), ClusterPressTargets.eligible(d, ClusterPressKind.VIEW))
        assertEquals(emptyList<String>(), ClusterPressTargets.eligible(d, ClusterPressKind.NONE))
        assertEquals(listOf("0"), ClusterPressTargets.eligible(def(ClusterModule.POWER, ClusterBlock(info = trajet)), ClusterPressKind.RESET))
        assertEquals(emptyList<String>(), ClusterPressTargets.eligible(def(ClusterModule.TYRES), ClusterPressKind.RESET))
    }

    @Test
    fun `sans choix, toutes les informations possibles`() {
        val c = def(ClusterModule.CONSUMPTION, ClusterBlock(info = trajet, period = "charge"))
        assertEquals(listOf("g", "0"), ClusterPressTargets.resolve(ClusterPress(ClusterPressKind.RESET), c))
        val p = def(ClusterModule.POWER, ClusterBlock(info = trajet), ClusterBlock(info = trajet))
        assertEquals(listOf("0"), ClusterPressTargets.resolve(ClusterPress(ClusterPressKind.RESET, targets = listOf("0", "3", "g")), p))
        assertEquals(emptyList<String>(), ClusterPressTargets.resolve(ClusterPress(ClusterPressKind.RESET, targets = emptyList()), c))
        assertEquals(emptyList<String>(), ClusterPressTargets.resolve(ClusterPress(ClusterPressKind.VIEW), c))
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

    // ── Qui prend le clic central (2026-12-04 : le raccourci avancé AA/CarPlay passait avant la remise à zéro) ──

    @Test
    fun `le module prend le clic central seulement quand le joystick commande l'ecran conducteur`() {
        val d = def(ClusterModule.CONSUMPTION)
        val c = ClusterJoystick.MODE_CLUSTER
        assertTrue(ClusterCenterRoute.takes(c, ClusterTab.NAVIGATION, d, busy = false))
        assertTrue(ClusterCenterRoute.takes(c, ClusterTab.MEDIA, d, busy = false))
        assertFalse("joystick sur les médias", ClusterCenterRoute.takes(0, ClusterTab.NAVIGATION, d, busy = false))
        assertFalse("focus illisible", ClusterCenterRoute.takes(null, ClusterTab.NAVIGATION, d, busy = false))
        assertFalse("autre onglet", ClusterCenterRoute.takes(c, ClusterTab.entries.first { it != ClusterTab.NAVIGATION && it != ClusterTab.MEDIA }, d, busy = false))
        assertFalse("aucun module", ClusterCenterRoute.takes(c, ClusterTab.NAVIGATION, null, busy = false))
        assertFalse("fiche du Garde-voiture ou charge à l'écran", ClusterCenterRoute.takes(c, ClusterTab.NAVIGATION, d, busy = true))
    }

    @Test
    fun `la capture avancee laisse la touche au module s'il a une action`() {
        val c = ClusterJoystick.MODE_CLUSTER
        val reset = def(ClusterModule.CONSUMPTION).copy(pressShort = "none", pressLong = "reset")
        assertTrue(ClusterCenterRoute.claimsKey(c, ClusterTab.NAVIGATION, reset, busy = false))
        assertTrue("vue réglée sur le graphique", ClusterCenterRoute.claimsKey(c, ClusterTab.NAVIGATION, def(ClusterModule.GRAPH).copy(pressShort = "view"), busy = false))
        assertFalse("sans réglage : aucune action", ClusterCenterRoute.claimsKey(c, ClusterTab.NAVIGATION, def(ClusterModule.GRAPH), busy = false))
        val rien = def(ClusterModule.CONSUMPTION).copy(pressShort = "none", pressLong = "none")
        assertFalse("aucune action : le raccourci avancé garde la touche", ClusterCenterRoute.claimsKey(c, ClusterTab.NAVIGATION, rien, busy = false))
        assertFalse("joystick ailleurs", ClusterCenterRoute.claimsKey(0, ClusterTab.NAVIGATION, reset, busy = false))
    }
}
