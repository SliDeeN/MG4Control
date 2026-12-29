package com.mg4.control.hardware

import com.mg4.control.debug.AppLogger
import com.mg4.control.model.ChargeControl
import com.mg4.control.model.ChargeCurrent
import com.mg4.control.model.ChargeDisplay
import com.mg4.control.model.ChargeLimit
import com.mg4.control.model.ChargePortLock
import com.mg4.control.model.ChargeSchedule
import com.mg4.control.model.ChargeType
import com.mg4.control.model.EnergySnapshot
import com.mg4.control.model.PowerIntegrator
import com.mg4.control.model.StatsSettings
import com.mg4.control.model.V2l

/**
 * Lecture des grandeurs énergétiques du véhicule, **en lecture seule**.
 *
 * Tout passe par le `CarPropertyManager` : les relevés du 19 septembre 2026 ont montré que les
 * gestionnaires SAIC (`bms`, `advanced_assisted_driving`) rendent exactement les mêmes valeurs, il
 * n'y a donc rien à gagner à en ajouter un.
 *
 * Trois filtres, tous appris sur la voiture et tous indispensables :
 *  - **82,3** est la sentinelle des mesures de la famille batterie : cinq propriétés la rendaient
 *    en même temps, dont la « consommation moyenne » — ce n'est pas une valeur ;
 *  - **511,5** et **1023** sont les sentinelles des grandeurs de charge à l'arrêt ;
 *  - un pourcentage hors de 0..100 est une lecture ratée (`BMS_PACK_SOC` rendait 102,3).
 *
 * Toute valeur refusée devient `null`, jamais zéro : un zéro dirait « batterie vide » ou
 * « rien consommé », deux affirmations que nous ne sommes pas en mesure de faire.
 */
object EnergyReader {

    private const val TAG = "MG4_STATS"

    private const val AREA_GLOBAL = 0x1000000

    // ── Identifiants relevés dans les firmwares, validés sur SWI133 ─────────
    private const val PROP_SOC = 0x2160f404
    private const val PROP_ODOMETER = 0x21401566
    private const val PROP_ENERGY_SINCE_START = 0x2160a1bc
    private const val PROP_ENERGY_SINCE_CHARGE = 0x2160a1bb
    private const val PROP_CLIMATE_SINCE_START = 0x2160a1c2
    private const val PROP_ACCESSORIES_SINCE_START = 0x2160a1be
    private const val PROP_REGEN_SINCE_START = 0x2160a1c0
    /**
     * Compteur de l'écran d'origine, « AC and others » depuis le contact. Seul poste disponible là
     * où les compteurs ci-dessus restent à zéro (issue #117) — et au **kWh entier** seulement.
     */
    private const val PROP_STOCK_AUX_SINCE_START = 0x2160a198
    private const val PROP_CHARGE_STATUS = 0x2140f409
    private const val PROP_PLUG_AC = 0x2140f43e
    private const val PROP_PLUG_DC = 0x2140f43f
    // Module « charge » du combiné (2026-10-16) — `VehicleChargingBinder` du service SAIC (SWI133).
    private const val PROP_CHARGE_PLUG = 0x2140f408
    private const val PROP_CHARGE_TIME = 0x2140f417
    private const val PROP_CHARGE_TARGET = 0x2140f40c
    /** Courant de charge AC, code 1..4 ([ChargeCurrent], #215). */
    private const val PROP_AC_CURRENT = 0x2140f40b
    /** Marche / arrêt de la charge ([ChargeControl]). */
    private const val PROP_CHARGE_CONTROL = 0x2140f412
    /** Verrou de la prise de charge ([ChargePortLock]). */
    private const val PROP_PORT_LOCK = 0x2140f413
    // Sonde seulement (2026-10-16) : position de la trappe et validité du signal continu
    // (`CCU_OFFBD_CHRG_PLUG_ON_V`, true = invalide comme les autres drapeaux « V »).
    private const val PROP_CHARGE_DOOR = 0x2140f43b
    // V2L ([V2l]), même gestionnaire que la charge.
    private const val PROP_V2L_CONTROL = 0x2140f430
    private const val PROP_V2L_STOP = 0x2140f42f
    private const val PROP_V2L_STOP_RESPONSE = 0x2140f432
    private const val PROP_V2L_RESULT = 0x2140f431
    private const val PROP_V2L_REASON = 0x2140f441
    private const val PROP_V2L_TIME = 0x2140f42b
    private const val PROP_V2L_TIME_INVALID = 0x2140f42c
    private const val PROP_V2L_RANGE = 0x2140f42d
    private const val PROP_V2L_RANGE_INVALID = 0x2140f42e
    private const val PROP_PLUG_DC_INVALID = 0x2140f456
    private const val PROP_PACK_VOLTAGE = 0x2160f406
    private const val PROP_PACK_CURRENT = 0x2160f407
    private const val PROP_RANGE = 0x2140f41c
    /** Statique, en Wh d'après AOSP. Gardée par `CAR_INFO`. */
    private const val PROP_BATTERY_CAPACITY = 0x11600106

