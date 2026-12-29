package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Charge programmée de la voiture (2026-12-29) : codes des écrans d'origine, plage qui passe minuit, attente. */
class ChargeScheduleTest {

    private val nuit = ChargeSchedule(on = true, keepGoing = false, start = 22 * 60 + 38, end = 6 * 60)

    @Test
    fun `lue comme l'ecran d'origine`() {
        assertEquals(nuit, ChargeSchedule.read(1, 22, 38, 6, 0))
        assertEquals(nuit.copy(keepGoing = true), ChargeSchedule.read(3, 22, 38, 6, 0))
        assertEquals(nuit.copy(on = false), ChargeSchedule.read(2, 22, 38, 6, 0))
        assertEquals("0 : jamais réglée", nuit.copy(on = false), ChargeSchedule.read(0, 22, 38, 6, 0))
        assertNull("illisible", ChargeSchedule.read(null, 22, 38, 6, 0))
        assertNull("inconnue", ChargeSchedule.read(7, 22, 38, 6, 0))
        // Heures absentes ou hors de l'horloge : 22:00 et 06:00, comme la voiture.
        assertEquals(ChargeSchedule(true, false, 1320, 360), ChargeSchedule.read(1, null, 0, 31, 63))
        // Début et fin identiques (0 partout, voiture neuve) : pas une plage.
        assertEquals(ChargeSchedule(false, false, 1320, 360), ChargeSchedule.read(0, 0, 0, 0, 0))
    }

    @Test
    fun `ecrite - les heures d'abord, l'interrupteur en dernier`() {
        assertEquals(listOf(ChargeSchedule.START_HOUR to 22, ChargeSchedule.START_MINUTE to 38, ChargeSchedule.END_HOUR to 6,
            ChargeSchedule.END_MINUTE to 0, ChargeSchedule.CONTROL to 1), nuit.writes())
        assertEquals(ChargeSchedule.CONTROL to 3, nuit.copy(keepGoing = true).writes().last())
        assertEquals("coupée : l'interrupteur seul", listOf(ChargeSchedule.CONTROL to 2), nuit.copy(on = false).writes())
        assertEquals("poursuite sans programmation : coupée", 2, nuit.copy(on = false, keepGoing = true).control)
        assertTrue("début = fin : rien ne part", nuit.copy(end = nuit.start).writes().isEmpty())
    }

    @Test
    fun `prise par la voiture`() {
        assertTrue(nuit.takenBy(nuit))
        assertFalse(nuit.takenBy(nuit.copy(start = 1320)))
        assertFalse(nuit.takenBy(nuit.copy(keepGoing = true)))
        assertFalse(nuit.takenBy(null))
        assertTrue("coupée : les heures ne comptent pas", nuit.copy(on = false).takenBy(ChargeSchedule(false, false, 1, 2)))
    }

    @Test
    fun `une plage qui passe minuit`() {
        assertEquals(7 * 60 + 22, nuit.minutes)
        assertTrue(nuit.nextDay)
        for (m in listOf(22 * 60 + 38, 23 * 60, 0, 5 * 60 + 59)) assertTrue("$m", nuit.contains(m))
        for (m in listOf(6 * 60, 12 * 60, 22 * 60 + 37)) assertFalse("$m", nuit.contains(m))
        assertEquals(113, nuit.untilStart(20 * 60 + 45))
        assertEquals(345, nuit.untilEnd(15))
        val jour = ChargeSchedule(true, false, 13 * 60, 15 * 60)
        assertFalse(jour.nextDay)
        assertTrue(jour.contains(14 * 60)); assertFalse(jour.contains(15 * 60)); assertFalse(jour.contains(0))
    }

    @Test
    fun `arret avant la limite`() {
        assertEquals("il manquerait 60 min", 345, nuit.stopsIn(15, 405))
        assertNull("finie avant", nuit.stopsIn(15, 98))
        assertNull("temps restant inconnu", nuit.stopsIn(15, null))
        assertNull("la charge continue après l'heure", nuit.copy(keepGoing = true).stopsIn(15, 405))
        assertNull("coupée", nuit.copy(on = false).stopsIn(15, 405))
        assertNull("hors de la plage, la voiture charge quand même", nuit.stopsIn(12 * 60, 2000))
    }

    @Test
    fun `en attente de l'heure`() {
        val soir = 20 * 60 + 45
        assertTrue("la voiture le dit", ChargeSchedule.waits(9, nuit, soir, 0))
        assertTrue("même si notre horloge n'est pas à l'heure", ChargeSchedule.waits(9, nuit, null, 0))
        assertFalse("sans programmation lue", ChargeSchedule.waits(9, null, soir, 0))
        assertFalse("elle vient d'être coupée", ChargeSchedule.waits(9, nuit.copy(on = false), soir, 0))
        // « Branchée, ne charge pas » : un passage de quelques secondes avant toute charge ; il doit durer.
        assertFalse(ChargeSchedule.waits(7, nuit, soir, 5_000))
        assertTrue(ChargeSchedule.waits(7, nuit, soir, 20_000))
        assertFalse("dans la plage, la charge va démarrer", ChargeSchedule.waits(7, nuit, 23 * 60, 20_000))
        assertFalse("horloge inconnue", ChargeSchedule.waits(7, nuit, null, 20_000))
        for (s in listOf(0, 1, 2, 3, 4, 5, 6, 8, 10, 11)) assertFalse("$s", ChargeSchedule.waits(s, nuit, soir, 60_000))
        assertFalse(ChargeSchedule.waits(null, nuit, soir, 60_000))
    }

    @Test
    fun `la barre va de midi a midi, par quarts d'heure`() {
        assertEquals(0f, ChargeSchedule.position(720), 0f)
        assertEquals(.5f, ChargeSchedule.position(0), 0f)
        assertEquals(.75f, ChargeSchedule.position(360), 0f)
        assertEquals(1320, ChargeSchedule.at(ChargeSchedule.position(1320)))
        assertEquals("22:38 → au quart d'heure", 22 * 60 + 45, ChargeSchedule.at(ChargeSchedule.position(22 * 60 + 38)))
        assertEquals(720, ChargeSchedule.at(-1f)); assertEquals(720, ChargeSchedule.at(2f))
    }

    @Test
    fun `deplacer une heure ne la pose jamais sur l'autre`() {
        assertEquals(22 * 60 + 37, nuit.move(start = true, to = 22 * 60 + 37).start)
        assertEquals(1439, nuit.move(start = true, to = -1).start)
        assertEquals(0, nuit.move(start = false, to = 1440).end)
        assertEquals("refusé", nuit, nuit.move(start = true, to = 360))
    }
}
