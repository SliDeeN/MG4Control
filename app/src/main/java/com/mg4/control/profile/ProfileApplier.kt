package com.mg4.control.profile

import com.mg4.control.debug.AppLogger
import com.mg4.control.hardware.MG4Hardware
import com.mg4.control.hardware.MG4Hardware.Swi68Mode
import com.mg4.control.model.DriveMode
import com.mg4.control.model.DrivingProfile
import com.mg4.control.util.FirmwareInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object ProfileApplier {

    private const val TAG = "MG4_PROFILE"
    private const val REAR_COLLISION_PAUSE_MS = 500L

    /**
     * Scope unique et supervisé pour toutes les applications de profil. Remplace
     * GlobalScope : une application qui échoue n'emporte pas les suivantes.
     */
    private val applierScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Sérialise les applications de profil. Bouton volant, connexion Bluetooth et passage
     * en READY peuvent se déclencher simultanément ; sans ce verrou les écritures
     * s'entrelacent et les séquences AEB multi-étapes (setFcwAutoBrakeMode puis
     * setFcwState) sont coupées par le profil concurrent, laissant l'ADAS dans un état
     * indéterminé.
     */
    private val applyMutex = Mutex()

    /** Application en cours : annulée dès qu'une nouvelle est demandée. */
    private var currentApply: Job? = null

    /**
     * Id du dernier profil appliqué MANUELLEMENT (popup volant, bouton dans l'app, raccourci
     * APPLY_PROFILE) — c.-à-d. avec autoStart=false. Permet au passage en READY de respecter le
     * choix explicite de l'utilisateur au lieu de ré-appliquer le profil par défaut.
     * En mémoire : réinitialisé à l'extinction de la voiture (IGNITION_OFF) ou au redémarrage du process.
     */
    @Volatile
    var lastManualProfileId: String? = null

    /**
     * Applique tous les paramètres de [profile] au véhicule de façon asynchrone.
     * Les opérations HVAC (siège/volant) sont bloquantes (polling jusqu'à 7s),
     * exécutées sur le dispatcher IO.
     *
     * @param autoStart true si l'application est déclenchée automatiquement au démarrage
     *   (IGNITION/boot). Active la passe de vérification des alertes sonores (SWI132/SWI133) :
     *   au démarrage à froid, le firmware peut ré-asserter OVERSPEED/SPEED_TONE après nos
     *   écritures — on relit et on réécrit en cas d'écart. Inutile en application manuelle.
     */
    fun apply(profile: DrivingProfile, autoStart: Boolean = false, onComplete: ((Boolean) -> Unit)? = null) {
        AppLogger.i(TAG, "Application du profil : ${profile.name} (autoStart=$autoStart)")

        // Profil ACTIF : toutes sources confondues, celle-ci comprise. C'est ce que lisent les
        // raccourcis associés à un profil — voir [ActiveProfile], et surtout la distinction avec
        // [lastManualProfileId] juste en dessous, qui répond à une question différente.
        ActiveProfile.set(MG4Hardware.appContext(), profile.id)
        // Ce que le profil demande à l'écran (2026-10-24) : de quoi vérifier, dans le journal, qu'un
        // profil jamais réglé coupe bien le module et n'a aucune bulle.
        AppLogger.i(TAG, "  Écran conducteur : module " +
            "${if (com.mg4.control.model.ClusterConfigs.of(profile).enabled == true) "activé" else "coupé"} · " +
            "boutons flottants : ${com.mg4.control.model.FloatingSets.buttonsOf(profile).size}" +
            com.mg4.control.model.FloatingSets.barsOf(profile).size.let { if (it > 0) " + $it barre(s)" else "" } +
            if (com.mg4.control.model.FloatingSets.enabledOf(profile)) "" else " (masqués)")
        // Boutons flottants du profil, sur tous les firmwares : reposés s'ils changent.
        MG4Hardware.appContext()?.let { com.mg4.control.service.FloatingButtonsOverlay.suivreProfil(it) }
        // L'écran conducteur suit les réglages du profil : posé, retiré ou relu tout de suite, sans
        // attendre son relevé suivant. Rien sur les firmwares où le combiné ne montre pas l'écran
        // central (A9).
        MG4Hardware.appContext()?.takeIf { com.mg4.control.util.ClusterModuleSettings.isSupported() }?.let {
            com.mg4.control.service.ClusterModuleOverlay.refresh(it, "profil « ${profile.name} »")
            com.mg4.control.service.ClusterModuleOverlay.relire()
        }
        // Sons d'automatisation (issue #161) : l'événement « profil appliqué », pour ce profil-ci.
        com.mg4.control.automation.SoundAutomation.profilApplique(profile.id)

        // Application manuelle (popup volant / app / raccourci) → on mémorise le choix de l'utilisateur
        // pour que le passage en READY le respecte au lieu de ré-appliquer le profil par défaut.
        if (!autoStart) {
            lastManualProfileId = profile.id
            AppLogger.i(TAG, "  Choix manuel mémorisé : ${profile.name} (id=${profile.id})")
        }

        scheduleApply(profile, autoStart, onComplete)
    }

    @Synchronized
    private fun scheduleApply(profile: DrivingProfile, autoStart: Boolean, onComplete: ((Boolean) -> Unit)?) {
        currentApply?.cancel()
        currentApply = applierScope.launch {
            val debut = android.os.SystemClock.elapsedRealtime()
            val gen = FirmwareInfo.getGeneration()
            applyMutex.withLock { applyLocked(profile, autoStart, gen, onComplete) }
            if (profile.appliesSafety && MG4Hardware.hasDrowsinessAndEsc()) {
                profile.escEnabled?.let {
                    // Tous les firmwares depuis le 2026-11-25 (issue #277) : après les autres réglages,
                    // hors du verrou des profils (une nouvelle application peut continuer pendant la
                    // confirmation d'une bascule déjà partie), une fois le service des aides prêt,
                    // et au plus tôt 5 s après le passage en RUN.
                    MG4Hardware.awaitKatman4Ready()
                    currentCoroutineContext().ensureActive()
                    AppLogger.i(TAG, "  Esc=$it → ${MG4Hardware.setProfileEsc(it, debut)}")
                }
            }
        }
    }

    /**
     * Corps de l'application, exécuté sous [applyMutex] : une seule séquence d'écritures
     * véhicule à la fois.
     */
    private suspend fun applyLocked(
        profile: DrivingProfile,
        autoStart: Boolean,
        gen: FirmwareInfo.Gen,
        onComplete: ((Boolean) -> Unit)?,
    ) {
            var ok = true

            // Catégories coupées dans le profil (interrupteur général de l'éditeur) : rien n'en
            // est écrit, la voiture garde ses réglages. Un profil antérieur à la fonction les a
            // toutes actives.
            val conduite = profile.appliesDrive
            val securite = profile.appliesSafety
            if (!conduite) AppLogger.i(TAG, "  Conduite non prise en compte par ce profil — inchangée")
            if (!securite) AppLogger.i(TAG, "  Sécurité non prise en compte par ce profil — inchangée")
            if (!profile.appliesComfort) AppLogger.i(TAG, "  Confort non pris en compte par ce profil — inchangé")

            // Économie d'énergie EN PREMIER (issue #107). Tant qu'elle est active, le véhicule
            // verrouille les niveaux de récupération 1 et 2 (il le signale par
            // REGENERATIVE_LEVEL_DISB, 0x2140a19c). Écrite en dernier comme avant, elle laissait la
            // récupération du profil refusée : il fallait appliquer le profil deux fois.
            // Elle passe par le service ADAS (Katman4) ; s'il n'est pas encore prêt — démarrage à
            // froid —, elle est écrite plus loin dans le bloc ADAS, suivie d'une réécriture de la
            // récupération, voir [applyEnergySavingLate].
            val economieEnTete = conduite && MG4Hardware.isKatman4Ready()
            if (economieEnTete) {
                val esOk = MG4Hardware.setEnergySavingMode(profile.energySaving)
                AppLogger.i(TAG, "  EnergySaving=${profile.energySaving} (en tête) → $esOk")
            }

            if (conduite) {
                // Mode de conduite (rapide — binder call)
                val dmOk = MG4Hardware.setDriveMode(profile.driveMode)
                AppLogger.i(TAG, "  DriveMode=${profile.driveMode.label} → $dmOk")
                ok = ok && dmOk

                // Niveau de régénération (rapide — binder call). « Inchangée » (issue #140) : on
                // ne touche à rien, la conduite à une pédale comprise — c'en est un niveau.
                if (profile.appliesRegen) {
                    val rlOk = MG4Hardware.setRegenLevel(profile.regenLevel)
                    AppLogger.i(TAG, "  RegenLevel=${profile.regenLevel.label} → $rlOk")
                    ok = ok && rlOk
                    // Discussion #219 : la voiture peut remettre One Pedal à zéro au passage en
                    // READY (vu après un pré-chauffage iSmart) — relu et réécrit si besoin.
                    if (profile.regenLevel == com.mg4.control.model.RegenLevel.ONE_PEDAL) OnePedalGuard.arm(profile.name)
                    else OnePedalGuard.disarm("profil '${profile.name}' sans One Pedal")
                } else {
                    AppLogger.i(TAG, "  RegenLevel non pris en compte par ce profil — inchangée")
                }
            }

            // Volant et sièges chauffants, chacun si la voiture l'a.
            if (FirmwareInfo.hasHeatFeatures()) {
                val chauffages = profile.forHeatChoice(FirmwareInfo.heatNeedsChoice())
                // Chauffages décochés dans le profil = on NE TOUCHE À RIEN (ni allumer, ni éteindre),
                // sinon appliquer un profil écraserait un réglage que le conducteur vient de faire.
                if (chauffages.writesSteeringHeat && FirmwareInfo.hasSteeringHeat()) {
                    val shOk = MG4Hardware.setSteeringHeat(profile.steeringHeat)
                    AppLogger.i(TAG, "  SteeringHeat=${profile.steeringHeat} → $shOk")
                } else {
                    AppLogger.i(TAG, "  SteeringHeat non pris en compte par ce profil — inchangé")
                }
                if (chauffages.writesSeatHeat && FirmwareInfo.hasSeatHeat()) {
                    val slOk = MG4Hardware.setSeatHeatLeft(profile.seatHeatLeft)
                    AppLogger.i(TAG, "  SeatHeatLeft=${profile.seatHeatLeft} → $slOk")
                    val srOk = MG4Hardware.setSeatHeatRight(profile.seatHeatRight)
                    AppLogger.i(TAG, "  SeatHeatRight=${profile.seatHeatRight} → $srOk")
                } else {
                    AppLogger.i(TAG, "  SeatHeat non pris en compte par ce profil — inchangé")
                }
            }

            // Mode Personnalisé — les trois réglages n'ont d'effet que dans ce mode, les
            // écrire ailleurs serait au mieux sans effet, au pire refusé par le véhicule.
            if (conduite && profile.driveMode == DriveMode.CUSTOM) {
                profile.customPower?.let {
                    AppLogger.i(TAG, "  Puissance personnalisée=$it → ${MG4Hardware.setCustomPower(it)}")
                }
                profile.customSteering?.let {
                    AppLogger.i(TAG, "  Direction personnalisée=$it → ${MG4Hardware.setCustomSteering(it)}")
                }
                profile.customPedal?.let {
                    AppLogger.i(TAG, "  Pédale personnalisée=$it → ${MG4Hardware.setCustomPedal(it)}")
                }
            }

            // Climatisation — facultative, décochée par défaut. Enchaîne des bascules qui
            // prennent plusieurs secondes, mais on est déjà sur le dispatcher IO sous verrou :
            // rien d'autre n'écrit sur le véhicule pendant ce temps.
            if (profile.writesClimate && MG4Hardware.hasClimateControl()) {
                val climOk = MG4Hardware.applyProfileClimate(
                    power        = profile.hvacPower,
                    ac           = profile.hvacAc,
                    autoMode     = profile.hvacAuto,
                    targetTemp   = profile.hvacTemp,
                    fanLevel     = profile.hvacFan,
                    loopMode     = profile.hvacLoopMode,
                    airFlow      = profile.hvacAirFlow,
                    eco          = profile.hvacEco,
                    autoVolume   = profile.hvacAutoVolume
                )
                AppLogger.i(TAG, "  Climatisation du profil appliquée → $climOk")
            }

            AppLogger.i(TAG, "Profil '${profile.name}' Katman1 terminé — ok=$ok")
            onComplete?.invoke(ok)

            // ADAS (Katman4) — appliqué dès que le service est prêt
            val applyAdas = {
                AppLogger.i(TAG, "  Application ADAS pour profil '${profile.name}'")

                // Aides à la conduite et alertes — page Sécurité.
                if (securite) applyDrivingAids(profile)

                // Économie d'énergie — page Conduite, sur tout firmware connu. Elle passe par le
                // même service que les aides, d'où sa place ici quand il n'était pas prêt.
                if (conduite && gen != FirmwareInfo.Gen.UNKNOWN) applyEnergySavingLate(profile, economieEnTete)

                // ELK — page Sécurité, commun à tous les firmwares connus
                if (securite) {
                    applyElk(profile.elkMode, profile.elkSensitivity, profile.lasAudibleWarning, profile.lasVibrationReminder, profile.soundWarning)
                }

                // Alerte de collision arrière — page Sécurité, sur les voitures qui l'ont
                applyRearCollision(profile)

                // Feux de route automatiques — page Confort. Ici et non dans la première partie :
                // sur SWI133 et SWI68/165 ils passent par les services (VPM / VSM) que ce bloc attend.
                applyAutoHighBeam(profile)

                // ── Passe de vérification ADAS ────────────────────────────────────────
                // Le firmware peut ré-asserter certains réglages APRÈS notre écriture (alertes
                // survitesse/ton ~400ms après le SLIF/TSR ; ELK remis à sa valeur par défaut). On
                // relit après stabilisation et on réécrit en cas d'écart. Concerne SWI132/SWI133
                // (2 alertes distinctes + ELK). Aussi au choix manuel depuis le 2026-11-21 : un
                // profil choisi au sélecteur juste après le READY laissait la survitesse rallumée.
                // Sans objet si le profil n'applique pas la Sécurité : rien à défendre.
                if (securite && (gen == FirmwareInfo.Gen.SWI133 || gen == FirmwareInfo.Gen.SWI132)) {
                    verifyAdasWithRetry(profile, autoStart)
                }
                // Relevé : quand la voiture change-t-elle ces alertes d'elle-même ?
                if (gen == FirmwareInfo.Gen.SWI133) SpeedAlertWatch.start("profil '${profile.name}'")
            }
            if (gen == FirmwareInfo.Gen.SWI133) {
                MG4Hardware.awaitKatman4Ready()
                currentCoroutineContext().ensureActive()
                applyAdas()
            } else {
                MG4Hardware.whenKatman4Ready(applyAdas)
            }
    }

    /**
     * Aides à la conduite et alertes de la page Sécurité, dans l'ordre que chaque firmware
     * impose (TSR d'abord, puis les alertes qu'il réinitialise, puis ADAS et AEB).
     * L'ELK, commun, est appliqué par l'appelant.
     */
    private fun applyDrivingAids(profile: DrivingProfile) {
        if (FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132) {
            // ── SWI132 ──────────────────────────────────────────────────────────
            //
            // SWI132 utilise CarVehicleSettingClient pour l'ADAS (ACC/TJA)
            // mais le binder direct IVehicleSettingService pour les alertes sonores.
            // → setOverspeedAlarm() et setSpeedLimitTone() envoient les TX binder corrects
            //   (0x128 et 0x12a) sans passer par VehicleSettingManager.

            // TSR (SLIF) via VSM — appliqué en premier comme SWI133
            val tsrOk = MG4Hardware.setTsrMode(profile.tsrEnabled)
            AppLogger.i(TAG, "  TsrEnabled=${profile.tsrEnabled} → $tsrOk")

            // Alertes sonores via VSM
            // Le firmware SWI132 remet overspeed et speedTone à ON ~400ms après l'activation
            // du TSR (même comportement que SWI133). setTsrMode() retourne immédiatement sans
            // attendre cette réinitialisation. Si on écrit les alertes trop tôt, le firmware
            // les écrase ensuite. On attend 450ms pour laisser le firmware terminer sa
            // réinitialisation avant d'appliquer les valeurs du profil.
            if (profile.tsrEnabled) {
                try { Thread.sleep(450) } catch (_: InterruptedException) {}
            }
            // Délai de 150ms entre les deux écritures : le middleware traite les propriétés
            // dans une file avec debounce — deux écritures trop rapides font que seule la
            // dernière est validée. 150ms garantit que la première est traitée.
            val oaOk = MG4Hardware.setOverspeedAlarm(profile.overspeedAlarm)
            AppLogger.i(TAG, "  OverspeedAlarm=${profile.overspeedAlarm} → $oaOk")
            try { Thread.sleep(150) } catch (_: InterruptedException) {}
            val stOk = MG4Hardware.setSpeedLimitTone(profile.speedLimitTone)
            AppLogger.i(TAG, "  SpeedLimitTone=${profile.speedLimitTone} → $stOk")

            // Mode ACC/TJA via CarVehicleSettingClient (setAccTjaState).
            // SHWA (ancien codage limiteur) n'est plus un mode ACC/TJA → ramené à Off ;
            // le limiteur est géré séparément via setSasMode ci-dessous.
            val cruiseMode = if (profile.swi68AdasMode == Swi68Mode.SHWA) Swi68Mode.OFF else profile.swi68AdasMode
            val adOk = MG4Hardware.setAccTjaMode(cruiseMode)
            AppLogger.i(TAG, "  AdasMode=0x${cruiseMode.toString(16)} → $adOk")
            // Limiteur de vitesse (SAS) — appliqué uniquement si le profil l'a configuré.
            // Profils créés avant cette fonction (swi132LimiterConfigured=false) → non touché.
            if (profile.swi132LimiterConfigured) {
                MG4Hardware.setSpeedLimiterMode(profile.swi132SasMode)
                AppLogger.i(TAG, "  SasMode=${profile.swi132SasMode} (0=Off 2=Manuel 3=Intelligent)")
            }
            applyAeb(profile.aebEnabled, profile.aebMode, profile.aebSensitivity)
            applySafety(profile)

        } else if (FirmwareInfo.isVsmBased()) {
            // ── SWI68/SWI69/SWI131/SWI165 ──────────────────────────────────────
            //
            // Le TSR est appliqué EN PREMIER : setTsrMode() bloque 400 ms en interne
            // et restaure soundWarning depuis les préférences. On l'appelle en premier
            // pour pouvoir ensuite écraser l'alerte sonore avec la valeur du profil.
            val tsrOk = MG4Hardware.setTsrMode(profile.tsrEnabled)
            AppLogger.i(TAG, "  TsrEnabled=${profile.tsrEnabled} → $tsrOk")

            // Alerte sonore — appliquée APRÈS le TSR pour écraser sa restauration interne
            val swOk = MG4Hardware.setSoundWarning(profile.soundWarning)
            AppLogger.i(TAG, "  SoundWarning=${profile.soundWarning} → $swOk")

            // Mode ACC/TJA — SHWA (ancien codage limiteur) ramené à Off (limiteur géré à part)
            val cruiseMode = if (profile.swi68AdasMode == Swi68Mode.SHWA) Swi68Mode.OFF else profile.swi68AdasMode
            val adOk = MG4Hardware.setAccTjaMode(cruiseMode)
            AppLogger.i(TAG, "  AdasMode=0x${cruiseMode.toString(16)} → $adOk")
            // Limiteur de vitesse — appliqué uniquement si le profil l'a configuré.
            // (SWI69/SWI131 → setSasMode ; SWI68/SWI165 → setSpeedAsstMode, dispatch interne)
            if (profile.swi132LimiterConfigured) {
                MG4Hardware.setSpeedLimiterMode(profile.swi132SasMode)
                AppLogger.i(TAG, "  LimiterMode=${profile.swi132SasMode} (0=Off 2=Manuel 3=Intelligent)")
            }
            applyAeb(profile.aebEnabled, profile.aebMode, profile.aebSensitivity)
            applySafety(profile)
        } else {
            // ── SWI133/UNKNOWN ──────────────────────────────────────────────────
            //
            // Même logique : activer le TSR ré-active OVERSPEED_ALARM et SPEED_LIMIT_TONE.
            // setTsrMode() restaure depuis les préférences — on l'appelle en premier
            // puis on écrase avec les valeurs du profil.
            if (FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI133) {
                val tsrOk = MG4Hardware.setTsrMode(profile.tsrEnabled)
                AppLogger.i(TAG, "  TsrEnabled=${profile.tsrEnabled} → $tsrOk")
            }

            // Alertes vitesse — appliquées APRÈS le TSR
            // Délai de 150ms entre les deux écritures : le middleware véhicule (VPM) traite
            // les propriétés dans une file avec debounce — deux écritures trop rapides font
            // que seule la dernière est validée. 150ms garantit que la première est traitée.
            val oaOk = MG4Hardware.setOverspeedAlarm(profile.overspeedAlarm)
            AppLogger.i(TAG, "  OverspeedAlarm=${profile.overspeedAlarm} → $oaOk")
            try { Thread.sleep(150) } catch (_: InterruptedException) {}
            val stOk = MG4Hardware.setSpeedLimitTone(profile.speedLimitTone)
            AppLogger.i(TAG, "  SpeedLimitTone=${profile.speedLimitTone} → $stOk")

            val adOk = MG4Hardware.setMixedIntelligentDrive(profile.adasMode)
            AppLogger.i(TAG, "  AdasMode=${profile.adasMode} → $adOk")
            applyAeb(profile.aebEnabled, profile.aebMode, profile.aebSensitivity)
            if (FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI133) applyDrowsiness(profile)
        }
    }

    /**
     * Économie d'énergie dans le bloc ADAS.
     *
     * Déjà écrite en tête de séquence quand le service ADAS était prêt : rien à refaire. Sinon
     * (démarrage à froid), la récupération est partie AVANT elle et a pu être refusée par le
     * verrou de l'économie encore active — on l'écrit donc à nouveau juste après, pour que l'ordre
     * économie → récupération tienne dans tous les cas (issue #107).
     */
    private fun applyEnergySavingLate(profile: DrivingProfile, alreadyDone: Boolean) {
        if (alreadyDone) {
            AppLogger.i(TAG, "  EnergySaving déjà écrite en tête de séquence")
            return
        }
        val esOk = MG4Hardware.setEnergySavingMode(profile.energySaving)
        AppLogger.i(TAG, "  EnergySaving=${profile.energySaving} → $esOk")
        // Rien à réécrire si le profil laisse la régénération inchangée (issue #140).
        if (!profile.writesRegen) return
        val rlOk = MG4Hardware.setRegenLevel(profile.regenLevel)
        AppLogger.i(TAG, "  RegenLevel=${profile.regenLevel.label} (réécrite après l'économie) → $rlOk")
    }

    /**
     * Passe de vérification post-application (automatique ou manuelle, SWI132/SWI133). Attend la fin de
     * la fenêtre de ré-assertion firmware puis relit/réécrit en cas d'écart :
     *   - alertes sonores survitesse + ton
     *   - ELK (assistant de sortie de voie) — le firmware le remet à sa valeur par défaut au boot
     */
    private fun verifyAdasWithRetry(profile: DrivingProfile, autoStart: Boolean) {
        AppLogger.i(TAG, "  [VERIFY] Vérification ADAS (${if (autoStart) "auto-démarrage" else "choix manuel"}) — stabilisation 500ms")
        try { Thread.sleep(500) } catch (_: InterruptedException) {}
        verifyOneAlert("OverspeedAlarm", profile.overspeedAlarm,
            { MG4Hardware.isOverspeedAlarmOn() }, { MG4Hardware.setOverspeedAlarm(it) })
        verifyOneAlert("SpeedLimitTone", profile.speedLimitTone,
            { MG4Hardware.isSpeedLimitToneOn() }, { MG4Hardware.setSpeedLimitTone(it) })
        verifyElk(profile)
    }

    /**
     * Vérifie le mode ELK (assistant de sortie de voie) après stabilisation et le réécrit s'il a
     * dérivé (réactivation auto par le firmware). Ne fait rien si le profil ne configure pas l'ELK
     * (elkMode=0). Réapplique la config ELK complète (mode + sensibilité + sonore/vibration SWI132).
     */
    private fun verifyElk(profile: DrivingProfile) {
        if (profile.elkMode == 0) return   // ELK non configuré dans ce profil → ne pas toucher
        repeat(3) { i ->
            val actual = MG4Hardware.getElkMode()
            if (actual == profile.elkMode) {
                AppLogger.i(TAG, "  [VERIFY] ElkMode conforme (lu=$actual" +
                    if (i > 0) ", après $i correction(s))" else ")")
                return
            }
            AppLogger.w(TAG, "  [VERIFY] ElkMode ÉCART (lu=$actual, attendu=${profile.elkMode}) → réécriture (tentative ${i + 1}/3)")
            applyElk(profile.elkMode, profile.elkSensitivity, profile.lasAudibleWarning, profile.lasVibrationReminder, profile.soundWarning)
            try { Thread.sleep(300) } catch (_: InterruptedException) {}
        }
        val finalVal = MG4Hardware.getElkMode()
        if (finalVal == profile.elkMode)
            AppLogger.i(TAG, "  [VERIFY] ElkMode finalement conforme (lu=$finalVal)")
        else
            AppLogger.w(TAG, "  [VERIFY] ElkMode ÉCHEC après 3 tentatives (lu=$finalVal, attendu=${profile.elkMode})")
    }

    /**
     * Relit une alerte ; si elle diffère de la valeur voulue, la réécrit et réessaie.
     * Jusqu'à 3 tentatives espacées de 300ms pour couvrir un écrasement firmware tardif.
     */
    private fun verifyOneAlert(name: String, desired: Boolean, read: () -> Boolean, write: (Boolean) -> Boolean) {
        repeat(3) { i ->
            val actual = read()
            if (actual == desired) {
                AppLogger.i(TAG, "  [VERIFY] $name conforme (lu=$actual" +
                    if (i > 0) ", après $i correction(s))" else ")")
                return
            }
            AppLogger.w(TAG, "  [VERIFY] $name ÉCART (lu=$actual, attendu=$desired) → réécriture (tentative ${i + 1}/3)")
            write(desired)
            try { Thread.sleep(300) } catch (_: InterruptedException) {}
        }
        val finalVal = read()
        if (finalVal == desired)
            AppLogger.i(TAG, "  [VERIFY] $name finalement conforme (lu=$finalVal)")
        else
            AppLogger.w(TAG, "  [VERIFY] $name ÉCHEC après 3 tentatives (lu=$finalVal, attendu=$desired)")
    }

    /**
     * Somnolence sur les firmwares où la séquence ADAS peut arriver sur le fil UI : hors de lui.
     * L'ESC n'est plus écrit ici (issue #277) : il passe partout par [MG4Hardware.setProfileEsc],
     * après le reste du profil.
     */
    private fun applySafety(profile: DrivingProfile) {
        if (!MG4Hardware.hasDrowsinessAndEsc()) return
        if (profile.drowsinessEnabled == null && profile.drowsinessSensitivity == null) return
        applierScope.launch { applyDrowsiness(profile) }
    }

    /** Écrit la sensibilité avant l'activation. Un champ null laisse le réglage du véhicule. */
    private fun applyDrowsiness(profile: DrivingProfile) {
        profile.drowsinessSensitivity?.let {
            AppLogger.i(TAG, "  DrowsinessSensitivity=$it → ${MG4Hardware.setDrowsinessSensitivity(it)}")
        }
        profile.drowsinessEnabled?.let {
            AppLogger.i(TAG, "  Drowsiness=$it → ${MG4Hardware.setDrowsiness(it)}")
        }
    }

    /** Alerte de collision arrière (issue #334) : une vraie consigne. « Inchangé » ou voiture non équipée : rien. */
    private fun applyRearCollision(profile: DrivingProfile) {
        val voulu = profile.writesRearCollision ?: return
        if (!MG4Hardware.hasRearCollision()) return
        applierScope.launch {
            // À l'écart des écritures voisines : deux trop rapprochées, et la voiture ne retient que la dernière.
            delay(REAR_COLLISION_PAUSE_MS)
            AppLogger.i(TAG, "  RearCollision=$voulu → ${MG4Hardware.setRearCollision(voulu)}")
        }
    }

    /**
     * Feux de route automatiques. Une vraie consigne et non une bascule : la réécrire alors
     * qu'elle est déjà en place est sans effet, aucune relecture préalable n'est nécessaire.
     * `null` = profil qui ne s'est pas prononcé, y compris tout profil antérieur à la fonction.
     */
    private fun applyAutoHighBeam(profile: DrivingProfile) {
        val voulu = profile.writesAutoHighBeam
        if (voulu == null) {
            AppLogger.i(TAG, "  AutoHighBeam non pris en compte par ce profil — inchangé")
            return
        }
        if (!MG4Hardware.hasAutoHighBeam()) return
        AppLogger.i(TAG, "  AutoHighBeam=$voulu → ${MG4Hardware.setAutoHighBeam(voulu)}")
    }

    /** Applique l'aide au maintien dans la voie quand le profil la configure. */
    private fun applyElk(elkMode: Int, elkSensitivity: Int, lasAudibleWarning: Boolean = true, lasVibrationReminder: Boolean = true,
                         soundWarning: Boolean? = null) {
        if (elkMode == 0) {
            AppLogger.i(TAG, "  ELK — valeurs par défaut, skip (évite modification involontaire)")
            return
        }
        val modeOk = MG4Hardware.setElkMode(elkMode)
        AppLogger.i(TAG, "  ElkMode=$elkMode → $modeOk")
        if (elkMode != MG4Hardware.ElkMode.OFF && elkSensitivity > 0) {
            val senOk = MG4Hardware.setElkSensitivity(elkSensitivity)
            AppLogger.i(TAG, "  ElkSensitivity=$elkSensitivity → $senOk")
        }
        // SWI132 : Alerte sonore + Vibration appliquées après délai
        // Le firmware peut réinitialiser ces valeurs lors du changement de mode ELK.
        // 300ms garantit que le firmware a terminé sa réinitialisation interne.
        if (FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132 && elkMode != MG4Hardware.ElkMode.OFF) {
            try { Thread.sleep(300) } catch (_: InterruptedException) {}
            val soundOk = MG4Hardware.setLasWarningSound(lasAudibleWarning)
            AppLogger.i(TAG, "  LasAudibleWarning=$lasAudibleWarning → $soundOk")
            val vibrOk = MG4Hardware.setLasWarningVibration(lasVibrationReminder)
            AppLogger.i(TAG, "  LasVibrationReminder=$lasVibrationReminder → $vibrOk")
        }
        // SWI69 / SWI131 (SWI173) : même remise à zéro possible au changement de mode ELK
        // (issue #216) — l'alerte sonore de la page Alertes, écrite plus tôt, est réécrite après.
        if (FirmwareInfo.isNewGenVsm() && elkMode != MG4Hardware.ElkMode.OFF && soundWarning != null) {
            try { Thread.sleep(300) } catch (_: InterruptedException) {}
            val swOk = MG4Hardware.setSoundWarning(soundWarning)
            AppLogger.i(TAG, "  SoundWarning=$soundWarning (après le mode ELK) → $swOk")
        }
    }

    /**
     * Applique les réglages AEB du profil.
     * Si aebEnabled=false ET aebMode=1 ET aebSensitivity=0 (valeurs par défaut),
     * on ne touche pas à l'état AEB de la voiture pour éviter une désactivation involontaire.
     */
    private fun applyAeb(aebEnabled: Boolean, aebMode: Int, aebSensitivity: Int = 0) {
        val isDefault = !aebEnabled && aebMode == 1 && aebSensitivity == 0
        if (isDefault) {
            AppLogger.i(TAG, "  AEB — valeurs par défaut, skip (évite désactivation involontaire)")
            return
        }
        val aebOk = MG4Hardware.setAebEnabled(aebEnabled)
        AppLogger.i(TAG, "  AebEnabled=$aebEnabled → $aebOk")
        if (aebEnabled) {
            val aebModeOk = MG4Hardware.setAebMode(aebMode)
            AppLogger.i(TAG, "  AebMode=$aebMode → $aebModeOk")
            if (aebSensitivity > 0) {
                val senOk = MG4Hardware.setAebSensitivity(aebSensitivity)
                AppLogger.i(TAG, "  AebSensitivity=$aebSensitivity → $senOk")
            }
        }
    }
}
