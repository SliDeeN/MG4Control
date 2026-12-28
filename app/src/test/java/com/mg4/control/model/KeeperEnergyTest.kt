package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/** Énergie et puissance moyenne d'un programme du Garde-voiture (2026-12-03). */
class KeeperEnergyTest {

    private fun integrer(kw: Float, secondes: Int): PowerIntegrator.Result {
        val p = PowerIntegrator()
        for (s in 0..secondes) p.add(s * 1_000L, kw)
        return p.result()
    }

    @Test
    fun `rien avant une minute de mesure`() {
        assertNull(KeeperEnergy.of(integrer(1f, 30)))
    }

    @Test
    fun `total et moyenne`() {
        // 0,86 kW pendant une heure : 0,86 kWh, 860 W de moyenne.
        val t = KeeperEnergy.of(integrer(0.86f, 3_600))!!
        assertEquals(0.86f, t.kwh, 0.001f)
        assertEquals(860, t.avgW)
    }

    @Test
    fun `texte selon la grandeur`() {
        assertEquals("0,04 kWh", KeeperEnergy.kwhText(0.04f, Locale.FRANCE))
        assertEquals("6,9 kWh", KeeperEnergy.kwhText(6.94f, Locale.FRANCE))
        assertEquals("124 kWh", KeeperEnergy.kwhText(124.2f, Locale.FRANCE))
        assertEquals("1.2 kWh", KeeperEnergy.kwhText(1.2f, Locale.US))
    }

    @Test
    fun `batterie avec une decimale, baisse signee`() {
        assertEquals("84,3", KeeperEnergy.socText(84.3f, Locale.FRANCE))
        assertEquals("80,0", KeeperEnergy.socText(80f, Locale.FRANCE))
        assertEquals("84.3", KeeperEnergy.socText(84.3f, Locale.US))
        assertEquals("−0,4", KeeperEnergy.socDeltaText(84.3f, 83.9f, Locale.FRANCE))
        assertEquals("+0,5", KeeperEnergy.socDeltaText(79.6f, 80.1f, Locale.FRANCE))
        assertEquals("0,0", KeeperEnergy.socDeltaText(80f, 80f, Locale.FRANCE))
        // Une baisse plus petite que l'arrondi ne s'écrit pas « −0,0 ».
        assertEquals("0,0", KeeperEnergy.socDeltaText(80f, 79.98f, Locale.FRANCE))
    }
}
