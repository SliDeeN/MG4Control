package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Décalage de l'heure affichée (issue #311) : l'information « Heure » seulement, jamais l'horloge de la voiture. */
class ClockOffsetTest {

    @Test
    fun `l heure montrée avance ou retarde du nombre de minutes`() {
        val t = 1_765_000_000_000L
        assertEquals(t + 5 * 60_000L, ClockOffset.shifted(t, 5))
        assertEquals(t - 10 * 60_000L, ClockOffset.shifted(t, -10))
        assertEquals(t, ClockOffset.shifted(t, 0))
    }

    @Test
    fun `le réglage reste entre moins 60 et plus 60 minutes`() {
        assertEquals(60, ClockOffset.clamp(75))
        assertEquals(-60, ClockOffset.clamp(-90))
        assertEquals(7, ClockOffset.clamp(7))
    }

    @Test
    fun `le signe est toujours écrit, 0 vaut désactivé`() {
        assertEquals("+5", ClockOffset.signed(5))
        assertEquals("\u221210", ClockOffset.signed(-10))
        assertNull(ClockOffset.signed(0))
    }
}
