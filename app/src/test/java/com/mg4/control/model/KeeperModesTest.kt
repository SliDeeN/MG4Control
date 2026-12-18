package com.mg4.control.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.util.PreClimateSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Garde-voiture, réglages par mode et « Avancés » (2026-12-09). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class KeeperModesTest {

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val prefs get() = ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE)
    private val base = PreClimateRequest(PreClimateMode.NOW, 60, 0, 30, 1, 30, 21, 4)

    @Before fun vider() { prefs.edit().clear().commit() }

    @Test
    fun `le mode d une demande`() {
        assertEquals(KeeperMode.WARM, KeeperMode.of(base))
        assertEquals(KeeperMode.DOG, KeeperMode.of(base.copy(dog = true)))
        assertEquals(KeeperMode.WATCH, KeeperMode.of(base.copy(surveillance = true)))
        assertEquals(KeeperMode.CAMP, KeeperMode.of(base.copy(camping = CampingConfig())))
    }

    @Test
    fun `jamais vus - les réglages partent des anciens réglages communs de la page`() {
        prefs.edit().putInt("preclim_lock_s", 45).putInt("preclim_min_soc", 25)
            .putString("preclim_screen_mode", "OFF").putBoolean("preclim_surv_follows_screen", false)
            .putBoolean("preclim_dashcam_auto", false).putBoolean("preclim_surv_deterrent_alert", false).commit()
        val pre = PreClimateSettings.keeper(ctx, KeeperMode.WARM)
        assertEquals(45, pre.delayS)
        assertEquals(25, pre.minSoc)
        assertEquals(PreClimateScreenMode.OFF, pre.screen)
        assertFalse(pre.advanced)
        val surv = PreClimateSettings.keeper(ctx, KeeperMode.WATCH)
        // La surveillance ne suivait pas l'écran de la page : allumé.
        assertEquals(PreClimateScreenMode.NORMAL, surv.screen)
        assertFalse(surv.record)
        assertFalse(surv.deterrent)
        assertEquals(45, PreClimateSettings.keeper(ctx, KeeperMode.DOG).delayS)
    }

    @Test
    fun `chaque mode retient les siens`() {
        val chien = PreClimateSettings.keeper(ctx, KeeperMode.DOG).copy(advanced = true, delayS = 60, minSoc = 35,
            climate = KeeperClimate(auto = true, airMask = AirFlow.WINDSHIELD, ac = false, recirc = 0))
        PreClimateSettings.saveKeeper(ctx, KeeperMode.DOG, chien)
        assertEquals(chien, PreClimateSettings.keeper(ctx, KeeperMode.DOG))
        // Les autres modes n'ont pas bougé.
        assertFalse(PreClimateSettings.keeper(ctx, KeeperMode.WARM).advanced)
        assertEquals(PreClimatePlan.DEFAULT_LOCK_S, PreClimateSettings.keeper(ctx, KeeperMode.WATCH).delayS)
    }

    @Test
    fun `clim avancée - seulement pré-climatisation et chien, et seulement cochée`() {
        val c = KeeperModeConfig(advanced = true)
        assertTrue(c.appliesClimate(KeeperMode.WARM))
        assertTrue(c.appliesClimate(KeeperMode.DOG))
        assertFalse(c.appliesClimate(KeeperMode.WATCH))
        assertFalse(c.copy(advanced = false).appliesClimate(KeeperMode.DOG))
    }

    @Test
    fun `surveillance - clim coupée d office, allumée seulement si on l a choisie en avancé`() {
        assertFalse(PreClimateSettings.keeper(ctx, KeeperMode.WATCH).climateOn)
        val c = KeeperModeConfig(advanced = true, climateOn = true)
        assertTrue(c.appliesClimate(KeeperMode.WATCH))
        assertFalse(c.copy(advanced = false).appliesClimate(KeeperMode.WATCH))
        assertFalse(c.copy(climateOn = false).appliesClimate(KeeperMode.WATCH))
        PreClimateSettings.saveKeeper(ctx, KeeperMode.WATCH, c)
        assertTrue(PreClimateSettings.keeper(ctx, KeeperMode.WATCH).climateOn)
    }

    @Test
    fun `une demande dit si sa clim est coupée`() {
        assertFalse(base.climateOff)
        assertTrue(base.copy(surveillance = true).climateOff)
        assertFalse(base.copy(surveillance = true, survClimate = true).climateOff)
    }

    @Test
    fun `écran toujours allumé en mode chien, vidéo du chien seulement en avancé`() {
        val c = KeeperModeConfig(screen = PreClimateScreenMode.OFF, record = true)
        assertEquals(PreClimateScreenMode.NORMAL, c.screenFor(KeeperMode.DOG))
        assertEquals(PreClimateScreenMode.OFF, c.screenFor(KeeperMode.WATCH))
        assertTrue(c.records(KeeperMode.WATCH))
        assertFalse(c.records(KeeperMode.DOG))
        assertTrue(c.copy(advanced = true).records(KeeperMode.DOG))
        assertFalse(c.records(KeeperMode.WARM))
    }

    @Test
    fun `vidéo de la pré-climatisation - en avancé seulement, comme le mode chien`() {
        val c = KeeperModeConfig(record = true)
        assertFalse(c.records(KeeperMode.WARM))
        assertTrue(c.copy(advanced = true).records(KeeperMode.WARM))
        assertFalse(c.copy(advanced = true, record = false).records(KeeperMode.WARM))
    }

    @Test
    fun `sens de l air - le dernier bouton reste allumé, le dégivrage arrière se bascule librement`() {
        val c = KeeperClimate(airMask = AirFlow.FACE)
        assertEquals(c, c.toggleAir(AirFlow.FACE))
        assertEquals(AirFlow.FACE or AirFlow.FEET, c.toggleAir(AirFlow.FEET).airMask)
        assertEquals(AirFlow.FACE or AirFlow.REAR_DEFROST, c.toggleAir(AirFlow.REAR_DEFROST).airMask)
        assertEquals(AirFlow.REAR_DEFROST or AirFlow.FEET, KeeperClimate(airMask = AirFlow.REAR_DEFROST).normalized().airMask)
    }
}
