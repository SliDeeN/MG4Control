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
    }

    /** Les mêmes commandes, refusées par la voiture. */
    @Suppress("UNUSED_PARAMETER")
    class QuiRefuse {
        fun setLaneKeepingAsstMode(v: Int) { throw IllegalStateException("refus") }
        fun setLaneKeepingAsstSen(v: Int) { throw IllegalStateException("refus") }
        fun setLasMode(v: Int) { throw IllegalStateException("refus") }
        fun setLasSensitivity(v: Int) { throw IllegalStateException("refus") }
        fun setLasWarningSound(v: Int) { throw IllegalStateException("refus") }
        fun setLaneKeepingWarningSound(v: Int) { throw IllegalStateException("refus") }
        fun setLaneKeepingVibration(v: Int) { throw IllegalStateException("refus") }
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
        poser(MG4Hardware::class.java, "sVsm133", null)
        poser(MG4Hardware::class.java, "sAppContext", null)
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

    // ── Avertissement sonore et vibration (issue #345) ───────────────────────

    /** La voiture garde ce qu'on lui écrit ; [brut] = valeur de départ des deux réglages. */
    @Suppress("unused")
    open class Vsm345(@Volatile var son: Int, @Volatile var vib: Int, @Volatile var tsr: Int = 0) {
        val appels = java.util.Collections.synchronizedList(mutableListOf<String>())
        open fun setLaneKeepingAsstMode(v: Int) { appels += "mode=$v" }
        fun setLaneKeepingAsstSen(v: Int) { appels += "sen=$v" }
        fun setLasMode(v: Int) { appels += "mode=$v" }
        fun setLasSensitivity(v: Int) { appels += "sen=$v" }
        fun getLaneKeepingWarningSound(): Int = son
        fun setLaneKeepingWarningSound(v: Int) { son = v; appels += "son=$v" }
        fun getLaneKeepingVibration(): Int = vib
        fun setLaneKeepingVibration(v: Int) { vib = v; appels += "vib=$v" }
        fun getLasWarningSound(): Int = son
        fun setLasWarningSound(v: Int) { son = v; appels += "son=$v" }
        fun getLasWarningVibration(): Int = vib
        fun setLasWarningVibration(v: Int) { vib = v; appels += "vib=$v" }
        fun getSpeedAsstSlifWarning(): Int = tsr
        fun setSpeedAsstSlifWarning(v: Int) { tsr = v }
    }

    /** Avec un mode lisible : ce que la voiture propose en dépend. */
    class Vsm345WithMode(@Volatile var mode: Int, on: Int) : Vsm345(son = on, vib = on) {
        fun getLaneKeepingAsstMode(): Int = mode
        override fun setLaneKeepingAsstMode(v: Int) { mode = v }
        fun getLasMode(): Int = mode
    }

    private fun preparer345(gen: FirmwareInfo.Gen, vsm: Any?) {
        if (gen == FirmwareInfo.Gen.SWI133) { preparer(gen, null); poser(MG4Hardware::class.java, "sVsm133", vsm) }
        else preparer(gen, vsm)
    }

    private val a9 = listOf(FirmwareInfo.Gen.SWI69, FirmwareInfo.Gen.SWI131, FirmwareInfo.Gen.SWI132)
    private val ancien = listOf(FirmwareInfo.Gen.SWI68, FirmwareInfo.Gen.SWI165, FirmwareInfo.Gen.SWI133)

    @Test
    fun `son et vibration - lus et ecrits sur chaque firmware`() {
        for (gen in a9 + ancien) {
            val (on, off) = if (gen in a9) 1 to 0 else 2 to 1
            val vsm = Vsm345(son = on, vib = off)
            preparer345(gen, vsm)
            assertEquals(gen.name, true to false, MG4Hardware.laneSound() to MG4Hardware.laneVibration())
            assertTrue(gen.name, MG4Hardware.isSoundWarningOn())
            assertTrue(gen.name, MG4Hardware.setLaneSound(false))
            assertTrue(gen.name, MG4Hardware.setLaneVibration(true))
            assertEquals(gen.name, listOf("son=$off", "vib=$on"), vsm.appels.toList())
            assertEquals(gen.name, false to true, MG4Hardware.laneSound() to MG4Hardware.laneVibration())
        }
    }

    @Test
    fun `son et vibration - indisponible ou illisible = inconnu, refus = echec`() {
        for (gen in ancien) {
            preparer345(gen, Vsm345(son = 0, vib = 0))
            assertEquals(gen.name, null to null, MG4Hardware.laneSound() to MG4Hardware.laneVibration())
        }
        for (gen in a9 + ancien) {
            preparer345(gen, QuiRefuse())
            assertEquals(gen.name, null to null, MG4Hardware.laneSound() to MG4Hardware.laneVibration())
            assertFalse(gen.name, MG4Hardware.setLaneSound(true))
            assertFalse(gen.name, MG4Hardware.setLaneVibration(true))
        }
    }

    @Test
    fun `SWI68 - relire les panneaux ne rallume pas un son coupe`() {
        val vsm = Vsm345(son = 1, vib = 2, tsr = 1)
        preparer(FirmwareInfo.Gen.SWI68, vsm)
        poser(MG4Hardware::class.java, "sAppContext", androidx.test.core.app.ApplicationProvider.getApplicationContext())
        // Déjà actifs, puis jamais coupés par MG4Control : aucune valeur sauvegardée à remettre.
        assertTrue(MG4Hardware.setTsrMode(true))
        assertEquals(1, vsm.son)
        vsm.tsr = 0
        assertTrue(MG4Hardware.setTsrMode(true))
        assertEquals(1, vsm.son)
        // Coupés avec le son allumé, puis son coupé par l'utilisateur : son choix tient.
        MG4Hardware.setLaneSound(true)
        assertTrue(MG4Hardware.setTsrMode(false))
        MG4Hardware.setLaneSound(false)
        assertTrue(MG4Hardware.setTsrMode(true))
        assertEquals(1, vsm.son)
        // La voiture change le son en rallumant les panneaux : la valeur d'avant revient.
        MG4Hardware.setLaneSound(true)
        assertTrue(MG4Hardware.setTsrMode(false))
        vsm.son = 1
        assertTrue(MG4Hardware.setTsrMode(true))
        assertEquals(2, vsm.son)
    }

    private fun profil(elk: Int, chosen: Boolean?, son: Boolean? = null, vib: Boolean? = null, ancienSon: Boolean = false) =
        com.mg4.control.model.DrivingProfile(name = "P", driveMode = com.mg4.control.model.DriveMode.NORMAL,
            regenLevel = com.mg4.control.model.RegenLevel.MEDIUM, elkMode = elk, elkSensitivity = 2, soundWarning = ancienSon,
            laneChosen = chosen, laneSound = son, laneVibration = vib)

    private fun appliquer(p: com.mg4.control.model.DrivingProfile) =
        com.mg4.control.profile.ProfileApplier.applyLaneAssist(p)

    @Test
    fun `profil - le mode d abord, puis le son et la vibration`() {
        for (gen in a9 + ancien) {
            val (on, off) = if (gen in a9) 1 to 0 else 2 to 1
            val vsm = Vsm345(son = on, vib = off)
            preparer345(gen, vsm)
            appliquer(profil(2, true, son = false, vib = true))
            assertEquals(gen.name, listOf("mode=2", "sen=2", "son=$off", "vib=$on"), vsm.appels.toList())
        }
    }

    @Test
    fun `profil - inchange n ecrit rien, SWI133 hors Alerte non plus`() {
        val vsm = Vsm345(son = 2, vib = 2)
        preparer345(FirmwareInfo.Gen.SWI68, vsm)
        appliquer(profil(5, true))
        assertEquals(listOf("mode=5", "sen=2"), vsm.appels.toList())
        val v133 = Vsm345(son = 2, vib = 2)
        preparer345(FirmwareInfo.Gen.SWI133, v133)
        appliquer(profil(5, true, son = false, vib = false))
        assertEquals(listOf("mode=5", "sen=2"), v133.appels.toList())
    }

    @Test
    fun `profil d avant sur SWI68 - le son part encore, meme sans maintien de voie regle`() {
        val vsm = Vsm345(son = 2, vib = 2)
        preparer(FirmwareInfo.Gen.SWI68, vsm)
        appliquer(profil(0, null, ancienSon = false))
        assertEquals(listOf("son=1"), vsm.appels.toList())
    }
}
