package com.mg4.control.ui.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.max

/**
 * Ce que partagent les effets animés du Garde-voiture ([KeeperAirView], [KeeperNightView],
 * [KeeperWatchView]) : de la lumière ajoutée à la photo. Une image toutes les [IMAGE_MS] au plus,
 * seulement si [actif] et la fenêtre affichée : masquée, la vue n'est plus dessinée et la boucle s'arrête
 * d'elle-même.
 */
abstract class KeeperEffectView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    var actif: Boolean = false
        set(v) {
            if (field == v) return
            field = v
            dernier = 0L
            visibility = if (v) VISIBLE else GONE
            invalidate()
        }

    /** Secondes d'animation. Elles tournent en rond : un flottant reste précis pendant des heures. */
    protected var t = 0f
        private set
    private var horloge = 0.0
    private var dernier = 0L

    protected val pinceau = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val cadre = RectF()

    final override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!actif || width == 0 || height == 0) return
        val maintenant = SystemClock.uptimeMillis()
        avancer(if (dernier == 0L) 0f else ((maintenant - dernier) / 1000f).coerceIn(0f, 0.06f))
        dernier = maintenant
        dessiner(canvas)
        if (isAttachedToWindow) postInvalidateDelayed(IMAGE_MS)
    }

    internal fun avancer(dt: Float) {
        horloge = (horloge + dt) % PERIODE
        t = horloge.toFloat()
        bouger(dt)
    }

    /** Déplace ce qui n'est pas une simple fonction du temps. */
    protected open fun bouger(dt: Float) = Unit

    protected abstract fun dessiner(canvas: Canvas)

    /** Un halo centré en ([x], [y]), en pixels de la vue. */
    protected fun lumiere(canvas: Canvas, halo: Bitmap, x: Float, y: Float, rx: Float, ry: Float, a: Float) {
        cadre.set(x - rx, y - ry, x + rx, y + ry)
        pinceau.alpha = (255 * a).toInt().coerceIn(0, 255)
        canvas.drawBitmap(halo, null, cadre, pinceau)
    }

    /** Le même, en coordonnées de la photo. */
    protected fun lumiere(canvas: Canvas, c: KeeperPhoto, halo: Bitmap, x: Float, y: Float, rx: Float, ry: Float, a: Float) =
        lumiere(canvas, halo, c.x(x), c.y(y), rx * c.k, ry * c.k, a)

    internal companion object {
        const val IMAGE_MS = 40L
        private const val PERIODE = 100_000.0
        private const val HALO_PX = 64

        /** Une pastille lumineuse, dessinée une fois puis réutilisée à toutes les tailles. */
        fun halo(r: Int, v: Int, b: Int): Bitmap = Bitmap.createBitmap(HALO_PX, HALO_PX, Bitmap.Config.ARGB_8888).also {
            val c = HALO_PX / 2f
            fun teinte(a: Float) = Color.argb((255 * a).toInt(), r, v, b)
            Canvas(it).drawCircle(c, c, c, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(c, c, c, intArrayOf(teinte(1f), teinte(0.55f), teinte(0.14f), teinte(0f)),
                    floatArrayOf(0f, 0.22f, 0.55f, 1f), Shader.TileMode.CLAMP)
            })
        }
    }
}

/** Où tombe la photo (repère 870 × 580) dans une vue qu'elle remplit : agrandie [k] fois, puis décalée. */
class KeeperPhoto private constructor(val k: Float, val dx: Float, val dy: Float) {

    fun x(px: Float) = dx + px * k
    fun y(py: Float) = dy + py * k

    /** La même chose pour une photo de [largeurPx] de large (une version plus nette, un jour). */
    fun matrice(largeurPx: Int) = Matrix().apply {
        val e = k * LARGEUR / largeurPx
        setScale(e, e)
        postTranslate(dx, dy)
    }

    companion object {
        const val LARGEUR = 870f
        const val HAUTEUR = 580f

        /** Comme `centerCrop`. */
        fun centree(l: Int, h: Int): KeeperPhoto {
            val k = max(l / LARGEUR, h / HAUTEUR)
            return KeeperPhoto(k, (l - LARGEUR * k) / 2f, (h - HAUTEUR * k) / 2f)
        }

        /** Calée en haut, les [haut] premiers pixels de la photo coupés. */
        fun calee(l: Int, h: Int, haut: Float): KeeperPhoto {
            val k = max(l / LARGEUR, h / (HAUTEUR - haut))
            return KeeperPhoto(k, (l - LARGEUR * k) / 2f, -haut * k)
        }
    }
}
