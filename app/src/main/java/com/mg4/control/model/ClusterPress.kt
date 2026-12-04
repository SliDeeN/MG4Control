package com.mg4.control.model

/**
 * Clic central du joystick droit sur un module de l'écran conducteur (issue #295, 2026-12-03). Une fois
 * le joystick basculé sur l'écran conducteur, la voiture ne fait rien de ce clic sur les onglets
 * Navigation et Musique (vu par l'utilisateur) : chaque module y attache une action pour l'appui court
 * et une pour l'appui long. Sans réglage, l'appui court passe à la vue suivante du module et l'appui
 * long ouvre son détail sur l'écran central. Kotlin pur.
 */
enum class ClusterPressKind(val key: String) {
    NONE("none"),
    /** La vue suivante du module ([ClusterModuleViews.next]). */
    VIEW("view"),
    /** Le détail sur l'écran central : pop-up des pneus, Statistiques, pop-up de charge. */
    DETAIL("detail"),
    /** Les compteurs de trajet du module à zéro, après un second appui ([ClusterResetConfirm]). */
    RESET("reset"),
    /** Un raccourci MG4Control ([action] = nom de `ShortcutAction`). */
    SHORTCUT("shortcut"),
}

data class ClusterPress(
    val kind: ClusterPressKind,
    /** Nom du `ShortcutAction` pour [ClusterPressKind.SHORTCUT]. */
    val action: String? = null,
    /** Raccourci perso ou automatisation choisis, pour les actions qui en demandent un. */
    val customId: String? = null,
    /**
     * Blocs visés par « Vue suivante » et « Remise à zéro » (refonte du 2026-12-04) : [ClusterPressTargets.GAUGE]
     * ou le rang d'une case (« 0 » à « 3 »). `null` = les blocs d'avant la refonte ([ClusterPressTargets.resolve]).
     */
    val targets: List<String>? = null,
) {
    fun encode(): String = when {
        kind == ClusterPressKind.SHORTCUT -> listOfNotNull(kind.key, action, customId).joinToString(SEP)
        targets != null && ClusterPressTargets.aims(kind) -> kind.key + CIBLES + targets.joinToString(",")
        else -> kind.key
    }

    companion object {
        private const val SEP = ":"
        private const val CIBLES = "/"
        val DEFAULT_SHORT = ClusterPress(ClusterPressKind.VIEW)
        val DEFAULT_LONG = ClusterPress(ClusterPressKind.DETAIL)

        /** [s] illisible ou absent : [defaut]. */
        fun decode(s: String?, defaut: ClusterPress): ClusterPress {
            if (s == null) return defaut
            val parts = s.split(SEP, limit = 3)
            val tete = parts[0].split(CIBLES, limit = 2)
            val kind = ClusterPressKind.entries.firstOrNull { it.key == tete[0] } ?: return defaut
            if (kind != ClusterPressKind.SHORTCUT) {
                val cibles = tete.getOrNull(1)?.takeIf { ClusterPressTargets.aims(kind) }
                    ?.split(",")?.filter { ClusterPressTargets.valid(it) }
                return ClusterPress(kind, targets = cibles)
            }
            val action = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return defaut
            return ClusterPress(kind, action, parts.getOrNull(2)?.takeIf { it.isNotBlank() })
        }

        fun of(d: ClusterModuleDef, long: Boolean): ClusterPress =
            if (long) decode(d.pressLong, DEFAULT_LONG) else decode(d.pressShort, DEFAULT_SHORT)

        /** Valeur à enregistrer : `null` pour l'action par défaut, pour que rien ne change chez qui n'y touche pas. */
        fun store(p: ClusterPress, long: Boolean): String? = p.encode().takeIf { p != (if (long) DEFAULT_LONG else DEFAULT_SHORT) }
    }
}

/**
 * Les blocs d'un module que « Vue suivante » et « Remise à zéro » peuvent viser (refonte du 2026-12-04,
 * maquette validée) : la jauge ([GAUGE]) et les cases d'information, par leur rang (« 0 » à « 3 »).
 */
object ClusterPressTargets {
    const val GAUGE = "g"

    /** L'action vise-t-elle des blocs ? */
    fun aims(kind: ClusterPressKind) = kind == ClusterPressKind.VIEW || kind == ClusterPressKind.RESET

    fun valid(key: String) = key == GAUGE || index(key) != null

