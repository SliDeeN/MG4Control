package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/** Coût du trajet : énergie de la période × prix moyen des charges (StatsSummary.averagePrice). */
class TripCostTest {

    private val fr = Locale.FRANCE
    private val reglages = StatsSettings(priceAc = 0.20f, priceDc = 0.50f, currency = "€")
    private fun charge(type: ChargeType, kwh: Float, prix: Float? = null) =
        ChargeSession(startMs = 0L, endMs = 1L, type = type, socStart = 20f, socEnd = 80f, energyKwh = kwh,
            measuredPowerKw = null, outsideTempC = null, tariffOverride = prix)

    @Test
    fun `le prix moyen est pondéré par les kWh, prix corrigé compris`() {
        // 30 kWh à 0,20 + 10 kWh à 0,50 = 11 € pour 40 kWh = 0,275 €/kWh.
        assertEquals(0.275f, StatsSummary.averagePrice(listOf(charge(ChargeType.AC, 30f), charge(ChargeType.DC, 10f)), reglages)!!, 1e-4f)
        assertEquals(0.10f, StatsSummary.averagePrice(listOf(charge(ChargeType.AC, 20f, prix = 0.10f)), reglages)!!, 1e-4f)
        assertNull(StatsSummary.averagePrice(emptyList(), reglages))
    }

    @Test
    fun `les Statistiques gardent le même prix moyen`() {
        val charges = listOf(charge(ChargeType.AC, 30f), charge(ChargeType.DC, 10f))
        assertEquals(StatsSummary.averagePrice(charges, reglages), StatsSummary.of(emptyList(), charges, reglages).averagePricePerKwh)
    }

    @Test
    fun `le coût suit l énergie nette par défaut, brute au choix`() {
        val t = ClusterInfo.Trip(averageWhPerKm = null, distanceKm = 20f, consumedKwh = 3.2f, regenWh = 400f, powerKw = null)
        val prix = ClusterInfo.TripPrice(0.25f, "€")
        // Nette : (3,2 − 0,4) × 0,25 = 0,70 €.
        assertEquals("0,70" to "€", ClusterInfo.tripValue(ClusterBlock(ClusterInfo.TRIP_COST), t, DistanceUnit.KM, fr, prix))
        // Brute : 3,2 × 0,25 = 0,80 €.
        assertEquals("0,80" to "€", ClusterInfo.tripValue(ClusterBlock(ClusterInfo.TRIP_COST, net = false), t, DistanceUnit.KM, fr, prix))
        assertEquals(true, ClusterInfo.isNet(ClusterBlock(ClusterInfo.TRIP_COST)))
        assertEquals(false, ClusterInfo.isNet(ClusterBlock(ClusterInfo.TRIP_ENERGY)))
    }

    @Test
    fun `sans prix ni énergie, un tiret`() {
        val t = ClusterInfo.Trip(averageWhPerKm = null, distanceKm = 0f, consumedKwh = null, regenWh = null, powerKw = null)
        assertEquals(BubbleInfo.UNKNOWN to null, ClusterInfo.tripValue(ClusterBlock(ClusterInfo.TRIP_COST), t, DistanceUnit.KM, fr, ClusterInfo.TripPrice(0.25f, "€")))
        val t2 = t.copy(consumedKwh = 1f)
        assertEquals(BubbleInfo.UNKNOWN to null, ClusterInfo.tripValue(ClusterBlock(ClusterInfo.TRIP_COST), t2, DistanceUnit.KM, fr, null))
    }

    @Test
    fun `le coût est un compteur de trajet, avec sa période`() {
        assertEquals(true, ClusterInfo.TRIP_COST in ClusterInfo.TRIP_KEYS)
        assertEquals(true, TripPeriod.applies(ClusterInfo.TRIP_COST))
    }
}
