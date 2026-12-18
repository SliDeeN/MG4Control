package com.mg4.control.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.mg4.control.R
import com.mg4.control.util.SetpointOffsetSetting
import com.mg4.control.util.LocaleHelper
import com.mg4.control.util.TextSize
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Décalage de la consigne de température (2026-12-18) : sa carte dans Réglages › Avancé. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
class SetpointOffsetSettingsTest {

    private fun ouvrir(): Pair<FragmentActivity, SettingsFragment> {
        val c = Robolectric.buildActivity(FragmentActivity::class.java)
        c.get().setTheme(R.style.Theme_MG4Control)
        c.setup()
        val f = SettingsFragment()
        c.get().supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        return c.get() to f
    }

    private fun capturer(v: View, nom: String) {
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        val l = 1400
        v.measure(View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, l, v.measuredHeight)
        val b = Bitmap.createBitmap(l, v.measuredHeight, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF101214.toInt())
        v.draw(Canvas(b))
        File(dossier, nom).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `désactivé par défaut, plus et moins règlent le degré et l enregistrent`() {
        val (a, f) = ouvrir()
        val v = f.requireView()
        val valeur = v.findViewById<TextView>(R.id.tv_setpoint_offset)
        assertEquals("Désactivé", valeur.text.toString())
        capturer(v.findViewById(R.id.card_setpoint_offset), "setpoint_offset_off.png")
        repeat(5) { v.findViewById<View>(R.id.btn_setpoint_offset_plus).performClick() }
        assertEquals("+5 °C", valeur.text.toString())
        assertEquals(5, SetpointOffsetSetting.degres(a))
        capturer(v.findViewById(R.id.card_setpoint_offset), "setpoint_offset_plus5.png")
        repeat(8) { v.findViewById<View>(R.id.btn_setpoint_offset_minus).performClick() }
        assertEquals("\u22123 °C", valeur.text.toString())
        assertEquals(-3, SetpointOffsetSetting.degres(a))
        // Borné à −10.
        repeat(12) { v.findViewById<View>(R.id.btn_setpoint_offset_minus).performClick() }
        assertEquals(-10, SetpointOffsetSetting.degres(a))
    }

    @Test
    fun `la valeur la plus longue tient dans les 12 langues, en très grand texte`() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        for (langue in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs", "ru", "uk")) {
            LocaleHelper.setLanguage(ctx, langue)
            TextSize.set(ctx, TextSize.XLARGE)
            val c = Robolectric.buildActivity(FragmentActivity::class.java)
            c.get().setTheme(R.style.Theme_MG4Control)
            c.setup()
            val lc = LocaleHelper.applyLocale(c.get())
            val page = android.view.LayoutInflater.from(androidx.appcompat.view.ContextThemeWrapper(lc, R.style.Theme_MG4Control))
                .inflate(R.layout.fragment_settings, android.widget.FrameLayout(c.get()), false)
            val carte = page.findViewById<View>(R.id.card_setpoint_offset)
            val valeur = carte.findViewById<TextView>(R.id.tv_setpoint_offset)
            for (texte in listOf(lc.getString(R.string.settings_setpoint_offset_off), lc.getString(R.string.settings_setpoint_offset_value, "−10"))) {
                valeur.text = texte
                carte.measure(View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
                carte.layout(0, 0, 1400, carte.measuredHeight)
                assertTrue("$langue : « $texte » coupé", valeur.paint.measureText(texte) <= valeur.width - valeur.totalPaddingLeft - valeur.totalPaddingRight + 0.5f)
            }
            // Les icônes − / + existent et prennent la couleur du texte (la vue n'est pas attachée : pas de capture ici).
            val moins = carte.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_setpoint_offset_minus)
            assertTrue("$langue : icône −", moins.icon != null && moins.iconTint?.defaultColor == valeur.currentTextColor)
        }
        TextSize.set(ctx, TextSize.STANDARD)
        LocaleHelper.setLanguage(ctx, "fr")
    }
}
