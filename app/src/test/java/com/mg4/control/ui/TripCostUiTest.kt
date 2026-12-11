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
import com.mg4.control.model.ChargeSession
import com.mg4.control.model.ChargeType
import com.mg4.control.model.ClusterBlock
import com.mg4.control.model.ClusterConfig
import com.mg4.control.model.ClusterInfo
import com.mg4.control.model.ClusterLayout
import com.mg4.control.model.ClusterModule
import com.mg4.control.model.ClusterModuleDef
import com.mg4.control.model.DistanceUnit
import com.mg4.control.stats.StatsStore
import com.mg4.control.stats.TripCostPrice
import com.mg4.control.ui.widget.ClusterBlocks
import com.mg4.control.ui.widget.ClusterGaugeView
import com.mg4.control.util.LocaleHelper
import org.junit.After
import org.junit.Assert.assertEquals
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

/** Coût du trajet : la case de l'écran conducteur et son réglage, avec le prix des Statistiques sur 30 jours. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1920dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TripCostUiTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    @After
    fun francais() = LocaleHelper.setLanguage(app, "fr")

    private fun tous(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v; if (v is ViewGroup) for (i in 0 until v.childCount) tous(v.getChildAt(i), out); return out
    }

    /** 30 kWh à 0,20 + 10 kWh à 0,50 sur 30 jours : 0,275 €/kWh. */
    private fun prix() {
        val s = StatsStore(app)
        s.clear()
        s.saveSettings(s.settings().copy(enabled = true, priceAc = 0.20f, priceDc = 0.50f, currency = "€"))
        val t = System.currentTimeMillis()
        listOf(ChargeType.AC to 30f, ChargeType.DC to 10f).forEachIndexed { i, (type, kwh) ->
            s.addCharge(ChargeSession(startMs = t - (i + 2) * 86_400_000L, endMs = t - (i + 1) * 86_400_000L, type = type,
                socStart = 20f, socEnd = 80f, energyKwh = kwh, measuredPowerKw = null, outsideTempC = null))
        }
        TripCostPrice.invalidate()
    }

    private val disposition = ClusterLayout(slots = listOf(
        ClusterBlock(ClusterInfo.TRIP_AVERAGE), ClusterBlock(ClusterInfo.TRIP_COST),
        ClusterBlock(ClusterInfo.TRIP_DISTANCE), ClusterBlock(ClusterInfo.TRIP_COST, period = "charge")))

    private fun capturer(langue: String) {
        LocaleHelper.setLanguage(app, langue)
        val loc = LocaleHelper.applyLocale(app)
        val locale = loc.resources.configuration.locales[0]
        // READY : 8,6 kWh consommés, 0,9 kWh récupérés ; depuis la charge : 24,0 / 2,0.
        val ready = ClusterInfo.Trip(162f, 47.5f, 8.6f, 900f, 12f)
        val charge = ClusterInfo.Trip(158f, 138f, 24.0f, 2000f, 12f)
        val lu = ClusterBlocks.Lecture(ready, 50f, null, null, null, periode = { charge })
        val blocs = ClusterBlocks.build(loc, disposition, lu, DistanceUnit.KM, AndroidRuleWords(loc), locale)
        // Nettes : (8,6 − 0,9) × 0,275 = 2,12 € ; (24,0 − 2,0) × 0,275 = 6,05 €.
        assertEquals(if (langue == "fr") "2,12" else "2.12", blocs[1]?.valeur)
        assertEquals(if (langue == "fr") "6,05" else "6.05", blocs[3]?.valeur)
        val dossier = File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        val vue = ClusterGaugeView(loc)
        val spec = View.MeasureSpec.makeMeasureSpec(520, View.MeasureSpec.EXACTLY)
        vue.measure(spec, spec); vue.layout(0, 0, 520, 520)
        vue.montrer(ClusterGaugeView.Contenu(module = ClusterModule.CONSUMPTION, kw = 12f, kmh = 50f, pastille = null,
            moyenneWhKm = 162f, recupWh = 900f, disposition = disposition, blocs = blocs), 0L)
        val b = Bitmap.createBitmap(520, 520, Bitmap.Config.ARGB_8888)
        vue.draw(Canvas(b))
        File(dossier, "trip_cost_cluster_$langue.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(qualifiers = "fr-w1920dp-h720dp-mdpi")
    fun `la case montre le coût net au prix moyen, période par case`() {
        prix()
        capturer("fr")
    }

    @Test
    @Config(qualifiers = "en-w1920dp-h720dp-mdpi")
    fun `la case en anglais`() {
        prix()
        capturer("en")
    }

    @Test
    @Config(qualifiers = "fr-w1920dp-h720dp-mdpi")
    fun `le réglage de la case propose Brute ou Nette, la période et dit d où vient le prix`() {
        LocaleHelper.setLanguage(app, "fr")
        prix()
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        a.setTheme(R.style.Theme_MG4Control)
        val ed = ClusterLayoutEditor(a, ClusterModuleDef("c", "Trajet", ClusterModule.CONSUMPTION.key, layout = disposition),
            false, "", null, ClusterConfig(), surEnregistre = {})
        ed.ouvrir()
        shadowOf(Looper.getMainLooper()).idle()
        ClusterLayoutEditor::class.java.getDeclaredField("selection").apply { isAccessible = true }.setInt(ed, 1)
        ClusterLayoutEditor::class.java.getDeclaredMethod("maj").apply { isAccessible = true }.invoke(ed)
        shadowOf(Looper.getMainLooper()).idle()
        val fenetre = ShadowDialog.getLatestDialog()
        val panneau = fenetre.findViewById<LinearLayout>(R.id.panel_cluster_layout)
        val textes = tous(panneau).filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue(app.getString(R.string.cluster_cost_price_note) in textes)
        assertTrue(app.getString(R.string.trip_period) in textes)
        val dossier = File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        panneau.measure(View.MeasureSpec.makeMeasureSpec(panneau.width.coerceAtLeast(560), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        panneau.layout(0, 0, panneau.measuredWidth, panneau.measuredHeight)
        val bp = Bitmap.createBitmap(panneau.measuredWidth, panneau.measuredHeight, Bitmap.Config.ARGB_8888)
        bp.eraseColor(app.getColor(R.color.dash_card))
        panneau.draw(Canvas(bp))
        File(dossier, "trip_cost_editor_fr.png").outputStream().use { bp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
