package com.mg4.control.ui.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import com.mg4.control.R
import com.mg4.control.model.ChargeSchedule
import kotlin.math.abs

/**
 * Barre de 24 h de la fenêtre « Charge programmée » (2026-12-29), de midi à midi pour que la nuit y tienne d'un
 * seul tenant : la plage remplie, une poignée sur le début et une sur la fin. Chacune se glisse au doigt, par quarts
 * d'heure ([surGlisse]) ; la minute se règle avec les boutons de la fenêtre. Si la charge peut continuer après la fin,
 * la barre s'y prolonge en plus pâle.
 */
class ChargeScheduleBarView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    var plage: ChargeSchedule? = null
        set(v) { field = v; invalidate() }
    /** Sous la barre : midi, 18 h, minuit, 6 h, midi, écrits dans la langue et le format du pop-up. */
    var heures: List<String> = emptyList()
        set(v) { field = v; invalidate() }

    /** Une poignée bouge : le début ou la fin, et l'heure sous le doigt. Appelé aussi quand le doigt la prend. */
    var surGlisse: ((debut: Boolean, minute: Int) -> Unit)? = null

    private var tenue: Boolean? = null
    private var decalage = 0f

    private val cAccent = context.getColor(R.color.dash_accent)
    private val cPale = Color.argb(95, Color.red(cAccent), Color.green(cAccent), Color.blue(cAccent))
    private val cPiste = context.getColor(R.color.dash_border)
    private val cTexte2 = context.getColor(R.color.text_secondary)
    private val plein = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trait = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val texte = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cadre = RectF()
    private val forme = Path()

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private val marge get() = dp(MARGE_DP)
    private val centre get() = dp(20f)
    private fun x(minute: Int) = marge + (width - 2 * marge) * ChargeSchedule.position(minute)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val gauche = marge
        val droite = width - marge
        val demi = dp(10f)
        cadre.set(gauche, centre - demi, droite, centre + demi)
        forme.reset()
        forme.addRoundRect(cadre, demi, demi, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(forme)
        canvas.drawColor(cPiste)
        val p = plage
        if (p != null) {
            if (p.on && p.keepGoing) morceau(canvas, p.end, minOf(PROLONGE, 1440 - p.minutes), cPale)
            morceau(canvas, p.start, p.minutes, if (p.on) cAccent else cTexte2)
        }
        canvas.restore()

        texte.textSize = sp(12f)
        texte.color = cTexte2
        heures.forEachIndexed { i, h ->
            texte.textAlign = when (i) { 0 -> Paint.Align.LEFT; heures.lastIndex -> Paint.Align.RIGHT; else -> Paint.Align.CENTER }
            canvas.drawText(h, gauche + (droite - gauche) * i / heures.lastIndex.coerceAtLeast(1), centre + dp(20f) + sp(12f), texte)
        }

        p ?: return
        // La poignée tenue par-dessus l'autre.
        for (debut in if (tenue == true) listOf(false, true) else listOf(true, false)) poignee(canvas, x(if (debut) p.start else p.end), tenue == debut)
    }

    private fun morceau(canvas: Canvas, debut: Int, minutes: Int, couleur: Int) {
        plein.color = couleur
        val l = width - 2 * marge
        val x0 = x(debut)
        val x1 = x0 + l * minutes / 1440f
        canvas.drawRect(x0, 0f, x1, height.toFloat(), plein)
        // Ce qui dépasse midi revient à gauche.
        if (x1 > marge + l) canvas.drawRect(marge, 0f, x1 - l, height.toFloat(), plein)
    }

    private fun poignee(canvas: Canvas, x: Float, prise: Boolean) {
        val couleur = if (plage?.on == true) cAccent else cTexte2
        val r = dp(if (prise) 17f else 15f)
        if (prise) {
            plein.color = Color.argb(56, Color.red(couleur), Color.green(couleur), Color.blue(couleur))
            canvas.drawCircle(x, centre, r + dp(6f), plein)
        }
        plein.color = Color.WHITE
        canvas.drawCircle(x, centre, r, plein)
        trait.strokeWidth = dp(4.5f)
        trait.color = couleur
        canvas.drawCircle(x, centre, r - dp(2.25f), trait)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val p = plage ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val debut = abs(event.x - x(p.start)) <= abs(event.x - x(p.end))
                val ecart = event.x - x(if (debut) p.start else p.end)
                // Loin des deux poignées : rien, un doigt posé sur la barre ne doit pas changer une heure.
                if (abs(ecart) > dp(PRISE_DP)) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                tenue = debut
                decalage = ecart
                surGlisse?.invoke(debut, if (debut) p.start else p.end)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> tenue?.let { debut ->
                val l = (width - 2 * marge).coerceAtLeast(1f)
                val m = ChargeSchedule.at((event.x - decalage - marge) / l)
                // Poignée à peine touchée : elle garde sa minute exacte tant qu'elle n'a pas changé de quart d'heure.
                if (m != ChargeSchedule.at(ChargeSchedule.position(if (debut) p.start else p.end))) surGlisse?.invoke(debut, m)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { tenue = null; invalidate() }
        }
        return true
    }

    internal companion object {
        const val MARGE_DP = 18f
        const val PRISE_DP = 34f
        /** Longueur de la partie pâle, après la fin. */
        const val PROLONGE = 180
    }
}
