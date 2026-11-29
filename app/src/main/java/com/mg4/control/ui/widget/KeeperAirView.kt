package com.mg4.control.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import com.mg4.control.model.PreClimateTrend
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * L'air de la clim, sur la photo du Garde-voiture (style B choisi le 2026-11-29 sur rendu animé) : des
 * particules orange qui MONTENT quand elle chauffe, bleues qui DESCENDENT quand elle refroidit
 * ([tendance]). [intensite] (0,15 – 1) règle leur nombre, leur vitesse et leur éclat. Elles s'estompent
 * à gauche, derrière les textes.
 */
class KeeperAirView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : KeeperEffectView(context, attrs) {

    var tendance: PreClimateTrend = PreClimateTrend.HOLDING

    var intensite: Float = 0.15f
        set(v) { field = v.coerceIn(0f, 1f) }

    /** [z] : la profondeur — proche, elle est plus grosse, plus vive et plus rapide. */
    internal class Particule(val x: Float, var y: Float, val z: Float, val phase: Float, val v: Float)

    private val hasard = Random(130)
    internal val particules = Array(NOMBRE) {
        Particule(x = 0.22f + 0.8f * hasard.nextFloat(), y = hasard.nextFloat(), z = hasard.nextFloat().pow(1.6f),
            phase = hasard.nextFloat() * 6.28f, v = hasard.nextFloat())
    }

    private val froid by lazy { halo(150, 195, 255) }
    private val froidVif by lazy { halo(225, 240, 255) }
    private val chaud by lazy { halo(249, 130, 40) }
    private val chaudVif by lazy { halo(255, 200, 130) }

    /** Combien de particules vivent : d'un tiers (la clim maintient) à toutes. */
    internal fun nombre(): Int = (NOMBRE * (0.35f + 0.65f * intensite)).toInt()

    override fun bouger(dt: Float) {
        val sens = if (tendance == PreClimateTrend.HEATING) -1f else 1f
        val allure = sens * dt * (0.35f + 0.65f * intensite) * if (tendance == PreClimateTrend.HOLDING) 0.35f else 1f
        for (p in particules) {
            p.y += allure * (0.018f + 0.075f * p.z)
            if (p.y > 1f + BORD) p.y -= 1f + 2 * BORD
            if (p.y < -BORD) p.y += 1f + 2 * BORD
        }
    }

    override fun dessiner(canvas: Canvas) {
        val w = width.toFloat()
        val echelle = w / LARGEUR_REF
        val chauffe = tendance == PreClimateTrend.HEATING
        for (i in 0 until nombre()) {
            val p = particules[i]
            // Un léger balancement ; l'air chaud tremble un peu plus.
            val x = p.x + 0.012f * sin(t * (0.35f + 0.4f * p.v) + p.phase) +
                if (chauffe) 0.006f * sin(t * 1.4f + p.phase * 2) else 0f
            val bord = (minOf(p.y + BORD, 1f + BORD - p.y) / 0.22f).coerceIn(0f, 1f)
            val scintille = if (chauffe) 0.7f + 0.3f * sin(t * (2f + 2f * p.v) + p.phase) else 0.85f + 0.15f * sin(t * 0.8f + p.phase)
            // Derrière les textes (à gauche), presque rien.
            val voile = 0.12f + 0.88f * ((x - 0.30f) / 0.30f).coerceIn(0f, 1f)
            val a = (0.22f + 0.6f * p.z) * bord * scintille * (0.5f + 0.5f * intensite) * voile
            if (a < 0.02f) continue
            val r = (5f + 30f * p.z * p.z + 8f * p.v) * 0.94f * echelle / 2f
            val vif = p.v > 0.82f
            lumiere(canvas, if (chauffe) (if (vif) chaudVif else chaud) else (if (vif) froidVif else froid), x * w, p.y * height, r, r, a)
        }
    }

    internal companion object {
        const val NOMBRE = 240
        /** Au-delà des bords, en part de la hauteur : elles naissent et meurent hors de l'écran. */
        const val BORD = 0.08f
        /** Largeur du rendu validé, en px : les tailles en dépendent. */
        const val LARGEUR_REF = 1200f
    }
}
