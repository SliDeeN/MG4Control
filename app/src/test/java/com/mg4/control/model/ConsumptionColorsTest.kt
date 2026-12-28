package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Couleurs de la « Consommation en direct » sur l'écran conducteur (2026-12-20) : faible, moyenne,
 * élevée selon deux seuils en Wh/km, réglés à la main ou calculés sur les derniers km.
 */
class ConsumptionColorsTest {

    private val vert = 1; private val orange = 2; private val rouge = 3
    private val p = ConsumptionColors.Palette(ConsumptionColors.Seuils(150, 220), listOf(vert, orange, rouge))

    @Test
    fun `trois tranches, seuil compris dans la tranche du dessus`() {
        assertEquals(vert, ConsumptionColors.color(124f, p))
        assertEquals(orange, ConsumptionColors.color(150f, p))
        assertEquals(orange, ConsumptionColors.color(219.9f, p))
        assertEquals(rouge, ConsumptionColors.color(220f, p))
    }

    @Test
    fun `pas de couleur en récupération, sans valeur ou sans palette`() {
        assertNull(ConsumptionColors.color(-80f, p))
        assertNull(ConsumptionColors.color(0f, p))
        assertNull(ConsumptionColors.color(null, p))
        assertNull(ConsumptionColors.color(180f, null))
    }

    @Test
    fun `seuils bornés, le haut toujours au-dessus du bas`() {
        assertEquals(ConsumptionColors.Seuils(50, 55), ConsumptionColors.clamp(10, 20))
        assertEquals(ConsumptionColors.Seuils(395, 400), ConsumptionColors.clamp(500, 900))
        assertEquals(ConsumptionColors.Seuils(200, 205), ConsumptionColors.clamp(200, 180))
        assertEquals(ConsumptionColors.Seuils(150, 220), ConsumptionColors.clamp(150, 220))
    }

    private fun bins(vararg whKm: Float) = whKm.map { ClusterHistory.Bin(km = 0.2f, wh = it * 0.2f, regenWh = 0f, s = 10f) }

    @Test
    fun `automatique - les tiers des derniers km, en route seulement`() {
        // 30 tranches de 100 à 390 Wh/km, plus des descentes (négatives) qui ne comptent pas.
        val route = bins(*FloatArray(30) { 100f + it * 10f }) + bins(-50f, -120f) + ClusterHistory.Bin(0f, 0f, 0f, 30f)
        assertEquals(ConsumptionColors.Seuils(200, 290), ConsumptionColors.auto(route))
    }

    @Test
    fun `automatique - rien sous 5 km d'historique`() {
        assertNull(ConsumptionColors.auto(bins(*FloatArray(24) { 150f })))
        assertNull(ConsumptionColors.auto(emptyList()))
    }

    @Test
    fun `automatique - une route tres reguliere garde deux seuils distincts`() {
        assertEquals(ConsumptionColors.Seuils(160, 165), ConsumptionColors.auto(bins(*FloatArray(40) { 160f })))
    }
}
