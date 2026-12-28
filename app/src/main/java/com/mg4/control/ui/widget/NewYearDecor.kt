package com.mg4.control.ui.widget

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import com.mg4.control.R
import com.mg4.control.debug.AppLogger
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Le décor d'une édition ([NewYearShow]) : le ciel, les étoiles de [Fireworks.Frame] ajoutées dessus, puis tout
 * ce qui passe devant elles et ce qu'elles éclairent. Créé par le fil qui dessine (lecture des images), dessiné
 * par le fil principal. Une image illisible manque, sans plus : le feu d'artifice se tire dans la nuit noire.
 */
abstract class NewYearDecor(private val res: Resources) {

    protected val image = Paint(Paint.FILTER_BITMAP_FLAG)
    protected val ajout = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    protected val clarte = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    protected val noir = Paint().apply { color = Color.BLACK }
    protected val source = Rect()
    protected val cible = RectF()

    /** L'image [b] du spectacle, à [t] secondes, sur [width] × [height] px. */
    abstract fun draw(c: Canvas, b: Fireworks.Frame, t: Float, width: Int, height: Int)

    protected fun lire(id: Int): Bitmap? = runCatching { BitmapFactory.decodeResource(res, id, BitmapFactory.Options().apply { inScaled = false }) }
        .onFailure { AppLogger.w("MG4_NEWYEAR", "décor illisible : ${it.javaClass.simpleName}") }.getOrNull()

    protected fun poser(c: Canvas, b: Bitmap, x: Float, y: Float, k: Float, p: Paint) {
        cible.set(x, y, x + b.width * k, y + b.height * k)
        c.drawBitmap(b, null, cible, p)
    }

    /** Les étoiles et leur lueur s'ajoutent au ciel, haut de [sol] px. */
    protected fun etoiles(c: Canvas, b: Fireworks.Frame, width: Int, sol: Float) {
        source.set(0, 0, b.sky.width, b.sky.height)
        cible.set(0f, 0f, width.toFloat(), sol)
        ajout.alpha = 255
        c.drawBitmap(b.sky, source, cible, ajout)
        source.set(0, 0, b.glow.width, b.glow.height)
        ajout.alpha = 235
        c.drawBitmap(b.glow, source, cible, ajout)
    }
}

/**
 * 2027 : collines douces et petit village au bord du lac. Deux images de 1920 px de large : `new_year_sky`, le
 * ciel jusqu'à l'eau, et `new_year_land`, transparente au-dessus des crêtes, qui se pose par-dessus les étoiles :
 * les fusées montent de derrière les collines. Son eau est à demi transparente : le reflet, dessiné dessous,
 * passe entre les vagues.
 */
class LakeDecor(res: Resources) : NewYearDecor(res) {

    private val voute = lire(R.drawable.new_year_sky)
    private val terre = lire(R.drawable.new_year_land)

    override fun draw(c: Canvas, b: Fireworks.Frame, t: Float, width: Int, height: Int) {
        val e = height / Fireworks.SCENE
        val sol = Fireworks.HORIZON * e
        // Le décor remplit l'écran, son eau à la hauteur de la nôtre ; ce qui dépasse sort de l'écran.
        val k = max(width / DECOR_L, max(sol / DECOR_EAU, (height - sol) / (DECOR_H - DECOR_EAU)))
        val gauche = (width - DECOR_L * k) / 2f
        val haut = sol - DECOR_EAU * k

        c.drawColor(Color.BLACK)
        voute?.let { poser(c, it, gauche, haut, k, image) }
        etoiles(c, b, width, sol)
        // Les mêmes, renversées dans l'eau.
        c.drawRect(0f, sol, width.toFloat(), height.toFloat(), noir)
        reflet(c, b.sky, sol, e, t, width, height)
        source.set(0, 0, b.glow.width, b.glow.height)
        c.save()
        c.translate(0f, sol)
        c.scale(1f, -1f)
        cible.set(0f, sol - height, width.toFloat(), 0f)
        ajout.alpha = 190
        c.drawBitmap(b.glow, source, cible, ajout)
        c.restore()
        terre?.let {
            poser(c, it, gauche, haut + DECOR_TERRE * k, k, image)
            // Chaque éclat éclaire le paysage de sa couleur.
            if (b.light > .02f) {
                clarte.colorFilter = LightingColorFilter(Color.rgb(teinte(Color.red(b.tint)), teinte(Color.green(b.tint)), teinte(Color.blue(b.tint))), 0)
                clarte.alpha = (105f * min(1f, b.light)).roundToInt()
                poser(c, it, gauche, haut + DECOR_TERRE * k, k, clarte)
            }
        }
    }

