package com.mg4.control.update

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.util.LocaleHelper
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** La vraie taille de la mise à jour dans l'avertissement « données mobiles » (2026-12-22), et non « ~10 Mo ». */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class UpdateSizeTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val langues = listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs", "ru", "uk")

    @After fun francais() = LocaleHelper.setLanguage(ctx, "fr")

    /** Forme réelle de la 2.7.2-beta.5, l'offline en premier pour ne pas réussir par hasard. */
    private val assets = JSONArray("""[
        {"name":"MG4Control-secure-2.7.2-beta.5-offline.apk","size":9051394,"browser_download_url":"https://x/off.apk"},
        {"name":"notes.txt","size":12,"browser_download_url":"https://x/notes.txt"},
        {"name":"MG4Control-online-2.7.2-beta.5.apk","size":9129536,"browser_download_url":"https://x/on.apk"}]""")

    @Test
    fun `la taille est celle du fichier telecharge`() {
        val apks = UpdateChecker.githubApks(assets)
        assertEquals(2, apks.size)
        val choisi = UpdateChecker.selectApk(apks)!!
        assertEquals("https://x/on.apk", choisi.url)
        assertEquals(9_129_536L, choisi.size)
        assertNull(UpdateChecker.selectApk(emptyList()))
    }

    @Test
    fun `la taille suit du pop-up voiture a l application`() {
        val info = UpdateInfo("2.7.2", "v2.7.2", "https://github.com/SliDeeN/MG4Control/releases/download/v2.7.2/a.apk", "notes", 9_129_536L)
        assertEquals(info, UpdateNotifier.readFrom(UpdateNotifier.putInto(Intent(), info)))
    }

    @Test
    fun `le message annonce la vraie taille, dans chaque langue`() {
        for (l in langues) {
            LocaleHelper.setLanguage(ctx, l)
            val loc = LocaleHelper.applyLocale(ctx)
            val texte = UpdateDialogManager.dataWarning(loc, 9_129_536L)
            assertTrue("$l : $texte", Regex("""\S \(8[.,]7 (Mo|MB|МБ)\) \S""").containsMatchIn(texte))
            // Taille inconnue : pas de chiffre inventé, ni parenthèse vide ni double espace.
            val sans = UpdateDialogManager.dataWarning(loc, 0L)
            assertFalse("$l : $sans", sans.contains("(") || sans.contains("  ") || sans.contains(" .") || sans.contains("%"))
            assertFalse("$l : $sans", sans.contains("10"))
        }
        LocaleHelper.setLanguage(ctx, "fr")
        assertEquals("Votre voiture ne semble pas connectée en WiFi. Le téléchargement (8,7 Mo) utilisera les données mobiles de la voiture. Continuer ?",
            UpdateDialogManager.dataWarning(LocaleHelper.applyLocale(ctx), 9_129_536L))
    }
}
