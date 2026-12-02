package com.mg4.control.ui

import android.content.ComponentName
import android.content.Context
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.button.MaterialButton
import com.mg4.control.R
import com.mg4.control.util.DashcamApp
import com.mg4.control.util.PreClimateSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Choix de l'application caméra quand plusieurs se pilotent (2026-11-28, variante A). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class DashcamChoiceTest {

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val kamera = "com.drivehub.kamera"
    private val autre = "com.test.camera"

    private fun installer(paquet: String, nom: String, systeme: Boolean = false) {
        val pm = shadowOf(ctx.packageManager)
        val ai = ApplicationInfo().apply {
            packageName = paquet
            nonLocalizedLabel = nom
            flags = if (systeme) ApplicationInfo.FLAG_SYSTEM else 0
        }
        val recepteurs = listOf("START_CONTINUOUS", "STOP_CONTINUOUS", "TEST_USB_WRITE").map { a ->
            a to ActivityInfo().apply { packageName = paquet; name = "$paquet.$a"; applicationInfo = ai; exported = true }
        }
        pm.installPackage(PackageInfo().apply {
            packageName = paquet
            applicationInfo = ai
        })
        recepteurs.forEach { (action, r) ->
            pm.addOrUpdateReceiver(r)
            pm.addIntentFilterForReceiver(ComponentName(paquet, r.name), IntentFilter().apply {
                addAction("$paquet.action.$action")
                addAction("com.mg4.control.action.SHORTCUT")
            })
        }
    }

    private fun ouvrir(): View {
        val c = Robolectric.buildActivity(FragmentActivity::class.java)
        c.get().setTheme(R.style.Theme_MG4Control)
        c.setup()
        val f = ShortcutsFragment()
        c.get().supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        return f.requireView()
    }

    private fun boutons(v: View): List<MaterialButton> {
        fun dans(x: View): List<MaterialButton> = when (x) {
            is MaterialButton -> listOf(x)
            is ViewGroup -> (0 until x.childCount).flatMap { dans(x.getChildAt(it)) }
            else -> emptyList()
        }
        return dans(v.findViewById(R.id.group_preclim_cam_choice))
    }

    private fun nom() = (DashcamApp.detecter(ctx) as DashcamApp.Detection.Pilotable).nom

    @Test
    fun `one app keeps the card as before`() {
        installer(kamera, "MG4-360-Camera-App")
        val v = ouvrir()
        assertEquals(View.GONE, v.findViewById<View>(R.id.group_preclim_cam_choice).visibility)
        assertEquals("MG4-360-Camera-App détectée", v.findViewById<TextView>(R.id.tv_preclim_cam_status).text.toString())
    }

    @Test
    fun `two apps can be chosen, the first by package name being the default`() {
        installer(kamera, "MG4-360-Camera-App")
        installer(autre, "Rivela 360")
        val v = ouvrir()
        assertEquals("2 applications caméra détectées", v.findViewById<TextView>(R.id.tv_preclim_cam_status).text.toString())
        assertEquals(View.VISIBLE, v.findViewById<View>(R.id.group_preclim_cam_choice).visibility)
        assertEquals(listOf("MG4-360-Camera-App", "Rivela 360"), boutons(v).map { it.text.toString() })
        assertEquals("MG4-360-Camera-App", nom())
        assertNull(PreClimateSettings.dashcamPackage(ctx))

        val usb = v.findViewById<TextView>(R.id.tv_preclim_cam_usb)
        usb.text = "Clé OK"
        boutons(v)[1].performClick()
        assertEquals(autre, PreClimateSettings.dashcamPackage(ctx))
        assertEquals("Rivela 360", nom())
        assertEquals("le test de l'autre application ne vaut plus", "Pas encore testée.", usb.text.toString())
        val vert = ctx.getColor(R.color.accent_eco)
        assertEquals(listOf(false, true), boutons(v).map { it.backgroundTintList?.defaultColor == vert })
    }

    @Test
    fun `an uninstalled choice falls back and comes back when reinstalled`() {
        PreClimateSettings.setDashcamPackage(ctx, autre)
        installer(kamera, "MG4-360-Camera-App")
        assertEquals("MG4-360-Camera-App", nom())
        assertEquals(autre, PreClimateSettings.dashcamPackage(ctx))
        installer(autre, "Rivela 360")
        assertEquals("Rivela 360", nom())
    }

    @Test
    fun `a system app is never offered, two apps with the same name show their package`() {
        installer("com.a.systeme", "Système", systeme = true)
        installer(kamera, "Caméra")
        installer(autre, "Caméra")
        val textes = boutons(ouvrir()).map { it.text.toString() }
        assertEquals(2, textes.size)
        assertTrue(textes.toString(), textes[0].contains(kamera) && textes[1].contains(autre))
    }

    @Test
    fun `three apps fit on two rows of equal buttons`() {
        installer(kamera, "Un"); installer(autre, "Deux"); installer("com.z.cam", "Trois")
        val v = ouvrir()
        assertEquals(3, boutons(v).size)
        val groupe = v.findViewById<ViewGroup>(R.id.group_preclim_cam_choice)
        assertEquals(2, groupe.childCount)
        groupe.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        assertEquals(1, boutons(v).map { it.measuredWidth }.distinct().size)
        assertEquals(setOf(64), boutons(v).map { it.measuredHeight }.toSet())
    }
}
