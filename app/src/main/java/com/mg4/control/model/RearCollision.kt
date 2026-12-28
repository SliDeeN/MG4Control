package com.mg4.control.model

import com.mg4.control.util.FirmwareInfo.Gen

/**
 * Alerte de collision arrière, « Rear Collision Warning » (issue #334) : ce que valent les codes de la voiture.
 * Une seule propriété derrière tous les firmwares, AAD_RCW_SEL 0x2140a178 (relevé dans les services d'origine le
 * 2026-12-23) ; la voie pour l'atteindre est dans MG4Hardware.
 *
 * Piège : elle ne se relit pas comme elle s'écrit. Lue, 0 = ON et 1 = OFF ; écrite, 2 = ON et 1 = OFF (0 = aucune
 * demande). Réécrire la valeur lue ne remettrait donc pas l'alerte.
 */
object RearCollision {

    enum class State(/** Prévient-elle ? `null` : inconnu. */ val on: Boolean?) {
        ON(true), OFF(false),
        /** L'aide à la conduite arrière entière est coupée dans la voiture : l'alerte ne prévient pas, et ne se règle pas. */
        BLOCKED(false),
        UNKNOWN(null)
    }

    private const val READ_ON = 0
    private const val READ_OFF = 1
    private const val WRITE_ON = 2
    private const val WRITE_OFF = 1

    /** [rdaOn] : l’aide arrière est-elle allumée ? Illisible (`null`), on ne bloque rien. */
    fun state(raw: Int, rdaOn: Boolean?): State = when {
        rdaOn == false -> State.BLOCKED
        raw == READ_ON -> State.ON
        raw == READ_OFF -> State.OFF
        else -> State.UNKNOWN
    }

    fun code(on: Boolean): Int = if (on) WRITE_ON else WRITE_OFF

    /** L'interrupteur général de l'aide arrière (RDA) : 1 = ON, 0 = OFF sur A9 ; l'inverse ailleurs. */
    fun rdaOn(a9: Boolean, raw: Int): Boolean? = when (raw) {
        0 -> !a9
        1 -> a9
        else -> null
    }

    /**
     * Voiture équipée, d'après l'octet BLIS 0x21704222 ([code], `null` = jamais lu) : la règle de l'écran
     * d'origine, différente selon le firmware. Sans ce contrôle, une voiture qui n'a pas l'alerte peut lire
     * 0, donc « ON ».
     */
    fun equipped(gen: Gen, code: Int?): Boolean = when (gen) {
        Gen.SWI68, Gen.SWI165 -> code == 6
        Gen.SWI69, Gen.SWI131, Gen.SWI132 -> code == 14
        Gen.SWI133 -> code != null && code != 2
        Gen.UNKNOWN -> false
    }
}
