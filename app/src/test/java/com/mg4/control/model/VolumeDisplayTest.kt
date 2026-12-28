package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** Issue #315 : ce qui s'affiche quand un raccourci de MG4Control règle le volume. */
class VolumeDisplayTest {

    @Test
    fun `rien par défaut, deux choix seulement`() {
        assertEquals(VolumeDisplay.Mode.NONE, VolumeDisplay.Mode.of(null))
        assertEquals("ancienne valeur « d'origine » → rien", VolumeDisplay.Mode.NONE, VolumeDisplay.Mode.of("original"))
        assertEquals(VolumeDisplay.Mode.MG4CONTROL, VolumeDisplay.Mode.of("mg4control"))
        assertEquals(VolumeDisplay.Mode.NONE, VolumeDisplay.Mode.of("none"))
        assertEquals(2, VolumeDisplay.Mode.entries.size)
    }

    @Test
    fun `un raccourci de volume montre la pastille en mode MG4Control, si le niveau est lisible`() {
        assertTrue(VolumeDisplay.pillAfterShortcut(VolumeDisplay.Mode.MG4CONTROL, 8, 32))
        assertTrue("sourdine aussi", VolumeDisplay.pillAfterShortcut(VolumeDisplay.Mode.MG4CONTROL, 0, 32))
        assertFalse("Rien", VolumeDisplay.pillAfterShortcut(VolumeDisplay.Mode.NONE, 8, 32))
        assertFalse("voie Android : la fenêtre système s'affiche déjà", VolumeDisplay.pillAfterShortcut(VolumeDisplay.Mode.MG4CONTROL, -1, -1))
    }

    @Test
    fun `une automatisation qui règle le volume montre la pastille, si l'écriture a réussi`() {
        assertTrue(VolumeDisplay.pillAfterRuleWrite(VolumeDisplay.Mode.MG4CONTROL, true, 12, 32))
        assertFalse("écriture refusée : rien n'a changé", VolumeDisplay.pillAfterRuleWrite(VolumeDisplay.Mode.MG4CONTROL, false, 12, 32))
        assertFalse("Aucun", VolumeDisplay.pillAfterRuleWrite(VolumeDisplay.Mode.NONE, true, 12, 32))
        assertFalse("niveau illisible", VolumeDisplay.pillAfterRuleWrite(VolumeDisplay.Mode.MG4CONTROL, true, -1, 32))
    }

    @Test
    fun `durée d'affichage de 3 s par défaut, de 1 à 10 s par demi-seconde`() {
        assertEquals(3_000L, VolumeDisplay.showMs(null))
        assertEquals(1_500L, VolumeDisplay.showMs(1_500L))
        assertEquals("bornée en bas", 1_000L, VolumeDisplay.showMs(200L))
        assertEquals("bornée en haut", 10_000L, VolumeDisplay.showMs(60_000L))
        assertEquals("arrondie à la demi-seconde", 2_500L, VolumeDisplay.showMs(2_600L))
        assertEquals(4_500L, VolumeDisplay.fromSlider(4.5f))
        assertEquals("flottant du curseur imprécis", 1_500L, VolumeDisplay.fromSlider(1.4999999f))
    }

    @Test
    fun `durée affichée avec la virgule de la langue`() {
        assertEquals("1,5 s", VolumeDisplay.label(1_500L, Locale.FRENCH))
        assertEquals("1.5 s", VolumeDisplay.label(1_500L, Locale.ENGLISH))
        assertEquals("3 s", VolumeDisplay.label(3_000L, Locale.FRENCH))
    }
}
