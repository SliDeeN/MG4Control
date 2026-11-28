package com.mg4.control.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.service.DashcamRemote
import com.mg4.control.util.DashcamApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Textes du test de la clé USB : la durée estimée seulement quand le débit de l'appli est connu (2026-11-28). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr")
class DashcamUiTest {

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val go = 1024L * 1024 * 1024
    private val large = DashcamRemote.Usb("ok", true, 40 * go, 64 * go)
    private val pleine = DashcamRemote.Usb("ok", true, 2 * go, 64 * go)

    private fun texte(u: DashcamRemote.Usb, connu: Boolean) = DashcamUi.reglages(ctx, u, connu).texte

    @Test
    fun `only the original app has a known recording rate`() {
        assertTrue(DashcamApp.debitConnu("com.drivehub.kamera"))
        assertFalse(DashcamApp.debitConnu("com.test.camera"))
    }

    @Test
    fun `the estimated time is shown only when the rate is known`() {
        assertTrue(texte(large, true), texte(large, true).contains("environ 8 h"))
        assertFalse(texte(large, false), texte(large, false).contains("environ"))
        assertTrue(texte(large, false), texte(large, false).startsWith("Clé OK · "))
        assertEquals(DashcamUi.Niveau.OK, DashcamUi.reglages(ctx, large, false).niveau)
    }

    @Test
    fun `an almost full drive promises nothing about old clips`() {
        listOf(true, false).forEach { connu ->
            val t = texte(pleine, connu)
            assertTrue(t, t.endsWith("Selon l’application caméra, les anciens clips peuvent être effacés."))
            assertEquals(connu, t.contains("environ"))
            assertEquals(DashcamUi.Niveau.ALERTE, DashcamUi.reglages(ctx, pleine, connu).niveau)
        }
    }
}
