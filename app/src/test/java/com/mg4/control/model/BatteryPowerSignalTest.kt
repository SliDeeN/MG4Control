package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Issue #309 : la puissance de la batterie dans les automatisations et les bulles. */
class BatteryPowerSignalTest {

    @Test
    fun `un nombre, comparé au-dessus ou en dessous`() {
        assertEquals(RuleSignal.Kind.NUMBER, RuleSignal.BATTERY_POWER.kind)
    }

    @Test
    fun `proposée dans les bulles, relue chaque seconde`() {
        assertTrue(RuleSignal.BATTERY_POWER.name in BubbleInfo.choices())
        assertTrue(BubbleInfo.fast(RuleSignal.BATTERY_POWER.name))
    }

    @Test
    fun `pas en double sur l écran conducteur, qui a déjà sa Puissance`() {
        assertFalse(RuleSignal.BATTERY_POWER.name in ClusterInfo.choices())
        assertTrue(ClusterInfo.POWER in ClusterInfo.choices())
    }

    @Test
    fun `arrondie au kW, négative en récupération`() {
        assertEquals(42.0, RuleSignal.batteryPowerKw(41.6f)!!, 0.0)
        assertEquals(-15.0, RuleSignal.batteryPowerKw(-15.4f)!!, 0.0)
        assertEquals(null, RuleSignal.batteryPowerKw(null))
    }
}
