package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** Volume + / − règle le son en cours, comme la touche de volume de la voiture (2026-12-13). */
class VolumeTargetTest {

    @Test
    fun `old SDK - the usage being played gives the volume to change`() {
        assertEquals(VolumeTarget.MEDIA, VolumeTarget.ofUsage(1))
        assertEquals("guidage GPS", VolumeTarget.NAVIGATION, VolumeTarget.ofUsage(12))
        assertEquals("assistant", VolumeTarget.VOICE, VolumeTarget.ofUsage(16))
        assertEquals("synthèse vocale", VolumeTarget.VOICE, VolumeTarget.ofUsage(11))
        assertEquals("appel", VolumeTarget.CALL, VolumeTarget.ofUsage(2))
        assertEquals(VolumeTarget.CALL, VolumeTarget.ofUsage(3))
        assertEquals("sonnerie", VolumeTarget.RING, VolumeTarget.ofUsage(6))
    }

    @Test
    fun `A9 - the type given by the car, voice and navigation sharing one volume`() {
        assertEquals(VolumeTarget.MEDIA, VolumeTarget.ofA9Type(0))
        assertEquals(VolumeTarget.CALL, VolumeTarget.ofA9Type(1))
        assertEquals(VolumeTarget.NAVIGATION, VolumeTarget.ofA9Type(2))
        assertEquals(VolumeTarget.RING, VolumeTarget.ofA9Type(3))
    }

    @Test
    fun `unknown, unreadable or a short notification - the media, as before`() {
        for (u in listOf(-1, 0, 4, 5, 13, 99)) assertEquals("$u", VolumeTarget.MEDIA, VolumeTarget.ofUsage(u))
        for (t in listOf(-1, 4, 5, 99)) assertEquals("$t", VolumeTarget.MEDIA, VolumeTarget.ofA9Type(t))
    }

    @Test
    fun `types sent to the car, A9 refusing type 4`() {
        assertEquals(listOf(0, 1, 2, 3, 4), listOf(VolumeTarget.MEDIA, VolumeTarget.CALL, VolumeTarget.VOICE, VolumeTarget.RING, VolumeTarget.NAVIGATION).map { it.oldSdkType })
        assertEquals(2, VolumeTarget.NAVIGATION.a9Type)
        assertEquals(setOf(0, 1, 2, 3), VolumeTarget.entries.map { it.a9Type }.toSet())
    }

    @Test
    fun `one step, within the bounds of that volume`() {
        assertEquals(11, VolumeTarget.step(10, 1, 32))
        assertEquals(9, VolumeTarget.step(10, -1, 32))
        assertEquals("maximum de la navigation", 16, VolumeTarget.step(16, 1, 16))
        assertEquals(0, VolumeTarget.step(0, -1, 16))
    }
}
