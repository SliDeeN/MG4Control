package com.mg4.control.ui

import android.app.Dialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ViewGroup
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.mg4.control.R
import com.mg4.control.debug.AppLogger
import com.mg4.control.hardware.MG4Hardware
import com.mg4.control.model.NewYear
import com.mg4.control.ui.widget.FireworksView
import com.mg4.control.ui.widget.NewYearShow
import com.mg4.control.util.FullScreen
import java.time.LocalDate

/**
 * Animation de bonne année (2026-12-26), en plein écran par-dessus l'application : proposée à chaque retour
 * de l'écran principal ([offer]), montrée une seule fois par édition ([NewYear.due]), voiture à l'arrêt. Un toucher la
 * ferme ; sinon elle part d'elle-même, comme si la voiture roule ou si l'on quitte l'application. Une fenêtre
 * déjà ouverte (mise à jour, firmware inconnu…) passe avant : ce sera pour la prochaine ouverture.
 *
 * Pour la voir à tout moment : appui long sur « Diagnostic », dans Réglages › Infos ([show], essai).
 */
object NewYearDialog {

    private const val TAG = "MG4_NEWYEAR"
    private const val PREFS = "mg4_settings"
    /** Dernière année fêtée sur cet écran : un état, pas un réglage (hors de la sauvegarde). */
    const val KEY_SEEN = "new_year_seen"
    /** Le temps que l'écran s'affiche, et que les fenêtres du démarrage s'ouvrent. */
    private const val ATTENTE_MS = 600L
    private const val LECTURE_MS = 500L
    private const val LECTURES = 6
    private const val SONDE_MS = 1_000L
    private const val FONDU_MS = 500L

    private val main = Handler(Looper.getMainLooper())
    private var fenetre: Dialog? = null
    private var enAttente: Runnable? = null

    /** Remplacés en test. */
    internal var today: () -> LocalDate = { LocalDate.now() }
    internal var readSpeed: () -> Float? = { runCatching { MG4Hardware.getVehicleSpeedKmh() }.getOrNull() }

    val isShown: Boolean get() = fenetre != null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** À chaque retour de l'écran principal ; ne coûte qu'une date le reste de l'année. */
    fun offer(activity: AppCompatActivity) {
        if (isShown || !NewYear.due(today(), prefs(activity).getInt(KEY_SEEN, 0))) return
        enAttente?.let(main::removeCallbacks)
        val r = Runnable { lireVitesse(activity, LECTURES) }
        enAttente = r
        main.postDelayed(r, ATTENTE_MS)
    }

    /** La vitesse, lue hors du fil principal ; la liaison avec la voiture peut mettre un instant à s'établir. */
    private fun lireVitesse(activity: AppCompatActivity, reste: Int) {
        if (!libre(activity)) return
        horsFil {
            val kmh = readSpeed()
            main.post {
                when {
                    !libre(activity) -> Unit
                    NewYear.mayOpen(kmh) -> show(activity, trial = false, NewYear.edition(today()) ?: NewYear.LATEST)
                    kmh == null && reste > 1 -> {
                        val r = Runnable { lireVitesse(activity, reste - 1) }
                        enAttente = r
                        main.postDelayed(r, LECTURE_MS)
                    }
                    else -> AppLogger.i(TAG, "remise à la prochaine ouverture (vitesse ${kmh ?: "inconnue"})")
                }
            }
        }
    }

    /** À l'écran, et sans autre fenêtre par-dessus. */
    private fun libre(a: AppCompatActivity) =
        !isShown && !a.isFinishing && a.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && a.hasWindowFocus()

    /** [trial] : lancée à la main, quelle que soit la date ; ne compte pas comme vue. [year] : l'édition. */
    fun show(activity: AppCompatActivity, trial: Boolean, year: Int = NewYear.LATEST) {
        if (isShown || activity.isFinishing || activity.isDestroyed) return
        val vue = FireworksView(activity, NewYearShow.of(year), activity.getString(R.string.new_year_title, year),
            activity.getString(R.string.new_year_thanks), activity.getString(R.string.new_year_touch))
        val d = Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen)
        val debut = SystemClock.uptimeMillis()
        d.setContentView(vue, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        d.window?.apply {
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            FullScreen.apply(this, true)
        }
        var ferme = false
        fun fermer(raison: String, vue2: Boolean, fondu: Boolean = true) {
            if (ferme) return
            ferme = true
            if (!trial && (vue2 || SystemClock.uptimeMillis() - debut >= NewYear.SEEN_AFTER_MS))
                prefs(activity).edit().putInt(KEY_SEEN, year).apply()
            AppLogger.i(TAG, "fermée : $raison")
            if (!fondu) return partir(d)
            vue.animate().alpha(0f).setDuration(FONDU_MS).withEndAction { partir(d) }.start()
        }
        val finTemps = Runnable { fermer("fin du spectacle", vue2 = true) }
        val sonde = object : Runnable {
            override fun run() {
                if (ferme || fenetre !== d) return
                horsFil {
                    val kmh = readSpeed()
                    main.post { if (NewYear.mustClose(kmh)) fermer("la voiture roule", vue2 = false) }
                }
                main.postDelayed(this, SONDE_MS)
            }
        }
        val cycle = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP || e == Lifecycle.Event.ON_DESTROY) fermer("application quittée", vue2 = false, fondu = false)
        }
        vue.setOnClickListener { fermer("toucher", vue2 = true) }
        d.setOnCancelListener { fermer("retour", vue2 = true, fondu = false) }
        d.setOnDismissListener {
            main.removeCallbacks(finTemps)
            main.removeCallbacks(sonde)
            activity.lifecycle.removeObserver(cycle)
            if (fenetre === d) fenetre = null
        }
        vue.alpha = 0f
        try {
            d.show()
        } catch (e: Exception) {
            AppLogger.w(TAG, "non affichée : ${e.javaClass.simpleName} ${e.message}")
            return
        }
        fenetre = d
        AppLogger.i(TAG, if (trial) "$year affichée (essai)" else "$year affichée")
        vue.animate().alpha(1f).setDuration(FONDU_MS).start()
        activity.lifecycle.addObserver(cycle)
        main.postDelayed(finTemps, NewYear.DURATION_MS)
        main.postDelayed(sonde, SONDE_MS)
    }

    private fun partir(d: Dialog) { runCatching { d.dismiss() } }

    private fun horsFil(lire: () -> Unit) { Thread(lire, "mg4-newyear-speed").start() }
}
