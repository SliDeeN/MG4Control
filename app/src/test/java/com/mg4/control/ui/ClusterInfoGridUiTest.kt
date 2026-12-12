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
import com.google.android.material.button.MaterialButton
import com.mg4.control.R
import com.mg4.control.model.ClusterBlock
import com.mg4.control.model.ClusterConfig
import com.mg4.control.model.ClusterInfo
import com.mg4.control.model.ClusterLayout
import com.mg4.control.model.ClusterLayouts
import com.mg4.control.model.ClusterModule
import com.mg4.control.model.ClusterModuleDef
import com.mg4.control.model.ClusterModuleDefs
import com.mg4.control.model.RuleSignal
import com.mg4.control.ui.widget.ClusterGaugeView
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

/** Centre « Aucun » dans la personnalisation d'un module (2026-12-12), et captures de l'écran conducteur. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1920dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClusterInfoGridUiTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private var enregistre: ClusterModuleDef? = null

    @After
    fun francais() = LocaleHelper.setLanguage(app, "fr")

    private fun tous(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v; if (v is ViewGroup) for (i in 0 until v.childCount) tous(v.getChildAt(i), out); return out
    }

    private fun ouvrir(def: ClusterModuleDef, langue: String = "fr"): android.app.Dialog {
        LocaleHelper.setLanguage(app, langue)
        val activite = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        activite.setTheme(R.style.Theme_MG4Control)
        val ctx = android.view.ContextThemeWrapper(LocaleHelper.applyLocale(activite), R.style.Theme_MG4Control)
        ClusterLayoutEditor(ctx, def, false, "", null, ClusterConfig(), surEnregistre = { enregistre = it }).ouvrir()
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowDialog.getLatestDialog()
    }

    private fun panneau(f: android.app.Dialog) = f.findViewById<LinearLayout>(R.id.panel_cluster_layout)
    private fun textes(f: android.app.Dialog) = tous(panneau(f)).filterIsInstance<TextView>().map { it.text.toString() }
    private fun toucher(f: android.app.Dialog, texte: String) {
        tous(panneau(f)).filterIsInstance<MaterialButton>().first { it.text.toString() == texte }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }
    private fun mot(id: Int) = LocaleHelper.applyLocale(app).getString(id)
    private fun jauge(f: android.app.Dialog) =
        tous(f.findViewById(R.id.frame_cluster_layout_preview)).first { it is ClusterGaugeView } as ClusterGaugeView

    private val conso = ClusterModuleDef("c", "Conso", layout = ClusterModuleDefs.defaultLayout(ClusterModule.CONSUMPTION))

    @Test
    fun `none hides the gauge settings and is saved`() {
        val f = ouvrir(conso)
        assertTrue(mot(R.string.cluster_layout_thickness) in textes(f))
        assertEquals(View.GONE, f.findViewById<View>(R.id.btn_cluster_module_settings).visibility)
        toucher(f, mot(R.string.cluster_center_none))
        val t = textes(f)
        for (id in listOf(R.string.cluster_layout_thickness, R.string.cluster_layout_position, R.string.settings_cluster_row_style, R.string.cluster_module_unit))
            assertFalse(mot(id), mot(id) in t)
        assertTrue(mot(R.string.cluster_center_none_note) in t)
        f.findViewById<View>(R.id.btn_cluster_layout_save).performClick()
        assertEquals("infos", enregistre?.type)
        assertEquals(10, ClusterLayouts.slots(ClusterModuleDefs.layout(enregistre!!)).size)
    }

    @Test
    fun `module settings come back from a slot with their own button`() {
        val f = ouvrir(ClusterModuleDefs.withType(conso, ClusterModule.INFOS))
        val bouton = f.findViewById<View>(R.id.btn_cluster_module_settings)
        assertEquals(View.VISIBLE, bouton.visibility)
        val cadre = f.findViewById<View>(R.id.frame_cluster_layout_preview)
        cadre.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY))
        cadre.layout(0, 0, 400, 400)
        fun evt(action: Int) = android.view.MotionEvent.obtain(0L, 10L, action, 300f, 200f, 0)
        cadre.dispatchTouchEvent(evt(android.view.MotionEvent.ACTION_DOWN))
        cadre.dispatchTouchEvent(evt(android.view.MotionEvent.ACTION_UP))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Info 8 choisie : ${textes(f).take(3)}", "Info 8" in textes(f))
        bouton.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(mot(R.string.cluster_module_center) in textes(f))
    }

    @Test
    fun `the five centres fit their buttons in the twelve languages`() {
        val mal = mutableListOf<String>()
        for (langue in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs", "ru", "uk")) {
            val f = ouvrir(ClusterModuleDefs.withType(conso, ClusterModule.INFOS), langue)
            // 1440 − 40 de marges − 400 d'aperçu − 20 − 32 entre les boutons, en cinq.
            val largeur = (1440 - 40 - 400 - 20 - 32) / 5
            val noms = listOf(R.string.settings_cluster_consumption, R.string.settings_cluster_power, R.string.settings_cluster_tyres,
                R.string.settings_cluster_graph, R.string.cluster_center_none).map { mot(it) }
            for (n in noms) {
                val b = tous(panneau(f)).filterIsInstance<MaterialButton>().firstOrNull { it.text.toString() == n }
                if (b == null) { mal += "$langue : « $n » absent"; continue }
                val l = b.paint.measureText(n) + b.paddingLeft + b.paddingRight
                if (l > largeur) mal += "$langue : « $n » $l px pour $largeur"
            }
            f.dismiss()
        }
        assertTrue(mal.joinToString("\n"), mal.isEmpty())
    }

    // ── Captures pour l'utilisateur, en anglais : `CAPTURE_DIR=… gradlew test…` ──────────────

    private fun b(k: String, style: String = ClusterInfo.STYLE_LABEL, taille: String = "M", unite: String? = null, large: Boolean? = null, couleur: Int? = null) =
        ClusterBlock(k, style, taille, unite, wide = large, color = couleur)

    private fun configurations(): Map<String, ClusterModuleDef> {
        val profil = b(RuleSignal.DRIVE_MODE.name, ClusterInfo.STYLE_PILL)
        val batterie = b(RuleSignal.SOC.name, ClusterInfo.STYLE_ICON)
        val moyenne = b(ClusterInfo.TRIP_AVERAGE)
        val recup = b(ClusterInfo.TRIP_REGEN, unite = ClusterInfo.UNIT_WH)
        val autonomie = b(RuleSignal.RANGE.name)
        val puissance = b(ClusterInfo.POWER)
        val dehors = b(RuleSignal.OUTSIDE_TEMP.name)
        val distance = b(ClusterInfo.TRIP_DISTANCE)
        val energie = b(ClusterInfo.TRIP_ENERGY)
        val vitesse = b(RuleSignal.SPEED.name)
        fun d(nom: String, vararg s: ClusterBlock?) = ClusterModuleDef(nom, nom, ClusterModule.INFOS.key, layout = ClusterLayout(slots = s.toList(), noGauge = true))
        return linkedMapOf(
            "1_default_4" to ClusterModuleDefs.withType(ClusterModuleDef("d", "Information",
                layout = ClusterLayout(slots = listOf(profil, batterie, moyenne, recup))), ClusterModule.INFOS),
            "2_six" to d("Six", profil, batterie, moyenne, recup, autonomie, puissance, dehors, distance, energie, b(RuleSignal.ALTITUDE.name)),
            "3_wide_and_4" to d("Wide", profil, batterie, moyenne, recup, autonomie.copy(wide = true, size = "L", color = 0xFF3DDC84.toInt()), null,
                puissance, dehors, distance, energie),
            "4_two_wide" to d("Two", null, null, null, null, autonomie.copy(wide = true, size = "L"), null, moyenne.copy(wide = true, size = "L")),
            "5_icons" to d("Icons", null, null, null, null, batterie, autonomie.copy(style = ClusterInfo.STYLE_ICON), dehors.copy(style = ClusterInfo.STYLE_ICON),
                puissance.copy(style = ClusterInfo.STYLE_ICON), vitesse.copy(style = ClusterInfo.STYLE_ICON), distance.copy(style = ClusterInfo.STYLE_ICON)),
            "6_single" to d("Single", profil, batterie, moyenne, recup, vitesse.copy(wide = true, size = "L")),
            "7_tyres" to d("Tyres", null, null, null, null, b(RuleSignal.TYRE_PRESSURE_FL.name), b(RuleSignal.TYRE_PRESSURE_FR.name),
                b(RuleSignal.TYRE_PRESSURE_RL.name), b(RuleSignal.TYRE_PRESSURE_RR.name)),
        )
    }

    private fun rendre(v: View, l: Int, h: Int): Bitmap {
        v.measure(View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, l, h)
        return Bitmap.createBitmap(l, h, Bitmap.Config.ARGB_8888).also { it.eraseColor(app.getColor(R.color.dash_bg)); v.draw(Canvas(it)) }
    }

    private fun garder(b: Bitmap, dossier: java.io.File, nom: String) =
        java.io.File(dossier, "$nom.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

    @Test
    fun `every configuration is drawn, and captured when asked`() {
        val dossier = java.io.File(System.getenv("CAPTURE_DIR") ?: "build/cluster_infos").also { it.mkdirs() }
        val images = configurations().map { (nom, def) ->
            val f = ouvrir(def, "en")
            // Quelques secondes du trajet simulé : une vitesse et une puissance à montrer.
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(7))
            val j = jauge(f)
            j.edition = null
            (j.parent as ViewGroup).removeView(j)
            rendre(j, 520, 520).also { garder(it, dossier, "cluster_infos_$nom"); f.dismiss() }
        }
        // Les six premières sur une planche, d'un coup d'œil.
        garder(Bitmap.createBitmap(3 * 540 + 20, 2 * 540 + 20, Bitmap.Config.ARGB_8888).also { planche ->
            planche.eraseColor(0xFF5A5F69.toInt())
            images.take(6).forEachIndexed { i, b -> Canvas(planche).drawBitmap(b, 20f + i % 3 * 540, 20f + i / 3 * 540, null) }
        }, dossier, "cluster_infos_all")
        for (i in images.indices) for (k in i + 1 until images.size) assertFalse("$i et $k", images[i].sameAs(images[k]))
    }

    @Test
    fun `editor window is captured when asked`() {
        val dossier = java.io.File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        fun fenetre(f: android.app.Dialog, nom: String) {
            val racine = f.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            racine.measure(View.MeasureSpec.makeMeasureSpec(1440, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.AT_MOST))
            garder(rendre(racine, 1440, racine.measuredHeight), dossier, nom)
        }
        val f = ouvrir(configurations().getValue("1_default_4"), "en")
        fenetre(f, "cluster_infos_editor_module")
        val cadre = f.findViewById<View>(R.id.frame_cluster_layout_preview)
        fun evt(action: Int) = android.view.MotionEvent.obtain(0L, 10L, action, 100f, 110f, 0)
        cadre.dispatchTouchEvent(evt(android.view.MotionEvent.ACTION_DOWN))
        cadre.dispatchTouchEvent(evt(android.view.MotionEvent.ACTION_UP))
        shadowOf(Looper.getMainLooper()).idle()
        fenetre(f, "cluster_infos_editor_slot")
    }
}
