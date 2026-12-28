package com.mg4.control.ui

import android.content.Context
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.model.CustomShortcut
import com.mg4.control.model.QuickEntry
import com.mg4.control.service.QuickSettingsOverlay
import com.mg4.control.service.QuickTiles
import com.mg4.control.util.CustomShortcutSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Issue #326 : une tuile des Réglages rapides qui lance un raccourci perso. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class QuickCustomTileTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val themed get() = ContextThemeWrapper(ctx, R.style.Theme_MG4Control)
    private val garage = CustomShortcut(id = "g1", name = "Porte de garage", kind = "link", uri = "https://example.invalid/garage")

    @Before fun avant() {
        ctx.getSharedPreferences("mg4_quick_settings", 0).edit().clear().commit()
        ctx.getSharedPreferences("mg4_settings", 0).edit().remove("custom_shortcuts").commit()
    }

    @After fun apres() {
        if (QuickSettingsOverlay.isShowing()) QuickSettingsOverlay.toggle(ctx)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun tout(v: View): List<View> =
        listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { tout(g.getChildAt(it)) } } ?: emptyList())

    private fun textes(v: View) = tout(v).filterIsInstance<TextView>().map { it.text.toString() }

    /** La vue dont un descendant porte [texte], la plus petite. */
    private fun caseDe(racine: View, texte: String): View =
        tout(racine).filter { v -> textes(v).contains(texte) && v.hasOnClickListeners() }.minByOrNull { tout(it).size }!!

    @Test
    fun `un raccourci perso supprime disparait des cases`() {
        CustomShortcutSettings.save(ctx, garage)
        QuickTiles.saveEntries(ctx, listOf(QuickEntry.Perso("efface"), QuickEntry.Perso("g1")))
        assertEquals(listOf(QuickEntry.Perso("g1")), QuickTiles.entries(ctx))
    }

    @Test
    fun `page - la famille Raccourcis perso ajoute la case, l'apercu dit Lancer`() {
        CustomShortcutSettings.save(ctx, garage)
        QuickTiles.saveEntries(ctx, emptyList())
        val conteneur = LinearLayout(themed).apply { orientation = LinearLayout.VERTICAL }
        val page = QuickSettingsPage()
        page.bind(conteneur)
        caseDe(conteneur, "Raccourcis perso").performClick()
        caseDe(conteneur, "Porte de garage").performClick()
        assertEquals(listOf(QuickEntry.Perso("g1")), QuickTiles.entries(ctx))
        assertTrue(textes(conteneur).contains("Lancer"))
    }

    @Test
    fun `page - sans raccourci perso, un mot et le chemin vers leur page`() {
        var ouverte = false
        val conteneur = LinearLayout(themed).apply { orientation = LinearLayout.VERTICAL }
        QuickSettingsPage { ouverte = true }.bind(conteneur)
        caseDe(conteneur, "Raccourcis perso").performClick()
        assertTrue(textes(conteneur).any { it.startsWith("Aucun raccourci perso") })
        tout(conteneur).filterIsInstance<TextView>().last { it.text == "Raccourcis perso" }.performClick()
        assertTrue(ouverte)
    }

    @Test
    fun `pop-up - un toucher lance, Lance un instant, la fenetre reste ouverte`() {
        CustomShortcutSettings.save(ctx, garage)
        QuickTiles.saveEntries(ctx, listOf(QuickEntry.Perso("g1")))
        QuickSettingsOverlay.toggle(ctx)
        // L'ouverture lit la voiture sur sa file : on attend qu'elle revienne au fil principal.
        repeat(50) { if (!QuickSettingsOverlay.isShowing()) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle() } }
        assertTrue(QuickSettingsOverlay.isShowing())
        val racine = QuickSettingsOverlay::class.java.getDeclaredField("vue").apply { isAccessible = true }.get(QuickSettingsOverlay) as View
        caseDe(racine, "Porte de garage").performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(textes(racine).contains("Lancé"))
        assertTrue("la fenêtre reste ouverte", QuickSettingsOverlay.isShowing())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_500))
        assertTrue(textes(racine).contains("Lancer"))
    }
}
