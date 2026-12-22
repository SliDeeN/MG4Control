package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** Issue #329 (2026-12-22) : vitesse moyenne du trajet, et durée depuis READY sans les secondes. */
class AverageSpeedTest {

    private val fr = Locale.FRANCE
    private fun valeur(t: TripTotals, b: ClusterBlock = ClusterBlock(ClusterInfo.TRIP_SPEED), d: DistanceUnit = DistanceUnit.KM) =
        ClusterInfo.tripValue(b, t.toTrip(null), d, fr)

    @Test fun `distance over the time in READY, stops included`() {
        // 47 km en une heure, dont les arrêts.
        assertEquals("47" to "km/h", valeur(TripTotals(km = 47.0, readyMs = 3_600_000)))
        assertEquals("24" to "km/h", valeur(TripTotals(km = 47.0, readyMs = 7_200_000)))
    }

    @Test fun `in mph with miles, general setting or the slot's own`() {
        val t = TripTotals(km = 80.4672, readyMs = 3_600_000)
        assertEquals("50" to "mph", valeur(t, d = DistanceUnit.MILES))
        assertEquals("50" to "mph", valeur(t, ClusterBlock(ClusterInfo.TRIP_SPEED, distance = DistanceUnit.MILES.key)))
        assertTrue(ClusterInfo.hasDistance(ClusterInfo.TRIP_SPEED))
    }

    @Test fun `a dash until 200 m, or without a time`() {
        assertEquals(BubbleInfo.UNKNOWN to null, valeur(TripTotals(km = 0.19, readyMs = 60_000)))
        assertEquals("12" to "km/h", valeur(TripTotals(km = 0.2, readyMs = 60_000)))
        assertEquals(BubbleInfo.UNKNOWN to null, valeur(TripTotals(km = 5.0, readyMs = 0)))
    }

    @Test fun `a trip counter like the others - period, slots, bubbles, read every second`() {
        assertTrue(ClusterInfo.TRIP_SPEED in ClusterInfo.CLUSTER)
        assertTrue(TripPeriod.applies(ClusterInfo.TRIP_SPEED))
        assertTrue(ClusterInfo.TRIP_SPEED in BubbleInfo.choices())
        assertTrue(BubbleInfo.fast(ClusterInfo.TRIP_SPEED))
        assertTrue(ClusterInfo.units(ClusterInfo.TRIP_SPEED).isEmpty())
    }

    @Test fun `the duration keeps its seconds by default`() {
        val s = RuleSignal.DRIVE_MINUTES
        assertEquals("10:22" to null, BubbleInfo.duration(s, 10 + 22.1 / 60, null))
        assertEquals("1:02:03" to null, BubbleInfo.duration(s, 62 + 3.2 / 60, true))
    }

    @Test fun `without seconds - minutes, then hours and minutes, never rounded up`() {
        val s = RuleSignal.DRIVE_MINUTES
        assertEquals("0" to "min", BubbleInfo.duration(s, 0.75, false))
        assertEquals("10" to "min", BubbleInfo.duration(s, 10 + 59.9 / 60, false))
        assertEquals("59" to "min", BubbleInfo.duration(s, 59 + 59.9 / 60, false))
        assertEquals("1:00" to "h", BubbleInfo.duration(s, 60.0, false))
        assertEquals("1:02" to "h", BubbleInfo.duration(s, 62 + 3.2 / 60, false))
        assertEquals("10:00" to "h", BubbleInfo.duration(s, 600.0, false))
        assertNull(BubbleInfo.duration(s, null, false))
        assertNull(BubbleInfo.duration(RuleSignal.SOC, 64.0, false))
    }

    @Test fun `only the duration has a seconds choice`() {
        assertTrue(BubbleInfo.hasSeconds(RuleSignal.DRIVE_MINUTES.name))
        assertFalse(BubbleInfo.hasSeconds(ClusterInfo.TRIP_SPEED))
        assertFalse(BubbleInfo.hasSeconds(null))
    }
}
