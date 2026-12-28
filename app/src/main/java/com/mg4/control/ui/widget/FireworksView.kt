package com.mg4.control.ui.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.View
import com.mg4.control.debug.AppLogger
import com.mg4.control.model.FrameBudget
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Le spectacle de bonne année à l'écran : les étoiles ([Fireworks]) calculées à la moitié de la taille par un
 * fil à part, le décor de l'édition ([NewYearDecor]), et les textes, nets, par-dessus.
 *
 * Deux images : l'une se dessine pendant que l'autre est montrée ; l'échange se fait sur le fil principal,
 * et la suivante ne commence qu'après. Le temps est celui de l'horloge : une image lente saute, elle ne
 * ralentit pas le spectacle. Journal MG4_NEWYEAR à la fin : images, coût moyen, part des étoiles gardée.
 */
@SuppressLint("ViewConstructor")
class FireworksView(context: Context, val show: NewYearShow, private val titre: String, private val merci: String,
                    private val toucher: String) : View(context) {

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var fil: Handler? = null
    @Volatile private var ciel: Fireworks? = null
    @Volatile private var decor: NewYearDecor? = null
    /** L'image montrée (fil principal), et celle qui se dessine. */
    private var devant: Fireworks.Frame? = null
    @Volatile private var derriere: Fireworks.Frame? = null
    @Volatile private var debut = 0L
    /** Instant de l'image montrée, en secondes. */
    private var montree = 0f
    val budget = FrameBudget()

    private val texte = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; strokeJoin = Paint.Join.ROUND }
    private val gras = Typeface.create("sans-serif", Typeface.BOLD)
    private val normal = Typeface.create("sans-serif", Typeface.NORMAL)

    init { contentDescription = "$titre $merci" }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        arreter()
        ciel = null
        devant = null
        if (isAttachedToWindow) demarrer()
    }

    /** Les images du décor et les étoiles de l'année : un instant de calcul, fait par le fil qui dessine. */
    private fun preparer(): Fireworks {
        if (decor == null) decor = show.decor(resources)
        return Fireworks((width / 2).coerceAtLeast(2), (height / 2f * Fireworks.HORIZON / Fireworks.SCENE).roundToInt().coerceAtLeast(2), show)
            .also { derriere = it.newFrame() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        demarrer()
    }

    override fun onDetachedFromWindow() {
        arreter()
        if (budget.frames > 0) AppLogger.i(TAG, "${budget.frames} images, ${budget.averageMs} ms en moyenne, " +
            "${(budget.quality * 100).roundToInt()} % des étoiles")
        super.onDetachedFromWindow()
    }

    private fun demarrer() {
        if (width <= 0 || height <= 0 || fil != null) return
        val h = Handler(HandlerThread("mg4-newyear").also { it.start() }.looper)
        fil = h
        h.post { dessinerSuivante(h) }
    }

    private fun arreter() {
        fil?.let { it.removeCallbacksAndMessages(null); it.looper.quitSafely() }
        fil = null
    }

    /** Fil mg4-newyear : l'image cachée, puis l'échange. [moi] : ce fil ; remplacé (taille changée), il s'arrête. */
    private fun dessinerSuivante(moi: Handler) {
        if (fil !== moi) return
        val avant: Long
        val t: Float
        val b: Fireworks.Frame
        try {
            val f = ciel ?: preparer().also { if (fil !== moi) return; ciel = it }
            b = derriere ?: f.newFrame()
            avant = SystemClock.uptimeMillis()
            if (debut == 0L) debut = avant
            t = (avant - debut) / 1000f
            f.draw(b, t, budget.quality)
        } catch (e: Exception) {
            AppLogger.e(TAG, "image non dessinée : ${e.javaClass.simpleName} ${e.message}")
            return
        }
        val cout = SystemClock.uptimeMillis() - avant
        budget.add(cout)
        main.post {
            if (fil !== moi) return@post
            derriere = devant
            devant = b
            montree = t
            invalidate()
            moi.postDelayed({ dessinerSuivante(moi) }, max(0L, IMAGE_MS - cout))
        }
    }

    /** L'image à [t] secondes, tout de suite : les captures des tests. */
    internal fun montrer(t: Float) {
        val f = ciel ?: preparer().also { ciel = it }
        val b = devant ?: f.newFrame().also { devant = it }
        f.draw(b, t, budget.quality)
        montree = t
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val b = devant ?: return c.drawColor(EAU)
        val e = height / Fireworks.SCENE
        val t = montree
        decor?.draw(c, b, t, width, height) ?: c.drawColor(EAU)
        val x = width * show.centre
        val o = ((t - 5f) / .9f).coerceIn(0f, 1f)
        ecrire(c, titre, x, show.titleY * e, show.titleSize * e, Color.WHITE, gras, o)
        ecrire(c, merci, x, show.thanksY * e, show.thanksSize * e, 0xFFD5DFED.toInt(), normal, o)
        ecrire(c, toucher, x, show.touchY * e, 15f * e, 0xFFC2CEDF.toInt(), normal, .85f * ((t - 6.5f) / .8f).coerceIn(0f, 1f))
    }

    /** Centré sur [y], cerné de sombre pour rester lisible devant les éclats ; réduit s'il ne tient pas. */
    private fun ecrire(c: Canvas, s: String, x: Float, y: Float, taille: Float, col: Int, police: Typeface, o: Float) {
        if (o <= 0f) return
        texte.typeface = police
        texte.textSize = taille
        val l = texte.measureText(s)
        texte.textSize = taille * min(1f, width * .94f / l)
        val base = y - (texte.ascent() + texte.descent()) / 2f
        texte.style = Paint.Style.STROKE
        texte.strokeWidth = texte.textSize * .2f
        texte.color = CONTOUR
        texte.alpha = (o * 158f).roundToInt()
        c.drawText(s, x, base, texte)
        texte.style = Paint.Style.FILL
        texte.color = col
        texte.alpha = (o * 255f).roundToInt()
        c.drawText(s, x, base, texte)
    }

    private companion object {
        const val TAG = "MG4_NEWYEAR"
        const val IMAGE_MS = 33L
        const val EAU = 0xFF04070F.toInt()
        const val CONTOUR = 0xFF040710.toInt()
    }
}
