package com.mg4.control.hardware

import android.content.ContentResolver
import android.provider.Settings
import kotlin.math.roundToInt

/**
 * Luminosité de la dalle par `Settings.System.screen_brightness` (0–255), sur les 6 firmwares (2026-12-03,
 * issue #300). Le service SAIC de l'ancien SDK (`GeneralManager.setBrightness`, SWI68 et SWI133 décompilés)
 * n'écrit rien d'autre que ce réglage, en différé ; l'application Réglages A9 aussi.
 *
 * Android 9 ignore l'écriture d'un réglage qui a déjà la même valeur : personne n'est prévenu et la dalle
 * ne bouge pas. Or au démarrage la dalle peut être à un autre niveau que ce que dit le réglage (SWI68) :
 * demander la même valeur ne faisait alors rien. Dans ce cas on écrit d'abord la valeur voisine (1/255,
 * invisible), puis la bonne.
 */
internal object ScreenBrightness {

    const val NATIVE_MAX = 255

    /** Pourcentage → valeur native, arrondie au plus proche, jamais sous [plancher]. */
    fun toNative(pct: Int, plancher: Int): Int =
        (pct.coerceIn(0, 100) * NATIVE_MAX / 100f).roundToInt().coerceIn(plancher, NATIVE_MAX)

    /** Valeur native → pourcentage, arrondi au plus proche : chaque pourcentage écrit se relit à l'identique. */
    fun toPercent(native: Int): Int = (native.coerceIn(0, NATIVE_MAX) * 100f / NATIVE_MAX).roundToInt()

    /** Les valeurs à écrire dans l'ordre : la voisine d'abord si [cible] est déjà enregistrée. */
    fun sequence(enregistre: Int?, cible: Int): List<Int> =
        if (enregistre != cible) listOf(cible)
        else listOf(if (cible < NATIVE_MAX) cible + 1 else cible - 1, cible)

    /** Luminosité en %, ou -1 si illisible. */
    fun read(resolver: ContentResolver): Int {
        val native = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, -1)
        return if (native < 0) -1 else toPercent(native)
    }

    /** Passe en mode manuel s'il ne l'est pas (sinon la luminosité adaptative écraserait la valeur), puis écrit. */
    fun write(resolver: ContentResolver, pct: Int, plancher: Int): Boolean {
        val manuel = Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        if (Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, -1) != manuel &&
            !Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, manuel)) return false
        val cible = toNative(pct, plancher)
        val enregistre = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, -1).takeIf { it >= 0 }
        var ok = true
        for (v in sequence(enregistre, cible)) ok = Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, v) && ok
        return ok
    }
}
