package com.mg4.control

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.receiver.BootReceiver
import com.mg4.control.service.MG4ControlService
import com.mg4.control.util.LocaleHelper
import com.mg4.control.util.TextSize
import com.mg4.control.util.ThemeHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Issue #319 : lancée par LOCKED_BOOT_COMPLETED, l'application tourne avant que ses réglages soient
 * lisibles. Robolectric ne simule pas ce refus : [Verrou] le lève comme Android.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "de")
class LockedBootTest {

    private class Verrou(base: Context, val etat: Etat) : ContextWrapper(base) {
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            check(!etat.ferme) { "SharedPreferences in credential encrypted storage are not available until after user is unlocked" }
            return super.getSharedPreferences(name, mode)
        }
        override fun getApplicationContext(): Context = etat.app ?: this
        override fun createConfigurationContext(c: Configuration): Context =
            Verrou(super.createConfigurationContext(c), etat)
    }

    private class Etat(var ferme: Boolean, var app: Context? = null)

    private val android = ApplicationProvider.getApplicationContext<Application>()
    private val reglages get() = android.getSharedPreferences("mg4_settings", 0)
    private val etat = Etat(ferme = true)

    @Before fun reglagesDeLUtilisateur() {
        reglages.edit().clear().putString("language", "it").putString("text_size", "large").commit()
    }

    /** Ce que fait Android : `attachBaseContext`, puis `onCreate`. */
    private fun lancer(entreDeux: () -> Unit = {}): MG4App = MG4App().also { app ->
        etat.app = app
        ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java)
            .apply { isAccessible = true }.invoke(app, Verrou(android, etat))
        entreDeux()
        app.onCreate()
    }

    private fun diffuser(action: String) {
        android.sendBroadcast(Intent(action))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun serviceDemande(): String? =
        shadowOf(android).nextStartedService?.component?.className

    private fun langue(c: Context) = c.resources.configuration.locales[0].language

    @Test fun `reglages illisibles, la langue de la voiture et la taille standard`() {
        val c = LocaleHelper.applyLocale(Verrou(android, etat))
        assertEquals("de", langue(c))
        assertEquals(1f, c.resources.configuration.fontScale, 0.001f)
    }

    @Test fun `avant le deverrouillage, ni plantage ni service`() {
        val app = lancer()
        BootReceiver().onReceive(app, Intent("android.intent.action.LOCKED_BOOT_COMPLETED"))
        assertNull(serviceDemande())
    }

    @Test fun `au deverrouillage, les reglages sont lus puis le service demarre`() {
        val app = lancer()
        BootReceiver().onReceive(app, Intent("android.intent.action.LOCKED_BOOT_COMPLETED"))
        etat.ferme = false
        diffuser(Intent.ACTION_USER_UNLOCKED)
        assertEquals(MG4ControlService::class.java.name, serviceDemande())
        assertTrue(reglages.contains(ThemeHelper.PREF_THEME_MODE))
        assertEquals("it", langue(app))
        assertEquals(TextSize.LARGE.scale, app.resources.configuration.fontScale, 0.001f)
    }

    @Test fun `deverrouille entre les deux etapes du lancement, la langue enregistree`() {
        assertEquals("it", langue(lancer { etat.ferme = false }))
    }

    @Test fun `un seul demarrage, meme si l'avis revient`() {
        lancer()
        etat.ferme = false
        diffuser(Intent.ACTION_USER_UNLOCKED)
        diffuser(Intent.ACTION_USER_UNLOCKED)
        assertEquals(MG4ControlService::class.java.name, serviceDemande())
        assertNull(serviceDemande())
    }

    @Test fun `avis de deverrouillage manque, BOOT_COMPLETED prend le relais`() {
        val app = lancer()
        etat.ferme = false
        BootReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(MG4ControlService::class.java.name, serviceDemande())
        assertEquals("it", langue(app))
    }

    @Test fun `deja deverrouille, le service demarre des LOCKED_BOOT_COMPLETED`() {
        etat.ferme = false
        val app = lancer()
        assertEquals("it", langue(app))
        BootReceiver().onReceive(app, Intent("android.intent.action.LOCKED_BOOT_COMPLETED"))
        assertEquals(MG4ControlService::class.java.name, serviceDemande())
    }
}
