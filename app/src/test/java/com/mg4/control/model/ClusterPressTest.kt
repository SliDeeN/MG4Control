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

    @Test
    fun `vue suivante - graphique, consommation, pneus`() {
        val g = def(ClusterModule.GRAPH)
        val g1 = (ClusterModuleViews.next(g, TyrePressure.PressureUnit.BAR) as ClusterModuleViews.Vue.Module).def
        assertEquals(100, g1.graphKm)
        val g2 = (ClusterModuleViews.next(g1, TyrePressure.PressureUnit.BAR) as ClusterModuleViews.Vue.Module).def
        assertEquals(20, g2.graphKm)

        val c = (ClusterModuleViews.next(def(ClusterModule.CONSUMPTION), TyrePressure.PressureUnit.BAR) as ClusterModuleViews.Vue.Module).def
        assertEquals(ConsumptionUnit.KWH_PER_100KM.key, c.unit)

        assertEquals(ClusterModuleViews.Vue.Pression(TyrePressure.PressureUnit.PSI),
            ClusterModuleViews.next(def(ClusterModule.TYRES), TyrePressure.PressureUnit.BAR))
        assertEquals(ClusterModuleViews.Vue.Pression(TyrePressure.PressureUnit.BAR),
            ClusterModuleViews.next(def(ClusterModule.TYRES), TyrePressure.PressureUnit.KPA))
    }

    @Test
    fun `vue suivante - puissance - la periode de toutes ses cases de trajet`() {
        val trajet = ClusterInfo.TRIP_KEYS.first()
        val d = def(ClusterModule.POWER, ClusterBlock(info = trajet), ClusterBlock(info = "POWER_KW"), ClusterBlock(info = trajet, period = "boot"))
        val v = ClusterModuleViews.next(d, TyrePressure.PressureUnit.BAR) as ClusterModuleViews.Vue.Periode
        assertEquals(TripPeriod.BOOT, v.periode)
        val cases = v.def.layout!!.slots!!
        assertEquals("boot", cases[0]!!.period)
        assertNull(cases[1]!!.period)
        assertEquals("boot", cases[2]!!.period)
        val v2 = ClusterModuleViews.next(v.def, TyrePressure.PressureUnit.BAR) as ClusterModuleViews.Vue.Periode
        assertEquals(TripPeriod.CHARGE, v2.periode)
        val v3 = ClusterModuleViews.next(v2.def, TyrePressure.PressureUnit.BAR) as ClusterModuleViews.Vue.Periode
        assertNull("depuis READY = null, comme avant l'option", v3.def.layout!!.slots!![0]!!.period)

        assertEquals(ClusterModuleViews.Vue.Rien, ClusterModuleViews.next(def(ClusterModule.POWER, ClusterBlock(info = "POWER_KW")), TyrePressure.PressureUnit.BAR))
    }

    @Test
    fun `periodes a remettre a zero - READY toujours, plus celles des cases`() {
        val trajet = ClusterInfo.TRIP_KEYS.first()
        assertEquals(setOf(TripPeriod.READY), ClusterModuleViews.periods(def(ClusterModule.CONSUMPTION)))
        assertEquals(setOf(TripPeriod.READY, TripPeriod.CHARGE),
            ClusterModuleViews.periods(def(ClusterModule.CONSUMPTION, ClusterBlock(info = trajet, period = "charge"))))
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
