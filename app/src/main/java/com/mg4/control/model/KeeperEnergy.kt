package com.mg4.control.model

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

/** Le programme qui se termine, pour le titre du bilan de fin. */
enum class KeeperKind { PRECLIM, DOG, SURVEILLANCE, CAMPING }

/** La consommation d'un programme pour le bilan de fin : énergie, moyenne, batterie au début et à la fin, durée. */
data class KeeperSessionEnergy(val kwh: Float, val avgW: Int, val socStart: Int?, val socEnd: Int?, val minutes: Int)

/**
 * Énergie tirée de la batterie pendant un programme du Garde-voiture (2026-12-03, variante A) : le total
 * depuis le début du programme et la puissance moyenne. Calculés sur la puissance mesurée, intégrée chaque
 * seconde ([PowerIntegrator]) ; rien avant [MIN_COVERED_MS] de mesure, pour ne pas montrer une moyenne qui saute.
 */
object KeeperEnergy {

    const val MIN_COVERED_MS = 60_000L
    private const val MS_PAR_HEURE = 3_600_000.0

    data class Totals(val kwh: Float, val avgW: Int)

    fun of(r: PowerIntegrator.Result): Totals? {
        if (r.coveredMs < MIN_COVERED_MS) return null
        val kwh = r.consumedKwh.coerceAtLeast(0f)
        return Totals(kwh, (kwh * 1000.0 * MS_PAR_HEURE / r.coveredMs).roundToInt())
    }

    /** « 0,04 kWh », « 0,8 kWh », « 6,9 kWh », « 124 kWh » : deux décimales sous 0,1, une sous 100, aucune au-delà. */
    fun kwhText(kwh: Float, locale: Locale): String {
        val f = NumberFormat.getNumberInstance(locale)
        val decimales = when { kwh < 0.1f -> 2; kwh < 100f -> 1; else -> 0 }
        f.minimumFractionDigits = decimales
        f.maximumFractionDigits = decimales
        return f.format(kwh) + " kWh"
    }
}
