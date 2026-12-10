package com.mg4.control.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.util.FirmwareInfo
import com.mg4.control.model.DriveMode
import com.mg4.control.model.DrivingProfile
import com.mg4.control.model.RegenLevel
import com.mg4.control.profile.ActiveProfile
import com.mg4.control.profile.ProfileManager
import com.mg4.control.util.LocaleHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** Issue #313 : une étoile sur chaque carte du sélecteur désigne le profil par défaut, sans l'appliquer. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w1920dp-h720dp-night-mdpi")
class ProfilePickerDefaultTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private fun attendre(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun vue(): View = ProfilePickerOverlay::class.java.getDeclaredField("overlayView").apply { isAccessible = true }
        .get(ProfilePickerOverlay) as View
    private fun cartes(): List<View> = vue().findViewById<LinearLayout>(R.id.overlay_profiles_container)
        .let { c -> (0 until c.childCount).map { c.getChildAt(it) } }
    private fun etoile(i: Int) = cartes()[i].findViewById<ImageView>(R.id.profile_card_star)
    private fun badge(i: Int) = cartes()[i].findViewById<TextView>(R.id.profile_card_default)

    private fun ouvrir(langue: String) {
        LocaleHelper.setLanguage(ctx, langue)
        FirmwareInfo.forceGeneration(ctx, FirmwareInfo.Gen.SWI133)
        val pm = ProfileManager(ctx)
        pm.save(DrivingProfile(id = "a", name = if (langue == "en") "Daily" else "Quotidien", driveMode = DriveMode.ECO, regenLevel = RegenLevel.HIGH))
        pm.save(DrivingProfile(id = "b", name = if (langue == "en") "Motorway" else "Autoroute", driveMode = DriveMode.NORMAL, regenLevel = RegenLevel.MEDIUM))
        pm.save(DrivingProfile(id = "c", name = "Sport", driveMode = DriveMode.SPORT, regenLevel = RegenLevel.LOW))
        pm.setDefault("a")
        ActiveProfile.set(ctx, "b")
        ProfilePickerOverlay.show(ctx)
        attendre(600)
    }

    private fun capturer(nom: String) {
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        val v = vue().findViewById<View>(R.id.overlay_card)
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF101214.toInt())
        v.draw(Canvas(b))
        File(dossier, nom).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @After
    fun fermer() {
        ProfilePickerOverlay.fermerParRaccourci(ctx)
        attendre(300)
        LocaleHelper.setLanguage(ctx, "fr")
    }

    @Test
    fun `l étoile du profil par défaut est pleine, toucher une autre la déplace sans appliquer`() {
        ouvrir("en")
        assertTrue(etoile(0).isSelected)
        assertEquals(View.VISIBLE, badge(0).visibility)
        assertEquals(listOf(false, false), listOf(etoile(1).isSelected, etoile(2).isSelected))
        capturer("issue313_en_picker_default.png")
        etoile(1).performClick()
        attendre(300)
        assertEquals("b", ProfileManager(ctx).getDefaultId())
        assertTrue("le sélecteur reste ouvert", ProfilePickerOverlay.isShowing())
        assertEquals("rien n'est appliqué", "b", ActiveProfile.id(ctx))
        assertTrue(etoile(1).isSelected)
        assertEquals(View.GONE, badge(0).visibility)
        assertEquals(View.VISIBLE, badge(1).visibility)
        capturer("issue313_en_picker_default_moved.png")
    }

    @Test
    fun `le joystick ne change jamais le profil par défaut`() {
        ouvrir("fr")
        // Clic central maintenu sur la carte visée : rien de prévu pour le défaut (toucher seulement).
        ProfilePickerOverlay.naviguer(com.mg4.control.accessibility.JoystickFocus.Commande.DROITE)
        attendre(100)
        assertEquals("a", ProfileManager(ctx).getDefaultId())
        assertTrue(etoile(0).isSelected)
    }
}
