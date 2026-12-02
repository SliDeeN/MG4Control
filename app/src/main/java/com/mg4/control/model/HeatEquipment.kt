package com.mg4.control.model

/**
 * Sièges et volant chauffants DÉCLARÉS par la voiture (2026-11-30) : un même firmware équipe des voitures
 * qui en ont et d'autres qui n'en ont pas (SWI69 Standard et Luxury ; des Standard livrées avec).
 *
 * Se fier à une lecture de niveau ne suffit pas : essayé le 2026-10-30, SWI69 répond à ces lectures même
 * sans l'équipement. Ici, ce sont les règles de l'écran Clim d'origine de chaque famille, décodées :
 *
 * - A9 (`HVAC_eh32`, SWI69/131/132/173) : sièges d'après 0x21704202 ; volant si 0x21704211 vaut 0 — code
 *   d'option F12H, « F12X » = 1 = sans — et si le modèle est dans sa liste, où SWI173 n'est pas.
 * - Ancien SDK (SWI133/68/165) : sièges masqués si 0x21704202 vaut 2 ; volant masqué si le module de
 *   touches 0x21704246 vaut 1. Illisible : affichés, comme l'écran d'origine et comme avant.
 */
data class HeatEquipment(val seats: Seats, val wheel: Boolean) {

    enum class Seats {
        NONE,
        /** L'écran d'origine (A9) n'y montre qu'allumé ou éteint. */
        ON_OFF,
        /** Trois niveaux. */
        LEVELS
    }

    enum class Family { A9, A9_NO_WHEEL, OLD_SDK, NONE }

    /** Premier octet de chaque propriété de configuration ; `null` = illisible. */
    data class Bytes(val seats: Int? = null, val wheel: Int? = null, val keys: Int? = null)

    companion object {
        val NONE = HeatEquipment(Seats.NONE, false)

        fun of(family: Family, b: Bytes): HeatEquipment = when (family) {
            Family.A9, Family.A9_NO_WHEEL -> HeatEquipment(
                seats = when (b.seats?.and(0xff)) {
                    null, SEATS_NONE, NOT_SET -> Seats.NONE
                    SEATS_LEVELS -> Seats.LEVELS
                    else -> Seats.ON_OFF
                },
                wheel = family == Family.A9 && b.wheel == WHEEL_HEATED,
            )
            Family.OLD_SDK -> HeatEquipment(
                seats = if (b.seats == SEATS_NONE) Seats.NONE else Seats.LEVELS,
                wheel = b.keys != KEYS_NO_WHEEL_HEAT,
            )
            Family.NONE -> NONE
        }

        private const val SEATS_NONE = 2
        private const val SEATS_LEVELS = 4
        private const val NOT_SET = 0xff
        private const val WHEEL_HEATED = 0
        private const val KEYS_NO_WHEEL_HEAT = 1
    }
}
