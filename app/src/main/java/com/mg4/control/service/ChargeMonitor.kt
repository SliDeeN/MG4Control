package com.mg4.control.service

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import com.mg4.control.debug.AppLogger
import com.mg4.control.hardware.BatteryTypeConfig
import com.mg4.control.hardware.EnergyReader
import com.mg4.control.hardware.ReadyWatcher
import com.mg4.control.model.ChargeControl
import com.mg4.control.model.ChargeDisplay
import com.mg4.control.model.ChargeLimit
import com.mg4.control.model.ChargePortLock
import com.mg4.control.model.ChargeLog
import com.mg4.control.model.ChargeObservation
import com.mg4.control.model.ChargePoint
import com.mg4.control.model.ChargeSchedule
import com.mg4.control.model.ChargeSession
import com.mg4.control.model.ChargeType
import com.mg4.control.model.StatsTracker
import com.mg4.control.model.V2l
import com.mg4.control.model.V2lTracker
import com.mg4.control.stats.StatsStore
import com.mg4.control.util.ChargePopupSettings
import com.mg4.control.util.FirmwareInfo

/**
 * Suivi de la charge, pour le pop-up de charge (2026-10-16) et pour l'onglet Statistiques (issue
 * #156) : tourne dans le service dès que l'un des deux est actif, pop-up ouvert ou non — le
 * pop-up, lui, ne s'ouvre que si son option l'est.
 *
 *  - Prise signalée sans charge (borne rapide qui négocie) : une lecture toutes les [CHARGE_MS],
 *    pour voir le début de la charge à deux secondes près.
 *  - Pour les Statistiques : l'énergie mesurée et ce qui a été vu ([observation]), et la table de
 *    l'énergie par tranche de 1 % nourrie à chaque pourcentage franchi.
 *
 *  - Hors charge, une seule lecture toutes les [VEILLE_MS] : la voiture charge-t-elle ?
 *  - Dès qu'une charge commence — ou que l'application en découvre une —, une [ChargeLog] la suit
 *    depuis son début : puissance, niveau, énergie, et le pop-up s'ouvre (pas en READY).
 *  - Une charge qui reprend moins de [REPRISE_MS] après s'être arrêtée reste la même session : une
 *    borne rapide marque parfois une pause.
 *  - Au passage en READY, le pop-up se ferme ([ReadyWatcher]).
 *
 * V2L (2026-12-28) : un adaptateur branché ([V2l]) prend la place d'une charge ([V2lTracker]). Le pop-up s'ouvre
 * dès le branchement, READY compris — la voiture doit rester allumée —, et se ferme quand on retire l'adaptateur.
 *
 * Branchement (2026-12-29) : le pop-up s'ouvre dès qu'une prise est branchée, avant même la charge — connexion en
 * cours, « ne charge pas », attente d'une charge programmée ([ChargeSchedule], [Etat.attente]) —, une fois par
 * branchement VU ([BRANCHEMENT_MS]) : pas à chaque réveil d'une voiture déjà branchée.
 *
 * Écritures véhicule : la limite de charge, demandée par le curseur du pop-up ([demanderLimite]),
 * le courant de charge AC (#215, [demanderCourant]) et la marche / l'arrêt de la charge
 * ([demanderControle]), la charge programmée ([demanderProgrammation]), chacun suivi jusqu'à ce que la voiture le reflète. Le prix du kWh corrigé dans
 * le pop-up ne vaut que pour cette charge : il passe à la session de l'onglet Statistiques
 * ([avecTarif], [fixerPrix]).
 */
object ChargeMonitor {

    const val TAG = "MG4_CHARGE"

    private const val VEILLE_MS = 10_000L
    /** À l'arrêt (pas en READY), débranchée : on peut la brancher d'un instant à l'autre. */
    private const val VEILLE_ARRET_MS = 4_000L
    private const val CHARGE_MS = 2_000L
    /** Pop-up ouvert pendant la charge : la puissance chaque seconde. */
    private const val VISIBLE_MS = 1_000L
    /** Temps restant, limite, type de borne et autonomie : bougent peu. */
    private const val LENT_MS = 10_000L
    /**
     * Une charge qui reprend dans ce délai reste la même session. Deux minutes ne suffisaient pas :
     * en charge AC, SWI133 est passé par l'état 8 (pas en charge) pendant exactement deux minutes
     * avant de reprendre (diag du 2026-10-16), et la courbe repartait de zéro.
     */
    private const val REPRISE_MS = 10 * 60_000L
    /** Délai laissé à la voiture pour refléter une nouvelle limite avant de la dire refusée. */
    private const val CONSIGNE_MS = 20_000L
    /** Durée d'affichage du refus d'une limite. */
    private const val REFUS_MS = 8_000L
    /** Pop-up ouvert hors charge : niveau, limite, courant et verrou relus à ce rythme. */
    private const val VISIBLE_HORS_CHARGE_MS = 2_000L
    /** Charge programmée : relue à ce rythme, pop-up ouvert ou prise branchée. */
    private const val PLAGE_MS = 5_000L
    /** Débranchée il y a moins que ça : on vient de la brancher, ce n'est pas un réveil. */
    private const val BRANCHEMENT_MS = 3 * 60_000L
    /** Ouvert au branchement il y a moins que ça : fermé depuis, il ne revient pas au début de la charge. */
    private const val PAS_DEUX_FOIS_MS = 5 * 60_000L

