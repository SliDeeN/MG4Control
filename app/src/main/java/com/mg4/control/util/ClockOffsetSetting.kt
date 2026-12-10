package com.mg4.control.util

import android.content.Context
import com.mg4.control.model.ClockOffset

/** Décalage de l'heure affichée (issue #311), en minutes ; 0 par défaut. Dans `mg4_settings` : sauvegardée avec les réglages. */
object ClockOffsetSetting {

    private const val PREFS = "mg4_settings"
    const val KEY = "clock_offset_min"

    fun minutes(ctx: Context?): Int =
        ClockOffset.clamp(ctx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.getInt(KEY, 0) ?: 0)

    fun set(ctx: Context, minutes: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, ClockOffset.clamp(minutes)).apply()
    }

    /** L'instant à montrer pour l'information « Heure ». */
    fun shown(ctx: Context?, now: Long): Long = ClockOffset.shifted(now, minutes(ctx))
}
