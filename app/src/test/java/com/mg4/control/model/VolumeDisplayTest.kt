package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
