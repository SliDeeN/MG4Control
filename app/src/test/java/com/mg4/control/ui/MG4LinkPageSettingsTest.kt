package com.mg4.control.ui

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PermissionInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Switch
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.model.MG4LinkYield
import com.mg4.control.util.MG4LinkPage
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
import java.io.File

/**
 * Page de l'onglet pendant MG4Link (2026-12-20) : l'interrupteur et la puce automatique « Navigation » /
 * « Musique », seulement avec MG4Link installé, et seulement si l'utilisateur ne l'a pas déjà placée.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
class MG4LinkPageSettingsTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    private fun installerMG4Link(version: String = "2.3.1-beta19") {
        val pm = shadowOf(app.packageManager)
        pm.addPermissionInfo(PermissionInfo().apply { name = "com.allgo.app.androidauto.permission.PROJECTION_TILE"; packageName = MG4LinkYield.PACKAGE })
        pm.installPackage(PackageInfo().apply { packageName = MG4LinkYield.PACKAGE; versionName = version })
    }

    private fun ouvrir(nav: List<String>? = null): View {
        if (nav != null) {
            val prefs = app.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE)
            prefs.edit().putBoolean("cluster_library_migrated", true).commit()
            com.mg4.control.util.ClusterModuleSettings.saveLibrary(app, listOf(
                com.mg4.control.model.ClusterModuleDef("c", "Consommation", com.mg4.control.model.ClusterModule.CONSUMPTION.key)))
            com.mg4.control.util.ClusterModuleSettings.saveLegacy(app, com.mg4.control.model.ClusterConfig(enabled = true,
                navModules = nav, mediaModules = listOf("c")))
        }
        val c = Robolectric.buildActivity(FragmentActivity::class.java)
        c.get().setTheme(R.style.Theme_MG4Control)
        c.setup()
        val f = SettingsFragment()
        c.get().supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        val v = f.requireView()
        // Le module de l'écran conducteur activé : les listes par onglet se construisent.
        v.findViewById<Switch>(R.id.switch_cluster_module).isChecked = true
        shadowOf(Looper.getMainLooper()).idle()
        return v
    }

    private fun textes(v: View, out: MutableList<String> = mutableListOf()): List<String> {
        if (v.visibility != View.VISIBLE) return out
        if (v is TextView) out += v.text.toString()
        if (v is ViewGroup) for (i in 0 until v.childCount) textes(v.getChildAt(i), out)
        return out
    }

    private fun capturer(v: View, nom: String) {
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        val l = 1400
        v.measure(View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, l, v.measuredHeight)
        val b = Bitmap.createBitmap(l, v.measuredHeight, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF141C27.toInt()); v.draw(Canvas(b))
        File(dossier).mkdirs()
        File(dossier, nom).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Les textes de la colonne [rang] (0 : Navigation, 1 : Musique). */
    private fun colonne(v: View, rang: Int) = textes((v.findViewById<ViewGroup>(R.id.cluster_tabs)).getChildAt(rang))

    @Test
    fun `sans MG4Link - ni interrupteur ni puce automatique`() {
        val v = ouvrir(listOf("c"))
        assertEquals(View.GONE, v.findViewById<View>(R.id.group_cluster_mg4link).visibility)
        // Le titre de la colonne seulement.
        assertEquals(1, colonne(v, 0).count { it == "Navigation" })
        assertFalse("MG4Link" in textes(v.findViewById(R.id.cluster_tabs)))
    }

    @Test
    fun `avec MG4Link - la page de l onglet en dernier sur les deux onglets, et l interrupteur la retire`() {
        installerMG4Link()
        val v = ouvrir(listOf("c"))
        assertEquals(View.VISIBLE, v.findViewById<View>(R.id.group_cluster_mg4link).visibility)
        // Titre + puce automatique, au nom de l'onglet ; jamais « MG4Link ».
        assertEquals(2, colonne(v, 0).count { it == "Navigation" })
        assertEquals(2, colonne(v, 1).count { it == "Musique" })
        assertFalse("MG4Link" in textes(v.findViewById(R.id.cluster_tabs)))
        assertTrue(app.getString(R.string.cluster_tab_mg4link_nav) in colonne(v, 0))
        assertTrue(app.getString(R.string.cluster_tab_mg4link_media) in colonne(v, 1))
        capturer(v.findViewById(R.id.cluster_tabs), "mg4link_onglets.png")
        capturer(v.findViewById(R.id.group_cluster_mg4link), "mg4link_interrupteur.png")

        v.findViewById<Switch>(R.id.switch_cluster_mg4link).isChecked = false
        assertFalse(MG4LinkPage.isOn(app))
        assertEquals(1, colonne(v, 0).count { it == "Navigation" })
        MG4LinkPage.setOn(app, true)
    }

    @Test
    fun `deja placee par l utilisateur - pas de puce automatique en plus`() {
        installerMG4Link()
        val v = ouvrir(listOf(com.mg4.control.model.ClusterModuleDefs.NATIVE_ID, "c"))
        // Titre + sa puce à lui (première) ; pas de seconde.
        assertEquals(2, colonne(v, 0).count { it == "Navigation" })
        assertFalse(app.getString(R.string.cluster_tab_mg4link_nav) in colonne(v, 0))
        capturer(v.findViewById(R.id.cluster_tabs), "mg4link_onglets_placee.png")
    }

    @Test
    fun `MG4Link trop ancien - reconnu mais sans session, l entree n apparait jamais`() {
        installerMG4Link("2.3.1-beta12")
        assertEquals("2.3.1-beta12", MG4LinkPage.version(app))
        assertFalse(MG4LinkPage.installed(app))
        assertFalse(MG4LinkPage.visible(app))
    }
}
