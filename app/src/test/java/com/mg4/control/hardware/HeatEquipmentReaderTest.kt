package com.mg4.control.hardware

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.backup.SettingsBackup
import com.mg4.control.model.HeatEquipment.Bytes
import com.mg4.control.model.HeatEquipment.Family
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

/** Chauffages : seulement ce que la voiture déclare, sur tous les firmwares (2026-11-30). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class HeatEquipmentReaderTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val a9 = listOf(Gen.SWI69, Gen.SWI131, Gen.SWI132)
    private val ancien = listOf(Gen.SWI133, Gen.SWI68, Gen.SWI165)

    @Before
    @After
    fun neuf() {
        HeatEquipmentReader.bytes = Bytes()
        ctx.getSharedPreferences("mg4_heat", 0).edit().clear().commit()
        ctx.getSharedPreferences("mg4_settings", 0).edit().remove("forced_firmware_gen").commit()
    }

    private fun sur(gen: Gen, b: Bytes = Bytes()) {
        FirmwareInfo.forceGeneration(ctx, gen)
        HeatEquipmentReader.bytes = b
    }

    @Test
    fun `A9 suit l'equipement declare, sieges et volant separement`() {
        for (gen in a9) for (s in listOf(1, 2, 4)) for (v in listOf(0, 1)) {
            sur(gen, Bytes(s, v))
            assertEquals("$gen $s", s != 2, FirmwareInfo.hasSeatHeat())
            assertEquals("$gen $v", v == 0, FirmwareInfo.hasSteeringHeat())
            assertEquals("$gen $s $v", s != 2 || v == 0, FirmwareInfo.hasHeatFeatures())
            assertEquals("$gen $s", s == 1, FirmwareInfo.seatHeatOnOff())
            assertTrue("$gen", FirmwareInfo.heatNeedsChoice())
        }
    }

    @Test
    fun `jamais lu, un A9 n'a aucun chauffage et un ancien SDK les garde tous`() {
        for (gen in a9) {
            sur(gen)
            assertFalse("$gen", FirmwareInfo.hasHeatFeatures())
        }
        for (gen in ancien) {
            sur(gen)
            assertTrue("$gen", FirmwareInfo.hasSeatHeat() && FirmwareInfo.hasSteeringHeat())
        }
        sur(Gen.UNKNOWN)
        assertFalse(FirmwareInfo.hasHeatFeatures())
    }

    @Test
    fun `ancien SDK, chaque chauffage ne disparait que declare absent`() {
        for (gen in ancien) {
            sur(gen, Bytes(seats = 2, wheel = 1, keys = 0))
            assertFalse("$gen", FirmwareInfo.hasSeatHeat())
            assertTrue("$gen", FirmwareInfo.hasSteeringHeat())
            sur(gen, Bytes(seats = 1, wheel = 1, keys = 1))
            assertTrue("$gen", FirmwareInfo.hasSeatHeat())
            assertFalse("$gen", FirmwareInfo.hasSteeringHeat())
            assertFalse("jamais allumé / éteint", FirmwareInfo.seatHeatOnOff())
            assertFalse("profils inchangés", FirmwareInfo.heatNeedsChoice())
            sur(gen, Bytes(seats = 2, keys = 1))
            assertFalse("$gen", FirmwareInfo.hasHeatFeatures())
        }
    }

    @Test
    fun `chaque firmware a sa famille, SWI173 sans volant`() {
        for (gen in ancien) assertEquals(Family.OLD_SDK, FirmwareInfo.heatFamily(gen, "$gen-29176-1300R36"))
        for (gen in a9) assertEquals(Family.A9, FirmwareInfo.heatFamily(gen, "$gen-29958-1100R45"))
        assertEquals(Family.A9_NO_WHEEL, FirmwareInfo.heatFamily(Gen.SWI131, "SWI173-29958-1100R08"))
        assertEquals(Family.OLD_SDK, FirmwareInfo.heatFamily(Gen.SWI68, "DBI68-29558-1X00RXX-20250530"))
        assertEquals("mode forcé", Family.A9, FirmwareInfo.heatFamily(Gen.SWI131, null))
        assertEquals(Family.NONE, FirmwareInfo.heatFamily(Gen.UNKNOWN, "PPR1.180610.011"))
    }

    @Test
    fun `ce qui a ete lu est garde au demarrage suivant`() {
        HeatEquipmentReader.keep(ctx, Bytes(4, 0, 1))
        HeatEquipmentReader.bytes = Bytes()
        FirmwareInfo.initWithContext(ctx)
        assertEquals(Bytes(4, 0, 1), HeatEquipmentReader.bytes)
    }

    @Test
    fun `une relecture illisible n'efface rien, une relecture differente corrige`() {
        HeatEquipmentReader.keep(ctx, Bytes(4, 0, 0))
        HeatEquipmentReader.keep(ctx, Bytes())
        assertEquals(Bytes(4, 0, 0), HeatEquipmentReader.bytes)
        HeatEquipmentReader.keep(ctx, Bytes(wheel = 1))
        assertEquals(Bytes(4, 1, 0), HeatEquipmentReader.bytes)
        HeatEquipmentReader.keep(ctx, Bytes(2, 1, 1))
        assertEquals(Bytes(2, 1, 1), HeatEquipmentReader.bytes)
    }

    @Test
    fun `voiture non connectee, rien n'est lu et l'essai est a refaire`() {
        for (gen in a9 + ancien) {
            sur(gen)
            assertFalse("$gen", HeatEquipmentReader.refresh(ctx))
            assertEquals("$gen", Bytes(), HeatEquipmentReader.bytes)
        }
        sur(Gen.UNKNOWN)
        assertTrue("firmware inconnu : rien à lire", HeatEquipmentReader.refresh(ctx))
    }

    @Test
    fun `la lecture est complete avec les octets de la famille, pas les autres`() {
        assertTrue(HeatEquipmentReader.complete(Family.A9, Bytes(4, 0, null)))
        assertFalse(HeatEquipmentReader.complete(Family.A9, Bytes(4, null, 0)))
        assertTrue(HeatEquipmentReader.complete(Family.A9_NO_WHEEL, Bytes(4, 0, null)))
        assertTrue(HeatEquipmentReader.complete(Family.OLD_SDK, Bytes(4, null, 0)))
        assertFalse(HeatEquipmentReader.complete(Family.OLD_SDK, Bytes(null, 0, 0)))
        assertTrue(HeatEquipmentReader.complete(Family.NONE, Bytes()))
    }

    @Test
    fun `l'equipement d'une voiture ne part pas dans les sauvegardes`() {
        assertFalse("mg4_heat" in SettingsBackup.FICHIERS)
    }

    @Test
    fun `tuiles, informations et mots suivent l'equipement`() {
        sur(Gen.SWI69, Bytes(1, 1))
        assertTrue(QuickTiles.disponible(QuickTile.SEAT_LEFT))
        assertFalse(QuickTiles.disponible(QuickTile.STEERING_HEAT))
        assertEquals(listOf(0, 3), QuickTiles.options(QuickTile.SEAT_LEFT).map { it.valeur })
        assertTrue(InfoIcons.readable(RuleSignal.SEAT_HEAT_RIGHT))
        assertFalse(InfoIcons.readable(RuleSignal.STEERING_HEAT))
        assertEquals(ctx.getString(R.string.climate_on), AndroidRuleWords(ctx).seatLevel(3))
        sur(Gen.SWI133, Bytes(seats = 2))
        assertFalse(QuickTiles.disponible(QuickTile.SEAT_LEFT))
        assertTrue(QuickTiles.disponible(QuickTile.STEERING_HEAT))
        sur(Gen.SWI133, Bytes(seats = 1))
        assertEquals(listOf(0, 1, 2, 3), QuickTiles.options(QuickTile.SEAT_LEFT).map { it.valeur })
        assertEquals(ctx.getString(R.string.rule_level_high), AndroidRuleWords(ctx).seatLevel(3))
    }

    @Test
    fun `une relecture illisible ne recharge pas le fichier par-dessus ce qui est en memoire`() {
        sur(Gen.SWI69, Bytes(4, 0, 0))
        HeatEquipmentReader.keep(ctx, Bytes())
        assertEquals(Bytes(4, 0, 0), HeatEquipmentReader.bytes)
        HeatEquipmentReader.keep(ctx, Bytes(keys = 1))
        assertEquals("seul l'octet lu change", Bytes(4, 0, 1), HeatEquipmentReader.bytes)
    }
}
