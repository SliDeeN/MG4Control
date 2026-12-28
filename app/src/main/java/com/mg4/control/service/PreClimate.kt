package com.mg4.control.service

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import kotlin.math.roundToInt
import com.mg4.control.R
import com.mg4.control.debug.AppLogger
import com.mg4.control.hardware.EnergyReader
import com.mg4.control.hardware.MG4Hardware
import com.mg4.control.model.ClimateSnapshot
import com.mg4.control.model.ClimateStep
import com.mg4.control.model.PreClimateClimate
import com.mg4.control.model.PreClimateEnd
import com.mg4.control.model.PreClimateMode
import com.mg4.control.model.PreClimatePlan
import com.mg4.control.model.PreClimateRequest
import com.mg4.control.model.UnlockWatch
import com.mg4.control.util.ClusterModuleSettings
import com.mg4.control.util.DashcamApp
import com.mg4.control.util.PreClimateSettings
import java.util.Calendar

/**
 * Pré-climatisation (issue #130, 2026-10-23) : le programme, sur son propre fil.
 *
 * Lancée par le raccourci au volant ([raccourci]) puis le bouton « Démarrer » du pop-up
 * ([PreClimatePopupOverlay]) : décompte, verrouillage des portes par l'écran (verrouiller avec la
 * clé éteindrait toute la voiture, écran compris), puis la clim selon le mode — tout de suite, ou
 * à une heure en cycles, coupée entre deux. La voiture reste allumée : une fois éteinte, rien ne la
 * rallume depuis l'écran ([PreClimatePlan]).
 *
 * Fin : durée écoulée ou batterie sous le seuil (clim rétablie puis voiture éteinte), portes
 * déverrouillées ou voiture qui roule (clim rétablie, voiture laissée allumée), bouton « Arrêter ».
 * Dans tous les cas la clim retrouve les réglages qu'elle avait avant « Démarrer ».
 *
 * Rien n'est gardé si le service redémarre : un programme interrompu ainsi est perdu (comme chez
 * MG4Dash). Journal : `MG4_PRECLIM`.
 */
object PreClimate {

    const val TAG = "MG4_PRECLIM"

    private const val TICK_MS = 1_000L
    /** Après le verrouillage confirmé, avant de guetter le retour du conducteur. */
    private const val GRACE_MS = 15_000L
    /** Relecture du verrouillage après l'ordre, puis après le repli. */
    private const val LOCK_CHECK_MS = 2_500L
    private const val LOCK_READ_TICKS = 2
    /** Au-delà, la voiture roule : le conducteur est revenu. */
    private const val DRIVING_KMH = 3f
    /** La clim doit tourner pendant un cycle : relue toutes les 10 s, relancée après 30 s d'arrêt. */
    private const val CLIM_CHECK_TICKS = 10
    private const val CLIM_OFF_READS = 3
    private const val OUTSIDE_TICKS = 30
    /** Le temps que la clim démarre avant d'en régler la consigne, et avant d'éteindre la voiture. */
    private const val CLIM_START_MS = 1_500L
    /** Avant de relire l'A/C : le temps que la voiture réagisse à la consigne, qui le change d'elle-même (#208). */
    private const val AC_RECHECK_MS = 1_000L
    private const val POWER_OFF_DELAY_MS = 3_000L
    /** Le temps que l'écran voie la fin et se ferme ; l'état est ensuite oublié. */
    private const val END_KEEP_MS = 2_000L
    private const val WAKE_MAX_MS = 26 * 3_600_000L
    /** Mode camping : vidéo relancée toutes les 115 min, avant le plafond de 120 min de l'appli caméra. */
    private const val CAMP_REC_RELANCE_MS = 115 * 60_000L

    enum class Phase { COUNTDOWN, ACTIVE, ENDED }
    /** [NONE] : mode camping sans verrouillage (2026-11-24) — rien n'est verrouillé, pas de retour guetté. */
    enum class LockState { PENDING, LOCKED, FAILED, NONE }

    /** Ce que montre l'écran de suivi ([PreClimateScreen]). Temps monotones. */
    data class Etat(
        val phase: Phase,
        val req: PreClimateRequest,
        val startMs: Long,
        /** Heure murale au démarrage, en minutes depuis minuit. */
        val startWallMinute: Double,
        val lockAtMs: Long,
        val cycles: List<PreClimatePlan.Cycle>,
        /** Début et fin de chaque cycle en heure murale (minutes depuis minuit ; fin -1 = sans limite). */
        val wallTimes: List<Pair<Int, Int>>,
        val step: PreClimatePlan.Step?,
        val lock: LockState,
        val soc: Float?,
        val socStart: Float?,
        val outsideC: Float?,
        val minSoc: Int,
        val snapshot: ClimateSnapshot,
        val end: PreClimateEnd? = null,
        /** Puissance tirée de la batterie, lissée, en W (issue #210) ; null = illisible. */
        val powerW: Int? = null,
        /** Énergie tirée depuis le début du programme, et sa moyenne (2026-12-03) ; null = moins d'une minute mesurée. */
        val energy: com.mg4.control.model.KeeperEnergy.Totals? = null,
        /**
         * Mode camping (issue #194, 2026-11-26) : décompte suspendu tant que la voiture n'est pas passée
         * en READY depuis le lancement. Pas de limite d'attente : seul « Annuler » en sort.
         */
        val waitReady: Boolean = false,
        /** Bornes de la consigne sur cette voiture, pour la changer pendant le programme. */
        val temperatureRange: IntRange = req.tempC..req.tempC,
        /**
         * Réglages du mode lancé (2026-12-09) : délai, seuil, écran, vidéo, alerte, clim avancée ;
         * `null` en camping, qui a les siens ([PreClimateRequest.camping]).
         */
        val cfg: com.mg4.control.model.KeeperModeConfig? = null,
    )

