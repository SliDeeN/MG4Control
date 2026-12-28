package com.mg4.control.hardware

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import com.mg4.control.debug.AppLogger
import com.mg4.control.model.ChargeEnergy
import com.mg4.control.model.ChargeSession
import com.mg4.control.model.ChargeType
import com.mg4.control.model.EnergyCheck
import com.mg4.control.model.EnergySnapshot
import com.mg4.control.model.LastReading
import com.mg4.control.model.PowerIntegrator
import com.mg4.control.model.StatsTracker
import com.mg4.control.model.Trip
import com.mg4.control.service.ChargeMonitor
import com.mg4.control.stats.StatsStore
import com.mg4.control.util.FirmwareInfo

/**
 * Collecteur de l'onglet Statistiques : relève le véhicule à intervalle régulier, confie les
 * instantanés à [StatsTracker] et enregistre ce qui se termine.
 *
 * Tourne dans le service, donc tant que l'application vit — et **seulement si l'utilisateur a
 * activé l'enregistrement**. Sans ce garde-fou, une fonctionnalité de confort se mettrait à écrire
 * l'historique de déplacements de quelqu'un qui ne l'a pas demandé.
 *
 * Aucune écriture véhicule, aucun verrou de réveil : quand le boîtier se coupe pour la nuit, les
 * relevés s'arrêtent avec lui — et tenir la machine éveillée des heures durant viderait la batterie
 * 12 V pour rien. La charge de nuit est donc **reconstituée au réveil**, en confrontant le premier
 * échantillon au dernier relevé enregistré : voir [StatsTracker.recover].
 */
object StatsCollector {

    private const val TAG = "MG4_STATS"

    /** Assez fin pour dater un trajet à la demi-minute, assez lâche pour ne rien coûter. */
    private const val TICK_MS = 30_000L

    /**
     * Cadence en roulant. La distance vient de l'intégration de la vitesse, faute d'odomètre plus
     * fin que le kilomètre : à trente secondes, un trapèze couvrirait un demi-kilomètre de route
     * sur une seule droite, et l'intégration ne ferait pas mieux que l'odomètre qu'elle remplace.
     */
    private const val TICK_DRIVING_MS = 10_000L

    /**
     * Cadence de la puissance batterie pendant un trajet (issue #117). Dix secondes seraient bien
     * trop lâches pour elle : une accélération ou un freinage ne dure que quelques secondes.
     */
    private const val TICK_POWER_MS = 1_000L

    private val thread = HandlerThread("mg4-stats").apply { start() }
    private val worker = Handler(thread.looper)

    private var store: StatsStore? = null
    /** Pour lire le profil actif à chaque relevé (trajets découpés par profil, 2026-11-05). */
    @Volatile private var appContext: Context? = null
    /** Nom du dernier profil lu : relu seulement quand le profil change. */
    private var profilLu: Pair<String, String?>? = null
    private var tracker: StatsTracker? = null

    @Volatile
    private var running = false

    /** Pour ne signaler l'horloge fausse qu'une fois par épisode, et non à chaque relevé. */
    private var horlogeSignalee = false

    /**
     * Un trajet se termine à l'instant où la voiture quitte READY — et c'est aussi l'instant où le
     * boîtier s'apprête à couper l'application. Attendre le tic suivant, trente secondes plus tard,
     * revenait à jouer le trajet à pile ou face : on relève donc **immédiatement** au changement.
     */
    private val readyListener = ReadyWatcher.Listener { ready, _ ->
        worker.post {
            if (running) {
                worker.removeCallbacks(powerTick)
                // Départ : on repart de zéro. Arrivée : un dernier point AVANT le relevé qui clôt
                // le trajet, puisque c'est lui qui consigne la comparaison.
                if (ready) { integrator.reset(); vitesses.reset() } else integrer()
                suivreAltitude(ready)
                sample()
                if (ready) worker.post(powerTick)
                // La cadence dépend du contact : on la réarme tout de suite au lieu d'attendre
                // un tic qui peut être à trente secondes.
                worker.removeCallbacks(tick)
                worker.postDelayed(tick, interval())
            }
        }
    }

