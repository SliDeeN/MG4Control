package com.mg4.control.ui

import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.Slider
import com.mg4.control.R
import com.mg4.control.model.AirFlow
import com.mg4.control.model.DrivingProfile
import com.mg4.control.util.ClimateAutoScope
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

/**
 * Issue #314 : en Auto, la voiture règle la ventilation et le sens de l'air — en choisir un fait quitter
 * Auto (SWI131, SWI133). Ventilation et sens de l'air grisés en Auto ; dégivrage arrière et recirculation libres.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
class AutoAirDirectionTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    @After
    fun nettoyer() {
        ProfileEditFragment.pendingData = null
        ProfileEditFragment.pendingExisting = null
    }

    private fun editeur(auto: Boolean): View {
        ProfileEditFragment.pendingData = DrivingProfile(id = "p", name = "Test 314", driveMode = com.mg4.control.model.DriveMode.NORMAL, regenLevel = com.mg4.control.model.RegenLevel.MEDIUM, hvacEnabled = true, hvacPower = true,
            hvacAc = true, hvacAuto = auto, hvacAirFlow = AirFlow.FACE)
        val a = Robolectric.buildActivity(FragmentActivity::class.java).also { it.get().setTheme(R.style.Theme_MG4Control) }.setup().get()
        val f = ProfileEditFragment()
        a.supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        return f.requireView()
    }

    @Test
    fun `le sens de l air n est plus réglable à la main en Auto`() {
        ctx.getSharedPreferences("mg4_settings", 0).edit().putBoolean(ClimateAutoScope.KEY_AIR, false).commit()
        assertTrue("ancien réglage ignoré", ClimateAutoScope.carSetsAir(ctx))
    }

    @Test
    fun `profil en Auto - ventilation et sens de l air grisés, dégivrage arrière libre, note visible`() {
        val v = editeur(auto = true)
        for (id in listOf(R.id.btn_hvac_air_face, R.id.btn_hvac_air_feet, R.id.btn_hvac_air_windshield_front))
            assertFalse(v.findViewById<MaterialButton>(id).isEnabled)
        assertTrue(v.findViewById<MaterialButton>(R.id.btn_hvac_air_windshield_rear).isEnabled)
        assertTrue(v.findViewById<MaterialButton>(R.id.btn_hvac_air_none).isEnabled)
        assertTrue(v.findViewById<MaterialButton>(R.id.btn_hvac_loop_in).isEnabled)
        assertFalse(v.findViewById<Slider>(R.id.sld_hvac_fan).isEnabled)
        assertEquals("Auto", v.findViewById<TextView>(R.id.tv_hvac_fan).text.toString())
        assertEquals(View.VISIBLE, v.findViewById<TextView>(R.id.tv_hvac_air_auto_hint).visibility)
        System.getenv("CAPTURE_DIR")?.let { dossier ->
            val sec = v.findViewById<View>(R.id.section_hvac)
            val l = 1400
            sec.measure(View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            sec.layout(0, 0, l, sec.measuredHeight)
            val b = android.graphics.Bitmap.createBitmap(l, sec.measuredHeight, android.graphics.Bitmap.Config.ARGB_8888)
            b.eraseColor(0xFF101214.toInt())
            sec.draw(android.graphics.Canvas(b))
            java.io.File(dossier, "issue314_profile_auto.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        // Auto coupé : tout redevient réglable, la note disparaît.
        v.findViewById<MaterialButton>(R.id.btn_hvac_auto).performClick()
        assertTrue(v.findViewById<MaterialButton>(R.id.btn_hvac_air_face).isEnabled)
        assertTrue(v.findViewById<Slider>(R.id.sld_hvac_fan).isEnabled)
        assertEquals(View.GONE, v.findViewById<TextView>(R.id.tv_hvac_air_auto_hint).visibility)
    }
}
