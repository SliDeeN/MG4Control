package com.mg4.control.model

/**
 * Modules de l'écran conducteur au joystick droit (2026-11-29), comme les pages d'origine : une fois le
 * joystick basculé sur l'écran conducteur, Bas = module suivant, Haut = précédent. Le bouton de bascule
 * n'arrive pas jusqu'à l'écran central, mais son effet se lit ([com.mg4.control.hardware.SwcFocus]).
 *
 * On ne fait qu'observer la touche, par la notification `hardkey.report` que la voiture envoie dans tous
 * les modes : rien n'est intercepté, et dans ce mode la voiture ne touche ni au volume ni à la piste.
 * Gauche et Droite changent d'onglet : c'est le combiné qui s'en occupe. Sans Android.
 */
class ClusterJoystick {

    private val longs = HashSet<Int>()
    private var derniere = 0
    private var derniereMs = Long.MIN_VALUE / 2

    /**
     * Le pas demandé (+1 suivant, −1 précédent), ou `null`. Au relâchement d'un appui court, comme
     * l'application SAIC du combiné ; le même relâchement reçu deux fois ne compte qu'une fois.
     */
    fun step(keyCode: Int, down: Boolean, longPress: Boolean, nowMs: Long): Int? {
        val pas = when (keyCode) { UP -> -1; DOWN -> 1; else -> return null }
        if (longPress) { longs += keyCode; return null }
        if (down) { longs -= keyCode; return null }
        if (longs.remove(keyCode)) return null
        val double = keyCode == derniere && nowMs - derniereMs < DOUBLON_MS
        derniere = keyCode
        derniereMs = nowMs
        return pas.takeUnless { double }
    }

    companion object {
        const val UP = 297
        const val DOWN = 298
        const val LEFT = 299
        const val RIGHT = 300
        /** Deux relâchements plus proches que ça sont la même pression livrée deux fois. */
        const val DOUBLON_MS = 100L

        /** Valeurs du mode du joystick : 0 médias, 1 écran conducteur, 2 clim. */
        const val MODE_CLUSTER = 1
        const val MODE_CLIMATE = 2

        fun isDirection(keyCode: Int): Boolean = keyCode == UP || keyCode == DOWN || keyCode == LEFT || keyCode == RIGHT

        /** Les cinq touches du joystick droit : les quatre directions et le clic central. */
        fun isJoystick(keyCode: Int): Boolean = isDirection(keyCode) || ClusterCenterPress.handles(keyCode)

        /**
         * La voiture se sert-elle de cette touche là où le joystick est basculé ? Alors la capture avancée
         * la lui laisse et le raccourci ne part pas (2026-12-13 : un raccourci de volume réglé sur Haut et
         * Bas partait pendant la navigation sur l'écran conducteur). Écran conducteur : les directions,
         * quels que soient l'onglet et les modules ; le clic central, dont la voiture n'y fait rien, suit
         * [ClusterCenterRoute]. Clim : les cinq touches (SystemUI les traduit toutes en commandes de clim).
         * Médias, ou mode illisible : le raccourci garde la touche.
         */
        fun leftToCar(keyCode: Int, mode: Int?): Boolean = when (mode) {
            MODE_CLUSTER -> isDirection(keyCode)
            MODE_CLIMATE -> isJoystick(keyCode)
            else         -> false
        }

        /**
         * Change-t-on de module ? Joystick sur l'écran conducteur, onglet Navigation ou Musique avec au
         * moins deux modules, et un module à l'écran — pas la fiche de charge ni celle du Garde-voiture.
         */
        fun moves(mode: Int?, tab: ClusterTab?, modules: Int, moduleShown: Boolean): Boolean =
            mode == MODE_CLUSTER && (tab == ClusterTab.NAVIGATION || tab == ClusterTab.MEDIA) && modules >= 2 && moduleShown
    }
}
