package com.mg4.control.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.mg4.control.R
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

/** Essai de l'issue #302 sous le bouton Diagnostic : six boutons, la valeur relue, rien d'écrit sans voiture. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class IpkProbeDialogTest {

    private fun tous(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v; if (v is ViewGroup) for (i in 0 until v.childCount) tous(v.getChildAt(i), out); return out
    }

    @Test
    fun `six boutons, luminosite puis jour-nuit`() {
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        a.setTheme(R.style.Theme_MG4Control)
        IpkProbeDialog.show(a)
        shadowOf(Looper.getMainLooper()).idle()
        val racine = ShadowDialog.getLatestDialog().findViewById<ViewGroup>(android.R.id.content)
        val boutons = tous(racine).filterIsInstance<MaterialButton>().map { it.text.toString() }
        assertEquals(listOf("1", "2", "3", "0", "1", "2"), boutons)
        val textes = tous(racine).filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue(a.getString(R.string.ipk_probe_level) in textes)
        assertTrue(a.getString(R.string.ipk_probe_mode) in textes)

        val dossier = java.io.File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        val v = racine.getChildAt(0)
        v.measure(View.MeasureSpec.makeMeasureSpec(760, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, 760, v.measuredHeight)
        val b = Bitmap.createBitmap(760, v.measuredHeight, Bitmap.Config.ARGB_8888)
        b.eraseColor(a.getColor(R.color.dash_bg))
        v.draw(Canvas(b))
        java.io.File(dossier, "issue302_ipk_probe.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