    /** Ce que montre le pop-up : un instantané, construit sur le fil du suivi. */
    data class Etat(
        val enCharge: Boolean,
        val finie: Boolean,
        val type: ChargeType?,
        val soc: Float?,
        /** Puissance qui entre dans la batterie. */
        val kw: Float?,
        val kwMax: Float?,
        val energieKwh: Float,
        val dureeMin: Int,
        val restantMin: Int?,
        val limitePct: Int?,
        val limiteEnAttente: Boolean,
        /** Limite que la voiture n'a pas prise, montrée quelques secondes. */
        val limiteRefusee: Int?,
        val autonomieKm: Int?,
        val autonomieGagneeKm: Int?,
        val prix: Float,
        val prixCorrige: Boolean,
        val prixDefaut: Float,
        val devise: String,
        val debutHorlogeMs: Long?,
        val horlogeMs: Long,
        val ecouleMs: Long,
        val points: List<ChargePoint>,
        /** Courant de charge AC ([com.mg4.control.model.ChargeCurrent], code 1..4) : demandé, sinon lu. */
        val courantCode: Int? = null,
        val courantEnAttente: Boolean = false,
        /** Code que la voiture n'a pas pris, montré quelques secondes. */
        val courantRefuse: Int? = null,
        /** Interrupteur de charge ([com.mg4.control.model.ChargeControl]) : demandé, sinon lu. */
        val controle: Int? = null,
        val controleEnAttente: Boolean = false,
        /** Demande que la voiture n'a pas prise, montrée quelques secondes. */
        val controleRefuse: Int? = null,
        /** Prise branchée ; `null` si elle ne se lit pas. Vraie en charge. */
        val branchee: Boolean? = null,
        /** Prise tout juste branchée : la voiture et la borne se connectent. */
        val connexion: Boolean = false,
        /** Hors charge, la voiture dit la charge arrêtée (statut 8) et non terminée. */
        val arretee: Boolean = false,
        /** Aucune charge suivie depuis le démarrage : le pop-up ouvert au raccourci, sans courbe ni chiffres. */
        val sansCharge: Boolean = false,
        /** Verrou de la prise ([com.mg4.control.model.ChargePortLock]) : demandé, sinon lu. */
        val verrou: Int? = null,
        val verrouEnAttente: Boolean = false,
        /** Demande que la voiture n'a pas prise, montrée quelques secondes. */
        val verrouRefuse: Int? = null,
        /** Charge programmée de la voiture : demandée, sinon lue ; `null` si elle ne la donne pas. */
        val programme: ChargeSchedule? = null,
        val programmeEnAttente: Boolean = false,
        /** Demande que la voiture n'a pas prise, montrée quelques secondes. */
        val programmeRefuse: Boolean = false,
        /** Branchée, la voiture attend l'heure programmée. */
        val attente: Boolean = false,
        /** Adaptateur V2L branché : le pop-up montre le V2L ; la puissance et l'énergie sont celles fournies. */
        val v2l: V2l.State? = null,
    )

    /** Instantané d'attente, avant le premier relevé d'un pop-up ouvert sans charge suivie. */
    fun vide(): Etat = Etat(
        enCharge = false, finie = false, type = null, soc = null, kw = null, kwMax = null,
        energieKwh = 0f, dureeMin = 0, restantMin = null, limitePct = null, limiteEnAttente = false,
        limiteRefusee = null, autonomieKm = null, autonomieGagneeKm = null, prix = 0f,
        prixCorrige = false, prixDefaut = 0f, devise = "€", debutHorlogeMs = null,
        horlogeMs = System.currentTimeMillis(), ecouleMs = 0L, points = emptyList(), sansCharge = true,
    )

    private val fil = HandlerThread("mg4-charge").apply { start() }
    private val worker = Handler(fil.looper)
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var appContext: Context? = null

