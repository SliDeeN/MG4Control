package com.mg4.control.hardware

import com.mg4.control.model.ClimateTemp
import com.mg4.control.util.FirmwareInfo
import com.saicmotor.carapi.constant.CarModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Issue #325 : sur A9, la plage de consigne vient du modèle de la voiture, comme dans l'application
 * clim d'origine, et LO / HI s'écrivent et se lisent en x,5 °C.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class A9ClimateTempTest {

    /** Client clim A9 : consigne en Float, comme `CarHvacClient`. */
    class FauxHvac {
        var consigne = 22f
        val ecrits = mutableListOf<Float>()
        fun getDriverTemperature(): Float = consigne
        fun setDriverTemperature(t: Float) { ecrits += t; consigne = t }
    }

    private val hvac = FauxHvac()

    private fun poser(cible: Class<*>, champ: String, valeur: Any?) {
        cible.getDeclaredField(champ).apply { isAccessible = true }.set(null, valeur)
    }

    private fun preparer(seizeATrente: Boolean?) {
        CarModel.seizeATrente = seizeATrente
        CarModel.appels = 0
        poser(FirmwareInfo::class.java, "cached", FirmwareInfo.Gen.SWI69)
        // Le chargeur de classes du lanceur, d'où vient CarModel : ici celui des tests.
        poser(MG4Hardware::class.java, "sVsm", this)
        poser(MG4Hardware::class.java, "sCarHvacA9", hvac)
    }

    @Before fun avant() = MG4Hardware.oublierPlageA9()

    @After
    fun nettoyer() {
        poser(FirmwareInfo::class.java, "cached", null)
        poser(MG4Hardware::class.java, "sVsm", null)
        poser(MG4Hardware::class.java, "sCarHvacA9", null)
        MG4Hardware.oublierPlageA9()
        ClimateTemp.bornesConnues = null
    }

    @Test
    fun `voiture 16-30 - bornes LO 15 et HI 31`() {
        preparer(seizeATrente = true)
        val s = MG4Hardware.getClimateState()!!
        assertEquals(15, s.tempMin)
        assertEquals(31, s.tempMax)
        assertEquals(15..31, ClimateTemp.bornesConnues)
    }

    @Test
    fun `voiture 18-32 - bornes LO 17 et HI 33`() {
        preparer(seizeATrente = false)
        val s = MG4Hardware.getClimateState()!!
        assertEquals(17, s.tempMin)
        assertEquals(33, s.tempMax)
    }

    @Test
    fun `lanceur sans la methode (SWI131) - 18-32`() {
        preparer(seizeATrente = null)
        val s = MG4Hardware.getClimateState()!!
        assertEquals(17..33, s.tempMin..s.tempMax)
    }

    @Test
    fun `HI et LO ecrits comme l'application d'origine`() {
        preparer(seizeATrente = true)
        MG4Hardware.setClimateTemp(31)
        MG4Hardware.setClimateTemp(15)
        MG4Hardware.setClimateTemp(21)
        assertEquals(listOf(30.5f, 15.5f, 21f), hvac.ecrits)
    }

    @Test
    fun `HI lu en 30,5 revient a 31`() {
        preparer(seizeATrente = true)
        hvac.consigne = 30.5f
        assertEquals(31, MG4Hardware.getClimateState()!!.tempC)
        assertEquals(31, MG4Hardware.consigneLue())
    }

    @Test
    fun `le modele n'est demande qu'une fois`() {
        preparer(seizeATrente = true)
        MG4Hardware.getClimateState()
        MG4Hardware.getClimateState()
        MG4Hardware.setClimateTemp(20)
        assertEquals(1, CarModel.appels)
    }
}
