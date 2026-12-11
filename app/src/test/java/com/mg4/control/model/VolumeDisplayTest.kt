package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Issue #315 : le volume au joystick, sans la fenêtre d'origine — quand MG4Control prend la touche. */
class VolumeDisplayTest {

    private fun prend(mode: VolumeDisplay.Mode = VolumeDisplay.Mode.MG4CONTROL, code: Int = VolumeDisplay.UP,
                      joystick: Int? = 0, raccourci: Boolean = false, voix: Boolean = false) =
        VolumeDisplay.takes(mode, code, joystick, raccourci, voix)

    @Test
    fun `d origine par défaut, rien n est pris`() {
        assertEquals(VolumeDisplay.Mode.ORIGINAL, VolumeDisplay.Mode.of(null))
        assertFalse(prend(mode = VolumeDisplay.Mode.ORIGINAL))
    }

    @Test
    fun `MG4Control ou Aucun prennent Haut et Bas, joystick sur les médias`() {
        assertTrue(prend())
        assertTrue(prend(mode = VolumeDisplay.Mode.NONE, code = VolumeDisplay.DOWN))
        assertFalse("gauche, droite et clic restent à la voiture", prend(code = 299))
    }

    @Test
    fun `rien n est pris hors des médias, sous un raccourci, ni pendant un appel ou une annonce`() {
        assertFalse("joystick sur l'écran conducteur", prend(joystick = 1))
        assertFalse("joystick sur la clim", prend(joystick = 2))
        assertFalse("focus illisible", prend(joystick = null))
        assertFalse("raccourci avancé sur la touche", prend(raccourci = true))
        assertFalse("appel, annonce de navigation ou assistant", prend(voix = true))
    }

    @Test
    fun `un cran par appui, borné`() {
        assertEquals(1, VolumeDisplay.step(VolumeDisplay.UP))
        assertEquals(-1, VolumeDisplay.step(VolumeDisplay.DOWN))
        assertEquals(31, VolumeDisplay.next(31, 31, 1))
        assertEquals(0, VolumeDisplay.next(0, 31, -1))
        assertEquals(19, VolumeDisplay.next(18, 31, 1))
    }
}