    private val fil by lazy { HandlerThread("mg4-preclim").also { it.start() } }
    private val travail by lazy { Handler(fil.looper) }
    private val principal = Handler(Looper.getMainLooper())

    /** Dernier état : écrit sur le fil du programme, lu partout. */
    @Volatile var etat: Etat? = null
        private set

    /** Écran de suivi, appelé sur le fil principal à chaque relevé. */
    var ecouteur: ((Etat) -> Unit)? = null

    // ── Fil du programme seulement ───────────────────────────────────────────
    private var wake: PowerManager.WakeLock? = null
    /** Contexte de l'application, retenu au démarrage : la fin prévient le combiné. */
    @Volatile private var appContext: Context? = null
    private var presetApplied = false
    private var lastStepKey: String? = null
    private var unlockWatch = UnlockWatch()
    private var lockConfirmedAt = 0L
    private var climOffReads = 0
    private val acGuard = com.mg4.control.model.AcGuard()
    private var ticks = 0
    /** Mode camping : dernier START de l'appli caméra (elle s'arrête d'elle-même à 120 min) ; 0 = rien de lancé. */
    private var campRecAt = 0L
    /** Puissance des écrans (issue #210) : un relevé par seconde, moyenné sur cinq. */
    private val puissance = com.mg4.control.model.PowerSmoother()
    /** L'énergie du programme, intégrée chaque seconde une fois actif. */
    private val energie = com.mg4.control.model.PowerIntegrator()

    fun actif(): Boolean = etat?.phase.let { it == Phase.COUNTDOWN || it == Phase.ACTIVE }

    /**
     * Raccourci au volant : pendant un programme, réaffiche l'écran de suivi (qui a « Arrêter ») ;
     * sinon ouvre le pop-up de réglage, ou le referme.
     */
    fun raccourci(context: Context) {
        if (actif()) {
            principal.post { PreClimateScreen.afficher(context.applicationContext, "raccourci") }
            return
        }
        PreClimatePopupOverlay.toggle(context)
    }

