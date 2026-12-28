package com.mg4.control.hardware

import android.content.Context
import com.mg4.control.debug.AppLogger
import com.mg4.control.model.RearCollision
import com.mg4.control.util.FirmwareInfo

/**
 * La voiture a-t-elle l'alerte de collision arrière (issue #334) ? L'octet qu'elle déclare, lu comme ceux des
 * sièges chauffants ([HeatEquipmentReader]) et gardé d'une fois sur l'autre : la connexion n'est pas prête au
 * démarrage. Fichier à part, absent des sauvegardes. Jamais lu : l'option n'apparaît nulle part.
 */
object RearCollisionEquipment {

    private const val TAG = "MG4_RCW"
    /** CAL_BLIS : angle mort et aide arrière. */
    const val PROP = 0x21704222
    private const val PREFS = "mg4_rear_collision"
    private const val KEY = "blis"

    @Volatile
    internal var code: Int? = null

    val present: Boolean get() = RearCollision.equipped(FirmwareInfo.getGeneration(), code)

    /** L'octet gardé. Sans effet avant le déverrouillage, où les réglages sont illisibles. */
    fun load(ctx: Context) {
        runCatching {
            val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (p.contains(KEY)) code = p.getInt(KEY, -1)
        }
    }

    /** Relit la voiture ; `true` si l'octet a été lu. Lecture binder : hors du fil principal. */
    fun refresh(ctx: Context): Boolean {
        if (FirmwareInfo.getGeneration() == FirmwareInfo.Gen.UNKNOWN) return true
        val lu = HeatEquipmentReader.octet(PROP)
        keep(ctx, lu)
        return lu != null
    }

    /** Garde ce qui a été lu ; `null` = illisible, l'octet d'avant reste. */
    internal fun keep(ctx: Context, lu: Int?) {
        if (lu == null) return
        if (lu != code) AppLogger.i(TAG, "équipement 0x21704222 = $lu (${FirmwareInfo.getGeneration()}) → " +
            if (RearCollision.equipped(FirmwareInfo.getGeneration(), lu)) "équipée" else "pas équipée")
        code = lu
        runCatching { ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, lu).apply() }
    }

    /** Sonde du Diagnostic : lecture seule. */
    fun journaliser() {
        AppLogger.i(TAG, "diag collision arrière : ${FirmwareInfo.getGeneration()}, équipement 0x21704222 = " +
            "${HeatEquipmentReader.octet(PROP) ?: "illisible"} (gardé ${code ?: "aucun"}) → ${if (present) "équipée" else "pas équipée"} ; " +
            MG4Hardware.rearCollisionDiag())
    }
}
