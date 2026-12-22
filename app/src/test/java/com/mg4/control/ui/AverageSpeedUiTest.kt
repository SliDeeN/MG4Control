package com.mg4.control.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.button.MaterialButton
import com.mg4.control.R
import com.mg4.control.model.ClusterBlock
import com.mg4.control.model.ClusterConfig
import com.mg4.control.model.ClusterInfo
import com.mg4.control.model.ClusterLayout
import com.mg4.control.model.ClusterLayouts
import com.mg4.control.model.ClusterModule
import com.mg4.control.model.ClusterModuleDef
import com.mg4.control.model.DistanceUnit
import com.mg4.control.model.FloatingButton
import com.mg4.control.model.RuleSignal
import com.mg4.control.model.TripPeriod
import com.mg4.control.model.TripTotals
import com.mg4.control.ui.widget.ClusterBlocks
import com.mg4.control.ui.widget.ClusterGaugeView
import com.mg4.control.util.LocaleHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

/** Issue #329 (2026-12-22) : « Vitesse moyenne » et « Secondes », dans les cases et les bulles. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AverageSpeedUiTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val duree = RuleSignal.DRIVE_MINUTES.name

    @After fun francais() = LocaleHelper.setLanguage(app, "fr")

    private fun tous(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v; if (v is ViewGroup) for (i in 0 until v.childCount) tous(v.getChildAt(i), out); return out
    }

    private fun image(v: View, nom: String, l: Int, h: Int? = null) {
        val dossier = File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        v.measure(View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY),
            if (h == null) View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED) else View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val b = Bitmap.createBitmap(v.measuredWidth, v.measuredHeight, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF151E2C.toInt())
        v.draw(Canvas(b))
        File(dossier, "$nom.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `les cases - moyenne par période, durée avec ou sans secondes`() {
        val d = ClusterLayout(slots = listOf(ClusterBlock(ClusterInfo.TRIP_SPEED), ClusterBlock(ClusterInfo.TRIP_SPEED, period = "charge"),
            ClusterBlock(duree), ClusterBlock(duree, seconds = false)))
        val ready = TripTotals(km = 47.0, readyMs = 3_723_000)
        val lu = ClusterBlocks.Lecture(ready.toTrip(12f), 50f, null, null, null, signaux = mapOf(duree to ready.minutes),
            periode = { TripTotals(km = 138.0, readyMs = 7_200_000).toTrip(12f) })
        for (langue in listOf("fr", "en", "de", "ru")) {
            LocaleHelper.setLanguage(app, langue)
            val loc = LocaleHelper.applyLocale(app)
            val blocs = ClusterBlocks.build(loc, d, lu, DistanceUnit.KM, AndroidRuleWords(loc), loc.resources.configuration.locales[0])
            assertEquals(listOf("45", "69", "1:02:03", "1:02"), blocs.map { it?.valeur })
            assertEquals(listOf("km/h", "km/h", null, "h"), blocs.map { it?.unite })
            image(ClusterGaugeView(loc).apply { montrer(ClusterGaugeView.Contenu(module = ClusterModule.CONSUMPTION, kw = 12f, kmh = 50f,
                pastille = null, moyenneWhKm = 162f, recupWh = 900f, disposition = d, blocs = blocs), 0L) }, "vitesse_moy_$langue", 520, 520)
        }
    }

    @Test
    fun `une case remise à zéro repart de sa distance et de son temps`() {
        val d = ClusterLayout(slots = listOf(ClusterBlock(ClusterInfo.TRIP_SPEED), ClusterBlock(ClusterInfo.TRIP_SPEED), null, null))
        val total = TripTotals(km = 60.0, readyMs = 3_600_000)
        val lu = ClusterBlocks.Lecture(total.toTrip(12f), 50f, null, null, null, totaux = { total },
            // Remise après 50 km en 30 min : restent 10 km en 30 min.
            remise = { slot, p -> TripTotals(km = 50.0, readyMs = 1_800_000).takeIf { slot == 0 && p == TripPeriod.READY } })
        val blocs = ClusterBlocks.build(app, d, lu, DistanceUnit.KM, AndroidRuleWords(app), java.util.Locale.FRANCE)
        assertEquals("20", blocs[0]?.valeur)
        assertEquals("60", blocs[1]?.valeur)
    }

    @Test
    fun `chaque information du trajet a son propre pictogramme`() {
        val icones = (ClusterInfo.CLUSTER + duree + RuleSignal.SPEED.name).map { InfoIcons.of(it) }
        assertEquals(icones.size, icones.distinct().size)
    }

    private fun editeur(d: ClusterLayout): Pair<ClusterLayoutEditor, () -> LinearLayout> {
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        a.setTheme(R.style.Theme_MG4Control)
        val ed = ClusterLayoutEditor(a, ClusterModuleDef("c", "Trajet", ClusterModule.CONSUMPTION.key, layout = d),
            false, "", null, ClusterConfig(), surEnregistre = {})
        ed.ouvrir()
        shadowOf(Looper.getMainLooper()).idle()
        return ed to { ShadowDialog.getLatestDialog().findViewById(R.id.panel_cluster_layout) }
    }

    private fun choisir(ed: ClusterLayoutEditor, slot: Int) {
        ClusterLayoutEditor::class.java.getDeclaredField("selection").apply { isAccessible = true }.setInt(ed, slot)
        ClusterLayoutEditor::class.java.getDeclaredMethod("maj").apply { isAccessible = true }.invoke(ed)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `le réglage de la case`() {
        LocaleHelper.setLanguage(app, "fr")
        val (ed, panneau) = editeur(ClusterLayout(slots = listOf(ClusterBlock(ClusterInfo.TRIP_SPEED), ClusterBlock(duree), null, null)))
        fun textes() = tous(panneau()).filterIsInstance<TextView>().map { it.text.toString() }
        choisir(ed, 0)
        for (r in listOf(R.string.trip_period, R.string.settings_distance_unit, R.string.cluster_avg_speed_note)) assertTrue(app.getString(r) in textes())
        assertFalse(app.getString(R.string.cluster_layout_seconds) in textes())
        image(panneau(), "vitesse_moy_reglage", 980)

        choisir(ed, 1)
        assertTrue(app.getString(R.string.cluster_layout_seconds) in textes())
        fun seconds() = ClusterLayouts.slots(ClusterLayoutEditor::class.java.getDeclaredMethod("getDisposition")
            .apply { isAccessible = true }.invoke(ed) as ClusterLayout)[1]?.seconds
        fun toucher(r: Int) = tous(panneau()).filterIsInstance<MaterialButton>().first { it.text.toString() == app.getString(r) }.performClick()
        assertNull(seconds())
        toucher(R.string.segment_no)
        assertEquals(false, seconds())
        image(panneau(), "duree_reglage", 980)
        // « Oui », le défaut, s'enregistre `null`.
        toucher(R.string.segment_yes)
        assertNull(seconds())
    }

    @Test
    fun `le réglage de la bulle`() {
        val a = Robolectric.buildActivity(FragmentActivity::class.java).also { it.get().setTheme(R.style.Theme_MG4Control) }.setup().get()
        val f = Fragment()
        a.supportFragmentManager.beginTransaction().add(f, "t").commitNow()
        val boite = LinearLayout(a).apply { id = R.id.floating_info_trip_rows; orientation = LinearLayout.VERTICAL }
        val page = FloatingButtonsPage()
        fun poser(nom: String, v: Any) = FloatingButtonsPage::class.java.getDeclaredField(nom).apply { isAccessible = true }.set(page, v)
        poser("fragment", f); poser("racine", LinearLayout(a).apply { addView(boite) })
        fun textes(info: String): List<String> {
            FloatingButtonsPage::class.java.getDeclaredMethod("peindreTrajet", FloatingButton::class.java, Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(page, FloatingButton(id = "t", action = "ONE_PEDAL", info = info), true)
            shadowOf(Looper.getMainLooper()).idle()
            return tous(boite).filterIsInstance<TextView>().map { it.text.toString() }
        }
        assertEquals(listOf("Secondes", "Oui", "Non", "Période"), textes(duree).take(4))
        image(boite, "duree_bulle", 1100)
        assertEquals("Période", textes(ClusterInfo.TRIP_SPEED).first())
    }
}
