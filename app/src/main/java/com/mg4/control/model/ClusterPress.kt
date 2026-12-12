package com.mg4.control.model

/**
 * Clic central du joystick droit sur un module de l'écran conducteur (issue #295, 2026-12-03). Une fois
 * le joystick basculé sur l'écran conducteur, la voiture ne fait rien de ce clic sur les onglets
 * Navigation et Musique (vu par l'utilisateur) : chaque module y attache une action pour l'appui court
 * et une pour l'appui long. Repris de zéro le 2026-12-04, une fonction à la fois (sa décision) : seules
 * « Vue suivante » et « Remise à zéro » restent ; le détail et le raccourci sont retirés en attendant.
 * Sans réglage, aucun des deux appuis ne fait rien. Kotlin pur.
 */
enum class ClusterPressKind(val key: String) {
    NONE("none"),
    /** La vue suivante du graphique ([ClusterModuleViews.next]). */
    VIEW("view"),
    /** Les informations choisies à zéro, après un second appui ([ClusterResetConfirm]). */
    RESET("reset"),
}

data class ClusterPress(
    val kind: ClusterPressKind,
    /**
     * Informations remises à zéro ([ClusterPressTargets.GAUGE] pour l'information principale, ou le rang d'une
     * case, « 0 » à « 9 ») ; `null` = toutes celles possibles ([ClusterPressTargets.resolve]).
     */
    val targets: List<String>? = null,
) {
    fun encode(): String =
        if (targets != null && ClusterPressTargets.aims(kind)) kind.key + CIBLES + targets.joinToString(",") else kind.key

    companion object {
        private const val CIBLES = "/"
        /** Aucune action tant qu'on n'en règle pas, ni au court ni au long (2026-12-04, sa demande). */
        val DEFAULT_SHORT = ClusterPress(ClusterPressKind.NONE)
        val DEFAULT_LONG = ClusterPress(ClusterPressKind.NONE)

        /** [s] illisible, absent ou retiré (détail, raccourci d'une beta précédente) : [defaut]. */
        fun decode(s: String?, defaut: ClusterPress): ClusterPress {
            if (s == null) return defaut
            val tete = s.split(CIBLES, limit = 2)
            val kind = ClusterPressKind.entries.firstOrNull { it.key == tete[0] } ?: return defaut
            val cibles = tete.getOrNull(1)?.takeIf { ClusterPressTargets.aims(kind) }
                ?.split(",")?.filter { ClusterPressTargets.valid(it) }
            return ClusterPress(kind, targets = cibles)
        }

        /** L'action réglée ; une « Vue suivante » réglée sur un module qui n'en a plus ne fait rien. */
        fun of(d: ClusterModuleDef, long: Boolean): ClusterPress {
            val p = if (long) decode(d.pressLong, DEFAULT_LONG) else decode(d.pressShort, DEFAULT_SHORT)
            return if (p.kind == ClusterPressKind.VIEW && !ClusterModuleViews.hasView(d)) ClusterPress(ClusterPressKind.NONE) else p
        }

        /** Valeur à enregistrer : `null` pour l'action par défaut, pour que rien ne change chez qui n'y touche pas. */
        fun store(p: ClusterPress, long: Boolean): String? = p.encode().takeIf { p != (if (long) DEFAULT_LONG else DEFAULT_SHORT) }
    }
}

/**
 * Les blocs d'un module que « Vue suivante » et « Remise à zéro » peuvent viser (refonte du 2026-12-04,
 * maquette validée) : la jauge ([GAUGE]) et les cases d'information, par leur rang (« 0 » à « 9 »).
 */
object ClusterPressTargets {
    const val GAUGE = "g"

    /** Seule la remise à zéro vise des informations (2026-12-04 : « Vue suivante » agit sur l'information principale). */
    fun aims(kind: ClusterPressKind) = kind == ClusterPressKind.RESET

    fun valid(key: String) = key == GAUGE || index(key) != null

    /** Rang de la case visée, `null` pour l'information principale. */
    fun index(key: String): Int? = key.toIntOrNull()?.takeIf { it in 0 until ClusterLayouts.ALL_SLOTS }

    /**
     * Informations que la remise à zéro peut viser sur [d], dans l'ordre de l'écran : l'information principale
     * du module Consommation (moyenne et récupération du trajet), et les cases des compteurs de trajet.
     */
    fun eligible(d: ClusterModuleDef, kind: ClusterPressKind): List<String> {
        if (!aims(kind)) return emptyList()
        val principale = ClusterModuleDefs.module(d) == ClusterModule.CONSUMPTION
        val cases = ClusterLayouts.slots(ClusterModuleDefs.layout(d)).withIndex()
            .filter { (_, b) -> b != null && TripPeriod.applies(b.info) }.map { it.index.toString() }
        return (if (principale) listOf(GAUGE) else emptyList()) + cases
    }

    /** Informations que [p] remet vraiment à zéro ; sans choix enregistré, toutes celles possibles. */
    fun resolve(p: ClusterPress, d: ClusterModuleDef): List<String> {
        val possibles = eligible(d, p.kind)
        val choisis = p.targets ?: possibles
        return possibles.filter { it in choisis }
    }
}

/**
 * « Vue suivante » (2026-12-04, sa décision) : la distance du graphique seule (20 → 50 → 100 km). L'unité de
 * pression et celle de consommation sont des préférences qu'on règle une fois ; la puissance n'a pas d'autre vue.
 */
object ClusterModuleViews {

    val GRAPH_KM = listOf(20, 50, 100)
    private const val GRAPH_KM_DEFAUT = 50

    fun hasView(d: ClusterModuleDef): Boolean = ClusterModuleDefs.module(d) == ClusterModule.GRAPH

