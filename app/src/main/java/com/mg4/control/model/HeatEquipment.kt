package com.mg4.control.model

/**
 * Sièges et volant chauffants DÉCLARÉS par la voiture (SWI69, 2026-11-30) : le même firmware équipe la
 * Standard, qui n'en a pas, et la Luxury, qui en a.
 *
 * Se fier à une lecture de niveau ne suffit pas : essayé le 2026-10-30, SWI69 répond à ces lectures même
 * sans l'équipement. Ici, c'est la configuration que lit l'écran Clim d'origine (`HVAC_eh32_ll`,
 * décodé) : 0x21704202 pour les sièges, 0x21704211 pour le volant, premier octet.
 */
data class HeatEquipment(val seats: Seats, val wheel: Boolean) {

    enum class Seats {
        NONE,
        /** L'écran d'origine n'y montre qu'allumé ou éteint. */
        ON_OFF,
        /** Trois niveaux. */
        LEVELS
    }

    companion object {
        val NONE = HeatEquipment(Seats.NONE, false)

        /** [seat] et [wheel] : premier octet lu ; `null` = illisible, donc absent. */
        fun decode(seat: Int?, wheel: Int?): HeatEquipment = HeatEquipment(
            seats = when (seat?.and(0xff)) {
                null, SEATS_NONE, NOT_SET -> Seats.NONE
                SEATS_LEVELS -> Seats.LEVELS
                else -> Seats.ON_OFF
            },
            wheel = wheel == WHEEL_HEATED,
        )

        private const val SEATS_NONE = 2
        private const val SEATS_LEVELS = 4
        private const val NOT_SET = 0xff
        private const val WHEEL_HEATED = 0
    }
}
