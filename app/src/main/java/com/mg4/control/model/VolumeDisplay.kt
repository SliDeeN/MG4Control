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

    /** La pastille reste [SHOW_MS] après le dernier cran. */
    const val SHOW_MS = 1_500L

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
}
