package com.mg4.control.model

import com.mg4.control.model.V2l.Phase
import com.mg4.control.model.V2l.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** V2L (2026-12-28) : les codes de la voiture, et ce que le pop-up en suit. */
class V2lTest {

    @Test
    fun `un adaptateur V2L n est pas une charge`() {
        for (s in listOf(11, 13, 14, 15)) assertEquals("$s", false, ChargeDisplay.enCharge(s))
        for (s in listOf(1, 10, 12)) assertEquals("$s", true, ChargeDisplay.enCharge(s))
        assertNull(ChargeDisplay.enCharge(null))
    }

    @Test
    fun `phases, d apres le statut de charge`() {
        assertEquals(listOf(Phase.CONNECTED, Phase.RUNNING, Phase.STOPPED, Phase.DONE), listOf(11, 13, 14, 15).map { V2l.phase(it) })
        for (s in listOf(0, 1, 2, 3, 5, 7, 8, 9, 10, 12, 16)) assertNull("$s", V2l.phase(s))
    }

    @Test
    fun `seuil d arret - codes 1 a 7 pour 20 a 80`() {
        assertEquals(listOf(20, 30, 40, 50, 60, 70, 80), (1..7).map { V2l.pct(it) })
        assertEquals((1..7).toList(), V2l.CRANS.map { V2l.code(it) })
        for (c in listOf(0, 8, 255, null)) assertNull(V2l.pct(c))
        assertEquals(20, V2l.cran(3f))
        assertEquals(50, V2l.cran(46f))
        assertEquals(80, V2l.cran(97f))
    }

    @Test
    fun `ne demarre pas avec un seuil au-dessus du niveau`() {
        assertTrue(V2l.canStart(40, 71.6f))
        assertTrue(V2l.canStart(40, 40f))
        assertFalse(V2l.canStart(80, 71.6f))
        assertTrue("inconnu : la voiture tranchera", V2l.canStart(null, 50f))
        assertTrue(V2l.canStart(40, null))
    }

    @Test
    fun `motif d arret, de l une ou l autre des deux proprietes`() {
        assertEquals(Reason.OVERLOAD, V2l.reason(4, 1))
        assertEquals(Reason.OVERHEAT, V2l.reason(0, 5))
        assertEquals(Reason.LOCK, V2l.reason(null, 6))
        for (r in listOf(0, 1, 8, null)) assertNull(V2l.reason(r, r))
    }

    @Test
    fun `une valeur marquee invalide ne s affiche pas`() {
        val max = V2l.MAX_MINUTES
        assertEquals(192, V2l.valid(192, 0, max))
        assertEquals("validité illisible : la valeur seule", 192, V2l.valid(192, null, max))
        assertEquals("17 h 03, dite valide", 1023, V2l.valid(1023, 0, max))
        assertEquals(1200, V2l.valid(1200, 0, max))
        assertNull("la sentinelle, sans drapeau", V2l.valid(1023, null, max))
        assertNull(V2l.valid(192, 1, max))
        assertNull(V2l.valid(65535, 0, max))
        assertNull(V2l.valid(null, 0, max))
    }

    private fun lu(statut: Int, seuil: Int? = 3, controle: Int? = null, motif: Int? = 0, restant: Int? = null) =
        V2l.Raw(statut = statut, control = controle, stopCode = seuil, response = 1, reason = motif, controlResult = 1,
            minutes = restant, minutesInvalid = if (restant == null) 1 else 0, range = 164, rangeInvalid = 0)

    @Test
    fun `du branchement a l arret - l energie et la batterie se comptent pendant le V2L seulement`() {
        val v = V2lTracker(null)
        v.read(0, lu(11, controle = 2), 76f, 0.3f)
        var e = v.state()
        assertEquals(Phase.CONNECTED, e.phase)
        assertFalse(e.started)
        assertEquals(40, e.stopPct)
        // Une heure à 1,2 kW.
        for (s in 0..3600) v.read(10_000L + s * 1000L, lu(13, controle = 1, restant = 1200), 76f - s / 3600f * 1.9f, 1.2f)
        e = v.state()
        assertEquals(Phase.RUNNING, e.phase)
        assertTrue(e.started)
        assertEquals(1.2f, v.log!!.energieKwh, 0.01f)
        assertEquals(1.9f, e.usedPct!!, 0.01f)
        assertEquals(1200, e.minutesLeft)
        assertEquals(164, e.rangeKeptKm)
        assertNull(e.reason)
        // Surcharge : la voiture coupe et dit pourquoi ; les totaux restent.
        v.read(10_000L + 3602_000L, lu(14, controle = 2, motif = 4), 74.1f, 0.2f)
        e = v.state()
        assertEquals(Phase.STOPPED, e.phase)
        assertEquals(Reason.OVERLOAD, e.reason)
        assertNull(e.minutesLeft)
        assertEquals(1.2f, v.log!!.energieKwh, 0.01f)
        assertEquals(60, v.log!!.dureeMinutes(10_000L + 9000_000L))
    }

    @Test
    fun `relance rapide, meme session - relance tardive, une nouvelle`() {
        val v = V2lTracker(null)
        for (s in 0..600) v.read(s * 1000L, lu(13), 70f, 3.6f)
        val premiere = v.log
        v.read(601_000L, lu(14), 70f, 0f)
        v.read(700_000L, lu(13), 70f, 3.6f)
        assertTrue(v.log === premiere)
        v.read(701_000L, lu(14), 70f, 0f)
        v.read(701_000L + 11 * 60_000L, lu(13), 69f, 3.6f)
        assertFalse(v.log === premiere)
    }

    @Test
    fun `statut illisible - la phase d avant`() {
        val v = V2lTracker(null)
        v.read(0, lu(13), 70f, 1f)
        v.read(1000, lu(13).copy(statut = null), 70f, 1f)
        assertEquals(Phase.RUNNING, v.state().phase)
    }

    @Test
    fun `seuil demande - en attente, puis pris`() {
        val v = V2lTracker(null)
        v.read(0, lu(11, seuil = 3), 70f, 0f)
        v.askStop(60, accepted = true, now = 1000)
        assertEquals(60, v.state().stopPct)
        assertTrue(v.state().stopPending)
        v.read(2000, lu(11, seuil = 5), 70f, 0f)
        assertEquals(60, v.state().stopPct)
        assertFalse(v.state().stopPending)
    }

    @Test
    fun `seuil jamais pris - refuse, dit quelques secondes, la valeur de la voiture revient`() {
        val v = V2lTracker(null)
        v.askStop(60, accepted = true, now = 0)
        for (s in 0..21) v.read(s * 1000L, lu(11, seuil = 3), 70f, 0f)
        val e = v.state()
        assertEquals(40, e.stopPct)
        assertEquals(60, e.stopRefused)
        v.read(31_000, lu(11, seuil = 3), 70f, 0f)
        assertNull(v.state().stopRefused)
    }

    @Test
    fun `demarrage demande - preparation, puis pris`() {
        val v = V2lTracker(null)
        v.read(0, lu(11, controle = 2), 70f, 0f)
        v.askControl(ChargeControl.START, accepted = true, now = 100)
        assertTrue(v.state().controlPending)
        v.read(1000, lu(11, controle = 3), 70f, 0f)
        assertFalse(v.state().controlPending)
        assertEquals(ChargeControl.PREPARING, v.state().control)
        v.askControl(ChargeControl.STOP, accepted = false, now = 2000)
        assertEquals(ChargeControl.STOP, v.state().controlRefused)
    }
}
