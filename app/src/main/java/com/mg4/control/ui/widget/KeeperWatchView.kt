package com.mg4.control.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * La surveillance, sur sa photo (version 4 choisie le 2026-11-29 sur image animée) : des ondes bleues
 * partent du sol autour de la voiture, devant elle seulement, et ses feux respirent en rythme. Rien de
 * rouge ni de clignotant : le cadre, lui, reste fixe. Positions de keeper_watch.jpg.
 */
class KeeperWatchView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : KeeperEffectView(context, attrs) {

    private val bleu by lazy { halo(70, 150, 255) }
    private val blanc by lazy { halo(225, 238, 255) }
    private val trait = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = pinceau.xfermode
        style = Paint.Style.STROKE
        // Bouts droits : arrondis, ils se recouvriraient et l'arc serait pointillé.
        strokeCap = Paint.Cap.BUTT
    }

    override fun dessiner(canvas: Canvas) {
        val c = KeeperPhoto.centree(width, height)
        for (i in 0 until ONDES) onde(canvas, c, (t / CYCLE_S + i.toFloat() / ONDES) % 1f)
        feux(canvas, c)
    }

    /** Une onde à [p] (0 – 1) de sa course : l'arc avant d'une ellipse au sol, qui grandit en s'effaçant. */
    private fun onde(canvas: Canvas, c: KeeperPhoto, p: Float) {
        val rx = 300f + 190f * p
        val ry = 50f + 52f * p
        val force = min(1f, p * 5f) * (1f - p) * 0.85f
        for (i in 0 until SEGMENTS) {
            // Les bouts de l'arc s'effacent : derrière la voiture, l'onde ne se voit pas.
            val a = force * (min(i, SEGMENTS - 1 - i) / 8.5f).coerceIn(0f, 1f)
            if (a < 0.02f) continue
            val x1 = c.x(SOL_X + rx * COS[i])
            val y1 = c.y(SOL_Y + ry * SIN[i])
            val x2 = c.x(SOL_X + rx * COS[i + 1])
            val y2 = c.y(SOL_Y + ry * SIN[i + 1])
            ligne(canvas, x1, y1, x2, y2, 7f * c.k, a * 0.22f, LUEUR)
            ligne(canvas, x1, y1, x2, y2, 1.8f * c.k, a, ARC)
        }
    }

    private fun ligne(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, largeur: Float, a: Float, couleur: Int) {
        trait.color = couleur
        trait.alpha = (255 * a).toInt().coerceIn(0, 255)
        trait.strokeWidth = largeur
        canvas.drawLine(x1, y1, x2, y2, trait)
    }

    /** Force des feux, de 0,1 à 1 : une respiration par onde. */
    internal fun feux(): Float {
        val r = 0.5f + 0.5f * sin(t * 2f * PI.toFloat() / CYCLE_S - PI.toFloat() / 2f)
        return 0.10f + 0.90f * r * r
    }

    private fun feux(canvas: Canvas, c: KeeperPhoto) {
        val f = feux()
        for (i in 0 until FEUX.size / 3) {
            val taille = FEUX[i * 3 + 2]
            lumiere(canvas, c, blanc, FEUX[i * 3], FEUX[i * 3 + 1], taille * 1.7f, taille * 1.1f, 0.72f * f)
        }
        lumiere(canvas, c, bleu, 470f, 268f, 112f, 54f, 0.55f * f)
        lumiere(canvas, c, bleu, 206f, 262f, 56f, 44f, 0.46f * f)
        // Leur lueur sur le sol, devant la voiture.
        lumiere(canvas, c, bleu, 300f, 452f, 250f, 26f, 0.20f * f)
    }

    internal companion object {
        const val ONDES = 3
        /** Course d'une onde, et une respiration des feux. */
        const val CYCLE_S = 4.5f
        const val LUEUR = 0xFF3D8BFF.toInt()
        const val ARC = 0xFF6FB4FF.toInt()
        /** Centre de l'ellipse, au sol sous la voiture. */
        const val SOL_X = 462f
        const val SOL_Y = 402f
        /** L'arc avant : de 8° à 172°, par pas de 4°. */
        const val SEGMENTS = 41
        val COS = FloatArray(SEGMENTS + 1) { cos(Math.toRadians(8.0 + 4 * it)).toFloat() }
        val SIN = FloatArray(SEGMENTS + 1) { sin(Math.toRadians(8.0 + 4 * it)).toFloat() }
        /** Feux (x, y, taille) : les barres du phare droit, le phare gauche, puis les feux bas. */
        val FEUX = floatArrayOf(
            502f, 253f, 14f, 482f, 258f, 14f, 460f, 264f, 14f, 436f, 272f, 13f,
            211f, 265f, 12f, 203f, 254f, 10f, 186f, 322f, 12f, 473f, 331f, 13f,
        )
    }
}
