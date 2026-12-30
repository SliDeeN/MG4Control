package com.mg4.control.util

import android.app.Application
import android.content.Intent
import android.os.Looper
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.model.QuickTile
import com.mg4.control.model.RuleKeys
import com.mg4.control.automation.RuleWrites
import com.mg4.control.service.QuickTiles
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.ui.AndroidRuleWords
import com.mg4.control.ui.ShortcutCatalog
import com.mg4.control.util.FirmwareInfo.Gen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** « Éteindre l'écran » : la commande d'origine de chaque famille de firmwares, et l'état qu'elle annonce. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ScreenOffTest {

    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private var maintenant = 100_000L
    private var appel: Boolean? = false

    private fun voiture(gen: Gen?) = FirmwareInfo::class.java.getDeclaredField("cached").apply { isAccessible = true }.set(null, gen)
    private fun diffusions() = shadowOf(app).broadcastIntents.filter { it.action.orEmpty().startsWith("com.saicmotor.screen.") }
    private fun annoncer(eteint: Boolean) {
        app.sendBroadcast(Intent("com.saic.conn.display.report").putExtra("state", eteint))
        shadowOf(Looper.getMainLooper()).idle()
    }
    private fun reglage(): Int = Settings.System.getInt(app.contentResolver, "screen_off_state", -1)

    @Before fun preparer() {
        ScreenOff.now = { maintenant }
        ScreenOff.inCall = { appel }
        ScreenOff.start(app)
    }

    @After fun ranger() {
        ScreenOff.stop(app)
        voiture(null)
    }

    @Test
    fun `SWI68, 133 et 165 - la diffusion que SystemUI ecoute`() {
        for (g in listOf(Gen.SWI68, Gen.SWI133, Gen.SWI165)) {
            voiture(g)
            shadowOf(app).clearBroadcastIntents()
            assertTrue(ScreenOff.set(app, off = true))
            assertTrue(ScreenOff.set(app, off = false))
            assertEquals("$g", listOf("com.saicmotor.screen.off", "com.saicmotor.screen.on"), diffusions().map { it.action })
            assertTrue(diffusions().all { it.`package` == "com.android.systemui" })
            // L'horloge : au choix fait dans la voiture, donc rien d'imposé.
            assertFalse(diffusions().first().hasExtra("showTime"))
            assertEquals("aucun réglage écrit", -1, reglage())
        }
    }

    @Test
    fun `SWI69, 131 et 132 - le reglage que le lanceur ecoute`() {
        for (g in listOf(Gen.SWI69, Gen.SWI131, Gen.SWI132)) {
            voiture(g)
            assertTrue(ScreenOff.set(app, off = true))
            assertEquals("$g", 1, reglage())
            assertEquals(true, ScreenOff.isOff(app))
            assertTrue(ScreenOff.set(app, off = false))
            assertEquals("$g", 0, reglage())
            assertEquals(false, ScreenOff.isOff(app))
        }
        assertTrue(diffusions().isEmpty())
    }

    @Test
    fun `firmware inconnu - rien`() {
        voiture(Gen.UNKNOWN)
        assertFalse(ScreenOff.set(app, off = true))
        assertTrue(diffusions().isEmpty())
        assertEquals(-1, reglage())
        assertNull(ScreenOff.isOff(app))
    }

    @Test
    fun `un second appui rallume`() {
        voiture(Gen.SWI133)
        ScreenOff.toggle(app)
        annoncer(true)
        maintenant += 5_000
        ScreenOff.toggle(app)
        assertEquals(listOf("com.saicmotor.screen.off", "com.saicmotor.screen.on"), diffusions().map { it.action })
    }

    @Test
    fun `rallume d'un toucher, l appui suivant eteint de nouveau`() {
        voiture(Gen.SWI133)
        ScreenOff.toggle(app)
        annoncer(true)
        annoncer(false)
        assertEquals(false, ScreenOff.isOff(app))
        maintenant += 5_000
        ScreenOff.toggle(app)
        assertEquals(2, diffusions().count { it.action == "com.saicmotor.screen.off" })
    }

    /** L'étoile du volant rallume l'écran d'elle-même, avant que son raccourci ne parte. */
    @Test
    fun `la touche vient de rallumer l ecran - on ne l eteint pas aussitot`() {
        voiture(Gen.SWI133)
        ScreenOff.toggle(app)
        annoncer(true)
        maintenant += 60_000
        annoncer(false)
        maintenant += 600
        ScreenOff.toggle(app)
        assertEquals("un seul envoi", listOf("com.saicmotor.screen.off"), diffusions().map { it.action })
        maintenant += 5_000
        ScreenOff.toggle(app)
        assertEquals(2, diffusions().size)
    }

    @Test
    fun `une annonce repetee n est pas un reveil`() {
        voiture(Gen.SWI133)
        annoncer(false)
        ScreenOff.toggle(app)
        assertEquals(listOf("com.saicmotor.screen.off"), diffusions().map { it.action })
    }

    @Test
    fun `pendant un appel - SWI69 ne s eteint pas, comme avec son bouton, mais se rallume`() {
        appel = true
        voiture(Gen.SWI69)
        assertFalse(ScreenOff.set(app, off = true))
        assertEquals(-1, reglage())
        assertTrue(ScreenOff.set(app, off = false))
        voiture(Gen.SWI133)
        assertTrue(ScreenOff.set(app, off = true))
        appel = null
        voiture(Gen.SWI69)
        assertTrue("appel illisible : comme sans appel", ScreenOff.set(app, off = true))
    }

    @Test
    fun `propose partout sur un firmware connu, nulle part sinon`() {
        assertEquals(62, ShortcutAction.SCREEN_OFF.id)
        voiture(Gen.SWI69)
        assertTrue(ShortcutCatalog.items(app).any { it.action == ShortcutAction.SCREEN_OFF })
        assertTrue(QuickTiles.disponible(QuickTile.SCREEN))
        voiture(Gen.UNKNOWN)
        assertFalse(ShortcutCatalog.items(app).any { it.action == ShortcutAction.SCREEN_OFF })
        assertFalse(QuickTiles.disponible(QuickTile.SCREEN))
        assertTrue(ShortcutAction.SCREEN_OFF.onWheel)
    }

    @Test
    fun `automatisation et tuile - eteindre ou allumer, sans bascule`() {
        voiture(Gen.SWI69)
        assertTrue(RuleKeys.SCREEN in RuleKeys.ALL)
        assertTrue(RuleWrites.set(app, RuleKeys.SCREEN, "0"))
        assertEquals(1, reglage())
        assertTrue(RuleWrites.set(app, RuleKeys.SCREEN, "0"))
        assertEquals("déjà éteint : le reste", 1, reglage())
        assertTrue(RuleWrites.set(app, RuleKeys.SCREEN, "1"))
        assertEquals(0, reglage())
        assertTrue(QuickTiles.ecrire(QuickTile.SCREEN, 0))
        assertEquals(1, reglage())
        assertEquals(0, QuickTiles.lire(QuickTile.SCREEN))
        assertEquals(app.getString(R.string.shortcuts_action_screen_off), AndroidRuleWords(app).set(RuleKeys.SCREEN, "0"))
        assertEquals(app.getString(R.string.rule_screen_on), AndroidRuleWords(app).set(RuleKeys.SCREEN, "1"))
    }
}
