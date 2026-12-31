package com.mg4.control.model

/**
 * Céder le combiné à MG4Control, pour MG4Link (issue #327, 2026-12-19).
 *
 * La carte et la page musique de MG4Link sont, comme nos modules, des fenêtres posées sur le combiné :
 * la dernière ouverte passe devant. Depuis sa 2.3.1-beta16, MG4Link s'efface sur demande — une
 * diffusion [ACTION] adressée à [PACKAGE], `hidden` (vrai : s'effacer, faux : reprendre la place) et
 * `page` (« navigation » : sa carte et son guidage, « media » : sa page musique). Une demande vaut 60 s :
 * elle est répétée toutes les [RELANCE_MS] tant que notre module reste affiché ; si MG4Control s'arrête,
 * MG4Link revient de lui-même. MG4Link n'écoute que quand son service Android Auto tourne : une demande
 * faite avant son démarrage se perd, d'où [relance] dès qu'on le voit arriver (2026-12-20).
 * MG4Radio ([RADIO], depuis sa 1.6.6-beta.6) pose de même la pochette de la station sur la page musique, et
 * obéit à la même demande, sans écouter avant que sa radio ait démarré (2026-12-26) : elle lui est adressée
 * aussi, que MG4Link soit là ou non. De même pour MG4Dash ([DASH], 2026-12-29), qui intègre la radio et sa
 * pochette, avec le même protocole. MG4Play ([PLAY], 2026-12-31), CarPlay par le même développeur, montre une
 * carte ET une pochette : il reçoit les deux pages, comme MG4Link (il écoute aussi [ACTION]).
 * Kotlin pur ; l'envoi est dans `ClusterModuleOverlay`.
 */
object MG4LinkYield {

    const val ACTION = "com.allgo.app.androidauto.CLUSTER_YIELD"
    const val PACKAGE = "com.allgo.app.androidauto"
    /** MG4Radio, et la radio d'origine (même paquet), qui n'écoute pas cette demande. */
    const val RADIO = "com.saicmotor.radio"
    /** MG4Dash : sa radio intégrée, là où le paquet de la radio d'origine porte un autre nom. */
    const val DASH = "app.mg4dash"
    /** MG4Play, et l'application CarPlay d'origine (même paquet), qui n'écoute pas cette demande. */
    const val PLAY = "com.allgo.carplay.service"
    /** 25 s (2026-12-20, son choix) : large marge sous les 60 s de MG4Link, même avec un renvoi en retard. */
    const val RELANCE_MS = 25_000L

    /** Les applications qui peuvent recouvrir [page] : MG4Link et MG4Play ont les deux, MG4Radio et MG4Dash la page musique seule. */
    fun cibles(page: String?): List<String> = when (page) {
        null -> emptyList()
        "media" -> listOf(PACKAGE, PLAY, RADIO, DASH)
        else -> listOf(PACKAGE, PLAY)
    }

    /** Pour le journal. */
    fun nom(paquet: String): String = when (paquet) { PLAY -> "MG4Play"; RADIO -> "MG4Radio"; DASH -> "MG4Dash"; else -> "MG4Link" }

    data class Envoi(val hidden: Boolean, val page: String)

    /** La page de MG4Link qu'on lui a demandé de cacher ([page] `null` : aucune), et quand. */
    data class Etat(val page: String? = null, val dernierEnvoiMs: Long = 0L)

    /**
     * Ce qu'il faut demander à MG4Link sur [tab] quand l'entrée [def] est affichée ([contenu] : MG4Control
     * dessine quelque chose) : la page à lui faire cacher, ou `null` pour la lui laisser. Seul ce que MG4Control
     * dessine la fait cacher (un module, la fiche de pré-climatisation même sur la page de l'onglet) ; la page de
     * l'onglet (page d'origine) la lui laisse : MG4Link s'il tourne, sinon la page de la voiture (2026-12-20).
     */
    @Suppress("UNUSED_PARAMETER")
    fun demande(tab: ClusterTab?, def: ClusterModuleDef?, contenu: Boolean): String? = if (contenu) page(tab) else null

    /** Première version de MG4Link qui sait s'effacer : 2.3.1-beta16 (2026-12-19). */
    fun supports(versionName: String?): Boolean {
        val m = Regex("""^(\d+)\.(\d+)\.(\d+)(?:-beta(\d+))?""").find(versionName ?: return false) ?: return false
        val v = m.groupValues.subList(1, 4).map { it.toInt() }
        val ecart = v.zip(listOf(2, 3, 1)).map { (a, b) -> a.compareTo(b) }.firstOrNull { it != 0 } ?: 0
        val beta = m.groupValues[4].toIntOrNull()
        return ecart > 0 || (ecart == 0 && (beta == null || beta >= 16))
    }

    /** La page de MG4Link qui recouvrirait notre module sur [tab] ; `null` : aucune. */
    fun page(tab: ClusterTab?): String? = when (tab) {
        ClusterTab.NAVIGATION -> "navigation"
        ClusterTab.MEDIA -> "media"
        else -> null
    }

    /**
     * MG4Link vient d'arriver (premier plan, session Android Auto) : la page déjà demandée repart tout
     * de suite, la suivante [RELANCE_MS] plus tard. Rien quand MG4Control n'affiche rien.
     */
    fun relance(avant: Etat, maintenant: Long): Pair<Etat, List<Envoi>> {
        val page = avant.page ?: return avant to emptyList()
        return Etat(page, maintenant) to listOf(Envoi(true, page))
    }

    /**
     * Ce qu'il faut envoyer quand notre combiné montre [page] (`null` : rien de MG4Control) à
     * [maintenant] : demander la place, la redemander passé [RELANCE_MS], ou rendre l'ancienne.
     */
    fun suivant(avant: Etat, page: String?, maintenant: Long): Pair<Etat, List<Envoi>> {
        if (page == avant.page) {
            if (page == null || maintenant - avant.dernierEnvoiMs < RELANCE_MS) return avant to emptyList()
            return Etat(page, maintenant) to listOf(Envoi(true, page))
        }
        val envois = listOfNotNull(avant.page?.let { Envoi(false, it) }, page?.let { Envoi(true, it) })
        return Etat(page, maintenant) to envois
    }
}
