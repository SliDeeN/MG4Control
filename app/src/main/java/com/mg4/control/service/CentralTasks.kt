package com.mg4.control.service

import android.app.ActivityManager
import android.content.Context
import com.mg4.control.debug.AppLogger
import com.mg4.control.util.ClusterModuleSettings

/**
 * Les tâches de l'écran central (2026-12-25). Android 9 rend celles de TOUS les écrans, la dernière
 * active d'abord (`RunningTasks`, lu sur SWI133) : l'application du combiné, que SystemUI lance sur
 * l'autre écran pendant le démarrage, passait pour celle à l'écran quand elle arrivait après l'accueil —
 * et les boutons et barres de l'accueil restaient cachés jusqu'à l'ouverture d'une autre application.
 */
object CentralTasks {

    /** Assez pour passer l'application du combiné et quelques tâches sans activité. */
    private const val MAX = 10

    /** Déjà dit au journal : ces lectures reviennent chaque seconde. */
    @Volatile private var dit = emptySet<String>()

    /** (identifiant, paquet de l'activité du haut), la plus récente d'abord ; vide si illisible. */
    fun recent(ctx: Context): List<Pair<Int, String?>> = runCatching {
        @Suppress("DEPRECATION")
        val toutes = (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getRunningTasks(MAX)
            .map { it.id to it.topActivity?.packageName }
        val centrales = toutes.filter { it.second !in ClusterModuleSettings.IMAGE_APPS }
        if (toutes.firstOrNull() != centrales.firstOrNull())
            noter("application du combiné active en dernier : écartée, à l'écran central ${centrales.firstOrNull()?.second}", "combiné")
        centrales
    }.onFailure { noter("tâches illisibles : ${it.javaClass.simpleName} ${it.message}", "illisibles") }.getOrDefault(emptyList())

    /** Paquet de l'application au premier plan ; `null` si illisible. */
    fun front(ctx: Context): String? = recent(ctx).firstOrNull()?.second

    private fun noter(texte: String, sujet: String) {
        if (sujet in dit) return
        dit = dit + sujet
        AppLogger.i("MG4_SVC", texte)
    }
}