    /**
     * « Démarrer » du pop-up. Refus (P non confirmé, clim injoignable) : [surRefus] reçoit le
     * texte à montrer, sur le fil principal. Sinon [surDepart], puis l'écran de suivi s'affiche.
     */
    fun demarrer(context: Context, req: PreClimateRequest, surRefus: (Int) -> Unit, surDepart: () -> Unit) {
        val app = context.applicationContext
        travail.post {
            if (actif()) return@post
            // Même garde que l'extinction : la fin éteint la voiture, qui doit être en P.
            if (MG4Hardware.isVehicleInPark() != true) {
                AppLogger.w(TAG, "refusée : levier pas confirmé en P")
                principal.post { surRefus(R.string.preclim_need_park) }
                return@post
            }
            val clim = MG4Hardware.getClimateState()
            if (clim == null) {
                AppLogger.w(TAG, "refusée : clim injoignable")
                principal.post { surRefus(R.string.preclim_clim_unreachable) }
                return@post
            }
            // Surveillance sans aucune appli dashcam : rien ne filmerait (sa décision, 2026-11-08) —
            // permise seulement si l'utilisateur l'a activée en connaissance de cause (2026-11-13).
            // Le pop-up grise déjà Démarrer ; ceci couvre un départ venu d'ailleurs.
            if (req.surveillance && req.mode == PreClimateMode.NOW && !DashcamApp.surveillancePossible(app)) {
                AppLogger.w(TAG, "refusée : surveillance sans appli dashcam")
                principal.post { surRefus(R.string.preclim_surv_need_app) }
                return@post
            }
            PreClimateSettings.saveRequest(app, req)
            appContext = app
            // Surveillance : appli dashcam ou « sans caméra » permis (vérifié plus haut) ; pilotable, elle filme d'office.
            val surveillance = req.surveillance && req.mode == PreClimateMode.NOW
            // Mode camping (2026-11-24) : sa consigne et sa ventilation, bornées comme les autres.
            val camp = req.camping?.takeIf { PreClimatePlan.camping(req) }?.let {
                it.copy(tempC = it.tempC.coerceIn(clim.tempMin, clim.tempMax), fan = it.fan.coerceIn(clim.fanMin, clim.fanMax),
                    // Vidéo seulement avec une appli caméra pilotable : sinon ni START, ni message caméra la nuit.
                    record = it.record && DashcamApp.detecter(app) is DashcamApp.Detection.Pilotable)
            }
            val demande = req.copy(
                tempC = (camp?.tempC ?: req.tempC).coerceIn(clim.tempMin, clim.tempMax),
                fan = (camp?.fan ?: req.fan).coerceIn(clim.fanMin, clim.fanMax),
                camping = camp,
                // Mode chien : « Maintenant » seulement — en attente, la clim serait coupée — et 2 h.
                // Le choix de durée enregistré plus haut reste celui de l'utilisateur. Surveillance
                // (issue #180) : « Maintenant » seulement aussi, et elle l'emporte sur le mode chien.
                surveillance = surveillance,
                dog = req.dog && !surveillance && req.mode == PreClimateMode.NOW,
                maxMin = PreClimatePlan.maxMinutes(req.copy(surveillance = surveillance)))
            val maintenant = SystemClock.elapsedRealtime()
            val mur = minuteDuJour()
            val cycles = PreClimatePlan.cycles(demande, maintenant, mur)
            // Réglages du mode (2026-12-09) ; la clim avancée relève tout ce qu'elle va changer, comme le camping.
            val modeK = com.mg4.control.model.KeeperMode.of(demande)
            val cfg = if (camp == null) PreClimateSettings.keeper(app, modeK) else null
            // Surveillance : clim coupée, sauf si ses « Avancés » l'allument (2026-12-14).
            val borne = demande.copy(survClimate = surveillance && cfg?.appliesClimate(modeK) == true)
            val snap = instantane(clim, camping = camp != null || cfg?.appliesClimate(modeK) == true)
            val soc = EnergyReader.soc()
            presetApplied = false
            lastStepKey = null
            unlockWatch = UnlockWatch()
            climOffReads = 0
            acGuard.reset()
            ticks = 0
            campRecAt = 0L
            puissance.reset()
            energie.reset()
            // Camping (issue #194) : la voiture doit passer au moins une fois en READY ; ensuite, verrouillée
            // de l'intérieur, elle reste allumée sans READY. Déjà en READY : rien à demander.
            val attendreReady = camp != null && !enReady()
            val e = Etat(
                temperatureRange = clim.tempMin..clim.tempMax,
                phase = Phase.COUNTDOWN, req = borne, startMs = maintenant, startWallMinute = mur, waitReady = attendreReady,
                // Camping : son propre délai avant activation, indépendant de celui de la page.
                lockAtMs = maintenant + (camp?.delayS ?: cfg?.delayS ?: PreClimateSettings.lockSeconds(app)) * 1_000L,
                cycles = cycles, wallTimes = PreClimatePlan.wallTimes(borne, mur), step = null,
                lock = LockState.PENDING, soc = soc, socStart = soc,
                outsideC = MG4Hardware.getOutsideTempCelsius(), minSoc = camp?.minSoc ?: cfg?.minSoc ?: PreClimateSettings.minSoc(app),
                snapshot = snap, cfg = cfg)
            etat = e
            prendreVeille(app)
            AppLogger.i(TAG, "démarrée : ${borne.mode} " + (if (borne.mode == PreClimateMode.NOW)
                "max ${borne.maxMin} min" else "${borne.runs} × ${borne.runMin} min (pause ${borne.pauseMin} min), " +
                "1er cycle dans ${"%.0f".format(java.util.Locale.US, PreClimatePlan.minutesUntil(borne.firstMinuteOfDay, mur))} min") +
                (if (borne.climateOff) ", SURVEILLANCE (clim coupée)" else
                    ", clim ${borne.tempC} °C ventil. ${borne.fan}${if (borne.dog) ", mode chien" else if (borne.surveillance) ", SURVEILLANCE" else ""}") +
                (camp?.let { ", CAMPING (${if (attendreReady) "READY demandé, " else "déjà en READY, "}${if (it.auto) "AUTO débit ${it.autoVolume}" else "manuel"}, A/C ${it.ac}, ECO ${it.eco}, air ${it.airMask}, recyclage ${it.recirc}, " +
                    "vidéo ${it.record}, écran ${it.screen}, messages caméra ${it.msgCamera} eCall ${it.msgEcall})" } ?: "") + ", activation dans " +
                "${(e.lockAtMs - maintenant) / 1000} s, arrêt sous ${e.minSoc} % (batterie ${soc ?: "?"} %)" +
                (cfg?.let { c -> ", réglages ${modeK.cle} : avancés ${c.advanced}, écran ${c.screenFor(modeK)}, vidéo ${c.records(modeK)}" +
                    (if (modeK == com.mg4.control.model.KeeperMode.WATCH) ", alerte dissuasive ${c.deterrent}" else "") +
                    (if (c.appliesClimate(modeK)) ", clim ${c.climate}" else "") } ?: "") + " ; avant : $snap")
            principal.post {
                surDepart()
                PreClimateScreen.afficher(app, "démarrage")
            }
            // La fiche prend la place du module du combiné — posé pour elle s'il est désactivé.
            ClusterModuleOverlay.refresh(app, "pré-climatisation")
            // Plus de boutons flottants jusqu'à la fin du programme.
            FloatingButtonsOverlay.refresh(app)
            publier(e)
            // Mode « Maintenant » : la clim prend tout de suite les réglages choisis — ou, en
            // surveillance sans clim, elle s'arrête : seuls l'écran et les caméras consomment.
            if (borne.mode == PreClimateMode.NOW) {
                if (borne.climateOff) couperPourSurveillance() else appliquer(borne)
            }
            // L'appli caméra filme dès « Démarrer », décompte compris (sa décision, 2026-11-08).
            // Vidéo selon le réglage du mode (2026-12-09) : surveillance, et mode chien en avancé ; la
            // pré-climatisation en avancé aussi (2026-12-18), dès « Démarrer », « À une heure » compris.
            if (cfg?.records(modeK) == true) DashcamRemote.demarrer(app, borne.maxMin, cfg.delayS, chien = borne.dog,
                preclim = modeK == com.mg4.control.model.KeeperMode.WARM)
            travail.postDelayed(tick, TICK_MS)
        }
    }

