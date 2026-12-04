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
import com.mg4.control.model.ClusterConfig
import com.mg4.control.model.ClusterLayout
import com.mg4.control.model.ClusterModule
import com.mg4.control.model.ClusterModuleDef
import com.mg4.control.model.ClusterModuleDefs
import com.mg4.control.model.TyrePressure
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
import java.util.Locale

/** Clic central du joystick (issue #295) : réglage dans la personnalisation du module, bandeau et aide sur l'écran conducteur. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1920dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClusterPressUiTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    @After
    fun francais() = LocaleHelper.setLanguage(app, "fr")

    private fun tous(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v; if (v is ViewGroup) for (i in 0 until v.childCount) tous(v.getChildAt(i), out); return out
    }

    private fun ouvrir(def: ClusterModuleDef): Pair<android.app.Activity, android.app.Dialog> {
        val activite = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        activite.setTheme(R.style.Theme_MG4Control)
        ClusterLayoutEditor(activite, def, false, "", null, ClusterConfig(), surEnregistre = {}).ouvrir()
        shadowOf(Looper.getMainLooper()).idle()
        return activite to ShadowDialog.getLatestDialog()
    }

    @Test
    fun `la personnalisation montre le clic central et ses actions par defaut`() {
        val (a, fenetre) = ouvrir(ClusterModuleDef("p", "Pneus", ClusterModule.TYRES.key, layout = ClusterModuleDefs.defaultLayout(ClusterModule.TYRES)))
        val textes = tous(fenetre.findViewById<LinearLayout>(R.id.panel_cluster_layout)).filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue(a.getString(R.string.cluster_press_section) in textes)
        assertTrue("${a.getString(R.string.cluster_press_view)}  ▾" in textes)
        assertTrue("${a.getString(R.string.cluster_press_detail)}  ▾" in textes)
        assertTrue(a.getString(R.string.cluster_press_view_tyres) in textes)
        assertTrue(a.getString(R.string.cluster_press_detail_tyres) in textes)
    }

    @Test
    fun `une action choisie s'affiche et sa note suit`() {
        val (a, fenetre) = ouvrir(ClusterModuleDef("c", "Conso", pressShort = "reset", pressLong = "none",
            layout = ClusterModuleDefs.defaultLayout(ClusterModule.CONSUMPTION)))
        val textes = tous(fenetre.findViewById<LinearLayout>(R.id.panel_cluster_layout)).filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue("${a.getString(R.string.cluster_press_reset)}  ▾" in textes)
        assertTrue("${a.getString(R.string.cluster_press_none)}  ▾" in textes)
        assertTrue(a.getString(R.string.cluster_press_reset_note) in textes)
    }

    // ── Blocs visés (refonte du 2026-12-04) ──────────────────────────────────

    private fun trajet() = ClusterModuleDef("t", "Trajet", ClusterModule.CONSUMPTION.key, pressLong = "reset/0,2",
        layout = ClusterLayout(slots = listOf(
            com.mg4.control.model.ClusterBlock(info = com.mg4.control.model.ClusterInfo.TRIP_DISTANCE),
            com.mg4.control.model.ClusterBlock(info = com.mg4.control.model.RuleSignal.SOC.name),
            com.mg4.control.model.ClusterBlock(info = com.mg4.control.model.ClusterInfo.TRIP_AVERAGE, period = "charge"),
            com.mg4.control.model.ClusterBlock(info = com.mg4.control.model.RuleSignal.OUTSIDE_TEMP.name))))

    private fun puces(fenetre: android.app.Dialog) = tous(fenetre.findViewById<LinearLayout>(R.id.panel_cluster_layout))
        .filterIsInstance<FlowRow>().map { r -> (0 until r.childCount).map { r.getChildAt(it) as TextView } }

    @Test
    @Config(qualifiers = "fr-w1920dp-h720dp-mdpi")
    fun `une pastille par bloc, cochee si visee, barree si impossible`() {
        LocaleHelper.setLanguage(app, "fr")
        val (a, fenetre) = ouvrir(trajet())
        val rangees = puces(fenetre)
        assertEquals("vue (court) et remise à zéro (long)", 2, rangees.size)
        val long = rangees[1]
        assertEquals(listOf(a.getString(R.string.cluster_press_target_gauge), "1 · Distance", "2 · Batterie", "✓ 3 · Consommation moyenne", "4 · Température extérieure")
            .map { it.substringAfter("✓ ").substringBefore(" ·") }, long.map { it.text.toString().substringAfter("✓ ").substringBefore(" ·") })
        assertTrue("distance cochée", long[1].text.startsWith("✓"))
        assertTrue("jauge possible, non cochée", long[0].isEnabled && !long[0].text.startsWith("✓"))
        assertTrue("batterie barrée", !long[2].isEnabled)
        // Décocher la distance : seule la consommation reste visée.
        long[1].performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val apres = puces(fenetre)[1]
        assertTrue(!apres[1].text.startsWith("✓") && apres[3].text.startsWith("✓"))
        // Tout décocher : la note le dit.
        apres[3].performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val textes = tous(fenetre.findViewById<LinearLayout>(R.id.panel_cluster_layout)).filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue(a.getString(R.string.cluster_press_targets_none) in textes)
    }

    @Test
    fun `bandeau et aide tiennent dans les dix langues`() {
        val mal = mutableListOf<String>()
        for (langue in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs")) {
            LocaleHelper.setLanguage(app, langue)
            val loc = LocaleHelper.applyLocale(app)
            val v = ClusterGaugeView(loc)
            for (id in listOf(R.string.cluster_press_nothing, R.string.cluster_press_opened, R.string.cluster_press_reset_confirm,
                R.string.cluster_press_reset_done, R.string.trip_period_ready, R.string.trip_period_boot, R.string.trip_period_charge)) {
                val t = loc.getString(id)
                val l = v.mesureBandeau(t)
                if ((0 until l.lineCount).any { l.getEllipsisCount(it) > 0 }) mal += "$langue : bandeau « $t »"
            }
            // Remise à zéro : l'action sur une ligne, les blocs nommés sur la seconde.
            for (id in listOf(R.string.cluster_press_reset_confirm, R.string.cluster_press_reset_done)) {
                val t = loc.getString(id)
                if (v.mesureBandeau(t).lineCount != 1) mal += "$langue : « $t » sur plus d'une ligne"
            }
            val aide = loc.getString(R.string.cluster_hint_press, loc.getString(R.string.cluster_hint_view)) + " · " +
                loc.getString(R.string.cluster_hint_hold, loc.getString(R.string.cluster_hint_detail))
            if (v.aideAffichee(aide) != aide) mal += "$langue : aide « $aide »"
        }
        assertTrue(mal.joinToString("\n"), mal.isEmpty())
    }

    /** Captures pour l'utilisateur : `CAPTURE_DIR=… gradlew test…`. */
    @Test
    @Config(qualifiers = "fr-w1920dp-h720dp-mdpi")
    fun `capture when asked`() {
        val dossier = java.io.File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        LocaleHelper.setLanguage(app, "fr")
        val (_, fenetre) = ouvrir(ClusterModuleDef("p", "Pneus", ClusterModule.TYRES.key, layout = ClusterModuleDefs.defaultLayout(ClusterModule.TYRES)))
        val panneau = fenetre.findViewById<LinearLayout>(R.id.panel_cluster_layout)
        panneau.measure(View.MeasureSpec.makeMeasureSpec(panneau.width.coerceAtLeast(560), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        panneau.layout(0, 0, panneau.measuredWidth, panneau.measuredHeight)
        val bp = Bitmap.createBitmap(panneau.measuredWidth, panneau.measuredHeight, Bitmap.Config.ARGB_8888)
        bp.eraseColor(app.getColor(R.color.dash_card))
        panneau.draw(Canvas(bp))
        java.io.File(dossier, "cluster_press_editor.png").outputStream().use { bp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val loc = LocaleHelper.applyLocale(app)
        for ((nom, bandeau) in listOf("psi" to "PSI", "zero" to loc.getString(R.string.cluster_press_reset_confirm))) {
            val vue = ClusterGaugeView(loc)
            val spec = View.MeasureSpec.makeMeasureSpec(520, View.MeasureSpec.EXACTLY)
            vue.measure(spec, spec)
            vue.layout(0, 0, 520, 520)
            val pneus = TyrePressure.display(listOf(248, 248, 252, 252), listOf(0, 0, 0, 0), TyrePressure.PressureUnit.PSI, Locale.FRANCE)
            val aide = loc.getString(R.string.cluster_hint_press, loc.getString(R.string.cluster_hint_view)) + " · " +
                loc.getString(R.string.cluster_hint_hold, loc.getString(R.string.cluster_hint_detail))
            vue.montrer(ClusterGaugeView.Contenu(module = ClusterModule.TYRES, kw = 0f, kmh = 0f, pastille = null, moyenneWhKm = 0f,
                recupWh = 0f, disposition = ClusterLayout(slots = listOf(null, null, null, null)), pneus = pneus, aide = aide), 0L)
            vue.bandeau = bandeau
            val b = Bitmap.createBitmap(520, 520, Bitmap.Config.ARGB_8888)
            vue.draw(Canvas(b))
            java.io.File(dossier, "cluster_press_$nom.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        assertEquals(true, true)
    }

    /** Rendus de la fenêtre entière (aperçu + réglages) par type de module, et de la fenêtre de choix. */
    @Test
    @Config(qualifiers = "fr-w1920dp-h720dp-mdpi")
    fun `capture in-app when asked`() {
        val dossier = java.io.File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        LocaleHelper.setLanguage(app, "fr")
        fun rendre(v: View, nom: String, l: Int, h: Int) {
            v.measure(View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, l, h)
            val b = Bitmap.createBitmap(l, h, Bitmap.Config.ARGB_8888)
            b.eraseColor(app.getColor(R.color.dash_bg))
            v.draw(Canvas(b))
            java.io.File(dossier, nom).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val loc = LocaleHelper.applyLocale(app)
        for ((def, bandeau) in listOf(
            ClusterModuleDef("t", "Pneus", ClusterModule.TYRES.key) to "PSI",
            ClusterModuleDef("w", "Puissance", ClusterModule.POWER.key) to loc.getString(R.string.trip_period_boot),
            ClusterModuleDef("g", "Graphique", ClusterModule.GRAPH.key, graphKm = 100) to "100 km",
            ClusterModuleDef("c", "Consommation", ClusterModule.CONSUMPTION.key, pressShort = "reset") to loc.getString(R.string.cluster_press_reset_confirm),
        )) {
            val (_, fenetre) = ouvrir(def.copy(layout = ClusterModuleDefs.defaultLayout(ClusterModuleDefs.module(def))))
            val jauge = tous(fenetre.findViewById(R.id.frame_cluster_layout_preview)).first { it is ClusterGaugeView } as ClusterGaugeView
            jauge.edition = null
            jauge.bandeau = bandeau
            (jauge.parent as? ViewGroup)?.removeView(jauge)
            rendre(jauge, "cluster_press_inapp_${def.type}.png", 520, 520)
        }
        // Refonte du 2026-12-04 : les pastilles des blocs, et le bandeau qui les nomme.
        run {
            val (_, f) = ouvrir(trajet())
            val panneau = f.findViewById<LinearLayout>(R.id.panel_cluster_layout)
            val l = 980
            panneau.measure(View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            panneau.layout(0, 0, l, panneau.measuredHeight)
            val debut = tous(panneau).first { it is TextView && it.text.toString() == app.getString(R.string.cluster_press_section) }
            var y = 0; var v: View? = debut
            while (v != null && v !== panneau) { y += v.top; v = v.parent as? View }
            val h = (panneau.measuredHeight - y + 8).coerceAtMost(560)
            val b = Bitmap.createBitmap(l, h, Bitmap.Config.ARGB_8888)
            b.eraseColor(app.getColor(R.color.dash_card))
            val c = Canvas(b); c.translate(0f, -(y - 8).toFloat()); panneau.draw(c)
            java.io.File(dossier, "cluster_press_targets_editor.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val jauge = tous(f.findViewById(R.id.frame_cluster_layout_preview)).first { it is ClusterGaugeView } as ClusterGaugeView
            jauge.edition = ClusterGaugeView.Edition(cibles = setOf(0, 2))
            (jauge.parent as? ViewGroup)?.removeView(jauge)
            rendre(jauge, "cluster_press_targets_preview.png", 520, 520)
            jauge.edition = null
            jauge.bandeau = loc.getString(R.string.cluster_press_reset_done) + "\n" + listOf(R.string.cluster_lbl_trip_distance, R.string.cluster_trip_avg).joinToString(", ") { loc.getString(it) }
            rendre(jauge, "cluster_press_targets_banner.png", 520, 520)
        }
        // La fenêtre de choix de l'appui court.
        val (_, fenetre) = ouvrir(ClusterModuleDef("t", "Pneus", ClusterModule.TYRES.key, layout = ClusterModuleDefs.defaultLayout(ClusterModule.TYRES)))
        tous(fenetre.findViewById<LinearLayout>(R.id.panel_cluster_layout)).filterIsInstance<TextView>()
            .first { it.text.toString().startsWith(app.getString(R.string.cluster_press_view)) }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val choix = ShadowDialog.getLatestDialog()
        rendre(choix.findViewById<ViewGroup>(android.R.id.content).getChildAt(0), "cluster_press_inapp_choice.png", 900, 620)
    }
}
