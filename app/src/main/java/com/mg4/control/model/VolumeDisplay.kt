package com.mg4.control.model

/**
 * Volume au joystick sans la fenêtre d'origine (issue #315, 2026-12-11, variante A) : MG4Control prend Haut et
 * Bas du joystick droit quand il commande les médias, écrit le volume média lui-même (la fenêtre d'origine reste
 * alors cachée, vu par l'utilisateur) et montre sa petite pastille — ou rien. Pendant un appel, une annonce de
 * navigation ou l'assistant, la voiture règle le volume de ce qui parle : les touches lui reviennent. Kotlin pur.
 */
object VolumeDisplay {

    enum class Mode(val key: String) {
        /** La fenêtre de la voiture, comme avant (défaut). */
        ORIGINAL("original"),
        /** La pastille de MG4Control. */
        MG4CONTROL("mg4control"),
        /** Aucun affichage. */
        NONE("none");

        companion object {
            fun of(key: String?): Mode = entries.firstOrNull { it.key == key } ?: ORIGINAL
        }
    }

    const val UP = 297
    const val DOWN = 298

    /** Joystick maintenu : un cran toutes les [REPEAT_MS] au plus. */
    const val REPEAT_MS = 180L

    /** La pastille reste [SHOW_MS] après le dernier cran. */
    const val SHOW_MS = 1_500L

    /** Animation « île » de la pastille (choix « Moyen » de l'utilisateur) : étirement depuis le rond… */
    const val OPEN_MS = 550L
    /** … repli sur elle-même … */
    const val CLOSE_MS = 450L
    /** … et fondu de la barre et du chiffre. */
    const val CONTENT_FADE_MS = 250L

    /** Le joystick commande les médias ([com.mg4.control.hardware.SwcFocus]). */
    private const val JOYSTICK_MEDIA = 0

    fun step(code: Int): Int? = when (code) {
        UP -> 1
        DOWN -> -1
        else -> null
    }

    /**
     * MG4Control prend-il cette touche ? Un réglage autre que « D'origine », Haut ou Bas, le joystick sur les médias
     * (focus illisible : non), pas de raccourci avancé sur la touche, et personne qui parle (appel, annonce, assistant).
     */
    fun takes(mode: Mode, code: Int, joystickMode: Int?, shortcutClaims: Boolean, voiceActive: Boolean): Boolean =
        mode != Mode.ORIGINAL && step(code) != null && joystickMode == JOYSTICK_MEDIA && !shortcutClaims && !voiceActive

    fun next(level: Int, max: Int, delta: Int): Int = (level + delta).coerceIn(0, max)
}
