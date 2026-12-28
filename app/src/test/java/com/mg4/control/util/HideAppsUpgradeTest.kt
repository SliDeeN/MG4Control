package com.mg4.control.util

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.MG4App
import com.mg4.control.backup.SettingsBackup
import com.mg4.control.model.ShowApps
import com.mg4.control.model.ShowIn
import com.mg4.control.profile.ProfileManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Mise à jour d'une voiture où l'option commune « Masquer les boutons dans… » servait (2026-12-22, sa
 * demande) : à l'écran, rien ne change. Données telles que les écrivait la 2.7.2-beta.5.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class HideAppsUpgradeTest {

    private val app get() = ApplicationProvider.getApplicationContext<MG4App>()
    private fun prefs(f: String): SharedPreferences = app.getSharedPreferences(f, Context.MODE_PRIVATE)
    private val reglages get() = prefs("mg4_settings")

    private val aa = "com.allgo.app.androidauto"
    private val carplay = "com.allgo.carplay.service"

    private fun bouton(id: String, plus: String = "") =
        """{"id":"$id","action":"HVAC_POPUP","actionLabel":"Clim","size":50,"textSp":16,"x":0.92,"y":0.22$plus}"""
    private fun profil(id: String, boutons: String?) = """{"id":"$id","name":"$id","driveMode":"NORMAL","regenLevel":"MEDIUM"""" +
        (boutons?.let { ""","floating":{"enabled":true,"buttons":[$it]}""" } ?: "") + "}"

    @Before fun vider() {
        FloatingProfiles.flush(app)
        FloatingProfiles.editingId = null
        for (f in listOf("mg4_settings", "mg4_profiles")) prefs(f).edit().clear().commit()
        reglages.edit().putBoolean("floating_per_profile_migrated", true).commit()
    }

    private fun ancienne(active: Boolean, vararg applis: String) =
        reglages.edit().putBoolean("floating_hide_apps_on", active).putStringSet("floating_hide_apps", applis.toSet()).commit()

    private fun profils() = prefs("mg4_profiles").edit().putString("profiles_json", "[" + listOf(
        profil("Quotidien", bouton("a") + "," + bouton("b", ""","topBar":true,"opacity":40""")),
        profil("Route", bouton("c")), profil("Vide", null)).joinToString(",") + "]").commit()

    /** Le vrai démarrage de l'application, comme après une mise à jour. */
    private fun demarrer() {
        MG4App::class.java.getDeclaredField("settingsLoaded").apply { isAccessible = true }.setBoolean(app, false)
        MG4App::class.java.getDeclaredMethod("loadSettings").apply { isAccessible = true }.invoke(app)
    }

    private fun boutons() = ProfileManager(app).getAll().flatMap { it.floating?.buttons.orEmpty() }

    @Test
    fun `le format des profils est bien celui qu ecrit l application`() {
        profils()
        assertEquals(listOf("Quotidien", "Route", "Vide"), ProfileManager(app).getAll().map { it.name })
        assertEquals(3, boutons().size)
    }

    @Test
    fun `chaque bouton est masque dans les memes applications qu avant`() {
        profils()
        ancienne(true, aa, carplay)
        demarrer()
        assertEquals(3, boutons().size)
        for (b in boutons()) for ((appli, masque) in listOf(aa to true, carplay to true, "com.waze" to false,
            app.packageName to false, "com.installee.plus.tard" to false, null to false))
            assertEquals("${b.id} dans $appli", masque, !ShowApps.visible(b.showIn, appli))
        // Le reste du bouton n'a pas bougé.
        boutons().first { it.id == "b" }.let { assertEquals(true to 40, it.topBar to it.opacity) }
        assertFalse(reglages.contains("floating_hide_apps_on") || reglages.contains("floating_hide_apps"))
    }

    @Test
    fun `ensuite, le choix de l utilisateur tient d un demarrage a l autre`() {
        profils()
        ancienne(true, aa)
        demarrer()
        // « Tout cocher » sur un bouton : l'ancienne option ne doit pas revenir.
        ProfileManager(app).updateAll { p -> p.copy(floating = p.floating?.let { f -> f.copy(buttons = f.buttons?.map { it.copy(showIn = null) }) }) }
        demarrer()
        assertTrue(boutons().all { it.showIn == null })
    }

    @Test
    fun `option coupee, rien n est masque`() {
        profils()
        ancienne(false, aa)
        demarrer()
        assertTrue(boutons().all { it.showIn == null })
    }

    @Test
    fun `coupure pendant la reprise, elle est refaite au demarrage suivant`() {
        profils()
        ancienne(true, aa)
        // Des profils écrits, l'ancienne option pas encore effacée : c'est l'état laissé par une coupure.
        val premier = ProfileManager(app).getAll().first().id
        ProfileManager(app).updateAll { p -> if (p.id != premier) p else
            p.copy(floating = p.floating?.let { f -> f.copy(buttons = f.buttons?.map { it.copy(showIn = ShowIn(apps = listOf(aa))) }) }) }
        demarrer()
        assertTrue(boutons().all { it.showIn == ShowIn(apps = listOf(aa)) })
    }

    @Test
    fun `une reprise qui echoue garde l ancienne option`() {
        ancienne(true, aa)
        val ok = FloatingProfiles.migrateHideApps(app) { error("écriture impossible") }
        assertFalse(ok)
        assertTrue(reglages.getBoolean("floating_hide_apps_on", false))
        assertEquals(setOf(aa), reglages.getStringSet("floating_hide_apps", null))
    }

    @Test
    fun `une sauvegarde d avant, restauree plus tard, est reprise au redemarrage`() {
        profils()
        ancienne(true, aa)
        val fichier = SettingsBackup.export(app, stats = false, app = "2.7.2-beta.5", firmware = "", dateIso = "2026-12-20")
        // Voiture déjà à jour, sans l'ancienne option.
        reglages.edit().remove("floating_hide_apps_on").remove("floating_hide_apps").commit()
        demarrer()
        assertTrue(SettingsBackup.import(app, fichier))
        demarrer()
        assertEquals(3, boutons().size)
        assertTrue(boutons().all { it.showIn == ShowIn(apps = listOf(aa)) })
    }
}
