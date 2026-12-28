package com.mg4.control.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.button.MaterialButton
import com.mg4.control.R
import com.mg4.control.hardware.MG4Hardware
import com.mg4.control.hardware.RearCollisionEquipment
import com.mg4.control.model.DriveMode
import com.mg4.control.model.DrivingProfile
import com.mg4.control.model.RegenLevel
import com.mg4.control.util.FirmwareInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Issue #334 : la carte de l'écran principal et la ligne du profil. Images si CAPTURE_DIR. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
class RearCollisionUiTest {

    class Vsm(var rda: Int = 0) {
        @Volatile var rcw = 0
        fun getRearCollisionWarning(): Int = rcw
        fun setRearCollisionWarning(v: Int) { rcw = if (v == 2) 0 else 1 }
        fun getRearDriveAsstSys(): Int = rda
    }

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private fun champ(cible: Class<*>, nom: String, valeur: Any?) {
        cible.getDeclaredField(nom).apply { isAccessible = true }.set(null, valeur)
    }

    private fun voiture(octet: Int?, vsm: Vsm?) {
        champ(FirmwareInfo::class.java, "cached", FirmwareInfo.Gen.SWI68)
        champ(MG4Hardware::class.java, "sVsm", vsm)
        // Le service est « prêt » : l'écran lit la voiture dès son ouverture.
        champ(MG4Hardware::class.java, "sVsmService", if (vsm == null) null else android.os.Binder())
        RearCollisionEquipment.code = octet
    }

    @After
    fun nettoyer() {
        voiture(null, null)
        champ(FirmwareInfo::class.java, "cached", null)
        ProfileEditFragment.pendingData = null
    }

    private fun ecran(f: Fragment): View {
        val a = Robolectric.buildActivity(FragmentActivity::class.java).also { it.get().setTheme(R.style.Theme_MG4Control) }.setup().get()
        a.supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        return f.requireView()
    }

    private fun attendre(vrai: () -> Boolean) {
        val fin = System.nanoTime() + 4_000_000_000L
        while (!vrai() && System.nanoTime() < fin) { Thread.sleep(15); shadowOf(Looper.getMainLooper()).idle() }
        assertTrue(vrai())
    }

    private fun capture(v: View, cible: View, nom: String) {
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        v.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1920, 720)
        var p = cible
        var y = 0
        while (p !is ScrollView) { y += p.top; p = p.parent as View }
        p.scrollTo(0, y - 150)
        val b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(ctx.getColor(R.color.dash_bg)); v.draw(this) }
        File(dossier, nom).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun allumes(v: View, vararg ids: Int): List<Boolean> {
        val couleurs = ids.map { v.findViewById<TextView>(it).currentTextColor }
        val eteint = v.findViewById<TextView>(R.id.btn_dms_sen_low).currentTextColor
        return couleurs.map { it != eteint }
    }

    @Test
    fun `ecran principal - l etat lu, puis un appui coupe l alerte`() {
        val vsm = Vsm()
        voiture(6, vsm)
        val v = ecran(DashboardFragment())
        v.findViewById<View>(R.id.btn_dash_cat_safety).performClick()
        val carte = v.findViewById<View>(R.id.rear_collision_card)
        assertEquals(View.VISIBLE, carte.visibility)
        attendre { allumes(v, R.id.btn_rcw_on, R.id.btn_rcw_off) == listOf(true, false) }
        v.findViewById<View>(R.id.btn_rcw_off).performClick()
        attendre { vsm.rcw == 1 }
        attendre { allumes(v, R.id.btn_rcw_on, R.id.btn_rcw_off) == listOf(false, true) }
        assertEquals(ctx.getString(R.string.safety_rear_collision_hint), v.findViewById<TextView>(R.id.tv_rcw_note).text.toString())
        capture(v, carte, "rcw_1_ecran.png")
    }

    @Test
    fun `ecran principal - aide arriere coupee, carte grisee et expliquee`() {
        voiture(6, Vsm(rda = 1))
        val v = ecran(DashboardFragment())
        v.findViewById<View>(R.id.btn_dash_cat_safety).performClick()
        attendre { !v.findViewById<View>(R.id.btn_rcw_on).isEnabled && !v.findViewById<View>(R.id.btn_rcw_off).isEnabled }
        assertEquals(ctx.getString(R.string.safety_rear_collision_blocked), v.findViewById<TextView>(R.id.tv_rcw_note).text.toString())
        capture(v, v.findViewById(R.id.rear_collision_card), "rcw_2_bloquee.png")
    }

    @Test
    fun `pas equipee - ni carte, ni ligne de profil`() {
        voiture(null, Vsm())
        assertEquals(View.GONE, ecran(DashboardFragment()).findViewById<View>(R.id.rear_collision_card).visibility)
        assertEquals(View.GONE, editeur(null).findViewById<View>(R.id.rear_collision_section_d).visibility)
    }

    private fun editeur(valeur: Boolean?): View {
        ProfileEditFragment.pendingData = DrivingProfile(id = "p", name = "Quotidien", driveMode = DriveMode.NORMAL,
            regenLevel = RegenLevel.MEDIUM, rearCollision = valeur)
        return ecran(ProfileEditFragment())
    }

    @Test
    fun `profil - ON, OFF ou Inchange`() {
        voiture(6, Vsm())
        val ids = listOf(R.id.btn_rcw_on_d, R.id.btn_rcw_off_d, R.id.btn_rcw_none_d)
        for ((valeur, attendu) in listOf(true to 0, false to 1, null to 2)) {
            val v = editeur(valeur)
            v.findViewById<View>(R.id.btn_cat_safety).performClick()
            assertEquals(View.VISIBLE, v.findViewById<View>(R.id.rear_collision_section_d).visibility)
            val couleurs = ids.map { v.findViewById<MaterialButton>(it).currentTextColor }
            assertEquals("$valeur", listOf(attendu), couleurs.indices.filter { i -> couleurs.count { it == couleurs[i] } == 1 })
            if (valeur == null) capture(v, v.findViewById(R.id.rear_collision_section_d), "rcw_3_profil.png")
        }
        assertFalse(ids.isEmpty())
    }
}
