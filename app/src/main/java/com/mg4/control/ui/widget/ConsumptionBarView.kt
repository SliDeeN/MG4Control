package com.mg4.control.ui.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import com.mg4.control.R
import com.mg4.control.model.ConsumptionColors
import com.mg4.control.model.DistanceUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Barre des couleurs de la consommation en direct (2026-12-20, maquette B) : trois tranches de 0 à
 * [ConsumptionColors.MAX] Wh/km, et deux curseurs aux seuils, chiffrés au-dessus en kWh/100 km ou
 * kWh/100 mi ([unite]). En manuel ([modifiable]), on les glisse au doigt, au dixième de kWh/100 km ;
 * en automatique, ils montrent les seuils calculés et ne bougent pas.
 */
class ConsumptionBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var seuils = ConsumptionColors.Seuils(ConsumptionColors.DEFAULT_LOW, ConsumptionColors.DEFAULT_HIGH)
        set(v) { field = v; majDescription(); invalidate() }
    var couleurs: List<Int> = ConsumptionColors.DEFAULT_COLORS
        set(v) { field = v; invalidate() }
    var modifiable = true
        set(v) { field = v; invalidate() }
    var unite = DistanceUnit.KM
        set(v) { field = v; majDescription(); invalidate() }
    var locale: Locale = Locale.getDefault()

    /** Appelé à chaque pas de curseur, et [fin] au lâcher (pour enregistrer une seule fois). */
    var surChange: ((ConsumptionColors.Seuils) -> Unit)? = null
    var fin: ((ConsumptionColors.Seuils) -> Unit)? = null

    private val dp = resources.displayMetrics.density
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)
    private val tranche = Paint(Paint.ANTI_ALIAS_FLAG)
    private val curseur = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chiffre = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = sp(19f); isFakeBoldText = true }
    private val borne = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(16f) }
    private val cTexte = context.getColor(R.color.text_primary)
    private val cBas = context.getColor(R.color.dash_text_lo)
    private val r = RectF()
    private var tenu = 0

    private val marge get() = 14f * dp
    private val largeur get() = width - 2 * marge
    private fun x(whKm: Int) = marge + largeur * whKm / ConsumptionColors.MAX.toFloat()
    private fun whKm(x: Float) = ((x - marge) / largeur * ConsumptionColors.MAX).roundToInt()

    /** Un seuil en Wh/km, dans l'unité de l'écran : 150 → « 15,0 » (km) ou « 24,1 » (mi). */
    fun texte(whKm: Int): String = String.format(locale, "%.1f", unite.per100FromKm(whKm / 10f))

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize((92 * dp).toInt(), heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val haut = 38f * dp
        val bas = haut + 14f * dp
        val bornes = listOf(0, seuils.low, seuils.high, ConsumptionColors.MAX)
        for (i in 0..2) {
            tranche.color = couleurs[i]
            r.set(x(bornes[i]), haut, x(bornes[i + 1]), bas)
            canvas.drawRect(r, tranche)
        }
        // Coins arrondis aux deux bouts : on repeint les extrémités en demi-cercles.
        tranche.color = couleurs[0]; canvas.drawCircle(marge, (haut + bas) / 2, (bas - haut) / 2, tranche)
        tranche.color = couleurs[2]; canvas.drawCircle(marge + largeur, (haut + bas) / 2, (bas - haut) / 2, tranche)
        for (s in listOf(seuils.low, seuils.high)) {
            val cx = x(s)
            curseur.color = if (modifiable) cTexte else cBas
            r.set(cx - 3f * dp, haut - 9f * dp, cx + 3f * dp, bas + 9f * dp)
            canvas.drawRoundRect(r, 3f * dp, 3f * dp, curseur)
            chiffre.color = if (modifiable) cTexte else cBas
            canvas.drawText(texte(s), cx.coerceIn(marge + 20f * dp, width - marge - 20f * dp), haut - 14f * dp, chiffre)
        }
        borne.color = cBas
        borne.textAlign = Paint.Align.LEFT
        canvas.drawText("0", marge, bas + 30f * dp, borne)
        borne.textAlign = Paint.Align.RIGHT
        canvas.drawText("${unite.per100FromKm(ConsumptionColors.MAX / 10f).roundToInt()} kWh/100 ${unite.short}",
            marge + largeur, bas + 30f * dp, borne)
    }

    @SuppressLint("ClickableViewAccessibility")   // glisser n'a pas d'équivalent clic ; l'accessibilité lit la description
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!modifiable || !isEnabled) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Le curseur le plus proche ; à égalité (collés), celui du côté où l'on va.
                val v = whKm(e.x)
                tenu = if (abs(v - seuils.low) < abs(v - seuils.high) || (seuils.low == seuils.high - ConsumptionColors.GAP && v < seuils.low)) 1 else 2
                parent?.requestDisallowInterceptTouchEvent(true)
                deplacer(e.x)
            }
            MotionEvent.ACTION_MOVE -> deplacer(e.x)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (tenu != 0) fin?.invoke(seuils)
                tenu = 0
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    private fun deplacer(px: Float) {
        val v = whKm(px)
        val n = if (tenu == 1) ConsumptionColors.Seuils(v.coerceIn(ConsumptionColors.MIN, seuils.high - ConsumptionColors.GAP), seuils.high)
            else ConsumptionColors.Seuils(seuils.low, v.coerceIn(seuils.low + ConsumptionColors.GAP, ConsumptionColors.MAX))
        if (n != seuils) { seuils = n; surChange?.invoke(n) }
    }

    private fun majDescription() {
        contentDescription = "${texte(seuils.low)} – ${texte(seuils.high)} kWh/100 ${unite.short}"
    }
}
