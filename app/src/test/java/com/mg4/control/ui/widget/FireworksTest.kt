package com.mg4.control.ui.widget

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Les étoiles du feu d'artifice de bonne année ; la scène entière est dans [NewYearSceneTest]. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class FireworksTest {

    private fun image(t: Float, quality: Float = 1f): Bitmap {
        val f = Fireworks(960, 298, NewYearShow(2027))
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
    fun `le zero est creux`() {
        val b = image(7f)
        // Le « 0 » est le 2e chiffre, centré à 0,3 × 1282 − 69.
        assertTrue(clairs(b, 307f, 82f, 325f, 112f) < .01f)
        assertTrue(clairs(b, 273f, 60f, 359f, 134f) > .03f)
    }

    @Test
    fun `chaque instant se dessine, a toute qualite et a toute taille`() {
        for ((l, h) in listOf(960 to 298, 889 to 265, 400 to 400)) {
            val f = Fireworks(l, h, NewYearShow(2027))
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
        // La pivoine rouge d'ouverture, à 308 × 122 : des étoiles dans chaque huitième de tour.
        val b = image(2f, .3f)
        val k = b.height / Fireworks.HORIZON
        val parts = IntArray(8)
        for (y in 0 until (262 * k).toInt()) for (x in (148 * k).toInt() until (468 * k).toInt()) {
            val p = b.getPixel(x, y)
            if (Color.red(p) + Color.green(p) + Color.blue(p) < 200) continue
            val angle = kotlin.math.atan2(y / k - 130f, x / k - 308f) + Math.PI.toFloat()
            parts[(angle / (2 * Math.PI.toFloat()) * 8).toInt().coerceIn(0, 7)]++
        }
        assertTrue(parts.toList().toString(), parts.min() > 0 && parts.max() < parts.min() * 6)
    }

    @Test
    fun `la lueur d un eclat naissant n est pas un carre`() {
        // La pivoine bleue d'ouverture, 0,1 s après l'éclat : saturés, les points de la petite image feraient un carré.
        val f = Fireworks(960, 298, NewYearShow(2027))
        val b = f.newFrame().also { f.draw(it, 2.45f) }.glow
        var satures = 0
        for (y in 0 until b.height) for (x in 0 until b.width) if (Color.red(b.getPixel(x, y)) > 250) satures++
        assertTrue("$satures", satures < 6)
    }

    @Test
    fun `un eclat eclaire le paysage de sa couleur, la nuit non`() {
        val f = Fireworks(960, 298, NewYearShow(2027))
        val b = f.newFrame()
        f.draw(b, .1f)
        assertEquals(0f, b.light, 0f)
        f.draw(b, 1.4f)
        assertTrue("lumière ${b.light}", b.light > .5f)
        assertTrue("rouge", Color.red(b.tint) > Color.blue(b.tint) * 2)
    }
}
