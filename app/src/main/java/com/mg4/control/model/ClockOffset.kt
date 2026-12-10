package com.mg4.control.model

/**
 * Décalage de l'heure affichée (issue #311, 2026-12-10, maquette validée) : l'information « Heure » des
 * boutons flottants et de l'écran conducteur avance (ou retarde) de quelques minutes, pour qui règle ses
 * montres en avance. L'horloge de la voiture n'est jamais touchée : iSmart, Home Assistant, les
 * automatisations, les statistiques et le Garde-voiture gardent l'heure exacte. Kotlin pur.
 */
object ClockOffset {
    const val MIN = -60
    const val MAX = 60

    fun clamp(minutes: Int): Int = minutes.coerceIn(MIN, MAX)

    /** L'instant à montrer pour [now] avec [minutes] d'avance (négatif : de retard). */
    fun shifted(now: Long, minutes: Int): Long = now + clamp(minutes) * 60_000L

    /** « +5 », « −10 » (vrai signe moins) ; `null` pour 0, qui vaut désactivé. */
    fun signed(minutes: Int): String? = when {
        minutes > 0 -> "+$minutes"
        minutes < 0 -> "\u2212${-minutes}"
        else -> null
    }
}
