package com.mg4.control.model

import com.mg4.control.util.FirmwareInfo.Gen

/**
 * Avertissement sonore et vibration de l'assistant de sortie de voie (issue #345) : où la voiture les
 * propose, et ce que valent ses codes. Relevé dans les Réglages véhicule d'origine des sept firmwares
 * (2026-12-31) ; la voie pour les atteindre est dans MG4Hardware.
 */
object LaneWarnings {

    private const val MODE_OFF = 1
    private const val MODE_ALERT = 2

    /**
     * La voiture propose-t-elle ces deux réglages avec ce mode d'assistance (codes de `ElkMode`) ?
     * Jamais assistant coupé ; sur SWI133, en mode Alerte seulement (vérifié en voiture).
     */
    fun offered(gen: Gen, mode: Int): Boolean =
        gen != Gen.UNKNOWN && mode > MODE_OFF && (gen != Gen.SWI133 || mode == MODE_ALERT)

    /** Valeur lue → allumé, coupé, ou `null` (indisponible, réservé, illisible). */
    fun state(gen: Gen, raw: Int?): Boolean? = when (raw) {
        code(gen, true) -> true
        code(gen, false) -> false
        else -> null
    }

    /** 1 = ON, 0 = OFF sur A9 ; 2 = ON, 1 = OFF sur SWI68, SWI165 et SWI133, où 0 veut dire indisponible. */
    fun code(gen: Gen, on: Boolean): Int {
        val a9 = gen == Gen.SWI69 || gen == Gen.SWI131 || gen == Gen.SWI132
        return if (a9) (if (on) 1 else 0) else (if (on) 2 else 1)
    }
}
