package com.mg4.control.model

/**
 * Où s'affiche un bouton ou une barre flottante (2026-12-22, sa demande) : partout sauf dans [apps], ou
 * seulement dans [apps] si [only]. `null` à la place de cette règle = partout, le défaut.
 */
data class ShowIn(
    val only: Boolean? = null,
    /** Paquets, triés. */
    val apps: List<String>? = null,
)

/**
 * « Afficher dans », propre à chaque bouton et à chaque barre : la liste des applications de la voiture,
 * toutes cochées par défaut. Remplace l'option commune « Masquer les boutons dans… » (issue #261). Les
 * règles, sans Android.
 */
object ShowApps {

    /** Relecture de l'application au premier plan, comme la zone clim de la projection. */
    const val SONDE_MS = 1_000L

    /** S'affiche quand [front] est à l'écran ; application illisible : oui, plutôt qu'un bouton perdu. */
    fun visible(rule: ShowIn?, front: String?): Boolean =
        rule == null || front == null || (front in rule.apps.orEmpty()) == (rule.only == true)

    /** Les cases cochées, parmi [candidates]. */
    fun ticked(rule: ShowIn?, candidates: List<String>): Set<String> = candidates.filter { visible(rule, it) }.toSet()

    /**
     * La règle des cases [ticked]. [only] : l'utilisateur est passé par « Tout décocher » — il choisit OÙ
     * l'afficher, une application installée plus tard reste alors décochée ; sinon il choisit où le
     * retirer, et elle est cochée d'office. Tout coché = partout ; rien de coché = nulle part.
     */
    fun rule(ticked: Set<String>, candidates: List<String>, only: Boolean): ShowIn? = when {
        candidates.all { it in ticked } -> null
        only || ticked.isEmpty() -> ShowIn(only = true, apps = candidates.filter { it in ticked }.sorted())
        else -> ShowIn(apps = candidates.filter { it !in ticked }.sorted())
    }

    /**
     * La liste proposée : les projections installées (Android Auto, CarPlay — elles ne sont pas
     * « lançables »), MG4Control [self], l'écran d'accueil, puis les applications lançables par ordre
     * alphabétique, sans doublon.
     */
    fun candidates(projections: List<Pair<String, String>>, home: List<Pair<String, String>>,
                   launchable: List<Pair<String, String>>, self: String): List<Pair<String, String>> =
        (projections + launchable.filter { it.first == self } + home + launchable.sortedBy { it.second.lowercase() }).distinctBy { it.first }

    /** Le choix en quelques mots : nommé tant que c'est court (deux noms au plus), compté sinon. */
    fun summary(ticked: Set<String>, candidates: List<Pair<String, String>>, everywhere: String, nowhere: String,
                except: (String) -> String, count: (Int) -> String): String {
        val (oui, non) = candidates.partition { it.first in ticked }
        fun noms(l: List<Pair<String, String>>) = l.joinToString(", ") { it.second }
        return when {
            non.isEmpty() -> everywhere
            oui.isEmpty() -> nowhere
            oui.size <= NOMMEES && oui.size <= non.size -> noms(oui)
            non.size <= NOMMEES -> except(noms(non))
            else -> count(oui.size)
        }
    }

    private const val NOMMEES = 2
}