    // ── Fil du suivi ──
    private var enMarche = false
    @Volatile private var log: ChargeLog? = null
    private var enCharge = false
    private var brut: EnergyReader.ChargeRaw? = null
    private var autonomie: Int? = null
    private var kw: Float? = null
    private var soc: Float? = null
    private var dernierLentMs = 0L
    private var consigne: Int? = null
    private var consigneMs = 0L
    private var refus: Int? = null
    private var refusMs = 0L
    private var courantLu: Int? = null
    private var courantConsigne: Int? = null
    private var courantConsigneMs = 0L
    private var courantRefus: Int? = null
    private var courantRefusMs = 0L
    private var controleLu: Int? = null
    private var controleConsigne: Int? = null
    private var controleConsigneMs = 0L
    private var controleRefus: Int? = null
    private var controleRefusMs = 0L
    private var verrouLu: Int? = null
    private var verrouConsigne: Int? = null
    private var verrouConsigneMs = 0L
    private var verrouRefus: Int? = null
    private var verrouRefusMs = 0L
    private var programmeLu: ChargeSchedule? = null
    private var programmeLuMs = 0L
    private var programmeConsigne: ChargeSchedule? = null
    private var programmeConsigneMs = 0L
    private var programmeRefusMs = 0L
    private var attente = false
    /** Dernier relevé débranché, ou en READY (on ne roule pas branché). */
    private var debrancheMs = 0L
    /** Le même, gardé après l'ouverture du pop-up : une charge finie avant n'est pas de ce branchement. */
    private var debrancheAvantMs = 0L
    /** Quand le pop-up s'est ouvert au branchement ; 0 : pas pour celui-ci. */
    private var ouvertAuBranchementMs = 0L
    /** Depuis quand la voiture dit le même statut hors charge, et lequel. */
    private var statutVu: Int? = null
    private var statutVuMs = 0L
    private var branchee: Boolean? = null
    private var statutHorsCharge: Int? = null
    /** Prise signalée sans charge : la charge peut commencer d'un instant à l'autre. */
    private var priseBranchee = false
    /** Adaptateur V2L branché : son suivi ; `null` sinon. */
    @Volatile private var v2l: V2lTracker? = null
    /** La batterie alimente des appareils : cette énergie n'est pas de la conduite ([TripMeter], Statistiques). */
    val v2lEnMarche: Boolean get() = v2l?.phase == V2l.Phase.RUNNING
    /** Tranches de 1 % apprises pendant la charge en cours, pour le journal de fin de charge. */
    private var tranchesApprises = 0

    /** Dernier instantané ; `null` tant qu'aucune charge n'a été vue. */
    @Volatile var etat: Etat? = null
        private set

    /** Le pop-up, quand il est ouvert : appelé sur le fil principal à chaque relevé. */
    @Volatile var ecouteur: ((Etat) -> Unit)? = null

    private val readyListener = ReadyWatcher.Listener { ready, firstRead ->
        // Le V2L, lui, ne marche que voiture allumée : son pop-up reste.
        if (ready && !firstRead && v2l == null) ChargePopupOverlay.fermer("passage en READY")
    }

    /** Démarre ou arrête le suivi selon le réglage. Appelable de n'importe quel fil. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        appContext = app
        // Le pop-up OU les Statistiques : le suivi sert aux deux (issue #156).
        val popup = ChargePopupSettings.isEnabled(app)
        val stats = runCatching { StatsStore(app).isEnabled() }.getOrDefault(false)
        val actif = popup || stats
        // Option du pop-up coupée alors que le suivi continue pour les Statistiques : le pop-up
        // ouvert se ferme quand même (sans effet s'il ne l'est pas).
        if (!popup) main.post { ChargePopupOverlay.fermer("option désactivée") }
        worker.post {
            if (actif && !enMarche) {
                enMarche = true
                ReadyWatcher.add(readyListener)
                AppLogger.i(TAG, "suivi de charge actif (pop-up ${if (popup) "oui" else "non"}, " +
                    "Statistiques ${if (stats) "oui" else "non"})")
                worker.post(tic)
            } else if (!actif && enMarche) {
                enMarche = false
                worker.removeCallbacks(tic)
                ReadyWatcher.remove(readyListener)
                log = null
                etat = null
                enCharge = false
                v2l = null
                programmeLu = null
                programmeLuMs = 0L
                programmeConsigne = null
                programmeRefusMs = 0L
                attente = false
                debrancheMs = 0L
                debrancheAvantMs = 0L
                ouvertAuBranchementMs = 0L
                statutVu = null
                AppLogger.i(TAG, "suivi de charge arrêté")
                main.post { ChargePopupOverlay.fermer("option désactivée") }
            }
        }
    }

    /** Le pop-up vient de s'ouvrir : un relevé tout de suite, puis chaque seconde. */
    fun accelerer() {
        worker.post {
            if (!enMarche) return@post
            worker.removeCallbacks(tic)
            worker.post(tic)
        }
    }

    /** Curseur relâché sur [pct] : écrit la limite, puis la suit jusqu'à ce que la voiture la reflète. */
    fun demanderLimite(pct: Int) {
        worker.post {
            val ok = runCatching { EnergyReader.setChargeLimitPercent(pct) }.getOrDefault(false)
            if (ok) {
                consigne = ChargeLimit.cran(pct.toFloat())
                consigneMs = SystemClock.elapsedRealtime()
                refus = null
            } else {
                refus = pct
                refusMs = SystemClock.elapsedRealtime()
            }
            publier(SystemClock.elapsedRealtime())
        }
    }

    /** Courant de charge AC choisi dans le pop-up (#215) : écrit, puis suivi comme la limite. */
    fun demanderCourant(code: Int) {
        worker.post {
            val ok = runCatching { EnergyReader.setAcCurrentCode(code) }.getOrDefault(false)
            if (ok) {
                courantConsigne = code
                courantConsigneMs = SystemClock.elapsedRealtime()
                courantRefus = null
            } else {
                courantRefus = code
                courantRefusMs = SystemClock.elapsedRealtime()
            }
            publier(SystemClock.elapsedRealtime())
        }
    }

