package com.mg4.control.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavController
import androidx.navigation.Navigation
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.button.MaterialButton
import com.mg4.control.R
import com.mg4.control.hardware.MG4Hardware
import com.mg4.control.model.DriveMode
import com.mg4.control.model.DrivingProfile
import com.mg4.control.model.RegenLevel
import com.mg4.control.profile.ProfileManager
import com.mg4.control.util.FirmwareInfo
import com.mg4.control.util.FirmwareInfo.Gen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Issue #345 : son et vibration de l'assistant de sortie de voie, accueil et profil. Images si CAPTURE_DIR. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
class LaneWarningsUiTest {

    @Suppress("unused")
    class Vsm(@Volatile var mode: Int, @Volatile var son: Int, @Volatile var vib: Int) {
        fun getLaneKeepingAsstMode(): Int = mode
        fun setLaneKeepingAsstMode(v: Int) { mode = v }
        fun getLaneKeepingAsstSen(): Int = 2
        fun getLaneKeepingWarningSound(): Int = son
        fun setLaneKeepingWarningSound(v: Int) { son = v }
        fun getLaneKeepingVibration(): Int = vib
        fun setLaneKeepingVibration(v: Int) { vib = v }
        fun getLasMode(): Int = mode
        fun setLasMode(v: Int) { mode = v }
        fun getLasSensitivity(): Int = 2
        fun getLasWarningSound(): Int = son
        fun setLasWarningSound(v: Int) { son = v }
        fun getLasWarningVibration(): Int = vib
        fun setLasWarningVibration(v: Int) { vib = v }
    }

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private fun champ(cible: Class<*>, nom: String, valeur: Any?) {
        cible.getDeclaredField(nom).apply { isAccessible = true }.set(null, valeur)
    }

    private fun voiture(gen: Gen?, vsm: Vsm?) {
        champ(FirmwareInfo::class.java, "cached", gen)
        champ(MG4Hardware::class.java, "sVsm", if (gen == Gen.SWI133) null else vsm)
        champ(MG4Hardware::class.java, "sVsm133", if (gen == Gen.SWI133) vsm else null)
        champ(MG4Hardware::class.java, "sVsmService", if (vsm == null || gen == Gen.SWI133) null else android.os.Binder())
    }

    @After fun nettoyer() { voiture(null, null); ProfileEditFragment.pendingData = null; ProfileEditFragment.pendingExisting = null }

    private fun ecran(f: Fragment): View {
        val a = Robolectric.buildActivity(FragmentActivity::class.java).also { it.get().setTheme(R.style.Theme_MG4Control) }.setup().get()
        a.supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        return f.requireView()
    }

    private fun attendre(quoi: String, vrai: () -> Boolean) {
        val fin = System.nanoTime() + 6_000_000_000L
        while (!vrai() && System.nanoTime() < fin) { Thread.sleep(15); shadowOf(Looper.getMainLooper()).idle() }
        assertTrue(quoi, vrai())
    }

