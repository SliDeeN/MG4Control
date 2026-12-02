package com.mg4.control.ui

import android.content.Context
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.Switch
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.MainActivity
import com.mg4.control.R
import com.mg4.control.hardware.HeatEquipmentReader
import com.mg4.control.hardware.MG4Hardware
import com.mg4.control.model.DriveMode
import com.mg4.control.model.DrivingProfile
import com.mg4.control.model.HeatEquipment.Bytes
import com.mg4.control.model.RegenLevel
import com.mg4.control.profile.ProfileManager
import com.mg4.control.service.HvacPopupSkin
import com.mg4.control.util.FirmwareInfo
import com.mg4.control.util.FirmwareInfo.Gen
import com.mg4.control.util.LocaleHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Chauffages à l'écran : seulement ce que la voiture déclare (2026-11-30). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class HeatTrimScreensTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val niveaux = Bytes(seats = 4, wheel = 0, keys = 0)
    private val onOff = Bytes(seats = 1, wheel = 0, keys = 0)

    private fun attendre(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Before
    @After
    fun neuf() {
        HeatEquipmentReader.bytes = Bytes()
        ctx.getSharedPreferences("mg4_heat", 0).edit().clear().commit()
        ctx.getSharedPreferences("mg4_profiles", 0).edit().clear().commit()
        ctx.getSharedPreferences("mg4_settings", 0).edit().remove("forced_firmware_gen").commit()
    }

    private fun sur(gen: Gen, b: Bytes) {
        LocaleHelper.setLanguage(ctx, "fr")
        ctx.getSharedPreferences("mg4_settings", 0).edit()
            .putBoolean("auto_check_update", false).putBoolean("restore_prompt_dismissed", true).commit()
        FirmwareInfo.forceGeneration(ctx, gen)
        ctx.getSharedPreferences("mg4_heat", 0).edit().clear().commit()
        HeatEquipmentReader.keep(ctx, b)
    }

    private fun ouvrir(): MainActivity = Robolectric.buildActivity(MainActivity::class.java).setup().get().also { attendre(400) }

    /** Visible en soi, même si l'onglet qui la contient n'est pas celui affiché. */
    private fun MainActivity.la(id: Int) = findViewById<View>(id).visibility == View.VISIBLE

    // ── Tableau de bord ──────────────────────────────────────────────────────

    @Test
    fun `le tableau de bord montre chaque chauffage separement`() {
        for (gen in listOf(Gen.SWI69, Gen.SWI133)) for (sieges in listOf(true, false)) for (volant in listOf(true, false)) {
            // A9 : volant par 0x21704211 ; ancien SDK : par le module de touches.
            sur(gen, Bytes(seats = if (sieges) 4 else 2, wheel = if (volant) 0 else 1, keys = if (volant) 0 else 1))
            val a = ouvrir()
            val cas = "$gen sièges=$sieges volant=$volant"
            assertEquals(cas, sieges || volant, a.la(R.id.climate_card))
            assertEquals(cas, volant, a.la(R.id.climate_cell_steering))
            assertEquals(cas, sieges, a.la(R.id.climate_cell_seat_left))
            assertEquals(cas, sieges, a.la(R.id.climate_cell_seat_right))
            a.finish()
        }
    }

    @Test
    fun `sans niveaux, le tableau de bord n'a que Off et On`() {
        sur(Gen.SWI69, onOff)
        val a = ouvrir()
        for (id in listOf(R.id.btn_seat_left_1, R.id.btn_seat_left_2, R.id.btn_seat_right_1, R.id.btn_seat_right_2)) assertFalse(a.la(id))
        for (id in listOf(R.id.btn_seat_left_3, R.id.btn_seat_right_3)) {
            assertTrue(a.la(id))
            assertEquals("On", a.findViewById<TextView>(id).text.toString())
        }
        a.finish()
        for (gen in listOf(Gen.SWI69, Gen.SWI133)) {
            // Le code 1 d'une SWI133 garde ses trois niveaux : « allumé / éteint » n'existe que sur A9.
            sur(gen, if (gen == Gen.SWI133) onOff else niveaux)
            val b = ouvrir()
            assertTrue("$gen", b.la(R.id.btn_seat_left_1))
            assertEquals("$gen", ctx.getString(R.string.climate_level_3), b.findViewById<TextView>(R.id.btn_seat_left_3).text.toString())
            b.finish()
        }
    }

    // ── Pop-up Clim ──────────────────────────────────────────────────────────

    @Test
    fun `le pop-up Clim masque ce que la voiture n'a pas`() {
        val themed = ContextThemeWrapper(ctx, R.style.Theme_MG4Control)
        val etat = MG4Hardware.ClimateState(powerOn = true, tempC = 21, tempMin = 17, tempMax = 33, fanLevel = 3, fanMin = 1, fanMax = 7,
            acOn = true, autoOn = false, loopMode = 0, defrostFront = false, defrostRear = false, airFlow = 0, lastManualFan = 3)
        val gestes = HvacPopupSkin.Gestes(commande = {}, air = {}, lunette = {}, ac = {}, recirculation = {},
            siegeNiveau = { _, _ -> }, volant = {}, fermer = {}, autoEnfonce = {}, autoRelache = {})
        for (sieges in listOf(true, false)) for (volant in listOf(true, false)) for (tout in listOf(true, false)) {
            val v = LayoutInflater.from(themed).inflate(R.layout.overlay_hvac_popup, null)
            fun vu(id: Int) = v.findViewById<View>(id).visibility == View.VISIBLE
            val skin = HvacPopupSkin(v, themed, themed)
            skin.equiper(sieges, volant, tout)
            skin.brancher(gestes, avecChauffages = sieges || volant)
            skin.peindre(etat, HvacPopupSkin.Chauffages(3, 0, true))
            val cas = "$sieges $volant $tout"
            assertEquals(cas, sieges, vu(R.id.hvac_seat_left_levels) && vu(R.id.hvac_seat_right_levels))
            assertEquals(cas, sieges, (v.findViewById<View>(R.id.hvac_seat_left_state).parent as View).visibility == View.VISIBLE)
            assertEquals(cas, volant, vu(R.id.hvac_wheel))
            assertEquals(cas, !tout, vu(R.id.hvac_seat_left_1) && vu(R.id.hvac_seat_left_2))
            assertTrue(cas, vu(R.id.hvac_seat_left_3))
            assertEquals(cas, themed.getString(if (tout) R.string.climate_on else R.string.climate_level_3),
                v.findViewById<TextView>(R.id.hvac_seat_left_state).text.toString())
            assertEquals(cas, themed.getString(R.string.climate_off), v.findViewById<TextView>(R.id.hvac_seat_right_state).text.toString())
        }
    }

    // ── Éditeur de profil ────────────────────────────────────────────────────

    private fun profil(chauffage: Boolean? = null) = DrivingProfile(id = "p", name = "Essai", driveMode = DriveMode.ECO,
        regenLevel = RegenLevel.LOW, steeringHeat = false, seatHeatLeft = 2, seatHeatRight = 0,
        steeringHeatEnabled = true, seatHeatEnabled = true, heatChosen = chauffage)

    private fun editer(a: MainActivity) {
        a.findViewById<View>(R.id.btn_nav_profiles).performClick()
        attendre(800)
        val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1920, 720)
        a.findViewById<View>(R.id.btn_edit).performClick()
        attendre(800)
    }

    private fun enregistrer(a: MainActivity): DrivingProfile {
        a.findViewById<View>(R.id.btn_dialog_save).performClick()
        attendre(800)
        a.finish()
        return ProfileManager(ctx).getAll().single()
    }

    @Test
    fun `un profil d'avant s'ouvre decoche, puis garde le choix fait`() {
        sur(Gen.SWI69, niveaux)
        ProfileManager(ctx).save(profil())
        val a = ouvrir()
        editer(a)
        val volant = a.findViewById<Switch>(R.id.sw_steering_enabled)
        assertFalse(volant.isChecked)
        assertFalse(a.findViewById<Switch>(R.id.sw_seat_heat_enabled).isChecked)
        volant.isChecked = true
        val lu = enregistrer(a)
        assertEquals(true, lu.heatChosen)
        assertTrue(lu.forHeatChoice(true).writesSteeringHeat)
        assertFalse(lu.forHeatChoice(true).writesSeatHeat)
    }

    @Test
    fun `sans equipement, l'editeur ne marque pas le profil`() {
        sur(Gen.SWI69, Bytes())
        ProfileManager(ctx).save(profil())
        val a = ouvrir()
        editer(a)
        assertFalse(a.la(R.id.section_steering_dialog))
        assertFalse(a.la(R.id.section_seats_header))
        assertNull(enregistrer(a).heatChosen)
    }

    @Test
    fun `l'editeur montre les sections de l'equipement seulement, sans niveaux s'il n'y en a pas`() {
        sur(Gen.SWI69, Bytes(seats = 1, wheel = 1))
        ProfileManager(ctx).save(profil(chauffage = true))
        val a = ouvrir()
        editer(a)
        assertFalse(a.la(R.id.section_steering_dialog))
        assertTrue(a.la(R.id.section_seats_header))
        // Côte à côte : Off et On sur la première rangée, la seconde retirée.
        for ((off, on, rangee2) in listOf(Triple(R.id.btn_sl_0_d, R.id.btn_sl_1_d, R.id.btn_sl_2_d),
            Triple(R.id.btn_sr_0_d, R.id.btn_sr_1_d, R.id.btn_sr_2_d))) {
            assertTrue(a.la(off) && a.la(on))
            assertEquals("On", a.findViewById<TextView>(on).text.toString())
            assertEquals(View.GONE, (a.findViewById<View>(rangee2).parent as View).visibility)
        }
        assertEquals("un niveau 2 se lit « On »", 3, enregistrer(a).seatHeatLeft)
    }

    @Test
    fun `sur SWI133, un profil s'ouvre et s'enregistre comme avant`() {
        sur(Gen.SWI133, Bytes())
        ProfileManager(ctx).save(profil())
        val a = ouvrir()
        editer(a)
        assertTrue(a.findViewById<Switch>(R.id.sw_steering_enabled).isChecked)
        assertTrue(a.la(R.id.btn_sl_1_d))
        val lu = enregistrer(a)
        assertEquals(profil().copy(heatChosen = null).seatHeatLeft, lu.seatHeatLeft)
        assertNull(lu.heatChosen)
        assertTrue(lu.forHeatChoice(FirmwareInfo.heatNeedsChoice()).writesSeatHeat)
    }
}
