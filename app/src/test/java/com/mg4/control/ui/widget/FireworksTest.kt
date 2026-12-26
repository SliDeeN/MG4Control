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
        val f = Fireworks(960, 298, "2027")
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
        assertTrue("écrite : ${part(7f)}", part(7f) > .04f)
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
            val f = Fireworks(l, h, "2027")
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

    private fun vue(titre: String, merci: String, toucher: String) = FireworksView(ctx, "2027", titre, merci, toucher).also {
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
        assertTrue("reflet", lum(pleine, 600..1300, 610..700) > lum(nuit, 600..1300, 610..700) * 2)
        // La lueur éclaire aussi le ciel, pas seulement l'eau : autour des chiffres, plus clair que la nuit.
        val (avec, sans) = lum(pleine, 936..950, 200..320) to lum(nuit, 936..950, 200..320)
        assertTrue("lueur $avec / $sans", avec > sans * 1.5f)
        assertTrue("message", lum(pleine, 700..1200, 450..495) > lum(capture(v, 4.6f), 700..1200, 450..495))
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        for (t in listOf(.9f, 1.6f, 2.6f, 3.7f, 4.6f, 7.5f, 10.9f, 13.4f, 15.5f, 18f))
            File(dossier, "nouvel_an_%04.1f.png".format(java.util.Locale.US, t)).outputStream().use { capture(v, t).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val f = Fireworks(960, 298, "2027")
        val c = f.newFrame()
        for (q in listOf(1f, .56f, .3f)) {
            val couts = (0 until 200).map { i -> val d = System.nanoTime(); f.draw(c, i * .1f, q); (System.nanoTime() - d) / 1e6 }.drop(20)
            File(dossier, "couts.txt").appendText("qualité $q : moyenne ${"%.1f".format(couts.average())} ms, pire ${"%.1f".format(couts.max())} ms\n")
        }
    }
}
