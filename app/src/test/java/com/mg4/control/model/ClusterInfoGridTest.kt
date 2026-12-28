package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Centre « Aucun » (2026-12-12, maquette validée) : six cases au plus à la place de la jauge. */
class ClusterInfoGridTest {

    private fun b(info: String, wide: Boolean? = null) = ClusterBlock(info, wide = wide)
    private val moyenne = b(ClusterInfo.TRIP_AVERAGE)
    private val puissance = b(ClusterInfo.POWER)

    private fun grille(vararg s: ClusterBlock?) = ClusterLayout(slots = s.toList(), noGauge = true)

    private fun module(type: ClusterModule, l: ClusterLayout? = null) = ClusterModuleDef("m", "M", type.key, layout = l)

    @Test
    fun `the key is not the one that means no module on a tab`() {
        assertEquals("infos", ClusterModule.INFOS.key)
        assertEquals(ClusterModule.INFOS, ClusterModule.fromKey("infos"))
    }

    @Test
    fun `without a gauge there are ten slots, with one four`() {
        assertEquals(10, ClusterLayouts.slots(grille()).size)
        assertEquals(4, ClusterLayouts.slots(ClusterLayout()).size)
    }

    @Test
    fun `two centre rows share the 180 px left by the gauge, three rows too`() {
        val deux = ClusterLayouts.geometry(grille(moyenne, null, moyenne, null, puissance, null, null, null, null, puissance))
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 8, 9), deux.cells.map { it.slot }.sorted())
        assertEquals(40f, deux.cells.first { it.slot == 4 }.box.y, 0f)
        assertEquals(90f, deux.cells.first { it.slot == 4 }.box.h, 0f)
        assertEquals(130f, deux.cells.first { it.slot == 8 }.box.y, 0f)
        assertEquals(220f, deux.cells.first { it.slot == 2 }.box.y, 0f)
        val trois = ClusterLayouts.geometry(grille(moyenne, null, moyenne, null, puissance, null, puissance, null, puissance, null))
        assertEquals(60f, trois.cells.first { it.slot == 6 }.box.h, 0f)
    }

    @Test
    fun `empty outer rows leave the whole square to the centre`() {
        val g = ClusterLayouts.geometry(grille(null, null, null, null, b(ClusterInfo.POWER, wide = true)))
        val seule = g.cells.single()
        assertEquals(ClusterLayouts.Box(4f, 0f, 252f, 260f), seule.box)
    }

    @Test
    fun `editing shows the ten slots and no gauge to touch`() {
        val g = ClusterLayouts.geometry(grille(), showEmpty = true)
        assertEquals((0..9).toList(), g.cells.map { it.slot }.sorted())
        assertEquals(6, ClusterLayouts.cellAt(grille(), 30f, 130f))
        assertTrue((0..259 step 7).none { y -> (0..259 step 7).any { x -> g.gauge.contains(x.toFloat(), y.toFloat()) } })
    }

    @Test
    fun `centre slots are swapped, cleared and widened like the others`() {
        val l = ClusterLayouts.swap(grille(moyenne, null, null, null, puissance), 0, 9)
        assertNull(ClusterLayouts.slots(l)[0])
        assertEquals(ClusterInfo.TRIP_AVERAGE, ClusterLayouts.slots(l)[9]?.info)
        val large = ClusterLayouts.withSlot(l, 4, puissance.copy(wide = true))
        assertTrue(ClusterLayouts.isWide(large, 4))
        assertTrue(!ClusterLayouts.isWide(ClusterLayouts.withSlot(large, 5, moyenne), 4))
    }

    @Test
    fun `choosing none fills four centre slots and keeps the others`() {
        val avant = module(ClusterModule.CONSUMPTION, ClusterLayout(slots = listOf(null, puissance, moyenne, null)))
        val apres = ClusterModuleDefs.withType(avant, ClusterModule.INFOS)
        assertEquals(ClusterModule.INFOS, ClusterModuleDefs.module(apres))
        val cases = ClusterLayouts.slots(ClusterModuleDefs.layout(apres))
        assertEquals(listOf(null, ClusterInfo.POWER, ClusterInfo.TRIP_AVERAGE, null), cases.take(4).map { it?.info })
        assertEquals(listOf("RANGE", ClusterInfo.POWER, "OUTSIDE_TEMP", ClusterInfo.TRIP_DISTANCE, null, null), cases.drop(4).map { it?.info })
    }

    @Test
    fun `the centre is remembered behind a gauge, even when its own slots change`() {
        val grille = module(ClusterModule.INFOS, grille(moyenne, null, null, null, null, null, puissance))
        var jauge = ClusterModuleDefs.withType(grille, ClusterModule.POWER)
        val l = ClusterModuleDefs.layout(jauge)
        assertNull(l.noGauge)
        assertEquals("la jauge ne montre pas les cases du centre", 4, ClusterLayouts.slots(l).size)
        assertEquals(180f + 40f, ClusterLayouts.geometry(l).gauge.h, 0f)
        jauge = jauge.copy(layout = ClusterLayouts.withSlot(l, 1, puissance))
        val retour = ClusterLayouts.slots(ClusterModuleDefs.layout(ClusterModuleDefs.withType(jauge, ClusterModule.INFOS)))
        assertEquals(listOf(ClusterInfo.TRIP_AVERAGE, ClusterInfo.POWER, null, null, null, null, ClusterInfo.POWER, null, null, null), retour.map { it?.info })
    }

    @Test
    fun `back to a gauge with no outer slot gets the default ones and still remembers the centre`() {
        val jauge = ClusterModuleDefs.withType(module(ClusterModule.INFOS, grille(null, null, null, null, puissance)), ClusterModule.CONSUMPTION)
        assertNotNull(ClusterLayouts.slots(ClusterModuleDefs.layout(jauge))[2])
        val retour = ClusterModuleDefs.withType(jauge, ClusterModule.INFOS)
        assertEquals(ClusterInfo.POWER, ClusterLayouts.slots(ClusterModuleDefs.layout(retour))[4]?.info)
    }

    @Test
    fun `tyres keep their empty slots, the gauge position survives`() {
        val pneus = module(ClusterModule.TYRES, ClusterLayout(gauge = ClusterLayouts.GAUGE_TOP, slots = List(4) { null }))
        val aller = ClusterModuleDefs.withType(pneus, ClusterModule.INFOS)
        val retour = ClusterModuleDefs.withType(aller, ClusterModule.TYRES)
        assertTrue(ClusterLayouts.slots(ClusterModuleDefs.layout(retour)).all { it == null })
        assertEquals(ClusterLayouts.GAUGE_TOP, ClusterModuleDefs.layout(retour).gauge)
    }

    @Test
    fun `the layout follows the module type whatever was stored`() {
        assertEquals(true, ClusterModuleDefs.layout(module(ClusterModule.INFOS, ClusterLayout())).noGauge)
        assertNull(ClusterModuleDefs.layout(module(ClusterModule.POWER, ClusterLayout(noGauge = true))).noGauge)
        assertEquals(true, ClusterModuleDefs.layout(module(ClusterModule.INFOS)).noGauge)
    }

    @Test
    fun `the joystick can reset centre slots, and there is no main information`() {
        val d = module(ClusterModule.INFOS, grille(null, null, null, null, puissance, moyenne, null, null, null, moyenne))
        assertEquals(listOf("5", "9"), ClusterPressTargets.eligible(d, ClusterPressKind.RESET))
        assertTrue(ClusterPressTargets.valid("9"))
        assertTrue(!ClusterPressTargets.valid("10"))
        // Cases du centre gardées derrière une jauge : pas visées.
        assertEquals(emptyList<String>(), ClusterPressTargets.eligible(module(ClusterModule.POWER, d.layout), ClusterPressKind.RESET))
    }

    @Test
    fun `centre text grows with the height of its row`() {
        val (petit, _, _) = ClusterLayouts.centerText("M", 60f, false)
        val (moyen, unite, _) = ClusterLayouts.centerText("M", 90f, false)
        val (grand, _, _) = ClusterLayouts.centerText("M", 90f, true)
        assertTrue(petit > 16f && moyen > petit && grand > moyen)
        assertTrue(unite >= 11f)
        assertTrue(ClusterLayouts.centerText("L", 60f, false).first > ClusterLayouts.centerText("S", 60f, false).first)
    }
}
