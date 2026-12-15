package com.mg4.control.util

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate

/**
 * Raccourci « Thème clair / sombre » (2026-12-15) : bascule le thème de MG4Control, pas celui de
 * la voiture.
 *
 * L'appui donne l'inverse de ce qui est AFFICHÉ. En Auto, la préférence ne dit pas ce qu'on voit :
 * on lit donc le mode résolu ([ThemeHelper.resolveNightMode]), et le réglage devient fixe
 * (Sombre ou Clair) — on revient à Auto depuis Réglages.
 */
object ThemeToggle {

    private const val PREFS = "mg4_settings"

    /** Mode à enregistrer après un appui, depuis [mode] enregistré et ce qui est affiché. */
    fun next(mode: String?, nightShown: Boolean): String = when (mode) {
        "dark" -> "light"
        "light" -> "dark"
        else -> if (nightShown) "light" else "dark"
    }

    /** L'application est-elle affichée en sombre ? */
    fun nightShown(context: Context): Boolean = when (ThemeHelper.resolveNightMode(context)) {
        AppCompatDelegate.MODE_NIGHT_NO -> false
        AppCompatDelegate.MODE_NIGHT_YES -> true
        // Auto sans valeur exploitable : c'est le système qui tranche.
        else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    /** Enregistre le mode suivant et le rend ; à appliquer ensuite sur le fil principal. */
    fun toggle(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val suivant = next(prefs.getString(ThemeHelper.PREF_THEME_MODE, "auto"), nightShown(context))
        prefs.edit().putString(ThemeHelper.PREF_THEME_MODE, suivant).apply()
        return suivant
    }
}