    /**
     * La fiche de la pré-climatisation est-elle à montrer sur l'écran conducteur
     * ([ClusterModuleOverlay]) : programme en cours, réglage activé, firmware du module.
     */
    fun surLeCombine(context: Context): Boolean {
        val phase = etat?.phase ?: return false
        return phase != Phase.ENDED && ClusterModuleSettings.isSupported() && PreClimateSettings.showOnCluster(context)
    }

    /** Bouton « Arrêter » de l'écran de suivi. */
    fun arreter() {
        travail.post { if (actif()) terminer(PreClimateEnd.STOPPED) }
    }

    /** Une consigne modifiée pendant une pause sera appliquée au prochain cycle. */
    fun changerConsigne(session: Long, celsius: Int, surRefus: () -> Unit) {
        travail.post {
            val e = etat ?: return@post
            if (e.phase != Phase.ACTIVE || e.startMs != session ||
                !PreClimatePlan.canChangeTemp(e.req, celsius, e.temperatureRange)) return@post
            if (PreClimatePlan.writesTempNow(e.req, e.step) && !ecrire(ClimateStep.Temp(celsius))) {
                AppLogger.w(TAG, "consigne $celsius °C refusée par la voiture")
                principal.post { surRefus() }
                return@post
            }
            AppLogger.i(TAG, "consigne changée pendant le programme : ${e.req.tempC} → $celsius °C")
            val suite = e.copy(req = PreClimatePlan.withTemp(e.req, celsius))
            etat = suite
            publier(suite)
            if (suite.req.camping?.auto == false) remettreAcCamping(suite.req)
        }
    }

    /** La voiture a pu changer l'A/C avec la consigne (#208) : celui du camping est relu et remis. */
    private fun remettreAcCamping(req: PreClimateRequest) {
        SystemClock.sleep(AC_RECHECK_MS)
        val lu = MG4Hardware.etatAc()
        PreClimatePlan.acAfterTemp(req, lu?.power, lu?.auto)?.let { ecrire(ClimateStep.Ac(it)) }
    }

    /** « Annuler » pendant le décompte : rien n'a été verrouillé. */
    fun annuler() {
        travail.post { if (etat?.phase == Phase.COUNTDOWN) terminer(PreClimateEnd.CANCELLED) }
    }

    /** L'écran a vu la fin : l'état ne sert plus. */
    fun oublierFin() {
        travail.post { if (etat?.phase == Phase.ENDED) etat = null }
    }

    // ── Déroulement ──────────────────────────────────────────────────────────

    private val tick = object : Runnable {
        override fun run() {
            try {
                battre()
            } catch (e: Exception) {
                AppLogger.w(TAG, "relevé : ${e.javaClass.simpleName} ${e.message}")
            }
            if (actif()) travail.postDelayed(this, TICK_MS)
        }
    }

    private fun battre() {
        val e = etat ?: return
        val maintenant = SystemClock.elapsedRealtime()
        ticks++
        when (e.phase) {
            Phase.COUNTDOWN -> when {
                e.waitReady -> attendreReady(e, maintenant)
                maintenant >= e.lockAtMs -> verrouiller(e, maintenant)
                else -> publier(e)
            }
            Phase.ACTIVE -> suivre(e, maintenant)
            Phase.ENDED -> Unit
        }
    }

    /**
     * Camping (issue #194) : décompte suspendu jusqu'au premier READY, puis tout repart de cet instant
     * (délai avant activation, début du camping). READY n'est plus regardé ensuite.
     */
    private fun attendreReady(e: Etat, maintenant: Long) {
        if (!enReady()) {
            // L'échéance suit l'horloge : le décompte affiché reste plein tant qu'on attend.
            etat = e.copy(lockAtMs = maintenant + (e.lockAtMs - e.startMs), startMs = maintenant)
                .also { publier(it) }
            return
        }
        val mur = minuteDuJour()
        val delai = e.lockAtMs - e.startMs
        val parti = e.copy(waitReady = false, startMs = maintenant, startWallMinute = mur, lockAtMs = maintenant + delai,
            cycles = PreClimatePlan.cycles(e.req, maintenant, mur), wallTimes = PreClimatePlan.wallTimes(e.req, mur))
        etat = parti
        AppLogger.i(TAG, "camping : READY vu, activation dans ${delai / 1000} s — READY n'est plus surveillé")
        publier(parti)
    }

