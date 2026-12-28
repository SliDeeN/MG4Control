package com.mg4.control

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Resources
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import com.mg4.control.debug.AppLogger
import com.mg4.control.debug.CrashLogger
import com.mg4.control.receiver.BootReceiver
import com.mg4.control.util.FirmwareInfo
import com.mg4.control.util.LocaleHelper
import com.mg4.control.util.ThemeHelper
import com.mg4.control.util.UserStorage

class MG4App : Application() {

    companion object {
        private const val TAG = "MG4_BOOT"

        /**
         * Réglages chargés, ou chargés maintenant s'ils viennent de devenir lisibles. Faux tant que
         * l'utilisateur n'est pas déverrouillé : ne rien lire, [MG4App] démarrera le service ensuite.
         */
        fun ensureSettings(context: Context): Boolean =
            (context.applicationContext as? MG4App)?.loadSettings() ?: UserStorage.isReadable(context)
    }

    private var settingsLoaded = false
    private var attachedLocked = false
    private var unlockReceiver: BroadcastReceiver? = null

    /** Lancée avant le déverrouillage : textes refaits avec la langue et la taille enregistrées. */
    private var localised: Context? = null

    override fun getResources(): Resources = localised?.resources ?: super.getResources()

    override fun attachBaseContext(base: Context) {
        attachedLocked = !UserStorage.isReadable(base)
        super.attachBaseContext(LocaleHelper.applyLocale(base))
    }

    override fun onCreate() {
        super.onCreate()

        // Le mode de compatibilité forcé (firmware non reconnu) vaut pour tout le processus :
        // service et récepteur de démarrage compris, pas seulement l'écran.
        FirmwareInfo.initWithContext(this)

        // ── Crash handler global ──────────────────────────────────────────────
        // Intercepte toute exception non gérée, écrit la stack trace + les logs
        // AppLogger dans filesDir/crash_log.txt, puis laisse le handler par défaut
        // terminer le processus normalement (Android affiche son propre écran de crash).
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            AppLogger.e("CRASH", "Uncaught exception on thread '${thread.name}': $throwable")
            try {
                CrashLogger.write(applicationContext, thread, throwable)
            } catch (_: Exception) {}
            defaultHandler?.uncaughtException(thread, throwable)
        }

        if (!loadSettings()) waitForUnlock()
    }

    /**
     * Lancée avant le déverrouillage (issue #319) : rien d'autre à faire qu'attendre. Au
     * déverrouillage, le service démarre tout de suite, sans attendre BOOT_COMPLETED qui peut venir
     * plus de 15 s après. Cet avis ne peut pas être déclaré au manifeste. S'il manquait,
     * BOOT_COMPLETED prendrait le relais ([BootReceiver]).
     */
    private fun waitForUnlock() {
        AppLogger.i(TAG, "réglages illisibles avant le déverrouillage — attente")
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (!loadSettings()) return
                AppLogger.i(TAG, "déverrouillé — démarrage MG4ControlService")
                BootReceiver.startService(this@MG4App)
            }
        }
        unlockReceiver = r
        ContextCompat.registerReceiver(this, r, IntentFilter(Intent.ACTION_USER_UNLOCKED),
            ContextCompat.RECEIVER_EXPORTED)
    }

    /** Tout ce qui lit les réglages au lancement, une seule fois. Faux s'ils sont encore illisibles. */
    private fun loadSettings(): Boolean {
        if (settingsLoaded) return true
        if (!UserStorage.isReadable(this)) return false
        settingsLoaded = true

        unlockReceiver?.let {
            // Qui arrive le premier (avis, BOOT_COMPLETED, service, écran) démarre le service : l'avis ne sert plus.
            unregisterReceiver(it)
            unlockReceiver = null
        }
        if (attachedLocked) {
            localised = LocaleHelper.applyLocale(baseContext)
            FirmwareInfo.initWithContext(this)
        }

        // ── Migration + initialisation du thème ───────────────────────────────
        val prefs = getSharedPreferences("mg4_settings", MODE_PRIVATE)

        if (!prefs.contains(ThemeHelper.PREF_THEME_MODE)) {
            // Migration depuis l'ancien booléen "dark_theme" (version < 2.x)
            // Sur nouvelle installation : "auto" (tous les firmwares le supportent)
            val defaultMode = when {
                prefs.contains("dark_theme") ->
                    if (prefs.getBoolean("dark_theme", true)) "dark" else "light"
                else -> "auto"
            }
            prefs.edit().putString(ThemeHelper.PREF_THEME_MODE, defaultMode).apply()
        }

        AppCompatDelegate.setDefaultNightMode(ThemeHelper.resolveNightMode(this))

        // Écran conducteur par profil (2026-10-24) : une fois, les profils existants reprennent
        // les réglages communs, avant que le service ou les Réglages ne les lisent.
        com.mg4.control.util.ClusterProfiles.migrateIfNeeded(this)
        // Même chose pour les boutons flottants : chaque profil reprend les bulles communes.
        com.mg4.control.util.FloatingProfiles.migrateIfNeeded(this)
        com.mg4.control.util.FloatingProfiles.migrateHideApps(this)
        // Raccourci « Module suivant » retiré des boutons du volant (2026-11-29) : le joystick droit s'en charge.
        com.mg4.control.util.RemovedShortcuts.clean(this)
        return true
    }
}
