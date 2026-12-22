package com.mg4.control.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.MainActivity
import com.mg4.control.R
import com.mg4.control.util.FirmwareInfo
import com.mg4.control.model.DriveMode
import com.mg4.control.model.DrivingProfile
import com.mg4.control.model.FloatingPlace
import com.mg4.control.model.RegenLevel
import com.mg4.control.profile.ProfileManager
import com.mg4.control.service.FloatingButtonsOverlay
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.util.FloatingButtonSettings
import com.mg4.control.util.FloatingProfiles
import com.mg4.control.util.LocaleHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** Issue #328 : la vraie page « Boutons flottants », dans l'application, avec ses barres. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FloatingBarsPageTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    @Before fun vider() {
        FloatingProfiles.flush(ctx)
        FloatingProfiles.editingId = null
        for (f in listOf("mg4_settings", "mg4_profiles", "mg4_shortcuts")) ctx.getSharedPreferences(f, Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE).edit()
            .putBoolean("auto_check_update", false).putBoolean("restore_prompt_dismissed", true).commit()
        FirmwareInfo.forceGeneration(ctx, FirmwareInfo.Gen.SWI133)
        LocaleHelper.setLanguage(ctx, "fr")
    }

    @After fun ranger() {
        FloatingProfiles.flush(ctx)
        FloatingProfiles.editingId = null
        FloatingButtonsOverlay.surPlace = null
    }

    private fun idle(ms: Long = 300) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun tous(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v; if (v is ViewGroup) for (i in 0 until v.childCount) tous(v.getChildAt(i), out); return out
    }
    private fun textes(v: View) = tous(v).filterIsInstance<TextView>().map { it.text.toString() }

    private fun capture(a: MainActivity, nom: String) {
        val dossier = File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        val v = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File(dossier, "$nom.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun defiler(a: MainActivity, cible: View, decalage: Int = 0) {
        val s = generateSequence(cible.parent) { it.parent }.first { it is ScrollView } as ScrollView
        val r = android.graphics.Rect(0, 0, cible.width, cible.height)
        s.offsetDescendantRectToMyCoords(cible, r)
        s.scrollTo(0, r.top + decalage)
        idle()
    }

    @Test
    fun `les barres du profil regle, sur la vraie page`() {
        for (n in listOf("Quotidien", "Route")) ProfileManager(ctx).save(
            DrivingProfile(id = n, name = n, driveMode = DriveMode.NORMAL, regenLevel = RegenLevel.MEDIUM))
        FloatingProfiles.editingId = "Quotidien"
        val b = FloatingButtonSettings.addBar(ctx, "VEHICLE_POWER_OFF")
        FloatingButtonSettings.updateBar(ctx, b.copy(items = (b.items!! + listOf(ShortcutAction.OPEN_APP, ShortcutAction.PROJECTION,
            ShortcutAction.QUICK_SETTINGS).map { FloatingButtonSettings.barIcon(it.name) }).let { l ->
            // Deux raccourcis que cet environnement n'a pas (extinction, AllGo) : leur nom vient de la voiture.
            l.mapIndexed { i, x -> x.copy(actionLabel = mapOf(0 to "Éteindre la voiture", 2 to "Android Auto / CarPlay")[i].orEmpty()) }
        }, places = mapOf(ctx.packageName to FloatingPlace(0.2f, 0.1f))))
        FloatingButtonSettings.addBar(ctx, "HVAC_POPUP")
        FloatingProfiles.flush(ctx)
        FloatingProfiles.editingId = null

        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle()
        a.findViewById<View>(R.id.btn_nav_shortcuts).performClick(); idle()
        a.findViewById<View>(R.id.btn_sc_sub_floating).performClick(); idle()
        val puces = a.findViewById<LinearLayout>(R.id.grid_floating_profiles)
        fun puce(nom: String) = tous(puces).filterIsInstance<TextView>().first { it.text.startsWith(nom) }
        puce("Quotidien").performClick(); idle()
        assertTrue(puce("Quotidien").text.toString(), puce("Quotidien").text.endsWith("0/6 · barres : 2"))
        val barres = a.findViewById<LinearLayout>(R.id.floating_bars)
        assertTrue("Barre 1\nicônes : 4" in textes(barres))
        // La seconde ligne est bien affichée : ButtonLines réduisait à une ligne une puce à hauteur fixe.
        tous(barres).filterIsInstance<TextView>().first { it.text.startsWith("Barre 1") }.let {
            assertEquals(2, it.maxLines)
            assertEquals(2, it.layout.lineCount)
            assertEquals(0, it.layout.getEllipsisCount(0))
        }
        // Les noms des raccourcis, absents à l'enregistrement, sont repris de la liste des actions.
        assertTrue(FloatingButtonSettings.bars(ctx).flatMap { it.items!! }.all { it.actionLabel.isNotEmpty() })
        capture(a, "page_1_haut")
        defiler(a, barres)
        capture(a, "page_2_barres")
        defiler(a, barres, 560)
        capture(a, "page_3_apparence")

        // Une bulle : plus de choix d'emplacement, et la barre du haut n'est mentionnée que si elle y est.
        fun modifier(): View {
            val b2 = FloatingButtonSettings.buttons(ctx).single()
            puce("Route").performClick(); idle(); puce("Quotidien").performClick(); idle()
            tous(a.findViewById(R.id.floating_list)).first { it.id == R.id.btn_floating_row_edit }.performClick(); idle()
            // Ouvrir l'édition ne change rien, sauf le nom du raccourci, remis dans la langue.
            assertEquals(b2, FloatingButtonSettings.buttons(ctx).single().copy(actionLabel = b2.actionLabel))
            return a.findViewById(R.id.floating_edit)
        }
        val bulle = FloatingButtonSettings.add(ctx, "OPEN_APP")!!.copy(actionLabel = "MG4Control")
        FloatingButtonSettings.update(ctx, bulle.copy(textSp = 30))
        modifier().let { p ->
            assertTrue(textes(p).none { it == "Emplacement" || it == "Sur l’écran" })
            assertEquals(View.GONE, p.findViewById<View>(R.id.row_floating_size_bar).visibility)
            assertEquals(View.VISIBLE, p.findViewById<View>(R.id.row_floating_size).visibility)
            defiler(a, p); capture(a, "page_4_bouton")
        }
        FloatingButtonSettings.update(ctx, FloatingButtonSettings.buttons(ctx).single().copy(topBar = true, x = 0.3f))
        modifier().let { p ->
            assertEquals(View.VISIBLE, p.findViewById<View>(R.id.row_floating_size_bar).visibility)
            assertEquals("la taille reste réglable pour l'écran", View.VISIBLE, p.findViewById<View>(R.id.row_floating_size).visibility)
            assertEquals(30f, p.findViewById<com.google.android.material.slider.Slider>(R.id.slider_floating_text).value)
            defiler(a, p); capture(a, "page_5_bouton_barre")
        }

        // L'autre profil n'en a pas.
        puce("Route").performClick(); idle()
        assertEquals(0, FloatingButtonSettings.bars(ctx).size)
        assertTrue("Barre 1\nicônes : 4" !in textes(barres))
    }
}
