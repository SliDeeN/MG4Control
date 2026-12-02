package com.mg4.control.model

import com.mg4.control.model.HeatEquipment.Bytes
import com.mg4.control.model.HeatEquipment.Family
import com.mg4.control.model.HeatEquipment.Seats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Équipement de chauffage déclaré par la voiture (2026-11-30), d'après l'écran Clim d'origine de chaque famille. */
class HeatEquipmentTest {

    private val a9 = listOf(Family.A9, Family.A9_NO_WHEEL)

    private fun sieges(f: Family, octet: Int?) = HeatEquipment.of(f, Bytes(seats = octet)).seats

    // ── A9 : SWI69, SWI131, SWI132, SWI173 ───────────────────────────────────

    @Test
    fun `A9, les sieges suivent la regle de l'ecran Clim d'origine`() {
        for (f in a9) {
            assertEquals("aucun", Seats.NONE, sieges(f, 2))
            assertEquals("quatre icônes", Seats.LEVELS, sieges(f, 4))
            for (c in listOf(0, 1, 3)) assertEquals("code $c", Seats.ON_OFF, sieges(f, c))
        }
    }

    @Test
    fun `A9, illisible ou non renseigne, les sieges sont absents`() {
        for (f in a9) for (o in listOf(null, -1, 0xff)) assertEquals("$f $o", Seats.NONE, sieges(f, o))
    }

    @Test
    fun `A9, le volant chauffant est declare par 0, et par 0 seulement`() {
        fun volant(octet: Int?) = HeatEquipment.of(Family.A9, Bytes(wheel = octet)).wheel
        assertTrue(volant(0))
        for (o in listOf(1, 2, -1, 0xff, null)) assertFalse("octet $o", volant(o))
    }

    @Test
    fun `SWI173 n'a jamais de volant chauffant, son modele n'est pas dans la liste de son ecran`() {
        for (o in listOf(0, 1, null)) assertFalse("octet $o", HeatEquipment.of(Family.A9_NO_WHEEL, Bytes(wheel = o)).wheel)
    }

    @Test
    fun `A9 ignore le module de touches`() {
        for (k in listOf(null, 0, 1)) {
            assertEquals(HeatEquipment(Seats.LEVELS, true), HeatEquipment.of(Family.A9, Bytes(4, 0, k)))
            assertEquals(HeatEquipment.NONE, HeatEquipment.of(Family.A9, Bytes(2, 1, k)))
        }
    }

    // ── Ancien SDK : SWI133, SWI68, SWI165 ───────────────────────────────────

    @Test
    fun `ancien SDK, les sieges ne disparaissent que si la voiture declare qu'elle n'en a pas`() {
        assertEquals(Seats.NONE, sieges(Family.OLD_SDK, 2))
        // Jamais « allumé / éteint » : ces écrans n'ont pas cette règle.
        for (o in listOf(null, -1, 0xff, 0, 1, 3, 4)) assertEquals("octet $o", Seats.LEVELS, sieges(Family.OLD_SDK, o))
    }

    @Test
    fun `ancien SDK, le volant ne disparait que si le module de touches vaut 1`() {
        fun volant(touches: Int?, audio: Int? = null) = HeatEquipment.of(Family.OLD_SDK, Bytes(wheel = audio, keys = touches)).wheel
        assertFalse(volant(1))
        for (k in listOf(null, -1, 0xff, 0, 2)) for (a in listOf(null, 0, 1)) assertTrue("$k $a", volant(k, a))
    }

    // ── Firmware inconnu ─────────────────────────────────────────────────────

    @Test
    fun `firmware inconnu, rien`() {
        assertEquals(HeatEquipment.NONE, HeatEquipment.of(Family.NONE, Bytes(4, 0, 0)))
    }
}
