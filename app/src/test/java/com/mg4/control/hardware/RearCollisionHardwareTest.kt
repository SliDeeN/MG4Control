package com.mg4.control.hardware

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.model.BubbleInfo
import com.mg4.control.model.ClusterInfo
import com.mg4.control.model.QuickTile
import com.mg4.control.model.RearCollision.State
import com.mg4.control.model.RuleKeys
import com.mg4.control.model.RuleSignal
import com.mg4.control.service.FloatingButtonState
import com.mg4.control.service.QuickTiles
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.ui.InfoIcons
import com.mg4.control.ui.ShortcutCatalog
import com.mg4.control.util.FirmwareInfo
import com.mg4.control.util.FirmwareInfo.Gen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Issue #334 : l'alerte de collision arrière lue et écrite par la voie de chaque firmware, sur une fausse
 * voiture qui range la valeur comme la vraie (écrit 2 = ON, relu 0) ; et proposée partout, ou nulle part.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RearCollisionHardwareTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    /** Ce que garde la voiture : écrit 2 → relu 0 (ON), écrit 1 → relu 1 (OFF). */
    open class Memoire { var rcw = 0; var ecrits = mutableListOf<Int>(); fun poser(v: Int) { ecrits += v; rcw = if (v == 2) 0 else 1 } }

    class VsmAncien(var rda: Int = 0) : Memoire() {
        fun getRearCollisionWarning(): Int = rcw
        fun setRearCollisionWarning(v: Int) = poser(v)
        fun getRearDriveAsstSys(): Int = rda
    }

    class VsmA9(var rda: Int = 1) : Memoire() {
        fun getRcwStatus(): Int = rcw
        fun setRcwStatus(v: Int) = poser(v)
        fun getRdaState(): Int = rda
    }

    class Vpm(var rda: Int = 0) : Memoire() {
        fun getIntProperty(id: Int): Int = when (id) { 0x3030009 -> rcw; 0x3030001 -> rda; else -> -1 }
        fun setIntPropertyRecovery(id: Int, v: Int) { assertEquals(0x3030009, id); poser(v) }
    }

    private fun champ(cible: Class<*>, nom: String, valeur: Any?) {
        cible.getDeclaredField(nom).apply { isAccessible = true }.set(null, valeur)
    }

    private fun voiture(gen: Gen, octet: Int?, service: Any?) {
        champ(FirmwareInfo::class.java, "cached", gen)
        champ(MG4Hardware::class.java, "sVsm", null)
        champ(MG4Hardware::class.java, "sVpm", null)
        champ(MG4Hardware::class.java, if (gen == Gen.SWI133) "sVpm" else "sVsm", service)
        RearCollisionEquipment.code = octet
    }

    @After
    fun nettoyer() {
        voiture(Gen.UNKNOWN, null, null)
        champ(FirmwareInfo::class.java, "cached", null)
    }

    private fun service(gen: Gen, rdaOn: Boolean = true): Memoire = when (gen) {
        Gen.SWI133 -> Vpm(if (rdaOn) 0 else 1)
        Gen.SWI68, Gen.SWI165 -> VsmAncien(if (rdaOn) 0 else 1)
        else -> VsmA9(if (rdaOn) 1 else 0)
    }
    private val octets = mapOf(Gen.SWI133 to 14, Gen.SWI68 to 6, Gen.SWI165 to 6, Gen.SWI69 to 14, Gen.SWI131 to 14, Gen.SWI132 to 14)

    @Test
    fun `chaque firmware - lue, coupee, rallumee, par sa voie`() {
        for ((gen, octet) in octets) {
            val s = service(gen)
            voiture(gen, octet, s)
            assertEquals("$gen", State.ON, MG4Hardware.rearCollisionState())
            assertTrue("$gen", MG4Hardware.setRearCollision(false))
            assertEquals("$gen", State.OFF, MG4Hardware.rearCollisionState())
            assertTrue("$gen", MG4Hardware.setRearCollision(true))
            assertEquals("$gen", State.ON, MG4Hardware.rearCollisionState())
            assertEquals("$gen", listOf(1, 2), s.ecrits)
        }
    }

    @Test
    fun `aide arriere coupee - rien ne s ecrit`() {
        for ((gen, octet) in octets) {
            val s = service(gen, rdaOn = false)
            voiture(gen, octet, s)
            assertEquals("$gen", State.BLOCKED, MG4Hardware.rearCollisionState())
            assertEquals("$gen", false, MG4Hardware.isRearCollisionOn())
            assertFalse("$gen", MG4Hardware.setRearCollision(true))
            assertFalse("$gen", MG4Hardware.setRearCollision(false))
            assertTrue("$gen", s.ecrits.isEmpty())
        }
    }

    private fun presente() = mapOf(
        "raccourci" to ShortcutCatalog.items(ctx).any { it.action == ShortcutAction.REAR_COLLISION_TOGGLE },
        "tuile" to QuickTiles.disponible(QuickTile.REAR_COLLISION),
        "information d'une bulle ou d'une barre" to (RuleSignal.REAR_COLLISION.name in BubbleInfo.choices { InfoIcons.readable(it) }),
        "écran conducteur" to (RuleSignal.REAR_COLLISION.name in ClusterInfo.choices(InfoIcons::readable)),
    )

    @Test
    fun `equipee, proposee partout - pas equipee ou jamais lue, nulle part, et rien ne se lit ni ne s ecrit`() {
        voiture(Gen.SWI69, 14, service(Gen.SWI69))
        assertTrue(presente().toString(), presente().values.all { it })
        for (octet in listOf(3, null)) {
            val s = service(Gen.SWI69)
            voiture(Gen.SWI69, octet, s)
            assertTrue(presente().toString(), presente().values.none { it })
            assertNull(MG4Hardware.isRearCollisionOn())
            assertFalse(MG4Hardware.setRearCollision(false))
            assertTrue(s.ecrits.isEmpty())
        }
    }

    @Test
    fun `tuile et bulle disent l etat de la voiture`() {
        voiture(Gen.SWI68, 6, service(Gen.SWI68))
        assertEquals(1, QuickTiles.lire(QuickTile.REAR_COLLISION))
        assertTrue(QuickTiles.ecrire(QuickTile.REAR_COLLISION, 0))
        assertEquals(0, QuickTiles.lire(QuickTile.REAR_COLLISION))
        assertEquals(false, FloatingButtonState.bascule(ShortcutAction.REAR_COLLISION_TOGGLE) { null })
    }

    @Test
    fun `une automatisation l ecrit, et la lit`() {
        val s = service(Gen.SWI132)
        voiture(Gen.SWI132, 14, s)
        assertTrue(com.mg4.control.automation.RuleWrites.set(ctx, RuleKeys.REAR_COLLISION, "0"))
        assertEquals(listOf(1), s.ecrits)
        assertTrue(RuleKeys.REAR_COLLISION in RuleKeys.ALL)
    }

    @Test
    fun `l equipement lu est garde au demarrage suivant, une relecture illisible ne l efface pas`() {
        RearCollisionEquipment.keep(ctx, 14)
        RearCollisionEquipment.keep(ctx, null)
        assertEquals(14, RearCollisionEquipment.code)
        RearCollisionEquipment.code = null
        FirmwareInfo.initWithContext(ctx)
        assertEquals(14, RearCollisionEquipment.code)
    }

    @Test
    fun `les autres applications ne peuvent pas la changer`() {
        assertTrue(ShortcutAction.REAR_COLLISION_TOGGLE.name in com.mg4.control.api.ExternalApi.BLOCKED_ACTIONS)
        assertEquals(61, ShortcutAction.REAR_COLLISION_TOGGLE.id)
        assertEquals(ShortcutAction.REAR_COLLISION_TOGGLE, ShortcutAction.fromId(61))
    }
}
