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

/** Le feu d'artifice de bonne année : « 2027 » se lit, puis tout retombe ; images à voir si CAPTURE_DIR. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class FireworksTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()

    private fun image(t: Float, quality: Float = 1f): Bitmap {
        val f = Fireworks(960, 298, NewYearShow.LAKE_2027)
        return f.newFrame().also { f.draw(it, t, quality) }.sky
    }

    /** Part de points clairs dans un rectangle, en unités de la scène (480 de haut). */
    private fun clairs(b: Bitmap, x0: Float, y0: Float, x1: Float, y1: Float): Float {
        val k = b.height / Fireworks.HORIZON
        var n = 0
        var total = 0
        for (y in (y0 * k).toInt() until (y1 * k).toInt()) for (x in (x0 * k).toInt() until (x1 * k).toInt()) {
            total++
            val p = b.getPixel(x, y)
            if (Color.red(p) + Color.green(p) + Color.blue(p) > 330) n++
        }
        return n / total.toFloat()
    }

    @Test
    fun `l annee s ecrit au centre, puis s eteint`() {
        fun part(t: Float) = clairs(image(t), 350f, 95f, 930f, 250f)
        assertTrue("nuit au départ : ${part(0.1f)}", part(0.1f) < .01f)
        assertTrue("écrite : ${part(7f)}", part(7f) > .03f)
        assertTrue("tout est retombé à la fin : ${part(19.9f)}", part(19.9f) < .02f)
    }

    @Test
    fun `le zero est creux`() {
        val b = image(7f)
        // Le « 0 » est le 2e chiffre, centré à 640 − 73.
        assertTrue(clairs(b, 557f, 155f, 577f, 190f) < .01f)
        assertTrue(clairs(b, 520f, 140f, 614f, 205f) > .03f)
    }

    @Test
    fun `chaque instant se dessine, a toute qualite et a toute taille`() {
        for ((l, h) in listOf(960 to 298, 889 to 265, 400 to 400)) {
            val f = Fireworks(l, h, NewYearShow.LAKE_2027)
            val b = f.newFrame()
            var t = 0f
            while (t < 21f) { f.draw(b, t, if ((t * 2).toInt() % 2 == 0) 1f else .3f); t += .37f }
        }
    }

    @Test
    fun `moins d etoiles quand le boitier peine`() {
        val plein = clairs(image(4.9f), 0f, 0f, 1280f, 300f)
        assertTrue(clairs(image(4.9f, .3f), 0f, 0f, 1280f, 300f) < plein)
    }

    @Test
    fun `sans etoiles assez nombreuses, un eclat reste rond`() {
        // La pivoine rouge d'ouverture, à 300 × 150 : des étoiles dans chaque huitième de tour.
        val b = image(2f, .3f)
        val k = b.height / Fireworks.HORIZON
        val parts = IntArray(8)
        for (y in (20 * k).toInt() until (290 * k).toInt()) for (x in (140 * k).toInt() until (460 * k).toInt()) {
            val p = b.getPixel(x, y)
            if (Color.red(p) + Color.green(p) + Color.blue(p) < 200) continue
            val angle = kotlin.math.atan2(y / k - 158f, x / k - 300f) + Math.PI.toFloat()
            parts[(angle / (2 * Math.PI.toFloat()) * 8).toInt().coerceIn(0, 7)]++
        }
        assertTrue(parts.toList().toString(), parts.min() > 0 && parts.max() < parts.min() * 6)
    }

    @Test
    fun `la lueur d un eclat naissant n est pas un carre`() {
        // La pivoine bleue d'ouverture, 0,1 s après l'éclat : saturés, les points de la petite image feraient un carré.
        val f = Fireworks(960, 298, NewYearShow.LAKE_2027)
        val b = f.newFrame().also { f.draw(it, 2.45f) }.glow
        var satures = 0
        for (y in 0 until b.height) for (x in 0 until b.width) if (Color.red(b.getPixel(x, y)) > 250) satures++
        assertTrue("$satures", satures < 6)
    }

    @Test
    fun `un eclat eclaire le paysage de sa couleur, la nuit non`() {
        val f = Fireworks(960, 298, NewYearShow.LAKE_2027)
        val b = f.newFrame()
        f.draw(b, .1f)
        assertEquals(0f, b.light, 0f)
        f.draw(b, 1.4f)
        assertTrue("lumière ${b.light}", b.light > .5f)
        assertTrue("rouge", Color.red(b.tint) > Color.blue(b.tint) * 2)
    }

    @Test
    fun `le decor couvre l ecran a toute taille, l eau a sa place`() {
        for ((l, h) in listOf(1920 to 720, 1920 to 640, 1778 to 640, 1280 to 480, 800 to 800)) {
            val v = FireworksView(ctx, NewYearShow.LAKE_2027, "", "", "")
            v.measure(View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, l, h)
            v.montrer(.1f)
            val b = Bitmap.createBitmap(l, h, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
            for (x in listOf(0, l / 2, l - 1)) for (y in listOf(0, h / 2, h - 1)) assertTrue("$l × $h, vide en $x, $y", Color.blue(b.getPixel(x, y)) > 5)
            // Le village : ses fenêtres et ses lampes sont juste au-dessus de l'eau.
            val eau = (h * Fireworks.HORIZON / 480f).toInt()
            var lampes = 0
            for (y in eau - h / 24 until eau) for (x in l / 3 until 2 * l / 3) if (Color.red(b.getPixel(x, y)) > 150) lampes++
            assertTrue("$l × $h : $lampes", lampes > 20)
        }
    }

    @Test
    fun `les fusees montent de derriere les collines`() {
        // 1920 × 720 : avant le premier éclat, la fusée est encore sous la crête (à gauche, vers y = 430).
        val v = vue("", "", "")
        val nuit = capture(v, 0f)
        val montee = capture(v, .22f)
        var ecart = 0
        for (y in 500 until 590) for (x in 380 until 520) ecart = maxOf(ecart, kotlin.math.abs(Color.red(nuit.getPixel(x, y)) - Color.red(montee.getPixel(x, y))))
        assertTrue("$ecart", ecart < 12)
    }

    private fun vue(titre: String, merci: String, toucher: String) = FireworksView(ctx, NewYearShow.LAKE_2027, titre, merci, toucher).also {
        it.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        it.layout(0, 0, 1920, 720)
    }

    private fun capture(v: FireworksView, t: Float): Bitmap {
        v.montrer(t)
        return Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
    }

    @Test
    fun `le ciel se reflete dans l eau et le message arrive apres l annee`() {
        val v = vue(ctx.getString(R.string.new_year_title, 2027), ctx.getString(R.string.new_year_thanks), ctx.getString(R.string.new_year_touch))
        assertEquals("Bonne année 2027 !", ctx.getString(R.string.new_year_title, 2027))
        fun lum(b: Bitmap, x: IntRange, y: IntRange): Int { var s = 0; for (i in x step 7) for (j in y step 3) s += Color.red(b.getPixel(i, j)); return s }
        val nuit = capture(v, .1f)
        val pleine = capture(v, 7.5f)
        // Sous le premier « 2 », entre deux lampes du village : seule l'année peut éclairer l'eau.
        val (eau, eauNuit) = lum(pleine, 556..626, 640..700) to lum(nuit, 556..626, 640..700)
        assertTrue("reflet $eau / $eauNuit", eau > eauNuit * 2)
        // La lueur éclaire aussi le ciel, pas seulement l'eau : autour des chiffres, plus clair que la nuit.
        val (avec, sans) = lum(pleine, 936..950, 200..320) to lum(nuit, 936..950, 200..320)
        assertTrue("lueur $avec / $sans", avec > sans * 1.5f)
        assertTrue("message", lum(pleine, 700..1200, 415..455) > lum(capture(v, 4.6f), 700..1200, 415..455))
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        for (t in listOf(.9f, 1.6f, 2.6f, 3.7f, 4.6f, 7.5f, 10.9f, 13.4f, 15.5f, 18f))
            File(dossier, "nouvel_an_%04.1f.png".format(java.util.Locale.US, t)).outputStream().use { capture(v, t).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val f = Fireworks(960, 298, NewYearShow.LAKE_2027)
        val c = f.newFrame()
        for (q in listOf(1f, .56f, .3f)) {
            val couts = (0 until 200).map { i -> val d = System.nanoTime(); f.draw(c, i * .1f, q); (System.nanoTime() - d) / 1e6 }.drop(20)
            File(dossier, "couts.txt").appendText("qualité $q : moyenne ${"%.1f".format(couts.average())} ms, pire ${"%.1f".format(couts.max())} ms\n")
        }
    }
}
