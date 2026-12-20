package com.mg4.control.model

import kotlin.math.roundToInt

/**
 * Couleurs de la « Consommation en direct » sur l'écran conducteur (2026-12-20) : faible (vert),
 * moyenne (orange), élevée (rouge) selon deux seuils en Wh/km. Réglés à la main, ou calculés
 * ([auto]) sur les derniers km gardés pour le module Graphique ([ClusterHistory]) : le tiers le plus
 * sobre est « faible », le plus gourmand « élevé » — les seuils suivent la saison et la conduite.
 * Jamais de couleur en récupération (celle de la récupération), ni sous 5 km/h (des kW, en blanc).
 * Kotlin pur ; le réglage est dans `ConsumptionColorSetting`.
 */
object ConsumptionColors {

    /** Seuils par défaut et bornes, en Wh/km (150 = 15,0 kWh/100 km). */
    const val DEFAULT_LOW = 150
    const val DEFAULT_HIGH = 220
    const val MIN = 50
    const val MAX = 400
    /** Écart minimal entre les deux seuils (0,5 kWh/100 km). */
    const val GAP = 5
    /** Moins de 5 km d'historique (tranches de 200 m) : pas de calcul automatique. */
    const val MIN_BINS = 25

    val DEFAULT_COLORS = listOf(0xFF4CC38A.toInt(), 0xFFF0A030.toInt(), 0xFFE5534B.toInt())

    /** [low] : début de la tranche moyenne ; [high] : début de la tranche élevée. */
    data class Seuils(val low: Int, val high: Int)

    /** Ce qu'il faut pour colorer une valeur : les seuils retenus et les trois couleurs. */
    data class Palette(val seuils: Seuils, val colors: List<Int>)

    fun clamp(low: Int, high: Int): Seuils {
        val l = low.coerceIn(MIN, MAX - GAP)
        return Seuils(l, high.coerceIn(l + GAP, MAX))
    }

    /** Les tiers des tranches parcourues (consommation nette positive) ; `null` sans assez d'historique. */
    fun auto(bins: List<ClusterHistory.Bin>): Seuils? {
        val v = bins.filter { it.km > 0f }.map { it.wh / it.km }.filter { it > 0f }.sorted()
        if (v.size < MIN_BINS) return null
        fun q(p: Float) = v[((v.size - 1) * p).roundToInt()]
        return clamp(q(1f / 3f).roundToInt(), q(2f / 3f).roundToInt())
    }

    /** Couleur d'une consommation [whPerKm] ; `null` sans palette, sans valeur ou en récupération. */
    fun color(whPerKm: Float?, p: Palette?): Int? {
        if (p == null || whPerKm == null || whPerKm <= 0f) return null
        return p.colors[when {
            whPerKm < p.seuils.low -> 0
            whPerKm < p.seuils.high -> 1
            else -> 2
        }]
    }
}
