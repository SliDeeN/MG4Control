package com.mg4.control.ui

import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.model.QuickEntry
import com.mg4.control.model.QuickTile
import com.mg4.control.service.QuickSettingsOverlay
import com.mg4.control.service.QuickTileViews
import com.mg4.control.service.QuickTiles
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.util.FirmwareInfo
import com.mg4.control.util.ScreenOff
import com.mg4.control.util.TextSize
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale

/** « Éteindre l'écran » dans les Réglages rapides : la fenêtre se ferme avec l'écran. Images si CAPTURE_DIR. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
class ScreenOffUiTest {

    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private fun voiture(gen: FirmwareInfo.Gen?) = FirmwareInfo::class.java.getDeclaredField("cached").apply { isAccessible = true }.set(null, gen)
    private fun attendre(vrai: () -> Boolean) {
        val fin = System.nanoTime() + 4_000_000_000L
        while (!vrai() && System.nanoTime() < fin) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle() }
        assertTrue(vrai())
    }

    @Before fun avant() { voiture(FirmwareInfo.Gen.SWI69); ScreenOff.start(app) }

    @After fun apres() {
        if (QuickSettingsOverlay.isShowing()) QuickSettingsOverlay.toggle(app)
        shadowOf(Looper.getMainLooper()).idle()
        ScreenOff.stop(app)
        voiture(null)
    }

    private fun tout(v: View): List<View> =
        listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { tout(g.getChildAt(it)) } } ?: emptyList())

    private fun image(v: View, nom: String) {
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        v.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1920, 720)
        val b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File(dossier, nom).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `tuile - un toucher eteint l ecran et ferme la fenetre`() {
        QuickTiles.saveEntries(app, listOf(QuickEntry.Reglage(QuickTile.SCREEN), QuickEntry.Reglage(QuickTile.BRIGHTNESS)))
        QuickSettingsOverlay.toggle(app)
        attendre { QuickSettingsOverlay.isShowing() }
        val racine = QuickSettingsOverlay::class.java.getDeclaredField("vue").apply { isAccessible = true }.get(QuickSettingsOverlay) as View
        val case = tout(racine).filter { v -> v.hasOnClickListeners() && tout(v).filterIsInstance<TextView>().any { it.text.toString() == "Éteindre / allumer l’écran central" } }.minByOrNull { tout(it).size }!!
        assertTrue(tout(case).filterIsInstance<TextView>().any { it.text == "On" })
        image(racine, "ecran_tuile.png")
        case.performClick()
        attendre { !QuickSettingsOverlay.isShowing() }
        assertEquals(1, Settings.System.getInt(app.contentResolver, "screen_off_state", -1))
        assertFalse(QuickSettingsOverlay.isShowing())
    }

    @Test
    fun `nom - le meme pour la tuile et le raccourci, entier dans la tuile partout`() {
        val coupes = mutableListOf<String>()
        for (langue in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs", "ru", "uk")) for (taille in TextSize.entries) {
            val conf = Configuration(app.resources.configuration).apply { setLocale(Locale(langue)); fontScale = taille.scale }
            val c = ContextThemeWrapper(app.createConfigurationContext(conf), R.style.Theme_MG4Control)
            val nom = c.getString(QuickTiles.nom(QuickTile.SCREEN))
            assertEquals(ShortcutCatalog.items(c).first { it.action == ShortcutAction.SCREEN_OFF }.label, nom)
            val v = QuickTileViews.tuile(c, QuickTile.SCREEN, "On", style = QuickTileViews.Style.BASCULE)
            v.measure(View.MeasureSpec.makeMeasureSpec(260, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(104, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, 260, 104)
            val textes = tout(v).filterIsInstance<TextView>()
            val titre = textes.first { it.text.toString() == nom }
            val valeur = textes.first { it.text.toString() == "On" }
            val l = titre.layout
            // « Très grand » : une fin de nom coupée est admise dans les langues aux mots longs.
            val admis = taille == TextSize.XLARGE && langue in setOf("cs", "ru", "uk")
            if (!admis && ((0 until l.lineCount).any { l.getEllipsisCount(it) > 0 } || l.getLineEnd(l.lineCount - 1) < nom.length)) coupes += "$langue $taille nom"
            if (valeur.bottom > 104 || valeur.height < valeur.layout.height) coupes += "$langue $taille valeur ${valeur.bottom}"
        }
        assertEquals(emptyList<String>(), coupes)
    }

    @Test
    fun `pictogramme - un ecran barre, lisible en petit`() {
        val c = ContextThemeWrapper(app, R.style.Theme_MG4Control)
        val b = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
        AppCompatResources.getDrawable(c, R.drawable.ic_sym_screen_off)!!.apply { setBounds(0, 0, 240, 240); draw(Canvas(b)) }
        var pleins = 0
        for (y in 0 until 240 step 4) for (x in 0 until 240 step 4) if (android.graphics.Color.alpha(b.getPixel(x, y)) > 128) pleins++
        assertTrue("$pleins", pleins in 300..1800)
        System.getenv("CAPTURE_DIR")?.let { d ->
            val f = Bitmap.createBitmap(340, 240, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF1B2230.toInt()) }
            Canvas(f).also { toile ->
                toile.drawBitmap(b, 0f, 0f, null)
                AppCompatResources.getDrawable(c, R.drawable.ic_sym_screen_off)!!.apply { setBounds(276, 107, 302, 133); draw(toile) }
            }
            File(d, "ecran_icone.png").outputStream().use { f.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
