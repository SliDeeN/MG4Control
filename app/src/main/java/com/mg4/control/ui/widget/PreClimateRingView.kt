package com.mg4.control.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import com.mg4.control.R
import kotlin.math.min

/** Anneau du décompte du Garde-voiture : l'arc se vide avec [fraction]. Le disque intérieur est noir. */
class PreClimateRingView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : View(context, attrs) {

    var fraction: Float = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    private val couleur = context.getColor(R.color.dash_accent)
    private val cPiste = context.getColor(R.color.dash_border)
    private val epaisseur = dp(9f)

    private val trait = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val plein = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cadre = RectF()

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f - epaisseur
        if (r <= 0f) return

        plein.color = Color.BLACK
        plein.alpha = 255
        canvas.drawCircle(cx, cy, r + epaisseur / 2f, plein)
        trait.strokeWidth = epaisseur
        trait.color = cPiste
        trait.alpha = 255
        canvas.drawCircle(cx, cy, r, trait)
        cadre.set(cx - r, cy - r, cx + r, cy + r)
        if (fraction > 0.002f) {
            trait.color = couleur
            canvas.drawArc(cadre, -90f, 360f * fraction, false, trait)
        }
    }
}
