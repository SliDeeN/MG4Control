package com.mg4.control.ui.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.model.ClusterGaugeStyle
import com.mg4.control.model.ClusterModule
import com.mg4.control.model.ConsumptionColors
import com.mg4.control.model.DistanceUnit
import com.mg4.control.util.LocaleHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Couleurs de la consommation en direct sur la jauge de consommation (2026-12-20) : l'anneau, son chiffre, la barre discrète. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClusterGaugeColorsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()
    private val pal = ConsumptionColors.Palette(ConsumptionColors.Seuils(150, 220), ConsumptionColors.DEFAULT_COLORS)
    private val vert = ConsumptionColors.DEFAULT_COLORS[0]
    private val orange = ConsumptionColors.DEFAULT_COLORS[1]
    private val rouge = ConsumptionColors.DEFAULT_COLORS[2]

    private fun vue(kw: Float, kmh: Float, p: ConsumptionColors.Palette? = pal, d: DistanceUnit = DistanceUnit.KM,
                    style: ClusterGaugeStyle = ClusterGaugeStyle.DYNAMIC, module: ClusterModule = ClusterModule.CONSUMPTION): ClusterGaugeView {
        val v = ClusterGaugeView(LocaleHelper.applyLocale(app))
        val s = View.MeasureSpec.makeMeasureSpec(260, View.MeasureSpec.EXACTLY)
        v.measure(s, s); v.layout(0, 0, 260, 260)
        v.montrer(ClusterGaugeView.Contenu(module = module, kw = kw, kmh = kmh, pastille = null, moyenneWhKm = 168f, recupWh = 900f,
            distance = d, style = style, couleursConso = p), 0L)
        shadowOf(Looper.getMainLooper()).idle()
        return v
    }

    @Test
    fun `l anneau prend la couleur de la tranche, en km comme en miles`() {
        assertEquals(vert, vue(12f, 100f).couleurTranche())
        assertEquals(orange, vue(18f, 100f).couleurTranche())
        assertEquals(rouge, vue(26f, 100f).couleurTranche())
        // 180 Wh/km = 290 Wh/mi affichés : toujours « moyenne ».
        assertEquals(orange, vue(18f, 100f, d = DistanceUnit.MILES).couleurTranche())
        assertEquals(orange, vue(18f, 100f, style = ClusterGaugeStyle.DISCREET).couleurTranche())
    }

    @Test
    fun `rien en recuperation, en kW, sans reglage ni sur la jauge de puissance`() {
        assertNull(vue(-25f, 60f).couleurTranche())
        assertNull(vue(2f, 0f).couleurTranche())
        assertNull(vue(18f, 100f, p = null).couleurTranche())
        assertNull(vue(18f, 100f, module = ClusterModule.POWER).couleurTranche())
    }

    @Test
    fun `capture when asked`() {
        val dossier = File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        val etats = listOf(1.2f to 0f, 12f to 100f, 18f to 100f, 26f to 100f, -25f to 60f)
        val b = Bitmap.createBitmap(2 * 265 * etats.size, 2 * 265 * 2, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); c.drawColor(0xFF404040.toInt()); c.scale(2f, 2f)
        for ((y, style) in listOf(ClusterGaugeStyle.DYNAMIC, ClusterGaugeStyle.DISCREET).withIndex())
            for ((x, e) in etats.withIndex()) {
                val v = vue(e.first, e.second, style = style)
                val i = Bitmap.createBitmap(260, 260, Bitmap.Config.ARGB_8888); Canvas(i).also { it.drawColor(0xFF000000.toInt()); v.draw(it) }
                c.drawBitmap(i, x * 265f, y * 265f, null)
            }
        File(dossier, "conso_couleurs_5_jauges.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
