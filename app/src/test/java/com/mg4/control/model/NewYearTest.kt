package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Animation de bonne année : une fois par an, en janvier, à partir de 2027, voiture à l'arrêt. */
class NewYearTest {

    @Test
    fun `du 1er au 31 janvier, chaque annee, sans rien changer au code`() {
        for (an in 2027..2060) {
            assertFalse("$an", NewYear.due(LocalDate.of(an - 1, 12, 31), an - 1))
            assertTrue("$an", NewYear.due(LocalDate.of(an, 1, 1), an - 1))
            assertTrue("$an", NewYear.due(LocalDate.of(an, 1, 31), an - 1))
            assertFalse("$an", NewYear.due(LocalDate.of(an, 2, 1), an - 1))
            assertEquals(an, NewYear.edition(LocalDate.of(an, 1, 15)))
        }
    }

    @Test
    fun `jamais avant 2027 - l horloge d usine du boitier est en 2019`() {
        for (an in 2019..2026) assertFalse("$an", NewYear.due(LocalDate.of(an, 1, 1), 0))
    }

    @Test
    fun `une seule fois par an`() {
        assertFalse(NewYear.due(LocalDate.of(2027, 1, 2), 2027))
        assertFalse(NewYear.due(LocalDate.of(2031, 1, 31), 2031))
        assertTrue("des années sans ouvrir l'application", NewYear.due(LocalDate.of(2031, 1, 5), 2027))
    }

    @Test
    fun `une horloge un jour trop en avance ne prive pas des annees suivantes`() {
        assertTrue(NewYear.due(LocalDate.of(2028, 1, 1), 2080))
    }

    @Test
    fun `l essai montre l annee qui vient, ou celle qui commence`() {
        assertEquals(2027, NewYear.next(LocalDate.of(2026, 12, 29)))
        assertEquals(2027, NewYear.next(LocalDate.of(2027, 1, 31)))
        assertEquals(2028, NewYear.next(LocalDate.of(2027, 2, 1)))
        assertEquals("horloge d'usine", 2027, NewYear.next(LocalDate.of(2019, 1, 1)))
    }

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