    /** Valeur rendue par les mesures batterie non publiées (relevé du 2026-09-19). */
    private const val SENTINEL_MEASURE = 82.3f
    private const val SENTINEL_HALF = 511.5f
    /** Journal de la charge : celui de la sonde [ChargeProbe] et du pop-up de charge. */
    private const val CHARGE_TAG = "MG4_CHARGE"
    /** Entre les heures de la charge programmée et son interrupteur. */
    private const val SCHEDULE_DELAY_MS = 50L

    @Volatile
    private var warnedNoCpm = false

    /** Instantané complet. Appeler hors du fil principal : une quinzaine d'appels binder. */
    fun read(): EnergySnapshot {
        val now = System.currentTimeMillis()
        if (MG4Hardware.carPropertyManager() == null) {
            if (!warnedNoCpm) {
                warnedNoCpm = true
                AppLogger.w(TAG, "liaison véhicule absente : aucun relevé possible")
            }
            return EnergySnapshot(timestampMs = now)
        }
        warnedNoCpm = false

        val volts = float(PROP_PACK_VOLTAGE)
        val amperes = float(PROP_PACK_CURRENT)
        val charging = ChargeDisplay.enCharge(int(PROP_CHARGE_STATUS))
        // Les statistiques relèvent la voiture même sans module combiné : la sonde y voit aussi le
        // type de borne.
        ChargeProbe.observer(chargeRaw(), if (volts != null && amperes != null) -volts * amperes / 1000f else null)

        return EnergySnapshot(
            timestampMs = now,
            socPercent = float(PROP_SOC)?.takeIf { it in 0f..100f },
            odometerKm = int(PROP_ODOMETER)?.takeIf { it > 0 },
            energySinceStartKwh = energy(PROP_ENERGY_SINCE_START),
            energySinceChargeKwh = energy(PROP_ENERGY_SINCE_CHARGE),
            climateSinceStartKwh = energy(PROP_CLIMATE_SINCE_START),
            accessoriesSinceStartKwh = energy(PROP_ACCESSORIES_SINCE_START),
            regenSinceStartKwh = energy(PROP_REGEN_SINCE_START),
            auxSinceStartKwh = energy(PROP_STOCK_AUX_SINCE_START),
            charging = charging,
            chargeType = chargeType(),
            // Pas de propriété de puissance : c'est le produit, le courant étant négatif en charge.
            powerKw = if (volts != null && amperes != null) -volts * amperes / 1000f else null,
            rangeKm = int(PROP_RANGE)?.takeIf { it in 1..1500 },
            // Déjà en km/h chez SAIC malgré la spec AOSP : voir MG4Hardware.getVehicleSpeedKmh().
            speedKmh = MG4Hardware.getVehicleSpeedKmh()?.takeIf { it in 0f..300f },
            outsideTempC = MG4Hardware.getOutsideTempCelsius(),
        )
    }

    /** Valeurs BRUTES des signaux de charge, pour le module du combiné et la sonde `MG4_CHARGE`. */
    data class ChargeRaw(
        val statut: Int?,
        val prise: Int?,
        val ac: Int?,
        val dc: Int?,
        val restant: Int?,
        val cible: Int?,
        val trappe: Int? = null,
        val dcInvalide: Int? = null,
    )

    /** Huit lectures. Appeler hors du fil principal. */
    fun chargeRaw(): ChargeRaw = ChargeRaw(
        statut = int(PROP_CHARGE_STATUS),
        prise = int(PROP_CHARGE_PLUG),
        ac = int(PROP_PLUG_AC),
        dc = int(PROP_PLUG_DC),
        restant = int(PROP_CHARGE_TIME),
        cible = int(PROP_CHARGE_TARGET),
        trappe = int(PROP_CHARGE_DOOR),
        dcInvalide = int(PROP_PLUG_DC_INVALID),
    )

    /** La voiture charge-t-elle ([ChargeDisplay.enCharge]) ? `null` si illisible. Une seule lecture. */
    fun charging(): Boolean? = ChargeDisplay.enCharge(int(PROP_CHARGE_STATUS))

