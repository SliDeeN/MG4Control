package com.mg4.control.ui

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.MainActivity
import com.mg4.control.R
import com.mg4.control.model.DriveMode
import com.mg4.control.model.DrivingProfile
import com.mg4.control.model.RegenLevel
import com.mg4.control.profile.ProfileManager
import com.mg4.control.service.ProfilePickerOverlay
import com.mg4.control.util.FirmwareInfo
import com.mg4.control.util.LocaleHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Niveau de régénération dans la langue de l'application : liste des profils et sélecteur (2026-11-30). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w1920dp-h720dp-mdpi")
class RegenWordsTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    private fun attendre(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun textes(v: View): List<String> =
        ((v as? TextView)?.let { listOf(it.text.toString()) } ?: emptyList()) +
            ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { textes(g.getChildAt(it)) } } ?: emptyList())

    private fun preparer(langue: String, regen: RegenLevel) {
        LocaleHelper.setLanguage(ctx, langue)
        FirmwareInfo.forceGeneration(ctx, FirmwareInfo.Gen.SWI133)
        ctx.getSharedPreferences("mg4_settings", 0).edit()
            .putBoolean("auto_check_update", false).putBoolean("restore_prompt_dismissed", true).commit()
        ProfileManager(ctx).save(DrivingProfile(id = "p", name = "Essai", driveMode = DriveMode.ECO, regenLevel = regen))
    }

    private fun mot(langue: String, res: Int): String = ctx.createConfigurationContext(
        android.content.res.Configuration(ctx.resources.configuration).apply { setLocale(java.util.Locale(langue)) }).getString(res)

    private fun fermer() {
        ProfilePickerOverlay.fermerParRaccourci(ctx)
        attendre(300)
    }

    @After
    fun tearDown() = LocaleHelper.setLanguage(ctx, "fr")

    @Test
    fun `the profile list names the level in the app language`() {
        preparer("fr", RegenLevel.LOW)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        attendre(300)
        a.findViewById<View>(R.id.btn_nav_profiles).performClick()
        attendre(800)
        val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1920, 720)
        val resume = textes(v).first { it.startsWith("Eco · ") }
        assertEquals("Faible", resume.split(" · ")[1])
    }

    private fun resumeSelecteur(langue: String, regen: RegenLevel): String {
        preparer(langue, regen)
        ProfilePickerOverlay.show(ctx)
        attendre(600)
        val vue = ProfilePickerOverlay::class.java.getDeclaredField("overlayView").apply { isAccessible = true }
            .get(ProfilePickerOverlay) as View
        val texte = vue.findViewById<TextView>(R.id.profile_card_summary).text.toString()
        fermer()
        return texte
    }

    @Test
    fun `the picker names every level in the app language`() {
        val attendus = mapOf(
            RegenLevel.OFF to R.string.regen_off, RegenLevel.LOW to R.string.regen_low,
            RegenLevel.MEDIUM to R.string.regen_medium, RegenLevel.HIGH to R.string.regen_high,
            RegenLevel.ADAPTIVE to R.string.regen_adaptive, RegenLevel.ONE_PEDAL to R.string.regen_one_pedal)
        for (langue in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs")) for ((niveau, res) in attendus) {
            assertEquals("$langue $niveau", mot(langue, R.string.drive_section_regen) + " " + mot(langue, res), resumeSelecteur(langue, niveau))
        }
    }
}
