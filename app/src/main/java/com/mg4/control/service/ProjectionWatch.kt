package com.mg4.control.service

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import com.mg4.control.hardware.ProjectionReader
import com.mg4.control.hardware.ReadyWatcher

/**
 * Issue #320 (2026-12-17) : le moment où la session Android Auto / CarPlay démarre, et ce qu'AllGo
 * sait alors du téléphone. Rien ne prévient d'un début de session ([ProjectionReader] ne s'abonne à
 * rien) : on interroge AllGo toutes les [PAS_MS] pendant [FENETRE_MS] après le démarrage du service
 * et après chaque passage en READY. [ProjectionReader] n'écrit une ligne qu'au changement.
 *
 * But : comparer, dans le journal, le début de la session aux lignes `[BT] Appareil connecté` —
 * derrière un adaptateur sans fil, le Bluetooth de la voiture arrive 1 à 2 min après Android Auto.
 */
object ProjectionWatch {

    private const val PAS_MS = 5_000L
    private const val FENETRE_MS = 180_000L

    private var fil: Handler? = null
    @Volatile private var finMs = 0L

    private val ready = ReadyWatcher.Listener { estReady, _ -> if (estReady) fil?.let { surveiller(it) } }
    private var app: Context? = null

    /** AllGo muet trois fois de suite : la fenêtre s'arrête, pour ne pas remplir le journal. */
    private const val ECHECS_MAX = 3
    @Volatile private var echecs = 0

    private val tour = object : Runnable {
        override fun run() {
            val ctx = app ?: return
            val lu = runCatching { ProjectionReader.appareilActif(ctx) }.getOrNull()
            echecs = if (lu is ProjectionReader.Lecture.Lue) 0 else echecs + 1
            if (echecs < ECHECS_MAX && android.os.SystemClock.elapsedRealtime() < finMs) fil?.postDelayed(this, PAS_MS)
        }
    }

    @Synchronized
    fun start(ctx: Context) {
        if (fil != null) return
        // Sans AllGo (aucun firmware connu, mais au cas où), rien à surveiller.
        if (runCatching { ctx.packageManager.getPackageInfo("com.allgo.rui", 0) }.isFailure) return
        app = ctx.applicationContext
        val h = Handler(HandlerThread("MG4ProjectionWatch").apply { start() }.looper)
        fil = h
        surveiller(h)
        ReadyWatcher.add(ready)
    }

    @Synchronized
    fun stop() {
        ReadyWatcher.remove(ready)
        fil?.let { it.removeCallbacksAndMessages(null); it.looper.quitSafely() }
        fil = null
    }

    private fun surveiller(h: Handler) {
        finMs = android.os.SystemClock.elapsedRealtime() + FENETRE_MS
        echecs = 0
        h.removeCallbacks(tour)
        h.post(tour)
    }
}
