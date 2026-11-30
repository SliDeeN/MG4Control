package com.mg4.control.hardware

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.backup.SettingsBackup
import com.mg4.control.model.HeatEquipment
import com.mg4.control.model.HeatEquipment.Seats
import com.mg4.control.model.QuickTile
import com.mg4.control.model.RuleSignal
import com.mg4.control.service.QuickTiles
import com.mg4.control.ui.AndroidRuleWords
import com.mg4.control.ui.InfoIcons
import com.mg4.control.util.FirmwareInfo
import com.mg4.control.util.FirmwareInfo.Gen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Chauffages du SWI69 : seulement ce que la voiture déclare ; ailleurs, rien ne change (2026-11-30). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class HeatEquipmentReaderTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val complet = HeatEquipment(Seats.LEVELS, true)

    @Before
    @After
    fun neuf() {
        HeatEquipmentReader.current = HeatEquipment.NONE
        ctx.getSharedPreferences("mg4_heat", 0).edit().clear().commit()
        ctx.getSharedPreferences("mg4_settings", 0).edit().remove("forced_firmware_gen").commit()
    }

    private fun sur(gen: Gen, e: HeatEquipment = HeatEquipment.NONE) {
        FirmwareInfo.forceGeneration(ctx, gen)
        HeatEquipmentReader.current = e
    }

    @Test
    fun `SWI69 suit l'equipement declare, sieges et volant separement`() {
        for (s in Seats.entries) for (v in listOf(false, true)) {
            sur(Gen.SWI69, HeatEquipment(s, v))
            assertEquals("$s", s != Seats.NONE, FirmwareInfo.hasSeatHeat())
            assertEquals("$v", v, FirmwareInfo.hasSteeringHeat())
            assertEquals(s != Seats.NONE || v, FirmwareInfo.hasHeatFeatures())
            assertEquals(s == Seats.ON_OFF, FirmwareInfo.seatHeatOnOff())
            assertTrue(FirmwareInfo.heatNeedsChoice())
        }
    }

    @Test
    fun `les autres firmwares ne regardent pas l'equipement declare`() {
        for (e in listOf(HeatEquipment.NONE, complet, HeatEquipment(Seats.ON_OFF, false))) for (gen in Gen.entries) {
            if (gen == Gen.SWI69) continue
            sur(gen, e)
            val attendu = gen == Gen.SWI133 || gen == Gen.SWI68 || gen == Gen.SWI165
            assertEquals("$gen", attendu, FirmwareInfo.hasSeatHeat())
            assertEquals("$gen", attendu, FirmwareInfo.hasSteeringHeat())
            assertEquals("$gen", attendu, FirmwareInfo.hasHeatFeatures())
            assertFalse("$gen", FirmwareInfo.seatHeatOnOff())
            assertFalse("$gen", FirmwareInfo.heatNeedsChoice())
        }
    }

    @Test
    fun `jamais lu, une SWI69 n'a aucun chauffage`() {
        FirmwareInfo.forceGeneration(ctx, Gen.SWI69)
        HeatEquipmentReader.load(ctx)
        assertFalse(FirmwareInfo.hasHeatFeatures())
        assertFalse("voiture non connectée", HeatEquipmentReader.refresh(ctx))
        assertFalse(FirmwareInfo.hasHeatFeatures())
    }

    @Test
    fun `ce qui a ete lu est garde au demarrage suivant`() {
        HeatEquipmentReader.keep(ctx, 4, 0)
        assertEquals(complet, HeatEquipmentReader.current)
        HeatEquipmentReader.current = HeatEquipment.NONE
        FirmwareInfo.initWithContext(ctx)
        assertEquals(complet, HeatEquipmentReader.current)
    }

    @Test
    fun `une relecture illisible n'efface rien, une relecture differente corrige`() {
        HeatEquipmentReader.keep(ctx, 4, 0)
        HeatEquipmentReader.keep(ctx, null, null)
        assertEquals(complet, HeatEquipmentReader.current)
        HeatEquipmentReader.keep(ctx, null, 1)
        assertEquals(HeatEquipment(Seats.LEVELS, false), HeatEquipmentReader.current)
        HeatEquipmentReader.keep(ctx, 2, 1)
        assertEquals(HeatEquipment.NONE, HeatEquipmentReader.current)
    }

    @Test
    fun `l'equipement d'une voiture ne part pas dans les sauvegardes`() {
        assertFalse("mg4_heat" in SettingsBackup.FICHIERS)
    }

    @Test
    fun `tuiles, informations et mots suivent l'equipement`() {
        sur(Gen.SWI69, HeatEquipment(Seats.ON_OFF, false))
        assertTrue(QuickTiles.disponible(QuickTile.SEAT_LEFT))
        assertFalse(QuickTiles.disponible(QuickTile.STEERING_HEAT))
        assertEquals(listOf(0, 3), QuickTiles.options(QuickTile.SEAT_LEFT).map { it.valeur })
        assertTrue(InfoIcons.readable(RuleSignal.SEAT_HEAT_RIGHT))
        assertFalse(InfoIcons.readable(RuleSignal.STEERING_HEAT))
        assertEquals(ctx.getString(R.string.climate_on), AndroidRuleWords(ctx).seatLevel(3))
        sur(Gen.SWI69, HeatEquipment(Seats.NONE, true))
        assertFalse(QuickTiles.disponible(QuickTile.SEAT_LEFT))
        assertTrue(QuickTiles.disponible(QuickTile.STEERING_HEAT))
        sur(Gen.SWI69, complet)
        assertEquals(listOf(0, 1, 2, 3), QuickTiles.options(QuickTile.SEAT_LEFT).map { it.valeur })
        assertEquals(ctx.getString(R.string.rule_level_high), AndroidRuleWords(ctx).seatLevel(3))
    }
}
