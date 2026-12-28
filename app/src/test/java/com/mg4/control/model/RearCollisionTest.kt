package com.mg4.control.model

import com.mg4.control.model.RearCollision.State
import com.mg4.control.util.FirmwareInfo.Gen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Alerte de collision arrière (issue #334) : codes lus, codes écrits et voitures équipées. */
class RearCollisionTest {

    @Test
    fun `lecture et ecriture n ont pas les memes codes`() {
        assertEquals(State.ON, RearCollision.state(0, rdaOn = true))
        assertEquals(State.OFF, RearCollision.state(1, rdaOn = true))
        for (raw in listOf(2, 3, -1)) assertEquals("$raw", State.UNKNOWN, RearCollision.state(raw, rdaOn = true))
        assertEquals(2, RearCollision.code(true))
        assertEquals(1, RearCollision.code(false))
    }

    @Test
    fun `aide arriere coupee - bloquee quoi que dise l alerte, illisible - on ne bloque pas`() {
        for (raw in listOf(0, 1, 2, -1)) assertEquals(State.BLOCKED, RearCollision.state(raw, rdaOn = false))
        assertEquals(State.ON, RearCollision.state(0, rdaOn = null))
    }

    @Test
    fun `aide arriere - A9 a l envers des autres`() {
        assertEquals(true, RearCollision.rdaOn(a9 = true, raw = 1))
        assertEquals(false, RearCollision.rdaOn(a9 = true, raw = 0))
        assertEquals(true, RearCollision.rdaOn(a9 = false, raw = 0))
        assertEquals(false, RearCollision.rdaOn(a9 = false, raw = 1))
        for (a9 in listOf(true, false)) for (raw in listOf(-1, 2, 3)) assertNull(RearCollision.rdaOn(a9, raw))
    }

    @Test
    fun `bloquee, l alerte ne previent pas - affichee coupee`() {
        assertEquals(true, State.ON.on)
        assertEquals(false, State.OFF.on)
        assertEquals(false, State.BLOCKED.on)
        assertNull(State.UNKNOWN.on)
    }

    @Test
    fun `voiture equipee, regle de l ecran d origine de chaque firmware`() {
        for (g in listOf(Gen.SWI68, Gen.SWI165)) assertEquals(listOf(6), (0..20).filter { RearCollision.equipped(g, it) })
        for (g in listOf(Gen.SWI69, Gen.SWI131, Gen.SWI132)) assertEquals(listOf(14), (0..20).filter { RearCollision.equipped(g, it) })
        assertEquals((0..20) - 2, (0..20).filter { RearCollision.equipped(Gen.SWI133, it) })
        for (g in Gen.entries) assertFalse("$g, jamais lu", RearCollision.equipped(g, null))
        assertFalse(RearCollision.equipped(Gen.UNKNOWN, 6))
    }

    @Test
    fun `profil - inchange par defaut, anciens profils compris, et la page Securite commande`() {
        val ancien = com.google.gson.Gson().fromJson("""{"id":"a","name":"Ancien","driveMode":"NORMAL","regenLevel":"MEDIUM"}""", DrivingProfile::class.java)
        assertNull(ancien.rearCollision)
        assertNull(ancien.writesRearCollision)
        val p = ancien.copy(rearCollision = false)
        assertEquals(false, p.writesRearCollision)
        assertNull(p.copy(safetyEnabled = false).writesRearCollision)
        assertTrue(p.copy(rearCollision = true).writesRearCollision!!)
    }
}
