package com.mg4.control.hardware

import com.mg4.control.hardware.MG4Hardware.AebMode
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
 * Mode AEB sur SWI68 / SWI165 (journal de l'issue #289, 2026-12-16).
 *
 * `VehicleSettingManager.setFcwAutoBrakeMode(I)V` ne renvoie rien (vérifié dans system-SWI68 et le
 * service des réglages SWI165). Juger la réussite sur une valeur rendue la notait TOUJOURS en échec
 * (« AebMode=2 → false » à chaque profil), alors que la commande passait.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AebModeVsmTest {

    /** Gestionnaire des réglages véhicule de la voiture : une commande `void`, comme sur SWI68. */
    class FauxVsm {
        val modes = mutableListOf<Int>()
        fun setFcwAutoBrakeMode(mode: Int) { modes += mode }
    }

    /** La même, refusée par la voiture. */
    class VsmQuiRefuse {
        fun setFcwAutoBrakeMode(@Suppress("UNUSED_PARAMETER") mode: Int) { throw IllegalStateException("refus") }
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

    @Test
    fun `SWI68 - la commande sans retour executee compte comme une reussite`() {
        val vsm = FauxVsm()
        preparer(FirmwareInfo.Gen.SWI68, vsm)

        assertTrue(MG4Hardware.setAebMode(AebMode.ALARM_BRAKE))
        assertTrue(MG4Hardware.setAebMode(AebMode.ALARM))
        assertEquals(listOf(2, 1), vsm.modes)
    }

    @Test
    fun `SWI165 - meme gestionnaire, meme regle`() {
        val vsm = FauxVsm()
        preparer(FirmwareInfo.Gen.SWI165, vsm)

        assertTrue(MG4Hardware.setAebMode(AebMode.ALARM_BRAKE))
        assertEquals(listOf(2), vsm.modes)
    }

    @Test
    fun `SWI68 - un refus de la voiture reste un echec`() {
        preparer(FirmwareInfo.Gen.SWI68, VsmQuiRefuse())
        assertFalse(MG4Hardware.setAebMode(AebMode.ALARM_BRAKE))
    }

    @Test
    fun `SWI68 - sans gestionnaire, echec`() {
        preparer(FirmwareInfo.Gen.SWI68, null)
        assertFalse(MG4Hardware.setAebMode(AebMode.ALARM_BRAKE))
    }
}
