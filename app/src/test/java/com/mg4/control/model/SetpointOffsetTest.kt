package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Décalage de la consigne (2026-12-18) : certains firmwares (RXX) chauffent moins que la consigne, d'un
 * écart constant. MG4Control montre la température voulue et envoie la consigne décalée.
 */
class SetpointOffsetTest {

    @Test
    fun `borne de -10 a +10`() {
        assertEquals(10, SetpointOffset.clamp(14))
        assertEquals(-10, SetpointOffset.clamp(-12))
        assertEquals(3, SetpointOffset.clamp(3))
    }

    @Test
    fun `vers la voiture on ajoute, depuis la voiture on retire`() {
        assertEquals(25, SetpointOffset.versVoiture(20, 5))
        assertEquals(20, SetpointOffset.depuisVoiture(25, 5))
        assertEquals(17, SetpointOffset.versVoiture(20, -3))
        assertEquals(20, SetpointOffset.versVoiture(20, 0))
    }

    @Test
    fun `texte signe, 0 = desactive`() {
        assertEquals("+5", SetpointOffset.signed(5))
        assertEquals("\u22123", SetpointOffset.signed(-3))
        assertNull(SetpointOffset.signed(0))
    }
}
