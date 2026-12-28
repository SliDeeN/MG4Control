package com.mg4.control.model

/**
 * Affichage du volume (issue #315, 2026-12-11). Les commandes de volume d'origine montrent toujours la barre de la
 * voiture ; quand c'est un raccourci de MG4Control qui règle le volume (voie SAIC), cette barre ne s'affiche pas
 * (vu par l'utilisateur sur SWI133). MG4Control peut montrer sa petite pastille — ou rien (défaut, choix de l'utilisateur). Kotlin pur.
 */
object VolumeDisplay {

    enum class Mode(val key: String) {
        /** La pastille de MG4Control. */
        MG4CONTROL("mg4control"),
        /** Aucun affichage (défaut). */
        NONE("none");

        companion object {
            /** Toute autre valeur (dont l'ancien « original » des versions de test) : rien. */
            fun of(key: String?): Mode = entries.firstOrNull { it.key == key } ?: NONE
        }
    }

    /**
     * Durée d'affichage, réglable par l'utilisateur (curseur sous MG4Control) : délai entre le dernier cran et le
     * début du repli. 1 à 10 s par demi-seconde, 3 s par défaut (choix de l'utilisateur, 2026-12-11).
     */
    const val DEFAULT_SHOW_MS = 3_000L
    const val MIN_SHOW_MS = 1_000L
    const val MAX_SHOW_MS = 10_000L
    const val STEP_SHOW_MS = 500L

    /** Valeur enregistrée → durée utilisable : rien = défaut, arrondie à la demi-seconde, bornée. */
    fun showMs(stored: Long?): Long {
        if (stored == null) return DEFAULT_SHOW_MS
        val arrondi = ((stored + STEP_SHOW_MS / 2) / STEP_SHOW_MS) * STEP_SHOW_MS
        return arrondi.coerceIn(MIN_SHOW_MS, MAX_SHOW_MS)
    }

    /** Secondes du curseur (flottant parfois imprécis) → millisecondes. */
    fun fromSlider(seconds: Float): Long = showMs(Math.round(seconds * 1000.0))

    /** « 1,5 s » / « 1.5 s » / « 3 s », avec la virgule de la langue (pas de Locale.ROOT : virgule en voiture). */
    fun label(ms: Long, locale: java.util.Locale): String {
        val nf = java.text.NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = 1
        }
        return nf.format(ms / 1000.0) + " s"
    }

    /** Animation « île » de la pastille (choix « Moyen » de l'utilisateur) : étirement depuis le rond… */
    const val OPEN_MS = 550L
    /** … repli sur elle-même … */
    const val CLOSE_MS = 450L
    /** … et fondu de la barre et du chiffre. */
    const val CONTENT_FADE_MS = 250L

    /**
     * Un raccourci Volume + / − vient d'agir : la pastille s'affiche en mode MG4Control quand le niveau se lit
     * (voie SAIC). Sur la voie Android, la fenêtre du système s'affiche déjà.
     */
    fun pillAfterShortcut(mode: Mode, level: Int, max: Int): Boolean =
        mode == Mode.MG4CONTROL && level >= 0 && max > 0

    /**
     * Une automatisation vient de régler le volume (« Régler le volume à X » / « Volume + n crans ») : même
     * règle que pour un raccourci, mais seulement si l'écriture a réussi — sinon rien n'a changé.
     */
    fun pillAfterRuleWrite(mode: Mode, written: Boolean, level: Int, max: Int): Boolean =
        written && pillAfterShortcut(mode, level, max)
}
