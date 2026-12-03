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
) {
    fun encode(): String =
        if (kind == ClusterPressKind.SHORTCUT) listOfNotNull(kind.key, action, customId).joinToString(SEP) else kind.key

    companion object {
        private const val SEP = ":"
        val DEFAULT_SHORT = ClusterPress(ClusterPressKind.VIEW)
        val DEFAULT_LONG = ClusterPress(ClusterPressKind.DETAIL)

        /** [s] illisible ou absent : [defaut]. */
        fun decode(s: String?, defaut: ClusterPress): ClusterPress {
            if (s == null) return defaut
            val parts = s.split(SEP, limit = 3)
            val kind = ClusterPressKind.entries.firstOrNull { it.key == parts[0] } ?: return defaut
            if (kind != ClusterPressKind.SHORTCUT) return ClusterPress(kind)
            val action = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return defaut
            return ClusterPress(kind, action, parts.getOrNull(2)?.takeIf { it.isNotBlank() })
        }

        fun of(d: ClusterModuleDef, long: Boolean): ClusterPress =
            if (long) decode(d.pressLong, DEFAULT_LONG) else decode(d.pressShort, DEFAULT_SHORT)

        /** Valeur à enregistrer : `null` pour l'action par défaut, pour que rien ne change chez qui n'y touche pas. */
        fun store(p: ClusterPress, long: Boolean): String? = p.encode().takeIf { p != (if (long) DEFAULT_LONG else DEFAULT_SHORT) }
    }
}

/** Ce que change « Vue suivante » selon le centre du module. */
object ClusterModuleViews {

    sealed class Vue {
        /** Le module modifié, à enregistrer : distance du graphique, unité de consommation. */
        data class Module(val def: ClusterModuleDef) : Vue()
        /** La période de toutes les cases de trajet du module. */
        data class Periode(val def: ClusterModuleDef, val periode: TripPeriod) : Vue()
        /** L'unité de pression des pneus, réglage commun. */
        data class Pression(val unite: TyrePressure.PressureUnit) : Vue()
        /** Rien à changer (puissance sans case de trajet). */
        object Rien : Vue()
    }

    val GRAPH_KM = listOf(20, 50, 100)
    private const val GRAPH_KM_DEFAUT = 50

    fun next(d: ClusterModuleDef, pression: TyrePressure.PressureUnit): Vue = when (ClusterModuleDefs.module(d)) {
        ClusterModule.GRAPH -> {
            val i = GRAPH_KM.indexOf(d.graphKm ?: GRAPH_KM_DEFAUT).coerceAtLeast(0)
            Vue.Module(d.copy(graphKm = GRAPH_KM[(i + 1) % GRAPH_KM.size]))
        }
        ClusterModule.CONSUMPTION -> {
            val u = ConsumptionUnit.entries
            Vue.Module(d.copy(unit = u[(u.indexOf(ConsumptionUnit.fromKey(d.unit)) + 1) % u.size].key))
        }
        ClusterModule.TYRES -> {
            val u = TyrePressure.PressureUnit.entries
            Vue.Pression(u[(u.indexOf(pression) + 1) % u.size])
        }
        ClusterModule.POWER -> periodeSuivante(d)
    }

    private fun periodeSuivante(d: ClusterModuleDef): Vue {
        val disposition = ClusterModuleDefs.layout(d)
        val cases = disposition.slots.orEmpty()
        val premiere = cases.firstOrNull { it != null && TripPeriod.applies(it.info) } ?: return Vue.Rien
        val p = TripPeriod.entries
        val suivante = p[(p.indexOf(TripPeriod.of(premiere.period)) + 1) % p.size]
        val nouvelles = cases.map { b -> if (b != null && TripPeriod.applies(b.info)) b.copy(period = TripPeriod.keyOf(suivante)) else b }
        return Vue.Periode(d.copy(layout = disposition.copy(slots = nouvelles)), suivante)
    }

    /** Périodes que la remise à zéro touche : depuis READY (la jauge), plus celles des cases de trajet. */
    fun periods(d: ClusterModuleDef): Set<TripPeriod> =
        setOf(TripPeriod.READY) + ClusterModuleDefs.layout(d).slots.orEmpty()
            .filter { it != null && TripPeriod.applies(it.info) }.map { TripPeriod.of(it!!.period) }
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
