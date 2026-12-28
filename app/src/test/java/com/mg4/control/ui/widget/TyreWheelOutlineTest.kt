package com.mg4.control.ui.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.model.ClusterLayout
import com.mg4.control.model.ClusterModule
import com.mg4.control.model.TyrePressure
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import kotlin.math.abs

/**
 * Issue #279, second retour (2026-12-02) : les roues ont le même contour que la carrosserie, dans la
 * fenêtre Pression des pneus comme dans le module Pneus de l'écran conducteur. Le contour d'une roue
 * déborde à l'extérieur de la voiture : la couleur du contour apparaît donc plus à gauche que le
 * remplissage de la roue avant gauche. Sans contour, le premier pixel de contour est celui de la
 * carrosserie, bien à droite de la roue.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TyreWheelOutlineTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun proche(a: Int, b: Int) =
        abs(Color.red(a) - Color.red(b)) < 14 && abs(Color.green(a) - Color.green(b)) < 14 && abs(Color.blue(a) - Color.blue(b)) < 14

    /** Première colonne (de gauche) où apparaît [couleur], dans la moitié haute de l'image. */
    private fun premiereColonne(b: Bitmap, couleur: Int): Int {
        for (x in 0 until b.width) for (y in 0 until b.height / 2) if (proche(b.getPixel(x, y), couleur)) return x
        return Int.MAX_VALUE
    }

    /**
     * Sur l'écran conducteur, les chiffres sont juste à gauche de la voiture : on part du milieu et on
     * marche vers la gauche, ligne par ligne, jusqu'au fond. Vrai si, sur une ligne de la roue avant
     * gauche, le dernier pixel de contour est plus à gauche que le dernier pixel de roue.
     */
    private fun contourAutourDeLaRoue(b: Bitmap, contour: Int, roue: Int): Boolean {
        val fond = b.getPixel(2, 2)
        for (y in b.height / 8 until b.height / 2) {
            var xContour = Int.MAX_VALUE
            var xRoue = Int.MAX_VALUE
            var vide = 0
            for (x in b.width / 2 downTo 0) {
                val p = b.getPixel(x, y)
                if (proche(p, contour)) xContour = x
                if (proche(p, roue)) xRoue = x
                vide = if (proche(p, fond)) vide + 1 else 0
                if (vide >= 4) break
            }
            if (xRoue != Int.MAX_VALUE && xContour < xRoue) return true
        }
        return false
    }

    @Test
    fun `fenetre, les roues portent le contour de la carrosserie`() {
        val roue = Color.rgb(0x16, 0xA3, 0x4A)
        val vue = TyreCarView(ctx).apply { couleurs = IntArray(4) { roue } }
        vue.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY))
        vue.layout(0, 0, 200, 400)
        val b = Bitmap.createBitmap(200, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        vue.draw(Canvas(b))
        val contour = premiereColonne(b, ctx.getColor(R.color.tyre_car_outline))
        val remplissage = premiereColonne(b, roue)
        assertTrue("contour $contour, roue $remplissage", contour < remplissage)
    }

    @Test
    fun `ecran conducteur, les roues portent le contour de la carrosserie`() {
        val vue = ClusterGaugeView(ctx)
        val spec = View.MeasureSpec.makeMeasureSpec(520, View.MeasureSpec.EXACTLY)
        vue.measure(spec, spec)
        vue.layout(0, 0, 520, 520)
        // Roue avant gauche en alerte : orange, bien distincte de la carrosserie (une roue normale,
        // #3C4250, se confond avec elle #3A3E48 pour ce test).
        val pneus = TyrePressure.display(listOf(198, 248, 248, 256), listOf(3, 0, 0, 0), TyrePressure.PressureUnit.BAR, Locale.FRANCE)
        vue.montrer(ClusterGaugeView.Contenu(module = ClusterModule.TYRES, kw = 0f, kmh = 0f, pastille = null, moyenneWhKm = 0f,
            recupWh = 0f, disposition = ClusterLayout(slots = listOf(null, null, null, null)), pneus = pneus), 0L)
        val b = Bitmap.createBitmap(520, 520, Bitmap.Config.ARGB_8888)
        vue.draw(Canvas(b))
        val orange = ctx.createConfigurationContext(android.content.res.Configuration(ctx.resources.configuration).apply {
            uiMode = (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or android.content.res.Configuration.UI_MODE_NIGHT_YES
        }).getColor(R.color.dash_warn)
        assertTrue(contourAutourDeLaRoue(b, Color.rgb(0xBC, 0xC3, 0xCF), orange))
    }
}
