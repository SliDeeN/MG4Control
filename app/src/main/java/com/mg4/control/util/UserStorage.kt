package com.mg4.control.util

import android.content.Context

/**
 * Réglages lisibles ou non. Android lance l'application dès LOCKED_BOOT_COMPLETED, donc parfois avant
 * le déverrouillage de l'utilisateur : toute lecture des réglages lève alors une exception (issue #319).
 */
object UserStorage {

    /**
     * Essaie vraiment la lecture plutôt que de demander `UserManager.isUserUnlocked` : Android la
     * permet dès que le déverrouillage COMMENCE, alors que `isUserUnlocked` attend qu'il soit fini.
     */
    fun isReadable(context: Context): Boolean = try {
        context.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE)
        true
    } catch (_: IllegalStateException) {
        false
    }
}
