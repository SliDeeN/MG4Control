package com.mg4.control.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import com.mg4.control.model.DashcamEventSide
import kotlin.math.PI
import kotlin.math.sin

/**
 * La mini voiture vue de dessus de la pastille d'événement caméra (variante B, 2026-12-03) : le côté
 * de l'événement est tracé dans sa [couleur] — tout le tour pour un côté inconnu (un choc). Tant que
 * [pulse] est vrai, ce côté respire ; sinon il reste allumé, fixe. Dessinée dans une boîte 64 × 120.
 */
class KeeperEventIconView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    var couleur: Int = Color.WHITE
        set(v) { if (field != v) { field = v; invalidate() } }
    var cote: DashcamEventSide = DashcamEventSide.UNKNOWN
        set(v) { if (field != v) { field = v; invalidate() } }
    var pulse: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }
    /** Carrosserie : blanche sur l'écran sombre du Garde-voiture ; celle de la voiture des pneus ailleurs. */
    var carrosserie: Int = Color.WHITE
        set(v) { if (field != v) { field = v; corps.color = v; invalidate() } }
    /** Contour de la carrosserie, pour un fond clair ; `null` = sans. */
    var contour: Int? = null
        set(v) { if (field != v) { field = v; invalidate() } }

    private val trait = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 11f
        strokeCap = Paint.Cap.ROUND
    }
    private val corps = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val trait2 = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f }
    private val roue = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0xBC, 0xC3, 0xCF) }
    private val vitre = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0x26, 0x30, 0x39) }
    private val r = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = minOf(width / 64f, height / 120f)
        if (s <= 0f) return
        canvas.save()
        canvas.translate((width - 64f * s) / 2f, (height - 120f * s) / 2f)
        canvas.scale(s, s)
        trait.color = couleur
        trait.alpha = (255 * intensite()).toInt()
        when (cote) {
            DashcamEventSide.LEFT -> canvas.drawLine(6f, 16f, 6f, 104f, trait)
            DashcamEventSide.RIGHT -> canvas.drawLine(58f, 16f, 58f, 104f, trait)
            DashcamEventSide.FRONT -> canvas.drawLine(14f, 6f, 50f, 6f, trait)
            DashcamEventSide.REAR -> canvas.drawLine(14f, 114f, 50f, 114f, trait)
            DashcamEventSide.UNKNOWN -> { r.set(6f, 6f, 58f, 114f); canvas.drawRoundRect(r, 22f, 22f, trait) }
        }
        for ((x, y) in ROUES) { r.set(x, y, x + 6f, y + 18f); canvas.drawRoundRect(r, 3f, 3f, roue) }
        r.set(18f, 14f, 46f, 106f); canvas.drawRoundRect(r, 13f, 13f, corps)
        contour?.let { trait2.color = it; canvas.drawRoundRect(r, 13f, 13f, trait2) }
        r.set(21f, 34f, 43f, 46f); canvas.drawRoundRect(r, 4f, 4f, vitre)
        r.set(22f, 84f, 42f, 92f); canvas.drawRoundRect(r, 3f, 3f, vitre)
        canvas.restore()
        if (pulse && isAttachedToWindow) postInvalidateDelayed(IMAGE_MS)
    }

    /** 0,35 → 1 → 0,35 en [PERIODE_MS] quand le côté respire ; 1 sinon. */
    internal fun intensite(): Float {
        if (!pulse) return 1f
        val p = (SystemClock.uptimeMillis() % PERIODE_MS) / PERIODE_MS.toFloat()
        return 0.675f - 0.325f * kotlin.math.cos(2 * PI * p).toFloat()
    }

    private companion object {
        const val PERIODE_MS = 1_100L
        const val IMAGE_MS = 40L
        val ROUES = listOf(14f to 26f, 44f to 26f, 14f to 78f, 44f to 78f)
    }
}
