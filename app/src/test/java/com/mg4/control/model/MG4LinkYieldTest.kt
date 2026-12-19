package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Issue #327 : la carte de MG4Link et nos modules sont deux fenêtres sur le combiné, la dernière
 * ouverte passe devant. Quand un module de MG4Control s'affiche, il demande à MG4Link de s'effacer
 * sur cet onglet (`CLUSTER_YIELD`) ; la demande vaut 60 s, elle est répétée toutes les 30 s.
 */
class MG4LinkYieldTest {

    private val nav = MG4LinkYield.Envoi(hidden = true, page = "navigation")

    @Test
    fun `l'onglet montre donne la page de MG4Link`() {
        assertEquals("navigation", MG4LinkYield.page(ClusterTab.NAVIGATION))
        assertEquals("media", MG4LinkYield.page(ClusterTab.MEDIA))
        assertNull(MG4LinkYield.page(ClusterTab.TRIP_COMPUTER))
        assertNull(MG4LinkYield.page(null))
    }

    @Test
    fun `un module affiche demande la place, une fois`() {
        val (e, envois) = MG4LinkYield.suivant(MG4LinkYield.Etat(), "navigation", 1_000L)
        assertEquals(listOf(nav), envois)
        assertEquals(MG4LinkYield.Etat("navigation", 1_000L), e)
        // Une seconde plus tard : rien de nouveau.
        assertEquals(emptyList<MG4LinkYield.Envoi>(), MG4LinkYield.suivant(e, "navigation", 2_000L).second)
    }

    @Test
    fun `la demande est repetee toutes les 30 s`() {
        val e = MG4LinkYield.Etat("navigation", 1_000L)
        assertEquals(emptyList<MG4LinkYield.Envoi>(), MG4LinkYield.suivant(e, "navigation", 30_999L).second)
        val (e2, envois) = MG4LinkYield.suivant(e, "navigation", 31_000L)
        assertEquals(listOf(nav), envois)
        assertEquals(31_000L, e2.dernierEnvoiMs)
    }

    @Test
    fun `changer d'onglet rend l'ancienne page et demande la nouvelle`() {
        val (e, envois) = MG4LinkYield.suivant(MG4LinkYield.Etat("navigation", 1_000L), "media", 5_000L)
        assertEquals(listOf(MG4LinkYield.Envoi(false, "navigation"), MG4LinkYield.Envoi(true, "media")), envois)
        assertEquals(MG4LinkYield.Etat("media", 5_000L), e)
    }

    @Test
    fun `plus rien d'affiche - la place est rendue, puis plus rien`() {
        val (e, envois) = MG4LinkYield.suivant(MG4LinkYield.Etat("media", 1_000L), null, 5_000L)
        assertEquals(listOf(MG4LinkYield.Envoi(false, "media")), envois)
        assertEquals(MG4LinkYield.Etat(null, 5_000L), e)
        assertEquals(emptyList<MG4LinkYield.Envoi>(), MG4LinkYield.suivant(e, null, 90_000L).second)
    }
}