    /** Compteur kilométrique total, en km (issue #268) ; `null` s'il ne se lit pas. Une seule lecture. */
    fun odometerKm(): Int? = int(PROP_ODOMETER)?.takeIf { it > 0 }

    /** Autonomie annoncée par la batterie, en km ; `null` hors de 1..1500. Une seule lecture. */
    fun rangeKm(): Int? = int(PROP_RANGE)?.takeIf { it in 1..1500 }

    /** Prise branchée (charge finie ou non) ? `null` si aucun des deux signaux de prise ne se lit. */
    fun plugged(): Boolean? {
        val ac = int(PROP_PLUG_AC)
        val dc = int(PROP_PLUG_DC)
        if (ac == null && dc == null) return null
        return ChargeDisplay.priseSignalee(ac, dc)
    }

    /** Type de prise branchée, `null` si aucune (ou illisible). */
    fun plugType(): ChargeType? = chargeType()

    /** Code de la limite de charge (voir `ChargeLimit.pct`), `null` si illisible. */
    fun chargeLimitCode(): Int? = int(PROP_CHARGE_TARGET)

    /**
     * Limite de charge ([ChargeLimit], pop-up de charge, 2026-10-16). Voie d'origine sur SWI133
     * comme sur A9 : `CarBMSManager.setGlobalProperty(Integer, 0x2140f40c, code)` (service SAIC
     * `VehicleChargingBinder`, appli `EvCharge` des A9). Repli : la même propriété par le
     * CarPropertyManager, zone globale puis zone 0. Passe par [VehicleWriteGate] comme toute
     * écriture. Vrai si une voie a accepté — la voiture, elle, peut encore refuser : relire.
     */
    fun setChargeLimitPercent(pct: Int): Boolean {
        val code = ChargeLimit.code(pct)
        if (!VehicleWriteGate.allow("limite de charge $pct %")) return false
        return ecrireBms(PROP_CHARGE_TARGET, code, "limite de charge → $pct % (code $code)")
    }

    /** Code du courant de charge AC ([ChargeCurrent]), `null` si illisible ou hors de 1..4. */
    fun acCurrentCode(): Int? = int(PROP_AC_CURRENT)?.takeIf { ChargeCurrent.valide(it) }

    /**
     * Courant de charge AC (#215) : même voie que la limite ([setChargeLimitPercent]) sur la
     * propriété 0x2140f40b, code 1..4 (6 A, 8 A, 16 A, Max). Vrai si une voie a accepté : relire.
     */
    fun setAcCurrentCode(code: Int): Boolean {
        if (!ChargeCurrent.valide(code)) return false
        val quoi = "courant de charge AC → ${ChargeCurrent.amperes(code)?.let { "$it A" } ?: "Max"} (code $code)"
        if (!VehicleWriteGate.allow(quoi)) return false
        return ecrireBms(PROP_AC_CURRENT, code, quoi)
    }

    /** Interrupteur de charge lu ([ChargeControl]) : 1 démarrée, 2 arrêtée, 3 préparation ; `null` si illisible. */
    fun chargeControl(): Int? = int(PROP_CHARGE_CONTROL)?.takeIf { it in 0..ChargeControl.PREPARING }

    /** Démarre ([ChargeControl.START]) ou arrête ([ChargeControl.STOP]) la charge. Vrai si une voie a accepté : relire. */
    fun setChargeControl(code: Int): Boolean {
        if (code != ChargeControl.START && code != ChargeControl.STOP) return false
        val quoi = if (code == ChargeControl.START) "démarrage de la charge (1)" else "arrêt de la charge (2)"
        if (!VehicleWriteGate.allow(quoi)) return false
        return ecrireBms(PROP_CHARGE_CONTROL, code, quoi)
    }

    /** Statut brut de la prise de charge : charge ([ChargeDisplay]) ou V2L ([V2l.phase]). Une seule lecture. */
    fun chargeStatus(): Int? = int(PROP_CHARGE_STATUS)

    /** Tout ce que la voiture dit du V2L. Dix lectures : hors du fil principal, et seulement pendant un V2L. */
    fun v2lRaw(): V2l.Raw = V2l.Raw(
        statut = int(PROP_CHARGE_STATUS),
        control = int(PROP_V2L_CONTROL)?.takeIf { it in 0..ChargeControl.PREPARING },
        stopCode = int(PROP_V2L_STOP),
        response = int(PROP_V2L_STOP_RESPONSE),
        reason = int(PROP_V2L_REASON),
        controlResult = int(PROP_V2L_RESULT),
        minutes = int(PROP_V2L_TIME),
        minutesInvalid = int(PROP_V2L_TIME_INVALID),
        range = int(PROP_V2L_RANGE),
        rangeInvalid = int(PROP_V2L_RANGE_INVALID),
    )

