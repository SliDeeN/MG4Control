package com.mg4.control.util

import android.content.Context
import com.mg4.control.accessibility.AdvancedShortcuts
import com.mg4.control.debug.AppLogger
import com.mg4.control.shortcut.PressType
import com.mg4.control.shortcut.ShortcutAction

/**
 * « Module suivant (écran conducteur) » retiré des boutons du volant le 2026-11-29 : le joystick droit le
 * remplace ([com.mg4.control.model.ClusterJoystick]). Les boutons qui le portaient sont libérés, et si l'un
 * l'a été, un message l'explique au prochain lancement de l'application ([noticePending]). Les boutons
 * flottants et les automatisations le gardent.
 *
 * À chaque démarrage, et pas une fois pour toutes : une sauvegarde de réglages d'avant peut le ramener.
 * Sans lui, cela ne coûte qu'une lecture de préférences.
 */
object RemovedShortcuts {

    private const val TAG = "MG4_SETTINGS"
    private const val REGLAGES = "mg4_settings"
    private const val RACCOURCIS = "mg4_shortcuts"
    /** Le message reste à montrer ; un état de cet écran, jamais exporté. */
    const val KEY_NOTICE = "cluster_next_wheel_notice"
    private val EMPLACEMENT = Regex("shortcut_btn\\d_(single|long)")
    private val TOUCHE = Regex("adv_sc_(-?\\d+)_(single|long|double)(?:@(.+))?")
    private val IDS = ShortcutAction.entries.filter { !it.onWheel }.map { it.id }

    fun noticePending(ctx: Context): Boolean =
        ctx.getSharedPreferences(REGLAGES, Context.MODE_PRIVATE).getBoolean(KEY_NOTICE, false)

    fun noticeSeen(ctx: Context) =
        ctx.getSharedPreferences(REGLAGES, Context.MODE_PRIVATE).edit().remove(KEY_NOTICE).apply()

    /** Étoiles du volant (chemin classique), puis touches de la capture avancée. Rend le nombre d'appuis libérés. */
    fun clean(ctx: Context): Int = runCatching {
        val classiques = ctx.getSharedPreferences(RACCOURCIS, Context.MODE_PRIVATE)
        val slots = classiques.all.filter { (k, v) -> v in IDS && EMPLACEMENT.matches(k) }.keys
        if (slots.isNotEmpty()) classiques.edit().apply { slots.forEach { putInt(it, 0) } }.apply()
        val touches = ctx.getSharedPreferences(REGLAGES, Context.MODE_PRIVATE).all.filter { (_, v) -> v in IDS }.keys
            .mapNotNull { TOUCHE.matchEntire(it) }
        touches.forEach { t ->
            val (code, appui, profil) = t.destructured
            AdvancedShortcuts.remove(ctx, code.toInt(), PressType.entries.first { it.key == appui }, profil.ifEmpty { null })
        }
        val n = slots.size + touches.size
        if (n > 0) {
            ctx.getSharedPreferences(REGLAGES, Context.MODE_PRIVATE).edit().putBoolean(KEY_NOTICE, true).apply()
            AppLogger.i(TAG, "raccourci « Module suivant » retiré de $n appui(s) du volant : remplacé par le joystick droit")
        }
        n
    }.onFailure { AppLogger.w(TAG, "raccourci « Module suivant » : nettoyage — ${it.message}") }.getOrDefault(0)
}
