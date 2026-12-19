package com.mg4.control.model

/**
 * Céder le combiné à MG4Control, pour MG4Link (issue #327, 2026-12-19).
 *
 * La carte et la page musique de MG4Link sont, comme nos modules, des fenêtres posées sur le combiné :
 * la dernière ouverte passe devant. Depuis sa 2.3.1-beta17, MG4Link s'efface sur demande — une
 * diffusion [ACTION] adressée à [PACKAGE], `hidden` (vrai : s'effacer, faux : reprendre la place) et
 * `page` (« navigation » : sa carte et son guidage, « media » : sa page musique). Une demande vaut 60 s :
 * elle est répétée toutes les [RELANCE_MS] tant que notre module reste affiché ; si MG4Control s'arrête,
 * MG4Link revient de lui-même. Kotlin pur ; l'envoi est dans `ClusterModuleOverlay`.
 */
object MG4LinkYield {

    const val ACTION = "com.allgo.app.androidauto.CLUSTER_YIELD"
    const val PACKAGE = "com.allgo.app.androidauto"
    const val RELANCE_MS = 30_000L

    data class Envoi(val hidden: Boolean, val page: String)

    /** La page de MG4Link qu'on lui a demandé de cacher ([page] `null` : aucune), et quand. */
    data class Etat(val page: String? = null, val dernierEnvoiMs: Long = 0L)

    /** La page de MG4Link qui recouvrirait notre module sur [tab] ; `null` : aucune. */
    fun page(tab: ClusterTab?): String? = when (tab) {
        ClusterTab.NAVIGATION -> "navigation"
        ClusterTab.MEDIA -> "media"
        else -> null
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
