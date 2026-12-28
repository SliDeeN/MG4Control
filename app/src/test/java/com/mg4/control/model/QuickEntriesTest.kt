package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Issue #326 : une tuile des Réglages rapides peut lancer un raccourci perso. La liste enregistrée
 * mêle réglages et raccourcis perso, dans l'ordre de l'utilisateur.
 */
class QuickEntriesTest {

    private val regen = QuickEntry.Reglage(QuickTile.REGEN)
    private val garage = QuickEntry.Perso("a1b2")

    @Test
    fun `jamais regle - les tuiles par defaut`() {
        assertEquals(QuickSettings.DEFAULT.map { QuickEntry.Reglage(it) }, QuickSettings.decodeEntries(null))
    }

    @Test
    fun `aller-retour d'une liste melangee, dans l'ordre`() {
        val l = listOf(regen, garage, QuickEntry.Reglage(QuickTile.AEB))
        assertEquals("REGEN,CUSTOM:a1b2,AEB", QuickSettings.encodeEntries(l))
        assertEquals(l, QuickSettings.decodeEntries(QuickSettings.encodeEntries(l)))
    }

    @Test
    fun `nom inconnu, raccourci vide et doublons ecartes, huit au plus`() {
        assertEquals(listOf(regen, garage),
            QuickSettings.decodeEntries("REGEN,WARP_DRIVE,CUSTOM:,CUSTOM:a1b2,REGEN,CUSTOM:a1b2"))
        val dix = (1..10).joinToString(",") { "CUSTOM:id$it" }
        assertEquals(QuickSettings.MAX_TILES, QuickSettings.decodeEntries(dix).size)
    }

    @Test
    fun `une version d'avant lit la liste sans les raccourcis perso`() {
        assertEquals(listOf(QuickTile.REGEN, QuickTile.AEB), QuickSettings.decode("REGEN,CUSTOM:a1b2,AEB"))
    }

    @Test
    fun `ajouter et deplacer marchent aussi pour les raccourcis perso`() {
        assertEquals(listOf(regen, garage), QuickSettings.ajouter(listOf(regen), garage))
        assertEquals(listOf(regen, garage), QuickSettings.ajouter(listOf(regen, garage), garage))
        assertEquals(listOf(garage, regen), QuickSettings.deplacer(listOf(regen, garage), 1, 0))
    }

    @Test
    fun `tout retire - liste vide`() {
        assertTrue(QuickSettings.decodeEntries("").isEmpty())
    }
}
