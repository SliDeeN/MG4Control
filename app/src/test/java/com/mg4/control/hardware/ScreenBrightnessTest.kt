package com.mg4.control.hardware

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Issue #300 (SWI68) : la luminosité écrite au démarrage ne prenait pas. Android ignore l'écriture d'un
 * réglage qui a déjà cette valeur, alors que la dalle peut être ailleurs : on passe par la valeur voisine.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ScreenBrightnessTest {

    private val resolver get() = ApplicationProvider.getApplicationContext<Context>().contentResolver

    @Test
    fun `arrondi au plus proche - chaque pourcentage se relit a l'identique`() {
        assertEquals(179, ScreenBrightness.toNative(70, 0))
        assertEquals(0, ScreenBrightness.toNative(0, 0))
        assertEquals(1, ScreenBrightness.toNative(0, 1))
        assertEquals(255, ScreenBrightness.toNative(100, 0))
        for (p in 0..100) assertEquals("$p %", p, ScreenBrightness.toPercent(ScreenBrightness.toNative(p, 0)))
        assertEquals(70, ScreenBrightness.toPercent(178))
    }

    @Test
    fun `valeur deja enregistree - on passe d'abord par la voisine`() {
        assertEquals(listOf(179), ScreenBrightness.sequence(150, 179))
        assertEquals(listOf(179), ScreenBrightness.sequence(null, 179))
        assertEquals(listOf(180, 179), ScreenBrightness.sequence(179, 179))
        assertEquals(listOf(254, 255), ScreenBrightness.sequence(255, 255))
        assertEquals(listOf(1, 0), ScreenBrightness.sequence(0, 0))
    }

    @Test
    fun `ecriture - mode manuel et valeur finale, meme quand elle est deja la`() {
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 179)
        assertTrue(ScreenBrightness.write(resolver, 70, 0))
        assertEquals(Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL, Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE))
        assertEquals(179, Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(70, ScreenBrightness.read(resolver))

        assertTrue(ScreenBrightness.write(resolver, 5, 1))
        assertEquals(13, Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS))
    }
}
