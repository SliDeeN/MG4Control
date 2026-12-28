package com.mg4.control.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.model.ClusterConfig
import com.mg4.control.model.ClusterModule
import com.mg4.control.model.ClusterModuleDef
import com.mg4.control.model.ClusterModuleDefs
import com.mg4.control.util.ClusterModuleSettings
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

/** « Page d'origine » dans les listes d'onglet de l'écran conducteur (2026-12-05, maquette validée). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class ClusterNativePageCardTest {

    private fun tous(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v; if (v is ViewGroup) for (i in 0 until v.childCount) tous(v.getChildAt(i), out); return out
    }

    private fun textes(v: View) = tous(v).filterIsInstance<TextView>().map { it.text.toString() }

    @Test
    fun `the native page shows in the tab lists and is offered once`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE)
        prefs.edit().clear().putBoolean("cluster_library_migrated", true).commit()
        ClusterModuleSettings.saveLibrary(ctx, listOf(
            ClusterModuleDef("c", "Consommation", ClusterModule.CONSUMPTION.key),
            ClusterModuleDef("g", "Graphique", ClusterModule.GRAPH.key),
            ClusterModuleDef("p", "Pneus", ClusterModule.TYRES.key)))
        ClusterModuleSettings.saveLegacy(ctx, ClusterConfig(enabled = true,
            navModules = listOf("c", ClusterModuleDefs.NATIVE_ID),
            mediaModules = listOf("g")))

        val c = Robolectric.buildActivity(FragmentActivity::class.java)
        c.get().setTheme(R.style.Theme_MG4Control)
        c.setup()
        val f = SettingsFragment()
        c.get().supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        val onglets = f.requireView().findViewById<LinearLayout>(R.id.cluster_tabs)
        // La page d'origine s'appelle comme l'onglet (2026-12-20) : titre de la colonne + sa puce.
        assertEquals("sur Navigation", 2, textes(onglets.getChildAt(0)).count { it == "Navigation" })
        assertEquals("pas sur Musique", 1, textes(onglets.getChildAt(1)).count { it == "Musique" })
        val page = "Musique"

        // Musique : « + Ajouter » propose la page d'origine en tête.
        val ajouter = tous(onglets).filterIsInstance<TextView>().filter { it.text.toString() == ctx.getString(R.string.cluster_tab_add) }
        ajouter[1].performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val choix = textes(ShadowDialog.getLatestDialog().findViewById<View>(android.R.id.content))
        assertTrue("$choix", choix.any { it.startsWith(page) })
        // Navigation l'a déjà : pas proposée une seconde fois.
        ShadowDialog.getLatestDialog().dismiss()
        ajouter[0].performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(textes(ShadowDialog.getLatestDialog().findViewById<View>(android.R.id.content)).none { it.startsWith("Navigation") })
        ShadowDialog.getLatestDialog().dismiss()

        val dossier = java.io.File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        // La page d'origine ajoutée sur Musique aussi, pour la capture.
        ClusterModuleSettings.saveLegacy(ctx, ClusterConfig(enabled = true,
            navModules = listOf("c", ClusterModuleDefs.NATIVE_ID), mediaModules = listOf("g", ClusterModuleDefs.NATIVE_ID, "p")))
        val c2 = Robolectric.buildActivity(FragmentActivity::class.java)
        c2.get().setTheme(R.style.Theme_MG4Control)
        c2.setup()
        val f2 = SettingsFragment()
        c2.get().supportFragmentManager.beginTransaction().add(android.R.id.content, f2).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        val v = f2.requireView().findViewById<LinearLayout>(R.id.cluster_tabs)
        val l = 1400
        v.measure(View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, l, v.measuredHeight)
        val b = Bitmap.createBitmap(l, v.measuredHeight, Bitmap.Config.ARGB_8888)
        b.eraseColor(ctx.getColor(R.color.dash_card))
        v.draw(Canvas(b))
        java.io.File(dossier, "cluster_native_page_tabs.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
