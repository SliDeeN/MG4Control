package com.mg4.control.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import kotlinx.coroutines.runBlocking
import org.junit.Test

class EscConfirmationTest {
    @Test fun `trois lectures concordantes donnent un etat exploitable`() {
        assertEquals(true, MG4Hardware.escConfirme(listOf(true, true, true)))
        assertEquals(false, MG4Hardware.escConfirme(listOf(false, false, false)))
    }

    @Test fun `une lecture illisible invalide la serie`() {
        assertNull(MG4Hardware.escConfirme(listOf(false, null, false)))
    }

    @Test fun `une confirmation transitoire ne valide pas la bascule`() {
        assertNull(MG4Hardware.escConfirme(listOf(true, false)))
        assertEquals(true, MG4Hardware.escConfirme(listOf(true, true)))
    }

    // ── Issue #289 : valeurs confirmées par le code SAIC des 6 firmwares ─────────

    @Test fun `2 veut dire indisponible, pas OFF`() {
        assertEquals(false, MG4Hardware.escFromRaw(0))
        assertEquals(true, MG4Hardware.escFromRaw(1))
        assertNull("indisponible : ni ON ni OFF", MG4Hardware.escFromRaw(2))
        assertNull(MG4Hardware.escFromRaw(-1))
        assertNull(MG4Hardware.escFromRaw(3))
    }

    @Test fun `le profil attend que l'ESC redevienne disponible`() = runBlocking {
        val valeurs = ArrayDeque(listOf(2, 2, 1))
        var pauses = 0
        val r = MG4Hardware.attendreEscDisponible({ valeurs.removeFirst() }, { true }, maxMs = 60_000, pasMs = 1_000) { pauses++ }
        assertEquals(1, r)
        assertEquals(2, pauses)
    }

    @Test fun `toujours indisponible, ou contexte change, rien n'est rendu`() = runBlocking {
        var pauses = 0
        assertNull(MG4Hardware.attendreEscDisponible({ 2 }, { true }, maxMs = 5_000, pasMs = 1_000) { pauses++ })
        assertEquals("5 s d'attente au plus", 5, pauses)
        assertNull(MG4Hardware.attendreEscDisponible({ 2 }, { false }, maxMs = 5_000, pasMs = 1_000) {})
        assertNull("contexte changé, même disponible", MG4Hardware.attendreEscDisponible({ 0 }, { false }, maxMs = 5_000, pasMs = 1_000) {})
    }
}
