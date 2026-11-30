package com.mg4.control.model

import com.mg4.control.model.HeatEquipment.Seats
import org.junit.Assert.assertEquals
import org.junit.Test

/** Équipement de chauffage déclaré par la voiture (SWI69, 2026-11-30), d'après l'écran Clim d'origine. */
class HeatEquipmentTest {

    private fun sieges(octet: Int?) = HeatEquipment.decode(octet, 1).seats

    @Test
    fun `les sieges suivent la regle de l'ecran Clim d'origine`() {
        assertEquals("aucun", Seats.NONE, sieges(2))
        assertEquals("quatre icônes", Seats.LEVELS, sieges(4))
        for (c in listOf(0, 1, 3)) assertEquals("code $c", Seats.ON_OFF, sieges(c))
    }

    @Test
    fun `illisible ou non renseigne, les sieges sont absents`() {
        assertEquals(Seats.NONE, sieges(null))
        assertEquals(Seats.NONE, sieges(-1))
        assertEquals(Seats.NONE, sieges(0xff))
    }

    @Test
    fun `le volant chauffant est declare par 0, et par 0 seulement`() {
        fun volant(octet: Int?) = HeatEquipment.decode(2, octet).wheel
        assertEquals(true, volant(0))
        for (o in listOf(1, 2, -1, 0xff, null)) assertEquals("octet $o", false, volant(o))
    }

    @Test
    fun `sieges et volant sont independants`() {
        assertEquals(HeatEquipment(Seats.LEVELS, true), HeatEquipment.decode(4, 0))
        assertEquals(HeatEquipment(Seats.LEVELS, false), HeatEquipment.decode(4, 1))
        assertEquals(HeatEquipment(Seats.NONE, true), HeatEquipment.decode(2, 0))
        assertEquals(HeatEquipment.NONE, HeatEquipment.decode(null, null))
    }
}
