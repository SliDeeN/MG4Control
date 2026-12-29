package com.mg4.control.model

import kotlin.math.roundToInt

/**
 * Charge programmée de la voiture (2026-12-29) : une plage, tous les jours, que la voiture garde et applique
 * elle-même, MG4Control éteint compris. [start] et [end] en minutes depuis minuit ; [keepGoing] : « autoriser la
 * poursuite de la charge après l'heure de fin », jusqu'à la limite de charge.
 *
 * Relevé dans les écrans d'origine (`chargesettings` SWI133, `vehiclesettings` SWI68 / 165, `EvCharge` SWI69 / 131 /
 * 132 / 173) : partout les mêmes propriétés du gestionnaire « bms ». L'interrupteur et la poursuite n'en font qu'une
 * ([CONTROL]). Après avoir changé une heure, la voiture d'origine réécrit l'interrupteur : sans quoi l'heure ne serait
 * pas prise — d'où l'ordre de [writes].
 */
data class ChargeSchedule(val on: Boolean, val keepGoing: Boolean, val start: Int, val end: Int) {

    val control: Int get() = if (!on) OFF else if (keepGoing) ON_KEEP_GOING else ON

    /** Durée de la plage. */
    val minutes: Int get() = mod(end - start)
    /** La fin tombe le lendemain du début. */
    val nextDay: Boolean get() = end < start

    /** Ce qu'il faut écrire, dans l'ordre ; rien pour une plage impossible (l'A9 la refuse aussi). */
    fun writes(): List<Pair<Int, Int>> = when {
        !on -> listOf(CONTROL to OFF)
        start == end -> emptyList()
        else -> listOf(START_HOUR to start / 60, START_MINUTE to start % 60, END_HOUR to end / 60, END_MINUTE to end % 60, CONTROL to control)
    }

    /** La voiture relit bien ce qui a été demandé. */
    fun takenBy(read: ChargeSchedule?): Boolean =
        read != null && if (on) read == this else !read.on

    fun contains(minute: Int): Boolean = mod(minute - start) < minutes
    fun untilStart(minute: Int): Int = mod(start - minute)
    fun untilEnd(minute: Int): Int = mod(end - minute)

    /**
     * Pendant une charge : dans combien de minutes la fin de la plage l'arrêtera avant sa limite ; `null` si elle finit
     * avant ([left] : temps restant donné par la voiture), si rien ne l'arrête, ou si l'on n'en sait rien.
     */
    fun stopsIn(minute: Int, left: Int?): Int? =
        if (!on || keepGoing || left == null || !contains(minute)) null else untilEnd(minute).takeIf { it < left }

    /** Une heure déplacée ; inchangée si elle tombait sur l'autre. */
    fun move(start: Boolean, to: Int): ChargeSchedule {
        val m = mod(to)
        return if (start) (if (m == end) this else copy(start = m)) else if (m == this.start) this else copy(end = m)
    }

    companion object {
        const val CONTROL = 0x2140f40d
        const val START_HOUR = 0x2140f40e
        const val START_MINUTE = 0x2140f40f
        const val END_HOUR = 0x2140f410
        const val END_MINUTE = 0x2140f411

        const val ON = 1
        const val OFF = 2
        const val ON_KEEP_GOING = 3

        /** Statut de charge : la voiture attend l'heure programmée (`CHARGING_STATUS_RESERVED`). */
        const val STATUS_WAITING = 9
        /** Statut de charge : branchée, ne charge pas. Vu quelques secondes avant une charge normale. */
        private const val STATUS_IDLE = 7
        private const val IDLE_MS = 15_000L

        /** Ce que montre la voiture quand ses heures ne se lisent pas. */
        const val DEFAULT_START = 22 * 60
        const val DEFAULT_END = 6 * 60

        private const val DAY = 1440
        /** La barre commence à midi : la nuit y tient d'un seul tenant. */
        private const val BAR_ORIGIN = 720
        /** Au doigt, sur la barre. */
        const val BAR_STEP = 15

        private fun mod(m: Int) = ((m % DAY) + DAY) % DAY

        fun read(control: Int?, startHour: Int?, startMinute: Int?, endHour: Int?, endMinute: Int?): ChargeSchedule? {
            if (control == null || control !in 0..ON_KEEP_GOING) return null
            fun heure(h: Int?, m: Int?) = if (h != null && m != null && h in 0..23 && m in 0..59) h * 60 + m else null
            var debut = heure(startHour, startMinute) ?: DEFAULT_START
            var fin = heure(endHour, endMinute) ?: DEFAULT_END
            if (debut == fin) { debut = DEFAULT_START; fin = DEFAULT_END }
            return ChargeSchedule(control == ON || control == ON_KEEP_GOING, control == ON_KEEP_GOING, debut, fin)
        }

        /**
         * Branchée, la voiture attend-elle l'heure ? Elle le dit ([STATUS_WAITING]) ; à défaut, « ne charge pas » depuis
         * [IDLE_MS] hors de la plage. [minute] `null` : notre horloge n'est pas crédible.
         */
        fun waits(status: Int?, schedule: ChargeSchedule?, minute: Int?, sinceMs: Long): Boolean = when {
            schedule == null || !schedule.on -> false
            status == STATUS_WAITING -> true
            status == STATUS_IDLE -> sinceMs >= IDLE_MS && minute != null && !schedule.contains(minute)
            else -> false
        }

        /** Place d'une heure sur la barre, de 0 à 1. */
        fun position(minute: Int): Float = mod(minute - BAR_ORIGIN) / DAY.toFloat()

        /** Heure sous le doigt, au quart d'heure. */
        fun at(position: Float): Int =
            mod(BAR_ORIGIN + (position.coerceIn(0f, 1f) * DAY / BAR_STEP).roundToInt() * BAR_STEP)
    }
}