    /**
     * READY lu directement (une lecture par seconde pendant l'attente) : [com.mg4.control.hardware.ReadyWatcher]
     * ne lit que s'il a un abonné. Illisible = pas en READY.
     */
    private fun enReady(): Boolean =
        com.mg4.control.hardware.ReadyWatcher.ready == true ||
            com.mg4.control.model.WindowAutoCloseTrigger.readyFromRaw(MG4Hardware.readEptReadyRaw()) == true

    private fun verrouiller(e: Etat, maintenant: Long) {
        // Camping : portes toujours verrouillées (2026-11-25, l'option « sans verrouillage » est retirée).
        MG4Hardware.lockDoors()
        val actif = e.copy(phase = Phase.ACTIVE, lock = LockState.PENDING)
        etat = actif
        travail.postDelayed({ verifierVerrou(1) }, LOCK_CHECK_MS)
        lancerVideoCamping(e)
        suivre(actif, maintenant)
    }

    /**
     * Mode camping : l'appli caméra filme à l'activation, si le réglage le demande et qu'elle se pilote
     * (DashcamRemote vérifie l'enregistrement automatique et l'appli). Elle s'arrête d'elle-même à
     * 120 min : [suivre] la relance avant.
     */
    private fun lancerVideoCamping(e: Etat) {
        val camp = e.req.camping ?: return
        val app = appContext ?: return
        if (!camp.record) return
        campRecAt = SystemClock.elapsedRealtime()
        DashcamRemote.demarrer(app, com.mg4.control.model.DashcamContract.MAX_MINUTES, 0, camping = true)
    }

    /** Relit le verrouillage ; au premier échec, essaie la voie de repli. */
    private fun verifierVerrou(essai: Int) {
        val e = etat ?: return
        if (e.phase != Phase.ACTIVE) return
        val lu = MG4Hardware.readCentralLock()
        val suite = when {
            lu == true -> {
                lockConfirmedAt = SystemClock.elapsedRealtime()
                AppLogger.i(TAG, "portes verrouillées (relecture n° $essai)")
                e.copy(lock = LockState.LOCKED)
            }
            essai == 1 -> {
                AppLogger.w(TAG, "portes pas verrouillées à la relecture ($lu) → voie de repli")
                MG4Hardware.lockDoors(repli = true)
                travail.postDelayed({ verifierVerrou(2) }, LOCK_CHECK_MS)
                e
            }
            else -> {
                // On continue : couper le programme laisserait la voiture tout aussi ouverte et
                // allumée. L'écran le dit ; sans verrouillage, pas de retour guetté.
                AppLogger.w(TAG, "portes NON verrouillées après le repli ($lu) — le programme continue")
                e.copy(lock = LockState.FAILED)
            }
        }
        etat = suite
        publier(suite)
    }

