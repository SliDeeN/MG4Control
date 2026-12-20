package com.mg4.control.model

/**
 * Modules de l'écran conducteur créés par l'utilisateur (2026-11-20, prototype validé) : une
 * bibliothèque commune à tous les profils, et pour chaque profil une liste ordonnée de modules par
 * onglet (Navigation, Musique). Le premier s'affiche ; le joystick droit passe au suivant ou au
 * précédent ([ClusterJoystick], [ClusterRotation]).
 *
 * Un module porte tout ce qui le dessine : ce qu'il montre au centre ([type] : consommation,
 * puissance, pneus), son style, son unité de consommation et sa disposition (cases, place de la
 * jauge, épaisseur, couleurs…). Kotlin pur.
 */
data class ClusterModuleDef(
    val id: String,
    val name: String,
    /** Clé de [ClusterModule]. */
    val type: String = ClusterModule.CONSUMPTION.key,
    /** Clé de [ClusterGaugeStyle] ; `null` = dynamique. */
    val style: String? = null,
    /** Clé de [ConsumptionUnit] ; `null` = Wh/km. */
    val unit: String? = null,
    /** `null` = la disposition par défaut de son type ([ClusterModuleDefs.layout]). */
    val layout: ClusterLayout? = null,
    /** Graphique (issue #217) : clé de [ClusterHistory.Info] ; `null` = consommation. */
    val graphInfo: String? = null,
    /** Graphique : distance montrée, 20, 50 ou 100 km ; `null` = 50. */
    val graphKm: Int? = null,
    /** Graphique : une courbe au lieu des barres. */
    val graphLine: Boolean? = null,
    /** Graphique : ligne de la moyenne ; `null` = affichée. */
    val graphAverage: Boolean? = null,
    /** Graphique : lignes du minimum et du maximum ; `null` = affichées (2026-11-20). */
    val graphMinMax: Boolean? = null,
    /** Graphique : couleur des barres hors consommation et récupération ; `null` = gris clair. */
    val graphColor: Int? = null,
    /** Graphique : nombre de points au plus, 10 à 50 ; `null` = 50 (2026-11-20). */
    val graphPoints: Int? = null,
    /** Clic central du joystick, appui court ([ClusterPress.encode], issue #295) ; `null` = vue suivante. */
    val pressShort: String? = null,
    /** Clic central du joystick, appui long ; `null` = ouvrir le détail. */
    val pressLong: String? = null,
)

object ClusterModuleDefs {

    /**
     * « Page d'origine » (2026-12-05, maquette validée) : une entrée des listes d'onglet, pas un module de la
     * bibliothèque. Choisie, elle ne dessine rien — la fenêtre devient transparente et l'affichage de la
     * voiture (navigation, musique) reparaît dessous — mais compte comme un cran du joystick.
     */
    const val NATIVE_ID = "@native"
    val NATIVE = ClusterModuleDef(NATIVE_ID, "", type = "native")

    fun isNative(d: ClusterModuleDef?): Boolean = d?.id == NATIVE_ID

    /**
     * Pendant une session Android Auto avec MG4Link (2026-12-20, sa décision) : la page d'origine — appelée
     * comme l'onglet, Navigation ou Musique — s'ajoute en dernier à [liste] si elle n'y est pas déjà ; placée
     * par l'utilisateur, sa place est gardée. Elle laisse la place à MG4Link (sa carte, sa page musique).
     */
    fun withTabPage(liste: List<ClusterModuleDef>, tab: ClusterTab, mg4link: Boolean): List<ClusterModuleDef> =
        if (mg4link && (tab == ClusterTab.NAVIGATION || tab == ClusterTab.MEDIA) && liste.none(::isNative)) liste + NATIVE else liste

    /** Ce qu'il faut dessiner pour [d] : son type, ou `null` pour la page d'origine (et sans module). */
    fun drawn(d: ClusterModuleDef?): ClusterModule? = d?.takeUnless(::isNative)?.let(::module)