    /** Bouton « Commencer / Arrêter la charge » du pop-up : écrit, puis suivi comme la limite. */
    fun demanderControle(code: Int) {
        worker.post {
            val ok = runCatching { EnergyReader.setChargeControl(code) }.getOrDefault(false)
            if (ok) {
                controleConsigne = code
                controleConsigneMs = SystemClock.elapsedRealtime()
                controleRefus = null
            } else {
                controleRefus = code
                controleRefusMs = SystemClock.elapsedRealtime()
            }
            publier(SystemClock.elapsedRealtime())
        }
    }

    /** Bouton du verrou de la prise du pop-up, ou automatisation : écrit, puis suivi comme la limite. */
    fun demanderVerrou(code: Int) {
        worker.post {
            val ok = runCatching { EnergyReader.setPortLock(code) }.getOrDefault(false)
            if (ok) {
                verrouConsigne = code
                verrouConsigneMs = SystemClock.elapsedRealtime()
                verrouRefus = null
            } else {
                verrouRefus = code
                verrouRefusMs = SystemClock.elapsedRealtime()
            }
            val maintenant = SystemClock.elapsedRealtime()
            v2l?.let { publierV2l(it, maintenant) } ?: publier(maintenant)
        }
    }

    /** Fenêtre « Charge programmée » validée : écrite, puis suivie comme la limite. */
    fun demanderProgrammation(s: ChargeSchedule) {
        worker.post {
            val ok = runCatching { EnergyReader.setChargeSchedule(s) }.getOrDefault(false)
            val maintenant = SystemClock.elapsedRealtime()
            programmeConsigne = s.takeIf { ok }
            programmeConsigneMs = maintenant
            programmeRefusMs = if (ok) 0L else maintenant
            suivreAttente(maintenant)
            publier(maintenant)
        }
    }

    /** V2L : le niveau où s'arrêter, réglé au curseur du pop-up ; écrit, puis suivi comme la limite. */
    fun demanderSeuilV2l(pct: Int) {
        worker.post {
            val v = v2l ?: return@post
            v.askStop(pct, runCatching { EnergyReader.setV2lStopPercent(pct) }.getOrDefault(false), SystemClock.elapsedRealtime())
            publierV2l(v, SystemClock.elapsedRealtime())
        }
    }

    /** V2L : bouton « Démarrer / Arrêter » du pop-up. */
    fun demanderControleV2l(code: Int) {
        worker.post {
            val v = v2l ?: return@post
            v.askControl(code, runCatching { EnergyReader.setV2lControl(code) }.getOrDefault(false), SystemClock.elapsedRealtime())
            publierV2l(v, SystemClock.elapsedRealtime())
        }
    }

    /**
     * Prix du kWh pour CETTE charge ([prix] `null` : retour au tarif par défaut du type). Si
     * l'onglet Statistiques a déjà enregistré la session (charge finie), elle est corrigée aussi.
     */
    fun fixerPrix(prix: Float?) {
        worker.post {
            val l = log ?: return@post
            l.prix = prix
            AppLogger.i(TAG, "prix du kWh pour cette charge → ${prix ?: "tarif par défaut"}")
            val ctx = appContext
            if (l.finie && ctx != null) {
                runCatching {
                    val store = StatsStore(ctx)
                    val maintenant = SystemClock.elapsedRealtime()
                    val horloge = System.currentTimeMillis()
                    store.history().charges.lastOrNull { l.recouvre(it.startMs, it.endMs, horloge, maintenant) }
                        ?.let {
                            store.overrideTariff(it.startMs, prix)
                            AppLogger.i(TAG, "session des Statistiques du ${it.startMs} corrigée")
                        }
                }
            }
            publier(SystemClock.elapsedRealtime())
        }
    }

    /**
     * Pour l'onglet Statistiques, qui enregistre la session à la fin de la charge : le prix
     * corrigé dans le pop-up, si la session correspond à la charge suivie.
     */
    /**
     * Ce que le suivi a vu de la charge qui correspond à [session], pour l'onglet Statistiques
     * (issue #156) ; `null` s'il ne l'a pas suivie (écran éteint, application redémarrée).
     */
    fun observation(session: ChargeSession): ChargeObservation? {
        val l = log ?: return null
        val ok = l.recouvre(session.startMs, session.endMs, System.currentTimeMillis(), SystemClock.elapsedRealtime())
        return if (ok) l.observation() else null
    }

    /** Sonde du Diagnostic : l'état des tables apprises (issue #156). */
    fun journaliserApprentissage(ctx: Context) {
        runCatching {
            val store = StatsStore(ctx)
            val defaut = store.settings().effectiveCapacityKwh / 100f
            for (type in listOf(ChargeType.DC, ChargeType.AC)) {
                val r = store.socTable(type).releve()
                AppLogger.i(TAG, "diag énergie par % (${type.name}) : " + if (r.isEmpty()) "rien d'appris" else
                    "${r.size} tranche(s) de ${r.first().first} à ${r.last().first + 1} %, " +
                    "${"%.3f".format(java.util.Locale.US, r.map { it.second }.average())} kWh/% en moyenne " +
                    "(défaut ${"%.3f".format(java.util.Locale.US, defaut)}) — " +
                    r.joinToString(" ") { (t, kwh, n) -> "$t:${"%.2f".format(java.util.Locale.US, kwh)}×$n" })
            }
        }.onFailure { AppLogger.w(TAG, "diag énergie par % : ${it.message}") }
    }

