package com.mg4.control.stats

import android.content.Context
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import com.mg4.control.debug.AppLogger
import com.mg4.control.model.ChargeSession
import com.mg4.control.model.ChargeType
import com.mg4.control.model.LastReading
import com.mg4.control.model.PendingState
import com.mg4.control.model.SocEnergyTable
import com.mg4.control.model.StatsHistory
import com.mg4.control.model.StatsSettings
import com.mg4.control.model.Trip
import java.io.File

/**
 * Historique des trajets et des charges.
 *
 * Contrairement aux profils, ça se compte en centaines d'entrées : le blob dans les préférences
 * partagées ne convient pas, d'où un fichier dans l'espace privé de l'application. L'écriture passe
 * par un fichier temporaire renommé, pour qu'une coupure d'alimentation en pleine sauvegarde — cas
 * ordinaire dans une voiture — ne laisse jamais un historique tronqué.
 *
 * La purge se fait à la lecture : c'est ce qui rend la durée de conservation réellement effective
 * sans tâche de fond, et le bouton « tout supprimer » n'est alors qu'une suppression de fichier.
 */
class StatsStore(private val context: Context) {

    companion object {
        private const val TAG = "MG4_STATS"
        private const val FILE_NAME = "stats_history.json"
        private const val PREFS = "mg4_stats"

        private const val KEY_ENABLED = "enabled"
        private const val KEY_RETENTION = "retention"
        private const val KEY_PRICE_AC = "price_ac"
        private const val KEY_PRICE_DC = "price_dc"
        private const val KEY_CURRENCY = "currency"
        private const val KEY_CAPACITY = "capacity_kwh"
        private const val KEY_LAST_MS = "last_reading_ms"
        private const val KEY_LAST_SOC = "last_reading_soc"
        private const val KEY_PENDING = "pending_state"
        private const val KEY_CAPACITY_USER = "capacity_user_set"
        private const val KEY_SKIP_SHORT = "skip_short_trips"
        private const val KEY_MIN_TRIP = "min_trip_km"
        private const val KEY_SOH = "state_of_health_percent"
        private const val KEY_ENERGY_CHECKS = "energy_checks"
        /** Table apprise de l'énergie par tranche de 1 %, une par type de prise (issue #156). */
        private const val KEY_SOC_TABLE_AC = "soc_energy_table_ac"
        private const val KEY_SOC_TABLE_DC = "soc_energy_table_dc"
        private const val MAX_ENERGY_CHECKS = 40
        /** Bandes du graphique d'un trajet (2026-11-05) : un choix pour tous les trajets. */
        private const val KEY_CURVE_SPEED = "curve_show_speed"
        private const val KEY_CURVE_ALTITUDE = "curve_show_altitude"

        /** Verrou de processus : le service écrit pendant que l'écran lit. */
        private val LOCK = Any()

        /**
         * Dernier historique lu ou écrit (2026-11-13) : l'écran des Statistiques le relisait et le
         * désérialisait en entier à chaque affichage, sur le fil principal. Toutes les écritures
         * passent par [write] et [clear], qui le tiennent à jour. Référence « souple » : sous
         * pression mémoire Android peut la libérer, et l'historique est alors simplement relu.
         * Sous [LOCK].
         */
        private var memo: java.lang.ref.SoftReference<StatsHistory>? = null
        private val gson = Gson()

        /**
         * Types explicites pour la relecture des deux listes.
         *
         * Indispensable en release : R8 efface le type générique des champs, et Gson rend alors
         * une liste de `LinkedTreeMap` qui explose au premier parcours. Les `TypeToken` anonymes,
         * eux, sont conservés par `proguard-rules.pro` — c'est le motif déjà éprouvé par les
         * profils, et le plantage du 2026-09-19 a montré ce qu'il en coûte de s'en écarter.
         */
        private val TRIPS: java.lang.reflect.Type = object : TypeToken<List<Trip>>() {}.type
        private val CHARGES: java.lang.reflect.Type = object : TypeToken<List<ChargeSession>>() {}.type

        private const val FIELD_TRIPS = "trips"
        private const val FIELD_CHARGES = "charges"

    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val file: File get() = File(context.filesDir, FILE_NAME)

    // ── Réglages ────────────────────────────────────────────────────────────

    fun settings(): StatsSettings = StatsSettings(
        enabled = prefs.getBoolean(KEY_ENABLED, false),
        retention = runCatching {
            StatsSettings.Retention.valueOf(
                prefs.getString(KEY_RETENTION, null) ?: StatsSettings.Retention.MONTHS_3.name
            )
        }.getOrDefault(StatsSettings.Retention.MONTHS_3),
        priceAc = prefs.getFloat(KEY_PRICE_AC, 0.187f),
        priceDc = prefs.getFloat(KEY_PRICE_DC, 0.45f),
        currency = prefs.getString(KEY_CURRENCY, "€") ?: "€",
        // Le réglage a longtemps été un nombre libre (62 par défaut) : la valeur enregistrée
        // rejoint ici la batterie la plus proche, sans migration à écrire.
        capacityKwh = StatsSettings.Battery.nearest(
            prefs.getFloat(KEY_CAPACITY, StatsSettings.DEFAULT_CAPACITY_KWH)
        ).usableKwh,
        skipShortTrips = prefs.getBoolean(KEY_SKIP_SHORT, false),
        minTripKm = prefs.getFloat(KEY_MIN_TRIP, StatsSettings.DEFAULT_MIN_TRIP_KM),
        stateOfHealthPercent = StatsSettings.clampSoh(prefs.getFloat(KEY_SOH, StatsSettings.DEFAULT_SOH)),
    )

    fun saveSettings(s: StatsSettings) {
        TripCostPrice.invalidate()
        prefs.edit {
            putBoolean(KEY_ENABLED, s.enabled)
            putString(KEY_RETENTION, s.retention.name)
            putFloat(KEY_PRICE_AC, s.priceAc)
            putFloat(KEY_PRICE_DC, s.priceDc)
            putString(KEY_CURRENCY, s.currency)
            putFloat(KEY_CAPACITY, s.capacityKwh)
            putBoolean(KEY_SKIP_SHORT, s.skipShortTrips)
            putFloat(KEY_MIN_TRIP, s.minTripKm)
            putFloat(KEY_SOH, s.stateOfHealthPercent)
        }
    }

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    fun curveSpeedShown(): Boolean = prefs.getBoolean(KEY_CURVE_SPEED, false)
    fun setCurveSpeedShown(on: Boolean) = prefs.edit { putBoolean(KEY_CURVE_SPEED, on) }
    fun curveAltitudeShown(): Boolean = prefs.getBoolean(KEY_CURVE_ALTITUDE, false)
    fun setCurveAltitudeShown(on: Boolean) = prefs.edit { putBoolean(KEY_CURVE_ALTITUDE, on) }

    // ── Énergie par tranche de 1 %, apprise pendant les charges vues (issue #156) ──

    private fun cleTable(type: ChargeType) = if (type == ChargeType.DC) KEY_SOC_TABLE_DC else KEY_SOC_TABLE_AC

    fun socTable(type: ChargeType): SocEnergyTable = SocEnergyTable.decoder(prefs.getString(cleTable(type), null))

    /**
     * Une tranche bouclée pendant une charge vue : rend faux si la mesure est refusée
     * (invraisemblable au regard de la capacité réglée).
     */
    fun learnSocBand(type: ChargeType, tranche: Int, kwh: Float): Boolean = synchronized(LOCK) {
        val t = socTable(type)
        val ok = t.observer(tranche, kwh, settings().effectiveCapacityKwh / 100f)
        if (ok) prefs.edit { putString(cleTable(type), t.encoder()) }
        ok
    }

    /**
     * Batterie choisie ou confirmée par l'utilisateur : la valeur lue sur le véhicule ne l'écrase
     * alors plus, et l'onglet Recharge cesse de lui demander de la vérifier.
     */
    fun capacityIsUserSet(): Boolean = prefs.getBoolean(KEY_CAPACITY_USER, false)

    fun markCapacityUserSet() = prefs.edit { putBoolean(KEY_CAPACITY_USER, true) }

    /**
     * Adopte la batterie que désigne la capacité annoncée par le véhicule, sauf si l'utilisateur
     * en a choisi une. L'historique suit, comme pour un choix fait à l'écran.
     */
    fun adoptVehicleCapacity(kwh: Float): Boolean {
        if (capacityIsUserSet()) return false
        val batterie = StatsSettings.Battery.nearest(kwh)
        if (batterie == settings().battery) return false
        saveSettings(settings().copy(capacityKwh = batterie.usableKwh))
        AppLogger.i(TAG, "capacité lue sur le véhicule : $kwh kWh → batterie ${batterie.nominalKwh} kWh")
        recalculateCharges(settings().effectiveCapacityKwh)
        return true
    }

    // ── Trajet ou charge en cours ───────────────────────────────────────────

    /**
     * L'état en cours va dans les préférences et non dans le fichier d'historique : il est réécrit
     * à chaque relevé, alors que l'historique ne bouge qu'à la fin d'un trajet.
     */
    fun savePending(state: PendingState?) {
        prefs.edit {
            if (state == null || state.isEmpty) remove(KEY_PENDING)
            else putString(KEY_PENDING, gson.toJson(state))
        }
    }

    /**
     * Dernier relevé connu. Deux valeurs simples plutôt qu'un JSON : elles sont écrites après
     * chaque échantillon, autant que ce soit le moins cher possible.
     */
    fun saveLastReading(last: LastReading?) {
        prefs.edit {
            if (last == null) {
                remove(KEY_LAST_MS)
                remove(KEY_LAST_SOC)
            } else {
                putLong(KEY_LAST_MS, last.timestampMs)
                putFloat(KEY_LAST_SOC, last.socPercent)
            }
        }
    }

    fun lastReading(): LastReading? {
        val ms = prefs.getLong(KEY_LAST_MS, 0L)
        val soc = prefs.getFloat(KEY_LAST_SOC, -1f)
        return if (ms > 0L && soc >= 0f) LastReading(ms, soc) else null
    }

    fun pending(): PendingState? = runCatching {
        prefs.getString(KEY_PENDING, null)?.let { gson.fromJson(it, PendingState::class.java) }
    }.getOrNull()

    // ── Historique ──────────────────────────────────────────────────────────

    /** Historique purgé de ce qui dépasse la durée de conservation. */
    fun history(): StatsHistory = synchronized(LOCK) { purged(read()) }

    fun addTrip(trip: Trip) = synchronized(LOCK) {
        val h = read()
        write(h.copy(trips = h.trips + trip))
        // Les deux distances sont journalisées séparément : sur un trajet dont l'odomètre tombe
        // rond, c'est le seul moyen de dire si l'intégration de la vitesse a bien travaillé.
        AppLogger.i(TAG, "trajet enregistré : ${trip.distance} km " +
            "(odomètre ${trip.distanceKm}, intégré ${trip.integratedKm ?: "aucun"}) · " +
            "${trip.netEnergyKwh} kWh · ${trip.outsideTempC ?: "?"} °C")
    }

    fun addCharge(session: ChargeSession) = synchronized(LOCK) {
        val h = read()
        write(h.copy(charges = h.charges + session))
        AppLogger.i(TAG, "charge enregistrée : ${session.energyKwh ?: "?"} kWh · " +
            "${session.socStart ?: "?"} % → ${session.socEnd ?: "?"} %" +
            if (session.reconstructed) " · reconstituée" else "")
    }

    /**
     * Recalcule l'énergie de toutes les charges enregistrées pour une autre batterie : corriger le
     * réglage doit corriger l'historique avec lui. Voir [ChargeSession.withCapacity].
     */
    fun recalculateCharges(capacityKwh: Float) = synchronized(LOCK) {
        val h = read()
        val charges = h.charges.map { it.withCapacity(capacityKwh) }
        if (charges != h.charges) write(h.copy(charges = charges))
        AppLogger.i(TAG, "batterie de $capacityKwh kWh : ${charges.size} charge(s) recalculée(s)")
    }

    /** Corrige le prix d'une session précise, ou rétablit le tarif par défaut avec `null`. */
    fun overrideTariff(startMs: Long, price: Float?) = synchronized(LOCK) {
        val h = read()
        write(h.copy(charges = h.charges.map {
            if (it.startMs == startMs) it.copy(tariffOverride = price) else it
        }))
    }

    /**
     * Complète une session reconstituée avec ce que l'utilisateur sait : le type de prise et les
     * horaires réels. Les bornes relevées ne sont pas touchées — elles identifient la session.
     */
    fun completeCharge(startMs: Long, type: ChargeType?, debutMs: Long?, finMs: Long?) =
        synchronized(LOCK) {
            val h = read()
            write(h.copy(charges = h.charges.map {
                if (it.startMs == startMs)
                    it.copy(type = type, userStartMs = debutMs, userEndMs = finMs)
                else it
            }))
            AppLogger.i(TAG, "session complétée : type=${type ?: "inconnu"} " +
                "horaires=${if (debutMs != null && finMs != null) "saisis" else "absents"}")
        }

    fun clear() = synchronized(LOCK) {
        runCatching { file.delete() }
        memo = null
        // Le journal de comparaison date et mesure des trajets, lui aussi : il part avec le reste.
        prefs.edit().remove(KEY_ENERGY_CHECKS).apply()
        AppLogger.i(TAG, "historique supprimé")
    }

    // ── Énergie intégrée contre compteurs (issue #117) ──────────────────────

    /**
     * Les dernières comparaisons, une ligne par trajet, pour le rapport de diagnostic.
     *
     * Gardées ici et non dans le journal de l'application, qui ne retient que ses dernières lignes :
     * une semaine de trajets domicile-travail doit tenir dans UN rapport, pris quand on veut.
     */
    fun energyChecks(): List<String> =
        prefs.getString(KEY_ENERGY_CHECKS, null)?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()

    fun addEnergyCheck(line: String) {
        val lignes = (energyChecks() + line.replace('\n', ' ')).takeLast(MAX_ENERGY_CHECKS)
        prefs.edit().putString(KEY_ENERGY_CHECKS, lignes.joinToString("\n")).apply()
    }

    fun sizeBytes(): Long = runCatching { if (file.exists()) file.length() else 0L }.getOrDefault(0L)

    // ── Fichier ─────────────────────────────────────────────────────────────

    private fun read(): StatsHistory {
        memo?.get()?.let { return it }
        val debut = android.os.SystemClock.elapsedRealtime()
        val lu = lireFichier() ?: return StatsHistory()
        memo = java.lang.ref.SoftReference(lu)
        // Lecture à froid (premier affichage, ou mémoire libérée) : de quoi la mesurer en voiture.
        val duree = android.os.SystemClock.elapsedRealtime() - debut
        if (duree >= 20L) AppLogger.i(TAG, "historique relu du fichier : $duree ms " +
            "(${sizeBytes() / 1024} ko, ${lu.trips.size} trajets, ${lu.charges.size} charges, " +
            "${if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) "fil principal" else "arrière-plan"})")
        return lu
    }

    /** Le fichier tel quel ; `null` s'il est illisible (rien n'est alors gardé en mémoire). */
    private fun lireFichier(): StatsHistory? = runCatching {
        if (!file.exists()) return StatsHistory()
        val racine = JsonParser.parseString(file.readText()).asJsonObject
        StatsHistory(
            trips = gson.fromJson(racine.get(FIELD_TRIPS), TRIPS) ?: emptyList(),
            charges = gson.fromJson(racine.get(FIELD_CHARGES), CHARGES) ?: emptyList(),
        )
    }.getOrElse {
        // Fichier illisible : on repart d'un historique vide plutôt que de planter l'écran.
        AppLogger.w(TAG, "historique illisible (${it.javaClass.simpleName}) — repart à vide")
        null
    }

    private fun write(h: StatsHistory) {
        TripCostPrice.invalidate()
        val ecrit = purged(h)
        runCatching {
            val temp = File(context.filesDir, "$FILE_NAME.tmp")
            temp.writeText(gson.toJson(ecrit))
            if (!temp.renameTo(file)) {
                file.writeText(temp.readText())
                temp.delete()
            }
            // Ce qui est maintenant dans le fichier : la prochaine lecture n'a rien à relire.
            memo = java.lang.ref.SoftReference(ecrit)
        }.onFailure {
            // Fichier dans un état incertain : la prochaine lecture le relira.
            memo = null
            AppLogger.w(TAG, "écriture de l'historique impossible : ${it.message}")
        }
    }

    private fun purged(h: StatsHistory): StatsHistory {
        val limite = System.currentTimeMillis() - settings().retention.days * 86_400_000L
        val trips = h.trips.filter { it.endMs >= limite }
        val charges = h.charges.filter { it.endMs >= limite }
        return if (trips.size == h.trips.size && charges.size == h.charges.size) h
               else StatsHistory(trips, charges)
    }
}
