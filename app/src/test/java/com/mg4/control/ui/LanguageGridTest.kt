package com.mg4.control.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Douze langues (russe et ukrainien, issue #307) : 2 rangées de 6, chaque nom tient sur sa ligne. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
class LanguageGridTest {

    private fun tous(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v; if (v is ViewGroup) for (i in 0 until v.childCount) tous(v.getChildAt(i), out); return out
    }

    /** Les noms de langue qui ne tiennent pas dans leur case. */
    private fun coupes(racine: View): List<String> = tous(racine).filterIsInstance<TextView>()
        .filter { it.text.isNotEmpty() && it.width > 0 }
        .filter { it.paint.measureText(it.text.toString()) > it.width - it.totalPaddingLeft - it.totalPaddingRight + 0.5f }
        .map { it.text.toString() }

    private fun capturer(v: View, largeur: Int, nom: String) {
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        val b = Bitmap.createBitmap(largeur, v.measuredHeight, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF101214.toInt())
        v.draw(Canvas(b))
        File(dossier, nom).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `fenêtre de premier lancement - douze tuiles, aucun nom coupé`() {
        val ctx = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Context>(), R.style.Theme_MG4Control)
        val v = LayoutInflater.from(ctx).inflate(R.layout.dialog_language_picker, null)
        // Largeur de la fenêtre (MainActivity) : 1080 dp.
        val l = 1080
        v.measure(View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, l, v.measuredHeight)
        val tuiles = AppLanguage.SUPPORTED.map { v.findViewById<View>(ctx.resources.getIdentifier("btn_pick_$it", "id", ctx.packageName)) }
        assertEquals(12, tuiles.count { it != null })
        assertEquals("deux rangées de six", 2, tuiles.map { it.top + (it.parent as View).top }.distinct().size)
        assertEquals(emptyList<String>(), coupes(v))
        capturer(v, l, "language_picker_12.png")
    }

    @Test
    fun `réglages - douze boutons, aucun nom coupé`() {
        val c = Robolectric.buildActivity(FragmentActivity::class.java)
        c.get().setTheme(R.style.Theme_MG4Control)
        c.setup()
        val f = SettingsFragment()
        c.get().supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        val bouton = f.requireView().findViewById<View>(R.id.btn_lang_uk)
        // Le bloc des deux rangées, à la largeur d'une page de réglages.
        val bloc = (bouton.parent as View).parent as ViewGroup
        val l = 1400
        bloc.measure(View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        bloc.layout(0, 0, l, bloc.measuredHeight)
        val boutons = AppLanguage.SUPPORTED.map { f.requireView().findViewById<TextView>(c.get().resources.getIdentifier("btn_lang_$it", "id", c.get().packageName)) }
        assertTrue(boutons.all { it != null })
        assertEquals(listOf("Русский", "Українська"), boutons.takeLast(2).map { it.text.toString() })
        assertEquals(emptyList<String>(), coupes(bloc).filter { t -> boutons.any { it.text.toString() == t } })
        capturer(bloc, l, "language_settings_12.png")
    }
}
