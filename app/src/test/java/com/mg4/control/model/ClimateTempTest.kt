package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Issue #325 : LO / HI aux bornes de la consigne, et plage propre à chaque voiture A9.
 *
 * Vérifié dans le code d'origine : les bornes de la consigne sont LO et HI sur tous les firmwares
 * (lanceurs SWI133 / SWI68, clim et SystemUI SWI165, application clim A9). Sur A9, la plage dépend
 * du modèle (`CarModel.isTempRange16to30CarModel()`), et LO / HI s'écrivent en x,5 °C.
 */
class ClimateTempTest {

    private val chiffre = { c: Int -> "$c °C" }

    @Test
    fun `les bornes s'affichent LO et HI, le reste en chiffres`() {
        val bornes = 15..31
        assertEquals("LOW", ClimateTemp.texte(15, bornes, chiffre))
        assertEquals("16 °C", ClimateTemp.texte(16, bornes, chiffre))
        assertEquals("30 °C", ClimateTemp.texte(30, bornes, chiffre))
        assertEquals("HIGH", ClimateTemp.texte(31, bornes, chiffre))
    }

    @Test
    fun `hors bornes aussi LO et HI`() {
        assertEquals("LOW", ClimateTemp.texte(14, 15..31, chiffre))
        assertEquals("HIGH", ClimateTemp.texte(33, 15..31, chiffre))
    }

    @Test
    fun `bornes inconnues, le chiffre`() {
        assertEquals("15 °C", ClimateTemp.texte(15, null, chiffre))
    }

    @Test
    fun `plage reduite a la consigne (pre-clim sans clim lisible), le chiffre`() {
        assertEquals("22 °C", ClimateTemp.texte(22, 22..22, chiffre))
    }

    // ── A9 ──────────────────────────────────────────────────────────────────

    @Test
    fun `A9 - plages des deux modeles`() {
        assertEquals(15..31, A9Temp.plage(seizeATrente = true).bornes)
        assertEquals(17..33, A9Temp.plage(seizeATrente = false).bornes)
    }

    @Test
    fun `A9 16-30 - LO et HI ecrits comme l'application d'origine`() {
        val p = A9Temp.plage(seizeATrente = true)
        assertEquals(15.5f, A9Temp.ecrire(15, p))
        assertEquals(16f, A9Temp.ecrire(16, p))
        assertEquals(30f, A9Temp.ecrire(30, p))
        assertEquals(30.5f, A9Temp.ecrire(31, p))
    }

    @Test
    fun `A9 18-32 - LO et HI ecrits comme l'application d'origine`() {
        val p = A9Temp.plage(seizeATrente = false)
        assertEquals(17.5f, A9Temp.ecrire(17, p))
        assertEquals(18f, A9Temp.ecrire(18, p))
        assertEquals(32.5f, A9Temp.ecrire(33, p))
    }

    @Test
    fun `A9 - la valeur lue en x,5 revient a LO ou HI`() {
        val p = A9Temp.plage(seizeATrente = true)
        assertEquals(31, A9Temp.lire(30.5f, p))
        assertEquals(15, A9Temp.lire(15.5f, p))
        assertEquals(22, A9Temp.lire(22f, p))
        val q = A9Temp.plage(seizeATrente = false)
        assertEquals(33, A9Temp.lire(32.5f, q))
        assertEquals(33, A9Temp.lire(33f, q))
        assertEquals(17, A9Temp.lire(17.5f, q))
        assertEquals(17, A9Temp.lire(17f, q))
    }
}
