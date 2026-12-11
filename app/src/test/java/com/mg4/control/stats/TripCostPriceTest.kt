package com.mg4.control.stats

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.model.ChargeSession
import com.mg4.control.model.ChargeType
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Le prix du coût du trajet : celui des Statistiques sur 30 jours, gardé en mémoire jusqu'à une nouvelle charge. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class TripCostPriceTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val jour = 86_400_000L

    private fun charge(finMs: Long, type: ChargeType, kwh: Float) = ChargeSession(startMs = finMs - 3_600_000L, endMs = finMs,
        type = type, socStart = 20f, socEnd = 80f, energyKwh = kwh, measuredPowerKw = null, outsideTempC = null)

    @Before
    fun preparer() {
        val s = StatsStore(ctx)
        s.clear()
        s.saveSettings(s.settings().copy(enabled = true, priceAc = 0.20f, priceDc = 0.50f, currency = "€"))
        TripCostPrice.invalidate()
    }

    @Test
    fun `sans charge sur 30 jours, le tarif AC`() {
        StatsStore(ctx).addCharge(charge(System.currentTimeMillis() - 45 * jour, ChargeType.DC, 20f))
        TripCostPrice.invalidate()
        assertEquals(0.20f, TripCostPrice.get(ctx).perKwh, 1e-4f)
    }

    @Test
    fun `la moyenne des charges des 30 derniers jours, mise à jour à chaque charge`() {
        val maintenant = System.currentTimeMillis()
        val s = StatsStore(ctx)
        s.addCharge(charge(maintenant - 2 * jour, ChargeType.AC, 30f))
        s.addCharge(charge(maintenant - 45 * jour, ChargeType.DC, 50f))   // trop ancienne
        assertEquals(0.20f, TripCostPrice.get(ctx).perKwh, 1e-4f)
        s.addCharge(charge(maintenant - jour, ChargeType.DC, 10f))
        // 30 kWh à 0,20 + 10 kWh à 0,50 → 0,275 €/kWh, sans attendre l'heure de recalcul.
        assertEquals(0.275f, TripCostPrice.get(ctx).perKwh, 1e-4f)
        assertEquals("€", TripCostPrice.get(ctx).currency)
    }
}