    private fun interval(): Long =
        if (ReadyWatcher.ready == true) TICK_DRIVING_MS else TICK_MS

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            sample()
            worker.postDelayed(this, interval())
        }
    }

    /**
     * Énergie du trajet en cours par intégration de la puissance batterie, en parallèle des
     * compteurs du véhicule. Elle prend leur relais là où ils restent à zéro — la décision revient
     * à [StatsTracker] — et sa comparaison avec eux est consignée en fin de trajet (voir [comparer]).
     */
    private val integrator = PowerIntegrator()

    /** Distance du trajet, vitesse lue chaque seconde sur le même tic (2026-11-05). */
    private val vitesses = com.mg4.control.model.SpeedIntegrator()

    /** Le relevé, complété de l'énergie intégrée depuis le début du trajet quand il y en a une. */
    private fun avecIntegration(s: EnergySnapshot): EnergySnapshot {
        val r = integrator.result()
        val v = vitesses.result()
        var res = s
        if (r.samples > 0) res = res.copy(tripConsumedKwh = r.consumedKwh, tripRegenKwh = r.regenKwh)
        if (v.samples > 0) res = res.copy(tripDistanceKm = v.km)
        return res
    }

    /**
     * Les compteurs d'énergie ne sont alimentés à coup sûr que sur SWI132 et SWI133 (issue #117,
     * retours du 2026-10-06) : muets sur SWI68, SWI69 et SWI165, jamais mesurés sur SWI131.
     *
     * Une erreur dans cette liste est sans gravité : un compteur qui avance fait toujours foi,
     * seul le seuil [StatsTracker.MUTE_COUNTER_KWH] dépend de la réponse.
     */
    private fun compteursAttendus(): Boolean = when (FirmwareInfo.getGeneration()) {
        FirmwareInfo.Gen.SWI132, FirmwareInfo.Gen.SWI133 -> true
        else -> false
    }

    private val powerTick = object : Runnable {
        override fun run() {
            if (!running || ReadyWatcher.ready != true) return
            integrer()
            worker.postDelayed(this, TICK_POWER_MS)
        }
    }

    /** Temps monotone : l'horloge du boîtier peut sauter, voire se réveiller en 2019. */
    private fun integrer() {
        val t = SystemClock.elapsedRealtime()
        runCatching { integrator.add(t, if (ChargeMonitor.v2lEnMarche) 0f else EnergyReader.dischargeKw()) }
        // Déjà en km/h chez SAIC : voir MG4Hardware.getVehicleSpeedKmh().
        runCatching { vitesses.add(t, MG4Hardware.getVehicleSpeedKmh()?.takeIf { it in 0f..300f }) }
    }

    fun startIfEnabled(context: Context) {
        if (StatsStore(context).isEnabled()) start(context)
    }

    fun setEnabled(context: Context, on: Boolean) {
        val s = StatsStore(context)
        s.saveSettings(s.settings().copy(enabled = on))
        AppLogger.i(TAG, "enregistrement ${if (on) "activé" else "désactivé"}")
        // Le suivi de charge (2 s) sert aussi les Statistiques : il suit cet interrupteur (issue #156).
        ChargeMonitor.refresh(context)
        if (on) {
            start(context)
        } else {
            // Sans ça, une reprise des mois plus tard reconstituerait une « charge » couvrant
            // tout l'intervalle. Le point de comparaison meurt avec l'enregistrement.
            s.saveLastReading(null)
            stop()
        }
    }

    private fun start(context: Context) {
        val app = context.applicationContext
        appContext = app
        worker.post {
            if (running) return@post
            running = true
            val s = StatsStore(app)
            store = s
            val t = StatsTracker(s.settings().effectiveCapacityKwh, countersExpected = compteursAttendus())
            tracker = t
            // Ce qui restait ouvert au démarrage précédent se referme ici, avec son dernier relevé
            // connu : c'est ce qui sauve les trajets dont la fin coïncide avec l'extinction.
            val repris = t.recover(s.pending(), s.lastReading())
            if (repris.isNotEmpty()) {
                AppLogger.i(TAG, "reprise au démarrage : ${repris.size} enregistrement(s) en attente")
                repris.forEach { enregistrer(s, it) }
                s.savePending(null)
            }
            // La voiture annonce sa capacité : meilleure valeur par défaut qu'un nombre écrit
            // en dur, et sans effet si l'utilisateur a déjà réglé la sienne.
            EnergyReader.batteryCapacityKwh()?.let { s.adoptVehicleCapacity(it) }
            ReadyWatcher.add(readyListener)
            worker.post(tick)
            AppLogger.i(TAG, "collecte active (capacité ${s.settings().capacityKwh} kWh × état de santé " +
                "${s.settings().stateOfHealthPercent} %, " +
                "compteurs d'énergie ${if (compteursAttendus()) "attendus" else "non alimentés sur ce firmware"})")
        }
    }

    private fun stop() {
        worker.post {
            if (!running) return@post
            running = false
            worker.removeCallbacks(tick)
            worker.removeCallbacks(powerTick)
            integrator.reset()
            vitesses.reset()
            suivreAltitude(false)
            ReadyWatcher.remove(readyListener)
            tracker = null
            store = null
            AppLogger.i(TAG, "collecte arrêtée")
        }
    }

    /** Le profil actif et son nom, ajoutés au relevé : le trajet se découpe par profil ([com.mg4.control.model.TripSegments]). */
    private fun avecProfil(s: com.mg4.control.model.EnergySnapshot): com.mg4.control.model.EnergySnapshot {
        val ctx = appContext ?: return s
        val id = runCatching { com.mg4.control.profile.ActiveProfile.id(ctx) }.getOrNull() ?: return s
        val nom = profilLu?.takeIf { it.first == id }?.second
            ?: runCatching { com.mg4.control.profile.ProfileManager(ctx).getAll().firstOrNull { it.id == id }?.name }.getOrNull()
                .also { profilLu = id to it }
        return s.copy(profileId = id, profileName = nom)
    }

    // ── Altitude GPS, pour le dénivelé de la courbe du trajet (2026-11-05) ─────────────────

    /** Dernière altitude reçue et son instant (`elapsedRealtime`). */
    @Volatile private var altitude: Pair<Long, Float>? = null
    private var altitudeSuivie = false
    /** Relevés du trajet avec et sans altitude : journalisés à l'arrivée. */
    private var altitudesVues = 0
    private var altitudesTotal = 0

    /** Une altitude plus vieille ne décrit plus l'endroit où roule la voiture. */
    private const val ALTITUDE_MAX_AGE_MS = 25_000L

    /**
     * Altitude GPS suivie pendant le trajet (m), si elle a moins de [ALTITUDE_MAX_AGE_MS] ; `null`
     * sinon (hors READY, pas de position). Lue par le module « Graphique » de l'écran conducteur
     * (2026-11-20) : la même source que le dénivelé des Statistiques, qui marche en voiture.
     */
    fun recentAltitude(): Float? {
        val (ms, alt) = altitude ?: return null
        return alt.takeIf { SystemClock.elapsedRealtime() - ms <= ALTITUDE_MAX_AGE_MS }
    }

    private val ecouteAltitude = object : android.location.LocationListener {
        override fun onLocationChanged(l: android.location.Location) {
            if (l.hasAltitude() && !(l.latitude == 0.0 && l.longitude == 0.0))
                altitude = SystemClock.elapsedRealtime() to l.altitude.toFloat()
        }
        @Deprecated("API 28") override fun onStatusChanged(p: String?, s: Int, b: android.os.Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }

    /**
     * Position suivie seulement sous contact, sur `fused` (le GPS de la T-Box, voir
     * [com.mg4.control.automation.RuleServices]) et `gps`, toutes les 5 s : le relevé prend la plus
     * récente. Une demande refusée est seulement journalisée — la courbe se passe alors d'altitude.
     */
    @android.annotation.SuppressLint("MissingPermission")
    private fun suivreAltitude(on: Boolean) {
        if (on == altitudeSuivie) return
        val ctx = appContext ?: return
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager ?: return
        altitudeSuivie = on
        if (on) {
            altitude = null
            altitudesVues = 0
            altitudesTotal = 0
            for (p in listOf("fused", android.location.LocationManager.GPS_PROVIDER)) {
                runCatching { lm.requestLocationUpdates(p, 5_000L, 0f, ecouteAltitude, thread.looper) }
                    .onFailure { AppLogger.w(TAG, "altitude : suivi $p refusé — ${it.message}") }
            }
        } else {
            runCatching { lm.removeUpdates(ecouteAltitude) }
            if (altitudesTotal > 0) AppLogger.i(TAG, "altitude GPS : $altitudesVues/$altitudesTotal relevés du trajet")
            altitude = null
        }
    }

    private fun avecAltitude(s: EnergySnapshot): EnergySnapshot {
        if (!altitudeSuivie) return s
        altitudesTotal++
        val (ms, alt) = altitude ?: return s
        if (SystemClock.elapsedRealtime() - ms > ALTITUDE_MAX_AGE_MS) return s
        altitudesVues++
        return s.copy(altitudeM = alt)
    }

    /** Un relevé, sur le fil du collecteur. Toute erreur reste sans conséquence : on réessaie. */
    private fun sample() {
        val s = store ?: return
        val t = tracker ?: return
        // Application lancée voiture déjà en READY : aucun changement ne déclencherait le suivi.
        suivreAltitude(ReadyWatcher.ready == true)
        runCatching {
            val snapshot = avecAltitude(avecProfil(avecIntegration(EnergyReader.read())))
            // Horloge d'usine au réveil : on n'écrit rien, surtout pas le point de comparaison —
            // daté de 2018, il ferait d'une charge de nuit une session de sept ans.
            if (!StatsTracker.clockPlausible(snapshot.timestampMs)) {
                if (!horlogeSignalee) {
                    horlogeSignalee = true
                    AppLogger.w(TAG, "horloge non synchronisée " +
                        "(${java.util.Date(snapshot.timestampMs)}) : relevés ignorés")
                }
                return@runCatching
            }
            if (horlogeSignalee) {
                horlogeSignalee = false
                AppLogger.i(TAG, "horloge synchronisée : relevés repris")
            }
            t.onSnapshot(snapshot, ReadyWatcher.ready).forEach { enregistrer(s, it) }
            // L'état courant est réécrit après CHAQUE relevé : si le boîtier coupe entre deux,
            // le démarrage suivant retrouve le trajet et le clôt à son dernier point connu.
            s.savePending(t.pendingState().takeIf { !it.isEmpty })
            // Et le dernier pourcentage connu, lui, est gardé même quand rien n'est en cours :
            // c'est le point de comparaison qui rendra visible une charge de nuit.
            snapshot.socPercent?.let { s.saveLastReading(LastReading(snapshot.timestampMs, it)) }
        }.onFailure { AppLogger.w(TAG, "relevé manqué : ${it.javaClass.simpleName} ${it.message}") }
    }

    private fun enregistrer(s: StatsStore, event: StatsTracker.Event) = when (event) {
        is StatsTracker.Event.TripEnded   -> {
            // Les réglages sont relus à chaque fin de trajet : le filtre a pu changer en route.
            val reglages = s.settings()
            if (reglages.records(event.trip)) s.addTrip(event.trip)
            else AppLogger.i(TAG, "trajet ignoré : ${event.trip.distance} km, " +
                "sous le minimum de ${reglages.minTripKm} km")
            // La comparaison reste consignée : c'est un outil de diagnostic, pas de l'historique.
            comparer(s, event.trip)
        }
        // Le suivi garde la capacité de son démarrage : celle du moment fait foi, au cas où la
        // batterie aurait été corrigée pendant la charge.
        // Le prix du kWh corrigé dans le pop-up de charge vaut pour CETTE charge : il suit la session.
        is StatsTracker.Event.ChargeEnded ->
            s.addCharge(ChargeMonitor.avecTarif(affiner(s, event.session.withCapacity(s.settings().effectiveCapacityKwh))))
    }

    /**
     * L'énergie retenue pour la charge (issue #156, voir [ChargeEnergy]) : en DC, mesurée si le
     * suivi de charge l'a vue, sinon tirée de la table apprise ; en AC, le pourcentage, comme
     * avant. Les trois valeurs sont consignées, pour comparer avec la borne.
     */
    private fun affiner(s: StatsStore, session: ChargeSession): ChargeSession {
        val obs = ChargeMonitor.observation(session)
        val type = session.type ?: obs?.type
        val capacite = s.settings().effectiveCapacityKwh
        // Le plus ancien des deux débuts : celui du suivi (2 s) d'ordinaire, celui de l'onglet
        // quand la charge avait commencé avant que le suivi ne la voie (écran rallumé en cours de
        // charge, application relancée) — ce début-là sera estimé, pas perdu.
        val socDebut = listOfNotNull(session.socStart, obs?.socDebut).minOrNull()
        val r = ChargeEnergy.calculer(type, socDebut, session.socEnd, capacite, obs, s.socTable(ChargeType.DC))
        val table = type?.let { t -> socDebut?.let { d -> session.socEnd?.let { f ->
            s.socTable(t).estimer(d, f, capacite / 100f) } } }
        AppLogger.i(TAG, "énergie de la charge ${type?.name ?: "type ?"} " +
            "(${socDebut ?: "?"} → ${session.socEnd ?: "?"} %) : pourcentage ${session.energyKwh ?: "?"} kWh · " +
            "mesurée ${obs?.let { "%.1f".format(java.util.Locale.US, it.energieKwh) + if (it.complete) " (en entier)" else " (en partie)" } ?: "non vue"} · " +
            "table ${table?.let { "%.1f".format(java.util.Locale.US, it.kwh) + " (${it.tranchesApprises}/${it.tranches} tranches apprises)" } ?: "?"} " +
            "→ ${r.kwh ?: "?"} kWh retenus (${r.source.name})")
        return session.copy(
            type = type,
            socStart = socDebut,
            energyKwh = r.kwh ?: session.energyKwh,
            measuredPowerKw = r.puissanceKw ?: session.measuredPowerKw,
            energySource = r.source,
        )
    }

    /**
     * Consigne, pour le trajet qui se termine, l'énergie intégrée à côté de celle des compteurs
     * et du pourcentage de batterie. Sur SWI133 et SWI132, où les compteurs fonctionnent, l'écart
     * dit ce que vaut l'intégration ; ailleurs, où ils restent à zéro, elle est la seule mesure.
     *
     * Un trajet repris au démarrage (application coupée avant sa fin) n'a pas de mesure intégrée :
     * elle vivait en mémoire. La ligne le dit au lieu d'afficher zéro.
     */
    private fun comparer(s: StatsStore, trip: Trip) {
        val ligne = EnergyCheck(trip, integrator.result(), s.settings().effectiveCapacityKwh).line()
        integrator.reset()
        // Contrôle de la distance à la seconde (2026-11-05) : à côté de l'ancienne méthode et de l'odomètre.
        val v = vitesses.result()
        AppLogger.i(TAG, "distance · à la seconde ${trip.integratedKm ?: "?"} km (${v.samples} vitesses, ${v.gaps} trou(s)) · " +
            "à 10 s ${trip.distanceCheckKm ?: "?"} km · odomètre ${trip.distanceKm} km")
        vitesses.reset()
        s.addEnergyCheck(ligne)
        AppLogger.i(TAG, "énergie · $ligne")
    }
}