    /** Démarre ([ChargeControl.START]) ou arrête ([ChargeControl.STOP]) le V2L. Vrai si une voie a accepté : relire. */
    fun setV2lControl(code: Int): Boolean {
        if (code != ChargeControl.START && code != ChargeControl.STOP) return false
        val quoi = if (code == ChargeControl.START) "démarrage du V2L (1)" else "arrêt du V2L (2)"
        if (!VehicleWriteGate.allow(quoi)) return false
        return ecrireBms(PROP_V2L_CONTROL, code, quoi)
    }

    /** Niveau de batterie où le V2L s'arrête, 20 à 80 %. Vrai si une voie a accepté : relire. */
    fun setV2lStopPercent(pct: Int): Boolean {
        val code = V2l.code(pct)
        val quoi = "arrêt du V2L à ${V2l.pct(code)} % (code $code)"
        if (!VehicleWriteGate.allow(quoi)) return false
        return ecrireBms(PROP_V2L_STOP, code, quoi)
    }

    /** Charge programmée de la voiture ([ChargeSchedule]) ; `null` si elle ne la donne pas. Cinq lectures. */
    fun chargeSchedule(): ChargeSchedule? {
        val controle = int(ChargeSchedule.CONTROL) ?: return null
        return ChargeSchedule.read(controle, int(ChargeSchedule.START_HOUR), int(ChargeSchedule.START_MINUTE),
            int(ChargeSchedule.END_HOUR), int(ChargeSchedule.END_MINUTE))
    }

    /**
     * Règle la charge programmée : les heures, puis l'interrupteur, un instant après — l'ordre et le délai des A9.
     * Vrai si tout est parti : relire. Hors du fil principal.
     */
    fun setChargeSchedule(s: ChargeSchedule): Boolean {
        val ecrits = s.writes()
        if (ecrits.isEmpty()) return false
        val quoi = "charge programmée → " + if (s.on) "%02d:%02d à %02d:%02d%s".format(java.util.Locale.US, s.start / 60, s.start % 60,
            s.end / 60, s.end % 60, if (s.keepGoing) ", puis jusqu'à la limite" else "") else "coupée"
        if (!VehicleWriteGate.allow(quoi)) return false
        return ecrits.all { (prop, valeur) ->
            if (prop == ChargeSchedule.CONTROL && ecrits.size > 1) Thread.sleep(SCHEDULE_DELAY_MS)
            ecrireBms(prop, valeur, "$quoi (0x${Integer.toHexString(prop)} = $valeur)")
        }
    }

    /** Verrou de la prise lu ([ChargePortLock]) : 1 verrouillée, 2 déverrouillée, 0 indisponible ; `null` si illisible. */
    fun portLock(): Int? = int(PROP_PORT_LOCK)?.takeIf { it in 0..ChargePortLock.UNLOCK }

    /** Verrouille ([ChargePortLock.LOCK]) ou déverrouille ([ChargePortLock.UNLOCK]) la prise. Vrai si une voie a accepté : relire. */
    fun setPortLock(code: Int): Boolean {
        if (code != ChargePortLock.LOCK && code != ChargePortLock.UNLOCK) return false
        val quoi = if (code == ChargePortLock.LOCK) "verrouillage de la prise (1)" else "déverrouillage de la prise (2)"
        if (!VehicleWriteGate.allow(quoi)) return false
        return ecrireBms(PROP_PORT_LOCK, code, quoi)
    }

    /**
     * Écriture d'une propriété de charge : `CarBMSManager.setGlobalProperty(Integer, prop, code)`, la
     * voie des applis SAIC, puis la même propriété par le CarPropertyManager, zone globale puis 0.
     */
    private fun ecrireBms(prop: Int, code: Int, quoi: String): Boolean {
        val bms = MG4Hardware.car()?.let { car ->
            runCatching { car.javaClass.getMethod("getCarManager", String::class.java).invoke(car, "bms") }.getOrNull()
        }
        if (bms != null) {
            val ok = runCatching {
                bms.javaClass.getMethod("setGlobalProperty", Class::class.java, Int::class.javaPrimitiveType, Any::class.java)
                    .invoke(bms, Integer::class.java, prop, code)
            }
            if (ok.isSuccess) {
                AppLogger.i(CHARGE_TAG, "$quoi par le gestionnaire bms")
                return true
            }
            AppLogger.w(CHARGE_TAG, "$quoi par le gestionnaire bms : ${ok.exceptionOrNull()?.let { (it.cause ?: it).javaClass.simpleName + " " + (it.cause ?: it).message }}")
        }
        val cpm = MG4Hardware.carPropertyManager() ?: return false
        for (zone in intArrayOf(AREA_GLOBAL, 0)) {
            val ok = runCatching {
                cpm.javaClass.getMethod("setIntProperty", Int::class.java, Int::class.java, Int::class.java)
                    .invoke(cpm, prop, zone, code)
            }
            if (ok.isSuccess) {
                AppLogger.i(CHARGE_TAG, "$quoi par le CPM, zone 0x${Integer.toHexString(zone)}")
                return true
            }
        }
        AppLogger.w(CHARGE_TAG, "$quoi : aucune voie n'a accepté l'écriture")
        return false
    }

