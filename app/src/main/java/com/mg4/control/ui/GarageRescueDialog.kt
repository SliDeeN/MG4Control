package com.mg4.control.ui

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import com.mg4.control.R
import com.mg4.control.debug.AppLogger
import com.mg4.control.util.GarageMode

/**
 * Raccourci de secours (clic central du joystick droit tenu 5 s) en mode Garage — variante B
 * choisie le 2026-12-07 : MG4Control s'ouvre et demande s'il faut sortir du mode Garage.
 * « Désactiver » le coupe ; « Garder », ou un toucher à côté, laisse tout en l'état. Hors mode
 * Garage, le raccourci ouvre simplement MG4Control, sans question.
 */
object GarageRescueDialog {

    /** Posé par le raccourci de secours sur l'ouverture de [com.mg4.control.MainActivity]. */
    const val EXTRA_RESCUE = "com.mg4.control.extra.GARAGE_RESCUE"

    private const val TAG = "MG4_GARAGE"

    private var ouverte: Dialog? = null

    /**
     * Pose la question si [intent] vient du raccourci de secours et que le mode Garage est actif ;
     * l'extra est retiré (une rotation ne la repose pas). [surDesactive] : après la sortie du mode,
     * pour prévenir le service et l'écran des réglages. Vrai si la fenêtre s'est ouverte.
     */
    fun proposer(activite: Activity, intent: Intent?, surDesactive: () -> Unit): Boolean {
        if (intent?.getBooleanExtra(EXTRA_RESCUE, false) != true) return false
        intent.removeExtra(EXTRA_RESCUE)
        if (!GarageMode.isOn(activite) || activite.isFinishing || activite.isDestroyed) return false
        // Joystick tenu deux fois de suite : une seule fenêtre.
        if (ouverte?.isShowing == true) return true
        AppLogger.i(TAG, "raccourci de secours en mode Garage : sortie proposée")
        ouverte = AppDialog.confirmer(activite,
            titre = activite.getString(R.string.garage_rescue_title),
            message = activite.getString(R.string.garage_rescue_msg),
            ton = AppDialog.Ton.ALERTE,
            icone = R.drawable.ic_sym_garage,
            oui = activite.getString(R.string.garage_rescue_disable),
            non = activite.getString(R.string.garage_rescue_keep),
            onOui = {
                ouverte = null
                GarageMode.setOn(activite, false)
                AppLogger.i(TAG, "raccourci de secours : mode Garage désactivé")
                surDesactive()
            },
            onNon = {
                ouverte = null
                AppLogger.i(TAG, "raccourci de secours : mode Garage gardé")
            })
        return true
    }
}
