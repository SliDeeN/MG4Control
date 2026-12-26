package com.mg4.control.ui.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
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
import kotlin.math.sin

/**
 * Le spectacle de bonne année à l'écran : le ciel ([Fireworks]) calculé à la moitié de la taille par un fil
 * à part, son reflet dans l'eau, et les textes, nets, par-dessus.
 *
 * Deux images : l'une se dessine pendant que l'autre est montrée ; l'échange se fait sur le fil principal,
 * et la suivante ne commence qu'après. Le temps est celui de l'horloge : une image lente saute, elle ne
 * ralentit pas le spectacle. Journal MG4_NEWYEAR à la fin : images, coût moyen, part des étoiles gardée.
 */
@SuppressLint("ViewConstructor")
class FireworksView(context: Context, private val year: String, private val titre: String, private val merci: String,
                    private val toucher: String) : View(context) {

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var fil: Handler? = null
    @Volatile private var ciel: Fireworks? = null
    /** L'image montrée (fil principal), et celle qui se dessine. */
    private var devant: Fireworks.Frame? = null
    @Volatile private var derriere: Fireworks.Frame? = null
    @Volatile private var debut = 0L
    /** Instant de l'image montrée, en secondes. */
    private var montree = 0f
    val budget = FrameBudget()

    private val image = Paint(Paint.FILTER_BITMAP_FLAG)
    private val eau = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val texte = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; strokeJoin = Paint.Join.ROUND }
    private val gras = Typeface.create("sans-serif", Typeface.BOLD)
    private val normal = Typeface.create("sans-serif", Typeface.NORMAL)
    private val source = Rect()
    private val cible = RectF()

    init { contentDescription = "$titre $merci" }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        arreter()
        ciel = null
        devant = null
        if (isAttachedToWindow) demarrer()
    }

    /** Le décor et les étoiles de l'année : un instant de calcul, fait par le fil qui dessine. */
    private fun preparer(): Fireworks = Fireworks((width / 2).coerceAtLeast(2),
        (height / 2f * Fireworks.HORIZON / HAUT).roundToInt().coerceAtLeast(2), year).also { derriere = it.newFrame() }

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
        val e = height / HAUT
        val t = montree
        val sol = Fireworks.HORIZON * e
        c.drawColor(EAU)
        source.set(0, 0, b.sky.width, b.sky.height)
        cible.set(0f, 0f, width.toFloat(), sol)
        c.drawBitmap(b.sky, source, cible, image)
        reflet(c, b.sky, sol, e, t)
        // La lueur, sur le ciel, puis renversée et plus faible sur l'eau.
        source.set(0, 0, b.glow.width, b.glow.height)
        cible.set(0f, 0f, width.toFloat(), sol)
        eau.alpha = 235
        c.drawBitmap(b.glow, source, cible, eau)
        c.save()
        c.translate(0f, sol)
        c.scale(1f, -1f)
        cible.set(0f, sol - height, width.toFloat(), 0f)
        eau.alpha = 110
        c.drawBitmap(b.glow, source, cible, eau)
        c.restore()

        val x = width / 2f
        val o = ((t - 5f) / .9f).coerceIn(0f, 1f)
        ecrire(c, titre, x, 314f * e, 42f * e, Color.WHITE, gras, o)
        ecrire(c, merci, x, 354f * e, 21f * e, 0xFFD5DFED.toInt(), normal, o)
        ecrire(c, toucher, x, 452f * e, 15f * e, 0xFFC2CEDF.toInt(), normal, .85f * ((t - 6.5f) / .8f).coerceIn(0f, 1f))
    }

    /** Le ciel renversé, tassé, en fines bandes que les vagues déplacent. */
    private fun reflet(c: Canvas, b: Bitmap, sol: Float, e: Float, t: Float) {
        val pas = (Fireworks.HORIZON - 50f) / BANDES
        val k = b.height / Fireworks.HORIZON
        val h = (height - sol) / BANDES
        // Débord de chaque côté : les vagues ne découvrent jamais le bord.
        val marge = 14f * e
        for (i in 0 until BANDES) {
            val y = Fireworks.HORIZON - 8f - (i + 1) * pas
            source.set(0, (y * k).toInt().coerceAtLeast(0), b.width, ((y + pas) * k).toInt().coerceIn(1, b.height))
            val dx = (sin(i * .62f + t * 2.1f) * (1f + i * .22f) + sin(i * 1.7f - t * 3.3f) * (.5f + i * .08f)) * e
            // Au pixel près : deux bandes qui se chevauchent feraient une ligne claire.
            cible.set(dx - marge, (sol + i * h).roundToInt().toFloat(), width + dx + marge, (sol + (i + 1) * h).roundToInt().toFloat())
            eau.alpha = (255f * .62f * (1f - i / (BANDES * 1.5f)) * (.8f + .2f * sin(i * 1.3f + t * 2.7f))).roundToInt()
            c.drawBitmap(b, source, cible, eau)
        }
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
        /** Hauteur de la scène, dans l'unité de [Fireworks]. */
        const val HAUT = 480f
        const val IMAGE_MS = 33L
        const val BANDES = 41
        const val EAU = 0xFF04070F.toInt()
        const val CONTOUR = 0xFF040710.toInt()
    }
}
