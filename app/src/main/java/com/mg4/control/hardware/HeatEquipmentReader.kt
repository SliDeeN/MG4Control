package com.mg4.control.hardware

import android.content.Context
import com.mg4.control.debug.AppLogger
import com.mg4.control.model.HeatEquipment
import com.mg4.control.util.FirmwareInfo

/**
 * Sièges et volant chauffants déclarés par la voiture, sur SWI69 seulement ([HeatEquipment]). Lus par le
 * CarPropertyManager en octets, comme [BatteryTypeConfig] et [DriverSide].
 *
 * La connexion à la voiture n'est pas prête au démarrage : les octets lus sont gardés d'une fois sur
 * l'autre (fichier à part, absent des sauvegardes : ils appartiennent à CETTE voiture), puis relus. Une
 * relecture illisible ne les efface pas. Jamais lus : aucun équipement, rien n'est affiché ni écrit.
 */
object HeatEquipmentReader {

    private const val TAG = "MG4_HEAT"
    const val PROP_SEATS = 0x21704202
    const val PROP_WHEEL = 0x21704211
    private const val AREA_GLOBAL = 0x1000000
    private const val PREFS = "mg4_heat"
    private const val KEY_SEATS = "seats"
    private const val KEY_WHEEL = "wheel"

    @Volatile
    var current: HeatEquipment = HeatEquipment.NONE
        internal set

    /** Les octets gardés. Sans effet avant le déverrouillage, où les réglages sont illisibles. */
    fun load(ctx: Context) {
        runCatching {
            val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            fun octet(cle: String) = if (p.contains(cle)) p.getInt(cle, -1) else null
            if (p.contains(KEY_SEATS) || p.contains(KEY_WHEEL))
                current = HeatEquipment.decode(octet(KEY_SEATS), octet(KEY_WHEEL))
        }
    }

    /** Relit la voiture. `true` si les deux octets ont été lus. Lecture binder : hors du fil principal. */
    fun refresh(ctx: Context): Boolean {
        if (FirmwareInfo.getGeneration() != FirmwareInfo.Gen.SWI69) return true
        val sieges = octet(PROP_SEATS)
        val volant = octet(PROP_WHEEL)
        keep(ctx, sieges, volant)
        return sieges != null && volant != null
    }

    /** Garde ce qui a été lu ; `null` = illisible, l'octet d'avant reste. */
    internal fun keep(ctx: Context, sieges: Int?, volant: Int?) {
        runCatching {
            val e = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            sieges?.let { e.putInt(KEY_SEATS, it) }
            volant?.let { e.putInt(KEY_WHEEL, it) }
            e.commit()
        }
        val avant = current
        load(ctx)
        if (current != avant) AppLogger.i(TAG, "chauffages : sièges 0x21704202 = $sieges, volant 0x21704211 = $volant → $current")
    }

    /** Sonde du Diagnostic, sur tous les firmwares : les deux octets et ce qui en est déduit. */
    fun journaliser() {
        val sieges = octet(PROP_SEATS)
        val volant = octet(PROP_WHEEL)
        AppLogger.i(TAG, "diag chauffages : sièges 0x21704202 = ${sieges ?: "illisible"}, volant 0x21704211 = " +
            "${volant ?: "illisible"} → déclaré ${HeatEquipment.decode(sieges, volant)} ; retenu : sièges " +
            "${FirmwareInfo.hasSeatHeat()}${if (FirmwareInfo.seatHeatOnOff()) " (allumé / éteint)" else ""}, volant " +
            "${FirmwareInfo.hasSteeringHeat()} ; niveaux lus : gauche ${MG4Hardware.getSeatHeatLeftOrNull()}, droit " +
            "${MG4Hardware.getSeatHeatRightOrNull()}, volant ${MG4Hardware.getSteeringHeatOrNull()}")
    }

    private fun octet(prop: Int): Int? {
        val cpm = MG4Hardware.carPropertyManager() ?: return null
        val getter = runCatching {
            cpm.javaClass.getMethod("getProperty", Class::class.java, Int::class.java, Int::class.java)
        }.getOrNull() ?: return null
        for (zone in intArrayOf(AREA_GLOBAL, 0)) {
            val octets = runCatching {
                val valeur = getter.invoke(cpm, ByteArray::class.java, prop, zone)
                valeur?.javaClass?.getMethod("getValue")?.invoke(valeur) as? ByteArray
            }.getOrNull() ?: continue
            return octets.firstOrNull()?.toInt() ?: continue
        }
        return null
    }
}
