package com.mg4.control.hardware

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.util.FirmwareInfo
import com.mg4.control.util.SetpointOffsetSetting
import com.saicmotor.carapi.constant.CarModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Décalage de la consigne (2026-12-18) : appliqué une seule fois, là où la consigne est lue et écrite,
 * pour que tout MG4Control (écrans, profils, pré-climatisation, automatisations, API, ABRP) montre la
 * température voulue pendant que la voiture reçoit la consigne décalée.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SetpointOffsetHardwareTest {

    /** Ancien SDK (SWI133) : bornes et consigne en entiers, lues sur la voiture. */
    class FauxAc {
        var consigne = 25
        val ecrits = mutableListOf<Int>()
        fun getMinTemp(): Int = 15
        fun getMaxTemp(): Int = 31
        fun getDrvTemp(): Int = consigne
        fun setDrvTemp(t: Int) { ecrits += t; consigne = t }
    }

    /** A9 : consigne en Float. */
    class FauxHvacA9 {
        var consigne = 25f
        val ecrits = mutableListOf<Float>()
        fun getDriverTemperature(): Float = consigne
        fun setDriverTemperature(t: Float) { ecrits += t; consigne = t }
    }

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    private fun poser(cible: Class<*>, champ: String, valeur: Any?) {
        cible.getDeclaredField(champ).apply { isAccessible = true }.set(null, valeur)
    }

    @Before fun avant() {
        poser(MG4Hardware::class.java, "sAppContext", ctx)
        MG4Hardware.oublierPlageA9()
    }

    @After fun apres() {
        SetpointOffsetSetting.set(ctx, 0)
        listOf("sAirCondition", "sCarHvacA9", "sVsm", "sAppContext").forEach { poser(MG4Hardware::class.java, it, null) }
        poser(FirmwareInfo::class.java, "cached", null)
        MG4Hardware.oublierPlageA9()
    }

    @Test
    fun `ancien SDK - +5 montre 20 quand la voiture est a 25, et ecrit 25 pour 20`() {
        val ac = FauxAc()
        poser(FirmwareInfo::class.java, "cached", FirmwareInfo.Gen.SWI133)
        poser(MG4Hardware::class.java, "sAirCondition", ac)
        SetpointOffsetSetting.set(ctx, 5)
        val s = MG4Hardware.getClimateState()!!
        assertEquals(20, s.tempC)
        assertEquals(10..26, s.tempMin..s.tempMax)
        assertEquals(20, MG4Hardware.consigneLue())
        MG4Hardware.setClimateTemp(22)
        assertEquals(listOf(27), ac.ecrits)
    }

    @Test
    fun `sans decalage, rien ne change`() {
        val ac = FauxAc()
        poser(FirmwareInfo::class.java, "cached", FirmwareInfo.Gen.SWI133)
        poser(MG4Hardware::class.java, "sAirCondition", ac)
        val s = MG4Hardware.getClimateState()!!
        assertEquals(25, s.tempC)
        assertEquals(15..31, s.tempMin..s.tempMax)
        MG4Hardware.setClimateTemp(22)
        assertEquals(listOf(22), ac.ecrits)
    }

    @Test
    fun `A9 - le decalage s'ajoute, LOW et HIGH restent les bornes de la voiture`() {
        val hvac = FauxHvacA9()
        CarModel.seizeATrente = true
        poser(FirmwareInfo::class.java, "cached", FirmwareInfo.Gen.SWI69)
        poser(MG4Hardware::class.java, "sVsm", this)
        poser(MG4Hardware::class.java, "sCarHvacA9", hvac)
        SetpointOffsetSetting.set(ctx, 5)
        val s = MG4Hardware.getClimateState()!!
        assertEquals(20, s.tempC)
        assertEquals(10..26, s.tempMin..s.tempMax)
        MG4Hardware.setClimateTemp(20)
        MG4Hardware.setClimateTemp(26)   // HIGH affiché = HIGH de la voiture
        MG4Hardware.setClimateTemp(10)   // LOW affiché = LOW de la voiture
        assertEquals(listOf(25f, 30.5f, 15.5f), hvac.ecrits)
    }
}
