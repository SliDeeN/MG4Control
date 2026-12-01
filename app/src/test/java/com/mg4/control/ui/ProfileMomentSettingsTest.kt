package com.mg4.control.ui

import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.Switch
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.profile.ProfileMoment
import com.mg4.control.util.FirmwareInfo
import com.mg4.control.util.LocaleHelper
import com.mg4.control.util.TextSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Réglages › Avancé : « Application automatique du profil ». */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class ProfileMomentSettingsTest {

    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    private fun page(gen: FirmwareInfo.Gen, test: (View) -> Unit) {
        FirmwareInfo.forceGeneration(ctx, gen)
        val c = Robolectric.buildActivity(FragmentActivity::class.java)
        c.get().setTheme(R.style.Theme_MG4Control)
        c.setup()
        val f = SettingsFragment()
        c.get().supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
        val v = f.requireView()
        v.findViewById<View>(R.id.btn_set_cat_advanced).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        test(v)
        c.pause().stop().destroy()
    }

    private val ids = mapOf(
        ProfileMoment.BOTH to R.id.btn_profile_moment_both,
        ProfileMoment.START to R.id.btn_profile_moment_start,
        ProfileMoment.READY to R.id.btn_profile_moment_ready,
    )

    @Test
    fun `le choix s'enregistre et revient`() {
        for ((m, id) in ids) {
            page(FirmwareInfo.Gen.SWI133) { it.findViewById<View>(id).performClick() }
            assertEquals(m, ProfileMoment.read(ctx))
        }
    }

    @Test
    fun `jamais choisi, comme avant`() = assertEquals(ProfileMoment.BOTH, ProfileMoment.read(ctx))

    @Test
    fun `demarrage seul grise le retour au profil par defaut`() = page(FirmwareInfo.Gen.SWI133) { v ->
        val rangee = v.findViewById<View>(R.id.row_ready_default)
        val sw = v.findViewById<Switch>(R.id.switch_ready_default)
        val texte = v.findViewById<TextView>(R.id.text_ready_default_desc)
        val avant = texte.text.toString()
        assertTrue(sw.isEnabled)
        v.findViewById<View>(R.id.btn_profile_moment_start).performClick()
        assertFalse(sw.isEnabled)
        assertTrue(rangee.alpha < 1f)
        assertEquals(ctx.getString(R.string.settings_ready_default_off), texte.text.toString())
        v.findViewById<View>(R.id.btn_profile_moment_ready).performClick()
        assertTrue(sw.isEnabled)
        assertEquals(1f, rangee.alpha)
        assertEquals(avant, texte.text.toString())
    }

    @Test
    fun `chaque choix a son explication`() = page(FirmwareInfo.Gen.SWI133) { v ->
        val texte = v.findViewById<TextView>(R.id.text_profile_moment_desc)
        val vus = ids.values.map { v.findViewById<View>(it).performClick(); texte.text.toString() }
        assertEquals(3, vus.toSet().size)
    }

    @Test
    fun `firmware inconnu, READY non lu, pas de choix`() {
        page(FirmwareInfo.Gen.UNKNOWN) { v ->
            assertEquals(View.GONE, v.findViewById<View>(R.id.row_profile_moment).visibility)
        }
        page(FirmwareInfo.Gen.SWI69) { v ->
            assertEquals(View.VISIBLE, v.findViewById<View>(R.id.row_profile_moment).visibility)
        }
    }

    @Test
    fun `les libelles tiennent dans les 10 langues, en tres grand texte`() {
        for (langue in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs")) {
            LocaleHelper.setLanguage(ctx, langue)
            TextSize.set(ctx, TextSize.XLARGE)
            val c = Robolectric.buildActivity(FragmentActivity::class.java)
            c.get().setTheme(R.style.Theme_MG4Control)
            c.setup()
            val lc = LocaleHelper.applyLocale(c.get())
            val vue = android.view.LayoutInflater.from(androidx.appcompat.view.ContextThemeWrapper(lc, R.style.Theme_MG4Control))
                .inflate(R.layout.row_profile_moment, android.widget.FrameLayout(c.get()), false)
            vue.measure(View.MeasureSpec.makeMeasureSpec(1500, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
            vue.layout(0, 0, vue.measuredWidth, vue.measuredHeight)
            for (id in ids.values) {
                val b = vue.findViewById<TextView>(id)
                val l = b.layout
                assertTrue("$langue : ${b.text}", l.lineCount <= 2 && (0 until l.lineCount).all { l.getEllipsisCount(it) == 0 })
            }
        }
        TextSize.set(ctx, TextSize.STANDARD)
        LocaleHelper.setLanguage(ctx, "fr")
    }
}
