package com.mg4.control.util

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import com.mg4.control.debug.AppLogger
import com.mg4.control.hardware.ProjectionReader
import com.mg4.control.model.MG4LinkYield

/**
 * Page de l'onglet pendant MG4Link (2026-12-20, sa décision) : réglage (activé par défaut, dans
 * `mg4_settings`), présence de MG4Link, et session Android Auto relue toutes les [PAS_MS] tant que l'écran
 * conducteur tourne ([demarrer] / [arreter]). Les trois réunis, la page de l'onglet (page d'origine, appelée
 * Navigation ou Musique) s'ajoute en dernier aux modules si l'utilisateur ne l'y a pas déjà mise.
 *
 * MG4Link porte le nom de paquet de l'application Android Auto d'origine (`com.allgo.app.androidauto`) :
 * on le reconnaît à une permission qu'il est seul à déclarer, et sa version dit s'il sait s'effacer.
 */
object MG4LinkPage {

    private const val TAG = "MG4_CLUSTER"
    private const val PREFS = "mg4_settings"
    const val KEY = "cluster_mg4link_page"
    private const val PERMISSION = "com.allgo.app.androidauto.permission.PROJECTION_TILE"
    private const val PAS_MS = 15_000L

    fun isOn(ctx: Context): Boolean = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)
    fun setOn(ctx: Context, on: Boolean) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()

    /** Version de MG4Link installé ; `null` sans lui (ou avec l'application Android Auto d'origine). */
    fun version(ctx: Context): String? = runCatching {
        val pm = ctx.packageManager
        pm.getPermissionInfo(PERMISSION, 0)
        pm.getPackageInfo(MG4LinkYield.PACKAGE, 0).versionName
    }.getOrNull()

    /** MG4Link installé dans une version qui sait s'effacer. */
    fun installed(ctx: Context): Boolean = MG4LinkYield.supports(version(ctx))

    @Volatile private var pret = false
    @Volatile var session = false
        private set
    private var versionVue: String? = "?"

    /** L'entrée est-elle dans les listes à cet instant (appelé à chaque relevé : rien de lent ici). */
    fun visible(ctx: Context?): Boolean = ctx != null && session && pret && isOn(ctx)

    private var fil: Handler? = null
    private var app: Context? = null

    private val tour = object : Runnable {
        override fun run() {
            val ctx = app ?: return
            val v = version(ctx)
            if (v != versionVue) {
                versionVue = v
                AppLogger.i(TAG, if (v == null) "MG4Link : absent" else "MG4Link $v installé — sait s'effacer : ${if (MG4LinkYield.supports(v)) "oui" else "non"}")
            }
            pret = MG4LinkYield.supports(v)
            if (!pret || !isOn(ctx)) marquer(false)
            else when (val lu = runCatching { ProjectionReader.appareilActif(ctx) }.getOrNull()) {
                is ProjectionReader.Lecture.Lue -> marquer(lu.appareil != null)
                else -> Unit   // AllGo muet : on garde ce qu'on savait
            }
            fil?.postDelayed(this, PAS_MS)
        }
    }

    private fun marquer(enCours: Boolean) {
        if (enCours == session) return
        session = enCours
        AppLogger.i(TAG, if (enCours) "session Android Auto avec MG4Link : la page de l'onglet s'ajoute en dernier (si absente)"
            else "fin de la session MG4Link : la page de l'onglet ajoutée d'office se retire")
        com.mg4.control.service.ClusterModuleOverlay.relire()
    }

    @Synchronized
    fun demarrer(ctx: Context) {
        if (fil != null) return
        app = ctx.applicationContext
        val h = Handler(HandlerThread("MG4LinkPage").apply { start() }.looper)
        fil = h
        h.post(tour)
    }

    @Synchronized
    fun arreter() {
        fil?.let { it.removeCallbacksAndMessages(null); it.looper.quitSafely() }
        fil = null
        session = false
    }

    /** Le réglage vient de changer : relu tout de suite. */
    fun relire() { fil?.let { it.removeCallbacks(tour); it.post(tour) } }
}
