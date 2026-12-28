package com.mg4.control.stats

import android.content.Context
import com.mg4.control.model.ClusterInfo
import com.mg4.control.model.StatsSummary

/**
 * Prix au kWh du « Coût du trajet » (écran conducteur, bulles) : le prix moyen des Statistiques
 * ([StatsSummary.averagePrice]) sur leurs « 30 derniers jours », tarif AC sans charge sur la période ou
 * Statistiques coupées. Calculé une fois puis gardé : recalculé après une charge ou un réglage des
 * Statistiques ([invalidate], appelé par [StatsStore]), et au plus tard toutes les heures, la fenêtre glissant.
 */
object TripCostPrice {

    private const val VALIDITE_MS = 3_600_000L

    @Volatile private var cache: ClusterInfo.TripPrice? = null
    @Volatile private var calculeA = 0L

    fun get(ctx: Context): ClusterInfo.TripPrice {
        val maintenant = System.currentTimeMillis()
        cache?.takeIf { maintenant - calculeA < VALIDITE_MS }?.let { return it }
        val store = StatsStore(ctx)
        val reglages = store.settings()
        val depuis = maintenant - StatsSummary.SHORT_PERIOD_DAYS * 86_400_000L
        val charges = if (reglages.enabled) store.history().charges.filter { it.endMs >= depuis } else emptyList()
        val prix = ClusterInfo.TripPrice(StatsSummary.averagePrice(charges, reglages) ?: reglages.priceAc, reglages.currency)
        cache = prix
        calculeA = maintenant
        return prix
    }

    fun invalidate() {
        cache = null
    }
}
