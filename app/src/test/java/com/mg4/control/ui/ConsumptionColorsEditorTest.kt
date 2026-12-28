package com.mg4.control.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.model.ClusterBlock
import com.mg4.control.model.ClusterConfig
import com.mg4.control.model.ClusterInfo
import com.mg4.control.model.ClusterLayout
import com.mg4.control.model.ClusterModule
import com.mg4.control.model.ClusterModuleDef
import com.mg4.control.ui.widget.ClusterGaugeView
import com.mg4.control.util.ConsumptionColorSetting
import com.mg4.control.util.LocaleHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

/**
 * Couleurs de la consommation actives (2026-12-20) : l'éditeur du module ne propose plus de couleur
 * fixe là où les tranches s'appliquent (case Consommation en direct, jauge du module Consommation).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "fr-w1920dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConsumptionColorsEditorTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    @After fun francais() = LocaleHelper.setLanguage(app, "fr")

    private fun tous(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v; if (v is ViewGroup) for (i in 0 until v.childCount) tous(v.getChildAt(i), out); return out
    }

    private val disposition = ClusterLayout(slots = listOf(ClusterBlock(ClusterInfo.LIVE_CONSUMPTION), ClusterBlock(ClusterInfo.TRIP_AVERAGE)))

    /** Les textes du panneau quand [selection] est choisie dans un module [module]. */
    private fun panneau(module: ClusterModule, selection: Int, capture: String? = null): List<String> {
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        a.setTheme(R.style.Theme_MG4Control)
        val ed = ClusterLayoutEditor(a, ClusterModuleDef("c", "Essai", module.key, layout = disposition),
            false, "", null, ClusterConfig(), surEnregistre = {})
        ed.ouvrir()
        shadowOf(Looper.getMainLooper()).idle()
        ClusterLayoutEditor::class.java.getDeclaredField("selection").apply { isAccessible = true }.setInt(ed, selection)
        ClusterLayoutEditor::class.java.getDeclaredMethod("maj").apply { isAccessible = true }.invoke(ed)
        shadowOf(Looper.getMainLooper()).idle()
        val p = ShadowDialog.getLatestDialog().findViewById<LinearLayout>(R.id.panel_cluster_layout)
        val textes = tous(p).filter { it.visibility == View.VISIBLE }.filterIsInstance<TextView>().map { it.text.toString() }
        val dossier = System.getenv("CAPTURE_DIR")
        if (capture != null && dossier != null) {
            p.measure(View.MeasureSpec.makeMeasureSpec(p.width.coerceAtLeast(560), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            p.layout(0, 0, p.measuredWidth, p.measuredHeight)
            val b = Bitmap.createBitmap(p.measuredWidth, p.measuredHeight, Bitmap.Config.ARGB_8888)
            b.eraseColor(app.getColor(R.color.dash_card)); p.draw(Canvas(b))
            File(dossier).mkdirs()
            File(dossier, capture).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return textes
    }

    private val couleurValeur get() = app.getString(R.string.cluster_layout_value_color)
    private val couleurConso get() = app.getString(R.string.cluster_layout_color_consumption)
    private val couleurRecup get() = app.getString(R.string.cluster_layout_color_regen)
    private val note get() = app.getString(R.string.cluster_layout_color_by_consumption)

    @Test
    fun `option coupee - les couleurs fixes sont proposees comme avant`() {
        ConsumptionColorSetting.setOn(app, false)
        val c = panneau(ClusterModule.CONSUMPTION, 0, "editeur_case_option_off.png")
        assertTrue(couleurValeur in c); assertFalse(note in c)
        val j = panneau(ClusterModule.CONSUMPTION, ClusterGaugeView.JAUGE, "editeur_jauge_option_off.png")
        assertTrue(couleurConso in j); assertFalse(note in j)
    }

    @Test
    fun `option active - case Consommation en direct et jauge Consommation sans couleur fixe`() {
        ConsumptionColorSetting.setOn(app, true)
        val c = panneau(ClusterModule.CONSUMPTION, 0, "editeur_case_option_on.png")
        assertFalse(couleurValeur in c); assertTrue(note in c)
        val j = panneau(ClusterModule.CONSUMPTION, ClusterGaugeView.JAUGE, "editeur_jauge_option_on.png")
        assertFalse(couleurConso in j); assertTrue(couleurRecup in j); assertTrue(note in j)
    }

    @Test
    fun `option active - les autres gardent leur couleur fixe`() {
        ConsumptionColorSetting.setOn(app, true)
        // Une autre case.
        val autre = panneau(ClusterModule.CONSUMPTION, 1)
        assertTrue(couleurValeur in autre); assertFalse(note in autre)
        // La jauge de Puissance ne suit pas les tranches.
        val puissance = panneau(ClusterModule.POWER, ClusterGaugeView.JAUGE)
        assertTrue(couleurConso in puissance); assertFalse(note in puissance)
        assertEquals(1, puissance.count { it == couleurRecup })
    }
}
