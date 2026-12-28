package com.mg4.control.model

import com.mg4.control.hardware.SwcFocus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Modules de l'écran conducteur au joystick droit (2026-11-29). */
class ClusterJoystickTest {

    @Test
    fun `down is next and up is previous, on release`() {
        val j = ClusterJoystick()
        assertNull(j.step(298, down = true, longPress = false, nowMs = 0))
        assertEquals(1, j.step(298, down = false, longPress = false, nowMs = 80))
        assertNull(j.step(297, down = true, longPress = false, nowMs = 500))
        assertEquals(-1, j.step(297, down = false, longPress = false, nowMs = 580))
        // Le relâchement seul suffit : l'appui a pu précéder le démarrage du service.
        assertEquals(1, j.step(298, down = false, longPress = false, nowMs = 2_000))
    }

    @Test
    fun `left, right, click and other keys are left alone`() {
        val j = ClusterJoystick()
        for (k in listOf(299, 300, 301, 17, 18, 286, 291, 0, -1)) assertNull("$k", j.step(k, down = false, longPress = false, nowMs = k * 1_000L))
    }

    @Test
    fun `a long press moves nothing, and the next short one works`() {
        val j = ClusterJoystick()
        j.step(298, down = true, longPress = false, nowMs = 0)
        assertNull(j.step(298, down = true, longPress = true, nowMs = 600))
        assertNull("relâchement d'un appui long", j.step(298, down = false, longPress = false, nowMs = 900))
        j.step(298, down = true, longPress = false, nowMs = 2_000)
        assertEquals(1, j.step(298, down = false, longPress = false, nowMs = 2_080))
        // Appui long sur Bas, relâché après un appui court sur Haut : chacun le sien.
        j.step(298, down = true, longPress = true, nowMs = 3_000)
        assertEquals(-1, j.step(297, down = false, longPress = false, nowMs = 3_200))
        assertNull(j.step(298, down = false, longPress = false, nowMs = 3_300))
        // Un nouvel appui efface un appui long dont le relâchement n'est jamais arrivé.
        j.step(298, down = true, longPress = true, nowMs = 4_000)
        j.step(298, down = true, longPress = false, nowMs = 6_000)
        assertEquals(1, j.step(298, down = false, longPress = false, nowMs = 6_080))
    }

    @Test
    fun `the same release delivered twice counts once`() {
        val j = ClusterJoystick()
        assertEquals(1, j.step(298, down = false, longPress = false, nowMs = 1_000))
        assertNull(j.step(298, down = false, longPress = false, nowMs = 1_050))
        assertEquals("deux appuis rapides", 1, j.step(298, down = false, longPress = false, nowMs = 1_200))
        assertEquals("autre sens", -1, j.step(297, down = false, longPress = false, nowMs = 1_210))
    }

    @Test
    fun `only with the joystick on the cluster, a module tab and two modules`() {
        fun m(mode: Int? = 1, tab: ClusterTab? = ClusterTab.NAVIGATION, n: Int = 2, shown: Boolean = true) = ClusterJoystick.moves(mode, tab, n, shown)
        assertTrue(m())
        assertTrue(m(tab = ClusterTab.MEDIA, n = 5))
        assertFalse("médias", m(mode = 0))
        assertFalse("clim", m(mode = 2))
        assertFalse("illisible", m(mode = null))
        assertFalse("un seul module", m(n = 1))
        assertFalse("aucun module", m(n = 0))
        assertFalse("fiche de charge ou du Garde-voiture", m(shown = false))
        assertFalse("onglet inconnu", m(tab = null))
        for (t in ClusterTab.entries - ClusterTab.NAVIGATION - ClusterTab.MEDIA) assertFalse(t.name, m(tab = t))
    }

    @Test
    fun `on the cluster or the climate, the joystick is left to the car whatever the shortcuts`() {
        for (k in 297..300) {
            assertTrue("$k, écran conducteur", ClusterJoystick.leftToCar(k, 1))
            assertTrue("$k, clim", ClusterJoystick.leftToCar(k, 2))
        }
        // Clic central : la voiture s'en sert pour la clim ; sur l'écran conducteur, ClusterCenterRoute en décide.
        assertTrue(ClusterJoystick.leftToCar(301, 2))
        assertFalse(ClusterJoystick.leftToCar(301, 1))
        for (k in 297..301) {
            assertFalse("$k, médias", ClusterJoystick.leftToCar(k, 0))
            assertFalse("$k, illisible : le raccourci reste", ClusterJoystick.leftToCar(k, null))
        }
        // Les étoiles et les autres touches gardent leur raccourci dans tous les modes.
        for (k in listOf(17, 18, 286, 3, 0, -1)) for (m in 0..2) assertFalse("$k, mode $m", ClusterJoystick.leftToCar(k, m))
    }

    @Test
    fun `a path that answers 0 does not hide the one that knows`() {
        assertEquals(1, SwcFocus.mode(listOf(1, 0, 0)))
        assertEquals(1, SwcFocus.mode(listOf(null, 0, 1)))
        assertEquals(2, SwcFocus.mode(listOf(0, 2, null)))
        assertEquals(0, SwcFocus.mode(listOf(null, 0, null)))
        assertEquals(null, SwcFocus.mode(listOf(null, null, null)))
        assertEquals("valeur hors bornes", 0, SwcFocus.mode(listOf(255, 0, -1)))
        assertEquals(null, SwcFocus.mode(listOf(255, 3)))
    }
}