    /** À moitié la couleur de l'éclat, à moitié blanc. */
    private fun teinte(v: Int) = (130 + v / 2).coerceAtMost(255)

    /** Le ciel renversé, tassé, en fines bandes que les vagues déplacent. */
    private fun reflet(c: Canvas, b: Bitmap, sol: Float, e: Float, t: Float, width: Int, height: Int) {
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
            ajout.alpha = (255f * .95f * (1f - i / (BANDES * 1.5f)) * (.8f + .2f * sin(i * 1.3f + t * 2.7f))).roundToInt()
            c.drawBitmap(b, source, cible, ajout)
        }
    }

    private companion object {
        const val BANDES = 41
        /** En pixels des images : taille de la scène, niveau de l'eau, haut de `new_year_land`. */
        const val DECOR_L = 1920f
        const val DECOR_H = 720f
        const val DECOR_EAU = 597f
        const val DECOR_TERRE = 400f
    }
}

/**
 * 2028 : la MG4 garée face à la ville, d'après ses deux images (avec et sans la voiture, 2026-12-28). Séparées,
 * elles permettent de l'éclairer pour elle-même : la voiture est posée sombre, puis trois calques ajoutent ce que
 * reçoivent le flanc (éclats de gauche), le hayon (de droite) et l'arête du toit, à contre-jour. Ses feux n'y sont
 * pas : ils restent rouges. Le sol de `new_year_2028_land` est transparent là où le bitume est mouillé : la lueur
 * du ciel ([Fireworks.Frame.ground]), dessinée dessous, passe à travers.
 */
class TerraceDecor(res: Resources) : NewYearDecor(res) {

    private val voute = lire(R.drawable.new_year_2028_sky)
    private val terre = lire(R.drawable.new_year_2028_land)
    private val voiture = lire(R.drawable.new_year_2028_car)
    /** Dans l'ordre de [Fireworks.Frame.sides]. */
    private val faces = arrayOf(lire(R.drawable.new_year_2028_flank), lire(R.drawable.new_year_2028_hatch), lire(R.drawable.new_year_2028_rim))
    /** Les vitres latérales, puis la lunette : deux surfaces, deux reflets. */
    private val vitres = arrayOf(Path(), Path())
    private var taille = 0L

    override fun draw(c: Canvas, b: Fireworks.Frame, t: Float, width: Int, height: Int) {
        val e = height / Fireworks.SCENE
        // La scène remplit l'écran ; ce qui dépasse sort de l'écran.
        val k = max(width / DECOR_L, height / DECOR_H)
        val gauche = (width - DECOR_L * k) / 2f
        val haut = (height - DECOR_H * k) / 2f
        val sol = haut + SOL * k

        c.drawColor(Color.BLACK)
        // Les étoiles du ciel un peu en retrait : les éclats ressortent.
        image.alpha = 200
        voute?.let { poser(c, it, gauche, haut, k, image) }
        image.alpha = 255
        etoiles(c, b, width, Fireworks.HORIZON * e)
        c.drawRect(0f, sol, width.toFloat(), height.toFloat(), noir)
        source.set(0, 0, b.ground.width, b.ground.height)
        cible.set(0f, sol, width.toFloat(), height.toFloat())
        ajout.alpha = 255
        c.drawBitmap(b.ground, source, cible, ajout)
        terre?.let {
            poser(c, it, gauche, haut + TERRE * k, k, image)
            if (b.light > .02f) {
                clarte.colorFilter = LightingColorFilter(Color.rgb(teinte(Color.red(b.tint)), teinte(Color.green(b.tint)), teinte(Color.blue(b.tint))), 0)
                clarte.alpha = (150f * min(1f, b.light)).roundToInt()
                poser(c, it, gauche, haut + TERRE * k, k, clarte)
            }
        }
        voiture?.let { poser(c, it, gauche + VOITURE_X * k, haut + VOITURE_Y * k, k, image) } ?: return
        for (n in faces.indices) {
            val face = faces[n] ?: continue
            val f = b.sides[n]
            if (f[0] < .02f) continue
            // Plafonnée en douceur : deux éclats ensemble ne brûlent pas la carrosserie.
            val force = (1f - exp(-1.15f * f[0])) * if (n == 2) 1f else .92f
            clarte.colorFilter = LightingColorFilter(Color.rgb(octet(f[1]), octet(f[2]), octet(f[3])), 0)
            clarte.alpha = (255f * force).roundToInt()
            poser(c, face, gauche + (if (n == 1) HAYON_X else VOITURE_X) * k, haut + VOITURE_Y * k, k, clarte)
        }
        refleter(c, b, gauche, haut, k, width, height)
    }

