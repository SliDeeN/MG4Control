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
    fun `deux choix, rien par défaut, le choix est enregistré`() {
        val c = Robolectric.buildActivity(FragmentActivity::class.java)
        c.get().setTheme(R.style.Theme_MG4Control)
        c.setup()
        val f = SettingsFragment()
        c.get().supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        val v = f.requireView()
        assertEquals(VolumeDisplay.Mode.NONE, VolumeDisplaySetting.mode(c.get()))
        assertEquals("plus de choix « D'origine »", 0, v.resources.getIdentifier("btn_volume_display_original", "id", v.context.packageName))
        val ligne = v.findViewById<View>(R.id.row_volume_display_duration)
        assertEquals("Aucun : pas de curseur", View.GONE, ligne.visibility)
        v.findViewById<View>(R.id.btn_volume_display_mg4).performClick()
        assertEquals(VolumeDisplay.Mode.MG4CONTROL, VolumeDisplaySetting.mode(c.get()))
        assertEquals("MG4Control : le curseur apparaît", View.VISIBLE, ligne.visibility)
        val curseur = v.findViewById<com.google.android.material.slider.Slider>(R.id.slider_volume_display_duration)
        val valeur = v.findViewById<TextView>(R.id.tv_volume_display_duration)
        assertEquals(3f, curseur.value)
        assertEquals("3 s", valeur.text.toString())
        curseur.value = 4.5f
        assertEquals(4_500L, VolumeDisplaySetting.showMs(c.get()))
        assertEquals(VolumeDisplay.label(4_500L, java.util.Locale.getDefault()), valeur.text.toString())
        capturer(v.findViewById(R.id.card_volume_display), 1400, "issue315_settings.png")
        v.findViewById<View>(R.id.btn_volume_display_none).performClick()
        assertEquals(VolumeDisplay.Mode.NONE, VolumeDisplaySetting.mode(c.get()))
        assertEquals(View.GONE, ligne.visibility)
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

    @Test
    fun `la pastille s ouvre depuis un rond et se replie sur elle-même`() {
        val a = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val cadre = VolumeOverlay.construireFenetre(a, 18, 31)
        val pastille = cadre.getChildAt(0)
        val chiffre = pastille.findViewById<TextView>(R.id.tv_volume_level)
        val rond = cadre.layoutParams.height
        val pleine = cadre.layoutParams.width
        org.junit.Assert.assertTrue("pleine $pleine > rond $rond", pleine > rond)
        // Fermée : un rond avec l'icône, barre et chiffre invisibles.
        assertEquals(rond, pastille.layoutParams.width)
        assertEquals(0f, chiffre.alpha)
        // À mi-course (instant fixé : l'horloge d'images de Robolectric saute à la fin) : ni rond, ni pleine.
        VolumeOverlay.animationOuverture(cadre).currentPlayTime = 120 + VolumeDisplay.OPEN_MS / 4
        val milieu = pastille.layoutParams.width
        org.junit.Assert.assertTrue("mi-course $milieu entre $rond et $pleine", milieu in (rond + 1) until pleine)
        assertEquals(0f, chiffre.alpha)
        VolumeOverlay.ouvrir(cadre)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(VolumeDisplay.OPEN_MS + 400))
        assertEquals(pleine, pastille.layoutParams.width)
        assertEquals(1f, chiffre.alpha)
        var fini = false
        VolumeOverlay.fermer(cadre) { fini = true }
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(VolumeDisplay.CLOSE_MS + 600))
        assertEquals(rond, pastille.layoutParams.width)
        assertEquals(0f, chiffre.alpha)
        org.junit.Assert.assertTrue("fin de fermeture appelée", fini)
    }
}