    fun module(d: ClusterModuleDef): ClusterModule = ClusterModule.fromKey(d.type)

    /** Disposition d'un module : la sienne, sinon celle d'avant ; les pneus, sans case (tout le carré). */
    fun layout(d: ClusterModuleDef): ClusterLayout = forType(d.layout ?: defaultLayout(module(d), d.style, d.unit), module(d))

    /** [l] avec ou sans jauge, selon le type du module : lui seul décide, quoi qu'il y ait d'enregistré. */
    private fun forType(l: ClusterLayout, type: ClusterModule): ClusterLayout {
        val sans = if (type == ClusterModule.INFOS) true else null
        return if (l.noGauge == sans) l else l.copy(noGauge = sans)
    }

    fun defaultLayout(type: ClusterModule, style: String? = null, unit: String? = null): ClusterLayout {
        val autour = ClusterLayouts.defaults(ClusterConfig(style = style, unit = unit))
        return when (type) {
            ClusterModule.TYRES -> ClusterLayout(gauge = ClusterLayouts.GAUGE_MIDDLE, slots = List(ClusterLayouts.SLOTS) { null })
            ClusterModule.INFOS -> autour.copy(slots = autour.slots.orEmpty() + ClusterLayouts.defaultCenter(), noGauge = true)
            else -> autour
        }
    }

    /**
     * [d] avec un autre centre. Ses cases restent, celles du centre comprises : on les retrouve en revenant sans
     * jauge (2026-12-12, sa demande). Sans jauge et rien au centre : quatre informations d'office. Vers une jauge
     * et rien autour : les cases par défaut de la jauge ; vers les pneus, rien n'est ajouté.
     */
    fun withType(d: ClusterModuleDef, type: ClusterModule): ClusterModuleDef {
        val l = layout(d)
        val cases = ClusterLayouts.allSlots(l)
        val autour = cases.take(ClusterLayouts.SLOTS)
        val centre = cases.drop(ClusterLayouts.SLOTS)
        val nouvelle = when {
            type == ClusterModule.INFOS ->
                if (centre.any { it != null }) l else l.copy(slots = autour + ClusterLayouts.defaultCenter())
            type == ClusterModule.TYRES || autour.any { it != null } -> l
            else -> defaultLayout(type, d.style, d.unit).let { it.copy(slots = ClusterLayouts.stored(it.slots.orEmpty() + centre)) }
        }
        return d.copy(type = type.key, layout = forType(nouvelle, type))
    }

    /**
     * Réglages équivalents pour dessiner un module avec le code d'avant (aperçu, combiné) : style,
     * unité et disposition du module, le reste — puissance maxi, actualisation, animation — de [commun].
     */
    fun asConfig(d: ClusterModuleDef, commun: ClusterConfig = ClusterConfig()): ClusterConfig =
        commun.copy(style = d.style, unit = d.unit, layout = layout(d), layoutMedia = null)

    /** Modules de [tab] pour ces réglages de profil, dans l'ordre, page d'origine comprise ; les identifiants perdus sont écartés. */
    fun listFor(c: ClusterConfig, tab: ClusterTab, library: List<ClusterModuleDef>): List<ClusterModuleDef> =
        ids(c, tab).mapNotNull { id -> if (id == NATIVE_ID) NATIVE else library.firstOrNull { it.id == id } }

    fun ids(c: ClusterConfig, tab: ClusterTab): List<String> = when (tab) {
        ClusterTab.NAVIGATION -> c.navModules.orEmpty()
        ClusterTab.MEDIA -> c.mediaModules.orEmpty()
        else -> emptyList()
    }

    fun withIds(c: ClusterConfig, tab: ClusterTab, ids: List<String>): ClusterConfig = when (tab) {
        ClusterTab.NAVIGATION -> c.copy(navModules = ids)
        ClusterTab.MEDIA -> c.copy(mediaModules = ids)
        else -> c
    }

