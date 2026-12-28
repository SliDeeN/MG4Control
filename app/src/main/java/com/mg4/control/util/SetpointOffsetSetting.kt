package com.mg4.control.util

import android.content.Context
import com.mg4.control.model.SetpointOffset

/** Décalage de la consigne de température, en °C ; 0 par défaut. Dans `mg4_settings` : sauvegardé avec les réglages. */
object SetpointOffsetSetting {

    private const val PREFS = "mg4_settings"
    const val KEY = "setpoint_offset_c"

    fun degres(ctx: Context?): Int =
        SetpointOffset.clamp(ctx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.getInt(KEY, 0) ?: 0)

    fun set(ctx: Context, degres: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, SetpointOffset.clamp(degres)).apply()
    }
}