    /** Rang de la case visée, `null` pour la jauge. */
    fun index(key: String): Int? = key.toIntOrNull()?.takeIf { it in 0 until ClusterLayouts.SLOTS }

    /**
     * Blocs que [kind] peut viser sur [d], dans l'ordre de l'écran. Jauge : sa vue (distance du graphique,
     * unité de consommation, unité de pression) ; sa remise à zéro (moyenne et récupération du trajet) sur
     * le module Consommation seulement. Cases : celles des compteurs de trajet (période, remise à zéro).
     */
    fun eligible(d: ClusterModuleDef, kind: ClusterPressKind): List<String> {
        if (!aims(kind)) return emptyList()
        val module = ClusterModuleDefs.module(d)
        val jauge = when (kind) {
            ClusterPressKind.VIEW -> module == ClusterModule.GRAPH || module == ClusterModule.CONSUMPTION || module == ClusterModule.TYRES
            else -> module == ClusterModule.CONSUMPTION
        }
        val cases = ClusterLayouts.slots(ClusterModuleDefs.layout(d)).withIndex()
            .filter { (_, b) -> b != null && TripPeriod.applies(b.info) }.map { it.index.toString() }
        return (if (jauge) listOf(GAUGE) else emptyList()) + cases
    }

    /**
     * Blocs que [p] touche vraiment. Sans choix ([ClusterPress.targets] `null`), ceux d'avant la refonte, pour que
     * rien ne change chez qui n'y touche pas : la vue de la jauge (sinon les cases), et pour la remise à zéro, tout.
     */
    fun resolve(p: ClusterPress, d: ClusterModuleDef): List<String> {
        val possibles = eligible(d, p.kind)
        val choisis = p.targets ?: when {
            p.kind == ClusterPressKind.VIEW && GAUGE in possibles -> listOf(GAUGE)
            else -> possibles
        }
        return possibles.filter { it in choisis }
    }
}

/** Ce que change « Vue suivante » sur les blocs visés. */
object ClusterModuleViews {

    /**
     * Le module après l'appui ([def], à enregistrer : distance du graphique, unité, périodes des cases), plus
     * l'unité de pression des pneus ([pression], réglage commun) et la période donnée aux cases ([periode]).
     */
    data class Suite(
        val def: ClusterModuleDef,
        val pression: TyrePressure.PressureUnit? = null,
        val periode: TripPeriod? = null,
    )

    val GRAPH_KM = listOf(20, 50, 100)
    private const val GRAPH_KM_DEFAUT = 50

    fun nextFor(d: ClusterModuleDef, pression: TyrePressure.PressureUnit, cibles: List<String>): Suite {
        var def = d
        var unitePneus: TyrePressure.PressureUnit? = null
        if (ClusterPressTargets.GAUGE in cibles) when (ClusterModuleDefs.module(d)) {
            ClusterModule.GRAPH -> {
                val i = GRAPH_KM.indexOf(d.graphKm ?: GRAPH_KM_DEFAUT).coerceAtLeast(0)
                def = def.copy(graphKm = GRAPH_KM[(i + 1) % GRAPH_KM.size])
            }
            ClusterModule.CONSUMPTION -> {
                val u = ConsumptionUnit.entries
                def = def.copy(unit = u[(u.indexOf(ConsumptionUnit.fromKey(d.unit)) + 1) % u.size].key)
            }
            ClusterModule.TYRES -> {
                val u = TyrePressure.PressureUnit.entries
                unitePneus = u[(u.indexOf(pression) + 1) % u.size]
            }
            ClusterModule.POWER -> Unit
        }
        // Cases visées : la période suivante de la première, donnée à toutes (comme avant la refonte).
        val disposition = ClusterModuleDefs.layout(def)
        val cases = ClusterLayouts.slots(disposition)
        val rangs = cibles.mapNotNull { ClusterPressTargets.index(it) }
            .filter { cases.getOrNull(it)?.let { b -> TripPeriod.applies(b.info) } == true }
        var periode: TripPeriod? = null
        if (rangs.isNotEmpty()) {
            val p = TripPeriod.entries
            val suivante = p[(p.indexOf(TripPeriod.of(cases[rangs.first()]!!.period)) + 1) % p.size]
            periode = suivante
            val nouvelles = cases.mapIndexed { i, b -> if (b != null && i in rangs) b.copy(period = TripPeriod.keyOf(suivante)) else b }
            def = def.copy(layout = disposition.copy(slots = nouvelles))
        }
        return Suite(def, unitePneus, periode)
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
