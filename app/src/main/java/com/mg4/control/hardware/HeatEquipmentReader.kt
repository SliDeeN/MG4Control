package com.mg4.control.hardware

import android.content.Context
import com.mg4.control.debug.AppLogger
import com.mg4.control.model.HeatEquipment
import com.mg4.control.model.HeatEquipment.Bytes
import com.mg4.control.model.HeatEquipment.Family
import com.mg4.control.util.FirmwareInfo

/**
 * Sièges et volant chauffants déclarés par la voiture ([HeatEquipment]). Lus par le CarPropertyManager en
 * octets, comme [BatteryTypeConfig] et [DriverSide].
 *
 * La connexion à la voiture n'est pas prête au démarrage : les octets lus sont gardés d'une fois sur
 * l'autre (fichier à part, absent des sauvegardes : ils appartiennent à CETTE voiture), puis relus. Une
 * relecture illisible ne les efface pas. Jamais lus : rien sur A9, tout sur l'ancien SDK.
 */
object HeatEquipmentReader {

    private const val TAG = "MG4_HEAT"
    const val PROP_SEATS = 0x21704202
    const val PROP_WHEEL = 0x21704211
    const val PROP_KEYS = 0x21704246
    private const val AREA_GLOBAL = 0x1000000
    private const val PREFS = "mg4_heat"
    private const val KEY_SEATS = "seats"
    private const val KEY_WHEEL = "wheel"
    private const val KEY_KEYS = "keys"

    @Volatile
    internal var bytes = Bytes()

    /** Ce que la voiture déclare, d'après la règle de son firmware. */
    val current: HeatEquipment get() = HeatEquipment.of(FirmwareInfo.heatFamily(), bytes)

    /** Les octets gardés. Sans effet avant le déverrouillage, où les réglages sont illisibles. */
    fun load(ctx: Context) = synchronized(verrou) {
        runCatching {
            val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            fun octet(cle: String) = if (p.contains(cle)) p.getInt(cle, -1) else null
            bytes = Bytes(octet(KEY_SEATS), octet(KEY_WHEEL), octet(KEY_KEYS))
        }
        Unit
    }

    /** Le service et l'écran relisent chacun de leur côté : les deux mises à jour ne se mêlent pas. */
    private val verrou = Any()

    /** Relit la voiture. `true` si tout ce que regarde sa famille a été lu. Lecture binder : hors du fil principal. */
    fun refresh(ctx: Context): Boolean {
        val famille = FirmwareInfo.heatFamily()
        if (famille == Family.NONE) return true
        val lus = lire()
        keep(ctx, lus)
        return complete(famille, lus)
    }

    internal fun complete(f: Family, b: Bytes): Boolean = when (f) {
        Family.NONE -> true
        Family.OLD_SDK -> b.seats != null && b.keys != null
        Family.A9, Family.A9_NO_WHEEL -> b.seats != null && b.wheel != null
    }

    /** Garde ce qui a été lu ; `null` = illisible, l'octet d'avant reste. */
    internal fun keep(ctx: Context, lus: Bytes) = synchronized(verrou) {
        val avant = current
        runCatching {
            val e = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            lus.seats?.let { e.putInt(KEY_SEATS, it) }
            lus.wheel?.let { e.putInt(KEY_WHEEL, it) }
            lus.keys?.let { e.putInt(KEY_KEYS, it) }
            e.commit()
        }
        bytes = Bytes(lus.seats ?: bytes.seats, lus.wheel ?: bytes.wheel, lus.keys ?: bytes.keys)
        if (current != avant) AppLogger.i(TAG, "chauffages : ${texte(lus)} → $current (${FirmwareInfo.heatFamily()})")
    }

    private fun lire() = Bytes(octet(PROP_SEATS), octet(PROP_WHEEL), octet(PROP_KEYS))

    private fun texte(b: Bytes) = "sièges 0x21704202 = ${b.seats ?: "illisible"}, volant 0x21704211 = ${b.wheel ?: "illisible"}, " +
        "touches 0x21704246 = ${b.keys ?: "illisible"}"

    /** Sonde du Diagnostic, sur tous les firmwares : les octets et ce qui en est déduit. */
    fun journaliser() {
        val lus = lire()
        val famille = FirmwareInfo.heatFamily()
        AppLogger.i(TAG, "diag chauffages : ${texte(lus)} ; famille $famille → déclaré ${HeatEquipment.of(famille, lus)} ; retenu : sièges " +
            "${FirmwareInfo.hasSeatHeat()}${if (FirmwareInfo.seatHeatOnOff()) " (allumé / éteint)" else ""}, volant " +
            "${FirmwareInfo.hasSteeringHeat()} ; niveaux lus : gauche ${MG4Hardware.getSeatHeatLeftOrNull()}, droit " +
            "${MG4Hardware.getSeatHeatRightOrNull()}, volant ${MG4Hardware.getSteeringHeatOrNull()}")
    }

    /** Premier octet d'une propriété d'équipement (0x217042xx), `null` si illisible. */
    internal fun octet(prop: Int): Int? {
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