    private fun suivre(e: Etat, maintenant: Long) {
        // Retour du conducteur : portes déverrouillées, une fois le verrouillage confirmé. Relu une
        // seconde sur deux : deux relevés de suite le confirment en quatre secondes.
        if (e.lock == LockState.LOCKED && maintenant - lockConfirmedAt >= GRACE_MS && ticks % LOCK_READ_TICKS == 0 &&
            unlockWatch.observe(MG4Hardware.readCentralLock())) {
            terminer(PreClimateEnd.UNLOCKED); return
        }
        val kmh = MG4Hardware.getVehicleSpeedKmh()
        if (kmh != null && kmh > DRIVING_KMH) { terminer(PreClimateEnd.DRIVING); return }
        val soc = EnergyReader.soc()
        if (soc != null && soc < e.minSoc) { terminer(PreClimateEnd.BATTERY); return }
        val step = PreClimatePlan.step(e.cycles, e.lockAtMs, maintenant)
        if (step == PreClimatePlan.Step.Done) { terminer(PreClimateEnd.DONE); return }
        // Camping : nouvel enregistrement avant que l'appli caméra n'arrête le sien (120 min au plus).
        if (campRecAt > 0L && maintenant - campRecAt >= CAMP_REC_RELANCE_MS) {
            campRecAt = maintenant
            appContext?.let {
                AppLogger.i(TAG, "mode camping : enregistrement vidéo relancé (plafond de l'appli à ${com.mg4.control.model.DashcamContract.MAX_MINUTES} min)")
                DashcamRemote.relancer(it, com.mg4.control.model.DashcamContract.MAX_MINUTES, camping = true)
            }
        }

        val cle = when (step) {
            is PreClimatePlan.Step.Waiting -> "W${step.index}"
            is PreClimatePlan.Step.Running -> "R${step.index}"
            PreClimatePlan.Step.Done -> "D"
        }
        if (cle != lastStepKey) {
            when (step) {
                // « Maintenant » : déjà réglée au démarrage.
                is PreClimatePlan.Step.Running ->
                    if (!e.req.climateOff && (e.req.mode == PreClimateMode.AT_TIME || !presetApplied)) {
                        AppLogger.i(TAG, "cycle ${step.index + 1} : clim en marche")
                        appliquer(e.req)
                    }
                // À une heure : clim coupée au verrouillage puis entre deux cycles (MG4Dash #26).
                is PreClimatePlan.Step.Waiting -> {
                    AppLogger.i(TAG, "attente du cycle ${step.index + 1} : clim coupée")
                    MG4Hardware.setClimatePower(false)
                }
                PreClimatePlan.Step.Done -> Unit
            }
            lastStepKey = cle
            climOffReads = 0
            acGuard.reset()
        } else if (step is PreClimatePlan.Step.Running && !e.req.climateOff && ticks % CLIM_CHECK_TICKS == 0) {
            // La clim doit tourner : relancée si elle s'est arrêtée (voiture, appui sur le bouton…).
            val clim = MG4Hardware.getClimateState()
            climOffReads = if (clim?.powerOn == false) climOffReads + 1 else 0
            // Pré-climatisation et mode chien : le compresseur aussi. Le camping a son propre réglage d'A/C.
            // Clim avancée avec l'A/C coupé : on n'insiste pas.
            val acVoulu = e.cfg?.takeIf { it.appliesClimate(com.mg4.control.model.KeeperMode.of(e.req)) }?.climate?.ac ?: true
            if (e.req.camping == null && acVoulu && clim?.powerOn == true && acGuard.observe(clim.acOn)) {
                AppLogger.w(TAG, "A/C coupé en plein cycle → rallumé")
                ecrire(ClimateStep.Ac(true))
            }
            if (climOffReads >= CLIM_OFF_READS) {
                AppLogger.w(TAG, "clim arrêtée en plein cycle → relancée")
                appliquer(e.req)
                climOffReads = 0
            }
        }
        val dehors = if (ticks % OUTSIDE_TICKS == 0) MG4Hardware.getOutsideTempCelsius() ?: e.outsideC else e.outsideC
        val kw = runCatching { EnergyReader.dischargeKw() }.getOrNull()
        puissance.add(kw)
        energie.add(maintenant, kw)
        val suite = e.copy(step = step, soc = soc ?: e.soc, outsideC = dehors, powerW = puissance.watts(),
            energy = com.mg4.control.model.KeeperEnergy.of(energie.result()))
        etat = suite
        publier(suite)
    }

    /** Réglages de la pré-climatisation : marche, consigne, ventilation, compresseur. */
    private fun appliquer(req: PreClimateRequest) {
        req.camping?.let { appliquerCamping(it); return }
        val cfg = etat?.cfg
        if (cfg != null && cfg.appliesClimate(com.mg4.control.model.KeeperMode.of(req))) { appliquerAvance(req, cfg.climate); return }
        val ok = PreClimateClimate.applySteps(req).map { pas ->
            ecrire(pas).also { if (pas == ClimateStep.PowerOn) SystemClock.sleep(CLIM_START_MS) }
        }.all { it } and confirmerAc(true)
        presetApplied = true
        AppLogger.i(TAG, "clim réglée : ${req.tempC} °C, ventilation ${req.fan}, A/C → ok=$ok")
    }

    /**
     * L'A/C relu et remis EN DERNIER, après une pause : la voiture le change d'elle-même quand la consigne
     * change (#208), parfois après notre appui, et c'est une bascule. Déjà bon : aucun appui.
     */
    private fun confirmerAc(on: Boolean): Boolean {
        SystemClock.sleep(AC_RECHECK_MS)
        return ecrire(ClimateStep.Ac(on))
    }

    /** Clim rendue allumée et en manuel : son A/C relu. En AUTO il est à la voiture, un appui en sortirait. */
    private fun confirmerAcRetabli(snap: ClimateSnapshot): Boolean {
        val ac = snap.ac ?: return true
        if (!presetApplied || snap.powerOn == false || snap.auto == true) return true
        return confirmerAc(ac)
    }

    /**
     * Mode camping (2026-11-24) : tous ses réglages de clim, par le même chemin que les profils —
     * AUTO et son débit, ventilation, A/C, ECO, sens de l'air et dégivrage arrière, recirculation,
     * dans l'ordre qui tient en AUTO (#177). En AUTO, le sens de l'air reste à la voiture si
     * « Ce que règle AUTO » le lui laisse ; le dégivrage arrière, lui, est toujours écrit.
     */
    private fun appliquerCamping(c: com.mg4.control.model.CampingConfig) {
        val etat = MG4Hardware.getClimateState()
        val airVoiture = c.auto && com.mg4.control.util.ClimateAutoScope.carSetsAir(appContext)
        val air = if (airVoiture) c.airMask and com.mg4.control.model.AirFlow.REAR_DEFROST else c.airMask
        val ok = MG4Hardware.applyProfileClimate(
            power = true, ac = c.ac, autoMode = c.auto, targetTemp = c.tempC, fanLevel = c.fan,
            loopMode = c.recirc, airFlow = air,
            eco = c.eco.takeIf { etat?.ecoOn != null },
            autoVolume = c.autoVolume.takeIf { c.auto && etat?.autoVolume != null })
        presetApplied = true
        AppLogger.i(TAG, "camping : clim réglée (${c.tempC} °C, ${if (c.auto) "AUTO débit ${c.autoVolume}" else "ventilation ${c.fan}"}, " +
            "A/C ${c.ac}, ECO ${c.eco}, air $air${if (airVoiture) " (sens laissé à AUTO)" else ""}, recyclage ${c.recirc}) → ok=$ok")
    }