    /** Le module après l'appui, à enregistrer ; inchangé s'il n'a pas de vue suivante. */
    fun next(d: ClusterModuleDef): ClusterModuleDef {
        if (!hasView(d)) return d
        val i = GRAPH_KM.indexOf(d.graphKm ?: GRAPH_KM_DEFAUT).coerceAtLeast(0)
        return d.copy(graphKm = GRAPH_KM[(i + 1) % GRAPH_KM.size])
    }
}

/**
 * Remises à zéro par bloc (refonte du 2026-12-04) : ce que comptait la période d'un bloc à l'instant de la
 * remise, retranché ensuite à ce bloc seul. Une remise tombe quand le bloc change de période, ou quand sa
 * période repart d'elle-même ([dropPeriod]). Clé : [key] (module et bloc). Kotlin pur.
 */
class ClusterBlockResets {
    data class Entry(val period: TripPeriod, val base: TripTotals)

    private val remises = HashMap<String, Entry>()

    fun set(key: String, period: TripPeriod, total: TripTotals) { remises[key] = Entry(period, total) }

    /** Le compte retenu pour [key] sur [period], `null` si aucune remise ne vaut. */
    fun of(key: String, period: TripPeriod): TripTotals? = remises[key]?.takeIf { it.period == period }?.base

    fun apply(key: String, period: TripPeriod, total: TripTotals): TripTotals = of(key, period)?.let { total - it } ?: total

    fun dropPeriod(period: TripPeriod) { remises.values.removeAll { it.period == period } }

    /** Recopie dans [cible] les remises de la période [period]. */
    fun copyTo(cible: ClusterBlockResets, period: TripPeriod) {
        remises.forEach { (k, e) -> if (e.period == period) cible.set(k, e.period, e.base) }
    }

    fun clear() = remises.clear()

    fun isEmpty() = remises.isEmpty()

    /** Une ligne par remise : clé, période, kWh, kWh récupérés, km, ms. */
    fun encode(): String = remises.entries.joinToString("\n") { (k, e) ->
        listOf(k, e.period.key, e.base.consumedKwh, e.base.regenKwh, e.base.km, e.base.readyMs).joinToString("\t")
    }

    companion object {
        fun key(moduleId: String, target: String) = "$moduleId#$target"

        fun decode(s: String?): ClusterBlockResets = ClusterBlockResets().apply {
            s?.lineSequence()?.forEach { ligne ->
                val c = ligne.split("\t")
                if (c.size != 6) return@forEach
                val p = TripPeriod.entries.firstOrNull { it.key == c[1] } ?: return@forEach
                val t = runCatching { TripTotals(c[2].toDouble(), c[3].toDouble(), c[4].toDouble(), c[5].toLong()) }.getOrNull()
                    ?: return@forEach
                set(c[0], p, t)
            }
        }
    }
}

/**
 * Le clic central du joystick ([CENTER]) : `false` pour un appui court, au relâchement ; `true` pour un appui
 * long, dès que la voiture le signale (une fois par appui). Le relâchement qui suit un appui long ne compte
 * pas, et le même relâchement reçu deux fois non plus.
 */
class ClusterCenterPress {
    private var long = false
    private var derniereMs = Long.MIN_VALUE / 2

    fun press(keyCode: Int, down: Boolean, longPress: Boolean, nowMs: Long): Boolean? {
        if (keyCode != CENTER) return null
        if (longPress) {
            if (long) return null
            long = true
            return true
        }
        if (down) { long = false; return null }
        if (long) { long = false; return null }
        val double = nowMs - derniereMs < ClusterJoystick.DOUBLON_MS
        derniereMs = nowMs
        return if (double) null else false
    }

    companion object {
        const val CENTER = 301
        fun handles(keyCode: Int) = keyCode == CENTER
    }
}

/**
 * À qui revient le clic central du joystick (issue #295). Au module affiché sur l'écran conducteur quand le
 * joystick commande l'écran conducteur, sur les onglets Navigation et Musique, sans fiche du Garde-voiture
 * ni charge à sa place ([busy]). La capture avancée des touches lui laisse alors la touche, s'il a une
 * action à faire (2026-12-04 : un raccourci AA/CarPlay réglé sur l'appui long passait avant la remise à zéro).
 */
object ClusterCenterRoute {
    fun takes(mode: Int?, tab: ClusterTab?, def: ClusterModuleDef?, busy: Boolean): Boolean =
        mode == ClusterJoystick.MODE_CLUSTER && (tab == ClusterTab.NAVIGATION || tab == ClusterTab.MEDIA) && def != null &&
            !ClusterModuleDefs.isNative(def) && !busy

    fun claimsKey(mode: Int?, tab: ClusterTab?, def: ClusterModuleDef?, busy: Boolean): Boolean =
        takes(mode, tab, def, busy) && def != null &&
            (ClusterPress.of(def, long = false).kind != ClusterPressKind.NONE || ClusterPress.of(def, long = true).kind != ClusterPressKind.NONE)
}

/** Remise à zéro : un premier appui arme, un second sur le même module dans les [DELAI_MS] la fait. */
class ClusterResetConfirm {
    private var module: String? = null
    private var armeMs = 0L

    /** `true` : confirmée, à faire maintenant ; `false` : armée (ou réarmée), demander un second appui. */
    fun press(moduleId: String, nowMs: Long): Boolean {
        val confirme = module == moduleId && nowMs - armeMs <= DELAI_MS
        if (confirme) { module = null; return true }
        module = moduleId
        armeMs = nowMs
        return false
    }

    companion object { const val DELAI_MS = 3_000L }
}
