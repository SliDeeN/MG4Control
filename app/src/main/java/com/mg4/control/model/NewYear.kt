package com.mg4.control.model

import java.time.LocalDate

/**
 * Animation de bonne année (2026-12-26, sa demande) : quand la montrer, et ce qu'elle peut coûter. Une
 * seule fois, à l'ouverture de l'application en janvier [YEAR], voiture à l'arrêt. Kotlin pur ; le dessin
 * est dans `ui/widget/Fireworks`, la fenêtre dans `ui/NewYearDialog`.
 */
object NewYear {

    const val YEAR = 2027
    /** Au-delà, la voiture roule : elle ne s'ouvre pas, et se ferme si elle l'était. */
    const val MAX_KMH = 3f
    /** Se ferme toute seule. */
    const val DURATION_MS = 20_000L
    /** Vue au moins ce temps, ou fermée d'un toucher : elle ne revient plus. */
    const val SEEN_AFTER_MS = 4_000L

    /**
     * À montrer le [today] ? [seen] : l'année déjà fêtée. L'horloge d'usine du boîtier (2019, au réveil)
     * n'est pas en janvier [YEAR].
     */
    fun due(today: LocalDate, seen: Int): Boolean = today.year == YEAR && today.monthValue == 1 && seen < YEAR

    /** À l'ouverture : seulement si la voiture est connue à l'arrêt. */
    fun mayOpen(kmh: Float?): Boolean = kmh != null && kmh <= MAX_KMH

    /** Déjà ouverte : une lecture manquée ne la ferme pas. */
    fun mustClose(kmh: Float?): Boolean = kmh != null && kmh > MAX_KMH
}

/**
 * Tient la cadence sur le boîtier : toutes les [EVERY] images, si elles coûtent plus de [BUDGET_MS] en
 * moyenne, moins d'étoiles. Ne remonte jamais : le spectacle changerait d'aspect sous les yeux.
 */
class FrameBudget {
    var quality = 1f
        private set
    var frames = 0
        private set
    private var total = 0L
    private var lot = 0L

    fun add(ms: Long) {
        frames++
        total += ms
        lot += ms
        if (frames % EVERY != 0) return
        if (lot > BUDGET_MS * EVERY) quality = (quality * STEP).coerceAtLeast(MIN)
        lot = 0L
    }

    val averageMs: Long get() = if (frames == 0) 0L else total / frames

    companion object {
        const val EVERY = 10
        const val BUDGET_MS = 28L
        const val STEP = 0.75f
        const val MIN = 0.3f
    }
}