    private fun poser(v: View) {
        v.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1920, 720)
    }

    private fun capture(v: View, cible: View, nom: String) {
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        poser(v)
        var p = cible
        var y = 0
        while (p !is ScrollView) { y += p.top; p = p.parent as View }
        p.scrollTo(0, y - 60)
        val b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(ctx.getColor(R.color.dash_bg)); v.draw(this) }
        File(dossier, nom).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun View.sw(id: Int) = findViewById<Switch>(id)
    private fun View.vues(vararg ids: Int) = ids.map { findViewById<View>(it).visibility == View.VISIBLE }
    private val lignes = intArrayOf(R.id.elk_sound_row, R.id.elk_vibration_row)
    private val lignesProfil = intArrayOf(R.id.elk_sound_row_d, R.id.elk_vibration_row_d)

    private fun accueil(gen: Gen, vsm: Vsm): View {
        voiture(gen, vsm)
        val f = DashboardFragment()
        val v = ecran(f)
        v.findViewById<View>(R.id.btn_dash_cat_safety).performClick()
        // Le service n'est pas simulé sur SWI133 : relecture demandée comme à la fin de sa connexion.
        DashboardFragment::class.java.getDeclaredMethod("refreshElk").apply { isAccessible = true }.invoke(f)
        return v
    }

    @Test
    fun `accueil - les deux options lues puis ecrites, sur ancien SDK et A9`() {
        for ((gen, on, off) in listOf(Triple(Gen.SWI68, 2, 1), Triple(Gen.SWI165, 2, 1), Triple(Gen.SWI133, 2, 1),
            Triple(Gen.SWI69, 1, 0), Triple(Gen.SWI131, 1, 0), Triple(Gen.SWI132, 1, 0))) {
            val vsm = Vsm(mode = 2, son = off, vib = on)
            val v = accueil(gen, vsm)
            attendre("$gen affichées") { v.vues(*lignes) == listOf(true, true) }
            assertEquals("$gen", false to true, v.sw(R.id.switch_elk_sound).isChecked to v.sw(R.id.switch_elk_vibration).isChecked)
            assertEquals("$gen : afficher n'écrit rien", off to on, vsm.son to vsm.vib)
            if (gen == Gen.SWI68) capture(v, v.findViewById(R.id.switch_elk), "voie_1_accueil.png")
            v.sw(R.id.switch_elk_sound).isChecked = true
            v.sw(R.id.switch_elk_vibration).isChecked = false
            attendre("$gen écrites") { vsm.son == on && vsm.vib == off }
        }
    }

    @Test
    fun `accueil SWI133 - seulement en mode Alerte`() {
        val vsm = Vsm(mode = 5, son = 2, vib = 2)
        val v = accueil(Gen.SWI133, vsm)
        attendre("allumé") { v.sw(R.id.switch_elk).isChecked }
        assertEquals(listOf(false, false), v.vues(*lignes))
        capture(v, v.findViewById(R.id.switch_elk), "voie_2_accueil_swi133_urgence.png")
        v.findViewById<View>(R.id.btn_elk_alert).performClick()
        attendre("Alerte") { vsm.mode == 2 && v.vues(*lignes) == listOf(true, true) }
        v.findViewById<View>(R.id.btn_elk_assist).performClick()
        assertEquals("cachées sans attendre", listOf(false, false), v.vues(*lignes))
        attendre("Aider") { vsm.mode == 3 }
        assertEquals(2 to 2, vsm.son to vsm.vib)
    }

    @Test
    fun `accueil - cachees si coupe ou indisponibles`() {
        val vsm = Vsm(mode = 5, son = 2, vib = 0)
        val v = accueil(Gen.SWI165, vsm)
        attendre("vibration indisponible") { v.vues(*lignes) == listOf(true, false) }
        v.sw(R.id.switch_elk).isChecked = false
        assertEquals(listOf(false, false), v.vues(*lignes))
        attendre("coupé") { vsm.mode == 1 }
        v.sw(R.id.switch_elk).isChecked = true
        attendre("rallumé") { vsm.mode == 5 && v.vues(*lignes) == listOf(true, false) }
    }

    private fun profil(elk: Int, chosen: Boolean? = true, son: Boolean? = null, vib: Boolean? = null) =
        DrivingProfile(id = "p", name = "Quotidien", driveMode = DriveMode.NORMAL, regenLevel = RegenLevel.MEDIUM,
            elkMode = elk, elkSensitivity = 2, soundWarning = true, laneChosen = chosen, laneSound = son, laneVibration = vib)

    private fun editeur(gen: Gen, p: DrivingProfile): View {
        voiture(gen, Vsm(2, 1, 1))
        ProfileEditFragment.pendingData = p
        ProfileEditFragment.pendingExisting = p
        val v = ecran(ProfileEditFragment())
        v.findViewById<View>(R.id.btn_cat_safety).performClick()
        return v
    }

    /** Rang du bouton allumé d'une ligne ON / OFF / Inchangé. */
    private fun choix(v: View, vararg ids: Int): Int {
        val c = ids.map { v.findViewById<MaterialButton>(it).currentTextColor }
        return c.indices.single { i -> c.count { it == c[i] } == 1 }
    }
    private fun son(v: View) = choix(v, R.id.btn_elk_sound_on_d, R.id.btn_elk_sound_off_d, R.id.btn_elk_sound_none_d)
    private fun vib(v: View) = choix(v, R.id.btn_elk_vibration_on_d, R.id.btn_elk_vibration_off_d, R.id.btn_elk_vibration_none_d)

    @Test
    fun `profil - visibles selon le mode du profil`() {
        for (gen in listOf(Gen.SWI68, Gen.SWI133, Gen.SWI131)) {
            val v = editeur(gen, profil(2))
            assertEquals("$gen", listOf(true, true), v.vues(*lignesProfil))
            assertEquals("$gen", 2 to 2, son(v) to vib(v))
            if (gen == Gen.SWI133) capture(v, v.findViewById(R.id.elk_section_dialog), "voie_3_profil.png")
            v.findViewById<View>(R.id.btn_elk_emergency_d).performClick()
            assertEquals("$gen urgence", List(2) { gen != Gen.SWI133 }, v.vues(*lignesProfil))
            v.sw(R.id.sw_elk_enabled).isChecked = false
            assertEquals("$gen coupé", listOf(false, false), v.vues(*lignesProfil))
            v.sw(R.id.sw_elk_enabled).isChecked = true
            v.findViewById<View>(R.id.btn_elk_alert_d).performClick()
            assertEquals("$gen", listOf(true, true), v.vues(*lignesProfil))
        }
    }

    @Test
    fun `profil d avant - montre et garde ce qu il appliquait`() {
        val v = editeur(Gen.SWI68, profil(2, chosen = null))
        assertEquals("son ON, vibration inchangée", 0 to 2, son(v) to vib(v))
    }

    @Test
    fun `profil - enregistre les choix`() {
        val v = editeur(Gen.SWI68, profil(2))
        Navigation.setViewNavController(v, NavController(ctx))
        v.findViewById<View>(R.id.btn_elk_sound_off_d).performClick()
        v.findViewById<View>(R.id.btn_elk_vibration_on_d).performClick()
        v.findViewById<View>(R.id.btn_dialog_save).performClick()
        val p = ProfileManager(ctx).getAll().single { it.id == "p" }
        assertEquals(Triple(true, false, true), Triple(p.laneChosen, p.laneSound, p.laneVibration))
    }

    private fun tout(v: View): List<View> =
        listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { tout(g.getChildAt(it)) } } ?: emptyList())

    /** Dans les 12 langues : textes entiers, rien ne dépasse de sa carte. */
    @Test
    fun `accueil et profil - les textes tiennent dans toutes les langues`() {
        val coupes = mutableListOf<String>()
        for (langue in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs", "ru", "uk")) {
            RuntimeEnvironment.setQualifiers("$langue-w1920dp-h720dp-night-mdpi")
            val a = accueil(Gen.SWI68, Vsm(2, 2, 2))
            attendre(langue) { a.vues(*lignes) == listOf(true, true) }
            val e = editeur(Gen.SWI68, profil(2))
            for ((v, ids) in listOf(a to lignes, e to lignesProfil)) {
                poser(v)
                for (id in ids) {
                    val ligne = v.findViewById<View>(id)
                    for (t in tout(ligne).filterIsInstance<TextView>().filter { it !is EditText && it.text.isNotEmpty() }) {
                        val l = t.layout ?: continue
                        val max = if (t is MaterialButton) 1 else 2
                        if (l.lineCount > max || (0 until l.lineCount).any { l.getEllipsisCount(it) > 0 } || l.height > t.height)
                            coupes += "$langue « ${t.text} » ${l.lineCount} lignes"
                    }
                    if (tout(ligne).any { it.right > (it.parent as View).width }) coupes += "$langue dépasse"
                }
            }
        }
        assertEquals(emptyList<String>(), coupes)
    }
}