    /** Le module retiré de toutes les listes (suppression). */
    fun without(c: ClusterConfig, id: String): ClusterConfig =
        c.copy(navModules = c.navModules?.filter { it != id }, mediaModules = c.mediaModules?.filter { it != id })

    /** La liste avec l'élément [i] déplacé de [delta] (−1 = avancer, +1 = reculer) ; inchangée en bout de liste. */
    fun move(ids: List<String>, i: Int, delta: Int): List<String> {
        val j = i + delta
        if (i !in ids.indices || j !in ids.indices) return ids
        return ids.toMutableList().also { val x = it[i]; it[i] = it[j]; it[j] = x }
    }

    /**
     * Reprise des réglages d'avant (une fois) : pour chaque profil et chaque onglet qui avait un
     * module, un module de la bibliothèque — type, style, unité et disposition de cet onglet. Deux
     * onglets ou profils identiques partagent le même module. Les noms viennent de [nom] (le type),
     * numérotés s'il y en a plusieurs du même type. Rien ne change à l'écran.
     *
     * @return la bibliothèque et les réglages de chaque profil avec leurs listes, dans le même ordre
     */
    fun migrate(
        configs: List<ClusterConfig>, newId: () -> String, nom: (ClusterModule) -> String,
    ): Pair<List<ClusterModuleDef>, List<ClusterConfig>> {
        val biblio = mutableListOf<ClusterModuleDef>()
        val repris = configs.map { c ->
            fun pour(tab: ClusterTab): List<String> {
                val type = moduleOf(c, tab) ?: return emptyList()
                val brouillon = ClusterModuleDef("", "", type.key, c.style, c.unit, ClusterLayouts.of(c, tab))
                val meme = biblio.firstOrNull { it.copy(id = "", name = "") == brouillon }
                if (meme != null) return listOf(meme.id)
                val deja = biblio.count { it.type == type.key }
                val def = brouillon.copy(id = newId(), name = nom(type) + if (deja > 0) " ${deja + 1}" else "")
                biblio += def
                return listOf(def.id)
            }
            c.copy(navModules = c.navModules ?: pour(ClusterTab.NAVIGATION), mediaModules = c.mediaModules ?: pour(ClusterTab.MEDIA))
        }
        return biblio to repris
    }

    /** Le module d'avant de [tab] (avant la bibliothèque) : « none » ou absent = aucun. */
    private fun moduleOf(c: ClusterConfig, tab: ClusterTab): ClusterModule? {
        val key = when (tab) { ClusterTab.NAVIGATION -> c.navigation; ClusterTab.MEDIA -> c.media; else -> null }
        return ClusterModule.entries.firstOrNull { it.key == key }
    }
}

/**
 * Module affiché par profil et par onglet (2026-11-20). En mémoire :
 * un redémarrage de l'écran repart du premier. Changer de profil montre le module où ce profil en
 * était — le premier la première fois. Kotlin pur ; l'appelant synchronise.
 */
class ClusterRotation {
    private val rangs = HashMap<String, Int>()

    private fun cle(profil: String?, tab: ClusterTab) = "${profil ?: "-"}:${tab.name}"

    /** Rang du module à montrer parmi [taille] ; 0 sans liste. */
    fun index(profil: String?, tab: ClusterTab, taille: Int): Int =
        if (taille <= 0) 0 else (rangs[cle(profil, tab)] ?: 0).mod(taille)

    /** Avance de [pas] (1 suivant, −1 précédent), en boucle ; renvoie le nouveau rang. */
    fun step(profil: String?, tab: ClusterTab, taille: Int, pas: Int): Int {
        if (taille <= 0) return 0
        val n = (index(profil, tab, taille) + pas).mod(taille)
        rangs[cle(profil, tab)] = n
        return n
    }

    fun reset() = rangs.clear()
}