    private fun octet(v: Float) = (255f * v).roundToInt().coerceIn(0, 255)
    private fun teinte(v: Int) = 30 + v * 7 / 8

    /** La lueur des éclats dans les vitres ; jamais leurs étoiles : « 2028 » s'y lirait à l'envers. */
    private fun refleter(c: Canvas, b: Fireworks.Frame, gauche: Float, haut: Float, k: Float, width: Int, height: Int) {
        if (taille != width * 100_000L + height) {
            taille = width * 100_000L + height
            vitres.forEach { it.reset() }
            for ((n, v) in VITRES.withIndex()) {
                val p = vitres[if (n == VITRES.lastIndex) 1 else 0]
                for (i in v.indices step 2) {
                    val x = gauche + v[i] * k
                    val y = haut + v[i + 1] * k
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
            }
        }
        // La moitié droite du ciel, au-dessus de la voiture, renversée.
        source.set(b.glow.width / 2, 0, b.glow.width, b.glow.height * 3 / 4)
        ajout.alpha = 170
        for (i in vitres.indices) {
            c.save()
            c.clipPath(vitres[i])
            c.translate(gauche + (if (i == 0) FLANC_DROITE else LUNETTE_DROITE) * k, haut + VITRES_Y * k)
            c.scale(-1f, 1f)
            cible.set(0f, 0f, VITRES_L * k, VITRES_H * k)
            c.drawBitmap(b.glow, source, cible, ajout)
            c.restore()
        }
    }

    private companion object {
        /** En pixels de la scène, 1920 × 720 : bord du sol, haut de l'image de la terre, coin des calques. */
        const val DECOR_L = 1920f
        const val DECOR_H = 720f
        const val SOL = 534f
        const val TERRE = 330f
        const val VOITURE_X = 1120f
        const val VOITURE_Y = 290f
        const val HAYON_X = 1400f
        const val FLANC_DROITE = 1517f
        const val LUNETTE_DROITE = 1787f
        const val VITRES_L = 330f
        const val VITRES_Y = 313f
        const val VITRES_H = 100f
        /** Avant, arrière, custode, et la lunette sans son essuie-glace. */
        val VITRES = arrayOf(
            floatArrayOf(1255f, 403f, 1265f, 371f, 1286f, 352f, 1312f, 336f, 1331f, 330f, 1350f, 328f, 1318f, 394f),
            floatArrayOf(1337f, 393f, 1362f, 329f, 1429f, 329f, 1438f, 382f),
            floatArrayOf(1443f, 382f, 1435f, 329f, 1458f, 331f, 1474f, 343f, 1493f, 382f),
            floatArrayOf(1508f, 382f, 1499f, 352f, 1583f, 364f, 1596f, 344f, 1614f, 344f, 1634f, 364f, 1672f, 358f, 1692f, 350f, 1727f, 382f, 1655f, 382f, 1654f, 366f, 1636f, 366f, 1607f, 369f, 1589f, 375f, 1588f, 382f))
    }
}
