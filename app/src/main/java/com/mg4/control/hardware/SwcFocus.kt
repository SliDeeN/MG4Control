package com.mg4.control.hardware

import com.mg4.control.util.FirmwareInfo

/**
 * Ce que commande le joystick droit du volant (2026-11-29), en **lecture seule** : 0 les médias, 1 l'écran
 * conducteur, 2 la clim. SystemUI le lit avant d'agir sur les touches 297-301, et l'application SAIC du
 * combiné n'agit qu'à 1 (décompilées, SWI133 et même famille) ; présent dans le CarService des cinq
 * extractions (SWI69, SWI131, SWI132, SWI133, SWI173).
 *
 * Hors du fil principal : appels binder.
 */
object SwcFocus {

    /** `SWC_FUNCTION_CHANGE_SWA`. */
    const val PROP_MODE = 0x21407b14
    /** Le même signal dans la table de l'ancien SDK, relevé 0 et 2 sur SWI133 (2026-06-13). */
    const val VPM_MODE = 0x7010001
    /** `IPK_FOCUS_AREA` : 2 = zone droite du combiné, celle de nos modules ; pour le journal seulement. */
    const val PROP_ZONE = 0x21407b09

    private const val AREA_GLOBAL = 0x1000000

    /** Ce qui a été lu : le [mode] retenu, et le détail pour le journal. */
    class Lecture(val mode: Int?, val detail: String)

    /** [avecZone] : la zone ne sert qu'au journal ; la capture des touches, pressée, s'en passe. */
    fun lire(avecZone: Boolean = true): Lecture {
        val cpm0 = cpm(PROP_MODE, 0)
        val cpmG = cpm(PROP_MODE, AREA_GLOBAL)
        val vpm = if (FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI133)
            MG4Hardware.vpmIntForProbe(VPM_MODE).takeIf { it >= 0 } else null
        val zone = if (avecZone) cpm(PROP_ZONE, AREA_GLOBAL) ?: cpm(PROP_ZONE, 0) else null
        return Lecture(mode(listOf(vpm, cpm0, cpmG)), "mode ${vpm ?: "-"}/${cpm0 ?: "-"}/${cpmG ?: "-"} (VPM/CPM 0/CPM G), zone ${zone ?: "-"}")
    }

    /**
     * Une voie qui ne connaît pas le signal peut répondre 0 (déjà vu pour l'allumage sur SWI133) : une
     * valeur non nulle l'emporte donc. Hors de 0..2, ce n'en est pas une.
     */
    fun mode(lues: List<Int?>): Int? {
        val valides = lues.filterNotNull().filter { it in 0..2 }
        return valides.firstOrNull { it != 0 } ?: valides.firstOrNull()
    }

    private fun cpm(id: Int, zone: Int): Int? {
        val manager = MG4Hardware.carPropertyManager() ?: return null
        return runCatching {
            manager.javaClass.getMethod("getIntProperty", Int::class.java, Int::class.java).invoke(manager, id, zone) as? Int
        }.getOrNull()?.takeIf { it >= 0 }
    }
}
