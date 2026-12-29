package com.mg4.control.ui.widget

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

/**
 * La scène de bonne année : la MG4 devant la ville. L'année s'écrit à gauche, les éclats éclairent la voiture du côté
 * où ils sont, ses feux restent rouges. Points relevés sur l'écran de 1920 × 720 ; images si CAPTURE_DIR.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class NewYearSceneTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val show = NewYearShow(2028)

    private fun vue(l: Int = 1920, h: Int = 720, textes: Boolean = false, show: NewYearShow = this.show) =
        (if (textes) FireworksView(ctx, show, ctx.getString(R.string.new_year_title, show.year), ctx.getString(R.string.new_year_thanks), ctx.getString(R.string.new_year_touch))
        else FireworksView(ctx, show, "", "", "")).also {
            it.measure(View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            it.layout(0, 0, l, h)
        }

    private fun capture(v: FireworksView, t: Float): Bitmap {
        v.montrer(t)
        return Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
    }

    /** Moyenne rouge, verte, bleue d'un rectangle. */
    private fun moyenne(b: Bitmap, x: IntRange, y: IntRange): FloatArray {
        val s = FloatArray(3)
        var n = 0
        for (j in y) for (i in x) { val p = b.getPixel(i, j); s[0] += Color.red(p); s[1] += Color.green(p); s[2] += Color.blue(p); n++ }
        return FloatArray(3) { s[it] / n }
    }
    private fun lum(b: Bitmap, x: IntRange, y: IntRange) = moyenne(b, x, y).sum()

    private val portes = 1260..1340 to 440..500
    private val hayon = 1600..1720 to 480..500

    /** Points dorés d'un rectangle du ciel, calculé à la moitié de la taille. */
    private fun clairs(t: Float, x: IntRange, y: IntRange, show: NewYearShow = this.show): Int {
        val f = Fireworks(960, 298, show)
        val b = f.newFrame().also { f.draw(it, t) }.sky
        var n = 0
        for (j in y) for (i in x) { val p = b.getPixel(i, j); if (Color.red(p) > 150 && Color.red(p) > Color.blue(p)) n++ }
        return n
    }

    @Test
    fun `chaque annee s ecrit a la meme place, avec les memes eclats`() {
        val images = (2027..2050).associateWith { capture(vue(textes = true, show = NewYearShow(it)), 7.6f) }
        for ((an, b) in images) {
            assertTrue("$an : ${clairs(7f, 80..500, 10..130, NewYearShow(an))}", clairs(7f, 80..500, 10..130, NewYearShow(an)) > 700)
            // À droite, le ciel au-dessus de la voiture et la voiture : les mêmes à chaque fois, à la lueur de l'année près.
            for (j in 0 until 720 step 9) for (i in 1200 until 1920 step 9) {
                val (p, q) = b.getPixel(i, j) to images.getValue(2028).getPixel(i, j)
                assertTrue("$an en $i, $j", abs(Color.red(p) - Color.red(q)) < 12 && abs(Color.blue(p) - Color.blue(q)) < 12)
            }
        }
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        for (an in listOf(2027, 2029, 2031, 2044))
            File(dossier, "nouvel_an_$an.png").outputStream().use { images.getValue(an).compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `l annee s ecrit a gauche, sans toucher la voiture, puis retombe`() {
        // Le ciel est calculé à la moitié de la taille.
        assertTrue("nuit au départ", clairs(.1f, 80..500, 10..130) < 10)
        assertTrue("écrite : ${clairs(7f, 80..500, 10..130)}", clairs(7f, 80..500, 10..130) > 800)
        assertTrue("retombée : ${clairs(19.9f, 80..500, 10..130)}", clairs(19.9f, 80..500, 10..130) < 100)
    }

    @Test
    fun `chaque face s eclaire du cote de l eclat`() {
        val v = vue()
        val nuit = capture(v, 0f)
        fun gain(t: Float, zone: Pair<IntRange, IntRange>) = lum(capture(v, t), zone.first, zone.second) / lum(nuit, zone.first, zone.second)
        // 1,5 s : la pivoine rouge, à gauche. Le flanc rougit, le hayon presque pas.
        assertTrue("flanc ${gain(1.5f, portes)}, hayon ${gain(1.5f, hayon)}", gain(1.5f, portes) > 1.2f && gain(1.5f, portes) > gain(1.5f, hayon) + .1f)
        val flanc = moyenne(capture(v, 1.5f), portes.first, portes.second)
        val avant = moyenne(nuit, portes.first, portes.second)
        assertTrue("rouge ${flanc.toList()} / ${avant.toList()}", flanc[0] - avant[0] > (flanc[2] - avant[2]) * 1.3f)
    }

    @Test
    fun `les feux arriere restent rouges sous un eclat vert`() {
        val v = vue()
        val x = 1478..1492
        val y = 425..438
        val nuit = moyenne(capture(v, 0f), x, y)
        val vert = moyenne(capture(v, 4.9f), x, y)
        for (i in 0..2) assertTrue("${nuit.toList()} -> ${vert.toList()}", abs(nuit[i] - vert[i]) < 14f)
        assertTrue("rouges : ${nuit.toList()}", nuit[0] > nuit[1] * 1.2f && nuit[0] > nuit[2] * 1.2f)
    }

    @Test
    fun `l essuie-glace reste noir, et la lunette n a pas de couture`() {
        val v = vue()
        val nuit = capture(v, 0f)
        val b = capture(v, 16.3f)
        // Le bras, sur la lunette.
        val (avec, sans) = lum(b, 1610..1640, 373..377) to lum(nuit, 1610..1640, 373..377)
        assertTrue("essuie-glace $sans -> $avec", avec < sans + 45f)
        // Au droit du bord des vitres latérales : pas de marche verticale dans la lunette.
        fun marche(x: Int) = abs((lum(b, x - 4..x - 2, 365..378) - lum(nuit, x - 4..x - 2, 365..378)) - (lum(b, x + 2..x + 4, 365..378) - lum(nuit, x + 2..x + 4, 365..378)))
        // Le dégradé du reflet donne une trentaine partout ; une couture, le double.
        assertTrue("couture ${marche(1517)} / ${marche(1529)}", marche(1517) < marche(1529) + 12f)
    }

    @Test
    fun `les etoiles passent derriere la voiture et les collines`() {
        val v = vue()
        val nuit = capture(v, .1f)
        // Avant le premier éclat, les fusées montent : rien devant la voiture ni sous la crête.
        for (t in listOf(.3f, .9f)) {
            val b = capture(v, t)
            var ecart = 0
            for (j in 420 until 530 step 2) for (i in 0 until 1920 step 2) ecart = maxOf(ecart, abs(Color.red(b.getPixel(i, j)) - Color.red(nuit.getPixel(i, j))))
            assertTrue("$t s : $ecart", ecart < 12)
        }
    }

    @Test
    fun `le sol mouille prend la couleur de l eclat`() {
        val v = vue()
        val x = 380..500
        val y = 560..700
        val nuit = moyenne(capture(v, 0f), x, y)
        val rouge = moyenne(capture(v, 1.5f), x, y)
        assertTrue("${nuit.toList()} -> ${rouge.toList()}", rouge[0] - nuit[0] > 12f && rouge[0] - nuit[0] > (rouge[2] - nuit[2]) * 1.5f)
    }

    @Test
    fun `le decor et la voiture tiennent a toute taille`() {
        for ((l, h) in listOf(1920 to 720, 1920 to 640, 1778 to 640, 1280 to 480, 800 to 800)) {
            val b = capture(vue(l, h), 0f)
            for (x in listOf(0, l / 2, l - 1)) for (y in listOf(0, h - 1)) assertTrue("$l × $h, vide en $x, $y", Color.alpha(b.getPixel(x, y)) == 255 && lum(b, (x - 9).coerceAtLeast(0)..(x + 9).coerceAtMost(l - 1), (y - 9).coerceAtLeast(0)..(y + 9).coerceAtMost(h - 1)) > 3f)
            // La carrosserie blanche, à droite.
            if (l > h * 2) assertTrue("$l × $h", lum(b, l * 66 / 100..l * 69 / 100, h * 62 / 100..h * 68 / 100) > 200f)
        }
    }

    @Test
    fun `chaque instant se dessine, a toute qualite`() {
        for ((l, h) in listOf(960 to 298, 889 to 265, 400 to 400)) {
            val f = Fireworks(l, h, show)
            val b = f.newFrame()
            var t = 0f
            while (t < 21f) { f.draw(b, t, if ((t * 2).toInt() % 2 == 0) 1f else .3f); t += .37f }
        }
    }

    @Test
    fun `le message arrive apres l annee, au-dessus des collines`() {
        assertEquals("Bonne année 2028 !", ctx.getString(R.string.new_year_title, 2028))
        val v = vue(textes = true)
        assertTrue(lum(capture(v, 7.5f), 330..820, 280..320) > lum(capture(v, 4.6f), 330..820, 280..320) * 2)
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        for (t in listOf(0f, 1.5f, 2.6f, 4.9f, 7.6f, 10.9f, 14.6f, 16.3f))
            File(dossier, "mg4_2028_%04.1f.png".format(java.util.Locale.US, t)).outputStream().use { capture(v, t).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val c = Fireworks(960, 298, show)
        val f = c.newFrame()
        val couts = (0 until 200).map { i -> val d = System.nanoTime(); c.draw(f, i * .1f, 1f); (System.nanoTime() - d) / 1e6 }.drop(20)
        File(dossier, "couts_2028.txt").writeText("moyenne ${"%.1f".format(couts.average())} ms, pire ${"%.1f".format(couts.max())} ms\n")
    }
}
