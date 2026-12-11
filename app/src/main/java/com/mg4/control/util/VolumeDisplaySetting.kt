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
}