    /**
     * Pré-climatisation, mode chien et surveillance clim allumée, en « Avancés » (2026-12-09) : la clim complète, par le même chemin
     * que le camping et les profils — AUTO et son débit, ventilation, A/C, ECO, sens de l'air et dégivrage
     * arrière, recirculation. En AUTO, le sens de l'air reste à la voiture si « Ce que règle AUTO » le lui laisse.
     */
    private fun appliquerAvance(req: PreClimateRequest, c: com.mg4.control.model.KeeperClimate) {
        val lu = MG4Hardware.getClimateState()
        val airVoiture = c.auto && com.mg4.control.util.ClimateAutoScope.carSetsAir(appContext)
        val air = if (airVoiture) c.airMask and com.mg4.control.model.AirFlow.REAR_DEFROST else c.airMask
        val ok = MG4Hardware.applyProfileClimate(
            power = true, ac = c.ac, autoMode = c.auto, targetTemp = req.tempC, fanLevel = req.fan,
            loopMode = c.recirc, airFlow = air,
            eco = c.eco.takeIf { lu?.ecoOn != null },
            autoVolume = c.autoVolume.takeIf { c.auto && lu?.autoVolume != null })
        presetApplied = true
        AppLogger.i(TAG, "clim réglée (avancé) : ${req.tempC} °C, ${if (c.auto) "AUTO débit ${c.autoVolume}" else "ventilation ${req.fan}"}, " +
            "A/C ${c.ac}, ECO ${c.eco}, air $air${if (airVoiture) " (sens laissé à AUTO)" else ""}, recyclage ${c.recirc} → ok=$ok")
    }

    /** Surveillance : clim arrêtée pour toute la durée ; ses réglages d'avant reviennent à la fin. */
    private fun couperPourSurveillance() {
        val ok = MG4Hardware.setClimatePower(false)
        AppLogger.i(TAG, "surveillance : clim coupée → $ok")
    }

    private fun ecrire(pas: ClimateStep): Boolean = try {
        when (pas) {
            ClimateStep.PowerOn -> MG4Hardware.setClimatePower(true)
            ClimateStep.PowerOff -> MG4Hardware.setClimatePower(false)
            is ClimateStep.Temp -> MG4Hardware.setClimateTemp(pas.celsius)
            is ClimateStep.Fan -> MG4Hardware.setClimateFan(pas.level)
            ClimateStep.AutoOn -> MG4Hardware.setClimateAuto(true)
            is ClimateStep.Ac -> MG4Hardware.setClimateAc(pas.on)
            is ClimateStep.Loop -> MG4Hardware.setClimateLoopMode(pas.mode)
            is ClimateStep.Air -> MG4Hardware.setClimateAirFlow(pas.direction)
            is ClimateStep.Eco -> MG4Hardware.setClimateEco(pas.on)
            is ClimateStep.DefrostRear -> MG4Hardware.setClimateDefrostRear(pas.on)
            is ClimateStep.AutoVolume -> MG4Hardware.setClimateAutoVolume(pas.level)
        }
    } catch (e: Exception) {
        AppLogger.w(TAG, "écriture clim $pas : ${e.message}")
        false
    }

