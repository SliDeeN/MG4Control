package com.mg4.control.model

import java.time.LocalDate

/**
 * Animation de bonne année (2026-12-26, sa demande) : quand la montrer, et ce qu'elle peut coûter. Une fois
 * par an, à l'ouverture de l'application en janvier, voiture à l'arrêt : la même chaque année, avec son année,
 * sans rien à changer ici (2026-12-29). Kotlin pur ; le dessin est dans `ui/widget/Fireworks` et
 * `NewYearShow`, la fenêtre dans `ui/NewYearDialog`.
 */
object NewYear {

    /** La première fêtée : l'horloge d'usine du boîtier (2019, au réveil) est loin derrière. */
    private const val FIRST = 2027
    /** Au-delà, la voiture roule : elle ne s'ouvre pas, et se ferme si elle l'était. */
    const val MAX_KMH = 3f
    /** Se ferme toute seule. */
    const val DURATION_MS = 20_000L
    /** Vue au moins ce temps, ou fermée d'un toucher : elle ne revient plus. */
    const val SEEN_AFTER_MS = 4_000L

    /** L'année à fêter le [today], ou null hors de janvier. */
    fun edition(today: LocalDate): Int? = today.year.takeIf { it >= FIRST && today.monthValue == 1 }

    /**
     * À montrer le [today] ? [seen] : la dernière année fêtée. Différente, et non plus petite : une horloge
     * un jour trop en avance ne prive pas des années suivantes.
     */
    fun due(today: LocalDate, seen: Int): Boolean = edition(today)?.let { it != seen } ?: false

    /** Celle que montre l'essai (appui long sur « Diagnostic ») : l'année qui commence, sinon la prochaine. */
    fun next(today: LocalDate): Int = (edition(today) ?: (today.year + 1)).coerceAtLeast(FIRST)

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