    /**
     * Pourcentage de batterie seul, pour l'automatisation qui le surveille en roulant : une
     * propriété au lieu de la quinzaine que lit [read]. Mêmes garde-fous — hors de 0..100, c'est
     * une lecture ratée, pas une valeur.
     */
    fun soc(): Float? = float(PROP_SOC)?.takeIf { it in 0f..100f }

    /**
     * Puissance qui sort de la batterie, en kW : positive en décharge, négative quand elle se
     * remplit (récupération). Le signe est l'inverse de [EnergySnapshot.powerKw], pensé pour la
     * charge. Deux lectures seulement, pour pouvoir être appelée chaque seconde en roulant.
     * Une tension ou un courant hors de sa plage donne `null` : voir [PowerIntegrator.batteryPowerKw].
     */
    fun dischargeKw(): Float? =
        PowerIntegrator.batteryPowerKw(float(PROP_PACK_VOLTAGE), float(PROP_PACK_CURRENT))

    /**
     * Capacité de la batterie annoncée par le véhicule, en kWh — `null` si la propriété ne répond
     * pas ou rend une valeur invraisemblable.
     *
     * **La MG4 ne la publie pas** : sondée le 2026-09-20 sur SWI133, la propriété rend 0,0. Le
     * réglage manuel reste donc la seule source. La lecture est gardée parce qu'elle ne coûte rien
     * et que les firmwares A9 pourraient, eux, répondre.
     *
     * AOSP la donne en Wh ; certains véhicules la publient déjà en kWh, d'où les deux échelles
     * acceptées. Elle sert de valeur par défaut au réglage de l'onglet Statistiques : c'est mieux
     * qu'un 62 arbitraire, sans priver l'utilisateur du dernier mot — la valeur annoncée peut être
     * la capacité brute, alors que le calcul demande la capacité utile.
     */
    fun batteryCapacityKwh(): Float? {
        // Propriété AOSP et non SAIC : sa zone n'est pas forcément celle des propriétés vendeur,
        // on tente donc les deux, comme la sonde le fait pour tout le reste.
        val brut = float(PROP_BATTERY_CAPACITY) ?: floatAt(PROP_BATTERY_CAPACITY, 0) ?: return null
        val kwh = if (brut > 1000f) brut / 1000f else brut
        return kwh.takeIf { it in StatsSettings.MIN_CAPACITY_KWH..StatsSettings.MAX_CAPACITY_KWH }
    }

    /** Type de prise : voir [ChargeDisplay.type] (alternatif 2 / continu 0 en AC, 4 / 1 en DC). */
    private fun chargeType(): ChargeType? = ChargeDisplay.type(int(PROP_PLUG_AC), int(PROP_PLUG_DC))

    /** Compteur d'énergie : négatif impossible, sentinelle exclue. */
    private fun energy(prop: Int): Float? = float(prop)?.takeIf { it >= 0f }

    private fun float(prop: Int): Float? = floatAt(prop, AREA_GLOBAL)

    private fun floatAt(prop: Int, area: Int): Float? {
        val cpm = MG4Hardware.carPropertyManager() ?: return null
        val value = runCatching {
            cpm.javaClass.getMethod("getFloatProperty", Int::class.java, Int::class.java)
                .invoke(cpm, prop, area) as? Float
        }.getOrNull() ?: return null
        if (!value.isFinite()) return null
        return value.takeIf { it != SENTINEL_MEASURE && it != SENTINEL_HALF }
    }

    private fun int(prop: Int): Int? {
        val cpm = MG4Hardware.carPropertyManager() ?: return null
        return runCatching {
            cpm.javaClass.getMethod("getIntProperty", Int::class.java, Int::class.java)
                .invoke(cpm, prop, AREA_GLOBAL) as? Int
        }.getOrNull()
    }
}
