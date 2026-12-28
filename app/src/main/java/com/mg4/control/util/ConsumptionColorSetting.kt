package com.mg4.control.util

import android.content.Context
import com.mg4.control.model.ClusterHistory
import com.mg4.control.model.ConsumptionColors

/**
 * Couleurs de la consommation en direct sur l'écran conducteur (2026-12-20) : désactivées par
 * défaut ; tranches automatiques par défaut, sinon les deux seuils réglés (Wh/km) ; trois couleurs.
 * Dans `mg4_settings` : sauvegardé avec les réglages.
 */
object ConsumptionColorSetting {

    private const val PREFS = "mg4_settings"
    const val KEY_ON = "cluster_conso_colors_on"
    const val KEY_AUTO = "cluster_conso_colors_auto"
    const val KEY_LOW = "cluster_conso_colors_low"
    const val KEY_HIGH = "cluster_conso_colors_high"
    val KEY_COLORS = listOf("cluster_conso_color_low", "cluster_conso_color_mid", "cluster_conso_color_high")

    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isOn(ctx: Context): Boolean = p(ctx).getBoolean(KEY_ON, false)
    fun setOn(ctx: Context, on: Boolean) = p(ctx).edit().putBoolean(KEY_ON, on).apply()

    fun isAuto(ctx: Context): Boolean = p(ctx).getBoolean(KEY_AUTO, true)
    fun setAuto(ctx: Context, auto: Boolean) = p(ctx).edit().putBoolean(KEY_AUTO, auto).apply()

    /** Les seuils réglés à la main (aussi ceux de l'automatique tant que l'historique manque). */
    fun manual(ctx: Context): ConsumptionColors.Seuils = p(ctx).let {
        ConsumptionColors.clamp(it.getInt(KEY_LOW, ConsumptionColors.DEFAULT_LOW), it.getInt(KEY_HIGH, ConsumptionColors.DEFAULT_HIGH))
    }

    fun setManual(ctx: Context, low: Int, high: Int) {
        val s = ConsumptionColors.clamp(low, high)
        p(ctx).edit().putInt(KEY_LOW, s.low).putInt(KEY_HIGH, s.high).apply()
    }

    fun colors(ctx: Context): List<Int> = KEY_COLORS.mapIndexed { i, k -> p(ctx).getInt(k, ConsumptionColors.DEFAULT_COLORS[i]) }
    fun setColor(ctx: Context, tranche: Int, couleur: Int) = p(ctx).edit().putInt(KEY_COLORS[tranche], couleur).apply()

    /** Les seuils en vigueur : calculés sur [bins] en automatique (s'il y a assez de route), sinon les réglés. */
    fun seuils(ctx: Context, bins: List<ClusterHistory.Bin>): ConsumptionColors.Seuils =
        (if (isAuto(ctx)) ConsumptionColors.auto(bins) else null) ?: manual(ctx)

    /** Ce que l'écran conducteur applique ; `null` = couleurs désactivées. */
    fun palette(ctx: Context, bins: List<ClusterHistory.Bin>): ConsumptionColors.Palette? =
        if (!isOn(ctx)) null else ConsumptionColors.Palette(seuils(ctx, bins), colors(ctx))
}
