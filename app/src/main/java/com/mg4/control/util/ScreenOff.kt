package com.mg4.control.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.mg4.control.automation.AndroidControls
import com.mg4.control.debug.AppLogger

/**
 * Éteindre l'écran central (2026-12-30) : la commande du bouton « Screen off » que la voiture cache dans son
 * menu du haut, relevée dans SystemUI et le lanceur des sept firmwares.
 *
 *  - SWI68, 133, 165 : la diffusion [ACTION_OFF] / [ACTION_ON], que SystemUI écoute. Le rétroéclairage est
 *    coupé, ou une horloge reste affichée, selon l'option de la voiture (non précisée ici : elle décide).
 *  - A9 (SWI69, 131, 132, 173) : le réglage [SETTING] à 1 ou 0 ; le lanceur couvre l'écran de noir.
 *
 * Un toucher, la marche arrière ou un appel le rallument : la voiture s'en charge, comme avec son bouton. Elle
 * annonce chaque changement par [ACTION_REPORT] ; sur l'ancienne famille, c'est la seule façon de savoir.
 */
object ScreenOff {

    private const val TAG = "MG4_SCREEN"
    private const val SYSTEM_UI = "com.android.systemui"
    private const val ACTION_OFF = "com.saicmotor.screen.off"
    private const val ACTION_ON = "com.saicmotor.screen.on"
    /** `state` : vrai, écran éteint (ou horloge). */
    private const val ACTION_REPORT = "com.saic.conn.display.report"
    private const val SETTING = "screen_off_state"
    /**
     * Certaines touches (l'étoile du volant) rallument l'écran d'elles-mêmes. Rallumé il y a moins que ça :
     * l'appui voulait le rallumer, ne pas l'éteindre aussitôt.
     */
    private const val REVEIL_MS = 1_500L

    /** Remplacés en test. */
    internal var now: () -> Long = { SystemClock.elapsedRealtime() }
    internal var inCall: (Context) -> Boolean? = { AndroidControls.inCall(it) }

    private var app: Context? = null
    @Volatile private var eteint = false
    @Volatile private var reveilMs: Long? = null

    private val annonces = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, i: Intent) {
            if (!i.hasExtra("state")) return
            val off = i.getBooleanExtra("state", false)
            if (off == eteint) return
            eteint = off
            if (!off) reveilMs = now()
            AppLogger.i(TAG, if (off) "écran éteint" else "écran rallumé")
        }
    }

    fun start(ctx: Context) {
        if (app != null) return
        val a = ctx.applicationContext
        app = a
        eteint = false
        reveilMs = null
        // Émis par la voiture (autre application) : export explicite. Forgée, l'annonce ne fait qu'inverser un appui.
        ContextCompat.registerReceiver(a, annonces, IntentFilter(ACTION_REPORT), ContextCompat.RECEIVER_EXPORTED)
    }

    fun stop(ctx: Context) {
        val a = app ?: return
        app = null
        runCatching { a.unregisterReceiver(annonces) }
    }

    fun available(): Boolean = FirmwareInfo.getGeneration() != FirmwareInfo.Gen.UNKNOWN

    /** Écran éteint ? `null` sur un firmware inconnu. */
    fun isOff(ctx: Context): Boolean? = when {
        !available() -> null
        FirmwareInfo.isA9() -> runCatching { Settings.System.getInt(ctx.contentResolver, SETTING, 0) == 1 }.getOrNull()
        else -> eteint
    }

    /** Pour qui n'a pas de contexte (tuiles des Réglages rapides). */
    fun isOff(): Boolean? = app?.let { isOff(it) }
    fun set(off: Boolean): Boolean = app?.let { set(it, off) } ?: false

    /** Faux : firmware inconnu, commande refusée, ou appel en cours sur A9 (le bouton d'origine l'ignore aussi). */
    fun set(ctx: Context, off: Boolean): Boolean {
        if (!available()) return false
        if (off && FirmwareInfo.isA9() && inCall(ctx) == true) {
            AppLogger.i(TAG, "extinction ignorée : appel en cours")
            return false
        }
        return runCatching {
            if (FirmwareInfo.isA9()) check(Settings.System.putInt(ctx.contentResolver, SETTING, if (off) 1 else 0))
            else ctx.sendBroadcast(Intent(if (off) ACTION_OFF else ACTION_ON).setPackage(SYSTEM_UI).putExtra("pid", Process.myPid()))
            eteint = off
            AppLogger.i(TAG, if (off) "extinction demandée" else "rallumage demandé")
            true
        }.getOrElse {
            AppLogger.w(TAG, "commande refusée : ${it.javaClass.simpleName} ${it.message}")
            false
        }
    }

    /** Le raccourci : éteint, ou rallume. */
    fun toggle(ctx: Context) {
        val off = isOff(ctx) ?: return
        val reveil = reveilMs
        if (!off && reveil != null && now() - reveil < REVEIL_MS) {
            AppLogger.i(TAG, "appui ignoré : il vient de rallumer l'écran")
            return
        }
        set(ctx, !off)
    }
}
