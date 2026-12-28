package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Page de l'onglet pendant MG4Link (2026-12-20, sa décision) : la « page d'origine » s'appelle comme
 * l'onglet (Navigation, Musique) et laisse la place à MG4Link — on voit MG4Link s'il tourne, sinon la
 * page de la voiture. Pendant une session Android Auto avec MG4Link, elle s'ajoute en dernier si
 * l'utilisateur ne l'a pas déjà mise lui-même ; sinon sa place à lui est gardée.
 */
class MG4LinkPageTest {

    private val conso = ClusterModuleDef("a", "Conso", ClusterModule.CONSUMPTION.key)
    private val pneus = ClusterModuleDef("b", "Pneus", ClusterModule.TYRES.key)
    private val page = ClusterModuleDefs.NATIVE

    @Test
    fun `la page de l onglet s ajoute en dernier, sur Navigation et Musique seulement`() {
        assertEquals(listOf(conso, pneus, page), ClusterModuleDefs.withTabPage(listOf(conso, pneus), ClusterTab.NAVIGATION, true))
        assertEquals(listOf(conso, page), ClusterModuleDefs.withTabPage(listOf(conso), ClusterTab.MEDIA, true))
        assertEquals(listOf(conso), ClusterModuleDefs.withTabPage(listOf(conso), ClusterTab.NAVIGATION, false))
        assertEquals(emptyList<ClusterModuleDef>(), ClusterModuleDefs.withTabPage(emptyList(), ClusterTab.SETTINGS, true))
    }

    @Test
    fun `deja placee par l utilisateur - sa place est gardee, rien n est ajoute`() {
        assertEquals(listOf(page, conso, pneus), ClusterModuleDefs.withTabPage(listOf(page, conso, pneus), ClusterTab.NAVIGATION, true))
        assertEquals(listOf(conso, page, pneus), ClusterModuleDefs.withTabPage(listOf(conso, page, pneus), ClusterTab.MEDIA, true))
    }

    @Test
    fun `elle ne dessine rien et ne prend pas le clic central`() {
        assertNull(ClusterModuleDefs.drawn(page))
        assertFalse(ClusterCenterRoute.takes(ClusterJoystick.MODE_CLUSTER, ClusterTab.NAVIGATION, page, busy = false))
        assertTrue(ClusterCenterRoute.takes(ClusterJoystick.MODE_CLUSTER, ClusterTab.NAVIGATION, conso, busy = false))
    }

    @Test
    fun `ce qu on demande a MG4Link selon l entree affichee`() {
        // Un module dessiné : MG4Link s'efface sur cet onglet.
        assertEquals("navigation", MG4LinkYield.demande(ClusterTab.NAVIGATION, conso, contenu = true))
        // La page de l'onglet : on lui laisse la place (MG4Link s'il tourne, sinon la page de la voiture)…
        assertNull(MG4LinkYield.demande(ClusterTab.MEDIA, page, contenu = false))
        // … sauf si MG4Control dessine quand même (fiche de pré-climatisation) : elle reste devant.
        assertEquals("navigation", MG4LinkYield.demande(ClusterTab.NAVIGATION, page, contenu = true))
        // Rien de MG4Control (onglet sans module, autre onglet).
        assertNull(MG4LinkYield.demande(ClusterTab.NAVIGATION, null, contenu = false))
        assertNull(MG4LinkYield.demande(ClusterTab.SETTINGS, conso, contenu = true))
    }

    @Test
    fun `seules les versions qui savent s effacer comptent`() {
        assertFalse(MG4LinkYield.supports(null))
        assertFalse(MG4LinkYield.supports("2.3.1-beta15"))
        assertTrue(MG4LinkYield.supports("2.3.1-beta16"))
        assertTrue(MG4LinkYield.supports("2.3.1-beta19"))
        assertTrue(MG4LinkYield.supports("2.3.1-beta19-dev"))
        assertTrue(MG4LinkYield.supports("2.3.1"))
        assertTrue(MG4LinkYield.supports("2.3.2-beta1"))
        assertTrue(MG4LinkYield.supports("2.4.0"))
        assertFalse(MG4LinkYield.supports("2.3.0"))
        assertFalse(MG4LinkYield.supports("2.2.9"))
        assertFalse(MG4LinkYield.supports("1.0"))
        assertFalse(MG4LinkYield.supports("version inconnue"))
    }
}