    fun avecTarif(session: ChargeSession): ChargeSession {
        val l = log ?: return session
        val prix = l.prix ?: return session
        if (session.tariffOverride != null) return session
        val ok = l.recouvre(session.startMs, session.endMs, System.currentTimeMillis(), SystemClock.elapsedRealtime())
        return if (ok) session.copy(tariffOverride = prix) else session
    }

    private val tic = object : Runnable {
        override fun run() {
            if (!enMarche) return
            val maintenant = SystemClock.elapsedRealtime()
            runCatching { releve(maintenant) }
                .onFailure { AppLogger.w(TAG, "relevé manqué : ${it.javaClass.simpleName} ${it.message}") }
            val visible = ChargePopupOverlay.isShowing()
            worker.postDelayed(this, when {
                (enCharge || v2l != null) && visible -> VISIBLE_MS
                enCharge || v2l != null -> CHARGE_MS
                // Branchée sans charger : le début de la charge se voit à deux secondes près.
                priseBranchee -> CHARGE_MS
                visible -> VISIBLE_HORS_CHARGE_MS
                ReadyWatcher.ready != true -> VEILLE_ARRET_MS
                else -> VEILLE_MS
            })
        }
    }

    private fun releve(maintenant: Long) {
        // Lecture ratée : l'état d'avant, plutôt qu'une fin de charge suivie d'une « reprise ».
        val statut = EnergyReader.chargeStatus()
        val phase = V2l.phase(statut)
        if (phase != null || (statut == null && v2l != null)) return releveV2l(maintenant, phase)
        if (v2l != null) finV2l(statut)
        val charge = ChargeDisplay.enCharge(statut) ?: enCharge
        var nouvelle = false
        val l0 = log
        if (charge) {
            val fin = l0?.finMs
            if (l0 == null || (fin != null && maintenant - fin > REPRISE_MS)) {
                val horloge = System.currentTimeMillis()
                soc = EnergyReader.soc()
                autonomie = EnergyReader.rangeKm()
                // A9 : le type de batterie dit si le pop-up montre le curseur de limite ; lu ici,
                // sur ce fil, pour que le pop-up le trouve déjà en mémoire.
                if (FirmwareInfo.isA9()) BatteryTypeConfig.code()
                log = ChargeLog(maintenant, horloge.takeIf { StatsTracker.clockPlausible(it) }, soc, autonomie)
                dernierLentMs = 0L
                brut = null
                consigne = null
                refus = null
                courantConsigne = null
                courantRefus = null
                controleConsigne = null
                controleRefus = null
                nouvelle = true
                tranchesApprises = 0
                AppLogger.i(TAG, "charge détectée (${soc ?: "?"} %) : suivi depuis maintenant")
            } else if (fin != null) {
                l0.reprendre()
                AppLogger.i(TAG, "la charge reprend : même session")
            }
        } else if (enCharge) {
            log?.terminer(maintenant)
            log?.let {
                val o = it.observation()
                AppLogger.i(TAG, "fin de charge : +${"%.1f".format(java.util.Locale.US, it.energieKwh)} kWh " +
                    "en ${it.dureeMinutes(maintenant)} min, ${it.socDebut ?: "?"} → ${soc ?: "?"} %, " +
                    "${it.type?.name ?: "type ?"} — ${if (o.complete) "vue en entier" else
                        "vue en partie (${"%.1f".format(java.util.Locale.US, o.energieKwh)} kWh jusqu'à ${o.socFinVue ?: "?"} %)"}, " +
                    "$tranchesApprises tranche(s) de 1 % apprise(s)")
            }
        }
        enCharge = charge
        if (statut != null && statut != statutVu) { statutVu = statut; statutVuMs = maintenant }
        // Branchée sans charger, hors READY : on resserre la cadence pour voir le début de la charge.
        if (!charge) {
            val raw = if (ReadyWatcher.ready != true || ChargePopupOverlay.isShowing()) runCatching { EnergyReader.chargeRaw() }.getOrNull() else null
            val avant = branchee
            branchee = raw?.let { ChargeDisplay.branchee(it.statut, it.ac, it.dc) }
            if (raw != null && (branchee != avant || raw.statut != statutHorsCharge))
                AppLogger.i(TAG, "hors charge : statut ${raw.statut}, prise ${when (branchee) { true -> "branchée"; false -> "débranchée"; null -> "illisible" }} (alternatif ${raw.ac}, continu ${raw.dc})")
            statutHorsCharge = raw?.statut
            priseBranchee = branchee == true
            if (branchee == false || ReadyWatcher.ready == true) { debrancheMs = maintenant; debrancheAvantMs = maintenant; ouvertAuBranchementMs = 0L }
            // Pop-up ouvert hors charge, ou une demande qui attend : ce qu'il montre est relu ici,
            // le relevé de charge ne tournant pas (limite, courant, niveau, autonomie).
            if (ChargePopupOverlay.isShowing() || consigne != null || courantConsigne != null) {
                (raw ?: runCatching { EnergyReader.chargeRaw() }.getOrNull())?.let { brut = it }
                courantLu = EnergyReader.acCurrentCode()
                EnergyReader.soc()?.let { soc = it }
                EnergyReader.rangeKm()?.let { autonomie = it }
            }
        } else {
            branchee = true
            statutHorsCharge = null
        }
        val attendait = attente
        relireProgrammation(maintenant)
        suivreAttente(maintenant)
        // On vient de la brancher : le pop-up s'ouvre dessus, que la charge commence ou non.
        val aOuvrir = !charge && branchee == true && ReadyWatcher.ready != true && debrancheMs != 0L && maintenant - debrancheMs < BRANCHEMENT_MS
        if (attente && !attendait) AppLogger.i(TAG, "branchée, en attente de l'heure programmée (statut $statut, $programmeLu)")
        if (aOuvrir) {
            debrancheMs = 0L   // une fois par branchement
            ouvertAuBranchementMs = maintenant
            EnergyReader.chargeRaw().let { brut = it }
            courantLu = EnergyReader.acCurrentCode()
            EnergyReader.soc()?.let { soc = it }
            EnergyReader.rangeKm()?.let { autonomie = it }
            if (FirmwareInfo.isA9()) BatteryTypeConfig.code()
        }
        val l = log
        if (l == null) {
            // Aucune charge suivie : seulement pour le pop-up ouvert au raccourci, ou une demande.
            if (ChargePopupOverlay.isShowing() || consigne != null || courantConsigne != null ||
                controleConsigne != null || verrouConsigne != null || programmeConsigne != null || aOuvrir) publier(maintenant)
            if (aOuvrir) ouvrirSiPermis("prise branchée")
            return
        }

