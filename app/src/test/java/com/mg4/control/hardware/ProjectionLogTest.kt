package com.mg4.control.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Issue #320 : ce qu'AllGo sait du téléphone en projection, écrit au journal à chaque changement de
 * session. But : savoir si, derrière un adaptateur sans fil, AllGo voit l'adresse Bluetooth du
 * téléphone avant que le Bluetooth de la voiture ne s'y relie (1 à 2 min plus tard chez lordsnipe1).
 */
class ProjectionLogTest {

    private val aa = ProjectionReader.Appareil(type = 2, transport = 1, session = 2,
        adresse = "94:45:60:7D:9C:6A", nomPresent = true, uuid = "abc")

    @Test
    fun `session avec adresse d'un telephone appaire, pas encore relie en Bluetooth`() {
        assertEquals(
            "AllGo : session Android Auto · transport 1 · statut 2 · adresse BT 94:45:60:7D:9C:6A " +
                "(appairé : oui, relié en Bluetooth à la voiture : non) · nom transmis : oui · UUID abc",
            ProjectionReader.decrire(aa, appaires = setOf("94:45:60:7D:9C:6A"), relies = emptySet()))
    }

    @Test
    fun `adresse comparee sans tenir compte de la casse`() {
        val ligne = ProjectionReader.decrire(aa.copy(adresse = "94:45:60:7d:9c:6a"),
            appaires = setOf("94:45:60:7D:9C:6A"), relies = setOf("94:45:60:7D:9C:6A"))
        assertTrue(ligne, ligne.contains("(appairé : oui, relié en Bluetooth à la voiture : oui)"))
    }

    @Test
    fun `sans adresse ni nom`() {
        val ligne = ProjectionReader.decrire(aa.copy(type = 1, adresse = null, nomPresent = false, uuid = null),
            appaires = emptySet(), relies = emptySet())
        assertEquals("AllGo : session CarPlay · transport 1 · statut 2 · adresse BT absente · nom transmis : non · UUID absent", ligne)
    }

    @Test
    fun `fin de session`() {
        assertEquals("AllGo : aucune session", ProjectionReader.decrire(null, emptySet(), emptySet()))
    }

    @Test
    fun `une ligne seulement quand la session change`() {
        assertTrue(ProjectionReader.nouvelle(null, aa))
        assertFalse(ProjectionReader.nouvelle(aa, aa.copy()))
        assertTrue(ProjectionReader.nouvelle(aa, aa.copy(adresse = "11:22:33:44:55:66")))
        assertTrue(ProjectionReader.nouvelle(aa, null))
        assertFalse(ProjectionReader.nouvelle(null, null))
    }
}
