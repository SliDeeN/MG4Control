package com.mg4.control.model

import com.google.gson.Gson
import com.mg4.control.util.FirmwareInfo.Gen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Issue #345 : son et vibration du maintien de voie, là où la voiture les propose. */
class LaneWarningsTest {

    private val a9 = listOf(Gen.SWI69, Gen.SWI131, Gen.SWI132)
    private val ancien = listOf(Gen.SWI68, Gen.SWI165, Gen.SWI133)

    @Test
    fun `proposes comme dans la voiture`() {
        for (g in a9 + ancien) {
            assertTrue("$g Alerte", LaneWarnings.offered(g, 2))
            assertFalse("$g coupé", LaneWarnings.offered(g, 1))
            assertFalse("$g illisible", LaneWarnings.offered(g, -1))
            for (mode in listOf(3, 5)) assertEquals("$g mode $mode", g != Gen.SWI133, LaneWarnings.offered(g, mode))
        }
        assertFalse(LaneWarnings.offered(Gen.UNKNOWN, 2))
    }

    @Test
    fun `codes - 1 et 0 sur A9, 2 et 1 ailleurs`() {
        for (g in a9) {
            assertEquals(listOf(true, false, null, null, null), listOf(1, 0, 2, -1, null).map { LaneWarnings.state(g, it) })
            assertEquals(listOf(1, 0), listOf(true, false).map { LaneWarnings.code(g, it) })
        }
        // 0 = indisponible, 3 = réservé.
        for (g in ancien) {
            assertEquals(listOf(true, false, null, null, null), listOf(2, 1, 0, 3, null).map { LaneWarnings.state(g, it) })
            assertEquals(listOf(2, 1), listOf(true, false).map { LaneWarnings.code(g, it) })
        }
    }

    private fun ancienProfil(elk: Int, champs: String = ""): DrivingProfile =
        Gson().fromJson("""{"id":"p","name":"P","driveMode":"NORMAL","regenLevel":"MEDIUM","elkMode":$elk$champs}""", DrivingProfile::class.java)

    @Test
    fun `profil d avant - ecrit exactement ce qu il ecrivait`() {
        // SWI68/165/69/131 : le son, toujours (même maintien de voie coupé ou non réglé) ; jamais la vibration.
        for (g in listOf(Gen.SWI68, Gen.SWI165, Gen.SWI69, Gen.SWI131)) for (elk in listOf(0, 1, 2, 5)) for (son in listOf(true, false)) {
            val p = ancienProfil(elk, ""","soundWarning":$son""")
            assertEquals("$g $elk", son, p.writesLaneSound(g))
            assertNull("$g $elk", p.writesLaneVibration(g))
        }
        // SWI132 : les deux, si le maintien de voie est actif.
        val p132 = { elk: Int -> ancienProfil(elk, ""","lasAudibleWarning":false,"lasVibrationReminder":true""") }
        assertEquals(false to true, p132(2).run { writesLaneSound(Gen.SWI132) to writesLaneVibration(Gen.SWI132) })
        for (elk in listOf(0, 1)) assertEquals(null to null, p132(elk).run { writesLaneSound(Gen.SWI132) to writesLaneVibration(Gen.SWI132) })
        // SWI133 : ces réglages n'existaient pas.
        assertEquals(null to null, ancienProfil(2).run { writesLaneSound(Gen.SWI133) to writesLaneVibration(Gen.SWI133) })
    }

    @Test
    fun `profil d avant - l editeur part de ce qu il contenait`() {
        val p = ancienProfil(2, ""","soundWarning":true,"lasAudibleWarning":false,"lasVibrationReminder":true""")
        assertEquals(true to null, p.laneSoundChoice(Gen.SWI68) to p.laneVibrationChoice(Gen.SWI68))
        assertEquals(false to true, p.laneSoundChoice(Gen.SWI132) to p.laneVibrationChoice(Gen.SWI132))
        assertEquals(null to null, p.laneSoundChoice(Gen.SWI133) to p.laneVibrationChoice(Gen.SWI133))
    }

    @Test
    fun `profil enregistre depuis - ON, OFF ou inchange, seulement si le mode le permet`() {
        val p = DrivingProfile(name = "P", driveMode = DriveMode.NORMAL, regenLevel = RegenLevel.MEDIUM, elkMode = 2,
            soundWarning = true, laneChosen = true, laneSound = false, laneVibration = true)
        for (g in a9 + ancien) assertEquals("$g", false to true, p.writesLaneSound(g) to p.writesLaneVibration(g))
        val inchange = p.copy(laneSound = null, laneVibration = null)
        for (g in a9 + ancien) assertEquals("$g", null to null, inchange.writesLaneSound(g) to inchange.writesLaneVibration(g))
        // Maintien d'urgence : la voiture ne les a pas sur SWI133 ; le choix reste dans le profil.
        val urgence = p.copy(elkMode = 5)
        assertEquals(null to null, urgence.writesLaneSound(Gen.SWI133) to urgence.writesLaneVibration(Gen.SWI133))
        assertEquals(false, urgence.laneSoundChoice(Gen.SWI133))
        assertEquals(false to true, urgence.writesLaneSound(Gen.SWI68) to urgence.writesLaneVibration(Gen.SWI68))
        for (g in a9 + ancien) p.copy(elkMode = 1).let { assertEquals(null to null, it.writesLaneSound(g) to it.writesLaneVibration(g)) }
    }

    @Test
    fun `page Securite coupee - rien`() {
        val p = DrivingProfile(name = "P", driveMode = DriveMode.NORMAL, regenLevel = RegenLevel.MEDIUM, elkMode = 2,
            safetyEnabled = false, soundWarning = true, laneChosen = true, laneSound = true, laneVibration = true)
        for (q in listOf(p, p.copy(laneChosen = null))) for (g in a9 + ancien)
            assertEquals(null to null, q.writesLaneSound(g) to q.writesLaneVibration(g))
    }
}
