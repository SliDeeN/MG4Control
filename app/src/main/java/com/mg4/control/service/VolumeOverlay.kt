package com.mg4.control.service

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.mg4.control.R
import com.mg4.control.debug.AppLogger
import com.mg4.control.model.VolumeDisplay

/**
 * Pastille du volume (issue #315, variante A) : en haut au centre de l'écran, sous la barre noire, à la place de
 * la grande fenêtre d'origine. Elle ne prend aucun toucher et s'efface [VolumeDisplay.SHOW_MS] après le dernier
 * cran. Appelable de n'importe quel fil.
 */
object VolumeOverlay {

    private const val TAG = "MG4_VOLUME"
    /** Écart sous la barre noire du haut, en dp de base : une fenêtre en haut se pose déjà sous elle. */
    private const val MARGE_HAUT_DP = 10f
    private const val FONDU_MS = 200L

    private val main = Handler(Looper.getMainLooper())
    private var vue: View? = null
    private val masquer = Runnable { retirer() }

    fun show(ctx: Context, level: Int, max: Int) {
        main.post { afficher(ctx.applicationContext, level, max) }
    }

    private fun afficher(app: Context, level: Int, max: Int) {
        val existante = vue
        if (existante != null) {
            peindre(existante, level, max)
            existante.animate().cancel()
            existante.alpha = 1f
        } else {
            val c = OverlayKit.contextesBandeau(app)
            val v = construire(c.themed, level, max)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = OverlayKit.dp(c.themed, MARGE_HAUT_DP)
                title = "MG4Control volume"
            }
            try {
                (app.getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(v, params)
                vue = v
            } catch (e: Exception) {
                AppLogger.w(TAG, "pastille non posée : ${e.javaClass.simpleName} ${e.message}")
                return
            }
        }
        main.removeCallbacks(masquer)
        main.postDelayed(masquer, VolumeDisplay.SHOW_MS)
    }

    private fun retirer() {
        val v = vue ?: return
        v.animate().alpha(0f).setDuration(FONDU_MS).withEndAction {
            runCatching { (v.context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeViewImmediate(v) }
            if (vue === v) vue = null
        }.start()
    }

    /** La pastille pour [level] sur [max] (aussi pour les tests et les captures). */
    fun construire(ctx: Context, level: Int, max: Int): View {
        val themed = ContextThemeWrapper(ctx, R.style.Theme_MG4Control)
        val v = LayoutInflater.from(themed).inflate(R.layout.overlay_volume_pill, null)
        OverlayKit.fond(v, themed.getColor(R.color.dash_card), themed.getColor(R.color.dash_border),
            OverlayKit.dp(themed, 1f), OverlayKit.dp(themed, 28f).toFloat())
        OverlayKit.fond(v.findViewById(R.id.v_volume_track), themed.getColor(R.color.dash_border), rayon = OverlayKit.dp(themed, 4f).toFloat())
        OverlayKit.fond(v.findViewById(R.id.v_volume_fill), themed.getColor(R.color.dash_accent), rayon = OverlayKit.dp(themed, 4f).toFloat())
        peindre(v, level, max)
        return v
    }

    private fun peindre(v: View, level: Int, max: Int) {
        val themed = v.context
        v.findViewById<TextView>(R.id.tv_volume_level).text = level.toString()
        val icone = v.findViewById<ImageView>(R.id.iv_volume_icon)
        icone.setImageResource(if (level <= 0) R.drawable.ic_sym_volume_off else R.drawable.ic_sym_volume_up)
        icone.imageTintList = ColorStateList.valueOf(themed.getColor(R.color.dash_accent))
        val piste = OverlayKit.dp(themed, 200f)
        val rempli = v.findViewById<View>(R.id.v_volume_fill)
        rempli.layoutParams = (rempli.layoutParams as FrameLayout.LayoutParams).apply {
            width = if (max > 0) (piste * level.coerceIn(0, max) / max) else 0
        }
        rempli.visibility = if (level > 0) View.VISIBLE else View.INVISIBLE
        rempli.requestLayout()
    }
}
