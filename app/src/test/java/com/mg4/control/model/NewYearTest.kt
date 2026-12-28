package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Animation de bonne année : une fois, en janvier 2027, voiture à l'arrêt. */
class NewYearTest {

    @Test
    fun `du 1er au 31 janvier 2027 seulement`() {
        assertFalse(NewYear.due(LocalDate.of(2026, 12, 31), 0))
        assertTrue(NewYear.due(LocalDate.of(2027, 1, 1), 0))
        assertTrue(NewYear.due(LocalDate.of(2027, 1, 31), 0))
        assertFalse(NewYear.due(LocalDate.of(2027, 2, 1), 0))
        assertFalse("horloge d'usine du boîtier", NewYear.due(LocalDate.of(2019, 1, 1), 0))
        assertFalse("pas l'année suivante", NewYear.due(LocalDate.of(2028, 1, 1), 0))
    }

    @Test
    fun `une seule fois`() = assertFalse(NewYear.due(LocalDate.of(2027, 1, 2), 2027))

    @Test
    fun `voiture a l'arret, et connue comme telle`() {
        assertTrue(NewYear.mayOpen(0f))
        assertFalse(NewYear.mayOpen(12f))
        assertFalse("vitesse inconnue : on attend", NewYear.mayOpen(null))
        assertTrue(NewYear.mustClose(12f))
        assertFalse(NewYear.mustClose(0f))
        assertFalse("une lecture manquée ne ferme pas", NewYear.mustClose(null))
    }

    @Test
    fun `trop lent - moins d'etoiles, jamais sous le minimum`() {
        val b = FrameBudget()
        repeat(9) { b.add(60) }
        assertEquals(1f, b.quality, 0f)
        b.add(60)
        assertEquals(0.75f, b.quality, 0.001f)
        repeat(200) { b.add(60) }
        assertEquals(FrameBudget.MIN, b.quality, 0.001f)
        assertEquals(60L, b.averageMs)
    }

    @Test
    fun `assez rapide - rien ne change`() {
        val b = FrameBudget()
        repeat(100) { b.add(20) }
        assertEquals(1f, b.quality, 0f)
    }
}
