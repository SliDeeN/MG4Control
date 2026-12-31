package com.mg4.control.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mg4.control.MainActivity
import android.content.IntentFilter
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import android.widget.Toast
import com.mg4.control.util.LocaleHelper
import com.mg4.control.R
import com.mg4.control.automation.AutomationDecision
import com.mg4.control.automation.AutomationSettings
import com.mg4.control.automation.ClimateAutomationDecision
import com.mg4.control.automation.ClimateAutomationRun
import com.mg4.control.automation.ClimateAutomationSettings
import com.mg4.control.api.ExternalApi
import com.mg4.control.api.ExternalApiReceiver
import com.mg4.control.model.DriveMode
import com.mg4.control.model.RearCollision
import com.mg4.control.bluetooth.BluetoothProfileManager
import com.mg4.control.debug.AppLogger
import com.mg4.control.hardware.MG4Hardware
import com.mg4.control.hardware.PowerWindows
import com.mg4.control.hardware.StatsCollector
import com.mg4.control.hardware.WindowAutoClose
import com.mg4.control.hardware.MG4Hardware.AebMode
import com.mg4.control.hardware.MG4Hardware.Swi68Mode
import com.mg4.control.model.HvacPopup
import com.mg4.control.model.RegenLevel
import com.mg4.control.model.SeatHeat
import com.mg4.control.model.WindowCommand
import com.mg4.control.profile.ActiveProfile
import com.mg4.control.profile.ProfileApplier
import com.mg4.control.profile.ProfileManager
import com.mg4.control.profile.ProfileMoment
import com.mg4.control.profile.ProfileTriggers
import com.mg4.control.profile.ReadyProfilePolicy
import com.mg4.control.shortcut.DriveModeCycle
import com.mg4.control.shortcut.RegenCycle
import com.mg4.control.update.UpdateChecker
import com.mg4.control.update.UpdateNotifier
import com.mg4.control.shortcut.OnePedalReturn
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.shortcut.ToggleTracker
import com.mg4.control.util.FirmwareInfo
import com.mg4.control.util.GarageMode
import com.mg4.control.util.ThemeHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MG4ControlService : Service() {

    companion object {
        /** Lecture de l'équipement de chauffage : la voiture peut ne pas répondre tout de suite. */
        private const val CHAUFFAGES_ESSAIS = 5
        private const val CHAUFFAGES_PAUSE_MS = 3_000L
        private const val TAG          = "MG4_SVC"
        private const val CHANNEL_ID   = "mg4_control_channel"
        private const val NOTIF_ID     = 1
        private const val PREFS_SHORTCUTS = "mg4_shortcuts"

        // Intent action broadcast par le système SAIC pour les touches physiques
        private const val HARDKEY_ACTION   = "com.saic.keyevent.hardkey.report"

        /** Actions dont l'état est LU sur le véhicule à chaque pression (voir executeVehicleAction). */
        private val DIRECT_VEHICLE_ACTIONS = setOf(
            ShortcutAction.ESC_TOGGLE, ShortcutAction.DROWSINESS_TOGGLE,
            ShortcutAction.DROWSINESS_SEN_CYCLE, ShortcutAction.REAR_COLLISION_TOGGLE, ShortcutAction.HVAC_TOGGLE,
            ShortcutAction.HVAC_AC_TOGGLE,
            ShortcutAction.HVAC_TEMP_UP, ShortcutAction.HVAC_TEMP_DOWN,
            ShortcutAction.HVAC_FAN_UP, ShortcutAction.HVAC_FAN_DOWN,
            ShortcutAction.ADAS_CYCLE,
            ShortcutAction.REGEN_CYCLE, ShortcutAction.DRIVE_MODE_CYCLE, ShortcutAction.SEAT_HEAT_LEFT_CYCLE,
            ShortcutAction.SEAT_HEAT_RIGHT_CYCLE, ShortcutAction.STEERING_HEAT_TOGGLE,
            ShortcutAction.DEFROST_FRONT_TOGGLE, ShortcutAction.DEFROST_REAR_TOGGLE,
            ShortcutAction.HVAC_RECIRC_CYCLE, ShortcutAction.HVAC_AUTO_VOLUME_CYCLE,
            ShortcutAction.BRIGHTNESS_UP, ShortcutAction.BRIGHTNESS_DOWN,
            ShortcutAction.AUTO_HIGH_BEAM_TOGGLE, ShortcutAction.BATTERY_HEAT_TOGGLE,
            ShortcutAction.MEDIA_NEXT, ShortcutAction.MEDIA_PREVIOUS,
            ShortcutAction.MEDIA_PLAY_PAUSE,
            ShortcutAction.VOLUME_UP, ShortcutAction.VOLUME_DOWN
        )

        /**
         * Bascules dont l'état est relu sur le véhicule à chaque appui, avec repli sur la dernière
         * consigne là où cette lecture ne fait pas foi (voir [ToggleTracker], issue #114).
         */
        private val READ_TOGGLES = setOf(
            ShortcutAction.ONE_PEDAL, ShortcutAction.ENERGY_SAVING_TOGGLE,
            ShortcutAction.TSR_TOGGLE, ShortcutAction.SOUND_WARNING, ShortcutAction.LANE_VIBRATION_TOGGLE,
            ShortcutAction.OVERSPEED_ALARM, ShortcutAction.SPEED_LIMIT_TONE
        )

        /** Pas de luminosité par pression, en % — 10 crans du plancher au maximum. */
        private const val BRIGHTNESS_STEP = 10

        /** Raccourcis avancés (service d'accessibilité) — intent EXPLICITE, jamais exporté. */
        /**
         * Envoyée par les Réglages quand le Mode Garage change, pour que la notification
         * persistante dise la vérité tout de suite. Volontairement traitée avant la routine de
         * démarrage : un simple changement d'interrupteur ne doit pas relancer l'application
         * du profil par défaut.
         */
        const val ACTION_GARAGE_CHANGED = "com.mg4.control.internal.GARAGE_CHANGED"

        const val ACTION_ADV_SHORTCUT = "com.mg4.control.internal.ADV_SHORTCUT"
        const val EXTRA_ADV_ACTION    = "adv_action"
        const val EXTRA_ADV_SLOT      = "adv_slot"
        /** Raccourci perso d'un bouton flottant (issue #172) ; les emplacements le gardent en préférence. */
        const val EXTRA_ADV_CUSTOM    = "adv_custom"

        /**
         * [T-902] Permission exigée de l'ÉMETTEUR du broadcast hardkey. Déclarée en
         * protectionLevel="signature" dans le Manifest : seule une app signée avec la clé
         * plateforme de la ROM l'obtient, ce qui exclut toute app tierce qui tenterait de
         * forger l'action pour piloter les raccourcis (et donc l'état du véhicule).
         */
        const val HARDKEY_PERMISSION = "com.mg4.control.permission.RECEIVE_HARDKEY"

        // Keycodes des boutons ★ du volant
        private const val KEYCODE_BTN1     = 17    // STAR_LEFT
        private const val KEYCODE_BTN2     = 286   // STAR_RIGHT
        private const val KEYCODE_BTN2_ALT = 18    // alias STAR_RIGHT (certains firmwares)

        /**
         * Flag one-shot : le profil n'est appliqué qu'une seule fois par session de processus.
         * Évite le double-apply quand MainActivity et BootReceiver démarrent le service.
         */
        @Volatile private var profileScheduled = false

        /**
         * Ce que l'automatisation A/C a déjà fait depuis le démarrage de l'application : envoyé
         * une règle (et quand — c'est l'anti-rebond), ou simplement pris une décision (température
         * lisible, ou profil prioritaire). Au niveau du processus : survit à une recréation du
         * service mais repart de zéro au redémarrage de l'application — donc au démarrage de la
         * voiture, pas à un simple retour en READY. Le mode de déclenchement le consulte.
         */
        private val climateRun = ClimateAutomationRun()
        /** Anti-rebond : démarrage service et IGNITION_RUN arrivent souvent à quelques secondes
         *  d'écart, et réappliquer écraserait un réglage fait à la main entre les deux. */
        private const val CLIMATE_AUTO_DEBOUNCE_MS = 60_000L
        /** Attente de la climatisation au démarrage à froid (issue #121) : 20 essais espacés de
         *  500 ms, soit une dizaine de secondes avant de renoncer à l'envoi. */
        private const val CLIMATE_READY_ATTEMPTS = 20
        private const val CLIMATE_READY_PAUSE_MS = 500L
        /** Attente du profil du démarrage avant d'évaluer l'automatisation A/C (issue #121) : au
         *  démarrage à froid il arrive par le premier contact, environ 3 s après le service. Une
         *  dizaine de secondes au plus ; sans profil appliqué d'ici là, elle décide seule. */
        private const val CLIMATE_START_PROFILE_ATTEMPTS = 20
        private const val CLIMATE_START_PROFILE_PAUSE_MS = 500L
        /** Vrai pendant cette attente : [onStartCommand] est rejoué à chaque ouverture de l'application. */
        @Volatile private var climateStartWaiting = false

    }

    // ── Hardkey receiver ─────────────────────────────────────────────────────

    private var hardkeyReceiver: BroadcastReceiver? = null
    private val joystickCombine = com.mg4.control.model.ClusterJoystick()
    private val clicCombine = com.mg4.control.model.ClusterCenterPress()

    // ── [BT-PROFILES] Receiver ACL Bluetooth ─────────────────────────────────
    private var btAclReceiver: BroadcastReceiver? = null

    // ── Receiver sync thème launcher ─────────────────────────────────────────
    private var skinChangeReceiver: BroadcastReceiver? = null

    // ── Receiver API externe (issue #79) ─────────────────────────────────────
    private var externalApiReceiver: BroadcastReceiver? = null

    private val panneauClimSaic by lazy { SaicHvacPanel(applicationContext) }

    // ── Listener de cycle d'allumage (Katman5) ──────────────────────────────
    private var vehicleConditionListener: ((Int) -> Unit)? = null

    /** Quand le profil s'applique tout seul : démarrage, contact, vrai READY (Réglages › Avancé). */
    private val profileTriggers by lazy {
        val main = Handler(Looper.getMainLooper())
        ProfileTriggers(
            moment                  = { ProfileMoment.effective(applicationContext) },
            anyProfileWritesClimate = { ProfileManager(applicationContext).getAll().any { it.writesClimate } },
            readyKnown              = { com.mg4.control.hardware.ReadyWatcher.ready != null },
            later                   = { ms, action -> main.postDelayed(action, ms) },
            apply                   = { origine ->
                AppLogger.i(TAG, "$origine → application du profil")
                applyDefaultProfileOnIgnition()
            },
            climate                 = { origine -> tryClimateAutomation(origine) },
        )
    }
    private val profileReadyListener = com.mg4.control.hardware.ReadyWatcher.Listener { ready, firstRead ->
        profileTriggers.onReady(ready, firstRead)
    }

    // État par slot pour la détection d'appui long
    private val slotLongTriggered = mutableMapOf<String, Boolean>()

    // États des toggles en mémoire — réinitialisés à chaque démarrage du service (= redémarrage voiture)
    // Évite le bug du 1er appui : si on utilise SharedPrefs, l'état persisté peut ne pas correspondre
    // à l'état réel de la voiture après un redémarrage, causant un toggle dans le mauvais sens.
    // Ne sert plus qu'au cycle anti-collision A/B : les autres bascules relisent le véhicule.
    private val toggleStates = mutableMapOf<String, Boolean>()

    // Bascules relues sur le véhicule (READ_TOGGLES) : un suivi par action. Appuis et relectures
    // arrivent de coroutines différentes, d'où le verrou.
    private val toggleTrackers = mutableMapOf<ShortcutAction, ToggleTracker>()
    private val toggleMutex = Mutex()

    override fun onCreate() {
        super.onCreate()
        // Issue #319 : processus lancé avant le déverrouillage, son avis peut arriver après nous.
        com.mg4.control.MG4App.ensureSettings(this)
        // Issue #208 : relevé de l'A/C, seulement si l'option est active.
        com.mg4.control.automation.AcKeepOff.demarrer(this)
        AppLogger.i(TAG, "onCreate")
        // Issue #251 : relance de la détection du téléphone branché (démarrage et réveil), si l'option est active.
        ProjectionKick.start(this)
        ProjectionWatch.start(this)          // issue #320
        // Issue #248 : applis en plein écran, remises dans policy_control (fusion avec MG4Dash).
        ImmersiveApps.refresh(this, "démarrage")
        ImmersiveApps.watch(this)
        // Relu ici aussi : démarré avant le déverrouillage, MG4App a pu trouver le réglage illisible.
        FirmwareInfo.initWithContext(applicationContext)
        // AVANT startForeground : la notification annonce le Mode Garage, elle doit donc être
        // construite après que l'ancien réglage a été repris.
        GarageMode.migrateIfNeeded(applicationContext)
        startForeground(NOTIF_ID, buildNotification())
        MG4Hardware.init(applicationContext)
        lireChauffages()
        // ⚠️ Le helper audio A9 n'était lié que par MainActivity. Résultat : le raccourci
        // « Volume + / - » ne faisait rien tant que l'utilisateur n'avait pas ouvert
        // l'application au moins une fois depuis le démarrage — signalé sur SWI131, et
        // parfaitement logique une fois vu d'ici. Le service, lui, démarre au boot.
        MG4Hardware.initAudio(applicationContext)
        registerHardkeyReceiver()
        panneauClimSaic.demarrer()
        registerBtAclReceiver()        // [BT-PROFILES]
        registerSkinChangeReceiver()   // [THEME-AUTO]
        registerExternalApiReceiver()  // issue #79
        com.mg4.control.util.ScreenOff.start(this)
        registerIgnitionListener()
        // Fermeture auto des vitres en quittant la voiture : doit surveiller dès le boot, onglet ouvert ou non.
        WindowAutoClose.startIfEnabled(applicationContext)
        // Statistiques : ne relève rien tant que l'utilisateur n'a pas activé l'enregistrement.
        StatsCollector.startIfEnabled(applicationContext)
        // Compteurs de trajet par période (READY, démarrage, dernière charge) : bulles et combiné.
        TripMeter.start(applicationContext)
        // Profil selon la batterie (issue #112) : tourne toujours, relit sa config à chaque
        // vérification — activer l'option suffit, sans redémarrer le service.
        com.mg4.control.automation.BatteryAutomation.start(applicationContext)
        // Sonde lumière/position (étude luminosité auto) : lecture seule, un relevé à chaque READY.
        com.mg4.control.hardware.LightProbe.start(applicationContext)
        // Luminosité automatique au démarrage : relit son interrupteur à chaque READY.
        com.mg4.control.automation.AutoBrightness.start(applicationContext)
        // Coupure auto du chauffage de la batterie : relit son interrupteur à chaque passage.
        com.mg4.control.automation.BatteryHeatingAutomation.start(applicationContext)
        // Sons d'automatisation (issue #161) : rien tant que l'option est coupée ; sinon le son
        // du démarrage de MG4Control, puis les événements choisis.
        com.mg4.control.automation.SoundAutomation.start(applicationContext)
        // Mes automatisations (issue #201) : aucun relevé tant qu'aucune règle active n'en a besoin.
        com.mg4.control.automation.CustomRules.start(applicationContext)
        // Boutons flottants : rien tant qu'aucun bouton n'est créé.
        FloatingButtonsOverlay.refresh(applicationContext)
        // Barre clim pendant Android Auto / CarPlay : surveille la projection, pose la zone au besoin.
        ProjectionHvacZone.refresh(applicationContext)
        // Module sur le combiné : rien tant que l'interrupteur des Réglages est coupé.
        ClusterModuleOverlay.refresh(applicationContext, "démarrage du service")
        // Pop-up de charge : suit la charge si l'option (cachée par défaut) est active.
        ChargeMonitor.refresh(applicationContext)
        // Vérification de mise à jour, cinq secondes après le démarrage automatique.
        //
        // Pourquoi attendre du tout : à t=0 la liaison données de la voiture n'est pas encore
        // montée et la requête échouerait à coup sûr, gâchant le premier des trois essais.
        // Pourquoi si peu : ce sont les DEUX NOUVELLES TENTATIVES d'UpdateChecker, à 10 s
        // d'intervalle, qui absorbent un réseau lent — pas cette attente. Elle n'a qu'à éviter
        // l'instant où l'on est certain d'échouer.
        Handler(Looper.getMainLooper()).postDelayed(
            { tryUpdateNotice("démarrage service") }, 5_000L)
    }

    // ── Mise à jour disponible — popup par-dessus l'infodivertissement ───────

    /**
     * Interroge le dépôt et, s'il y a du neuf, le signale par-dessus l'infodivertissement.
     *
     * Tout ce qui décide de le faire ou non vit dans [UpdateNotifier] (interrupteurs, intervalle
     * de six heures, version déjà proposée) et dans [UpdateOverlay] (verrou de conduite). Ici il
     * ne reste que le câblage des trois actions.
     *
     * Le contexte utilisé est celui de l'APPLICATION : ces appels sont différés de plusieurs
     * dizaines de secondes, et le popup est une fenêtre système qui n'a pas à dépendre de la
     * survie du service.
     */
    private fun tryUpdateNotice(raison: String) {
        val ctx = applicationContext
        if (GarageMode.isOn(ctx)) return
        UpdateNotifier.check(ctx, raison) { info ->
            val actuelle = try {
                ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
            } catch (_: Exception) { "?" }

            UpdateOverlay.show(
                context = ctx,
                info = info,
                versionActuelle = actuelle,
                onInstaller = {
                    // On EMPORTE la release trouvée : sans elle, MainActivity relancerait sa
                    // propre requête réseau et l'utilisateur attendrait devant un écran vide
                    // pour réapprendre ce qu'on vient de lui dire.
                    val intent = UpdateNotifier.putInto(
                        Intent(ctx, MainActivity::class.java), info
                    ).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }
                    ctx.startActivity(intent)
                },
                onIgnorer = {
                    // Exactement le même mécanisme que le bouton « Ignorer » du dialogue de
                    // l'application : la version disparaît aussi de la vérification au
                    // lancement. « Ignorer 2.6.7 » veut dire la même chose partout.
                    UpdateChecker.skipVersion(ctx, info.versionName)
                    AppLogger.i(TAG, "MAJ ${info.versionName} ignorée par l'utilisateur")
                },
                onDesactiver = {
                    UpdateNotifier.setEnabled(ctx, false)
                    // Dire OÙ le réactiver : l'utilisateur vient d'éteindre une fonction et
                    // n'a aucune raison de deviner qu'elle a un interrupteur dans les Réglages.
                    Toast.makeText(ctx, R.string.update_overlay_disabled_toast,
                        Toast.LENGTH_LONG).show()
                },
                onAffiche = { UpdateNotifier.marquerProposee(info.versionName) },
                onReporte = { UpdateNotifier.marquerReporte(ctx) }
            )
        }
    }

    /**
     * Deuxième enregistrement du receiver d'API externe, en plus de celui du Manifest.
     *
     * ⚠️ INDISPENSABLE, ne pas supprimer en croyant faire un doublon : depuis Android 8, un
     * receiver déclaré au Manifest ne reçoit plus les broadcasts **implicites**, et une action
     * personnalisée en est un. KeyMapper ou Tasker enverraient l'intent sans que rien n'arrive,
     * silencieusement. Un receiver enregistré par code n'a pas cette limite.
     *
     * Le Manifest reste utile pour les émetteurs qui ciblent explicitement le paquet
     * (`setPackage`), y compris quand le service n'est pas encore démarré.
     */
    private fun registerExternalApiReceiver() {
        externalApiReceiver = ExternalApiReceiver()
        val filter = IntentFilter().apply {
            addAction(ExternalApi.ACTION_EXECUTE)
            addAction(ExternalApi.ACTION_SET)
            // Les actions directes sont construites depuis la même liste que le Manifest :
            // en ajouter une ne doit se faire qu'à un seul endroit côté code.
            ExternalApi.DIRECT_ACTIONS.forEach { addAction(ExternalApi.ACTION_PREFIX + it) }
        }
        // Émetteurs tiers par nature : l'export est explicite. Le contrôle d'accès est
        // l'interrupteur des Réglages, vérifié dans le receiver ET dans le service.
        ContextCompat.registerReceiver(this, externalApiReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        AppLogger.i(ExternalApi.LOG_TAG, "receiver API externe enregistré (dynamique + Manifest)")
    }

    override fun onDestroy() {
        super.onDestroy()
        vehicleConditionListener?.let { MG4Hardware.unregisterVehicleConditionListener(it) }
        vehicleConditionListener = null
        com.mg4.control.hardware.ReadyWatcher.remove(profileReadyListener)
        hardkeyReceiver?.let { unregisterReceiver(it) }
        hardkeyReceiver = null
        btAclReceiver?.let { unregisterReceiver(it) }     // [BT-PROFILES]
        btAclReceiver = null
        skinChangeReceiver?.let { unregisterReceiver(it) } // [THEME-AUTO]
        skinChangeReceiver = null
        externalApiReceiver?.let { unregisterReceiver(it) } // issue #79
        externalApiReceiver = null
        com.mg4.control.util.ScreenOff.stop(this)
        ProjectionKick.stop(this)            // issue #251
        ProjectionWatch.stop()               // issue #320
        panneauClimSaic.stop()
        ImmersiveApps.unwatch(this)          // issue #248
        ClusterModuleOverlay.stop()
    }

    // POST_NOTIFICATIONS n'existe qu'à partir d'Android 13 ; la voiture est en Android 9.
    @SuppressLint("NotificationPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AppLogger.i(TAG, "onStartCommand")
        // Relais de l'API externe (issue #79) : traité AVANT la routine de démarrage, sinon un
        // simple appel tiers relancerait l'application du profil par défaut à chaque commande.
        if (intent?.action == ACTION_GARAGE_CHANGED) {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
            // Les boutons flottants, la zone clim d'Android Auto et les modules de l'écran
            // conducteur partent (ou reviennent) tout de suite.
            FloatingButtonsOverlay.refresh(this)
            ProjectionHvacZone.refresh(this)
            panneauClimSaic.actualiser()
            ClusterModuleOverlay.refresh(this, "mode Garage")
            return START_STICKY
        }
        if (handleAdvancedShortcutIntent(intent)) return START_STICKY
        if (handleExternalApiIntent(intent)) return START_STICKY
        // Rejoué à chaque ouverture de l'application : une fois le profil appliqué, rien à attendre.
        if (profileTriggers.climateAtServiceStart() || ActiveProfile.sessionId != null) climateAutomationAtStart()
        else AppLogger.i(TAG, "Auto A/C (démarrage service) : un profil enregistré règle la climatisation et s'applique au READY — attente")
        scheduleDefaultProfileOnce()
        return START_STICKY
    }

    /**
     * Automatisation A/C au démarrage du service — APRÈS le profil du démarrage (issue #121).
     *
     * Un profil qui règle lui-même la climatisation a priorité sur elle, et ce profil n'est connu
     * qu'une fois appliqué : par la chaîne du démarrage ([scheduleDefaultProfileOnce]) ou par le
     * premier contact, quelques secondes plus tard. Évaluée tout de suite, l'automatisation
     * jugeait sur le profil du trajet PRÉCÉDENT, encore mémorisé : elle s'effaçait devant un profil
     * qui n'allait pas être appliqué, ou envoyait sa règle juste avant qu'un profil à bloc clim
     * n'écrive par-dessus.
     *
     * On attend donc qu'un profil ait été appliqué, une dizaine de secondes au plus : au-delà (pas
     * de profil par défaut, voiture pas encore en marche) elle décide seule. Rien à attendre quand
     * aucun profil enregistré ne règle la climatisation, ni quand l'automatisation n'a rien à
     * faire — [tryClimateAutomation] dit alors pourquoi, comme avant.
     */
    private fun climateAutomationAtStart() {
        val ctx = applicationContext
        val utile = !GarageMode.isOn(ctx) && ClimateAutomationSettings.read(ctx).enabled &&
            MG4Hardware.hasClimateControl()
        val attend = utile && ClimateAutomationDecision.waitsForStartProfile(
            anyProfileWritesClimate = ProfileManager(ctx).getAll().any { it.writesClimate },
            appliedThisSession = ActiveProfile.sessionId != null)
        if (!attend) {
            tryClimateAutomation("démarrage service")
            return
        }
        // onStartCommand est rejoué à chaque ouverture de l'application : une seule attente à la fois.
        if (climateStartWaiting) {
            AppLogger.i(TAG, "Auto A/C (démarrage service) : attente du profil du démarrage déjà en cours — skip")
            return
        }
        climateStartWaiting = true
        AppLogger.i(TAG, "Auto A/C (démarrage service) : un profil enregistré règle la climatisation — " +
            "attente du profil du démarrage")
        CoroutineScope(Dispatchers.IO).launch {
            val debut = System.currentTimeMillis()
            val applique = ClimateAutomationRun.awaitReady(CLIMATE_START_PROFILE_ATTEMPTS, CLIMATE_START_PROFILE_PAUSE_MS) {
                ActiveProfile.sessionId != null
            }
            val attente = System.currentTimeMillis() - debut
            // Sur le fil principal, comme les autres déclencheurs.
            Handler(Looper.getMainLooper()).post {
                climateStartWaiting = false
                AppLogger.i(TAG, "Auto A/C (démarrage service) : " +
                    if (applique) "profil du démarrage appliqué après $attente ms"
                    else "aucun profil appliqué après ${attente / 1000} s — l'automatisation décide seule")
                tryClimateAutomation("démarrage service")
            }
        }
    }

    /**
     * Exécute une action déclenchée par [com.mg4.control.accessibility.KeyCaptureService].
     *
     * Volontairement séparé du relais de l'API externe : celui-ci est verrouillé par
     * l'interrupteur des Réglages, alors qu'un raccourci avancé est déclenché par une touche
     * physique que l'utilisateur a lui-même enregistrée. Passer par la même porte aurait rendu
     * les raccourcis avancés inopérants tant que l'API tierce est désactivée — c'est-à-dire par
     * défaut. L'intent est explicite (Intent(ctx, MG4ControlService)), donc non exposé.
     */
    private fun handleAdvancedShortcutIntent(intent: Intent?): Boolean {
        if (intent?.action != ACTION_ADV_SHORTCUT) return false
        // Le service d'accessibilité n'émet déjà plus rien en Mode Garage ; ce second verrou
        // couvre le cas d'un intent resté en file d'attente au moment de l'activation.
        if (GarageMode.isOn(this)) {
            AppLogger.i(TAG, "raccourci avancé ignoré — Mode Garage")
            return true
        }
        val nom = intent.getStringExtra(EXTRA_ADV_ACTION).orEmpty()
        val sc = ShortcutAction.entries.firstOrNull { it.name == nom }
        if (sc == null || sc == ShortcutAction.NONE) {
            AppLogger.w(TAG, "raccourci avancé : action inconnue '$nom'")
            return true
        }
        AppLogger.i(TAG, "raccourci avancé → ${sc.name}")
        executeToggle(sc, intent.getStringExtra(EXTRA_ADV_SLOT).orEmpty(), intent.getStringExtra(EXTRA_ADV_CUSTOM))
        return true
    }

    /**
     * Exécute une commande venue d'[ExternalApiReceiver]. Retourne vrai si l'intent en était une.
     *
     * Le contrôle d'accès a déjà eu lieu dans le receiver ; on le revérifie quand même, parce que
     * ce service est aussi démarrable autrement et qu'un interrupteur de sécurité ne doit pas
     * dépendre d'un seul point de passage.
     */
    private fun handleExternalApiIntent(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        if (action != ExternalApi.ACTION_EXECUTE && action != ExternalApi.ACTION_SET) return false
        if (GarageMode.isOn(this)) {
            AppLogger.i(ExternalApi.LOG_TAG, "REFUS $action — Mode Garage")
            return true
        }
        if (!ExternalApi.isEnabled(this)) {
            AppLogger.i(ExternalApi.LOG_TAG, "REFUS $action — API externe désactivée")
            return true
        }

        if (action == ExternalApi.ACTION_EXECUTE) {
            val name = intent.getStringExtra(ExternalApi.EXTRA_ACTION).orEmpty()
            // Filtre appliqué ICI, donc pour les deux formes d'appel : retirer une commande des
            // seules actions directes ne protégerait rien, l'extra `action` y donnant le même accès.
            if (name.uppercase() in ExternalApi.BLOCKED_ACTIONS) {
                AppLogger.w(ExternalApi.LOG_TAG, "REFUS '$name' — commande non exposée à l'API externe")
                return true
            }
            val sc = ShortcutAction.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
            if (sc == null || sc == ShortcutAction.NONE) {
                AppLogger.w(ExternalApi.LOG_TAG, "action inconnue : '$name'")
                return true
            }
            // APPLY_PROFILE lit d'ordinaire l'id stocké pour la touche volant. Depuis l'API, le
            // profil est nommé dans l'intent : on le résout et on l'applique directement.
            if (sc == ShortcutAction.APPLY_PROFILE) {
                applyProfileByName(intent.getStringExtra(ExternalApi.EXTRA_PROFILE))
                return true
            }
            AppLogger.i(ExternalApi.LOG_TAG, "EXECUTE ${sc.name}")
            executeToggle(sc)
            return true
        }

        // ── ACTION_SET ────────────────────────────────────────────────────────
        val key   = intent.getStringExtra(ExternalApi.EXTRA_KEY).orEmpty()
        val value = intent.getStringExtra(ExternalApi.EXTRA_VALUE).orEmpty()
        AppLogger.i(ExternalApi.LOG_TAG, "SET $key=$value")

        // Bloquant (les commandes clim avancent d'un cran à la fois) : hors du fil principal.
        CoroutineScope(Dispatchers.IO).launch {
            VehicleCommands.set(applicationContext, key, value, ExternalApi.LOG_TAG)
        }
        return true
    }

    /** Applique un profil désigné par son NOM (insensible à la casse) ou son id. */
    private fun applyProfileByName(nameOrId: String?) {
        CoroutineScope(Dispatchers.IO).launch {
            VehicleCommands.applyProfile(applicationContext, nameOrId, ExternalApi.LOG_TAG)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ── Enregistrement dynamique du receiver ─────────────────────────────────

    private fun registerHardkeyReceiver() {
        hardkeyReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                handleHardkeyIntent(intent)
            }
        }
        // L'émetteur doit détenir HARDKEY_PERMISSION (signature) : un broadcast forgé par
        // une app tierce n'atteint jamais le receiver. EXPORTED reste nécessaire, l'émetteur
        // légitime étant une app système externe.
        ContextCompat.registerReceiver(
            this, hardkeyReceiver, IntentFilter(HARDKEY_ACTION),
            HARDKEY_PERMISSION, null, ContextCompat.RECEIVER_EXPORTED
        )
        AppLogger.i(TAG, "HardkeyReceiver enregistré → $HARDKEY_ACTION (permission $HARDKEY_PERMISSION)")
    }

    // ── Traitement d'un event hardkey ────────────────────────────────────────

    private fun handleHardkeyIntent(intent: Intent) {
        // Mode Garage : la touche repart au launcher, exactement comme si les raccourcis
        // n'avaient jamais été configurés.
        if (GarageMode.isOn(this)) return

        // Lecture du keycode (plusieurs noms d'extra selon le firmware)
        val keycode = intent.getIntExtra("android.intent.extra.hardkey.keycode", -1)
            .takeIf { it >= 0 }
            ?: intent.getIntExtra("keycode", -1).takeIf { it >= 0 }
            ?: intent.getIntExtra("keyCode", -1).takeIf { it >= 0 }
            ?: return

        val isDown = intent.getBooleanExtra("android.intent.extra.hardkey.down", false)
                     || intent.getBooleanExtra("down", false)
        val isLong = intent.getBooleanExtra("android.intent.extra.hardkey.longpress", false)
                     || intent.getBooleanExtra("longpress", false)

        // Joystick droit basculé sur l'écran conducteur : module suivant ou précédent (2026-11-29). Comme la
        // clim, indépendant des raccourcis classiques ; la touche n'est qu'observée.
        joystickCombine.step(keycode, isDown, isLong, android.os.SystemClock.elapsedRealtime())?.let { pas ->
            ClusterModuleOverlay.joystick(this, pas)
            return
        }
        // Clic central sur un module (issue #295) : sans effet de la voiture quand le joystick commande
        // l'écran conducteur ; c'est l'écran conducteur qui vérifie qu'il le commande.
        if (com.mg4.control.model.ClusterCenterPress.handles(keycode)) {
            clicCombine.press(keycode, isDown, isLong, android.os.SystemClock.elapsedRealtime())
                ?.let { long -> ClusterModuleOverlay.centre(this, long) }
            return
        }
        if (keycode == SaicHvacPanel.KEYCODE) {
            panneauClimSaic.touche(isDown, isLong)
            return
        }
        val prefs = getSharedPreferences(PREFS_SHORTCUTS, MODE_PRIVATE)
        // L'option HVAC est indépendante des raccourcis classiques.
        if (!prefs.getBoolean("shortcut_enabled", false)) return

        AppLogger.i(TAG, "HARDKEY keycode=$keycode down=$isDown long=$isLong")

        val slot = when (keycode) {
            KEYCODE_BTN1                   -> "btn1"
            KEYCODE_BTN2, KEYCODE_BTN2_ALT -> "btn2"
            else -> return
        }
        // Étoile prise par la capture avancée (2026-11-21) : c'est elle qui exécute l'action. Son
        // réglage classique, gardé en miroir pour le jour où la capture est coupée, ne doit pas
        // la jouer une seconde fois si ce signal arrive quand même.
        val avancees = com.mg4.control.accessibility.AdvancedShortcuts
        if (avancees.isEnabled(this) && com.mg4.control.accessibility.KeyCaptureService.connecte &&
            avancees.isClaimedNow(this, avancees.canonical(keycode))) {
            if (isDown) AppLogger.i(TAG, "HARDKEY $keycode laissé à la capture avancée")
            return
        }

        when {
            isDown && isLong -> {
                slotLongTriggered[slot] = true
                val pressKey = "${slot}_long"
                val action = ShortcutAction.fromId(prefs.getInt("shortcut_$pressKey", 0))
                if (action != ShortcutAction.NONE) executeToggle(action, pressKey)
            }
            isDown -> {
                slotLongTriggered[slot] = false
            }
            else -> {
                if (slotLongTriggered[slot] == true) {
                    slotLongTriggered[slot] = false
                    return
                }
                val pressKey = "${slot}_single"
                val action = ShortcutAction.fromId(prefs.getInt("shortcut_$pressKey", 0))
                if (action != ShortcutAction.NONE) executeToggle(action, pressKey)
            }
        }
    }

    // ── Exécution du toggle ──────────────────────────────────────────────────

    /**
     * Actions à état lu sur le véhicule.
     *
     * ⚠️ Bloquant (lectures binder, et ~1 s pour l'ESC qui confirme son état avant d'agir) :
     * à n'appeler que depuis un contexte IO.
     */
    /**
     * Index ADAS courant — 0=Off, 1=Lim. manuel, 2=Lim. auto, 3=ACC, 4=ICA/TJA — ou `null` si le
     * véhicule ne répond pas. Mêmes indices et même conversion que l'écran ADAS, sans quoi le
     * raccourci et l'écran ne parleraient pas de la même chose.
     */
    private fun adasIndexCourant(): Int? {
        if (!FirmwareInfo.isVsmBased()) {
            // SWI133 : l'index EST la valeur de la propriété VPM.
            val v = MG4Hardware.getMixedIntelligentDrive()
            return if (v < 0) null else v
        }
        val accTja = MG4Hardware.getAccTjaMode()
        if (accTja < 0) return null
        // Le limiteur prime dans l'affichage : il est exclusif du mode ACC/TJA côté véhicule.
        val sas = MG4Hardware.getSpeedLimiterMode()
        return when {
            sas == MG4Hardware.SasMode.MANUEL      -> 1
            sas == MG4Hardware.SasMode.INTELLIGENT -> 2
            accTja == Swi68Mode.ACC                -> 3
            accTja == Swi68Mode.TJA                -> 4
            else                                   -> 0
        }
    }

    /**
     * Écrit un index ADAS. Sur VSM, mode ACC/TJA et limiteur sont deux réglages EXCLUSIFS : il
     * faut poser les deux à chaque fois, sinon l'ancien resterait actif à côté du nouveau.
     */
    private fun ecrireModeAdas(index: Int) {
        if (!FirmwareInfo.isVsmBased()) {
            MG4Hardware.setMixedIntelligentDrive(index)
            return
        }
        when (index) {
            1 -> { MG4Hardware.setSpeedLimiterMode(MG4Hardware.SasMode.MANUEL);      MG4Hardware.setAccTjaMode(Swi68Mode.OFF) }
            2 -> { MG4Hardware.setSpeedLimiterMode(MG4Hardware.SasMode.INTELLIGENT); MG4Hardware.setAccTjaMode(Swi68Mode.OFF) }
            3 -> { MG4Hardware.setAccTjaMode(Swi68Mode.ACC); MG4Hardware.setSpeedLimiterMode(MG4Hardware.SasMode.OFF) }
            4 -> { MG4Hardware.setAccTjaMode(Swi68Mode.TJA); MG4Hardware.setSpeedLimiterMode(MG4Hardware.SasMode.OFF) }
            else -> { MG4Hardware.setAccTjaMode(Swi68Mode.OFF); MG4Hardware.setSpeedLimiterMode(MG4Hardware.SasMode.OFF) }
        }
    }

    private fun executeVehicleAction(action: ShortcutAction) {
        when (action) {
            ShortcutAction.ESC_TOGGLE -> {
                val actuel = MG4Hardware.isEscOn()
                if (actuel == null) {
                    AppLogger.w(TAG, "SHORTCUT ESC — état illisible, aucune action")
                    return
                }
                AppLogger.i(TAG, "SHORTCUT ESC : $actuel → ${!actuel}")
                MG4Hardware.setEsc(!actuel)
            }

            ShortcutAction.DROWSINESS_TOGGLE -> {
                val actuel = MG4Hardware.isDrowsinessOn()
                if (actuel == null) {
                    AppLogger.w(TAG, "SHORTCUT somnolence — état illisible, aucune action")
                    return
                }
                AppLogger.i(TAG, "SHORTCUT somnolence : $actuel → ${!actuel}")
                MG4Hardware.setDrowsiness(!actuel)
            }

            ShortcutAction.REAR_COLLISION_TOGGLE -> {
                when (val actuel = MG4Hardware.rearCollisionState()) {
                    RearCollision.State.UNKNOWN -> AppLogger.w(TAG, "SHORTCUT collision arrière — état illisible, aucune action")
                    // Le réglage n'existe plus tant que l'aide arrière est coupée : le dire, plutôt que ne rien faire.
                    RearCollision.State.BLOCKED -> Handler(Looper.getMainLooper()).post {
                        Toast.makeText(this, LocaleHelper.applyLocale(this).getString(R.string.safety_rear_collision_blocked), Toast.LENGTH_LONG).show()
                    }
                    else -> {
                        AppLogger.i(TAG, "SHORTCUT collision arrière : $actuel")
                        MG4Hardware.setRearCollision(actuel == RearCollision.State.OFF)
                    }
                }
            }

            ShortcutAction.DROWSINESS_SEN_CYCLE -> {
                val actuel = MG4Hardware.getDrowsinessSensitivity()
                if (actuel < 1) {
                    AppLogger.w(TAG, "SHORTCUT sensibilité — état illisible, aucune action")
                    return
                }
                // Réutilise le calcul de bouclage déjà couvert par les tests de l'API externe
                // plutôt que d'en écrire un second qui pourrait diverger.
                val suivant = ExternalApi.cycleStep(actuel, 1, 3, 1)
                AppLogger.i(TAG, "SHORTCUT sensibilité : $actuel → $suivant")
                MG4Hardware.setDrowsinessSensitivity(suivant)
            }

            ShortcutAction.VOLUME_UP, ShortcutAction.VOLUME_DOWN -> {
                val delta = if (action == ShortcutAction.VOLUME_UP) 1 else -1
                AppLogger.i(TAG, "SHORTCUT volume ${if (delta > 0) "+" else "-"}")
                val regle = MG4Hardware.volumeStep(delta)
                // Affichage du volume (issue #315) : la pastille suit aussi les raccourcis Volume + / −, et
                // montre le volume réglé, qui n'est pas toujours celui du média.
                val mode = com.mg4.control.util.VolumeDisplaySetting.mode(this)
                if (com.mg4.control.model.VolumeDisplay.pillAfterShortcut(mode, regle.niveau, regle.max))
                    com.mg4.control.service.VolumeOverlay.show(this, regle.niveau, regle.max)
            }

            ShortcutAction.MEDIA_NEXT, ShortcutAction.MEDIA_PREVIOUS,
            ShortcutAction.MEDIA_PLAY_PAUSE -> {
                // Aucune lecture préalable : contrairement aux autres actions de ce bloc, il n'y
                // a rien à connaître avant d'agir. Même la pause n'en demande pas — la touche
                // PLAY_PAUSE est une bascule que la source résout elle-même. D'où le passage par
                // ce chemin plutôt que par les bascules à état mémorisé, qui se désynchroniseraient
                // dès que l'utilisateur toucherait à la lecture depuis l'écran d'origine.
                AppLogger.i(TAG, "SHORTCUT média : ${action.name}")
                when (action) {
                    ShortcutAction.MEDIA_NEXT     -> MG4Hardware.mediaNext()
                    ShortcutAction.MEDIA_PREVIOUS -> MG4Hardware.mediaPrevious()
                    else                          -> MG4Hardware.mediaPlayPause()
                }
            }

            ShortcutAction.REGEN_CYCLE -> {
                val actuel = MG4Hardware.getRegenLevel()
                if (actuel == null) {
                    AppLogger.w(TAG, "SHORTCUT régénération — niveau illisible, aucune action")
                    return
                }
                // En mode SNOW le véhicule impose lui-même la régénération minimale et ignore
                // les consignes — l'écran Conduite grise d'ailleurs les boutons. Écrire quand
                // même donnerait un raccourci qui semble en panne une fois sur trois.
                if (MG4Hardware.getDriveMode() == DriveMode.SNOW) {
                    AppLogger.i(TAG, "SHORTCUT régénération ignoré — mode SNOW, le niveau est " +
                        "imposé par le véhicule")
                    return
                }
                // La séquence est celle que l'utilisateur a composée, et à défaut l'ordre
                // d'origine. Elle est relue À CHAQUE APPUI : le réglage vit dans un autre écran,
                // et le service n'est pas redémarré quand on le modifie.
                //
                // L'ordre par défaut vit à côté de l'enum, où se trouve le piège : l'ordre de
                // déclaration n'est pas l'ordre d'usage. Il y est couvert par des tests.
                val ordre   = RegenCycle.order(this)
                val suivant = RegenLevel.nextInCycle(actuel, ordre)
                AppLogger.i(TAG, "SHORTCUT régénération : ${actuel.label} → ${suivant.label} " +
                    "(cycle ${ordre.joinToString("/") { it.label }})")
                MG4Hardware.setRegenLevel(suivant)
            }

            ShortcutAction.DRIVE_MODE_CYCLE -> {
                // Relu à chaque appui, comme la régénération : le réglage vit dans un autre écran.
                // Mode illisible ou hors du cycle : le premier mode du cycle.
                val ordre   = DriveModeCycle.order(this)
                val actuel  = MG4Hardware.getDriveMode()
                val suivant = DriveModeCycle.next(ordre, actuel) ?: return
                AppLogger.i(TAG, "SHORTCUT mode de conduite : ${actuel?.label ?: "?"} → ${suivant.label} " +
                    "(cycle ${ordre.joinToString("/") { it.label }})")
                MG4Hardware.setDriveMode(suivant)
                val loc = LocaleHelper.applyLocale(this)
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(loc, loc.getString(R.string.shortcut_drive_mode_toast, loc.getString(libelleMode(suivant))),
                        Toast.LENGTH_SHORT).show()
                }
            }

            ShortcutAction.ADAS_CYCLE -> {
                val prefs = getSharedPreferences(PREFS_SHORTCUTS, MODE_PRIVATE)
                // Mêmes valeurs par défaut que l'écran de configuration (Off / ACC). Elles y
                // étaient inversées : l'écran montrait A=Off et B=ACC, le service faisait
                // l'inverse tant que l'utilisateur n'avait touché aucun bouton.
                val modeA = prefs.getInt("shortcut_adas_mode_a", 0)
                val modeB = prefs.getInt("shortcut_adas_mode_b", 3)
                if (modeA == modeB) {
                    AppLogger.w(TAG, "SHORTCUT ADAS — les deux modes sont identiques ($modeA), " +
                        "rien à alterner")
                    return
                }
                // Lecture RÉELLE du mode courant, comme pour la clim ou les sièges chauffants.
                // L'état mémorisé qui servait jusqu'ici repartait de zéro à chaque démarrage du
                // service et ignorait l'écran d'origine : deux appuis de suite pouvaient
                // réécrire le même mode, ce qui se voit comme un raccourci sans effet.
                val actuel = adasIndexCourant()
                if (actuel == null) {
                    AppLogger.w(TAG, "SHORTCUT ADAS — mode illisible, aucune action")
                    return
                }
                // Sur n'importe quel mode qui n'est ni A ni B (l'utilisateur est passé par
                // l'écran d'origine), on entre par A plutôt que de ne rien faire.
                val cible = if (actuel == modeA) modeB else modeA
                AppLogger.i(TAG, "SHORTCUT ADAS : index $actuel → $cible (A=$modeA, B=$modeB)")
                ecrireModeAdas(cible)
            }

            ShortcutAction.SEAT_HEAT_LEFT_CYCLE, ShortcutAction.SEAT_HEAT_RIGHT_CYCLE -> {
                val gauche = action == ShortcutAction.SEAT_HEAT_LEFT_CYCLE
                // Lectures NULLABLES obligatoires : getSeatHeatLeft() rend 0 aussi bien pour
                // « éteint » que pour « propriété muette ». Partir d'un 0 supposé coincerait le
                // cycle à 1, et si le siège est réellement à 3 l'appui ferait DESCENDRE le
                // chauffage — l'inverse de ce que l'utilisateur demande.
                val actuel = if (gauche) MG4Hardware.getSeatHeatLeftOrNull()
                             else        MG4Hardware.getSeatHeatRightOrNull()
                if (actuel == null) {
                    AppLogger.w(TAG, "SHORTCUT siège chauffant — niveau illisible, aucune action")
                    return
                }
                // Un appui = UN cran, la commande même de la voiture. Le niveau suivant est le
                // sien : éteint → 3 → 2 → 1 → éteint (établi sur véhicule, voir SeatHeat).
                AppLogger.i(TAG, "SHORTCUT siège chauffant ${if (gauche) "gauche" else "droit"} " +
                    ": $actuel → ${SeatHeat.next(actuel)} (un cran)")
                if (gauche) MG4Hardware.stepSeatHeatLeft()
                else        MG4Hardware.stepSeatHeatRight()
            }

            ShortcutAction.STEERING_HEAT_TOGGLE -> {
                val actuel = MG4Hardware.getSteeringHeatOrNull()
                if (actuel == null) {
                    AppLogger.w(TAG, "SHORTCUT volant chauffant — état illisible, aucune action")
                    return
                }
                AppLogger.i(TAG, "SHORTCUT volant chauffant : $actuel → ${!actuel}")
                MG4Hardware.setSteeringHeat(!actuel)
            }

            ShortcutAction.AUTO_HIGH_BEAM_TOGGLE -> {
                val actuel = MG4Hardware.isAutoHighBeamOn()
                if (actuel == null) {
                    AppLogger.w(TAG, "SHORTCUT feux de route auto — état illisible, aucune action")
                    return
                }
                AppLogger.i(TAG, "SHORTCUT feux de route auto : $actuel → ${!actuel}")
                MG4Hardware.setAutoHighBeam(!actuel)
            }

            ShortcutAction.BATTERY_HEAT_TOGGLE -> {
                val actuel = MG4Hardware.isBatteryHeatingOn()
                if (actuel == null) {
                    AppLogger.w(TAG, "SHORTCUT chauffage batterie — état illisible, aucune action")
                    return
                }
                AppLogger.i(TAG, "SHORTCUT chauffage batterie : $actuel → ${!actuel}")
                if (MG4Hardware.setBatteryHeating(!actuel)) {
                    // Le décompte de la coupure automatique part de l'activation même.
                    com.mg4.control.automation.BatteryHeatingAutomation.onCommand()
                }
            }

            ShortcutAction.BRIGHTNESS_UP, ShortcutAction.BRIGHTNESS_DOWN -> {
                val actuel = MG4Hardware.getScreenBrightnessPercent()
                if (actuel < 0) {
                    AppLogger.w(TAG, "SHORTCUT luminosité — valeur illisible, aucune action")
                    return
                }
                val pas = if (action == ShortcutAction.BRIGHTNESS_UP) BRIGHTNESS_STEP
                          else -BRIGHTNESS_STEP
                // On CLAMPE, jamais de bouclage : repasser de 100 % au plancher d'une seule
                // pression, de nuit, serait le pire moment pour une surprise. Le plancher vient
                // du matériel — le redéfinir ici le ferait diverger.
                val min = MG4Hardware.brightnessMinPercent()
                // « − » ne remonte jamais un écran déjà sous le plancher (réglé ailleurs plus bas).
                val cible = if (pas < 0 && actuel <= min) actuel
                            else (actuel + pas).coerceIn(min, 100)
                AppLogger.i(TAG, "SHORTCUT luminosité : $actuel% → $cible%")
                if (cible != actuel) MG4Hardware.setScreenBrightnessPercent(cible)
            }

            ShortcutAction.HVAC_TOGGLE, ShortcutAction.HVAC_AC_TOGGLE, ShortcutAction.HVAC_TEMP_UP,
            ShortcutAction.HVAC_TEMP_DOWN, ShortcutAction.HVAC_FAN_UP,
            ShortcutAction.HVAC_FAN_DOWN, ShortcutAction.DEFROST_FRONT_TOGGLE,
            ShortcutAction.DEFROST_REAR_TOGGLE, ShortcutAction.HVAC_RECIRC_CYCLE,
            ShortcutAction.HVAC_AUTO_VOLUME_CYCLE -> {
                // Un SEUL getClimateState() : c'est une lecture binder, pas un champ, et les
                // bornes viennent du véhicule — jamais de valeurs codées en dur.
                val etat = MG4Hardware.getClimateState()
                if (etat == null) {
                    AppLogger.w(TAG, "SHORTCUT clim — état illisible, aucune action")
                    return
                }
                when (action) {
                    ShortcutAction.HVAC_TOGGLE -> {
                        val actuel = etat.powerOn
                        if (actuel == null) {
                            AppLogger.w(TAG, "SHORTCUT clim ON/OFF — état illisible")
                            return
                        }
                        AppLogger.i(TAG, "SHORTCUT clim : $actuel → ${!actuel}")
                        MG4Hardware.setClimatePower(!actuel)
                    }
                    // Compresseur seul : la ventilation continue, sans refroidir. La commande
                    // d'origine est une BASCULE sur les deux architectures — setClimateAc
                    // bascule puis relit jusqu'à la cible, c'est la même voie que le bouton A/C
                    // de la page Clim et du bloc clim des profils.
                    ShortcutAction.HVAC_AC_TOGGLE -> {
                        val actuel = etat.acOn
                        if (actuel == null) {
                            AppLogger.w(TAG, "SHORTCUT A/C ON/OFF — état illisible")
                            return
                        }
                        AppLogger.i(TAG, "SHORTCUT A/C : $actuel → ${!actuel}")
                        MG4Hardware.setClimateAc(!actuel)
                    }
                    ShortcutAction.HVAC_TEMP_UP, ShortcutAction.HVAC_TEMP_DOWN -> {
                        val actuel = etat.tempC
                        if (actuel == null) {
                            AppLogger.w(TAG, "SHORTCUT clim température — consigne illisible")
                            return
                        }
                        val pas = if (action == ShortcutAction.HVAC_TEMP_UP) 1 else -1
                        // On CLAMPE, on ne boucle pas : arriver à 32 °C et repartir à 16 en
                        // poussant sur le volant serait une très mauvaise surprise.
                        val cible = (actuel + pas).coerceIn(etat.tempMin, etat.tempMax)
                        AppLogger.i(TAG, "SHORTCUT clim température : $actuel → $cible " +
                            "(bornes ${etat.tempMin}..${etat.tempMax})")
                        if (cible != actuel) MG4Hardware.setClimateTemp(cible)
                    }
                    // ⚠️ Ventilation EXPLICITE, et non plus le `else` du when : depuis que
                    // dégivrages et recirculation partagent cette lecture d'état, un `else`
                    // fourre-tout les traiterait comme des commandes de ventilation.
                    ShortcutAction.HVAC_FAN_UP, ShortcutAction.HVAC_FAN_DOWN -> {
                        val pas = if (action == ShortcutAction.HVAC_FAN_UP) 1 else -1
                        // Même règle que le pop-up HVAC et que l'écran d'origine : en AUTO la
                        // voiture annonce 15, qui n'est pas un cran. En partir écrivait le MAXIMUM
                        // même pour un « moins » ; on repart du dernier niveau réglé à la main, et
                        // cette écriture fait sortir d'AUTO.
                        val reglages = etat.reglages()
                        // Clim éteinte : « plus » la rallume, et la voiture reprend son cran (ou AUTO)
                        // d'avant l'arrêt, comme pour la température — écrire un cran repartait du 1.
                        if (reglages.eteinte && pas > 0) {
                            AppLogger.i(TAG, "SHORTCUT clim ventilation : clim éteinte → rallumée (état d'avant l'arrêt)")
                            MG4Hardware.setClimatePower(true)
                            return
                        }
                        val cible = HvacPopup.pasVentilation(reglages, pas)
                        if (cible == null) {
                            AppLogger.w(TAG, "SHORTCUT clim ventilation — rien à écrire " +
                                "(niveau ${etat.fanLevel}, bornes ${etat.fanMin}..${etat.fanMax})")
                            return
                        }
                        AppLogger.i(TAG, "SHORTCUT clim ventilation : " +
                            (if (reglages.enAuto) "AUTO" else etat.fanLevel.toString()) + " → $cible " +
                            "(bornes ${etat.fanMin}..${etat.fanMax})")
                        MG4Hardware.setClimateFan(cible)
                    }
                    ShortcutAction.DEFROST_FRONT_TOGGLE, ShortcutAction.DEFROST_REAR_TOGGLE -> {
                        val avant  = action == ShortcutAction.DEFROST_FRONT_TOGGLE
                        val actuel = if (avant) etat.defrostFront else etat.defrostRear
                        if (actuel == null) {
                            AppLogger.w(TAG, "SHORTCUT dégivrage — état illisible, aucune action")
                            return
                        }
                        AppLogger.i(TAG, "SHORTCUT dégivrage ${if (avant) "avant" else "arrière"}" +
                            " : $actuel → ${!actuel}")
                        if (avant) MG4Hardware.setClimateDefrostFront(!actuel)
                        else       MG4Hardware.setClimateDefrostRear(!actuel)
                    }
                    ShortcutAction.HVAC_RECIRC_CYCLE -> {
                        val actuel = etat.loopMode
                        if (actuel == null) {
                            AppLogger.w(TAG, "SHORTCUT recirculation — état illisible, aucune action")
                            return
                        }
                        // Ici on BOUCLE, contrairement à la température : trois modes, aucune
                        // borne désagréable à franchir, et sans bouclage le dernier mode serait
                        // un cul-de-sac sur une touche qui ne sait qu'avancer.
                        val suivant = ExternalApi.cycleStep(
                            actuel, MG4Hardware.LoopMode.INNER, MG4Hardware.LoopMode.AUTO, 1)
                        AppLogger.i(TAG, "SHORTCUT recirculation : $actuel → $suivant")
                        MG4Hardware.setClimateLoopMode(suivant)
                    }
                    // Débit en AUTO (issue #178) : faible → moyen → fort → faible, l'ordre de
                    // l'issue. On BOUCLE, comme la recirculation : trois réglages sans danger.
                    // Réglable même hors AUTO : la voiture le garde pour le prochain AUTO.
                    ShortcutAction.HVAC_AUTO_VOLUME_CYCLE -> {
                        val actuel = etat.autoVolume
                        if (actuel == null) {
                            AppLogger.w(TAG, "SHORTCUT débit en AUTO — réglage illisible, aucune action")
                            return
                        }
                        val suivant = when (actuel) {
                            MG4Hardware.AutoVolume.LOW    -> MG4Hardware.AutoVolume.MEDIUM
                            MG4Hardware.AutoVolume.MEDIUM -> MG4Hardware.AutoVolume.HIGH
                            else                          -> MG4Hardware.AutoVolume.LOW
                        }
                        AppLogger.i(TAG, "SHORTCUT débit en AUTO : ${MG4Hardware.AutoVolume.label(actuel)} → " +
                            MG4Hardware.AutoVolume.label(suivant))
                        MG4Hardware.setClimateAutoVolume(suivant)
                    }
                    else -> {}
                }
            }

            else -> AppLogger.w(TAG, "executeVehicleAction : action non gérée ${action.name}")
        }
    }

    private fun executeToggle(action: ShortcutAction, pressKey: String = "", customId: String? = null) {
        val prefs = getSharedPreferences(PREFS_SHORTCUTS, MODE_PRIVATE)

        // CUSTOM (issue #172) : le raccourci perso de l'emplacement — donné par le bouton flottant,
        // sinon gardé sous la clé de l'emplacement, comme l'appli de OPEN_CUSTOM_APP.
        if (action == ShortcutAction.CUSTOM) {
            val id = customId ?: prefs.getString("shortcut_${pressKey}_custom_id", null)
            AppLogger.i(TAG, "SHORTCUT CUSTOM — raccourci perso ${id ?: "non choisi"} (emplacement $pressKey)")
            // Raccourci perso qui ouvre une appli (2026-11-19) : déjà à l'écran, l'écran d'avant revient.
            val perso = com.mg4.control.util.CustomShortcutSettings.get(this@MG4ControlService, id)
            val ouvreAppli = perso != null && com.mg4.control.model.CustomShortcuts.kindOf(perso) in
                setOf(com.mg4.control.model.CustomKind.APP, com.mg4.control.model.CustomKind.APP_SHORTCUT)
            if (ouvreAppli && com.mg4.control.model.AppToggle.appliesTo(pressKey) &&
                AppToggleRunner.backIfFront(this@MG4ControlService, perso?.packageName)) return
            CustomShortcutRunner.run(this@MG4ControlService, id)
            return
        }

        // RUN_RULE (Mes automatisations) : l'automatisation de l'emplacement, ou celle de la bulle.
        if (action == ShortcutAction.RUN_RULE) {
            val id = customId ?: prefs.getString("shortcut_${pressKey}_rule_id", null)
            com.mg4.control.automation.CustomRules.runManual(this@MG4ControlService, id, "raccourci $pressKey")
            return
        }

        // PROFILE_PICKER : overlay flottant au-dessus du launcher — un second appui le referme
        // (issue #137), comme le pop-up HVAC.
        if (action == ShortcutAction.PROFILE_PICKER) {
            ProfilePickerOverlay.toggle(this@MG4ControlService)
            return
        }

        // HVAC_POPUP : même famille — un second appui referme la fenêtre.
        if (action == ShortcutAction.HVAC_POPUP) {
            HvacPopupOverlay.toggle(this@MG4ControlService)
            return
        }

        // CHARGE_POPUP : même famille — rouvre le pop-up de charge, ou le referme.
        if (action == ShortcutAction.CHARGE_POPUP) {
            ChargePopupOverlay.toggle(this@MG4ControlService)
            return
        }

        // Modules de l'écran conducteur : bulle ou automatisation, quel que soit l'écran que commande le joystick.
        if (action == ShortcutAction.CLUSTER_NEXT_MODULE || action == ShortcutAction.CLUSTER_PREV_MODULE) {
            ClusterModuleOverlay.step(this@MG4ControlService, if (action == ShortcutAction.CLUSTER_NEXT_MODULE) 1 else -1)
            return
        }

        // TYRE_POPUP : même famille — un second appui referme la fenêtre.
        if (action == ShortcutAction.TYRE_POPUP) {
            TyrePopupOverlay.toggle(this@MG4ControlService)
            return
        }

        // QUICK_SETTINGS (issue #197) : même famille — un second appui referme la fenêtre.
        if (action == ShortcutAction.QUICK_SETTINGS) {
            QuickSettingsOverlay.toggle(this@MG4ControlService)
            return
        }

        // PRE_CLIMATE : même famille — pop-up de réglage, ou écran de suivi pendant un programme.
        if (action == ShortcutAction.PRE_CLIMATE) {
            PreClimate.raccourci(this@MG4ControlService)
            return
        }

        // PROJECTION : Android Auto ou CarPlay selon le téléphone en session, ou retour à l'écran
        // d'avant si la projection est déjà affichée.
        if (action == ShortcutAction.PROJECTION) {
            ProjectionShortcut.press(this@MG4ControlService)
            return
        }

        // TRACK_MODE (issue #202) : l'écran circuit de l'appli d'entretien SAIC ; déjà affiché, l'écran d'avant.
        if (action == ShortcutAction.TRACK_MODE) {
            com.mg4.control.util.TrackMode.open(this@MG4ControlService, pressKey)
            return
        }

        // SCREEN_OFF : la commande du bouton d'origine de la voiture ; un second appui rallume.
        if (action == ShortcutAction.SCREEN_OFF) {
            com.mg4.control.util.ScreenOff.toggle(this@MG4ControlService)
            return
        }

        // ANDROID_SETTINGS : ouvre les paramètres Android (ou dit qu'aucun écran n'a été trouvé).
        if (action == ShortcutAction.ANDROID_SETTINGS) {
            com.mg4.control.util.AndroidSettings.open(this@MG4ControlService)
            return
        }

        // APPLY_PROFILE : action directe — pas de toggle d'état, chaque pression applique le profil
        if (action == ShortcutAction.APPLY_PROFILE) {
            val profileId = prefs.getString("shortcut_${pressKey}_profile_id", null) ?: return
            CoroutineScope(Dispatchers.IO).launch {
                val profile = ProfileManager(applicationContext).getById(profileId)
                if (profile == null) {
                    prefs.edit().putInt("shortcut_$pressKey", ShortcutAction.NONE.id).apply()
                    AppLogger.i(TAG, "SHORTCUT APPLY_PROFILE — profil $profileId introuvable, reset NONE")
                } else {
                    AppLogger.i(TAG, "SHORTCUT APPLY_PROFILE — application de '${profile.name}'")
                    ProfileApplier.apply(profile)
                }
            }
            return
        }

        // PROFILE_CYCLE : profil suivant du cycle composé dans l'onglet Raccourcis. Annonce,
        // délai contre les appuis rapprochés et application sont dans [ProfileCycleShortcut].
        if (action == ShortcutAction.PROFILE_CYCLE) {
            ProfileCycleShortcut.press(this@MG4ControlService)
            return
        }

        // AUDIO_SOURCE_CYCLE : source suivante du cycle composé dans l'onglet Raccourcis. Même
        // mécanique que le cycle de profils, dans [AudioSourceCycleShortcut].
        if (action == ShortcutAction.AUDIO_SOURCE_CYCLE) {
            AudioSourceCycleShortcut.press(this@MG4ControlService)
            return
        }

        // Vitres : action directe, aucune bascule — une pression = une course complète.
        // La FERMETURE emprunte le chemin de la fermeture automatique, le seul qui aille au bout
        // sans personne devant l'écran : au volant, l'utilisateur ne regarde pas l'application.
        if (action == ShortcutAction.WINDOWS_OPEN_ALL || action == ShortcutAction.WINDOWS_CLOSE_ALL) {
            val ouvrir = action == ShortcutAction.WINDOWS_OPEN_ALL
            AppLogger.i(TAG, "SHORTCUT vitres : tout ${if (ouvrir) "ouvrir" else "fermer"}")
            PowerWindows.prepare()
            if (ouvrir) {
                PowerWindows.autoAll(WindowCommand.Direction.DOWN)
            } else {
                PowerWindows.closeAllAutomatically { ok ->
                    AppLogger.i(TAG, "SHORTCUT vitres : fermeture ${if (ok) "complète" else "incomplète"}")
                }
            }
            return
        }

        // Vitres par impulsion (issue #282) : un court instant, depuis la position actuelle.
        if (action == ShortcutAction.WINDOWS_PULSE_OPEN || action == ShortcutAction.WINDOWS_PULSE_CLOSE) {
            val sens = if (action == ShortcutAction.WINDOWS_PULSE_OPEN) WindowCommand.Direction.DOWN else WindowCommand.Direction.UP
            val ms = PowerWindows.pulseMs(this@MG4ControlService)
            AppLogger.i(TAG, "SHORTCUT vitres : impulsion ${if (sens == WindowCommand.Direction.DOWN) "ouverture" else "fermeture"} $ms ms")
            PowerWindows.prepare()
            PowerWindows.pulseAll(sens, ms)
            return
        }

        // Thème clair / sombre de MG4Control : l'inverse de ce qui est affiché (voir ThemeToggle).
        // setDefaultNightMode recrée l'application si elle est à l'écran ; les fenêtres du service
        // prennent le nouveau thème à leur prochaine ouverture (ThemeHelper.withAppTheme).
        if (action == ShortcutAction.THEME_TOGGLE) {
            val mode = com.mg4.control.util.ThemeToggle.toggle(this@MG4ControlService)
            AppLogger.i(TAG, "SHORTCUT thème de l'application → $mode")
            val loc = LocaleHelper.applyLocale(this@MG4ControlService)
            Handler(Looper.getMainLooper()).post {
                androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(ThemeHelper.resolveNightMode(this@MG4ControlService))
                Toast.makeText(loc, loc.getString(if (mode == "light") R.string.settings_theme_light else R.string.settings_theme_dark),
                    Toast.LENGTH_SHORT).show()
            }
            return
        }

        // VEHICLE_POWER_OFF : check P → confirmation (overlay) → extinction. Sinon message "en P".
        if (action == ShortcutAction.VEHICLE_POWER_OFF) {
            VehiclePowerOffOverlay.demander(this@MG4ControlService, "raccourci")
            return
        }

        // Actions qui INTERROGENT le véhicule à chaque pression, au lieu de suivre l'état en
        // mémoire utilisé plus bas. C'est indispensable pour celles-ci : l'utilisateur peut
        // aussi agir sur la clim, l'ESC ou la somnolence depuis l'écran d'origine ou la carte
        // du Dashboard, et un état mémorisé serait déphasé dès la première fois.
        if (action in DIRECT_VEHICLE_ACTIONS) {
            CoroutineScope(Dispatchers.IO).launch { executeVehicleAction(action) }
            return
        }

        // Bascules ON/OFF : l'état à inverser est relu sur le véhicule (issue #114).
        if (action in READ_TOGGLES) {
            CoroutineScope(Dispatchers.IO).launch { executeReadToggle(action) }
            return
        }

        // Reste le cycle anti-collision A/B : état en mémoire (réinitialisé au démarrage du service).
        // Évite le bug du 1er appui causé par un état SharedPrefs désynchronisé après redémarrage.
        val newState = !(toggleStates[action.name] ?: false)
        toggleStates[action.name] = newState

        AppLogger.i(TAG, "SHORTCUT ${action.name} → ${if (newState) "ON/A" else "OFF/B"}")

        CoroutineScope(Dispatchers.IO).launch {
            when (action) {
                ShortcutAction.AEB_CYCLE -> {
                    val mode = if (newState)
                        prefs.getInt("shortcut_aeb_mode_a", AebMode.ALARM)
                    else
                        prefs.getInt("shortcut_aeb_mode_b", AebMode.ALARM_BRAKE)
                    MG4Hardware.setAebMode(mode)
                }
                ShortcutAction.OPEN_APP -> {
                    // Déjà à l'écran (2026-11-19) : l'écran d'avant revient, comme pour Android Auto / CarPlay.
                    if (com.mg4.control.model.AppToggle.appliesTo(pressKey) && AppToggleRunner.backIfFront(this@MG4ControlService, packageName)) return@launch
                    val intent = Intent(this@MG4ControlService, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }
                    startActivity(intent)
                }
                ShortcutAction.OPEN_CUSTOM_APP -> {
                    // Bouton flottant : l'appli de la bulle (2026-11-17) ; sinon celle de l'emplacement.
                    val pkg = customId ?: prefs.getString("shortcut_${pressKey}_custom_app", null)
                    if (com.mg4.control.model.AppToggle.appliesTo(pressKey) && AppToggleRunner.backIfFront(this@MG4ControlService, pkg)) return@launch
                    if (pkg != null) {
                        val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
                        if (launchIntent != null) {
                            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            startActivity(launchIntent)
                        }
                    }
                }
                else -> {}
            }
        }
    }

    /**
     * Bascule ON/OFF dont l'état est relu sur le véhicule. Sans cette lecture, le premier appui
     * réactivait un One Pedal que le profil venait d'activer au démarrage, et seul le second le
     * coupait (issue #114).
     *
     * [ToggleTracker] décide de l'état à inverser : la lecture quand elle fait foi, la dernière
     * consigne sinon — ce qui redonne l'ancienne alternance sur un firmware où l'état ne se lit
     * pas. La relecture, [ToggleTracker.SETTLE_MS] plus tard, lui apprend si la lecture suit.
     */
    private suspend fun executeReadToggle(action: ShortcutAction) {
        // Son et vibration du maintien de voie : la voiture ne les propose pas dans tous les modes. Le
        // dire, plutôt que d'alterner dans le vide (issue #345).
        if ((action == ShortcutAction.SOUND_WARNING || action == ShortcutAction.LANE_VIBRATION_TOGGLE) && readToggle(action) == null) {
            AppLogger.i(TAG, "SHORTCUT ${action.name} : pas proposé par la voiture, aucune action")
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(this, LocaleHelper.applyLocale(this).getString(R.string.lane_warning_unavailable), Toast.LENGTH_LONG).show()
            }
            return
        }
        val jeton = toggleMutex.withLock {
            val suivi = toggleTrackers.getOrPut(action) { ToggleTracker() }
            val lu = readToggle(action)
            val maintenant = SystemClock.elapsedRealtime()
            val cible = !suivi.current(lu, maintenant)
            AppLogger.i(TAG, "SHORTCUT ${action.name} : lu=${lu ?: "illisible"} → ${if (cible) "ON" else "OFF"}")
            writeToggle(action, cible)
            suivi.onCommand(cible, maintenant)
        }
        delay(ToggleTracker.SETTLE_MS)
        toggleMutex.withLock { toggleTrackers[action]?.onReadBack(jeton, readToggle(action)) }
    }

    /** État lu sur le véhicule, `null` s'il est illisible (ou si la lecture échoue). */
    private fun readToggle(action: ShortcutAction): Boolean? = runCatching {
        when (action) {
            ShortcutAction.ONE_PEDAL -> MG4Hardware.isOnePedalOn()
            ShortcutAction.ENERGY_SAVING_TOGGLE -> MG4Hardware.isEnergySavingOn()
            ShortcutAction.TSR_TOGGLE           -> MG4Hardware.isTsrOn()
            ShortcutAction.SOUND_WARNING        -> MG4Hardware.offeredLaneSound()
            ShortcutAction.LANE_VIBRATION_TOGGLE -> MG4Hardware.offeredLaneVibration()
            ShortcutAction.OVERSPEED_ALARM      -> MG4Hardware.isOverspeedAlarmOn()
            ShortcutAction.SPEED_LIMIT_TONE     -> MG4Hardware.isSpeedLimitToneOn()
            else                                -> null
        }
    }.getOrNull()

    private fun writeToggle(action: ShortcutAction, on: Boolean) {
        when (action) {
            ShortcutAction.ONE_PEDAL -> {
                // Issue #226 (2026-11-08) : par défaut, couper le One Pedal suffit — la voiture remet
                // d'elle-même le niveau d'avant (vérifié en voiture) ; sinon le niveau choisi dans
                // Raccourcis › 1 Pédale.
                val impose = if (on) null else OnePedalReturn.levelFor(
                    getSharedPreferences(PREFS_SHORTCUTS, MODE_PRIVATE).getInt(OnePedalReturn.KEY, OnePedalReturn.PREVIOUS))
                when {
                    on -> MG4Hardware.setRegenLevel(RegenLevel.ONE_PEDAL)
                    impose != null -> MG4Hardware.setRegenLevel(impose)
                    else -> MG4Hardware.setOnePedal(false)
                }
            }
            ShortcutAction.ENERGY_SAVING_TOGGLE -> MG4Hardware.setEnergySavingMode(on)
            ShortcutAction.TSR_TOGGLE           -> MG4Hardware.setTsrMode(on)
            ShortcutAction.SOUND_WARNING        -> MG4Hardware.setOfferedLaneSound(on)
            ShortcutAction.LANE_VIBRATION_TOGGLE -> MG4Hardware.setOfferedLaneVibration(on)
            ShortcutAction.OVERSPEED_ALARM      -> MG4Hardware.setOverspeedAlarm(on)
            ShortcutAction.SPEED_LIMIT_TONE     -> MG4Hardware.setSpeedLimitTone(on)
            else -> {}
        }
    }

    /**
     * Planifie l'application du profil au démarrage du processus (one-shot).
     * Priorité : profil BT associé → profil par défaut.
     * Si connectedMacs est vide (téléphone connecté avant démarrage du service),
     * une requête HFP async est effectuée en fallback.
     */
    private fun scheduleDefaultProfileOnce() {
        if (profileScheduled) {
            AppLogger.i(TAG, "Profil déjà planifié — skip")
            return
        }
        profileScheduled = true

        if (GarageMode.isOn(this)) {
            AppLogger.i(TAG, "Mode Garage — aucun profil au démarrage")
            return
        }
        if (!profileTriggers.atServiceStart()) {
            AppLogger.i(TAG, "Profil au READY seulement — rien au démarrage")
            return
        }

        // Automatisation température (précédence : après choix manuel, avant BT/défaut).
        tryTemperatureAutomation(onFallback = { resolveBtOrDefaultOnSchedule() })
    }

    /** Résolution BT (+ fallback HFP) → défaut au démarrage service (corps historique, inchangé). */
    private fun resolveBtOrDefaultOnSchedule() {
        val pm = ProfileManager(applicationContext)

        // [BT-PROFILES] Cherche tous les profils BT parmi les appareils déjà connus en mémoire
        val btProfiles = BluetoothProfileManager.getConnectedMacs()
            .mapNotNull { mac -> pm.getProfileForBtDevice(mac) }
            .distinctBy { it.id }

        when {
            btProfiles.size >= 2 -> {
                // Conflit BT : plusieurs appareils ont un profil associé → popup de sélection
                AppLogger.i(TAG, "[BT] ${btProfiles.size} profils BT en conflit — popup de sélection")
                MG4Hardware.whenKatman1Ready {
                    ProfilePickerOverlay.show(
                        context      = applicationContext,
                        profiles     = btProfiles,
                        onAutoDismiss = {
                            // Timeout sans sélection → applique le 1er profil (comportement historique)
                            CoroutineScope(Dispatchers.IO).launch {
                                AppLogger.i(TAG, "[BT] Timeout → fallback profil '${btProfiles[0].name}'")
                                ProfileApplier.apply(btProfiles[0], autoStart = true) { ok ->
                                    AppLogger.i(TAG, "[BT] Fallback '${btProfiles[0].name}' — ok=$ok")
                                }
                            }
                        }
                    )
                }
                return
            }
            btProfiles.size == 1 -> {
                AppLogger.i(TAG, "[BT] Profil BT '${btProfiles[0].name}' trouvé au démarrage — en attente Katman1")
                MG4Hardware.whenKatman1Ready {
                    ProfileApplier.apply(btProfiles[0], autoStart = true) { ok ->
                        AppLogger.i(TAG, "[BT] Profil '${btProfiles[0].name}' appliqué — ok=$ok")
                    }
                }
                return
            }
        }

        // [BT-PROFILES] Fallback : requête HFP async (cas téléphone connecté avant démarrage service)
        BluetoothProfileManager.checkConnectedHfpDevices(applicationContext) { devices ->
            val hfpProfiles = devices.mapNotNull { dev -> pm.getProfileForBtDevice(dev.address) }
                .distinctBy { it.id }

            when {
                hfpProfiles.size >= 2 -> {
                    AppLogger.i(TAG, "[BT-HFP] ${hfpProfiles.size} profils en conflit — popup")
                    MG4Hardware.whenKatman1Ready {
                        ProfilePickerOverlay.show(
                            context       = applicationContext,
                            profiles      = hfpProfiles,
                            onAutoDismiss = {
                                CoroutineScope(Dispatchers.IO).launch {
                                    AppLogger.i(TAG, "[BT-HFP] Timeout → fallback '${hfpProfiles[0].name}'")
                                    ProfileApplier.apply(hfpProfiles[0], autoStart = true) { ok ->
                                        AppLogger.i(TAG, "[BT-HFP] Fallback appliqué — ok=$ok")
                                    }
                                }
                            }
                        )
                    }
                }
                hfpProfiles.size == 1 -> {
                    AppLogger.i(TAG, "[BT-HFP] Profil '${hfpProfiles[0].name}' trouvé via HFP — en attente Katman1")
                    MG4Hardware.whenKatman1Ready {
                        ProfileApplier.apply(hfpProfiles[0], autoStart = true) { ok ->
                            AppLogger.i(TAG, "[BT-HFP] Profil '${hfpProfiles[0].name}' appliqué — ok=$ok")
                        }
                    }
                }
                else -> {
                    // Aucun match BT → profil par défaut
                    val defaultProfile = pm.getDefaultProfile()
                    if (defaultProfile == null) {
                        AppLogger.i(TAG, "Aucun profil par défaut défini — skip")
                        return@checkConnectedHfpDevices
                    }
                    AppLogger.i(TAG, "Profil par défaut '${defaultProfile.name}' — en attente Katman1")
                    MG4Hardware.whenKatman1Ready {
                        AppLogger.i(TAG, "Hardware prêt → application du profil '${defaultProfile.name}'")
                        ProfileApplier.apply(defaultProfile, autoStart = true) { ok ->
                            AppLogger.i(TAG, "Profil '${defaultProfile.name}' appliqué — ok=$ok")
                        }
                    }
                }
            }
        }
    }

    // ── Listener IGNITION_STATE (Katman5) ────────────────────────────────────

    /** Sièges et volant chauffants déclarés par la voiture, dès que la connexion est prête. */
    private fun lireChauffages() {
        MG4Hardware.whenKatman1Ready {
            CoroutineScope(Dispatchers.IO).launch {
                repeat(CHAUFFAGES_ESSAIS) { essai ->
                    if (essai > 0) delay(CHAUFFAGES_PAUSE_MS)
                    val chauffages = com.mg4.control.hardware.HeatEquipmentReader.refresh(applicationContext)
                    // Même lecture : la voiture a-t-elle l'alerte de collision arrière (issue #334) ?
                    if (com.mg4.control.hardware.RearCollisionEquipment.refresh(applicationContext) && chauffages) return@launch
                }
                AppLogger.w(TAG, "équipement (chauffages, collision arrière) illisible, dernier état connu gardé")
            }
        }
    }

    /**
     * Enregistre le listener Katman5 sur les changements d'état d'allumage.
     * RUN (0x2) = contact mis, pas le vrai READY : [profileTriggers] décide de ce qui s'applique.
     */
    private fun registerIgnitionListener() {
        val vcListener: (Int) -> Unit = { state ->
            profileTriggers.onIgnition(state)
            when (state) {
                MG4Hardware.CarIgnitionItem.RUN -> {
                    AppLogger.i(TAG, "Katman5 IGNITION_RUN")
                    // Le combiné se rallume avec le contact : le module a pu s'y détacher.
                    ClusterModuleOverlay.verifierEtRecoller("IGNITION_RUN")
                }
                MG4Hardware.CarIgnitionItem.OFF -> {
                    com.mg4.control.profile.OnePedalGuard.stopWatch("contact coupé")
                    // Extinction → on oublie le choix manuel : le prochain cycle repart sur le défaut/BT
                    if (ProfileApplier.lastManualProfileId != null) {
                        AppLogger.i(TAG, "Katman5 IGNITION_OFF → reset du choix manuel")
                        ProfileApplier.lastManualProfileId = null
                    }
                }
            }
        }
        vehicleConditionListener = vcListener
        MG4Hardware.registerVehicleConditionListener(vcListener)
        AppLogger.i(TAG, "Listener Katman5 enregistré (profil : ${ProfileMoment.effective(this).key})")
        // Toujours abonné : le choix est relu à chaque événement. La première lecture dit si la voiture
        // est DÉJÀ en READY (elle roulait avant la fin du démarrage).
        com.mg4.control.hardware.ReadyWatcher.add(profileReadyListener)
    }

    /**
     * [BT-PROFILES] Enregistre les receivers ACL Bluetooth pour maintenir
     * la liste des appareils connectés dans BluetoothProfileManager.
     */
    private fun registerBtAclReceiver() {
        btAclReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                // Un téléphone qui se connecte applique un profil : c'est typiquement ce
                // qu'un technicien verrait arriver sans l'avoir demandé.
                if (GarageMode.isOn(ctx)) return
                val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                    ?: return
                val mac = device.address ?: return
                when (intent.action) {
                    BluetoothDevice.ACTION_ACL_CONNECTED -> {
                        BluetoothProfileManager.onDeviceConnected(mac)
                        AppLogger.i(TAG, "[BT] Appareil connecté : $mac")
                    }
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        BluetoothProfileManager.onDeviceDisconnected(mac)
                        AppLogger.i(TAG, "[BT] Appareil déconnecté : $mac")
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        // Broadcasts système protégés (seul le système peut les émettre) : pas de permission
        // supplémentaire à exiger, mais l'export est rendu explicite.
        ContextCompat.registerReceiver(
            this, btAclReceiver, filter, ContextCompat.RECEIVER_EXPORTED
        )
        AppLogger.i(TAG, "[BT] BtAclReceiver enregistré")
        // Ce qui est déjà connecté : les événements ne diront que ce qui change ensuite. Après
        // l'écoute (rien ne se perd entre les deux), avant les automatisations (pas de faux
        // « un téléphone se connecte »). Même règle que l'écoute : rien en Mode Garage.
        if (!GarageMode.isOn(this)) {
            val deja = BluetoothProfileManager.semerConnectes(applicationContext)
            AppLogger.i(TAG, "[BT] déjà connectés au démarrage : ${if (deja.isEmpty()) "aucun" else deja.joinToString()}")
        }
    }

    /**
     * Automatisation température — précédence : après choix manuel, avant BT/défaut.
     * Non applicable (désactivée / temp illisible / < seuil / profil absent) => [onFallback].
     * Applicable => application directe (case cochée) ou popup de confirmation
     * (NON/timeout => [onFallback]).
     */
    private fun tryTemperatureAutomation(onFallback: () -> Unit) {
        val ctx = applicationContext
        val cfg = AutomationSettings.read(ctx)
        // Sortie silencieuse = impossible de diagnostiquer à distance : on trace TOUJOURS
        // la config, y compris quand la feature est simplement désactivée.
        if (!cfg.enabled) {
            AppLogger.i(TAG, "Auto temp: DÉSACTIVÉE dans Réglages → fallback BT/défaut")
            onFallback(); return
        }
        val profile = cfg.profileId.takeIf { it.isNotEmpty() }?.let { ProfileManager(ctx).getById(it) }

        MG4Hardware.whenKatman1Ready {
            val temp = MG4Hardware.getOutsideTempCelsius()
            // enabled = true : désactivée, on est déjà sorti plus haut (cfg est un instantané).
            val outcome = AutomationDecision.evaluate(true, temp, cfg.threshold, cfg.direction, profile != null)
            AppLogger.i(TAG, "Auto temp: config → dir=${cfg.direction} seuil=${cfg.threshold}°C " +
                "profil='${profile?.name ?: "AUCUN"}' auto=${cfg.autoExecute} | temp lue=${temp ?: "illisible"} → $outcome")
            if (outcome != AutomationDecision.Outcome.APPLY || profile == null || temp == null) {
                AppLogger.i(TAG, "Auto temp: non applicable → fallback BT/défaut")
                onFallback(); return@whenKatman1Ready
            }
            if (cfg.autoExecute) {
                AppLogger.i(TAG, "Auto temp → application directe '${profile.name}' (temp=$temp dir=${cfg.direction} seuil=${cfg.threshold})")
                ProfileApplier.apply(profile, autoStart = true) { ok -> AppLogger.i(TAG, "Auto temp appliqué — ok=$ok") }
            } else {
                AppLogger.i(TAG, "Auto temp → popup confirmation '${profile.name}'")
                ProfileConfirmOverlay.show(
                    context     = ctx,
                    profile     = profile,
                    threshold   = cfg.threshold,
                    currentTemp = temp,
                    direction   = cfg.direction,
                    onConfirmed = {
                        CoroutineScope(Dispatchers.IO).launch {
                            ProfileApplier.apply(profile, autoStart = true) { ok -> AppLogger.i(TAG, "Auto temp OUI '${profile.name}' — ok=$ok") }
                        }
                    },
                    onDeclined  = { onFallback() }
                )
            }
        }
    }

    /**
     * Automatisation « Déclenchement A/C via la température ».
     *
     * Indépendante des profils : elle a son propre interrupteur, et ne remplace ni ne retarde la
     * chaîne profil — les deux tournent en parallèle. Le Mode Garage, lui, les suspend toutes les
     * deux : c'est bien un comportement autonome, visible de l'extérieur.
     *
     * Anti-rebond [CLIMATE_AUTO_DEBOUNCE_MS] : démarrage service et IGNITION_RUN se suivent de
     * près, et réappliquer écraserait un réglage manuel fait entre les deux.
     *
     * Mode de déclenchement ([ClimateAutomationSettings.Trigger]) : le même souci, étendu à tout
     * le temps où l'application tourne. Par défaut, une seule décision par démarrage de la voiture.
     */
    private fun tryClimateAutomation(origin: String) {
        val ctx = applicationContext
        if (GarageMode.isOn(ctx)) {
            AppLogger.i(TAG, "Auto A/C ($origin) : Mode Garage — rien n'est appliqué")
            return
        }
        val cfg = ClimateAutomationSettings.read(ctx)
        // Comme pour l'auto température : on trace toujours, même désactivée — sinon un
        // utilisateur qui dit « ça ne marche pas » ne laisse aucune trace exploitable.
        if (!cfg.enabled) {
            AppLogger.i(TAG, "Auto A/C ($origin) : DÉSACTIVÉE dans Automatisation")
            return
        }
        if (!MG4Hardware.hasClimateControl()) {
            AppLogger.i(TAG, "Auto A/C ($origin) : clim non pilotable sur ce firmware")
            return
        }
        // Mode de déclenchement : une décision déjà prise depuis le démarrage de l'application
        // ferme la porte, selon le mode choisi. Avant tout le reste : une fois la porte fermée,
        // ni le profil ni la température n'ont plus à être consultés.
        if (!ClimateAutomationDecision.allowed(cfg, climateRun.evaluated, climateRun.triggered)) {
            AppLogger.i(TAG, "Auto A/C ($origin) : mode ${cfg.trigger}, décision déjà prise depuis le " +
                "démarrage de l'application (évaluée=${climateRun.evaluated}, appliquée=" +
                "${climateRun.triggered}) — rien n'est appliqué")
            return
        }
        // LE PROFIL EST PRIORITAIRE. S'il porte son propre bloc clim, l'automatisation n'a rien
        // à dire : sans cette règle les deux s'écriraient dessus au contact, dans un ordre que
        // rien ne garantit, et le résultat dépendrait de qui finit en dernier.
        //
        // Seul compte un profil appliqué DEPUIS le démarrage de l'application
        // ([ActiveProfile.sessionId]) : le profil actif mémorisé désigne, au démarrage du service,
        // celui du trajet précédent — qui ne sera peut-être pas appliqué cette fois (issue #121).
        // Il est renseigné DÈS L'ENTRÉE de ProfileApplier.apply(), avant même les écritures
        // véhicule : au contact, où le profil est appliqué juste avant, il désigne bien le profil
        // du cycle en cours ; au démarrage du service, [climateAutomationAtStart] l'attend.
        val profilActif = ActiveProfile.sessionId?.let { ProfileManager(ctx).getById(it) }
        // writesClimate et non hvacEnabled : un profil dont la catégorie Confort est coupée
        // n'écrit pas sa climatisation, il n'a donc rien décidé.
        if (profilActif != null && ClimateAutomationDecision.yieldsToProfile(profilActif.writesClimate)) {
            AppLogger.i(TAG, "Auto A/C ($origin) : le profil actif '${profilActif.name}' porte " +
                "sa propre climatisation — priorité au profil")
            // Le profil a décidé de la climatisation pour ce démarrage : c'est une décision.
            climateRun.decidedNothing()
            return
        }
        climateRun.debouncedFor(System.currentTimeMillis(), CLIMATE_AUTO_DEBOUNCE_MS)?.let { since ->
            AppLogger.i(TAG, "Auto A/C ($origin) : déjà appliquée il y a ${since / 1000}s — skip")
            return
        }

        MG4Hardware.whenKatman1Ready {
            val temp = MG4Hardware.getOutsideTempCelsius()
            val outcome = ClimateAutomationDecision.evaluate(cfg, temp)
            AppLogger.i(TAG, "Auto A/C ($origin) : chaud=${cfg.hot.active}/≥${cfg.hot.threshold}°C " +
                "froid=${cfg.cold.active}/≤${cfg.cold.threshold}°C | temp lue=${temp ?: "illisible"} → $outcome")
            val rule = when (outcome) {
                ClimateAutomationDecision.Outcome.HOT  -> cfg.hot
                ClimateAutomationDecision.Outcome.COLD -> cfg.cold
                ClimateAutomationDecision.Outcome.NONE -> {
                    // Température lisible sans seuil atteint : c'est une décision, quel que soit
                    // le mode (en changer ensuite prend effet tout de suite). Illisible, elle ne
                    // dit rien : l'occasion du démarrage reste entière.
                    if (ClimateAutomationDecision.decides(temp)) climateRun.decidedNothing()
                    return@whenKatman1Ready
                }
            }
            if (!climateRun.begin()) {
                AppLogger.i(TAG, "Auto A/C ($origin) : un envoi est déjà en cours — skip")
                return@whenKatman1Ready
            }
            // L'attente puis applyClimatePreset (des bascules, plusieurs secondes) → jamais sur le main thread.
            CoroutineScope(Dispatchers.IO).launch {
                // La décision n'est notée qu'à la fin, et seulement si l'envoi a pu partir : un
                // envoi abandonné ne doit consommer ni l'occasion du démarrage ni l'anti-rebond.
                var sent = false
                try {
                    // Démarrage à froid : la clim peut n'être joignable qu'un instant après
                    // CarPropertyManager (voie carapi des firmwares A9). On l'attend.
                    val debut = System.currentTimeMillis()
                    val joignable = ClimateAutomationRun.awaitReady(CLIMATE_READY_ATTEMPTS, CLIMATE_READY_PAUSE_MS) {
                        MG4Hardware.isClimateReachable()
                    }
                    val attente = System.currentTimeMillis() - debut
                    if (!joignable) {
                        AppLogger.w(TAG, "Auto A/C ($origin) : climatisation injoignable après ${attente / 1000} s — " +
                            "règle $outcome NON envoyée, nouvel essai au prochain déclenchement")
                    } else {
                        if (attente >= CLIMATE_READY_PAUSE_MS) {
                            AppLogger.i(TAG, "Auto A/C ($origin) : climatisation joignable après $attente ms d'attente")
                        }
                        sent = true
                        val ok = MG4Hardware.applyClimatePreset(
                            targetTemp   = rule.targetTemp,
                            fanLevel     = rule.fanLevel,
                            airFlow      = rule.airFlow,
                            autoMode     = rule.autoMode,
                            loopMode     = rule.loopMode
                        )
                        AppLogger.i(TAG, "Auto A/C ($origin) : règle $outcome appliquée — ok=$ok")
                    }
                } finally {
                    climateRun.end(sent, System.currentTimeMillis())
                }
            }
        }
    }

    /**
     * Applique le profil approprié, au contact ou au vrai READY selon [ProfileMoment].
     * Priorité : choix manuel récent (popup/app) → profil BT associé → profil par défaut.
     */
    private fun applyDefaultProfileOnIgnition() {
        if (GarageMode.isOn(this)) {
            AppLogger.i(TAG, "IGNITION → Mode Garage, aucun profil appliqué")
            return
        }

        val pm = ProfileManager(applicationContext)

        // Choix manuel récent (popup volant / app) → prioritaire sur BT et défaut.
        // L'utilisateur a explicitement sélectionné un profil depuis le démarrage : on le respecte,
        // SAUF s'il a demandé à revenir au profil par défaut à chaque passage en READY
        // ([ReadyProfilePolicy]) : le choix est alors oublié et la chaîne ci-dessous décide.
        val retourDefaut = ReadyProfilePolicy.isEnabled(this) && ProfileMoment.effective(this).usesReady
        if (ReadyProfilePolicy.forgetsManual(ProfileApplier.lastManualProfileId, retourDefaut)) {
            AppLogger.i(TAG, "IGNITION → choix manuel oublié (option « revenir au profil par défaut »)")
            ProfileApplier.lastManualProfileId = null
        }
        val manualId = ReadyProfilePolicy.manualToReapply(ProfileApplier.lastManualProfileId, retourDefaut)
        if (manualId != null) {
            val manualProfile = pm.getById(manualId)
            if (manualProfile != null) {
                AppLogger.i(TAG, "IGNITION → choix manuel respecté : '${manualProfile.name}'")
                MG4Hardware.whenKatman1Ready {
                    ProfileApplier.apply(manualProfile, autoStart = true) { ok ->
                        AppLogger.i(TAG, "IGNITION → profil manuel '${manualProfile.name}' ré-appliqué — ok=$ok")
                    }
                }
                return
            } else {
                // Profil supprimé entre-temps → on oublie le choix et on retombe sur le défaut/BT
                AppLogger.i(TAG, "IGNITION → choix manuel introuvable (id=$manualId), fallback défaut/BT")
                ProfileApplier.lastManualProfileId = null
            }
        }

        // Automatisation température (précédence : après choix manuel, avant BT/défaut).
        tryTemperatureAutomation(onFallback = { resolveBtOrDefaultOnIgnition() })
    }

    /** Résolution BT → défaut au passage RUN (corps historique, inchangé). */
    private fun resolveBtOrDefaultOnIgnition() {
        val pm = ProfileManager(applicationContext)
        // [BT-PROFILES] Cherche tous les profils BT parmi les appareils connectés
        val btProfiles = BluetoothProfileManager.getConnectedMacs()
            .mapNotNull { mac -> pm.getProfileForBtDevice(mac) }
            .distinctBy { it.id }

        when {
            btProfiles.size >= 2 -> {
                AppLogger.i(TAG, "IGNITION [BT] → ${btProfiles.size} profils en conflit — popup")
                MG4Hardware.whenKatman1Ready {
                    ProfilePickerOverlay.show(
                        context       = applicationContext,
                        profiles      = btProfiles,
                        onAutoDismiss = {
                            CoroutineScope(Dispatchers.IO).launch {
                                AppLogger.i(TAG, "IGNITION [BT] Timeout → fallback '${btProfiles[0].name}'")
                                ProfileApplier.apply(btProfiles[0], autoStart = true) { ok ->
                                    AppLogger.i(TAG, "IGNITION [BT] Fallback appliqué — ok=$ok")
                                }
                            }
                        }
                    )
                }
            }
            btProfiles.size == 1 -> {
                AppLogger.i(TAG, "IGNITION [BT] → application du profil '${btProfiles[0].name}'")
                MG4Hardware.whenKatman1Ready {
                    ProfileApplier.apply(btProfiles[0], autoStart = true) { ok ->
                        AppLogger.i(TAG, "IGNITION [BT] → profil '${btProfiles[0].name}' appliqué — ok=$ok")
                    }
                }
            }
            else -> {
                // Aucun match BT → profil par défaut
                val defaultProfile = pm.getDefaultProfile() ?: run {
                    AppLogger.i(TAG, "IGNITION → aucun profil par défaut, skip")
                    return
                }
                AppLogger.i(TAG, "IGNITION → application du profil par défaut '${defaultProfile.name}'")
                MG4Hardware.whenKatman1Ready {
                    ProfileApplier.apply(defaultProfile, autoStart = true) { ok ->
                        AppLogger.i(TAG, "IGNITION → profil '${defaultProfile.name}' appliqué — ok=$ok")
                    }
                }
            }
        }
    }

    // ── Receiver sync thème launcher (SWI69 / SWI131 / SWI132) ─────────────

    /**
     * Écoute le broadcast "com.saicmotor.changeSkin" émis par le launcher MG
     * lorsque l'utilisateur change de thème (sombre ↔ clair).
     * Ne fait rien si le firmware n'expose pas SKIN_THEME_CONFIG ou si
     * l'utilisateur a choisi un thème manuel (mode ≠ "auto").
     */
    private fun registerSkinChangeReceiver() {
        // ⚠️ NE PLUS conditionner l'enregistrement à hasSkinThemeConfig(). Le service démarre sur
        // LOCKED_BOOT_COMPLETED, donc AVANT le déverrouillage et avant que le launcher soit debout :
        // si SKIN_THEME_CONFIG n'est pas encore lisible à cet instant, l'ancienne sonde one-shot
        // concluait « firmware sans skin » et le receiver n'était JAMAIS enregistré de toute la vie
        // du process — le thème auto restait mort jusqu'au prochain redémarrage. Sur un firmware
        // qui n'émet pas ce broadcast, un receiver inutilisé ne coûte rien.
        AppLogger.i(TAG, "[THEME] SKIN_THEME_CONFIG lisible au démarrage=${ThemeHelper.hasSkinThemeConfig(this)}")
        skinChangeReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val prefs = getSharedPreferences("mg4_settings", MODE_PRIVATE)
                // Défaut "auto" — cohérent avec ThemeHelper et MG4App. L'ancien défaut "dark"
                // faisait sortir le receiver si la clé manquait.
                if (prefs.getString(ThemeHelper.PREF_THEME_MODE, "auto") != "auto") return

                val nightMode = ThemeHelper.getLauncherNightMode(ctx)
                Handler(Looper.getMainLooper()).post {
                    androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(nightMode)
                    ThemeHelper.notifyThemeChanged()
                }
                AppLogger.i(TAG, "[THEME] changeSkin reçu → nightMode=$nightMode")
            }
        }
        // Émis par le launcher SAIC (app externe) : export explicite. N'écrit rien dans le
        // véhicule — un broadcast forgé ne peut que changer le thème de l'app.
        ContextCompat.registerReceiver(
            this, skinChangeReceiver, IntentFilter(ThemeHelper.ACTION_SKIN_CHANGE),
            ContextCompat.RECEIVER_EXPORTED
        )
        AppLogger.i(TAG, "[THEME] SkinChangeReceiver enregistré")
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "MG4 Control", NotificationManager.IMPORTANCE_LOW)
            )
        }
        // La notification est le seul endroit visible en permanence : sans elle, un Mode
        // Garage oublié se manifesterait par « plus rien ne marche » sans explication.
        // Langue choisie dans l'application, pas celle du système : le service n'a pas de
        // configuration propre, et l'ancien texte était de toute façon en dur.
        val loc = LocaleHelper.applyLocale(this)
        val etat = if (GarageMode.isOn(this)) loc.getString(R.string.notif_garage_mode)
                   else loc.getString(R.string.notif_service_active)
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("MG4 Control")
            .setContentText(etat)
            .setSmallIcon(R.mipmap.ic_launcher)
            .build()
    }

    /** Nom d'un mode, le même que sur l'écran Conduite. */
    private fun libelleMode(m: DriveMode): Int = when (m) {
        DriveMode.ECO    -> R.string.drive_eco
        DriveMode.NORMAL -> R.string.drive_normal
        DriveMode.SPORT  -> R.string.drive_sport
        DriveMode.SNOW   -> R.string.drive_snow
        DriveMode.CUSTOM -> R.string.drive_custom
    }
}
