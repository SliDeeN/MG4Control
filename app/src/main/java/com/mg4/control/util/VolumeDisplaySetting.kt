package com.mg4.control.util

import android.content.Context
import com.mg4.control.model.VolumeDisplay

/** Affichage du volume au joystick (issue #315), dans `mg4_settings` : sauvegardé avec les réglages. */
object VolumeDisplaySetting {

    private const val PREFS = "mg4_settings"
    const val KEY = "volume_display"

    fun mode(ctx: Context?): VolumeDisplay.Mode =
        VolumeDisplay.Mode.of(ctx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.getString(KEY, null))

    fun set(ctx: Context, mode: VolumeDisplay.Mode) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, mode.key).apply()
    }

    /** Durée d'affichage de la pastille, en ms. */
    const val KEY_MS = "volume_display_ms"

    fun showMs(ctx: Context?): Long {
        val p = ctx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return VolumeDisplay.showMs(if (p != null && p.contains(KEY_MS)) p.getLong(KEY_MS, VolumeDisplay.DEFAULT_SHOW_MS) else null)
    }

    fun setShowMs(ctx: Context, ms: Long) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_MS, VolumeDisplay.showMs(ms)).apply()
    }
}