    /**
     * Fin du programme, quelle qu'en soit la raison : la clim retrouve ses réglages d'avant, puis
     * la voiture s'éteint si personne n'est revenu ([PreClimateEnd.powersOff]).
     */
    private fun terminer(fin: PreClimateEnd) {
        val e = etat ?: return
        if (e.phase == Phase.ENDED) return
        travail.removeCallbacks(tick)
        AppLogger.i(TAG, "fin : $fin")
        // Pas d'écran de fin (2026-11-29) : quelqu'un est là, l'écran se ferme tout de suite, sans attendre
        // que la clim soit rétablie. Annulé pendant le décompte : l'écran se ferme lui-même, avec un toast.
        if (!fin.powersOff && fin != PreClimateEnd.CANCELLED) PreClimateScreen.fermer("fin : $fin")
        // Avant l'extinction ; sans effet si l'appli caméra n'a pas été lancée.
        val filmait = e.req.surveillance || campRecAt > 0L || e.cfg?.records(com.mg4.control.model.KeeperMode.of(e.req)) == true
        if (filmait) DashcamRemote.arreter(fin.name)
        campRecAt = 0L
        // Bilan de fin (2026-12-03) : les événements caméra s'il y en a eu, la consommation du programme ; attend
        // l'arrêt si la voiture roule. Rien pour un décompte annulé ni pour un programme de moins d'une minute.
        val conso = com.mg4.control.model.KeeperEnergy.of(energie.result())?.let { t ->
            com.mg4.control.model.KeeperSessionEnergy(t.kwh, t.avgW, e.socStart,
                runCatching { EnergyReader.soc() }.getOrNull() ?: e.soc,
                ((SystemClock.elapsedRealtime() - e.lockAtMs) / 60_000L).toInt().coerceAtLeast(0))
        }
        val genre = when {
            e.req.camping != null -> com.mg4.control.model.KeeperKind.CAMPING
            e.req.surveillance -> com.mg4.control.model.KeeperKind.SURVEILLANCE
            e.req.dog -> com.mg4.control.model.KeeperKind.DOG
            else -> com.mg4.control.model.KeeperKind.PRECLIM
        }
        appContext?.let {
            KeeperEventsPopup.apresSeance(it, e.req.camping != null, e.startWallMinute.toInt(), minuteDuJour().toInt(), fin,
                genre, conso, filmait)
        }

        val pas = PreClimateClimate.restoreSteps(e.snapshot, presetApplied, MG4Hardware.getClimateState()?.powerOn)
        val ok = pas.map { p ->
            ecrire(p).also { if (p == ClimateStep.PowerOn) SystemClock.sleep(CLIM_START_MS) }
        }.all { it } and confirmerAcRetabli(e.snapshot)
        AppLogger.i(TAG, "clim rétablie (${pas.joinToString { it.toString() }}) → ok=$ok")

        var eteinte: Boolean? = null
        if (fin.powersOff) {
            SystemClock.sleep(POWER_OFF_DELAY_MS)
            eteinte = MG4Hardware.vehiclePowerOff()
            AppLogger.i(TAG, "voiture éteinte → $eteinte")
            if (eteinte) verifierApresExtinction() else direExtinctionRefusee()
        }
        val fini = e.copy(phase = Phase.ENDED, end = fin, soc = EnergyReader.soc() ?: e.soc)
        etat = fini
        publier(fini)
        appContext?.let {
            ClusterModuleOverlay.refresh(it, "fin de la pré-climatisation")
            FloatingButtonsOverlay.refresh(it)
        }
        relacherVeille()
        presetApplied = false
        lastStepKey = null
        PreClimateScreen.fermer("programme terminé")
        travail.postDelayed({ if (etat === fini) etat = null }, END_KEEP_MS)
    }

    /** La seule fin qui se dit : la voiture est restée allumée alors qu'elle devait s'éteindre. */
    private fun direExtinctionRefusee() {
        val app = appContext ?: return
        principal.post {
            android.widget.Toast.makeText(app, com.mg4.control.util.LocaleHelper.applyLocale(app)
                .getString(R.string.preclim_end_power_failed), android.widget.Toast.LENGTH_LONG).show()
        }
    }

    /**
     * Le réglage d'origine « Déverrouiller à l'extinction » pourrait rouvrir les portes : on relit,
     * et on reverrouille une fois si besoin. Non prouvé en voiture — le journal dira ce qu'il en est.
     */
    private fun verifierApresExtinction() {
        SystemClock.sleep(POWER_OFF_DELAY_MS)
        val lu = MG4Hardware.readCentralLock()
        AppLogger.i(TAG, "verrouillage après l'extinction : $lu")
        if (lu == false) {
            MG4Hardware.lockDoors()
            SystemClock.sleep(LOCK_CHECK_MS)
            AppLogger.i(TAG, "reverrouillage après l'extinction → ${MG4Hardware.readCentralLock()}")
        }
    }

    // ── Outils ───────────────────────────────────────────────────────────────

    /** [camping] : relève aussi ECO, le dégivrage arrière et le débit en AUTO, que le camping règle. */
    private fun instantane(s: MG4Hardware.ClimateState, camping: Boolean = false): ClimateSnapshot {
        val r = s.reglages()
        return ClimateSnapshot(
            powerOn = s.powerOn,
            tempC = s.tempC,
            // Clim arrêtée, la voiture n'annonce plus de cran : le dernier réglé à la main.
            fan = if (r.enAuto) null else r.ventilationReelle ?: s.lastManualFan,
            auto = if (s.powerOn == false) s.autoOn else r.enAuto,
            ac = s.acOn,
            loopMode = s.loopMode,
            airFlow = s.airFlow,
            eco = s.ecoOn.takeIf { camping },
            defrostRear = s.defrostRear.takeIf { camping },
            autoVolume = s.autoVolume.takeIf { camping },
        )
    }

    private fun publier(e: Etat) {
        principal.post { ecouteur?.invoke(e) }
    }

    private fun prendreVeille(context: Context) {
        relacherVeille()
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mg4control:preclim").apply {
            setReferenceCounted(false)
            acquire(WAKE_MAX_MS)
        }
    }

    private fun relacherVeille() {
        runCatching { wake?.takeIf { it.isHeld }?.release() }
        wake = null
    }

    /** Heure murale en minutes depuis minuit, secondes comprises. */
    fun minuteDuJour(): Double {
        val c = Calendar.getInstance()
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE) + c.get(Calendar.SECOND) / 60.0
    }
}
