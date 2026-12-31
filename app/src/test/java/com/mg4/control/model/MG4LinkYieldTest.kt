package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Issue #327 : la carte de MG4Link et nos modules sont deux fenêtres sur le combiné, la dernière
 * ouverte passe devant. Quand un module de MG4Control s'affiche, il demande à MG4Link de s'effacer
 * sur cet onglet (`CLUSTER_YIELD`) ; la demande vaut 60 s, elle est répétée toutes les 25 s.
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
    fun `MG4Link et MG4Play ont les deux pages, MG4Radio et MG4Dash la musique seule`() {
        assertEquals(listOf("com.allgo.app.androidauto", "com.allgo.carplay.service", "com.saicmotor.radio", "app.mg4dash"), MG4LinkYield.cibles("media"))
        assertEquals(listOf("com.allgo.app.androidauto", "com.allgo.carplay.service"), MG4LinkYield.cibles("navigation"))
        assertEquals(emptyList<String>(), MG4LinkYield.cibles(null))
        assertEquals(listOf("MG4Link", "MG4Play", "MG4Radio", "MG4Dash"), MG4LinkYield.cibles("media").map { MG4LinkYield.nom(it) })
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
    fun `la demande est repetee toutes les 25 s`() {
        val e = MG4LinkYield.Etat("navigation", 1_000L)
        assertEquals(emptyList<MG4LinkYield.Envoi>(), MG4LinkYield.suivant(e, "navigation", 25_999L).second)
        val (e2, envois) = MG4LinkYield.suivant(e, "navigation", 26_000L)
        assertEquals(listOf(nav), envois)
        assertEquals(26_000L, e2.dernierEnvoiMs)
    }

    @Test
    fun `MG4Link vient de demarrer - la demande repart tout de suite, et la suivante 25 s apres`() {
        // Envoyée à 1 s, MG4Link n'écoutait pas encore ; il passe au premier plan à 9 s.
        val (e, envois) = MG4LinkYield.relance(MG4LinkYield.Etat("navigation", 1_000L), 9_000L)
        assertEquals(listOf(nav), envois)
        assertEquals(MG4LinkYield.Etat("navigation", 9_000L), e)
        assertEquals(emptyList<MG4LinkYield.Envoi>(), MG4LinkYield.suivant(e, "navigation", 33_999L).second)
        assertEquals(listOf(nav), MG4LinkYield.suivant(e, "navigation", 34_000L).second)
    }

    @Test
    fun `rien a relancer quand MG4Control n affiche rien`() {
        val avant = MG4LinkYield.Etat(null, 1_000L)
        assertEquals(avant to emptyList<MG4LinkYield.Envoi>(), MG4LinkYield.relance(avant, 9_000L))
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
