package com.mg4.control.hardware

import com.mg4.control.util.FirmwareInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Maintien de voie (ELK / LAS) par le gestionnaire des réglages véhicule (2026-12-16).
 *
 * Toutes ces commandes sont `void` (vérifié : VehicleSettingManager dans system-SWI68,
 * CarVehicleSettingClient dans les Réglages véhicule SWI131/132). Le code rendait `true` quoi
 * qu'il arrive : un refus de la voiture passait pour une réussite, y compris pour la tuile des
 * Réglages rapides, qui se fie à ce résultat.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ElkVsmResultTest {

    /** SWI68 / SWI165 : VehicleSettingManager. */
    class Vsm68 {
        val appels = mutableListOf<String>()
        fun setLaneKeepingAsstMode(v: Int) { appels += "mode=$v" }
        fun setLaneKeepingAsstSen(v: Int) { appels += "sen=$v" }
    }

    /** SWI69 / SWI131 / SWI132 : CarVehicleSettingClient. */
    class VsmLas {
        val appels = mutableListOf<String>()
        fun setLasMode(v: Int) { appels += "mode=$v" }
        fun setLasSensitivity(v: Int) { appels += "sen=$v" }
        fun setLasWarningSound(v: Int) { appels += "son=$v" }
        fun setLasWarningVibration(v: Int) { appels += "vib=$v" }
    }

    /** Les mêmes commandes, refusées par la voiture. */
    @Suppress("UNUSED_PARAMETER")
    class QuiRefuse {
        fun setLaneKeepingAsstMode(v: Int) { throw IllegalStateException("refus") }
        fun setLaneKeepingAsstSen(v: Int) { throw IllegalStateException("refus") }
        fun setLasMode(v: Int) { throw IllegalStateException("refus") }
        fun setLasSensitivity(v: Int) { throw IllegalStateException("refus") }
        fun setLasWarningSound(v: Int) { throw IllegalStateException("refus") }
        fun setLasWarningVibration(v: Int) { throw IllegalStateException("refus") }
    }

    private fun poser(cible: Class<*>, champ: String, valeur: Any?) {
        cible.getDeclaredField(champ).apply { isAccessible = true }.set(null, valeur)
    }

    private fun preparer(gen: FirmwareInfo.Gen, vsm: Any?) {
        poser(FirmwareInfo::class.java, "cached", gen)
        poser(MG4Hardware::class.java, "sVsm", vsm)
    }

    @After
    fun nettoyer() {
        poser(FirmwareInfo::class.java, "cached", null)
        poser(MG4Hardware::class.java, "sVsm", null)
    }

    // ── SWI68 / SWI165 ──────────────────────────────────────────────────────

    @Test
    fun `SWI68 - mode et sensibilite envoyes et reussis`() {
        val vsm = Vsm68()
        preparer(FirmwareInfo.Gen.SWI68, vsm)
        assertTrue(MG4Hardware.setElkMode(1))
        assertTrue(MG4Hardware.setElkSensitivity(2))
        assertEquals(listOf("mode=1", "sen=2"), vsm.appels)
    }

    @Test
    fun `SWI165 - meme gestionnaire, meme regle`() {
        val vsm = Vsm68()
        preparer(FirmwareInfo.Gen.SWI165, vsm)
        assertTrue(MG4Hardware.setElkMode(2))
        assertEquals(listOf("mode=2"), vsm.appels)
    }

    @Test
    fun `SWI68 - un refus de la voiture est un echec`() {
        preparer(FirmwareInfo.Gen.SWI68, QuiRefuse())
        assertFalse(MG4Hardware.setElkMode(1))
        assertFalse(MG4Hardware.setElkSensitivity(2))
    }

    @Test
    fun `SWI68 - sans gestionnaire, echec`() {
        preparer(FirmwareInfo.Gen.SWI68, null)
        assertFalse(MG4Hardware.setElkMode(1))
        assertFalse(MG4Hardware.setElkSensitivity(2))
    }

    // ── SWI69 / SWI131 / SWI132 ─────────────────────────────────────────────

    @Test
    fun `SWI69, SWI131 et SWI132 - mode et sensibilite envoyes et reussis`() {
        for (gen in listOf(FirmwareInfo.Gen.SWI69, FirmwareInfo.Gen.SWI131, FirmwareInfo.Gen.SWI132)) {
            val vsm = VsmLas()
            preparer(gen, vsm)
            assertTrue(gen.name, MG4Hardware.setElkMode(1))
            assertTrue(gen.name, MG4Hardware.setElkSensitivity(3))
            assertEquals(gen.name, listOf("mode=1", "sen=3"), vsm.appels)
        }
    }

    @Test
    fun `SWI69, SWI131 et SWI132 - un refus de la voiture est un echec`() {
        for (gen in listOf(FirmwareInfo.Gen.SWI69, FirmwareInfo.Gen.SWI131, FirmwareInfo.Gen.SWI132)) {
            preparer(gen, QuiRefuse())
            assertFalse(gen.name, MG4Hardware.setElkMode(1))
            assertFalse(gen.name, MG4Hardware.setElkSensitivity(3))
        }
    }

    // ── SWI132 : alerte sonore et vibration ─────────────────────────────────

    @Test
    fun `SWI132 - son et vibration envoyes et reussis`() {
        val vsm = VsmLas()
        preparer(FirmwareInfo.Gen.SWI132, vsm)
        assertTrue(MG4Hardware.setLasWarningSound(true))
        assertTrue(MG4Hardware.setLasWarningVibration(false))
        assertEquals(listOf("son=1", "vib=0"), vsm.appels)
    }

    @Test
    fun `SWI132 - un refus de la voiture est un echec`() {
        preparer(FirmwareInfo.Gen.SWI132, QuiRefuse())
        assertFalse(MG4Hardware.setLasWarningSound(true))
        assertFalse(MG4Hardware.setLasWarningVibration(true))
    }
}
