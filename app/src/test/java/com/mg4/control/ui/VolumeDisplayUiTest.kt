package com.mg4.control.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.mg4.control.R
import com.mg4.control.model.VolumeDisplay
import com.mg4.control.service.VolumeOverlay
import com.mg4.control.util.VolumeDisplaySetting
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Issue #315 : le choix dans Réglages › Interface, et la pastille du volume. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
class VolumeDisplayUiTest {

    private fun capturer(v: View, l: Int, nom: String) {
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        v.measure(View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, l, v.measuredHeight)
        val b = Bitmap.createBitmap(l, v.measuredHeight, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF101214.toInt())
        v.draw(Canvas(b))
        File(dossier, nom).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `trois choix, D origine par défaut, le choix est enregistré`() {
        val c = Robolectric.buildActivity(FragmentActivity::class.java)
        c.get().setTheme(R.style.Theme_MG4Control)
        c.setup()
        val f = SettingsFragment()
        c.get().supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        val v = f.requireView()
        assertEquals(VolumeDisplay.Mode.ORIGINAL, VolumeDisplaySetting.mode(c.get()))
        v.findViewById<View>(R.id.btn_volume_display_mg4).performClick()
        assertEquals(VolumeDisplay.Mode.MG4CONTROL, VolumeDisplaySetting.mode(c.get()))
        v.findViewById<View>(R.id.btn_volume_display_none).performClick()
        assertEquals(VolumeDisplay.Mode.NONE, VolumeDisplaySetting.mode(c.get()))
        v.findViewById<View>(R.id.btn_volume_display_mg4).performClick()
        capturer(v.findViewById(R.id.card_volume_display), 1400, "issue315_settings.png")
    }

    @Test
    fun `la pastille montre le niveau, sourdine à zéro`() {
        val a = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val p = VolumeOverlay.construire(a, 18, 31)
        assertEquals("18", p.findViewById<TextView>(R.id.tv_volume_level).text.toString())
        // Fenêtre en WRAP_CONTENT : la hauteur tient par minHeight, pas par la racine de la mise en page.
        p.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        org.junit.Assert.assertTrue("hauteur ${p.measuredHeight}", p.measuredHeight >= (56 * a.resources.displayMetrics.density).toInt())
        capturer(p, 360, "issue315_pill.png")
        val z = VolumeOverlay.construire(a, 0, 31)
        assertEquals("0", z.findViewById<TextView>(R.id.tv_volume_level).text.toString())
    }
}