        if (charge) {
            priseBranchee = false
            kw = EnergyReader.dischargeKw()?.let { -it }
            EnergyReader.soc()?.let { soc = it }
            val tranche = l.ajouter(maintenant, kw, soc)
            if (dernierLentMs == 0L || maintenant - dernierLentMs >= LENT_MS || consigne != null || courantConsigne != null) {
                dernierLentMs = maintenant
                brut = EnergyReader.chargeRaw()
                courantLu = EnergyReader.acCurrentCode()
                EnergyReader.rangeKm()?.let { autonomie = it }
                if (l.type == null) l.type = brut?.let { ChargeDisplay.type(it.ac, it.dc) }
            }
            // Une tranche de 1 % bouclée : elle nourrit la table de son type de prise (issue #156).
            val type = l.type
            val ctx = appContext
            if (tranche != null && type != null && ctx != null) {
                val ok = runCatching { StatsStore(ctx).learnSocBand(type, tranche.first, tranche.second) }.getOrDefault(false)
                if (ok) tranchesApprises++
                else AppLogger.i(TAG, "tranche ${tranche.first} % refusée (${"%.3f".format(java.util.Locale.US, tranche.second)} kWh)")
            }
        } else {
            kw = null
        }
        publier(maintenant)
        if (nouvelle) {
            // Déjà ouvert au branchement, tout à l'heure : s'il a été fermé, c'est voulu.
            if (ouvertAuBranchementMs == 0L || maintenant - ouvertAuBranchementMs > PAS_DEUX_FOIS_MS) ouvrirSiPermis("début de charge")
        } else if (aOuvrir) ouvrirSiPermis("prise branchée")
    }

    /** Le suivi tourne aussi pour les Statistiques : le pop-up, lui, reste lié à son option. */
    private fun ouvrirSiPermis(raison: String) {
        val ctx = appContext ?: return
        if (ReadyWatcher.ready != true && ChargePopupSettings.isEnabled(ctx)) main.post { ChargePopupOverlay.ouvrir(ctx, raison) }
    }

    /** Charge programmée : relue tant qu'elle sert — pop-up ouvert, prise branchée sans charger, ou demande en attente. */
    private fun relireProgrammation(maintenant: Long) {
        if (programmeConsigne == null) {
            if (!ChargePopupOverlay.isShowing() && !priseBranchee) return
            if (programmeLuMs != 0L && maintenant - programmeLuMs < PLAGE_MS) return
        }
        programmeLuMs = maintenant
        programmeLu = EnergyReader.chargeSchedule()
    }

    private fun suivreAttente(maintenant: Long) {
        val horloge = System.currentTimeMillis()
        attente = !enCharge && branchee != false && ChargeSchedule.waits(statutVu, programmeConsigne ?: programmeLu,
            if (StatsTracker.clockPlausible(horloge)) minuteDuJour(horloge) else null, maintenant - statutVuMs)
    }

    /** Minutes depuis minuit, à l'heure de la voiture. */
    fun minuteDuJour(horlogeMs: Long): Int = java.util.Calendar.getInstance().run {
        timeInMillis = horlogeMs
        get(java.util.Calendar.HOUR_OF_DAY) * 60 + get(java.util.Calendar.MINUTE)
    }

    /** Un relevé avec un adaptateur V2L branché. [phase] `null` : statut illisible, celle d'avant. */
    private fun releveV2l(maintenant: Long, phase: V2l.Phase?) {
        val nouveau = v2l == null
        val v = v2l ?: V2lTracker { t ->
            (System.currentTimeMillis() - (SystemClock.elapsedRealtime() - t)).takeIf { StatsTracker.clockPlausible(it) }
        }.also {
            v2l = it
            if (enCharge) { enCharge = false; log?.terminer(maintenant) }
        }
        val avant = v.phase
        val raw = EnergyReader.v2lRaw()
        val sortie = EnergyReader.dischargeKw()
        EnergyReader.soc()?.let { soc = it }
        EnergyReader.rangeKm()?.let { autonomie = it }
        kw = sortie
        branchee = true
        v.read(maintenant, raw, soc, sortie)
        if (nouveau || (phase != null && phase != avant)) AppLogger.i(TAG, "V2L : ${if (nouveau) "adaptateur branché, " else "$avant → "}${v.phase} — $raw, " +
            "${soc ?: "?"} %, ${sortie ?: "?"} kW" + (v.log?.let { ", ${"%.2f".format(java.util.Locale.US, it.energieKwh)} kWh fournis" } ?: ""))
        publierV2l(v, maintenant)
        val ctx = appContext
        if (nouveau && ctx != null && ChargePopupSettings.isEnabled(ctx))
            main.post { ChargePopupOverlay.ouvrir(ctx, "adaptateur V2L branché") }
    }

    /** L'adaptateur est retiré : ses totaux s'en vont avec lui. */
    private fun finV2l(statut: Int?) {
        val l = v2l?.log
        AppLogger.i(TAG, "V2L : adaptateur retiré (statut $statut)" + (l?.let {
            " — ${"%.2f".format(java.util.Locale.US, it.energieKwh)} kWh fournis en ${it.dureeMinutes(SystemClock.elapsedRealtime())} min, ${it.socDebut ?: "?"} → ${soc ?: "?"} %" } ?: ""))
        v2l = null
        etat = null
        kw = null
        main.post { ChargePopupOverlay.fermer("adaptateur V2L retiré") }
    }

    private fun publierV2l(v: V2lTracker, maintenant: Long) {
        suivreVerrou(maintenant)
        val l = v.log
        val s = v.state()
        val e = vide().copy(
            finie = s.phase == V2l.Phase.STOPPED || s.phase == V2l.Phase.DONE,
            soc = soc, kw = kw, kwMax = l?.kwMax, energieKwh = l?.energieKwh ?: 0f,
            dureeMin = l?.dureeMinutes(maintenant) ?: 0, restantMin = s.minutesLeft, autonomieKm = autonomie,
            debutHorlogeMs = l?.debutHorlogeMs, horlogeMs = System.currentTimeMillis(),
            ecouleMs = l?.let { (it.finMs ?: maintenant) - it.debutMs } ?: 0L, points = l?.courbe() ?: emptyList(),
            branchee = true, sansCharge = !s.started,
            verrou = verrouConsigne ?: verrouLu, verrouEnAttente = verrouConsigne != null, verrouRefuse = verrouRefus,
            v2l = s,
        )
        etat = e
        main.post { ecouteur?.invoke(e) }
    }

    /** Verrou de la prise : relu quand le pop-up le montre, ou qu'une demande attend. */
    private fun suivreVerrou(maintenant: Long) {
        if (ChargePopupOverlay.isShowing() || verrouConsigne != null) verrouLu = EnergyReader.portLock()
        val vc = verrouConsigne
        if (vc != null) {
            if (ChargePortLock.pris(vc, verrouLu)) {
                AppLogger.i(TAG, "verrou de la prise ($vc) pris par la voiture après ${maintenant - verrouConsigneMs} ms")
                verrouConsigne = null
            } else if (maintenant - verrouConsigneMs > CONSIGNE_MS) {
                AppLogger.w(TAG, "verrou de la prise ($vc) toujours pas pris (lu : ${verrouLu ?: "?"}) : refusé")
                verrouConsigne = null
                verrouRefus = vc
                verrouRefusMs = maintenant
            }
        }
        if (verrouRefus != null && maintenant - verrouRefusMs > REFUS_MS) verrouRefus = null
    }

    /** Construit l'instantané et le passe au pop-up (fil du suivi). */
    private fun publier(maintenant: Long) {
        val l = log
        val ctx = appContext ?: return
        val r = brut
        val lue = ChargeLimit.pct(r?.cible)
        val c = consigne
        if (c != null) {
            if (lue == c) {
                AppLogger.i(TAG, "limite $c % reflétée par la voiture après ${maintenant - consigneMs} ms")
                consigne = null
            } else if (maintenant - consigneMs > CONSIGNE_MS) {
                AppLogger.w(TAG, "limite $c % toujours pas reflétée (lu : ${lue ?: "?"}) : refusée")
                consigne = null
                refus = c
                refusMs = maintenant
            }
        }
        if (refus != null && maintenant - refusMs > REFUS_MS) refus = null
        val cc = courantConsigne
        if (cc != null) {
            // Hors charge, le relevé lent ne tourne plus : relire ici ce qui vient d'être demandé.
            if (!enCharge) courantLu = EnergyReader.acCurrentCode()
            if (courantLu == cc) {
                AppLogger.i(TAG, "courant AC (code $cc) reflété par la voiture après ${maintenant - courantConsigneMs} ms")
                courantConsigne = null
            } else if (maintenant - courantConsigneMs > CONSIGNE_MS) {
                AppLogger.w(TAG, "courant AC (code $cc) toujours pas reflété (lu : ${courantLu ?: "?"}) : refusé")
                courantConsigne = null
                courantRefus = cc
                courantRefusMs = maintenant
            }
        }
        if (courantRefus != null && maintenant - courantRefusMs > REFUS_MS) courantRefus = null
        // Interrupteur de charge : relu seulement quand le pop-up le montre, ou qu'une demande attend.
        if (ChargePopupOverlay.isShowing() || controleConsigne != null) controleLu = EnergyReader.chargeControl()
        val ctl = controleConsigne
        if (ctl != null) {
            if (ChargeControl.pris(ctl, controleLu)) {
                AppLogger.i(TAG, "marche/arrêt de la charge ($ctl) pris par la voiture (lu $controleLu) après ${maintenant - controleConsigneMs} ms")
                controleConsigne = null
            } else if (maintenant - controleConsigneMs > CONSIGNE_MS) {
                AppLogger.w(TAG, "marche/arrêt de la charge ($ctl) toujours pas pris (lu : ${controleLu ?: "?"}) : refusé")
                controleConsigne = null
                controleRefus = ctl
                controleRefusMs = maintenant
            }
        }
        if (controleRefus != null && maintenant - controleRefusMs > REFUS_MS) controleRefus = null
        programmeConsigne?.let { p ->
            if (p.takenBy(programmeLu)) {
                AppLogger.i(TAG, "charge programmée prise par la voiture après ${maintenant - programmeConsigneMs} ms ($programmeLu)")
                programmeConsigne = null
            } else if (maintenant - programmeConsigneMs > CONSIGNE_MS) {
                AppLogger.w(TAG, "charge programmée toujours pas prise (demandé : $p, lu : ${programmeLu ?: "?"}) : refusée")
                programmeConsigne = null
                programmeRefusMs = maintenant
                suivreAttente(maintenant)
            }
        }
        suivreVerrou(maintenant)
        // Hors charge, la session garde son type ; la prise relue ne le dirait plus une fois débranchée.
        val typeLu = r?.let { ChargeDisplay.type(it.ac, it.dc) }
        // Branchée de nouveau : la charge d'un branchement précédent n'a plus à être montrée.
        val perimee = !enCharge && branchee == true && l?.finMs?.let { it <= debrancheAvantMs } == true
        val type = if (enCharge || perimee) typeLu else l?.type ?: typeLu
        val reglages = runCatching { StatsStore(ctx).settings() }.getOrNull()
        val prixDefaut = reglages?.priceFor(type) ?: 0f
        val e = Etat(
            enCharge = enCharge,
            finie = l?.finie ?: false,
            type = type,
            soc = soc,
            kw = kw,
            kwMax = l?.kwMax,
            energieKwh = l?.energieKwh ?: 0f,
            dureeMin = l?.dureeMinutes(maintenant) ?: 0,
            restantMin = if (enCharge) ChargeDisplay.minutesRestantes(r?.restant) else null,
            limitePct = consigne ?: lue,
            limiteEnAttente = consigne != null,
            limiteRefusee = refus,
            autonomieKm = autonomie,
            autonomieGagneeKm = l?.let { s -> autonomie?.let { a -> s.autonomieDebutKm?.let { a - it } } }?.takeIf { it >= 0 },
            prix = l?.prix ?: prixDefaut,
            prixCorrige = l?.prix != null,
            prixDefaut = prixDefaut,
            devise = reglages?.currency ?: "€",
            debutHorlogeMs = l?.debutHorlogeMs,
            horlogeMs = System.currentTimeMillis(),
            ecouleMs = l?.let { (it.finMs ?: maintenant) - it.debutMs } ?: 0L,
            points = l?.courbe() ?: emptyList(),
            courantCode = courantConsigne ?: courantLu,
            courantEnAttente = courantConsigne != null,
            courantRefuse = courantRefus,
            controle = controleConsigne ?: controleLu,
            controleEnAttente = controleConsigne != null,
            controleRefuse = controleRefus,
            branchee = branchee,
            arretee = !enCharge && statutHorsCharge == ChargeControl.STATUT_ARRETEE,
            connexion = !enCharge && statutHorsCharge == ChargeDisplay.STATUT_CONNEXION,
            sansCharge = l == null || perimee,
            verrou = verrouConsigne ?: verrouLu,
            verrouEnAttente = verrouConsigne != null,
            verrouRefuse = verrouRefus,
            programme = programmeConsigne ?: programmeLu,
            programmeEnAttente = programmeConsigne != null,
            programmeRefuse = programmeRefusMs != 0L && maintenant - programmeRefusMs <= REFUS_MS,
            attente = attente,
        )
        etat = e
        main.post { ecouteur?.invoke(e) }
    }
}
