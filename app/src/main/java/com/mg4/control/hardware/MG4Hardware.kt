package com.mg4.control.hardware

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.AudioManager
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.view.KeyEvent
import java.util.concurrent.ConcurrentHashMap
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import com.mg4.control.debug.AppLogger
import com.mg4.control.model.AirFlow
import com.mg4.control.model.BatteryHeating
import com.mg4.control.model.CustomDriveScale
import com.mg4.control.model.DriveMode
import com.mg4.control.model.HvacPopup
import com.mg4.control.model.LaneWarnings
import com.mg4.control.model.RearCollision
import com.mg4.control.model.RegenLevel
import com.mg4.control.model.SeatHeat
import com.mg4.control.model.VolumeTarget
import com.mg4.control.shortcut.AudioSource
import com.mg4.control.util.ClimateAutoScope
import com.mg4.control.util.FirmwareInfo
import com.mg4.control.util.GarageMode
import com.saicmotor.common.CommandParcelable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Hardware abstraction layer for MG4 vehicle control.
 * Reconstructed from DriveHub Dort 0.9 smali.
 *
 * Three communication layers (mirrors original exactly):
 *  Katman1 — android.car.Car → CarPropertyManager / CarHvacManager (async ServiceConnection)
 *  Katman2 — ServiceManager.getService("vehiclesetting") → raw IBinder (often SELinux-blocked)
 *  Katman3 — bindService(VehicleService) → IHubService → sub-services (not needed for our use case)
 */
object MG4Hardware {

    private const val TAG = "MG4_HW"

    // Area IDs
    private const val AREA_GLOBAL = 0x1000000
    private const val AREA_HVAC   = 0x75

    // Vehicle property IDs
    private const val PROP_DRIVE_MODE  = 0x2140a17c
    private const val PROP_REGEN_LEVEL = 0x2140a191
    private const val PROP_ONE_PEDAL   = 0x2140a193
    const val PROP_SEAT_HEAT_L         = 0x15402513
    const val PROP_SEAT_HEAT_R         = 0x15402514
    const val PROP_STEERING_HEAT       = 0x1540253a

    // SAIC binder transaction codes
    private const val TX_SET_DRIVE_MODE  = 0x82
    private const val TX_SET_REGEN_LEVEL = 0xa1
    private const val TX_SET_ONE_PEDAL   = 0xa4

    private const val DESCRIPTOR_VEHICLE  = "com.saicmotor.sdk.vehiclesettings.IVehicleSettingService"
    private const val DESCRIPTOR_VSM132   = "com.saicmotor.vehiclesetting.IVehicleSettingService"
    private const val PREFS_NAME          = "drivehub_dort"
    private const val KEY_LAST_DRIVE_MODE = "last_drive_mode"

    // ADAS property IDs — SWI133 (getMixProperty / getIntProperty)
    private const val PROP_OVERSPEED_ALARM       = 0x503004e
    private const val PROP_SPEED_LIMIT_TONE      = 0x503004f
    private const val PROP_MIX_INTELLIGENT_DRIVE = 0x32

    // ELK — Assistant de sortie de voie (SWI133)
    // Accès via IVehicleSettingService binder (sVehicleBinder) — smali IVehicleSettingService$Stub$Proxy
    // getLaneKeepingAsstMode()   → TX 0x53 (synchrone, reply: readException + readInt)
    // setLaneKeepingAsstMode(I)  → TX 0x54 (ONEWAY, data: writeInt(value))
    // getLaneKeepingAsstSen()    → TX 0x55 (synchrone)
    // setLaneKeepingAsstSen(I)   → TX 0x56 (ONEWAY)
    // Mode  : 1=OFF, 2=Alerte(LDW), 3=Aider(LDP), 5=Maintien d'urgence(ELK)
    // Sen   : 1=Faible, 2=Standard, 3=Élevé
    private const val TX_ELK_GET_MODE = 0x53
    private const val TX_ELK_SET_MODE = 0x54
    private const val TX_ELK_GET_SEN  = 0x55
    private const val TX_ELK_SET_SEN  = 0x56
    private const val TX_LANE_GET_SOUND     = 0x57
    private const val TX_LANE_SET_SOUND     = 0x58
    private const val TX_LANE_GET_VIBRATION = 0x59
    private const val TX_LANE_SET_VIBRATION = 0x5a
    private const val KEY_TSR_SAVED_SOUND = "tsr_saved_sound_warning"

    // SWI132 binder TX codes (IVehicleSettingService — DESCRIPTOR_VSM132, two-way flag=0x0)
    // Setters : 0x057=setSLIFWarningState, 0x128=setOverSpeedSoundMode, 0x12a=setSpeedLimitSoundMode
    // Getters : 0x058=getSLIFWarningState, 0x129=getOverSpeedSoundMode, 0x12b=getSpeedLimitSoundMode
    private const val VSM132_TX_SLIF_WARNING    = 0x057
    private const val VSM132_TX_OVERSPEED_SOUND = 0x128
    private const val VSM132_TX_SPEED_LIMIT     = 0x12a
    private const val VSM132_TX_GET_SLIF        = 0x058
    private const val VSM132_TX_GET_OVERSPEED   = 0x129
    private const val VSM132_TX_GET_SPEED_LIMIT = 0x12b

    /** Valeurs du mode ELK (LaneKeepingAsstMode). */
    object ElkMode {
        const val OFF       = 1   // Désactivé
        const val ALERT     = 2   // Alerte (LDW)
        const val ASSIST    = 3   // Aider (LDP)
        const val EMERGENCY = 5   // Maintien d'urgence (ELK)
    }

    /** Valeurs de sensibilité ELK. */
    object ElkSensitivity {
        const val LOW      = 1   // Faible
        const val STANDARD = 2   // Standard
        const val HIGH     = 3   // Élevé
    }

    // AEB — Système anti-collision avant (SWI133)
    // PROP_AEB_SWITCH    : CarPropertyManager, AREA_GLOBAL, 1=OFF / 2=ON
    private const val PROP_AEB_SWITCH    = 0x2140a108  // AAD_FRONT_COLLISION_ASST_SYS (CPM)
    // PROP_AEB_SYS_MODE  : VPM, ID_AAD_FRONT_COLLISION_ASST_SYS, 1=Alerte / 2=Alerte+Freinage
    // PROP_AEB_MODE      : VPM, ID_AAD_AUTO_EME_BREAK,            1=Alerte / 2=Alerte+Freinage
    // Le smali vehiclesettings écrit toujours les deux simultanément via setIntPropertyRecovery
    private const val PROP_AEB_SYS_MODE    = 0x302000a  // ID_AAD_FRONT_COLLISION_ASST_SYS (VPM)
    private const val PROP_AEB_MODE        = 0x302000b  // ID_AAD_AUTO_EME_BREAK (VPM)
    // PROP_AEB_SENSITIVITY : VPM, ForwardCollisionAsstSentItem, 1=Faible / 2=Standard / 3=Élevé
    private const val PROP_AEB_SENSITIVITY = 0x302000e  // ID_AAD_FRONT_COLLISION_ASST_SEN (VPM)

    // TSR — Reconnaissance des panneaux de vitesse (SLIF Warning)
    // SWI133 : VPM toggle 0/1 ; SWI68/SWI165 : VSM setSpeedAsstSlifWarning ; SWI69/SWI131 : VSM setSLIFWarningState (inversé)
    private const val PROP_TSR_MODE = 0x5030049  // ID_AAD_SLIF_WARNING

    // Économie d'énergie (Endurance Mode / Longer Endurance)
    // SWI133 : VPM PROP_ENERGY_SAVING ; SWI69/SWI131 : VSM setEnduranceMode ; SWI68/SWI165 : VSM setLongerEndurance
    private const val PROP_ENERGY_SAVING = 0x5030007  // ID_LONGER_ENDURANCE_MODE

    // SWI68 : VehicleSettingManager class name (loaded via launcher context)
    private const val VSM_CLASS      = "com.saicmotor.sdk.vehiclesettings.manager.VehicleSettingManager"

    // ⚠️ VehicleCONTROLManager, a ne confondre ni avec VehicleSettingManager (sVsm) ni avec
    // VehicleConditionManager (sVcm). C'est le seul a porter get/setEspSwitch sur SWI68/165 :
    // chercher ces methodes sur sVsm echouait en silence, l'ESC ne repondait donc pas.
    private const val VCONTROL_CLASS = "com.saicmotor.sdk.vehiclesettings.manager.VehicleControlManager"
    private const val LAUNCHER68_PKG = "com.saicmotor.hmi.launcher"

    // GeneralManager (ancien SDK) : la luminosité n'y passe plus depuis l'issue #300 (2026-12-03), elle
    // s'écrit directement dans Settings.System comme le fait ce service (voir ScreenBrightness).
    private const val GENERAL_MANAGER_CLASS = "com.saicmotor.sdk.systemsettings.GeneralManager"

    // Volume média — ancien SDK (SWI133/68/165) : SmartSoundManager.getVolume/setVolume/getMaxVolume(type).
    // Même SDK systemsettings/BaseManager que GeneralManager (singleton sInstance + init(Context, listener)).
    private const val SMART_SOUND_MANAGER_CLASS = "com.saicmotor.sdk.systemsettings.SmartSoundManager"
    // Plancher de luminosité. Ancien SDK (SWI133/68/165) : 0, comme le système d'origine —
    // GeneralManager.decreaseBrightnessMin() écrit 0 et l'écran reste allumé ; avec 5 % (natif 12),
    // un écran baissé à la main sous 12 ne pouvait plus être atteint (« luminosité − » sans effet,
    // forum SWI68 du 2026-11-06). A9 : 5 %, comportement du bas de plage jamais vérifié.
    private const val BRIGHTNESS_MIN_PERCENT_OLD_SDK = 0
    private const val BRIGHTNESS_MIN_PERCENT_A9 = 5

    // SWI69/SWI131 : accès via CarAdapterClient → queryClient(0x8) → CarVehicleSettingClient
    // Architecture réelle : CarAdapterClient se connecte à com.saicmotor.caradapter.CarAdapterService,
    // puis queryClient(code) retourne l'IBinder pour chaque service.
    // Code 0x8 = CarVehicleSettingClient (vérifié dans VehicleSettingService.onResult() smali)
    private const val LAUNCHER69_PKG      = "com.saicmotor.launcher"
    private const val CAR_ADAPTER_CLASS   = "com.saicmotor.carapi.CarAdapterClient"
    private const val VSM69_CLIENT_CLASS  = "com.saicmotor.carapi.client.CarVehicleSettingClient"
    private const val VSM_SERVICE_CODE    = 0x8   // queryClient(0x8) → ICarVehicleSettingService
    private const val VEHICLE_SETTING_PKG = "com.saicmotor.vehiclesetting"  // SWI131 : carapi dans VS

    // Katman5 — VehicleConditionManager (IVehicleConditionService via IHubService "vehiclecondition")
    private const val VCM_CLASS          = "com.saicmotor.sdk.vehiclesettings.manager.VehicleConditionManager"

    // Katman5 SWI69/SWI131 — ICarGeneralService via CarAdapterClient (queryClient(0x1))
    private const val CAR_GENERAL_CLIENT_CLASS = "com.saicmotor.carapi.client.CarGeneralClient"
    private const val BIND_CODE_CAR_GENERAL    = 0x1   // ICarAdapterService.queryClient(0x1)

    // Standard AAOS — VehicleProperty.IGNITION_STATE (compatible tous firmwares via CarPropertyManager)
    private const val PROP_IGNITION_STATE = 0x11400409

    // Standard AAOS — VehicleProperty.PERF_VEHICLE_SPEED (float, m/s). Base du verrou
    // d'écriture à 0 km/h (voir VehicleWriteGate).
    private const val PROP_VEHICLE_SPEED = 0x11600207

    /** Valeurs de IGNITION_STATE (VehicleIgnitionState) — propriété AAOS standard. */
    object IgnitionState {
        const val UNDEFINED = 0
        const val LOCK      = 1
        const val OFF       = 2
        const val ACC       = 3
        const val ON        = 4   // Clé détectée + frein appuyé = état READY
        const val START     = 5
    }

    /**
     * Valeurs retournées par IVehicleConditionService.getVehicleIgnition() (Katman5).
     * Source : VehicleConditionConst.smali + CarIgnitionItem.smali (SWI133 launcher).
     */
    object CarIgnitionItem {
        const val OFF       = 0x0   // Voiture éteinte
        const val ACCESSORY = 0x1   // Accessoires uniquement
        const val RUN       = 0x2   // Clé ON / état READY
        const val CRANK     = 0x3   // Démarrage
    }

    /**
     * Limiteur de vitesse (Speed Assist System / SAS) — réglage INDÉPENDANT du mode ACC/TJA.
     * Sur SWI132 il est piloté par setSasMode (et NON par setAccTjaState/SHWA, qui ne l'active pas).
     * Valeurs confirmées dans le smali SWI132 (SasModel / sas_modes) :
     *   0 = Désactivé, 2 = Manuel, 3 = Intelligent  (1 = avert. vitesse, modèles TW uniquement)
     */
    object SasMode {
        const val OFF         = 0
        const val MANUEL      = 2
        const val INTELLIGENT = 3
    }

    /** Valeurs de mode ADAS pour firmware SWI68/SWI132 (CarAccTja constants). */
    object Swi68Mode {
        const val OFF  = 0x4   // Désactiver
        const val SHWA = 0x3   // Speed Limit Mode (Limiteur) — SWI132 uniquement
        const val ACC  = 0x1   // ACC
        const val TJA  = 0x2   // TJA (Traffic Jam Assist) = ICA dans l'UI SWI132
    }

    /** Valeurs du mode AEB (communes SWI133 + SWI68). */
    object AebMode {
        const val ALARM       = 1   // Alerte seule (FCW)
        const val ALARM_BRAKE = 2   // Alerte + Freinage automatique d'urgence
    }

    /** Valeurs de sensibilité AEB — SWI133 uniquement (PROP_AEB_SENSITIVITY = 0x302000e). */
    object AebSensitivity {
        const val LOW      = 1   // Faible
        const val STANDARD = 2   // Standard
        const val HIGH     = 3   // Élevé
    }

    @Volatile private var sAppContext: Context? = null
    @Volatile private var sCar: Any? = null
    @Volatile private var sCarPropertyManager: Any? = null
    @Volatile private var sCarHvacManager: Any? = null
    @Volatile private var sVehicleBinder: IBinder? = null
    @Volatile private var sVpm: Any? = null          // VehiclePropertyManager instance (SWI133, Katman4)
    @Volatile private var sVpmService: Any? = null   // mIVehiclePropertyService field value (SWI133)
    @Volatile private var sVsm: Any? = null          // VehicleSettingManager instance (SWI68, Katman4)
    @Volatile private var sVsmService: Any? = null   // mVehicleSettingService field value (SWI68)
    @Volatile private var sVcontrol: Any? = null     // VehicleControlManager (ESC, SWI68/165)
    @Volatile private var sVsm133: Any? = null       // VehicleSettingManager instance (SWI133, pour ELK)
    @Volatile private var sGeneral: Any? = null      // GeneralManager instance (SWI133/68/165, luminosité)
    @Volatile private var sSmartSound: Any? = null   // SmartSoundManager instance (SWI133/68/165, loudness)
    @Volatile private var sCarGeneral: Any? = null   // CarGeneralClient instance (A9 SWI132/131/69, luminosité)
    @Volatile private var sInitialized = false
    @Volatile private var sCarBindAttempted = false
    @Volatile var logEnabled = true

    // ── Katman5 — IGNITION_STATE via CarPropertyManager (standard AAOS) ──────
    @Volatile private var sIgnitionCallbackProxy: Any? = null
    @Volatile private var sIgnitionCallbackRegistered = false
    private val ignitionCallbacks = java.util.concurrent.CopyOnWriteArrayList<(Int) -> Unit>()

    // ── Katman5 — VehicleConditionManager / ICarGeneralService ───────────────
    @Volatile private var sVcm: Any? = null
    @Volatile private var sVcmListener: Any? = null
    @Volatile private var sVcmCallbackRegistered = false
    private data class IgnitionEvent(val state: Int, val elapsedMs: Long)
    @Volatile private var lastVcmIgnition: IgnitionEvent? = null
    private val vehicleConditionCallbacks = java.util.concurrent.CopyOnWriteArrayList<(Int) -> Unit>()

    /** Listeners notifiés dès que Katman1 (CPM + HVAC) est opérationnel. */
    private val katman1ReadyListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    /** Listeners notifiés dès que Katman4 (mIVehiclePropertyService) est opérationnel. */
    private val katman4ReadyListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    /**
     * Exécute [action] dès que CarPropertyManager et CarHvacManager sont disponibles.
     * Si déjà prêt, exécution immédiate. Sinon, mis en file et déclenché à la connexion.
     */
    fun whenKatman1Ready(action: () -> Unit) {
        if (sCarPropertyManager != null && sCarHvacManager != null) {
            action()
        } else {
            katman1ReadyListeners.add(action)
        }
    }

    /**
     * Exécute [action] dès que le service ADAS (Katman4) est disponible.
     * SWI133 → mIVehiclePropertyService ; SWI68/SWI69/SWI131 → mVehicleSettingService
     */
    fun whenKatman4Ready(action: () -> Unit) {
        val ready = if (FirmwareInfo.isVsmBased()) sVsmService != null else sVpmService != null
        if (ready) action() else katman4ReadyListeners.add(action)
    }

    internal suspend fun awaitKatman4Ready() {
        val ready = CompletableDeferred<Unit>()
        val notifyReady: () -> Unit = { ready.complete(Unit) }
        katman4ReadyListeners.add(notifyReady)
        try {
            if (isKatman4Ready()) ready.complete(Unit)
            ready.await()
        } finally {
            katman4ReadyListeners.remove(notifyReady)
        }
    }

    /** Enregistre un callback invoqué à chaque changement d'état d'allumage (CarIgnitionItem). */
    fun registerVehicleConditionListener(callback: (Int) -> Unit) {
        vehicleConditionCallbacks.add(callback)
    }

    fun unregisterVehicleConditionListener(callback: (Int) -> Unit) {
        vehicleConditionCallbacks.remove(callback)
    }

    /**
     * État d'allumage courant ([CarIgnitionItem]).
     *
     * ⚠️ D'abord Katman5 (VehicleConditionManager), puis CarPropertyManager. Sur SWI133, la
     * propriété CPM 0x11400409 rend **0** (non supportée — indiscernable d'OFF) même voiture en
     * route, alors que Katman5 signale bien IGNITION_RUN : journaux du 2026-11-08/09, « allumage=0 »
     * en permanence. La garde d'allumage de [setEsc] refusait donc TOUTE commande ESC.
     * Retourne -1 si rien n'est lisible.
     */
    fun getCurrentIgnitionState(): Int {
        sVcm?.let { vcm ->
            val direct = runCatching { vcm.javaClass.getMethod("getVehicleIgnition").invoke(vcm) as? Int }.getOrNull()
            if (direct != null && direct >= 0) return direct
        }
        lastVcmIgnition?.state?.takeIf { it >= 0 }?.let { return it }
        val v0 = getIntPropertyCPM(PROP_IGNITION_STATE, 0)
        if (v0 > 0) return v0
        val v1 = getIntPropertyCPM(PROP_IGNITION_STATE, AREA_GLOBAL)
        if (v1 > 0) return v1
        // Sans Katman5 (A9) et avec une propriété CPM muette : une voiture CONNUE en READY est
        // forcément contact mis — 0 serait alors « non supportée », pas « éteinte ».
        if (ReadyWatcher.ready == true) return CarIgnitionItem.RUN
        return v1
    }

    /**
     * Vitesse véhicule en km/h, ou null si elle ne peut pas être lue (CPM non prêt,
     * propriété non supportée, exception). [VehicleWriteGate] traite null comme un refus.
     */
    fun getVehicleSpeedKmh(): Float? {
        val raw = getFloatPropertyCPM(PROP_VEHICLE_SPEED, AREA_GLOBAL)
            ?: getFloatPropertyCPM(PROP_VEHICLE_SPEED, 0)
            ?: return null
        // ⚠️ La spec AOSP dit m/s, mais le VHAL SAIC renvoie DÉJÀ des km/h. Confirmé par
        // deux voies : (1) mesures terrain (refus à 30 km/h réels avec un seuil à 50, la
        // bascule tombait à ~14 = 50/3,6) ; (2) code OEM — CustomKeyHandler compare
        // getCarSpeed() à 15.0f pour couper la caméra 360, seuil qui n'a de sens qu'en km/h.
        // Un ancien `* 3.6f` triplait donc la vitesse et bloquait bien trop tôt.
        // La valeur est signée (négative en marche arrière) : c'est la vitesse absolue qui
        // compte pour savoir si le véhicule bouge.
        return kotlin.math.abs(raw)
    }

    /** Contexte applicatif, pour les messages utilisateur du verrou d'écriture. */
    internal fun appContext(): Context? = sAppContext

    /** CarPropertyManager de la connexion Car principale, null tant qu'elle n'est pas prête (vitres). */
    internal fun carPropertyManager(): Any? = sCarPropertyManager

    /** Objet `Car` lié, pour obtenir un gestionnaire SAIC par son nom ([EnergyProbe]). */
    internal fun car(): Any? = sCar

    /** Propriété entière en zone globale par le CarPropertyManager, -1 si illisible (Mes automatisations). */
    internal fun readIntGlobal(propId: Int): Int = getIntPropertyCPM(propId, AREA_GLOBAL)

    /** Lecture VPM brute (SWI133), -1 si indisponible — pour [LightProbe]. */
    internal fun vpmIntForProbe(propId: Int): Int = getIntPropertyVpm(propId)

    /** GeneralManager de l'ancien SDK (luminosité, jour/nuit), null ailleurs — pour [LightProbe]. */
    internal fun generalManager(): Any? = sGeneral

    // -------------------------------------------------------------------------
    // Init
    // -------------------------------------------------------------------------

    fun init(context: Context) {
        if (sInitialized) return
        sInitialized = true
        sAppContext = context.applicationContext
        AppLogger.i(TAG, "=== MG4Hardware.init() === uid=${android.os.Process.myUid()} sdk=${android.os.Build.VERSION.SDK_INT} device=${android.os.Build.DEVICE}")
        bindCarService(context)
        sVehicleBinder = getBinderService("vehiclesetting")
        when {
            FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI68  -> initKatman4Swi68(context)
            FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI165 -> initKatman4Swi68(context)  // même SDK que SWI68
            FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132 -> initKatman4Swi69(context)  // CarVehicleSettingClient, même path que SWI69
            FirmwareInfo.isNewGenVsm()                              -> initKatman4Swi69(context)   // SWI69 + SWI131
            else                                                    -> initKatman4(context)
        }
        // Katman5 — détection IGNITION_STATE push (VehicleConditionManager ou ICarGeneralService)
        // SWI132 utilise ICarGeneralService (même path que SWI69/SWI131) — VehicleConditionManager absent de son smali
        if (FirmwareInfo.isNewGenVsm() || FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132)
            initKatman5Swi69(context)
        else
            initKatman5(context)
        // Température (sonde Diagnostic) — bind async du service clim SAIC ; no-op si absent.
        initAirCondition(context)
        if (sVehicleBinder != null)
            AppLogger.i(TAG, "  ✓ Katman2: vehiclesetting binder OK")
        else
            AppLogger.w(TAG, "  ✗ Katman2: vehiclesetting null (SELinux — expected)")

        // Démarrage auto du watcher porte au boot si la feature est activée (tous firmwares).
        startDoorWatcherIfEnabled()
        // Connexion Car établie même si la feature est OFF → la sonde Diagnostic peut lire les portes.
        if (hasDoorDetection()) connectCarProperty()

        AppLogger.i(TAG, "========================================")
    }

    // -------------------------------------------------------------------------
    // Katman1 — android.car.Car (async, mirrors original bindCarService exactly)
    // -------------------------------------------------------------------------

    @SuppressLint("PrivateApi")   // android.car.Car : API cachée d'Android, lue par réflexion : l'app tourne en uid système (voulu).
    private fun bindCarService(context: Context) {
        if (sCarBindAttempted) return
        sCarBindAttempted = true
        val carClass: Class<*>
        try {
            carClass = Class.forName("android.car.Car")
            AppLogger.i(TAG, "  Katman1: android.car.Car class found ✓")
        } catch (e: ClassNotFoundException) {
            AppLogger.w(TAG, "  Katman1: android.car.Car not found — not Automotive?")
            return
        } catch (e: Exception) {
            AppLogger.e(TAG, "  Katman1: forName error: ${e.message}")
            return
        }

        var car: Any? = null

        // Attempt 1: createCar(Context)
        try {
            car = carClass.getMethod("createCar", Context::class.java).invoke(null, context)
            if (car != null) AppLogger.i(TAG, "  Katman1: createCar(Context) → success")
        } catch (_: Exception) {}

        // Attempt 2: createCar(Context, Handler)
        if (car == null) {
            try {
                car = carClass.getMethod("createCar", Context::class.java, Handler::class.java)
                    .invoke(null, context, null)
                if (car != null) AppLogger.i(TAG, "  Katman1: createCar(Context, Handler) → success")
            } catch (_: Exception) {}
        }

        // Attempt 3: createCar(Context, ServiceConnection) — async, callback fires when connected
        var scMethodFound: java.lang.reflect.Method? = null
        try {
            scMethodFound = carClass.getMethod("createCar", Context::class.java, ServiceConnection::class.java)
            AppLogger.i(TAG, "  Katman1: createCar(Context, ServiceConnection) method found")
        } catch (_: Exception) {}

        if (car == null && scMethodFound != null) {
            try {
                val sc = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                        AppLogger.i(TAG, "  Katman1: ServiceConnection.onServiceConnected")
                        tryGetManagersFromCar(carClass)
                    }
                    override fun onServiceDisconnected(name: ComponentName?) {
                        AppLogger.w(TAG, "  Katman1: Car service disconnected")
                        sCarPropertyManager = null
                        sCarHvacManager = null
                    }
                }
                car = scMethodFound.invoke(null, context, sc)
                if (car != null) AppLogger.i(TAG, "  Katman1: createCar(Context, SC) → callback pending")
            } catch (e: Exception) {
                AppLogger.w(TAG, "  Katman1: createCar(Context, SC) error: ${e.message}")
            }
        }

        if (car == null) {
            AppLogger.e(TAG, "  Katman1: all createCar methods failed")
            return
        }

        sCar = car

        // Call car.connect() if available (required on older builds)
        try {
            carClass.getMethod("connect").invoke(car)
            AppLogger.i(TAG, "  Katman1: car.connect() called")
        } catch (_: NoSuchMethodException) {
            // connect() not present on all builds, ignore
        } catch (e: Exception) {
            AppLogger.w(TAG, "  Katman1: car.connect() error: ${e.message}")
        }

        // Try sync managers immediately
        tryGetManagersFromCar(carClass)

        // Schedule retries — délais étendus pour couvrir le boot lent du Car service SAIC
        val h = Handler(Looper.getMainLooper())
        h.postDelayed({ tryGetManagersFromCar(carClass) }, 2_000)
        h.postDelayed({ tryGetManagersFromCar(carClass) }, 5_000)
        h.postDelayed({ tryGetManagersFromCar(carClass) }, 10_000)
        h.postDelayed({ tryGetManagersFromCar(carClass) }, 20_000)
        h.postDelayed({ tryGetManagersFromCar(carClass) }, 40_000)
        h.postDelayed({ tryGetManagersFromCar(carClass) }, 60_000)
    }

    private fun tryGetManagersFromCar(carClass: Class<*>) {
        val car = sCar ?: return
        if (sCarPropertyManager != null && sCarHvacManager != null) return // already done
        try {
            val connected = try {
                (carClass.getMethod("isConnected").invoke(car) as? Boolean) ?: true
            } catch (_: Exception) { true }

            AppLogger.i(TAG, "  Katman1: isConnected() → $connected")
            if (!connected) {
                AppLogger.w(TAG, "  Katman1: car not yet connected")
                return
            }

            val getCarManager = carClass.getMethod("getCarManager", String::class.java)

            if (sCarPropertyManager == null) {
                try {
                    val svc = carClass.getField("PROPERTY_SERVICE").get(null) as String
                    sCarPropertyManager = getCarManager.invoke(car, svc)
                    AppLogger.i(TAG, "  Katman1: CarPropertyManager READY ✓")
                } catch (e: Exception) {
                    AppLogger.w(TAG, "  Katman1: CarPropertyManager unavailable: ${e.message}")
                }
            }

            if (sCarHvacManager == null) {
                try {
                    val svc = carClass.getField("HVAC_SERVICE").get(null) as String
                    sCarHvacManager = getCarManager.invoke(car, svc)
                    AppLogger.i(TAG, "  Katman1: CarHvacManager READY ✓")
                } catch (e: Exception) {
                    AppLogger.w(TAG, "  Katman1: CarHvacManager unavailable: ${e.message}")
                }
            }

            // Notifier les abonnés whenKatman1Ready dès que les deux managers sont prêts
            if (sCarPropertyManager != null && sCarHvacManager != null && katman1ReadyListeners.isNotEmpty()) {
                val toNotify = katman1ReadyListeners.toList()
                katman1ReadyListeners.clear()
                Handler(Looper.getMainLooper()).post { toNotify.forEach { it() } }
            }

            // Tentative d'enregistrement du callback IGNITION_STATE (best-effort)
            if (sCarPropertyManager != null) registerIgnitionPropertyCallback()
        } catch (e: Exception) {
            AppLogger.e(TAG, "  Katman1: tryGetManagersFromCar error: ${e.message}")
        }
    }

    // -------------------------------------------------------------------------
    // Katman2 — ServiceManager raw binder
    // -------------------------------------------------------------------------

    private fun getBinderService(serviceName: String): IBinder? {
        return try {
            @SuppressLint("PrivateApi")   // API cachée d'Android, lue par réflexion : l'app tourne en uid système (voulu).
            val sm = Class.forName("android.os.ServiceManager")
            val method = sm.getMethod("getService", String::class.java)
            (method.invoke(null, serviceName) as? IBinder).also {
                AppLogger.d(TAG, "getService($serviceName) → $it")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "getService($serviceName) error: ${e.message}")
            null
        }
    }

    // -------------------------------------------------------------------------
    // Katman4 — VehiclePropertyManager via saicmotor.hmi.launcher context
    // -------------------------------------------------------------------------

    private fun initKatman4(context: Context) {
        if (sVpm != null) return
        val launcherCtx: Context
        val vpmClass: Class<*>
        try {
            launcherCtx = context.createPackageContext(
                LAUNCHER68_PKG,
                android.content.Context.CONTEXT_INCLUDE_CODE or android.content.Context.CONTEXT_IGNORE_SECURITY
            )
            vpmClass = launcherCtx.classLoader
                .loadClass("com.saicmotor.sdk.vehiclesettings.manager.VehiclePropertyManager")
        } catch (e: Exception) {
            // Firmware non reconnu sans VehiclePropertyManager mais avec le VehicleSettingManager
            // du SWI68 (fork sensoyg, DBI68 turc) : c'est un SWI68, on prend son chemin au lieu de
            // réessayer pour rien toutes les 5 s. Jamais sur un SWI133 reconnu : un échec passager
            // au démarrage ne doit pas le faire basculer sur les commandes d'un autre firmware.
            if (FirmwareInfo.getGeneration() == FirmwareInfo.Gen.UNKNOWN && e is ClassNotFoundException) {
                val vsmPresent = runCatching {
                    context.createPackageContext(
                        LAUNCHER68_PKG,
                        android.content.Context.CONTEXT_INCLUDE_CODE or android.content.Context.CONTEXT_IGNORE_SECURITY
                    ).classLoader.loadClass(VSM_CLASS)
                }.isSuccess
                if (vsmPresent) {
                    AppLogger.w(TAG, "  Katman4: VehiclePropertyManager absent, $VSM_CLASS présent — firmware inconnu " +
                        "traité comme un SWI68 (initKatman4Swi68)")
                    initKatman4Swi68(context)
                    return
                }
            }
            AppLogger.w(TAG, "  Katman4: package/class error: ${e.message} — will retry")
            Handler(Looper.getMainLooper()).postDelayed({ initKatman4(context.applicationContext) }, 5_000)
            return
        }

        var vpm: Any? = null

        // ---- Constructeurs (priorité) ----
        // 1) ctor(launcherCtx) — most likely for a class bundled in the launcher APK
        if (vpm == null) vpm = tryInvoke("ctor(launcherCtx)") {
            vpmClass.getConstructor(Context::class.java).newInstance(launcherCtx)
        }
        // 2) ctor(appCtx)
        if (vpm == null) vpm = tryInvoke("ctor(appCtx)") {
            vpmClass.getConstructor(Context::class.java).newInstance(context)
        }
        // 3) ctor() no-arg
        if (vpm == null) vpm = tryInvoke("ctor()") {
            @Suppress("DEPRECATION") vpmClass.newInstance()
        }

        // ---- Méthodes statiques de factory ----
        if (vpm == null) vpm = tryInvoke("getInstance(launcherCtx)") {
            vpmClass.getMethod("getInstance", Context::class.java).invoke(null, launcherCtx)
        }
        if (vpm == null) vpm = tryInvoke("getInstance(appCtx)") {
            vpmClass.getMethod("getInstance", Context::class.java).invoke(null, context)
        }
        if (vpm == null) vpm = tryInvoke("getInstance()") {
            vpmClass.getMethod("getInstance").invoke(null)
        }

        if (vpm == null) {
            AppLogger.w(TAG, "  Katman4: toutes les tentatives ont échoué — will retry")
            Handler(Looper.getMainLooper()).postDelayed({ initKatman4(context.applicationContext) }, 10_000)
            return
        }

        sVpm = vpm

        // 1) bindService() — connecte au service véhicule (async)
        tryInvoke("vpm.bindService()") { vpm!!.javaClass.getMethod("bindService").invoke(vpm) }

        // 2) init(Context, IVehicleServiceListener) via dynamic proxy — reçoit onServiceConnected
        initWithServiceListener(vpm!!, context)

        // 3) VehicleSettingManager pour SWI133 (ELK) — même singleton que SWI68
        tryInitVsm133(launcherCtx, context)

        // 3b) GeneralManager pour SWI133 (luminosité écran)
        tryInitVehicleControlManager(launcherCtx, context)   // ESC sur SWI68/165
        tryInitGeneralManager(launcherCtx, context)

        // 3c) SmartSoundManager pour SWI133 (loudness audio)
        tryInitSmartSoundManager(launcherCtx, context)

        // 4) Retries pour récupérer mIVehiclePropertyService et VSM133 une fois le service connecté
        val h = Handler(Looper.getMainLooper())
        listOf(2_000L, 5_000L, 10_000L, 15_000L, 20_000L, 30_000L, 45_000L, 60_000L).forEach { delay ->
            h.postDelayed({
                if (sVpmService == null) tryGetVpmService(sVpm ?: return@postDelayed)
                if (sVsm133 == null) tryInitVsm133(launcherCtx, context)
                if (sVcontrol == null) tryInitVehicleControlManager(launcherCtx, context)
                if (sGeneral == null) tryInitGeneralManager(launcherCtx, context)
                if (sSmartSound == null) tryInitSmartSoundManager(launcherCtx, context)
                if (doorVolumeEnabled() && sCarPropMgr == null) startDoorVolumeWatcher()
            }, delay)
        }

        tryGetVpmService(vpm!!)
        AppLogger.i(TAG, "  Katman4: VPM prêt — mIVehiclePropertyService=${if (sVpmService != null) "OK ✓" else "null (en attente)"}")
    }

    private fun initWithServiceListener(vpm: Any, context: Context) {
        val vpmClass = vpm.javaClass

        // Log all methods for diagnostics
        val methodSummary = vpmClass.methods.joinToString(", ") { m ->
            "${m.name}(${m.parameterTypes.joinToString(",") { it.simpleName }})"
        }
        AppLogger.d(TAG, "  Katman4: VPM methods = $methodSummary")

        // Strategy 1: Inspect the actual init() signature to get the real listener type
        val initMethod2 = vpmClass.methods.firstOrNull { m ->
            m.name == "init" && m.parameterCount == 2 &&
            Context::class.java.isAssignableFrom(m.parameterTypes[0])
        }

        if (initMethod2 != null) {
            val listenerType = initMethod2.parameterTypes[1]
            AppLogger.i(TAG, "  Katman4: init() trouvé, listener type = ${listenerType.name}")

            // Try dynamic proxy with the actual listener interface type
            if (listenerType.isInterface) {
                try {
                    val proxy = java.lang.reflect.Proxy.newProxyInstance(
                        listenerType.classLoader, arrayOf(listenerType)
                    ) { _, method, _ ->
                        when (method.name) {
                            "onServiceConnected" -> {
                                AppLogger.i(TAG, "  Katman4: onServiceConnected ✓")
                                tryGetVpmService(vpm)
                            }
                            "onServiceDisconnected" -> {
                                AppLogger.w(TAG, "  Katman4: onServiceDisconnected")
                                sVpmService = null
                            }
                            else -> {}
                        }
                        null
                    }
                    initMethod2.invoke(vpm, context, proxy)
                    AppLogger.i(TAG, "  Katman4: init(Context, proxy) ✓")
                    return
                } catch (e: Exception) {
                    AppLogger.d(TAG, "  Katman4: init(Context, proxy) failed: ${e.message}")
                }
            }

            // Fallback: try init(Context, null) — works if listener is nullable
            try {
                initMethod2.invoke(vpm, context, null)
                AppLogger.i(TAG, "  Katman4: init(Context, null) ✓")
                return
            } catch (e: Exception) {
                AppLogger.d(TAG, "  Katman4: init(Context, null) failed: ${e.message}")
            }
        }

        // Strategy 2: init(Context) single-param
        try {
            vpmClass.getMethod("init", Context::class.java).invoke(vpm, context)
            AppLogger.i(TAG, "  Katman4: init(Context) ✓")
            return
        } catch (_: NoSuchMethodException) {
        } catch (e: Exception) {
            AppLogger.d(TAG, "  Katman4: init(Context) failed: ${e.message}")
        }

        // Strategy 3: init() no-arg
        try {
            vpmClass.getMethod("init").invoke(vpm)
            AppLogger.i(TAG, "  Katman4: init() ✓")
            return
        } catch (_: NoSuchMethodException) {
        } catch (e: Exception) {
            AppLogger.d(TAG, "  Katman4: init() failed: ${e.message}")
        }

        AppLogger.w(TAG, "  Katman4: aucun init() fonctionnel — mIVehiclePropertyService restera null")
    }

    /** Exécute [block], retourne le résultat ou null, log le résultat/erreur. */
    private fun tryInvoke(label: String, block: () -> Any?): Any? = try {
        val r = block()
        AppLogger.i(TAG, "  Katman4: $label → ${if (r != null) "OK ($r)" else "null"}")
        r
    } catch (e: Exception) {
        AppLogger.d(TAG, "  Katman4: $label → ${e.javaClass.simpleName}: ${e.message}")
        null
    }

    private fun tryGetVpmService(vpm: Any) {
        if (sVpmService != null) return
        for (cls in generateSequence<Class<*>>(vpm.javaClass) { it.superclass }) {
            try {
                val f = cls.getDeclaredField("mIVehiclePropertyService")
                f.isAccessible = true
                val svc = f.get(vpm)
                if (svc != null) {
                    sVpmService = svc
                    AppLogger.i(TAG, "  Katman4: mIVehiclePropertyService READY ✓")
                    // Notify any pending Katman4 listeners
                    val toNotify = katman4ReadyListeners.toList()
                    katman4ReadyListeners.clear()
                    Handler(Looper.getMainLooper()).post { toNotify.forEach { it() } }
                }
                return
            } catch (_: NoSuchFieldException) { continue } catch (_: Exception) { return }
        }
    }

    // -------------------------------------------------------------------------
    // -------------------------------------------------------------------------
    // SWI133 — VehicleSettingManager (ELK : getLaneKeepingAsstMode / setLaneKeepingAsstMode)
    // Même singleton que SWI68 mais initialisé dans le chemin SWI133.
    // -------------------------------------------------------------------------

    private fun tryInitVsm133(launcherCtx: Context, appCtx: Context) {
        if (sVsm133 != null) return
        try {
            val vsmClass = launcherCtx.classLoader.loadClass(VSM_CLASS)

            // Tentative 1 : lire le singleton déjà initialisé par le launcher
            val f = vsmClass.getDeclaredField("sVehicleSettingManager")
            f.isAccessible = true
            val singleton = f.get(null)
            if (singleton != null) {
                sVsm133 = singleton
                AppLogger.i(TAG, "  SWI133: VehicleSettingManager singleton ✓")
                return
            }

            // Tentative 2 : appeler init() nous-mêmes (comme SWI68)
            val initMethod = vsmClass.methods.firstOrNull { m ->
                m.name == "init" && m.parameterCount == 2 &&
                Context::class.java.isAssignableFrom(m.parameterTypes[0])
            } ?: run {
                AppLogger.w(TAG, "  SWI133: VSM init() non trouvé, singleton sera null")
                return
            }
            val listenerType = initMethod.parameterTypes[1]
            val listener = if (listenerType.isInterface) {
                java.lang.reflect.Proxy.newProxyInstance(listenerType.classLoader, arrayOf(listenerType)) { _, method, _ ->
                    if (method.name == "onServiceConnected") {
                        AppLogger.i(TAG, "  SWI133: VSM onServiceConnected ✓")
                        try {
                            val f2 = vsmClass.getDeclaredField("sVehicleSettingManager")
                            f2.isAccessible = true
                            sVsm133 = f2.get(null)
                            AppLogger.i(TAG, "  SWI133: sVsm133 = ${if (sVsm133 != null) "OK ✓" else "null"}")
                        } catch (_: Exception) {}
                    }
                    null
                }
            } else null
            initMethod.invoke(null, appCtx, listener)
            AppLogger.i(TAG, "  SWI133: VehicleSettingManager.init() called")
        } catch (e: Exception) {
            AppLogger.d(TAG, "  SWI133: tryInitVsm133 exc: ${e.message}")
        }
    }

    // -------------------------------------------------------------------------
    // Luminosité écran — GeneralManager (ancien SDK SWI133/68/165)
    // GeneralManager.init(Context, ISettingsServiceListener) — singleton sInstance.
    // Même pattern que tryInitVsm133 ; chargé depuis le launcher com.saicmotor.hmi.launcher.
    // -------------------------------------------------------------------------

    /**
     * VehicleControlManager — porte l'ESC sur SWI68/165 (get/setEspSwitch).
     *
     * Même schéma que [tryInitGeneralManager] : singleton statique, sinon init(Context, listener).
     * On DOIT appeler init() nous-mêmes : la classe vient du classloader du launcher, mais les
     * statiques vivent par processus, donc le singleton déjà construit côté launcher ne nous est
     * pas visible.
     */
    private fun tryInitVehicleControlManager(launcherCtx: Context, appCtx: Context) {
        if (sVcontrol != null) return
        try {
            val cls = launcherCtx.classLoader.loadClass(VCONTROL_CLASS)
            val f = cls.getDeclaredField("sVehicleControlManager")
            f.isAccessible = true
            f.get(null)?.let {
                sVcontrol = it
                AppLogger.i(TAG, "  VehicleControlManager singleton ✓")
                return
            }
            val initMethod = cls.methods.firstOrNull { m ->
                m.name == "init" && m.parameterCount == 2 &&
                Context::class.java.isAssignableFrom(m.parameterTypes[0])
            } ?: run {
                AppLogger.w(TAG, "  VehicleControlManager init() non trouvé")
                return
            }
            val listenerType = initMethod.parameterTypes[1]
            val listener = if (listenerType.isInterface) {
                java.lang.reflect.Proxy.newProxyInstance(
                    listenerType.classLoader, arrayOf(listenerType)
                ) { _, method, _ ->
                    if (method.name == "onServiceConnected") {
                        try {
                            f.get(null)?.let { sVcontrol = it }
                            AppLogger.i(TAG, "  VehicleControlManager onServiceConnected — " +
                                "sVcontrol=${if (sVcontrol != null) "OK ✓" else "null"}")
                        } catch (_: Exception) {}
                    }
                    null
                }
            } else null
            initMethod.invoke(null, appCtx, listener)
            f.get(null)?.let { sVcontrol = it }
            AppLogger.i(TAG, "  VehicleControlManager.init() appelé — " +
                "sVcontrol=${if (sVcontrol != null) "OK ✓" else "null"}")
        } catch (e: Exception) {
            AppLogger.d(TAG, "  tryInitVehicleControlManager exc: ${e.message}")
        }
    }

    /** Lecture sur VehicleControlManager. null si indisponible. */
    private fun callVcontrol(methodName: String, vararg args: Any?): Any? {
        val m = sVcontrol ?: return null
        return try {
            val types = args.map { if (it is Int) Int::class.javaPrimitiveType!! else it!!.javaClass }.toTypedArray()
            m.javaClass.getMethod(methodName, *types).invoke(m, *args)
        } catch (e: Exception) {
            AppLogger.w(TAG, "  VCTRL: $methodName() exc: ${e.message}")
            null
        }
    }

    /** Écriture sur VehicleControlManager — soumise au verrou de vitesse comme toute écriture. */
    private fun callVcontrolVoid(methodName: String, vararg args: Any?): Boolean {
        if (!VehicleWriteGate.allow("VCTRL $methodName")) return false
        val m = sVcontrol ?: run {
            AppLogger.w(TAG, "  VCTRL: $methodName() — manager non lié")
            return false
        }
        return try {
            val types = args.map { if (it is Int) Int::class.javaPrimitiveType!! else it!!.javaClass }.toTypedArray()
            m.javaClass.getMethod(methodName, *types).invoke(m, *args)
            true
        } catch (e: Exception) {
            AppLogger.w(TAG, "  VCTRL: $methodName() exc: ${e.message}")
            false
        }
    }

    private fun tryInitGeneralManager(launcherCtx: Context, appCtx: Context) {
        if (sGeneral != null) return
        try {
            val cls = launcherCtx.classLoader.loadClass(GENERAL_MANAGER_CLASS)

            // Tentative 1 : singleton déjà initialisé
            val f = cls.getDeclaredField("sInstance")
            f.isAccessible = true
            f.get(null)?.let {
                sGeneral = it
                AppLogger.i(TAG, "  GeneralManager singleton ✓")
                return
            }

            // Tentative 2 : init(Context, ISettingsServiceListener) — proxy dynamique
            val initMethod = cls.methods.firstOrNull { m ->
                m.name == "init" && m.parameterCount == 2 &&
                Context::class.java.isAssignableFrom(m.parameterTypes[0])
            } ?: run {
                AppLogger.w(TAG, "  GeneralManager init() non trouvé")
                return
            }
            val listenerType = initMethod.parameterTypes[1]
            val listener = if (listenerType.isInterface) {
                java.lang.reflect.Proxy.newProxyInstance(listenerType.classLoader, arrayOf(listenerType)) { _, method, _ ->
                    if (method.name == "onServiceConnected") {
                        try {
                            f.get(null)?.let { sGeneral = it }
                            AppLogger.i(TAG, "  GeneralManager onServiceConnected — sGeneral=${if (sGeneral != null) "OK ✓" else "null"}")
                        } catch (_: Exception) {}
                    }
                    null
                }
            } else null
            initMethod.invoke(null, appCtx, listener)
            // init() crée sInstance immédiatement (service connecté de façon asynchrone ensuite)
            f.get(null)?.let { sGeneral = it }
            AppLogger.i(TAG, "  GeneralManager.init() called — sGeneral=${if (sGeneral != null) "OK ✓" else "null"}")
        } catch (e: Exception) {
            AppLogger.d(TAG, "  tryInitGeneralManager exc: ${e.message}")
        }
    }

    // -------------------------------------------------------------------------
    // Loudness — SmartSoundManager (ancien SDK SWI133/68/165)
    // Même SDK/pattern que GeneralManager : singleton sInstance + init(Context, ISettingsServiceListener).
    // -------------------------------------------------------------------------

    /**
     * Autres emplacements possibles du SmartSoundManager, essayés après le nôtre (fork sensoyg,
     * firmware turc DBI68 : la classe n'y était pas là où on la cherchait). Le premier qui existe
     * et s'initialise est gardé.
     */
    private val SMART_SOUND_CLASSES = listOf(
        SMART_SOUND_MANAGER_CLASS,
        "com.saicmotor.sdk.systemsettings.manager.SmartSoundManager",
        "com.saicmotor.sdk.vehiclesettings.manager.SmartSoundManager",
        "com.saicmotor.sdk.vehiclesettings.SmartSoundManager",
        "com.saicmotor.sdk.sound.SmartSoundManager",
        "com.saicmotor.sdk.sound.manager.SmartSoundManager",
    )

    private fun tryInitSmartSoundManager(launcherCtx: Context, appCtx: Context) {
        for (nom in SMART_SOUND_CLASSES) {
            if (sSmartSound != null) return
            val cls = try { launcherCtx.classLoader.loadClass(nom) } catch (_: ClassNotFoundException) { continue }
            if (nom != SMART_SOUND_MANAGER_CLASS) AppLogger.i(TAG, "  SmartSoundManager trouvé ailleurs : $nom")
            tryInitSmartSoundClass(cls, appCtx)
        }
    }

    private fun tryInitSmartSoundClass(cls: Class<*>, appCtx: Context) {
        try {
            // Tentative 1 : singleton déjà initialisé (sInstance, ou le champ statique du même type)
            val f = runCatching { cls.getDeclaredField("sInstance") }.getOrNull()
                ?: cls.declaredFields.firstOrNull { java.lang.reflect.Modifier.isStatic(it.modifiers) && cls.isAssignableFrom(it.type) }
                ?: throw NoSuchFieldException("sInstance")
            f.isAccessible = true
            f.get(null)?.let {
                sSmartSound = it
                AppLogger.i(TAG, "  SmartSoundManager singleton ✓")
                return
            }

            // Tentative 2 : init(Context, ISettingsServiceListener) — proxy dynamique
            val initMethod = cls.methods.firstOrNull { m ->
                m.name == "init" && m.parameterCount == 2 &&
                Context::class.java.isAssignableFrom(m.parameterTypes[0])
            } ?: run {
                AppLogger.w(TAG, "  SmartSoundManager init() non trouvé")
                return
            }
            val listenerType = initMethod.parameterTypes[1]
            val listener = if (listenerType.isInterface) {
                java.lang.reflect.Proxy.newProxyInstance(listenerType.classLoader, arrayOf(listenerType)) { _, method, _ ->
                    if (method.name == "onServiceConnected") {
                        try {
                            f.get(null)?.let { sSmartSound = it }
                            AppLogger.i(TAG, "  SmartSoundManager onServiceConnected — sSmartSound=${if (sSmartSound != null) "OK ✓" else "null"}")
                        } catch (_: Exception) {}
                    }
                    null
                }
            } else null
            initMethod.invoke(null, appCtx, listener)
            f.get(null)?.let { sSmartSound = it }
            AppLogger.i(TAG, "  SmartSoundManager.init() called — sSmartSound=${if (sSmartSound != null) "OK ✓" else "null"}")
        } catch (e: Exception) {
            AppLogger.d(TAG, "  tryInitSmartSoundManager exc: ${e.message}")
        }
    }

    private const val PROP_VEH_SIDE_LGHT = 0x21409323

    /**
     * Feux de position (`VEH_SIDE_LGHT`) : true = allumés, false = éteints, null = illisible.
     *
     * Seul signal du véhicule qui suive la lumière, via les feux automatiques : 3 dans un garage
     * sombre, 0 au jour (sonde SWI133 du 2026-10-01). 3 est aussi la « nuit » des écrans d'origine
     * (SettingsService SWI68), toute autre valeur y vaut « jour » : on fait pareil.
     */
    fun isSideLightOn(): Boolean? {
        val v = getIntPropertyCPM(PROP_VEH_SIDE_LGHT, AREA_GLOBAL)
        return if (v < 0) null else v == 3
    }

    /** A9 (SWI132/131/69) : luminosité via CarGeneralClient.setScreenBrightness(mode,day,night). */
    private fun isA9Brightness(): Boolean =
        FirmwareInfo.isNewGenVsm() || FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132

    /** Luminosité écran disponible : ancien SDK (133/68/165) ou A9 (132/131/69). */
    fun hasBrightnessControl(): Boolean = FirmwareInfo.getGeneration() != FirmwareInfo.Gen.UNKNOWN

    /**
     * Plancher de luminosité en % pour ce firmware. Public : raccourcis, curseurs et automatisme
     * clampent sur CETTE valeur — la redéfinir ailleurs la ferait diverger.
     */
    fun brightnessMinPercent(): Int =
        if (isA9Brightness()) BRIGHTNESS_MIN_PERCENT_A9 else BRIGHTNESS_MIN_PERCENT_OLD_SDK

    /** Lit la luminosité écran en % (0–100), ou -1 si indisponible. */
    /**
     * [journal] faux : sans ligne dans le journal. La luminosité automatique relit l'écran chaque
     * seconde (réglage à la main ?) et l'écrit par petits pas (fondu) : journalisé, chaque trajet
     * chasserait du rapport tout le reste.
     */
    fun getScreenBrightnessPercent(journal: Boolean = true): Int {
        val resolver = sAppContext?.contentResolver ?: return -1
        return try {
            ScreenBrightness.read(resolver).also { if (journal) AppLogger.d(TAG, "  luminosité lue : $it %") }
        } catch (e: Exception) {
            AppLogger.w(TAG, "  luminosité illisible : ${e.message}"); -1
        }
    }

    /**
     * Règle la luminosité écran en % (0–100), jamais sous [brightnessMinPercent]. Les 6 firmwares passent
     * par `Settings.System.screen_brightness` ([ScreenBrightness], issue #300) : c'est tout ce que fait le
     * service SAIC de l'ancien SDK, et ce que fait l'application Réglages A9.
     */
    fun setScreenBrightnessPercent(pct: Int, journal: Boolean = true): Boolean {
        val clamped = pct.coerceIn(brightnessMinPercent(), 100)
        val resolver = sAppContext?.contentResolver ?: return false
        // A9 : jamais 0 (dalle éteinte) ; ancien SDK : 0 permis, comme le curseur SAIC.
        val plancher = if (isA9Brightness()) 1 else 0
        return try {
            ScreenBrightness.write(resolver, clamped, plancher).also {
                if (logEnabled && journal) AppLogger.i(TAG, "luminosité → $clamped % (natif ${ScreenBrightness.toNative(clamped, plancher)}/255) → $it")
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "  luminosité non écrite : ${e.message}"); false
        }
    }

    /**
     * Appelle une méthode sur sVsm133 par réflexion.
     * Retourne la valeur (Int pour getters, null pour setters void) ou null si erreur.
     */
    private fun callVsm133(methodName: String, vararg args: Any?): Any? {
        val vsm = sVsm133 ?: return null
        return try {
            val types = args.map { if (it is Int) Int::class.javaPrimitiveType!! else it!!.javaClass }.toTypedArray()
            vsm.javaClass.getMethod(methodName, *types).invoke(vsm, *args)
        } catch (e: Exception) {
            AppLogger.w(TAG, "  SWI133/VSM: $methodName() exc: ${e.message}")
            null
        }
    }

    // Katman4 SWI68 — VehicleSettingManager via saicmotor.hmi.launcher context
    // -------------------------------------------------------------------------

    private fun initKatman4Swi68(context: Context) {
        if (sVsm != null) return
        val launcherCtx: Context
        val vsmClass: Class<*>
        try {
            launcherCtx = context.createPackageContext(
                LAUNCHER68_PKG,
                android.content.Context.CONTEXT_INCLUDE_CODE or android.content.Context.CONTEXT_IGNORE_SECURITY
            )
            vsmClass = launcherCtx.classLoader.loadClass(VSM_CLASS)
            AppLogger.i(TAG, "  SWI68: VehicleSettingManager class found ✓")
        } catch (e: Exception) {
            AppLogger.w(TAG, "  SWI68: class load error: ${e.message} — retry in 5s")
            Handler(Looper.getMainLooper()).postDelayed({ initKatman4Swi68(context.applicationContext) }, 5_000)
            return
        }

        // Appel static : VehicleSettingManager.init(Context, IVehicleServiceListener)
        val initMethod = vsmClass.methods.firstOrNull { m ->
            m.name == "init" && m.parameterCount == 2 &&
            Context::class.java.isAssignableFrom(m.parameterTypes[0])
        }

        if (initMethod != null) {
            val listenerType = initMethod.parameterTypes[1]
            val listenerArg: Any? = if (listenerType.isInterface) {
                try {
                    java.lang.reflect.Proxy.newProxyInstance(
                        listenerType.classLoader, arrayOf(listenerType)
                    ) { _, method, _ ->
                        if (method.name == "onServiceConnected") {
                            AppLogger.i(TAG, "  SWI68: VehicleSettingManager onServiceConnected ✓")
                            sVsm?.let { tryGetVsmService(it, vsmClass) }
                        }
                        null
                    }
                } catch (e: Exception) { null.also { AppLogger.d(TAG, "  SWI68: proxy error: ${e.message}") } }
            } else null

            try {
                initMethod.invoke(null, context, listenerArg)
                AppLogger.i(TAG, "  SWI68: VehicleSettingManager.init() called")
            } catch (e: Exception) {
                AppLogger.w(TAG, "  SWI68: init() error: ${e.message}")
            }
        } else {
            AppLogger.w(TAG, "  SWI68: init(Context, listener) non trouvé")
        }

        // Récupère le singleton depuis le champ statique sVehicleSettingManager
        try {
            val f = vsmClass.getDeclaredField("sVehicleSettingManager")
            f.isAccessible = true
            sVsm = f.get(null)
            AppLogger.i(TAG, "  SWI68: sVehicleSettingManager = ${if (sVsm != null) "OK ✓" else "null"}")
        } catch (e: Exception) {
            AppLogger.w(TAG, "  SWI68: sVehicleSettingManager field error: ${e.message}")
        }

        sVsm?.let { tryGetVsmService(it, vsmClass) }

        // GeneralManager pour SWI68/SWI165 (luminosité écran) — même launcher context
        tryInitVehicleControlManager(launcherCtx, context)   // ESC sur SWI68/165
        tryInitGeneralManager(launcherCtx, context)

        // SmartSoundManager pour SWI68/SWI165 (loudness audio) — même launcher context
        tryInitSmartSoundManager(launcherCtx, context)

        // Retries pour récupérer mVehicleSettingService et le singleton si pas encore prêt
        val h = Handler(Looper.getMainLooper())
        listOf(1_000L, 3_000L, 5_000L, 10_000L, 15_000L, 20_000L, 30_000L).forEach { delay ->
            h.postDelayed({
                if (sVsm == null) {
                    try {
                        val f = vsmClass.getDeclaredField("sVehicleSettingManager")
                        f.isAccessible = true
                        sVsm = f.get(null)
                        if (sVsm != null) AppLogger.i(TAG, "  SWI68: singleton récupéré @${delay}ms")
                    } catch (_: Exception) {}
                }
                sVsm?.let { if (sVsmService == null) tryGetVsmService(it, vsmClass) }
                if (sVcontrol == null) tryInitVehicleControlManager(launcherCtx, context)
                if (sGeneral == null) tryInitGeneralManager(launcherCtx, context)
                if (sSmartSound == null) tryInitSmartSoundManager(launcherCtx, context)
            }, delay)
        }
    }

    private fun tryGetVsmService(vsm: Any, vsmClass: Class<*>? = null) {
        if (sVsmService != null) return
        val cls = vsmClass ?: vsm.javaClass
        for (c in generateSequence<Class<*>>(cls) { it.superclass }) {
            try {
                val f = c.getDeclaredField("mVehicleSettingService")
                f.isAccessible = true
                val svc = f.get(vsm)
                if (svc != null) {
                    sVsmService = svc
                    AppLogger.i(TAG, "  SWI68: mVehicleSettingService READY ✓")
                    val toNotify = katman4ReadyListeners.toList()
                    katman4ReadyListeners.clear()
                    Handler(Looper.getMainLooper()).post { toNotify.forEach { it() } }
                }
                return
            } catch (_: NoSuchFieldException) { continue } catch (_: Exception) { return }
        }
    }

    // -------------------------------------------------------------------------
    // Katman4 SWI69/SWI131 — CarVehicleSettingClient via CarAdapterClient
    //
    // Architecture réelle (vérifiée dans smali) :
    //   CarAdapterClient.getInstance(ctx).start()
    //   → bindService(com.saicmotor.caradapter / CarAdapterService)
    //   → onResult(0=OK) : queryClient(0x8) → IBinder (ICarVehicleSettingService)
    //   → new CarVehicleSettingClient(ibinder)
    //
    // CarVehicleSettingClient expose exactement les mêmes méthodes que VehicleSettingManager
    // (getAccTjaState, setAccTjaState, getLasWarningSound, getFcwState, etc.)
    // -------------------------------------------------------------------------

    private fun initKatman4Swi69(context: Context) {
        if (sVsm != null) return

        val launcherCtx: Context
        val adapterClass: Class<*>
        val clientClass: Class<*>
        try {
            launcherCtx = context.createPackageContext(
                LAUNCHER69_PKG,
                android.content.Context.CONTEXT_INCLUDE_CODE or android.content.Context.CONTEXT_IGNORE_SECURITY
            )
            adapterClass = launcherCtx.classLoader.loadClass(CAR_ADAPTER_CLASS)
            clientClass  = launcherCtx.classLoader.loadClass(VSM69_CLIENT_CLASS)
            AppLogger.i(TAG, "  SWI69: CarAdapterClient + CarVehicleSettingClient classes found ✓")
        } catch (e: Exception) {
            AppLogger.w(TAG, "  SWI69: class load error: ${e.message} — retry in 5s")
            Handler(Looper.getMainLooper()).postDelayed({ initKatman4Swi69(context.applicationContext) }, 5_000)
            return
        }

        // Obtenir le singleton CarAdapterClient
        val adapter = tryInvoke("SWI69 CarAdapterClient.getInstance(appCtx)") {
            adapterClass.getMethod("getInstance", Context::class.java).invoke(null, context.applicationContext)
        } ?: tryInvoke("SWI69 CarAdapterClient.getInstance(launcherCtx)") {
            adapterClass.getMethod("getInstance", Context::class.java).invoke(null, launcherCtx)
        }

        if (adapter == null) {
            AppLogger.w(TAG, "  SWI69: CarAdapterClient.getInstance() failed — retry in 10s")
            Handler(Looper.getMainLooper()).postDelayed({ initKatman4Swi69(context.applicationContext) }, 10_000)
            return
        }

        // Enregistrer le ServiceConnListener (onResult(0) = connecté)
        val listenerType = adapterClass.declaredClasses
            .firstOrNull { it.simpleName == "ServiceConnListener" }
        if (listenerType != null && listenerType.isInterface) {
            try {
                val proxy = java.lang.reflect.Proxy.newProxyInstance(
                    listenerType.classLoader, arrayOf(listenerType)
                ) { _, method, args ->
                    if (method.name == "onResult") {
                        val code = (args?.getOrNull(0) as? Int) ?: -1
                        AppLogger.i(TAG, "  SWI69: CarAdapterClient.onResult($code)")
                        if (code == 0) tryInitClientFromAdapter(adapter, adapterClass, clientClass)
                    }
                    null
                }
                adapterClass.getMethod("setConnListener", listenerType).invoke(adapter, proxy)
                AppLogger.i(TAG, "  SWI69: ServiceConnListener registered ✓")
            } catch (e: Exception) {
                AppLogger.w(TAG, "  SWI69: setConnListener error: ${e.message}")
            }
        }

        // Démarrer la connexion à CarAdapterService
        tryInvoke("SWI69 adapter.start()") {
            adapterClass.getMethod("start").invoke(adapter)
        }

        // Tentative immédiate si CarAdapterService était déjà connecté
        tryInitClientFromAdapter(adapter, adapterClass, clientClass)

        // Retries échelonnés
        val h = Handler(Looper.getMainLooper())
        listOf(1_000L, 3_000L, 5_000L, 10_000L, 15_000L, 20_000L, 30_000L, 60_000L).forEach { delay ->
            h.postDelayed({
                if (sVsm == null) tryInitClientFromAdapter(adapter, adapterClass, clientClass)
            }, delay)
        }
    }

    /**
     * Tente d'obtenir un CarVehicleSettingClient via queryClient(0x8).
     * Appelée à la connexion (onResult=0) et lors des retries.
     */
    private fun tryInitClientFromAdapter(adapter: Any, adapterClass: Class<*>, clientClass: Class<*>) {
        if (sVsm != null) return
        try {
            val ibinder = adapterClass
                .getMethod("queryClient", Int::class.javaPrimitiveType!!)
                .invoke(adapter, VSM_SERVICE_CODE) as? IBinder

            if (ibinder == null) {
                AppLogger.d(TAG, "  SWI69: queryClient(0x${VSM_SERVICE_CODE.toString(16)}) → null (pas encore connecté)")
                return
            }

            val client = clientClass
                .getConstructor(IBinder::class.java)
                .newInstance(ibinder)

            sVsm        = client
            sVsmService = ibinder
            AppLogger.i(TAG, "  SWI69: CarVehicleSettingClient READY ✓")

            val toNotify = katman4ReadyListeners.toList()
            katman4ReadyListeners.clear()
            Handler(Looper.getMainLooper()).post { toNotify.forEach { it() } }
        } catch (e: Exception) {
            AppLogger.d(TAG, "  SWI69: tryInitClientFromAdapter error: ${e.message}")
        }
    }

    private fun callVsm(methodName: String, vararg args: Any?): Any? {
        val vsm = sVsm ?: return null
        return try {
            val types = args.map { if (it is Int) Int::class.javaPrimitiveType!! else it!!.javaClass }.toTypedArray()
            vsm.javaClass.getMethod(methodName, *types).invoke(vsm, *args)
        } catch (e: Exception) {
            val cause = e.cause ?: e
            AppLogger.w(TAG, "  SWI68: $methodName(${args.joinToString()}) exc: ${cause.javaClass.simpleName} ${cause.message}")
            null
        }
    }

    /**
     * Appelle une méthode void sur sVsm par réflexion.
     * Contrairement à callVsm(), retourne true si la méthode existe et s'exécute sans exception,
     * même si invoke() retourne null (comportement normal pour les méthodes void).
     * Retourne false si sVsm est null ou si une exception est levée (méthode introuvable, etc.).
     */
    private fun callVsmVoid(methodName: String, vararg args: Any?): Boolean {
        // [T-904] Écriture véhicule : autorisée uniquement à l'arrêt, refus si vitesse illisible.
        if (!VehicleWriteGate.allow("VSM $methodName")) return false
        val vsm = sVsm ?: return false
        return try {
            val types = args.map { if (it is Int) Int::class.javaPrimitiveType!! else it!!.javaClass }.toTypedArray()
            vsm.javaClass.getMethod(methodName, *types).invoke(vsm, *args)
            true   // méthode trouvée et appelée sans exception → succès
        } catch (e: Exception) {
            // La vraie cause est sous l'InvocationTargetException, dont le message est null
            // (« exc: null » relevé sur SWI173 pour setLasWarningSound, 2026-11-03).
            val cause = e.cause ?: e
            AppLogger.w(TAG, "  VSM: $methodName(${args.joinToString()}) exc: ${cause.javaClass.simpleName} ${cause.message}")
            false
        }
    }

    private fun getIntPropertyVpm(propId: Int): Int {
        val vpm = sVpm ?: return -1
        return try {
            (vpm.javaClass.getMethod("getIntProperty", Int::class.java)
                .invoke(vpm, propId) as? Int) ?: -1
        } catch (_: Exception) { -1 }
    }

    private fun setIntPropertyVpm(propId: Int, value: Int): Boolean {
        // [T-904] Écriture véhicule : autorisée uniquement à l'arrêt, refus si vitesse illisible.
        if (!VehicleWriteGate.allow("VPM 0x${Integer.toHexString(propId)}")) return false
        val vpm = sVpm ?: return false
        return try {
            vpm.javaClass.getMethod("setIntProperty", Int::class.java, Int::class.java)
                .invoke(vpm, propId, value)
            true
        } catch (_: Exception) { false }
    }

    /** Variante avec recovery — utilisée par vehiclesettings pour les propriétés FCW/AEB. */
    /** [verrou] : faux pour un réglage que l'écran d'origine laisse changer en roulant. */
    private fun setIntPropertyVpmRecovery(propId: Int, value: Int, verrou: Boolean = true): Boolean {
        // [T-904] Écriture véhicule : autorisée uniquement à l'arrêt, refus si vitesse illisible.
        if (verrou && !VehicleWriteGate.allow("VPM-recovery 0x${Integer.toHexString(propId)}")) return false
        val vpm = sVpm ?: return false
        return try {
            vpm.javaClass.getMethod("setIntPropertyRecovery", Int::class.java, Int::class.java)
                .invoke(vpm, propId, value)
            if (logEnabled) AppLogger.i(TAG, "  VPM setIntRecovery 0x${propId.toString(16)} value=$value ✓")
            true
        } catch (e: Exception) {
            // Fallback sur setIntProperty si setIntPropertyRecovery absent
            AppLogger.d(TAG, "  VPM setIntRecovery fallback for 0x${propId.toString(16)}: ${e.message}")
            setIntPropertyVpm(propId, value)
        }
    }

    // ── Alimentation véhicule (mise hors tension, infodivertissement maintenu) ─
    // Reproduit le bouton "Vehicle Power → Off" du launcher MG (onglet Safety).
    // Valeur 2 sur les 6 firmwares ; seul le chemin d'accès diffère :
    //   • SWI133        : VehiclePropertyManager.setIntPropertyRecovery(0x6030021, 2)
    //   • SWI68/SWI165  : VehicleSettingManager.setPowerModeSwitch(2)
    //   • A9 (132/131/69): CarAdapterClient.queryClient(0xf) → CarComfortabletClient.setPowerModeSwitch(2)
    // Le véhicule n'exécute la coupure qu'à l'arrêt en position P (garde côté firmware).
    private const val PROP_POWER_MODE_SWITCH    = 0x6030021   // ID_POWER_MODE_SWITCH (SWI133)
    private const val POWER_MODE_OFF            = 2
    private const val COMFORTABLET_CLIENT_CLASS = "com.saicmotor.carapi.client.CarComfortabletClient"
    private const val CAR_ADAPTER_CLIENT_CLASS  = "com.saicmotor.carapi.CarAdapterClient"
    private const val COMFORTABLET_SERVICE_CODE = 0xf

    /**
     * Disponible sur les 6 firmwares : chacun a un check « position P » implémenté (garde de
     * sécurité — le firmware ne garde PAS la commande, donc sans check P une extinction en roulant
     * serait possible). Valeur P = 1 partout (cf. isVehicleInPark) :
     *   • SWI133 : gear VPM 0x5030043 ✓
     *   • A9 (132/131/69) : CarStateClient.getGearState() ✓ (confirmé SWI132)
     *   • SWI68/165 : VehicleConditionManager.getCarGear() poll ✓ (confirmé SWI68, même SDK 165)
     */
    fun hasVehiclePowerOff(): Boolean =
        FirmwareInfo.getGeneration() != FirmwareInfo.Gen.UNKNOWN

    /** Coupe l'alimentation du véhicule tout en gardant l'écran/infodivertissement actif. */
    fun vehiclePowerOff(): Boolean {
        // Garde de sécurité : jamais d'extinction hors position P (re-vérifiée à l'envoi).
        if (isVehicleInPark() != true) {
            AppLogger.w(TAG, "vehiclePowerOff REFUSÉ — levier pas confirmé en P")
            return false
        }
        val gen = FirmwareInfo.getGeneration()
        AppLogger.i(TAG, "vehiclePowerOff (gen=$gen)")
        return when {
            gen == FirmwareInfo.Gen.SWI133 ->
                setIntPropertyVpmRecovery(PROP_POWER_MODE_SWITCH, POWER_MODE_OFF)
            gen == FirmwareInfo.Gen.SWI68 || gen == FirmwareInfo.Gen.SWI165 ->
                // sVsm = VehicleSettingManager (vieux SDK)
                callVsmVoid("setPowerModeSwitch", POWER_MODE_OFF)
            FirmwareInfo.isNewGenVsm() || gen == FirmwareInfo.Gen.SWI132 ->
                vehiclePowerOffA9()
            else -> false
        }
    }

    /** A9 (SWI132/131/69) : obtient CarComfortabletClient via l'adaptateur carapi et coupe l'alim. */
    private fun vehiclePowerOffA9(): Boolean {
        val cl = sVsm?.javaClass?.classLoader ?: run {
            AppLogger.w(TAG, "  A9 power-off: sVsm/classloader null"); return false
        }
        return try {
            val adapterClass = cl.loadClass(CAR_ADAPTER_CLIENT_CLASS)
            val adapter = adapterClass.getMethod("getInstance", Context::class.java).invoke(null, sAppContext)
            val binder = adapterClass.getMethod("queryClient", Int::class.javaPrimitiveType)
                .invoke(adapter, COMFORTABLET_SERVICE_CODE) as? android.os.IBinder
                ?: run { AppLogger.w(TAG, "  A9 power-off: queryClient(0xf) null"); return false }
            val comfortClass = cl.loadClass(COMFORTABLET_CLIENT_CLASS)
            val comfort = comfortClass.getConstructor(android.os.IBinder::class.java).newInstance(binder)
            comfortClass.getMethod("setPowerModeSwitch", Int::class.javaPrimitiveType).invoke(comfort, POWER_MODE_OFF)
            AppLogger.i(TAG, "  A9 power-off: CarComfortabletClient.setPowerModeSwitch($POWER_MODE_OFF) ✓")
            true
        } catch (e: Exception) {
            AppLogger.w(TAG, "  A9 power-off error: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    // ── Verrouillage central (issue #130, pré-climatisation) ────────────────
    // VEHICLE_LOCK 0x11403800, zone globale : écrire 1 = verrouiller ; lire > 0 = verrouillé (A9 :
    // 1 à 4 ; le sens exact de chaque valeur n'est écrit nulle part). C'est la tuile « Lock » du
    // panneau déroulant d'origine. Voies décodées en octobre 2026 (commit d8bc3e2) :
    //   • SWI133    : VPM ID_ZONED_VEHICLE_LOCK 0x603000c — lecture ✅ en voiture le 2026-10-11 ;
    //   • SWI68/165 : VehicleControlManager.setDoorLock / getDoorLock ;
    //   • A9        : CarPropertyManager en direct, comme le CabinController du SystemUI A9.
    // Repli partout : CarPropertyManager — la voie qu'a validée MG4Dash sur SWI69 et SWI165
    // (2026-10-19/20) ; sur A9, le repli est CarVehicleSettingClient.setZonedVehicleLockState.
    // Jamais de déverrouillage : la pré-climatisation n'en a pas besoin (le conducteur ouvre).
    private const val PROP_VEHICLE_LOCK = 0x11403800
    private const val AREA_VEHICLE_LOCK = 0x1000000
    private const val VPM_VEHICLE_LOCK = 0x603000c
    private const val VEHICLE_LOCK_ON = 1

    /** Portes verrouillées ? null si aucune voie ne répond. */
    fun readCentralLock(): Boolean? {
        val brut = readCentralLockRaw()
        return if (brut < 0) null else brut > 0
    }

    /**
     * Vrai une fois que seule la voie de repli répond : la pré-climatisation relit le verrouillage
     * toutes les deux secondes pendant des heures, une voie d'origine en échec écrirait sinon une
     * erreur au journal à chaque fois. Remis à faux si le repli échoue à son tour.
     */
    @Volatile private var sLockReadFallback = false

    private fun readCentralLockRaw(): Int {
        if (!sLockReadFallback) {
            val origine = when {
                isA9Vsm() -> getIntPropertyCPM(PROP_VEHICLE_LOCK, AREA_VEHICLE_LOCK)
                FirmwareInfo.isVsmBased() -> (callVcontrol("getDoorLock") as? Int) ?: -1
                sVpm != null -> getIntPropertyVpm(VPM_VEHICLE_LOCK)
                else -> -1
            }
            if (origine >= 0) return origine
        }
        val repli = if (isA9Vsm()) (callVsm("getZonedVehicleLockState") as? Int) ?: -1
                    else getIntPropertyCPM(PROP_VEHICLE_LOCK, AREA_VEHICLE_LOCK)
        if (repli >= 0 && !sLockReadFallback) AppLogger.i(TAG, "verrouillage central : lu par la voie de repli")
        sLockReadFallback = repli >= 0
        return repli
    }

    /**
     * Verrouille les portes, comme la tuile « Lock » du panneau d'origine. [repli] : la seconde
     * voie, à essayer quand la relecture dit que la première n'a rien fait. Rend vrai si la
     * commande est PARTIE — seule la relecture dit si les portes sont verrouillées.
     */
    fun lockDoors(repli: Boolean = false): Boolean {
        val voie: String
        val ok = when {
            isA9Vsm() && !repli -> { voie = "CPM"; setIntPropertyCPM(PROP_VEHICLE_LOCK, AREA_VEHICLE_LOCK, VEHICLE_LOCK_ON) }
            isA9Vsm() -> { voie = "VSM setZonedVehicleLockState"; callVsmVoid("setZonedVehicleLockState", VEHICLE_LOCK_ON) }
            repli -> { voie = "CPM"; setIntPropertyCPM(PROP_VEHICLE_LOCK, AREA_VEHICLE_LOCK, VEHICLE_LOCK_ON) }
            FirmwareInfo.isVsmBased() -> { voie = "VCTRL setDoorLock"; callVcontrolVoid("setDoorLock", VEHICLE_LOCK_ON) }
            sVpm != null -> { voie = "VPM 0x603000c"; setIntPropertyVpmRecovery(VPM_VEHICLE_LOCK, VEHICLE_LOCK_ON) }
            else -> { voie = "CPM"; setIntPropertyCPM(PROP_VEHICLE_LOCK, AREA_VEHICLE_LOCK, VEHICLE_LOCK_ON) }
        }
        AppLogger.i(TAG, "lockDoors (${if (repli) "repli" else "voie d'origine"} : $voie) → $ok")
        return ok
    }

    // ── Garde de sécurité : levier en position P ? ───────────────────────────
    // L'OEM n'autorise le power-off qu'en P (gear == 1), mais NE garde PAS la commande
    // côté firmware → c'est l'app qui doit vérifier (sinon extinction possible en roulant).
    // Sources gear par firmware (smali) :
    //   • SWI133        : VPM getIntProperty(0x5030043) ; PARK = 1 (CAR_GEAR_PARK_RANGE)
    //   • SWI68/SWI165  : VehicleConditionBean.getCarGear() (signal condition véhicule)
    //   • A9 (132/131/69): CarStateClient.getGearState()
    // Seul SWI133 est implémenté ET vérifiable ici ; ailleurs on renvoie null → power-off bloqué.
    private const val PROP_GEAR_STS   = 0x5030043   // SENSOR_TYPE_GEAR_STS (VPM, SWI133)
    private const val GEAR_PARK_VALUE = 1

    /**
     * Levier en P ? true/false si déterminable, null si on ne sait pas (→ bloquer le power-off).
     * Valeur P = 1 sur tous les firmwares étudiés (SWI133 0x5030043, A9 getGearState confirmé,
     * SWI68/165 getCarGear = CarGearValue.PARK).
     */
    fun isVehicleInPark(): Boolean? {
        val gen = FirmwareInfo.getGeneration()
        val gear = readGearRaw() ?: Int.MIN_VALUE
        AppLogger.i(TAG, "isVehicleInPark — gen=$gen gear=$gear (P=$GEAR_PARK_VALUE)")
        return if (gear < 0) null else gear == GEAR_PARK_VALUE
    }

    /**
     * Rapport engagé, valeur brute SAIC (P = 1, D = 4 relevé sur SWI133), sans journal : les sons
     * d'automatisation (issue #161) le relisent deux fois par seconde. `null` si illisible.
     */
    fun readGearRaw(): Int? {
        val gen = FirmwareInfo.getGeneration()
        val gear = when {
            gen == FirmwareInfo.Gen.SWI133 ->
                if (sVpm == null) Int.MIN_VALUE else getIntPropertyVpm(PROP_GEAR_STS)
            FirmwareInfo.isNewGenVsm() || gen == FirmwareInfo.Gen.SWI132 ->
                readA9GearState()                 // CarStateClient.getGearState()
            gen == FirmwareInfo.Gen.SWI68 || gen == FirmwareInfo.Gen.SWI165 ->
                readVcmCarGear()                  // VehicleConditionManager.getCarGear()
            else -> Int.MIN_VALUE
        }
        return gear.takeIf { it >= 0 }
    }

    // ── État READY (SENSOR_EPTRDY) : fermeture auto des vitres en quittant la voiture ──────
    //   • SWI133        : VPM getIntProperty(0x5030048) — SENSOR_TYPE_EPTRDY (VehiclePropertyID vehiclesettings SWI133)
    //   • SWI68/165     : VehicleConditionManager.getEngineState() — lit SENSOR_EPTRDY 0x2140157c
    //   • A9 (132/131/69): CarStateClient.getSensorEptrdyState() — voie de winclose (validée SWI69)
    private const val PROP_EPTRDY_VPM = 0x5030048

    /**
     * Valeur brute de l'état READY, sans journal (lue chaque seconde) ; null si le canal du firmware
     * n'est pas prêt. Interprétation : [com.mg4.control.model.WindowAutoCloseTrigger.readyFromRaw].
     */
    fun readEptReadyRaw(): Int? {
        val gen = FirmwareInfo.getGeneration()
        return when {
            gen == FirmwareInfo.Gen.SWI133 ->
                if (sVpm == null) null else getIntPropertyVpm(PROP_EPTRDY_VPM)
            FirmwareInfo.isNewGenVsm() || gen == FirmwareInfo.Gen.SWI132 ->
                a9CarState()?.let { cs ->
                    runCatching { cs.javaClass.getMethod("getSensorEptrdyState").invoke(cs) as? Int }.getOrNull()
                }
            gen == FirmwareInfo.Gen.SWI68 || gen == FirmwareInfo.Gen.SWI165 ->
                sVcm?.let { vcm -> runCatching { vcm.javaClass.getMethod("getEngineState").invoke(vcm) as? Int }.getOrNull() }
            else -> null
        }
    }

    // ── Lecture gear SWI68/165 (poll direct) + A9 (CarStateClient) ───────────
    private const val CAR_STATE_CLIENT_CLASS = "com.saicmotor.carapi.client.CarStateClient"
    private const val CAR_STATE_SERVICE_CODE = 0xb
    @Volatile private var sCarState: Any? = null                   // A9 : CarStateClient (lazy)

    /** SWI68/165 : VehicleConditionManager.getCarGear() (poll synchrone via sVcm). */
    private fun readVcmCarGear(): Int {
        val vcm = sVcm ?: return Int.MIN_VALUE
        return try {
            (vcm.javaClass.getMethod("getCarGear").invoke(vcm) as? Int) ?: Int.MIN_VALUE
        } catch (e: Exception) {
            AppLogger.w(TAG, "  getCarGear err: ${e.javaClass.simpleName}: ${e.message}"); Int.MIN_VALUE
        }
    }

    /** A9 : CarStateClient.getGearState() via CarAdapterClient.queryClient(0xb). */
    private fun readA9GearState(): Int {
        val cs = a9CarState() ?: return Int.MIN_VALUE
        return try {
            (cs.javaClass.getMethod("getGearState").invoke(cs) as? Int) ?: Int.MIN_VALUE
        } catch (e: Exception) {
            AppLogger.w(TAG, "  A9 getGearState err: ${e.javaClass.simpleName}: ${e.message}"); Int.MIN_VALUE
        }
    }

    /** A9 : CarStateClient (rapport, READY), créé à la première demande ; null si indisponible. */
    private fun a9CarState(): Any? {
        sCarState?.let { return it }
        val cl = sVsm?.javaClass?.classLoader ?: return null
        return try {
            val adapterClass = cl.loadClass(CAR_ADAPTER_CLIENT_CLASS)
            val adapter = adapterClass.getMethod("getInstance", Context::class.java).invoke(null, sAppContext)
            val binder = adapterClass.getMethod("queryClient", Int::class.javaPrimitiveType)
                .invoke(adapter, CAR_STATE_SERVICE_CODE) as? android.os.IBinder ?: return null
            val stateClass = cl.loadClass(CAR_STATE_CLIENT_CLASS)
            stateClass.getConstructor(android.os.IBinder::class.java).newInstance(binder).also { sCarState = it }
        } catch (e: Exception) {
            // READY est lu chaque seconde : une seule trace, pas une par tentative.
            if (!sCarStateErrLogged) AppLogger.w(TAG, "  A9 CarStateClient err: ${e.javaClass.simpleName}: ${e.message}")
            sCarStateErrLogged = true
            null
        }
    }
    @Volatile private var sCarStateErrLogged = false

    // ── Unité de distance de la voiture (2026-10-23) ────────────────────────
    // DISTANCE_UNITS_ADJUST 0x2140f439, 0 = km / 1 = miles. SWI133 : le service SAIC la lit pour le
    // combiné (`VehicleChargingBinder.getClstrDistUnit`, CarBMSManager, zone globale). A9 :
    // `CarEvClient.getDistanceUnits()` (carapi `DistanceUnit`, mêmes valeurs, −1 en erreur), gardé en
    // secours si le CarPropertyManager ne répond pas. Lue par [VehicleDistanceUnit].
    private const val PROP_DISTANCE_UNITS = 0x2140f439
    private const val CAR_EV_CLIENT_CLASS = "com.saicmotor.carapi.client.CarEvClient"
    private const val CAR_EV_SERVICE_CODE = 0x4
    @Volatile private var sCarEv: Any? = null                      // A9 : CarEvClient (lazy)
    @Volatile private var sCarEvErrLogged = false

    /** Valeur brute de l'unité de distance réglée dans la voiture, ou `null` si aucune voie ne répond. Binder. */
    fun readDistanceUnitsRaw(): Int? {
        for (zone in intArrayOf(AREA_GLOBAL, 0)) {
            getIntPropertyCPM(PROP_DISTANCE_UNITS, zone).takeIf { it >= 0 }?.let { return it }
        }
        if (!FirmwareInfo.isA9()) return null
        val ev = a9CarEv() ?: return null
        return runCatching { ev.javaClass.getMethod("getDistanceUnits").invoke(ev) as? Int }
            .getOrNull()?.takeIf { it >= 0 }
    }

    /** A9 : CarEvClient, créé à la première demande ; null si indisponible. */
    private fun a9CarEv(): Any? {
        sCarEv?.let { return it }
        val cl = sVsm?.javaClass?.classLoader ?: return null
        return try {
            val adapterClass = cl.loadClass(CAR_ADAPTER_CLIENT_CLASS)
            val adapter = adapterClass.getMethod("getInstance", Context::class.java).invoke(null, sAppContext)
            val binder = adapterClass.getMethod("queryClient", Int::class.javaPrimitiveType)
                .invoke(adapter, CAR_EV_SERVICE_CODE) as? android.os.IBinder ?: return null
            val evClass = cl.loadClass(CAR_EV_CLIENT_CLASS)
            evClass.getConstructor(android.os.IBinder::class.java).newInstance(binder).also { sCarEv = it }
        } catch (e: Exception) {
            if (!sCarEvErrLogged) AppLogger.w(TAG, "  A9 CarEvClient err: ${e.javaClass.simpleName}: ${e.message}")
            sCarEvErrLogged = true
            null
        }
    }

    private fun getMixIntProperty(propId: Int): Int {
        val vpm = sVpm ?: return -1
        return try {
            // Méthode réelle sur VPM : getMixProperty(Class, int)
            val result = vpm.javaClass
                .getMethod("getMixProperty", Class::class.java, Int::class.java)
                .invoke(vpm, Int::class.javaObjectType, propId)
            when (result) {
                is Int    -> result
                is Number -> result.toInt()
                null      -> { AppLogger.d(TAG, "  Katman4: getMixProperty(0x${propId.toString(16)}) = null"); -1 }
                else      -> { AppLogger.d(TAG, "  Katman4: getMixProperty(0x${propId.toString(16)}) = $result (${result.javaClass.simpleName})"); -1 }
            }
        } catch (e: Exception) {
            AppLogger.d(TAG, "  Katman4: getMixProperty(0x${propId.toString(16)}) exc: ${e.message}")
            -1
        }
    }

    private fun setMixIntProperty(propId: Int, value: Int): Boolean {
        val vpm = sVpm ?: return false
        return try {
            // Méthode réelle sur VPM : setMixProperty(Class, int, Object)
            vpm.javaClass
                .getMethod("setMixProperty", Class::class.java, Int::class.java, Any::class.java)
                .invoke(vpm, Int::class.javaObjectType, propId, value)
            AppLogger.i(TAG, "  Katman4: setMixProperty(0x${propId.toString(16)}, $value) ✓")
            true
        } catch (e: Exception) {
            AppLogger.d(TAG, "  Katman4: setMixProperty(0x${propId.toString(16)}, $value) exc: ${e.message}")
            false
        }
    }

    // -------------------------------------------------------------------------
    // Low-level property accessors
    // -------------------------------------------------------------------------

    private fun getIntPropertyCPM(propId: Int, areaId: Int): Int {
        val cpm = sCarPropertyManager ?: return -1
        return try {
            (cpm.javaClass
                .getMethod("getIntProperty", Int::class.java, Int::class.java)
                .invoke(cpm, propId, areaId) as? Int) ?: -1
        } catch (e: Exception) {
            AppLogger.d(TAG, "  CPM getInt 0x${Integer.toHexString(propId)} exc: ${e.message}")
            -1
        }
    }

    /** Lecture float via CarPropertyManager. null = illisible (à distinguer de 0). */
    private fun getFloatPropertyCPM(propId: Int, areaId: Int): Float? {
        val cpm = sCarPropertyManager ?: return null
        return try {
            cpm.javaClass
                .getMethod("getFloatProperty", Int::class.java, Int::class.java)
                .invoke(cpm, propId, areaId) as? Float
        } catch (e: Exception) {
            AppLogger.d(TAG, "  CPM getFloat 0x${Integer.toHexString(propId)} exc: ${e.message}")
            null
        }
    }

    /** [verrou] : faux pour un réglage que l'écran d'origine laisse changer en roulant. */
    private fun setIntPropertyCPM(propId: Int, areaId: Int, value: Int, verrou: Boolean = true): Boolean {
        // [T-904] Écriture véhicule : autorisée uniquement à l'arrêt, refus si vitesse illisible.
        if (verrou && !VehicleWriteGate.allow("CPM 0x${Integer.toHexString(propId)}")) return false
        val cpm = sCarPropertyManager ?: run {
            AppLogger.w(TAG, "  CPM setInt 0x${Integer.toHexString(propId)} — CPM not ready")
            return false
        }
        return try {
            cpm.javaClass
                .getMethod("setIntProperty", Int::class.java, Int::class.java, Int::class.java)
                .invoke(cpm, propId, areaId, value)
            if (logEnabled) AppLogger.i(TAG, "  CPM setInt 0x${Integer.toHexString(propId)} area=0x${Integer.toHexString(areaId)} value=$value ✓")
            true
        } catch (e: Exception) {
            AppLogger.w(TAG, "  CPM setInt 0x${Integer.toHexString(propId)} error: ${e.message}")
            false
        }
    }

    fun getIntPropertyHvac(propId: Int, areaId: Int): Int {
        val hvac = sCarHvacManager ?: return -1
        return try {
            (hvac.javaClass.getMethod("getIntProperty", Int::class.java, Int::class.java)
                .invoke(hvac, propId, areaId) as? Int) ?: -1
        } catch (_: Exception) { -1 }
    }

    private fun setIntPropertyHvac(propId: Int, areaId: Int, value: Int): Boolean {
        val hvac = sCarHvacManager ?: return false
        return try {
            hvac.javaClass
                .getMethod("setIntProperty", Int::class.java, Int::class.java, Int::class.java)
                .invoke(hvac, propId, areaId, value)
            true
        } catch (_: Exception) { false }
    }

    /**
     * SAIC proprietary binder transact (Katman2 fallback).
     * Parcel layout from smali: [interfaceToken, AREA_GLOBAL, 1, value, float[], byte[]]
     */
    private fun binderTransact(binder: IBinder?, descriptor: String, txCode: Int, value: Int): Boolean {
        // [T-904] Écriture véhicule : autorisée uniquement à l'arrêt, refus si vitesse illisible.
        if (!VehicleWriteGate.allow("binder tx=0x${Integer.toHexString(txCode)}")) return false
        if (binder == null) {
            AppLogger.w(TAG, "  Binder TX=$txCode — binder null")
            return false
        }
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(descriptor)
            data.writeInt(AREA_GLOBAL)
            data.writeInt(1)
            data.writeInt(value)
            data.writeFloatArray(FloatArray(0))
            data.writeByteArray(ByteArray(0))
            // Transaction refusée (code inconnu, processus mort…) : réponse vide, ce n'est PAS un
            // statut 0 (2026-11-14 — le repli Binder compte désormais dans le journal des automatisations).
            if (!binder.transact(txCode, data, reply, 0)) {
                AppLogger.w(TAG, "  Binder TX=$txCode value=$value → transaction refusée")
                return false
            }
            val status = if (reply.dataAvail() > 0) reply.readInt() else 0
            if (logEnabled) AppLogger.i(TAG, "  Binder TX=$txCode value=$value → status=$status ${if (status == 0) "✓" else "✗ REJECTED"}")
            status == 0
        } catch (e: Exception) {
            AppLogger.e(TAG, "  binderTransact error: ${e.message}")
            false
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /**
     * Niveau d'un chauffage à crans (sièges chauffants).
     *
     * La voiture ne connaît qu'une commande, « un cran » : écrire 1 dans la propriété est un
     * appui, comme sur l'écran d'origine, et chaque cran fait DESCENDRE — éteint → 3 → 2 → 1 →
     * éteint (établi sur SWI133 le 2026-10-09, voir [SeatHeat]). Pour un niveau précis,
     * [SeatHeat.reach] lit UNE fois, envoie le nombre de crans qui convient, puis vérifie sans
     * jamais recliquer. Monter d'un niveau coûte donc trois crans, en passant par « éteint ».
     *
     * L'ancienne boucle (lire, cliquer, relire, recliquer jusqu'à lire la cible) arrivait au même
     * résultat sans connaître le sens, mais cliquait à l'aveugle pendant 7 secondes quand le
     * niveau était illisible, et pouvait recliquer sur une lecture en retard.
     *
     * ⚠️ Bloquant (0,6 s par cran, puis jusqu'à 3 s de vérification) → hors du thread principal.
     */
    fun setHvacLevelWithToggle(propId: Int, areaId: Int, targetLevel: Int): Boolean =
        synchronized(hvacClickLock(propId)) {
            // Un cran vient peut-être de partir (pop-up, raccourci) : le niveau lu n'est pas
            // encore le bon, et compter les crans d'après lui en enverrait un de trop.
            val depuis = android.os.SystemClock.elapsedRealtime() - (sLastHvacClick[propId] ?: 0L)
            if (depuis < SeatHeat.READBACK_MS) pauseHvac(SeatHeat.READBACK_MS - depuis)
            var crans = 0
            val lire = { getIntPropertyHvac(propId, areaId) }
            val cran: () -> Unit = { crans++; clickHvac(propId, areaId) }
            val ok = if (FirmwareInfo.seatHeatOnOff()) SeatHeat.reachOnOff(targetLevel > 0, lire, cran, ::pauseHvac)
            else SeatHeat.reach(targetLevel, lire, cran, ::pauseHvac)
            if (!ok) AppLogger.w(TAG, "HVAC 0x${Integer.toHexString(propId)} : niveau $targetLevel non confirmé " +
                "($crans cran(s) envoyé(s), lu=${getIntPropertyHvac(propId, areaId)})")
            else if (logEnabled) AppLogger.i(TAG, "HVAC 0x${Integer.toHexString(propId)} : niveau $targetLevel atteint " +
                "en $crans cran(s)")
            ok
        }

    /**
     * UN cran, sans viser de niveau : c'est la commande même de la voiture, et tout ce qu'il faut
     * pour « niveau suivant » (pop-up HVAC, raccourci siège chauffant). Le niveau obtenu est
     * [SeatHeat.next] : éteint → 3 → 2 → 1 → éteint.
     */
    private fun stepHvacLevel(propId: Int, areaId: Int): Boolean {
        // Sans niveaux (SWI69), le « niveau suivant » est l'autre état.
        if (FirmwareInfo.seatHeatOnOff()) {
            val lu = getIntPropertyHvac(propId, areaId)
            return lu >= 0 && setHvacLevelWithToggle(propId, areaId, if (lu > 0) 0 else SeatHeat.MAX_LEVEL)
        }
        return synchronized(hvacClickLock(propId)) { clickHvac(propId, areaId) }
    }

    /** Dernier cran envoyé, par propriété : sert à les espacer et à savoir quand relire. */
    private val sLastHvacClick = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    private val sHvacClickLocks = java.util.concurrent.ConcurrentHashMap<Int, Any>()

    /** Un seul appelant à la fois par propriété : deux séries de crans entremêlées se fausseraient. */
    private fun hvacClickLock(propId: Int): Any = sHvacClickLocks.getOrPut(propId) { Any() }

    private fun pauseHvac(ms: Long) {
        try { Thread.sleep(ms) } catch (_: InterruptedException) {}
    }

    /** Envoie un cran, à [SeatHeat.CLICK_INTERVAL_MS] au moins du précédent. */
    private fun clickHvac(propId: Int, areaId: Int): Boolean {
        val depuis = android.os.SystemClock.elapsedRealtime() - (sLastHvacClick[propId] ?: 0L)
        if (depuis < SeatHeat.CLICK_INTERVAL_MS) pauseHvac(SeatHeat.CLICK_INTERVAL_MS - depuis)
        sLastHvacClick[propId] = android.os.SystemClock.elapsedRealtime()
        return setIntPropertyHvac(propId, areaId, 1)
    }

    // -------------------------------------------------------------------------
    // Public vehicle control API
    // -------------------------------------------------------------------------

    fun setDriveMode(mode: DriveMode): Boolean {
        if (logEnabled) AppLogger.i(TAG, "setDriveMode → ${mode.label} (${mode.value})")
        // Résultat de la voie de repli rendu aussi (2026-11-14) : réussie par le Binder, l'écriture
        // comptait en échec dans le journal des automatisations.
        val ok = setIntPropertyCPM(PROP_DRIVE_MODE, AREA_GLOBAL, mode.value) ||
            binderTransact(sVehicleBinder, DESCRIPTOR_VEHICLE, TX_SET_DRIVE_MODE, mode.value)
        sAppContext?.getSharedPreferences(PREFS_NAME, 0)?.edit()
            ?.putInt(KEY_LAST_DRIVE_MODE, mode.value)?.apply()
        return ok
    }

    // ── Mode de conduite Personnalisé : puissance, direction, pédale ─────────
    //
    // Ces trois réglages n'existent que dans le mode Personnalisé du véhicule. Ils sont présents
    // sur les six firmwares, mais par deux voies différentes.

    /**
     * Signaux du SDK vehiclesettings (SWI133/68/165).
     *
     * ⚠️ Ce ne sont PAS des identifiants de propriété VHAL : l'app d'origine passe par
     * `VehiclePropertyManager` avec sa propre numérotation. Les équivalents VHAL existent
     * (0x2140a18c / 0x2140a18d / 0x2140a18e) si cette voie devenait un jour nécessaire.
     */
    private const val SIG_CUSTOM_POWER    = 0x2040002
    private const val SIG_CUSTOM_STEERING = 0x2040004
    private const val SIG_CUSTOM_PEDAL    = 0x2040005

    /** Index manipulés par l'application — jamais les valeurs véhicule, voir [CustomDriveScale]. */
    object CustomDrive {
        const val ECO_COMFORT = 0
        const val NORMAL      = 1
        const val SPORT       = 2
    }

    /** Propriétés écrites par le service véhicule SWI68/165 derrière les méthodes du SDK — sondées. */
    private const val AAD_CUSTOM_POWER    = 0x2140a18c
    private const val AAD_CUSTOM_STEERING = 0x2140a18d
    private const val AAD_CUSTOM_PEDAL    = 0x2140a18e

    /**
     * Voie d'accès du mode Personnalisé selon le firmware :
     * - A9 (SWI69/131/132) : méthodes `…Mode` du CarVehicleSettingClient ;
     * - SWI68/165 : méthodes `…Level` du VehicleSettingManager SAIC (le VehiclePropertyManager
     *   n'existe pas sur ces firmwares, d'où les trois lignes absentes jusqu'ici) ;
     * - SWI133 : propriétés VPM.
     */
    private fun customFamily(): CustomDriveScale.Family {
        val gen = FirmwareInfo.getGeneration()
        return when (gen) {
            FirmwareInfo.Gen.SWI69, FirmwareInfo.Gen.SWI131, FirmwareInfo.Gen.SWI132 -> CustomDriveScale.Family.A9
            FirmwareInfo.Gen.SWI68, FirmwareInfo.Gen.SWI165                          -> CustomDriveScale.Family.VSM_68
            else                                                                      -> CustomDriveScale.Family.VPM_133
        }
    }

    /** Méthode du SDK selon la famille (null = voie propriété VPM). */
    private fun customMethod(setting: CustomDriveScale.Setting, write: Boolean): String? {
        val prefix = if (write) "set" else "get"
        return when (customFamily()) {
            CustomDriveScale.Family.A9 -> prefix + when (setting) {
                CustomDriveScale.Setting.POWER    -> "DrivingPowerTrainMode"
                CustomDriveScale.Setting.STEERING -> "SteeringMode"
                CustomDriveScale.Setting.PEDAL    -> "BrakePedalMode"
            }
            CustomDriveScale.Family.VSM_68 -> prefix + when (setting) {
                CustomDriveScale.Setting.POWER    -> "ElectricPowertrainLevel"
                CustomDriveScale.Setting.STEERING -> "SteeringLevel"
                CustomDriveScale.Setting.PEDAL    -> "BrakePedalLevel"
            }
            CustomDriveScale.Family.VPM_133 -> null
        }
    }

    private fun customVpmProperty(setting: CustomDriveScale.Setting): Int = when (setting) {
        CustomDriveScale.Setting.POWER    -> SIG_CUSTOM_POWER
        CustomDriveScale.Setting.STEERING -> SIG_CUSTOM_STEERING
        CustomDriveScale.Setting.PEDAL    -> SIG_CUSTOM_PEDAL
    }

    private fun setCustom(setting: CustomDriveScale.Setting, index: Int): Boolean {
        val value = CustomDriveScale.value(setting, index, customFamily()) ?: return false
        if (logEnabled) AppLogger.i(CUSTOM_TAG, "$setting ← index=$index valeur=$value (${customFamily()})")
        val method = customMethod(setting, write = true)
        return if (method != null) callVsmVoid(method, value)
               else setIntPropertyVpmRecovery(customVpmProperty(setting), value)
    }

    /**
     * État d'un réglage du mode Personnalisé tel que le véhicule le rend.
     *
     * [Unavailable] et [Unknown] ne disent pas la même chose : la première est une voie muette
     * (méthode absente, service pas encore lié, -1 du SDK) ; la seconde est une voiture qui
     * répond, mais une valeur hors barème — l'équipement est là, sa position pas encore.
     */
    sealed class CustomSetting {
        /** Position lue : 0 = Éco/Confort, 1 = Normal, 2 = Sport. */
        data class Known(val position: Int) : CustomSetting()

        /** Le véhicule répond, mais [raw] ne correspond à aucune position. */
        data class Unknown(val raw: Int) : CustomSetting()

        /** Aucune réponse du véhicule. */
        object Unavailable : CustomSetting() {
            // Sans ça, R8 renomme la classe et le journal affiche « o1.u@d1c1c66 ».
            override fun toString() = "Unavailable"
        }

        /** Position à surligner, ou null tant qu'elle n'est pas connue. */
        val index: Int? get() = (this as? Known)?.position

        /** Vrai si le véhicule a répondu : la ligne a sa place à l'écran. */
        val answered: Boolean get() = this !is Unavailable
    }

    /**
     * Voie de secours SWI68/165 : l'instantané des réglages tenu par le service.
     *
     * C'est celle qu'emploie l'écran d'origine (`DrivingSettingsRepository` lit le bean, jamais
     * le getter direct). Le getter direct, lui, relit la propriété du calculateur d'aide à la
     * conduite à chaque appel et peut rester muet ; le bean, lui, garde la dernière valeur reçue.
     * Les champs du bean portent les mêmes noms que les méthodes du manager.
     */
    private fun customFromBean(getter: String?): Int? {
        if (getter == null) return null
        val bean = callVsm("getVehicleSettingStatus") ?: return null
        return try {
            bean.javaClass.getMethod(getter).invoke(bean) as? Int
        } catch (e: Exception) {
            AppLogger.d(CUSTOM_TAG, "  bean.$getter() exc: ${e.message}")
            null
        }
    }

    private fun getCustom(setting: CustomDriveScale.Setting): CustomSetting {
        val family = customFamily()
        val method = customMethod(setting, write = false)
        val direct = if (method != null) (callVsm(method) as? Int)
                     else getIntPropertyVpm(customVpmProperty(setting))
        val bean = if (family == CustomDriveScale.Family.VSM_68) customFromBean(method) else null
        // La première voie qui rend une position connue l'emporte ; -1 est le « je ne sais pas »
        // commun aux deux (service non lié côté SDK, exception côté VPM).
        listOf("directe" to direct, "instantané" to bean).forEach { (nom, raw) ->
            if (raw == null || raw < 0) return@forEach
            CustomDriveScale.index(setting, raw, family)?.let {
                logCustomSource(setting, nom, direct, bean)
                return CustomSetting.Known(it)
            }
        }
        val repondu = listOfNotNull(direct, bean).firstOrNull { it >= 0 }
        return repondu?.let { CustomSetting.Unknown(it) } ?: CustomSetting.Unavailable
    }

    /**
     * Une ligne par réglage et par démarrage : quelle voie a répondu, et ce que rendaient les
     * autres. C'est le seul moyen de savoir laquelle garder — une fois les six firmwares passés,
     * les voies inutiles et ce journal partent ensemble.
     */
    private val sCustomSourceSeen =
        java.util.Collections.synchronizedSet(mutableSetOf<CustomDriveScale.Setting>())

    private fun logCustomSource(
        setting: CustomDriveScale.Setting, retenue: String, direct: Int?, bean: Int?
    ) {
        if (!sCustomSourceSeen.add(setting)) return
        AppLogger.i(CUSTOM_TAG, "SOURCE $setting : voie $retenue retenue — " +
            "directe=${direct ?: "muette"} · instantané=${bean ?: "n/a"} (${customFamily()})")
    }

    /** Puissance du mode Personnalisé. [index] : 0=Éco, 1=Normal, 2=Sport. */
    fun setCustomPower(index: Int): Boolean = setCustom(CustomDriveScale.Setting.POWER, index)

    /** Direction du mode Personnalisé. [index] : 0=Confort, 1=Normal, 2=Sport. */
    fun setCustomSteering(index: Int): Boolean = setCustom(CustomDriveScale.Setting.STEERING, index)

    /** Force exercée sur la pédale. [index] : 0=Confort, 1=Normal, 2=Sport. */
    fun setCustomPedal(index: Int): Boolean = setCustom(CustomDriveScale.Setting.PEDAL, index)

    /**
     * Lectures des trois réglages.
     *
     * Le garde-fou n'a pas changé d'esprit — pas de bouton sans effet — mais il se règle sur la
     * RÉPONSE du véhicule et non sur la valeur : une voiture qui répond hors barème garde sa
     * ligne, simplement sans rien de surligné. Sur SWI68/165 la position vient du calculateur
     * d'aide à la conduite et peut manquer à l'ouverture de l'écran ; masquer la ligne pour
     * autant privait le conducteur d'un réglage qui, lui, s'écrit sans problème.
     */
    fun getCustomPower(): CustomSetting = getCustom(CustomDriveScale.Setting.POWER)

    fun getCustomSteering(): CustomSetting = getCustom(CustomDriveScale.Setting.STEERING)

    fun getCustomPedal(): CustomSetting = getCustom(CustomDriveScale.Setting.PEDAL)

    // ── Sonde du mode Personnalisé ────────────────────────────────────────────
    private const val CUSTOM_TAG = "MG4_CUSTOM"
    private const val CUSTOM_PROBE_THROTTLE_MS = 30_000L
    @Volatile private var sCustomProbeMs = 0L

    /**
     * Relève les valeurs BRUTES des trois réglages par toutes les voies du firmware, pour vérifier
     * l'échelle retenue ([CustomDriveScale]) — surtout sur SWI68/165 où elle est supposée.
     * Limitée à une fois toutes les 30 s : l'écran réessaie toutes les 3 s quand rien n'est lisible.
     */
    fun probeCustomDrive(origin: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - sCustomProbeMs < CUSTOM_PROBE_THROTTLE_MS) return
        sCustomProbeMs = now
        val family = customFamily()
        AppLogger.i(CUSTOM_TAG, "SONDE [$origin] firmware=${FirmwareInfo.getGeneration()} famille=$family " +
            "vsm=${sVsm != null} vpm=${sVpm != null} cpm=${sCarPropertyManager != null}")
        // Le mode de conduite commande l'affichage de toute la carte : illisible, rien ne s'ouvre.
        AppLogger.i(CUSTOM_TAG, "SONDE [$origin] mode de conduite : " +
            "CPM 0x${PROP_DRIVE_MODE.toString(16)}=${getIntPropertyCPM(PROP_DRIVE_MODE, AREA_GLOBAL)} · " +
            "${driveModeGetter()}=${callVsm(driveModeGetter()) ?: "muet"} " +
            "→ ${getDriveMode()?.label ?: "illisible"}")
        CustomDriveScale.Setting.entries.forEach { setting ->
            val voies = mutableListOf<String>()
            val getter = customMethod(setting, write = false)
            getter?.let { m -> voies += "$m=${callVsm(m) ?: "null"}" }
            if (family == CustomDriveScale.Family.VSM_68)
                voies += "bean.$getter=${customFromBean(getter) ?: "null"}"
            if (sVpm != null) voies += "VPM 0x${customVpmProperty(setting).toString(16)}=${getIntPropertyVpm(customVpmProperty(setting))}"
            val aad = when (setting) {
                CustomDriveScale.Setting.POWER    -> AAD_CUSTOM_POWER
                CustomDriveScale.Setting.STEERING -> AAD_CUSTOM_STEERING
                CustomDriveScale.Setting.PEDAL    -> AAD_CUSTOM_PEDAL
            }
            voies += "CPM 0x${aad.toString(16)}@global=${getIntPropertyCPM(aad, AREA_GLOBAL)} @0=${getIntPropertyCPM(aad, 0)}"
            AppLogger.i(CUSTOM_TAG, "SONDE [$origin] $setting : ${voies.joinToString(" · ")} " +
                "→ état retenu=${getCustom(setting)}")
        }
    }

    fun setRegenLevel(level: RegenLevel): Boolean {
        if (logEnabled) AppLogger.i(TAG, "setRegenLevel → ${level.label} (${level.value})")
        return if (level == RegenLevel.ONE_PEDAL) {
            if (setOnePedal(true)) return true
            // Repli : les deux voies, comme avant ; réussi si l'une a réussi (2026-11-14).
            val cpm = setIntPropertyCPM(PROP_REGEN_LEVEL, AREA_GLOBAL, level.value)
            val binder = binderTransact(sVehicleBinder, DESCRIPTOR_VEHICLE, TX_SET_REGEN_LEVEL, level.value)
            cpm || binder
        } else {
            setOnePedal(false)
            setIntPropertyCPM(PROP_REGEN_LEVEL, AREA_GLOBAL, level.value) ||
                binderTransact(sVehicleBinder, DESCRIPTOR_VEHICLE, TX_SET_REGEN_LEVEL, level.value)
        }
    }

    /**
     * One Pedal actif ? (issue #226, 2026-11-08) Deux voies : le niveau de régénération à 6 (ce que
     * SWI133 rend) OU la propriété One Pedal elle-même à 1 — celle où l'on écrit pour l'activer —
     * pour un firmware qui ne passerait pas le niveau à 6. `null` si aucune n'est lisible.
     */
    fun isOnePedalOn(): Boolean? {
        val niveau = getRegenLevel()
        val propre = runCatching {
            val cpm = sCarPropertyManager ?: return@runCatching null
            cpm.javaClass.getMethod("getIntProperty", Int::class.java, Int::class.java)
                .invoke(cpm, PROP_ONE_PEDAL, AREA_GLOBAL) as? Int
        }.getOrNull()
        if (niveau == null && propre == null) return null
        return niveau == RegenLevel.ONE_PEDAL || propre == 1
    }

    fun setOnePedal(enabled: Boolean): Boolean {
        if (logEnabled) AppLogger.i(TAG, "setOnePedal → ${if (enabled) "On" else "Off"}")
        // MG4Control coupe One Pedal (autre niveau de régénération, raccourci, automatisation,
        // réglage rapide…) : la vérification du profil ne doit pas le remettre (issue #277).
        if (!enabled) com.mg4.control.profile.OnePedalGuard.disarm("One Pedal coupé par MG4Control")
        val intVal = if (enabled) 1 else 0
        val ok = setIntPropertyCPM(PROP_ONE_PEDAL, AREA_GLOBAL, intVal)
        if (!ok) binderTransact(sVehicleBinder, DESCRIPTOR_VEHICLE, TX_SET_ONE_PEDAL, intVal)
        return ok
    }

    fun getSeatHeatLeft(): Int  = seatHeat(PROP_SEAT_HEAT_L).coerceAtLeast(0)
    fun getSeatHeatRight(): Int = seatHeat(PROP_SEAT_HEAT_R).coerceAtLeast(0)
    fun isSteeringHeatOn(): Boolean = getIntPropertyHvac(PROP_STEERING_HEAT, AREA_HVAC) > 0

    /**
     * Variantes nullables des lectures de chauffage : `null` = propriété ILLISIBLE, ce qui n'est
     * PAS « éteint ».
     *
     * Les trois lectures ci-dessus écrasent cette distinction — `coerceAtLeast(0)` et `> 0`
     * transforment le -1 d'échec de [getIntPropertyHvac] en 0/false. C'est sans conséquence pour
     * l'affichage, mais ça casse le cycle de l'API externe : partir d'un 0 supposé alors que la
     * propriété est muette produirait un cycle bloqué à 1, et si le siège est réellement à 3
     * l'utilisateur appuie pour monter et voit la valeur descendre.
     */
    fun getSeatHeatLeftOrNull(): Int? = seatHeat(PROP_SEAT_HEAT_L).takeIf { it >= 0 }

    fun getSeatHeatRightOrNull(): Int? = seatHeat(PROP_SEAT_HEAT_R).takeIf { it >= 0 }

    /** Niveau à montrer : sur un siège sans niveaux (SWI69), allumé vaut le maximum. */
    private fun seatHeat(propId: Int): Int =
        SeatHeat.shown(getIntPropertyHvac(propId, AREA_HVAC), FirmwareInfo.seatHeatOnOff())

    fun getSteeringHeatOrNull(): Boolean? =
        getIntPropertyHvac(PROP_STEERING_HEAT, AREA_HVAC).takeIf { it >= 0 }?.let { it > 0 }

    /**
     * Mode de conduite courant, `null` s'il reste illisible.
     *
     * Deux voies dans cet ordre : la propriété véhicule (la seule disponible sur SWI133), puis
     * la méthode du SDK — celle qu'emploie l'écran d'origine sur les firmwares à
     * VehicleSettingManager (SWI68/165) et CarVehicleSettingClient (A9). Une valeur hors barème
     * n'est plus repliée sur « Normal » : ce repli silencieux faisait croire que la voiture
     * n'était jamais en mode Personnalisé, et la carte des trois réglages restait masquée.
     */
    fun getDriveMode(): DriveMode? {
        val rawCpm = getIntPropertyCPM(PROP_DRIVE_MODE, AREA_GLOBAL)
        DriveMode.fromValueOrNull(rawCpm)?.let {
            logDriveModeSource("propriété", rawCpm, null)
            return it
        }
        val rawSdk = (callVsm(driveModeGetter()) as? Int)
        val mode = rawSdk?.let { DriveMode.fromValueOrNull(it) }
        if (mode != null) logDriveModeSource("SDK ${driveModeGetter()}", rawCpm, rawSdk)
        else if (logEnabled)
            AppLogger.d(TAG, "  mode de conduite illisible : CPM=$rawCpm " +
                "${driveModeGetter()}=${rawSdk ?: "muet"}")
        return mode
    }

    /** Idem pour le mode de conduite : une ligne au premier succès, puis silence. */
    private val sDriveModeSourceLogged = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun logDriveModeSource(retenue: String, rawCpm: Int, rawSdk: Int?) {
        if (sDriveModeSourceLogged.getAndSet(true)) return
        AppLogger.i(CUSTOM_TAG, "SOURCE mode de conduite : voie $retenue retenue — " +
            "CPM 0x${PROP_DRIVE_MODE.toString(16)}=$rawCpm · ${driveModeGetter()}=${rawSdk ?: "non interrogé"}")
    }

    /** Méthode du SDK qui rend le mode de conduite (l'A9 la nomme autrement). */
    private fun driveModeGetter(): String =
        if (customFamily() == CustomDriveScale.Family.A9) "getDrivingMode" else "getDriveMode"

    fun getRegenLevel(): RegenLevel? {
        val cpm = sCarPropertyManager ?: return null
        return try {
            val raw = (cpm.javaClass
                .getMethod("getIntProperty", Int::class.java, Int::class.java)
                .invoke(cpm, PROP_REGEN_LEVEL, AREA_GLOBAL) as? Int) ?: return null
            RegenLevel.fromValue(raw)
        } catch (_: Exception) { null }
    }

    fun setSeatHeatLeft(level: Int): Boolean {
        if (logEnabled) AppLogger.i(TAG, "setSeatHeatLeft → $level")
        return setHvacLevelWithToggle(PROP_SEAT_HEAT_L, AREA_HVAC, level)
    }

    fun setSeatHeatRight(level: Int): Boolean {
        if (logEnabled) AppLogger.i(TAG, "setSeatHeatRight → $level")
        return setHvacLevelWithToggle(PROP_SEAT_HEAT_R, AREA_HVAC, level)
    }

    /** Siège chauffant gauche : niveau suivant (éteint → 3 → 2 → 1 → éteint), en UN cran. */
    fun stepSeatHeatLeft(): Boolean {
        if (logEnabled) AppLogger.i(TAG, "stepSeatHeatLeft → un cran")
        return stepHvacLevel(PROP_SEAT_HEAT_L, AREA_HVAC)
    }

    /** Siège chauffant droit : niveau suivant, en UN cran. */
    fun stepSeatHeatRight(): Boolean {
        if (logEnabled) AppLogger.i(TAG, "stepSeatHeatRight → un cran")
        return stepHvacLevel(PROP_SEAT_HEAT_R, AREA_HVAC)
    }

    fun setSteeringHeat(on: Boolean): Boolean {
        if (logEnabled) AppLogger.i(TAG, "setSteeringHeat → $on")
        val current = getIntPropertyHvac(PROP_STEERING_HEAT, AREA_HVAC)
        if ((current > 0) == on) return true
        // Send a single click and wait for state confirmation (avoids on/off oscillation)
        setIntPropertyHvac(PROP_STEERING_HEAT, AREA_HVAC, 1)
        val deadline = System.currentTimeMillis() + 2_000L
        while (System.currentTimeMillis() < deadline) {
            try { Thread.sleep(300) } catch (_: InterruptedException) {}
            if ((getIntPropertyHvac(PROP_STEERING_HEAT, AREA_HVAC) > 0) == on) return true
        }
        return false
    }

    // -------------------------------------------------------------------------
    // ADAS API (Katman4)
    // -------------------------------------------------------------------------

    fun isOverspeedAlarmOn(): Boolean {
        if (FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132) {
            // Priorité VSM (CarVehicleSettingClient) — confirmé dans smali SWI132
            // getOverSpeedSoundMode() : 0=OFF, 1/2/3=ON
            val vsm = callVsm("getOverSpeedSoundMode") as? Int
            if (vsm != null) {
                AppLogger.d(TAG, "  SWI132 overspeed GET via VSM → $vsm")
                return vsm > 0
            }
            return swi132BinderGet(VSM132_TX_GET_OVERSPEED) == 1
        }
        return getIntPropertyVpm(PROP_OVERSPEED_ALARM) > 0
    }

    fun setOverspeedAlarm(on: Boolean): Boolean {
        if (logEnabled) AppLogger.i(TAG, "setOverspeedAlarm → $on")
        if (FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132) {
            // Essai 1 : CarVehicleSettingClient — setOverSpeedSoundMode(I)V est une méthode void ;
            // callVsmVoid() détecte le succès même quand invoke() retourne null (comportement normal).
            if (callVsmVoid("setOverSpeedSoundMode", if (on) 1 else 0)) {
                AppLogger.i(TAG, "  SWI132 overspeed → VSM OK")
                return true
            }
            AppLogger.w(TAG, "  SWI132 overspeed: VSM failed — essai binder")
            // Essai 2 : binder direct (TX 0x128, bloqué SELinux sur certains builds)
            if (swi132BinderSet(VSM132_TX_OVERSPEED_SOUND, if (on) 1 else 0)) return true
            AppLogger.w(TAG, "  SWI132 overspeed: tous les paths ont échoué")
            return false
        }
        // SWI133 : l'écran Réglages d'origine écrit cette alerte en « Recovery » (valeur mémorisée et
        // renvoyée par la voiture) ; une écriture simple laissait la valeur mémorisée à ON, que la
        // voiture remettait ensuite (2026-11-21 : survitesse relue ON après le profil).
        if (FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI133)
            return setIntPropertyVpmRecovery(PROP_OVERSPEED_ALARM, if (on) 1 else 0)
        return setIntPropertyVpm(PROP_OVERSPEED_ALARM, if (on) 1 else 0)
    }

    fun isSpeedLimitToneOn(): Boolean {
        if (FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132) {
            // getSpeedLimitSoundMode() : 0=OFF, valeur positive=ON
            val vsm = callVsm("getSpeedLimitSoundMode") as? Int
            if (vsm != null) {
                AppLogger.d(TAG, "  SWI132 speedLimit GET via VSM → $vsm")
                return vsm > 0
            }
            return swi132BinderGet(VSM132_TX_GET_SPEED_LIMIT) == 1
        }
        return getIntPropertyVpm(PROP_SPEED_LIMIT_TONE) > 0
    }

    fun setSpeedLimitTone(on: Boolean): Boolean {
        if (logEnabled) AppLogger.i(TAG, "setSpeedLimitTone → $on")
        if (FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132) {
            // Essai 1 : CarVehicleSettingClient — setSpeedLimitSoundMode(I)V (méthode void)
            if (callVsmVoid("setSpeedLimitSoundMode", if (on) 1 else 0)) {
                AppLogger.i(TAG, "  SWI132 speedLimit → VSM OK")
                return true
            }
            AppLogger.w(TAG, "  SWI132 speedLimit: VSM failed — essai binder")
            // Essai 2 : binder direct (TX 0x12a)
            if (swi132BinderSet(VSM132_TX_SPEED_LIMIT, if (on) 1 else 0)) return true
            AppLogger.w(TAG, "  SWI132 speedLimit: tous les paths ont échoué")
            return false
        }
        // SWI133 : même écriture « Recovery » que l'écran d'origine (voir setOverspeedAlarm).
        if (FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI133)
            return setIntPropertyVpmRecovery(PROP_SPEED_LIMIT_TONE, if (on) 1 else 0)
        return setIntPropertyVpm(PROP_SPEED_LIMIT_TONE, if (on) 1 else 0)
    }

    /** Returns 0–4 (Off/Limiteur/Auto/ACC/ICA), or -1 if Katman4 not ready. */
    fun getMixedIntelligentDrive(): Int = getMixIntProperty(PROP_MIX_INTELLIGENT_DRIVE)
    fun setMixedIntelligentDrive(value: Int): Boolean {
        if (logEnabled) AppLogger.i(TAG, "setMixedIntelligentDrive → $value")
        // Primary: setMixProperty (smali-accurate). Fallback: setIntProperty if method missing.
        if (setMixIntProperty(PROP_MIX_INTELLIGENT_DRIVE, value)) return true
        return setIntPropertyVpm(PROP_MIX_INTELLIGENT_DRIVE, value)
    }

    // ── SWI68 / SWI69 ADAS API — VehicleSettingManager (noms de méthodes différents) ──

    /**
     * Retourne le mode ACC/TJA actuel (0x4=Off, 0x1=ACC, 0x2=TJA), ou -1 si pas prêt.
     * SWI68/SWI165 : getAccTjaMode()   SWI69/SWI131/SWI132 : getAccTjaState()
     */
    fun getAccTjaMode(): Int {
        val useNewApi = FirmwareInfo.isNewGenVsm() || FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132
        val method = if (useNewApi) "getAccTjaState" else "getAccTjaMode"
        return (callVsm(method) as? Int) ?: -1
    }

    /** SWI68/SWI165 : setAccTjaMode(I)V   SWI69/SWI131/SWI132 : setAccTjaState(I)V — void */
    fun setAccTjaMode(mode: Int): Boolean {
        val useNewApi = FirmwareInfo.isNewGenVsm() || FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132
        val method = if (useNewApi) "setAccTjaState" else "setAccTjaMode"
        if (logEnabled) AppLogger.i(TAG, "$method → 0x${mode.toString(16)}")
        return callVsmVoid(method, mode)   // void method — callVsmVoid évite le faux-négatif
    }

    /**
     * Limiteur de vitesse — API unifiée pour tous les firmwares VSM.
     * Le limiteur est un réglage INDÉPENDANT du mode ACC/TJA, avec les mêmes valeurs partout
     * (0=Désactivé, 2=Manuel, 3=Intelligent — vérifié dans le smali de chaque firmware),
     * seul le nom de méthode binder diffère :
     *   SWI132/SWI131/SWI69 : getSasMode/setSasMode        (CarVehicleSettingClient)
     *   SWI68/SWI165        : getSpeedAsstMode/setSpeedAsstMode (VehicleSettingManager)
     */
    private fun useSasApi(): Boolean =
        FirmwareInfo.isNewGenVsm() || FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132

    /** Lit le mode du limiteur de vitesse. Retourne 0/2/3, ou -1 si indisponible. */
    fun getSpeedLimiterMode(): Int {
        val method = if (useSasApi()) "getSasMode" else "getSpeedAsstMode"
        return (callVsm(method) as? Int) ?: -1
    }

    /** Configure le mode du limiteur de vitesse. 0=Désactivé, 2=Manuel, 3=Intelligent. */
    fun setSpeedLimiterMode(mode: Int): Boolean {
        val method = if (useSasApi()) "setSasMode" else "setSpeedAsstMode"
        if (logEnabled) AppLogger.i(TAG, "$method → $mode")
        return callVsmVoid(method, mode)
    }

    /**
     * SWI68/SWI165 : getLaneKeepingWarningSound() — 2=ON / 1=OFF.
     * A9 (SWI69/SWI131/SWI132, SWI173) : getLasWarningSound() — **1=ON / 0=OFF**.
     *
     * Encodage A9 corrigé le 2026-11-05 (issue #216) : l'appli d'origine des quatre firmwares
     * (`EhMgPilotFragment.onLasSoundChanged`) coche l'interrupteur quand la valeur vaut 1, et
     * envoie la case telle quelle (1/0). Avec l'ancien 2/1, « coupé » écrivait 1 = ACTIVÉ, l'état
     * se lisait toujours coupé, et « activé » (2) levait une exception (vu sur SWI173).
     */
    fun isSoundWarningOn(): Boolean = laneSound() == true

    fun setSoundWarning(on: Boolean): Boolean = setLaneSound(on)

    /** Avertissement sonore du maintien de voie ; `null` = indisponible ou illisible. */
    fun laneSound(): Boolean? = laneRead("getLaneKeepingWarningSound", "getLasWarningSound", TX_LANE_GET_SOUND)

    /** Vibration du volant, même maintien de voie (issue #345). */
    fun laneVibration(): Boolean? = laneRead("getLaneKeepingVibration", "getLasWarningVibration", TX_LANE_GET_VIBRATION)

    /** Le mode d'assistance actuel propose-t-il le son et la vibration ? Même règle que la voiture. */
    fun laneWarningsOffered(): Boolean = LaneWarnings.offered(FirmwareInfo.getGeneration(), getElkMode())

    /**
     * Raccourcis, tuiles, automatisations, informations : l'état tant que la voiture propose le réglage,
     * `null` sinon — il n'existe alors pas, même si une ancienne valeur se lit encore.
     */
    fun offeredLaneSound(): Boolean? = if (laneWarningsOffered()) laneSound() else null
    fun offeredLaneVibration(): Boolean? = if (laneWarningsOffered()) laneVibration() else null
    /** Écrit seulement si la voiture propose le réglage ; faux sinon. */
    fun setOfferedLaneSound(on: Boolean): Boolean = offeredLaneSound() != null && setLaneSound(on)
    fun setOfferedLaneVibration(on: Boolean): Boolean = offeredLaneVibration() != null && setLaneVibration(on)

    fun setLaneSound(on: Boolean): Boolean {
        // Un choix explicite remplace la valeur que setTsrMode gardait pour la remettre.
        sAppContext?.getSharedPreferences("mg4_settings", 0)?.edit()?.remove(KEY_TSR_SAVED_SOUND)?.apply()
        return laneWrite("setLaneKeepingWarningSound", "setLasWarningSound", TX_LANE_SET_SOUND, on)
    }

    fun setLaneVibration(on: Boolean): Boolean =
        laneWrite("setLaneKeepingVibration", "setLasWarningVibration", TX_LANE_SET_VIBRATION, on)

    /** Même aiguillage que [getElkMode] ; les codes sont dans [LaneWarnings]. */
    private fun laneRead(ancien: String, a9: String, tx: Int): Boolean? {
        val gen = FirmwareInfo.getGeneration()
        val brut = when {
            !FirmwareInfo.isVsmBased() -> (callVsm133(ancien) as? Int) ?: elkBinderGet(tx)
            FirmwareInfo.isNewGenVsm() || gen == FirmwareInfo.Gen.SWI132 -> callVsm(a9) as? Int
            else -> callVsm(ancien) as? Int
        }
        if (logEnabled) AppLogger.d(TAG, "  $ancien → $brut")
        return LaneWarnings.state(gen, brut)
    }

    private fun laneWrite(ancien: String, a9: String, tx: Int, on: Boolean): Boolean {
        val gen = FirmwareInfo.getGeneration()
        val v = LaneWarnings.code(gen, on)
        val ok = when {
            !FirmwareInfo.isVsmBased() -> {
                val vsm = sVsm133
                if (!VehicleWriteGate.allow("VSM133 $ancien")) false
                else if (vsm == null) elkBinderSet(tx, v)
                else runCatching { vsm.javaClass.getMethod(ancien, Int::class.javaPrimitiveType).invoke(vsm, v) }
                    .onFailure { AppLogger.w(TAG, "  SWI133/VSM: $ancien($v) exc: ${(it.cause ?: it).message}") }.isSuccess
            }
            FirmwareInfo.isNewGenVsm() || gen == FirmwareInfo.Gen.SWI132 -> callVsmVoid(a9, v)
            else -> callVsmVoid(ancien, v)
        }
        AppLogger.i(TAG, "  $ancien ${if (on) "ON" else "OFF"} ($v) → $ok")
        return ok
    }

    // ── AEB — Système anti-collision avant ──────────────────────────────────

    /**
     * Retourne true si le système anti-collision avant est activé.
     * SWI133          : lit PROP_AEB_SWITCH (2=ON, 1=OFF) via CarPropertyManager.
     * SWI68 / SWI165  : getFcwAlarmMode() == 2  (FCW_ALARM_ON=2, FCW_ALARM_OFF=1)
     *                   Vérifié dans SafeSettingsRepository SWI165 — même API que SWI68.
     * SWI69 / SWI131  : getFcwState() — 1=DÉSACTIVÉ, 2=ACTIVÉ
     */
    fun isAebEnabled(): Boolean {
        return when {
            // SWI69 / SWI131 / SWI132 — CarVehicleSettingClient : getFcwState() (1=OFF, 2=ON)
            FirmwareInfo.isNewGenVsm() || FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132 ->
                (callVsm("getFcwState") as? Int) == 2
            FirmwareInfo.isVsmBased()  -> (callVsm("getFcwAlarmMode") as? Int) == 2  // SWI68 / SWI165
            else                       -> getIntPropertyCPM(PROP_AEB_SWITCH, AREA_GLOBAL) == 0x2  // SWI133
        }
    }

    fun setAebEnabled(on: Boolean): Boolean {
        if (logEnabled) AppLogger.i(TAG, "setAebEnabled → $on")
        return when {
            // SWI69 / SWI131 / SWI132 — CarVehicleSettingClient (même API)
            // setFcwState(I)V et setFcwAutoBrakeMode(I)V sont des méthodes VOID →
            // callVsmVoid() est utilisé pour éviter le faux-négatif de callVsm() != null.
            FirmwareInfo.isNewGenVsm() || FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132 -> {
                // OFF : setFcwState(1) + setFcwAutoBrakeMode(1) + setFcwSensitivity(0)
                // ON  : setFcwState(2) + setFcwAutoBrakeMode(curMode)
                // Le launcher conditionne son affichage à fcwState==1 AND autoBreakState==1
                // → sans setFcwAutoBrakeMode, son switch reste ON même quand l'AEB est désactivé
                if (on) {
                    val sOk = callVsmVoid("setFcwState", 2)
                    val curMode = (callVsm("getFcwAutoBrakeMode") as? Int) ?: 1
                    val mOk = callVsmVoid("setFcwAutoBrakeMode", curMode)
                    sOk || mOk
                } else {
                    callVsmVoid("setFcwState", 1)
                    callVsmVoid("setFcwAutoBrakeMode", 1)
                    callVsmVoid("setFcwSensitivity", 0)
                }
            }
            FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI68 ||
            FirmwareInfo.isSWI165() -> {
                // SWI68 / SWI165 : setFcwAlarmMode(2=ON / 1=OFF) + setFcwAutoBrakeMode(1) si OFF
                // Vérifié dans SafeSettingsRepository SWI165 — même API que SWI68,
                // setAutoEmergencyBraking() n'est jamais utilisé par l'app officielle.
                // setFcwAlarmMode(I)V et setFcwAutoBrakeMode(I)V sont void → callVsmVoid()
                if (on) callVsmVoid("setFcwAlarmMode", 2)
                else { callVsmVoid("setFcwAlarmMode", 1) or callVsmVoid("setFcwAutoBrakeMode", 1) }
            }
            else -> setIntPropertyCPM(PROP_AEB_SWITCH, AREA_GLOBAL, if (on) 0x2 else 0x1)
        }
    }

    /**
     * Retourne le mode AEB courant (1=Alerte, 2=Alerte+Freinage), ou -1 si pas prêt.
     * SWI133          : PROP_AEB_MODE (0x302000b) via VehiclePropertyManager.
     * SWI68/SWI69/SWI131 : getFcwAutoBrakeMode() (1=Alerte, 2=Alerte+Freinage).
     */
    fun getAebMode(): Int {
        return if (FirmwareInfo.isVsmBased()) {
            (callVsm("getFcwAutoBrakeMode") as? Int) ?: AebMode.ALARM
        } else {
            val raw = getIntPropertyVpm(PROP_AEB_MODE)
            if (raw < 1) -1 else raw
        }
    }

    fun setAebMode(mode: Int): Boolean {
        if (logEnabled) AppLogger.i(TAG, "setAebMode → $mode")
        return when {
            // SWI69 / SWI131 / SWI132 — CarVehicleSettingClient : fixer mode puis activer
            // setFcwAutoBrakeMode(I)V et setFcwState(I)V sont void → callVsmVoid()
            FirmwareInfo.isNewGenVsm() || FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132 -> {
                // L'ordre : 1) fixer le mode, 2) activer (commit le mode).
                val modeVal = if (mode == AebMode.ALARM_BRAKE) 2 else 1
                val mOk = callVsmVoid("setFcwAutoBrakeMode", modeVal)
                val sOk = callVsmVoid("setFcwState", 2)
                mOk || sOk
            }
            FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI68 ||
            FirmwareInfo.isSWI165() -> {
                // SWI68 / SWI165 : setFcwAutoBrakeMode uniquement (1=Alerte, 2=Alerte+Freinage).
                // Méthode void (vérifié dans system-SWI68 et le service SWI165) : juger sur la valeur
                // rendue la notait toujours en échec (journal de l'issue #289, 2026-12-16).
                callVsmVoid("setFcwAutoBrakeMode", if (mode == AebMode.ALARM_BRAKE) 2 else 1)
            }
            else -> {
                // SWI133 smali exact
                if (mode == AebMode.ALARM_BRAKE) {
                    val r1 = setIntPropertyVpmRecovery(PROP_AEB_SYS_MODE, AebMode.ALARM_BRAKE)
                    val r2 = setIntPropertyVpmRecovery(PROP_AEB_MODE, AebMode.ALARM_BRAKE)
                    r1 || r2
                } else {
                    setIntPropertyVpmRecovery(PROP_AEB_MODE, AebMode.ALARM)
                }
            }
        }
    }

    /**
     * Retourne la sensibilité AEB courante (1=Faible, 2=Standard, 3=Élevé), ou -1 si pas prêt.
     * SWI133         : PROP_AEB_SENSITIVITY (0x302000e, VPM)
     * SWI68/SWI165   : VehicleSettingManager.getFcwSensitivity()
     * SWI69/SWI131   : CarVehicleSettingClient.getFcwSensitivity()
     */
    fun getAebSensitivity(): Int {
        return if (FirmwareInfo.isVsmBased()) {
            (callVsm("getFcwSensitivity") as? Int)?.takeIf { it > 0 } ?: -1
        } else {
            val raw = getIntPropertyVpm(PROP_AEB_SENSITIVITY)
            if (raw < 1) -1 else raw
        }
    }

    /**
     * Définit la sensibilité AEB (1=Faible, 2=Standard, 3=Élevé).
     * SWI133         : PROP_AEB_SENSITIVITY (0x302000e, VPM)
     * SWI68/SWI165   : VehicleSettingManager.setFcwSensitivity(I)
     * SWI69/SWI131   : CarVehicleSettingClient.setFcwSensitivity(I)
     */
    fun setAebSensitivity(level: Int): Boolean {
        // setFcwSensitivity(I)V est void → callVsmVoid() pour éviter le faux-négatif
        return if (FirmwareInfo.isVsmBased()) {
            AppLogger.i(TAG, "  AEB SET sensitivity=$level via VSM")
            callVsmVoid("setFcwSensitivity", level)
        } else {
            AppLogger.i(TAG, "  AEB SET sensitivity=$level via VPM")
            setIntPropertyVpmRecovery(PROP_AEB_SENSITIVITY, level)
        }
    }

    // -------------------------------------------------------------------------
    // Somnolence (DMS), sensibilité de son alerte, et ESC — SWI133 uniquement
    //
    // Décodé du smali de com.saicmotor.hmi.vehiclesettings, classe VehiclePropertyID :
    //   ID_AAD_UDW_MAIN_SWITCH             0x3010005   1=OFF, 2=ON, 0=OFF
    //   ID_AAD_UDW_ALARM_TONE_SENSITIVITY  0x3010007   1=Faible, 2=Moyen, 3=Élevé
    //   ID_ZONED_VEHICLE_ESP               0x4020003   lecture 0=OFF, 1=ON, 2=indisponible (#289)
    //
    // UDW = « Unfit Driver Warning » : la sensibilité appartient bien à la somnolence et non au
    // FCW — le handler d'origine s'appelle unsteadyDrivingWarningSenOnClick.
    //
    // Les autres firmwares exposent les mêmes réglages par d'autres voies, non câblées tant que
    // SWI133 n'est pas validé sur véhicule :
    //   SWI68/165     : setEspSwitch / setUnsteadyDrivingWarning / setUnsteadyDrivingWarningSen
    //   A9 69/131/132 : transactions 0x54 (ESC, nommé « Eps »), 0x90 (DMS), 0x96 (sensibilité)
    // -------------------------------------------------------------------------

    // ⚠️ 0x3010005 (UDW_MAIN_SWITCH) et NON 0x3010001 (DMS_SWITCH). Les deux existent et
    // portent des libelles voisins : DMS_SWITCH pilote la surveillance par CAMERA
    // ("Avertisseur de somnolence du conducteur"), UDW_MAIN_SWITCH l'avertissement de
    // somnolence de la capture ecran. Ecrire sur DMS_SWITCH n'avait aucun effet visible.
    // Coherence a verifier a l'avenir : le commutateur et sa sensibilite doivent appartenir
    // a la MEME famille (ici UDW_*), sinon c'est qu'on a melange deux reglages.
    private const val PROP_UDW_MAIN_SWITCH = 0x3010005
    private const val PROP_DMS_SENSITIVITY = 0x3010007
    private const val PROP_ESC             = 0x4020003

    private const val DMS_OFF = 1
    private const val DMS_ON  = 2

    /** Sensibilité de l'alerte de somnolence — mêmes paliers que la sensibilité AEB. */
    object DrowsinessSensitivity {
        const val LOW    = 1
        const val MEDIUM = 2
        const val HIGH   = 3
    }

    /**
     * Vrai si ce firmware expose somnolence et ESC par la voie câblée ici (propriétés VPM).
     *
     * Volontairement restreint à SWI133 : ces IDs n'existent QUE sur cette génération — vérifié,
     * ils sont absents du smali SWI68/165 (méthodes nommées) et d'A9 (transactions binder).
     * Élargir la condition sans câbler ces voies ferait échouer les écritures en silence.
     */
    fun hasDrowsinessAndEsc(): Boolean =
        FirmwareInfo.getGeneration() != FirmwareInfo.Gen.UNKNOWN

    /**
     * Vrai si ce firmware passe par carapi (A9). Les noms de méthodes y diffèrent de l'old-SDK.
     *
     * ⚠️ Ne PAS utiliser `FirmwareInfo.isNewGenVsm()` ici : il ne couvre que SWI69 et SWI131,
     * il laisse SWI132 de côté alors que c'est bien un A9. Même triplet que isClimateA9().
     */
    private fun isA9Vsm(): Boolean {
        val gen = FirmwareInfo.getGeneration()
        return gen == FirmwareInfo.Gen.SWI69 || gen == FirmwareInfo.Gen.SWI131 ||
               gen == FirmwareInfo.Gen.SWI132
    }

    // Noms de méthodes sur sVsm. Le commutateur et sa sensibilité viennent TOUJOURS de la même
    // famille (UDW) : c'est la règle que la panne SWI133 a mise en évidence — un setDmsStatus
    // (surveillance caméra) à côté d'un setUdwSensitivity ne pilote pas le même réglage.
    // Codes de transaction A9 correspondants, consécutifs, ce qui confirme le regroupement :
    //   setUdwStatus 0x94 / get 0x95   setUdwSensitivityState 0x96 / get 0x97
    //   setDrivingEpsMode 0x54 / get 0x55   (ESC, nommé « Eps » et non « Esc »)
    private fun nUdwSet() = if (isA9Vsm()) "setUdwStatus"           else "setUnsteadyDrivingWarning"
    private fun nUdwGet() = if (isA9Vsm()) "getUdwStatus"           else "getUnsteadyDrivingWarning"
    private fun nSenSet() = if (isA9Vsm()) "setUdwSensitivityState" else "setUnsteadyDrivingWarningSen"
    private fun nSenGet() = if (isA9Vsm()) "getUdwSensitivityState" else "getUnsteadyDrivingWarningSen"
    private fun nEscSet() = if (isA9Vsm()) "setDrivingEpsMode"      else "setEspSwitch"
    private fun nEscGet() = if (isA9Vsm()) "getDrivingEpsMode"      else "getEspSwitch"

    /** Lecture brute du commutateur/sensibilité, quelle que soit la voie. -1 si illisible. */
    private fun readSafety(prop: Int, method: String): Int =
        if (FirmwareInfo.isVsmBased()) (callVsm(method) as? Int) ?: -1
        else getIntPropertyVpm(prop)

    private fun writeSafety(prop: Int, method: String, value: Int): Boolean =
        if (FirmwareInfo.isVsmBased()) callVsmVoid(method, value)
        else setIntPropertyVpmRecovery(prop, value)

    /**
     * Avertissement de somnolence : true=ON, false=OFF, null=illisible.
     *
     * ⚠️ La valeur **0** compte pour OFF, pas pour « illisible ». C'est ce que fait l'UI d'origine
     * (onDriverMonitorSysStatusChanged : 1→OFF, 2→ON, 0→OFF, autre→« value error »), et l'ignorer
     * renvoyait null sur un état parfaitement valide — donc aucun bouton allumé à l'écran.
     * Seul -1, la sentinelle d'échec de [getIntPropertyVpm], vaut réellement « illisible ».
     */
    fun isDrowsinessOn(): Boolean? {
        if (!hasDrowsinessAndEsc()) return null
        return when (readSafety(PROP_UDW_MAIN_SWITCH, nUdwGet())) {
            DMS_ON     -> true
            DMS_OFF, 0 -> false
            else       -> null
        }
    }

    fun setDrowsiness(on: Boolean): Boolean {
        if (!hasDrowsinessAndEsc()) return false
        val v = if (on) DMS_ON else DMS_OFF
        AppLogger.i(TAG, "  UDW SET switch=$v (${if (on) "ON" else "OFF"}) via ${nUdwSet()}")
        return writeSafety(PROP_UDW_MAIN_SWITCH, nUdwSet(), v)
    }

    /** Sensibilité de l'alerte somnolence (1=Faible, 2=Moyen, 3=Élevé), -1 si illisible. */
    fun getDrowsinessSensitivity(): Int {
        if (!hasDrowsinessAndEsc()) return -1
        val raw = readSafety(PROP_DMS_SENSITIVITY, nSenGet())
        return if (raw in 1..3) raw else -1
    }

    fun setDrowsinessSensitivity(level: Int): Boolean {
        if (!hasDrowsinessAndEsc() || level !in 1..3) return false
        AppLogger.i(TAG, "  UDW SET sensitivity=$level via ${nSenSet()}")
        return writeSafety(PROP_DMS_SENSITIVITY, nSenSet(), level)
    }

    /**
     * Lecture brute de l'ESC. Trois voies DIFFÉRENTES, et c'est le piège :
     *   • SWI133      : propriété VPM 0x4020003 ;
     *   • SWI68/165   : **VehicleControlManager**, pas le VehicleSettingManager — get/setEspSwitch
     *     n'existent que là. Les chercher sur sVsm échouait sans bruit, d'où un ESC inerte ;
     *   • A9          : CarVehicleSettingClient (setDrivingEpsMode), donc bien sVsm.
     */
    private fun readEscRaw(): Int = when {
        isA9Vsm()                 -> (callVsm(nEscGet()) as? Int) ?: -1
        FirmwareInfo.isVsmBased() -> (callVcontrol(nEscGet()) as? Int) ?: -1
        else                      -> getIntPropertyVpm(PROP_ESC)
    }

    private fun writeEscRaw(value: Int): Boolean = when {
        isA9Vsm()                 -> callVsmVoid(nEscSet(), value)
        FirmwareInfo.isVsmBased() -> callVcontrolVoid(nEscSet(), value)
        else                      -> setIntPropertyVpmRecovery(PROP_ESC, value)
    }

    /** ESC : true=ON, false=OFF, null=illisible ou indisponible — voir [escFromRaw]. */
    fun isEscOn(): Boolean? {
        if (!hasDrowsinessAndEsc()) return null
        return escFromRaw(readEscRaw())
    }

    /**
     * Valeur brute de l'ESC → état. Les 6 firmwares lisent la même propriété voiture
     * (VEHICLE_ESP 0x11403805, sans transformation) ; les écrans d'origine SWI133/68/165 font
     * 0 = décoché, 1 = coché, et **2 = interrupteur grisé, case inchangée** : l'ESC est
     * indisponible, PAS coupé (code SAIC relu le 2026-12-03, issue #289). Lire 2 comme OFF faisait
     * basculer — donc couper — un ESC actif.
     */
    internal fun escFromRaw(raw: Int): Boolean? = when (raw) {
        1    -> true
        0    -> false
        else -> null
    }

    /**
     * Attend que l'ESC soit disponible (lecture 0 ou 1), [maxMs] au plus, une lecture toutes les
     * [pasMs] : la valeur lue, ou `null` si l'ESC est resté indisponible ou si le contexte a changé.
     */
    internal suspend fun attendreEscDisponible(
        lire: () -> Int,
        contexteValide: () -> Boolean,
        maxMs: Long = ESC_DISPO_MAX_MS,
        pasMs: Long = ESC_DISPO_PAS_MS,
        pause: suspend (Long) -> Unit = { delay(it) },
    ): Int? {
        var ecoule = 0L
        while (true) {
            if (!contexteValide()) return null
            val v = lire()
            if (v == 0 || v == 1) return v
            if (ecoule >= maxMs) return null
            pause(pasMs)
            ecoule += pasMs
        }
    }

    private const val ESC_LECTURES = 3
    private const val ESC_INTERVALLE_MS = 300L
    private const val ESC_STABILISATION_MS = 600L
    private const val ESC_SWI133_REVEIL_MS = 5_000L
    private const val ESC_SWI133_INTERVALLE_MS = 500L
    // Première relecture à 600 ms, puis sept autres jusqu'à 4,1 s.
    private const val ESC_SWI133_RELECTURES = 8
    private val escMutex = Mutex()
    // Issue #289 : ESC indisponible (lecture 2) au moment du profil — on attend qu'il revienne.
    private const val ESC_DISPO_MAX_MS = 60_000L
    private const val ESC_DISPO_PAS_MS = 1_000L

    /**
     * ESC d'un profil, sur tous les firmwares depuis le 2026-11-25 (issue #277, SWI68 : ESC coupé au
     * démarrage à chaud — même cause que SWI133, corrigé le 2026-11-18). L'écriture est une bascule :
     * lue trop tôt, au réveil des calculateurs, la voiture peut annoncer un état transitoire et la
     * bascule couperait l'ESC. On attend donc le cycle RUN courant plus [ESC_SWI133_REVEIL_MS].
     * Un changement de contact invalide même une demande déjà en attente.
     *
     * [debutMs] : départ de l'application du profil (temps monotone), repli si ce firmware n'a
     * signalé aucun passage en RUN — l'allumage doit alors être relu en RUN.
     */
    internal suspend fun setProfileEsc(on: Boolean, debutMs: Long): Boolean {
        if (!hasDrowsinessAndEsc()) return false
        val reveil = lastVcmIgnition?.takeIf { it.state == CarIgnitionItem.RUN }
        val depuis = when {
            reveil != null -> reveil.elapsedMs
            lastVcmIgnition == null && getCurrentIgnitionState() == CarIgnitionItem.RUN -> {
                AppLogger.i(SAFE_TAG, "ESC profil : aucun passage en RUN signalé par ce firmware, repli sur le départ du profil")
                debutMs
            }
            else -> {
                AppLogger.i(SAFE_TAG, "ESC profil : attente d'un passage en RUN, aucune bascule")
                return false
            }
        }
        val attente = ESC_SWI133_REVEIL_MS - (SystemClock.elapsedRealtime() - depuis)
        if (attente > 0) {
            AppLogger.i(SAFE_TAG, "ESC profil : ${attente} ms restantes avant la première lecture")
            delay(attente)
        }
        val contexte = {
            lastVcmIgnition === reveil && !GarageMode.isOn(appContext()) &&
                getCurrentIgnitionState() == CarIgnitionItem.RUN
        }
        // Issue #289 : lecture 2 = ESC indisponible (pas coupé). On attend qu'il redevienne lisible
        // avant de décider ; sinon on n'écrit rien.
        val premiere = readEscRaw()
        if (premiere != 0 && premiere != 1) {
            AppLogger.i(SAFE_TAG, "ESC profil : indisponible (valeur brute $premiere), attente ${ESC_DISPO_MAX_MS / 1000} s au plus")
            val debutAttente = SystemClock.elapsedRealtime()
            val dispo = attendreEscDisponible({ readEscRaw() }, contexte)
            if (dispo == null) {
                AppLogger.w(SAFE_TAG, "ESC profil : toujours indisponible (valeur brute ${readEscRaw()}) ou contexte changé — aucune bascule")
                return false
            }
            AppLogger.i(SAFE_TAG, "ESC profil : disponible après ${SystemClock.elapsedRealtime() - debutAttente} ms (valeur brute $dispo)")
        }
        return setEscConfirmed(on, profil = true, contexteValide = contexte, avantBascule = {
            // Le conducteur peut déjà avoir quitté sa place de stationnement durant l'attente.
            // Vitesse illisible : le levier en P suffit.
            val vitesse = getVehicleSpeedKmh()
            val arret = vitesse == 0f || (vitesse == null && isVehicleInPark() == true)
            if (!arret) AppLogger.w(SAFE_TAG, "ESC profil : arrêt non confirmé (vitesse=$vitesse)")
            arret
        })
    }

    /** Renvoie une valeur uniquement si chaque lecture concorde, y compris la dernière. */
    internal fun escConfirme(lectures: List<Boolean?>): Boolean? {
        val premier = lectures.firstOrNull() ?: return null
        return premier.takeIf { lectures.all { lu -> lu == premier } }
    }

    /** Exige trois lectures concordantes pour décider si l'unique bascule est nécessaire. */
    /**
     * [profil] : lectures espacées de 500 ms et relecture longue (≈ 4 s) — le chemin des profils sur
     * tous les firmwares, et toutes les commandes sur SWI133, comme avant.
     */
    private suspend fun setEscConfirmed(
        on: Boolean,
        contexteValide: () -> Boolean,
        avantBascule: () -> Boolean = { true },
        profil: Boolean = false,
    ): Boolean = escMutex.withLock {
        val swi133 = profil || FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI133
        val intervalle = if (swi133) ESC_SWI133_INTERVALLE_MS else ESC_INTERVALLE_MS
        // Valeurs brutes gardées pour le journal (#289) : 0 = OFF, 1 = ON, 2 = indisponible.
        val brutes = ArrayList<Int>(ESC_LECTURES)
        repeat(ESC_LECTURES) { i ->
            if (i > 0) delay(intervalle)
            if (!contexteValide()) {
                AppLogger.w(SAFE_TAG, "ESC : contexte véhicule changé pendant les lectures")
                return@withLock false
            }
            brutes.add(readEscRaw())
        }
        val stable = escConfirme(brutes.map(::escFromRaw))
        if (stable == null) {
            AppLogger.w(SAFE_TAG, "ESC : lectures illisibles, indisponibles ou divergentes (brutes=$brutes) — aucune bascule")
            return@withLock false
        }
        if (stable == on) {
            AppLogger.i(SAFE_TAG, "ESC déjà ${if (on) "ON" else "OFF"} (confirmé $ESC_LECTURES fois, brutes=$brutes)")
            return@withLock true
        }
        if (!avantBascule() || !contexteValide()) return@withLock false
        currentCoroutineContext().ensureActive()
        AppLogger.i(SAFE_TAG, "ESC → ${if (on) "ON" else "OFF"} : état confirmé=$stable (brutes=$brutes), bascule demandée")
        if (!writeEscRaw(1)) return@withLock false

        // Une commande déjà envoyée continue côté voiture. Garder le verrou ESC jusqu'à la
        // relecture évite qu'une nouvelle demande interprète son état transitoire.
        withContext(NonCancellable) {
            val relues = ArrayList<Int>()
            val nombre = if (swi133) ESC_SWI133_RELECTURES else 1
            repeat(nombre) { i ->
                delay(if (i == 0) ESC_STABILISATION_MS else intervalle)
                if (!contexteValide()) {
                    AppLogger.w(SAFE_TAG, "ESC : contexte véhicule changé avant la confirmation")
                    return@withContext false
                }
                relues.add(readEscRaw())
            }
            val obtenu = escConfirme(relues.takeLast(2).map(::escFromRaw))
            if (obtenu != on) {
                AppLogger.w(SAFE_TAG, "ESC : cible=$on, relectures brutes=$relues — aucune nouvelle bascule")
            } else {
                AppLogger.i(SAFE_TAG, "ESC conforme après écriture : $on (relectures brutes=$relues)")
            }
            obtenu == on
        }
    }

    /**
     * Commande ESC hors profil. La lecture et la confirmation bloquent le thread appelant.
     * La valeur écrite est une bascule, identique pour les deux cibles.
     */
    fun setEsc(on: Boolean): Boolean {
        if (!hasDrowsinessAndEsc()) return false
        if (Looper.myLooper() == Looper.getMainLooper()) {
            AppLogger.w(SAFE_TAG, "setEsc refusé sur le thread UI")
            return false
        }

        return runBlocking {
            setEscConfirmed(on, contexteValide = {
                val allumage = getCurrentIgnitionState()
                allumage != CarIgnitionItem.OFF && allumage != CarIgnitionItem.ACCESSORY &&
                    allumage != CarIgnitionItem.CRANK
            })
        }
    }

    // ── Sonde somnolence / sensibilité / ESC (bouton Diagnostic) ──────────────
    private const val SAFE_TAG = "MG4_SAFE"

    /**
     * Sonde des trois réglages — **lecture seule**.
     *
     * Elle est appelée par le bouton Diagnostic, qui enchaîne les sondes pour produire un
     * rapport : rien de ce qui est déclenché là ne doit modifier l'état du véhicule, et surtout
     * pas un organe de sécurité active. La question ouverte sur l'encodage d'écriture de l'ESC
     * est donc tranchée ailleurs — [setEsc] relit et journalise après chaque écriture, donc un
     * simple appui sur le bouton ESC de l'écran suffit à conclure.
     */
    fun runSafetyDiag() {
        AppLogger.i(SAFE_TAG, "── DIAG somnolence / sensibilité / ESC ──")
        AppLogger.i(SAFE_TAG, "firmware=${FirmwareInfo.getGeneration()} géré=${hasDrowsinessAndEsc()}")
        // L'allumage conditionne toute écriture ESC : hors RUN, la bascule est refusée. Sans
        // cette ligne, un rapport où l ESC « ne répond pas » resterait inexplicable.
        AppLogger.i(SAFE_TAG, "allumage=${getCurrentIgnitionState()} (RUN=${CarIgnitionItem.RUN} " +
            "→ seule valeur qui autorise une bascule ESC)")
        if (!hasDrowsinessAndEsc()) {
            AppLogger.i(SAFE_TAG, "→ firmware inconnu, aucune voie applicable")
            return
        }
        AppLogger.i(SAFE_TAG, "voie UDW=" +
            (if (FirmwareInfo.isVsmBased()) "sVsm (" + nUdwGet() + ")" else "VPM") +
            " | voie ESC=" + when {
                isA9Vsm()                 -> "sVsm (" + nEscGet() + ")"
                FirmwareInfo.isVsmBased() -> "VehicleControlManager lié=" + (sVcontrol != null)
                else                      -> "VPM 0x4020003"
            })

        val dms = readSafety(PROP_UDW_MAIN_SWITCH, nUdwGet())
        val sen = readSafety(PROP_DMS_SENSITIVITY, nSenGet())
        val esc = readEscRaw()
        AppLogger.i(SAFE_TAG, "UDW_MAIN_SWITCH(0x3010005) = $dms (2=ON, 1 et 0=OFF) → ${isDrowsinessOn()}")
        AppLogger.i(SAFE_TAG, "UDW_SENSITIVITY(0x3010007) = $sen (1=Faible, 2=Moyen, 3=Élevé)")
        AppLogger.i(SAFE_TAG, "ESP(0x4020003)             = $esc (0=OFF, 1=ON, 2=indisponible) → ${isEscOn()}")

        AppLogger.i(SAFE_TAG, "── fin DIAG ──")
    }

    // -------------------------------------------------------------------------
    // Alerte de collision arrière (issue #334) — codes et équipement dans RearCollision
    //
    //   • SWI133    : VPM ID_AAD_RCW_SEL 0x3030009, aide arrière (RDA) 0x3030001 ;
    //   • SWI68/165 : get/setRearCollisionWarning, getRearDriveAsstSys ;
    //   • A9        : get/setRcwStatus, getRdaState.
    // -------------------------------------------------------------------------

    private const val RCW_TAG = "MG4_RCW"
    private const val PROP_RCW = 0x3030009
    private const val PROP_RDA = 0x3030001
    private fun nRcwGet() = if (isA9Vsm()) "getRcwStatus" else "getRearCollisionWarning"
    private fun nRcwSet() = if (isA9Vsm()) "setRcwStatus" else "setRearCollisionWarning"
    private fun nRdaGet() = if (isA9Vsm()) "getRdaState"  else "getRearDriveAsstSys"

    /** Seulement les voitures qui l'ont ([RearCollisionEquipment]) : une autre pourrait lire « ON ». */
    fun hasRearCollision(): Boolean = RearCollisionEquipment.present

    fun rearCollisionState(): RearCollision.State {
        if (!hasRearCollision()) return RearCollision.State.UNKNOWN
        return RearCollision.state(readSafety(PROP_RCW, nRcwGet()), RearCollision.rdaOn(isA9Vsm(), readSafety(PROP_RDA, nRdaGet())))
    }

    /** L'alerte prévient-elle ? Non aussi quand l'aide arrière entière est coupée ; `null` = illisible. */
    fun isRearCollisionOn(): Boolean? = rearCollisionState().on

    /**
     * Refusée quand l'aide arrière est coupée : l'écran d'origine cache alors le réglage. La valeur d'avant et
     * celle relue une seconde plus tard sont au journal : aucune voiture ne l'a encore confirmée.
     */
    fun setRearCollision(on: Boolean): Boolean {
        if (!hasRearCollision()) return false
        val avant = rearCollisionDiag()
        if (rearCollisionState() == RearCollision.State.BLOCKED) {
            AppLogger.i(RCW_TAG, "collision arrière ${if (on) "ON" else "OFF"} refusée, aide arrière coupée ($avant)")
            return false
        }
        val v = RearCollision.code(on)
        val ok = writeSafety(PROP_RCW, nRcwSet(), v)
        AppLogger.i(RCW_TAG, "collision arrière ${if (on) "ON" else "OFF"} : écrit $v → $ok (avant : $avant)")
        if (ok) CoroutineScope(Dispatchers.IO).launch {
            delay(RCW_RELECTURE_MS)
            AppLogger.i(RCW_TAG, "collision arrière relue : ${rearCollisionDiag()}")
        }
        return ok
    }

    private const val RCW_RELECTURE_MS = 1_000L

    /** Les valeurs brutes, pour le journal et le Diagnostic. Lecture seule. */
    internal fun rearCollisionDiag(): String =
        "RCW = ${readSafety(PROP_RCW, nRcwGet())} (0=ON, 1=OFF, 2=indisponible), aide arrière = ${readSafety(PROP_RDA, nRdaGet())} " +
            if (isA9Vsm()) "(1=ON, 0=OFF)" else "(0=ON, 1=OFF)"

    // -------------------------------------------------------------------------
    // Feux de route automatiques (« Gestion automatique des feux de route »)
    //
    // Une seule propriété véhicule derrière les 6 firmwares : LAMP_AUTO_MAIN_BEAM 0x2140932b
    // (YFVehicleProperty), permission CAR_VENDOR_EXTENSION comme la régénération. Chaque écran
    // d'origine l'atteint par sa propre couche, et on emprunte la même :
    //   • SWI133    : VPM ID_AUTO_MAIN_BEAM 0x605000f, setIntPropertyRecovery (fragment Éclairage) ;
    //   • SWI68/165 : VehicleSettingManager get/setAutoMainBeamControl (tx 0x35/0x36, les deux) ;
    //   • A9        : CarLampClient.setHighBeamState → CarAdapterLampManager, qui ne fait QUE
    //                 setGlobalProperty(0x2140932b) — on écrit donc la propriété directement.
    // Encodage identique partout, et c'est une vraie consigne (pas une bascule) : l'UI d'origine
    // écrit l'état VOULU. 1=ON, 0=OFF ; 3=INVALID = réglage absent, l'UI d'origine masque la ligne.
    // -------------------------------------------------------------------------

    private const val VPM_AUTO_MAIN_BEAM  = 0x605000f
    private const val PROP_AUTO_MAIN_BEAM = 0x2140932b
    private const val BEAM_TAG = "MG4_BEAM"

    fun hasAutoHighBeam(): Boolean = FirmwareInfo.getGeneration() != FirmwareInfo.Gen.UNKNOWN

    /** Valeur brute, quelle que soit la voie. -1 si illisible. */
    private fun readAutoHighBeamRaw(): Int = when {
        isA9Vsm()                 -> getIntPropertyCPM(PROP_AUTO_MAIN_BEAM, AREA_GLOBAL)
        FirmwareInfo.isVsmBased() -> (callVsm("getAutoMainBeamControl") as? Int) ?: -1
        else                      -> getIntPropertyVpm(VPM_AUTO_MAIN_BEAM)
    }

    /** Feux de route automatiques : true=ON, false=OFF, null=illisible ou absent du véhicule. */
    fun isAutoHighBeamOn(): Boolean? {
        if (!hasAutoHighBeam()) return null
        return when (readAutoHighBeamRaw()) {
            1    -> true
            0    -> false
            else -> null
        }
    }

    fun setAutoHighBeam(on: Boolean): Boolean {
        if (!hasAutoHighBeam()) return false
        val v = if (on) 1 else 0
        val ok = when {
            isA9Vsm()                 -> setIntPropertyCPM(PROP_AUTO_MAIN_BEAM, AREA_GLOBAL, v)
            FirmwareInfo.isVsmBased() -> callVsmVoid("setAutoMainBeamControl", v)
            else                      -> setIntPropertyVpmRecovery(VPM_AUTO_MAIN_BEAM, v)
        }
        AppLogger.i(BEAM_TAG, "setAutoHighBeam(${if (on) "ON" else "OFF"}) écrit $v → $ok")
        return ok
    }

    /**
     * Sonde des feux de route automatiques — **lecture seule**. Relève toutes les voies
     * joignables sur ce firmware, pas seulement celle retenue : si la voie officielle reste muette
     * sur un véhicule, le rapport dit d'emblée si la propriété brute, elle, répond.
     */
    fun runHighBeamDiag() {
        AppLogger.i(BEAM_TAG, "── DIAG feux de route automatiques ──")
        AppLogger.i(BEAM_TAG, "firmware=${FirmwareInfo.getGeneration()} géré=${hasAutoHighBeam()} " +
            "vpm=${sVpm != null} vsm=${sVsm != null} cpm=${sCarPropertyManager != null}")
        val voies = mutableListOf<String>()
        if (sVpm != null) voies += "VPM 0x605000f=${getIntPropertyVpm(VPM_AUTO_MAIN_BEAM)}"
        if (sVsm != null && FirmwareInfo.isVsmBased() && !isA9Vsm())
            voies += "getAutoMainBeamControl=${callVsm("getAutoMainBeamControl") ?: "null"}"
        voies += "CPM 0x2140932b@global=${getIntPropertyCPM(PROP_AUTO_MAIN_BEAM, AREA_GLOBAL)} " +
            "@0=${getIntPropertyCPM(PROP_AUTO_MAIN_BEAM, 0)}"
        AppLogger.i(BEAM_TAG, voies.joinToString(" · ") + " (1=ON, 0=OFF, 3=absent) → ${isAutoHighBeamOn()}")
        AppLogger.i(BEAM_TAG, "── fin DIAG ──")
    }

    // -------------------------------------------------------------------------
    // Chauffage intelligent de la batterie (« Intelligent battery heating »)
    //
    // Une seule propriété véhicule : DRVNG_PTC_HEAT 0x2140f429, le chauffage PTC de la batterie
    // en roulant, permission CAR_VENDOR_EXTENSION en lecture comme en écriture. Voies d'origine :
    //   • SWI133    : VPM ID_DRVNG_PTC_HEAT 0x502001b, setIntPropertyRecovery (SystemUI,
    //                 BatteryHeatController). Le VPM mémorise le réglage et le réapplique : même
    //                 voie, pour que notre coupure soit mémorisée elle aussi ;
    //   • SWI68/165 : VehicleChargingManager.setDrivingBatteryHeat → le service n'écrit que la
    //                 propriété (CarBMSManager.setGlobalProperty) — on l'écrit donc directement ;
    //   • A9        : CarEvClient.setDrivingBatteryHeatStatus → CarAdapter, idem, sans traduction.
    // Consigne et lecture identiques partout, voir [BatteryHeating]. Propriété GLOBALE : zone 0, comme
    // l'adaptateur A9 d'origine (getGlobalProperty), MG4Dash et DiAuto-MG4 — on écrivait en zone
    // 0x1000000 jusqu'au 2026-10-30.
    //
    // Pas de garde « véhicule à l'arrêt » (2026-10-30, décision de l'utilisateur) : l'écran d'origine
    // propose ce réglage en roulant, et chauffer la batterie en route vers une borne est justement
    // son usage.
    // -------------------------------------------------------------------------

    private const val VPM_DRVNG_PTC_HEAT  = 0x502001b
    private const val PROP_DRVNG_PTC_HEAT = 0x2140f429
    /** Zone d'une propriété globale pour CarPropertyManager. */
    private const val ZONE_BATHEAT = 0
    private const val BATHEAT_TAG = "MG4_BATHEAT"

    fun hasBatteryHeating(): Boolean = FirmwareInfo.getGeneration() != FirmwareInfo.Gen.UNKNOWN

    /** Valeur brute, quelle que soit la voie. -1 si illisible. */
    private fun readBatteryHeatingRaw(): Int =
        if (FirmwareInfo.isVsmBased()) getIntPropertyCPM(PROP_DRVNG_PTC_HEAT, ZONE_BATHEAT)
        else getIntPropertyVpm(VPM_DRVNG_PTC_HEAT)

    /**
     * Dernière consigne envoyée, en attente d'être reflétée par le véhicule. Le calculateur
     * batterie met plusieurs secondes à renvoyer son nouvel état : relu 700 ms après la consigne,
     * le Dashboard trouvait encore l'ancien et y revenait, jusqu'au relevé suivant (relevé du
     * 2026-10-02). Tant que l'état lu ne l'a pas rejointe, et au plus [BATHEAT_CONFIRM_MS], c'est
     * la consigne qui est rendue : écran, raccourci et automatisme voient la même chose, comme
     * l'UI d'origine qui peint l'état demandé en attendant le changement.
     */
    @Volatile private var batHeatConsigne: Boolean? = null
    @Volatile private var batHeatConsigneMs = 0L
    private const val BATHEAT_CONFIRM_MS = 15_000L

    /**
     * Chauffage intelligent de la batterie : true = activé, false = désactivé, null = illisible.
     * Juste après une consigne, l'état demandé tant que le véhicule ne l'a pas reflété (voir
     * [batHeatConsigne]).
     */
    fun isBatteryHeatingOn(): Boolean? {
        if (!hasBatteryHeating()) return null
        val lu = BatteryHeating.stateFromRaw(readBatteryHeatingRaw())
        val consigne = batHeatConsigne ?: return lu
        val ecoule = SystemClock.elapsedRealtime() - batHeatConsigneMs
        if (lu != consigne && ecoule < BATHEAT_CONFIRM_MS) return consigne
        batHeatConsigne = null
        if (lu == consigne) {
            AppLogger.i(BATHEAT_TAG, "consigne ${if (consigne) "ON" else "OFF"} reflétée par le véhicule après $ecoule ms")
        } else {
            AppLogger.w(BATHEAT_TAG, "consigne ${if (consigne) "ON" else "OFF"} toujours pas reflétée après " +
                "${ecoule / 1000} s (lu : $lu) : état lu rendu")
        }
        return lu
    }

    /** Vrai tant qu'une consigne attend d'être reflétée par le véhicule. */
    fun isBatteryHeatingPending(): Boolean = batHeatConsigne != null

    fun setBatteryHeating(on: Boolean): Boolean {
        if (!hasBatteryHeating()) return false
        val v = if (on) BatteryHeating.SET_ON else BatteryHeating.SET_OFF
        val ok = if (FirmwareInfo.isVsmBased()) setIntPropertyCPM(PROP_DRVNG_PTC_HEAT, ZONE_BATHEAT, v, verrou = false)
                 else setIntPropertyVpmRecovery(VPM_DRVNG_PTC_HEAT, v, verrou = false)
        AppLogger.i(BATHEAT_TAG, "setBatteryHeating(${if (on) "ON" else "OFF"}) écrit $v → $ok")
        if (ok) {
            batHeatConsigneMs = SystemClock.elapsedRealtime()
            batHeatConsigne = on
        }
        return ok
    }

    /**
     * Sonde du chauffage de la batterie — **lecture seule**. Relève toutes les voies joignables,
     * et la valeur lue selon les DEUX lectures d'origine : basculer l'option dans l'écran d'origine
     * puis relancer le Diagnostic dit laquelle est la bonne sur ce véhicule.
     */
    fun runBatteryHeatingDiag() {
        AppLogger.i(BATHEAT_TAG, "── DIAG chauffage intelligent de la batterie ──")
        AppLogger.i(BATHEAT_TAG, "firmware=${FirmwareInfo.getGeneration()} géré=${hasBatteryHeating()} " +
            "vpm=${sVpm != null} cpm=${sCarPropertyManager != null} A9=${isA9Vsm()}")
        val voies = mutableListOf<String>()
        if (sVpm != null) voies += "VPM 0x502001b=${getIntPropertyVpm(VPM_DRVNG_PTC_HEAT)}"
        voies += "CPM 0x2140f429@global=${getIntPropertyCPM(PROP_DRVNG_PTC_HEAT, AREA_GLOBAL)} " +
            "@0=${getIntPropertyCPM(PROP_DRVNG_PTC_HEAT, 0)}"
        val brut = readBatteryHeatingRaw()
        AppLogger.i(BATHEAT_TAG, voies.joinToString(" · ") + " → brut retenu $brut : " +
            "lu (0=ON, 1=OFF) ${BatteryHeating.stateFromRaw(brut)}, affiché ${isBatteryHeatingOn()}")
        AppLogger.i(BATHEAT_TAG, "── fin DIAG ──")
    }

    // -------------------------------------------------------------------------
    // ELK — Assistant de sortie de voie (SWI133 uniquement pour l'instant)
    // Utilise IVehicleSettingService via sVehicleBinder (TX 0x53–0x56)
    // -------------------------------------------------------------------------

    /**
     * Retourne le mode ELK courant (1=OFF, 2=Alerte, 3=Aider, 5=Maintien d'urgence).
     * Routage par firmware :
     *   SWI133         → VSM133 (getLaneKeepingAsstMode) → binder TX 0x53
     *   SWI68/SWI165   → VSM    (getLaneKeepingAsstMode)
     *   SWI69/SWI131   → VSM    (getLasMode)
     */
    fun getElkMode(): Int = when {
        !FirmwareInfo.isVsmBased() -> {
            val vsm = callVsm133("getLaneKeepingAsstMode")
            if (vsm is Int && vsm > 0) {
                vsm
            } else elkBinderGet(TX_ELK_GET_MODE)
        }
        FirmwareInfo.isNewGenVsm() || FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132 -> {
            // SWI69/SWI131/SWI132 — CarVehicleSettingClient
            (callVsm("getLasMode") as? Int)?.takeIf { it > 0 } ?: -1
        }
        else -> {
            // SWI68/SWI165 — VehicleSettingManager
            (callVsm("getLaneKeepingAsstMode") as? Int)?.takeIf { it > 0 } ?: -1
        }
    }

    /**
     * Définit le mode ELK.
     * Routage identique à getElkMode().
     */
    fun setElkMode(mode: Int): Boolean = when {
        !FirmwareInfo.isVsmBased() -> {
            if (sVsm133 != null) {
                AppLogger.i(TAG, "  ELK SET mode=$mode via VSM133")
                if (!VehicleWriteGate.allow("VSM133 setLaneKeepingAsstMode")) {
                    false
                } else {
                    callVsm133("setLaneKeepingAsstMode", mode)
                    true
                }
            } else elkBinderSet(TX_ELK_SET_MODE, mode)
        }
        FirmwareInfo.isNewGenVsm() || FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132 -> {
            // SWI69/SWI131/SWI132 — CarVehicleSettingClient
            AppLogger.i(TAG, "  ELK SET mode=$mode via VSM (Las)")
            // Méthode void : réussite = exécutée sans erreur (avant le 2026-12-16 : toujours true,
            // un refus de la voiture passait pour une réussite).
            callVsmVoid("setLasMode", mode)
        }
        else -> {
            // SWI68/SWI165 — VehicleSettingManager
            AppLogger.i(TAG, "  ELK SET mode=$mode via VSM")
            // Méthode void : réussite = exécutée sans erreur (avant le 2026-12-16 : toujours true,
            // un refus de la voiture passait pour une réussite).
            callVsmVoid("setLaneKeepingAsstMode", mode)
        }
    }

    /**
     * Retourne la sensibilité ELK courante (1=Faible, 2=Standard, 3=Élevé).
     * Routage par firmware — identique à getElkMode().
     */
    fun getElkSensitivity(): Int = when {
        !FirmwareInfo.isVsmBased() -> {
            val vsm = callVsm133("getLaneKeepingAsstSen")
            if (vsm is Int && vsm > 0) {
                vsm
            } else elkBinderGet(TX_ELK_GET_SEN)
        }
        FirmwareInfo.isNewGenVsm() || FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132 -> {
            // SWI69/SWI131/SWI132 — CarVehicleSettingClient
            (callVsm("getLasSensitivity") as? Int)?.takeIf { it > 0 } ?: -1
        }
        else -> {
            // SWI68/SWI165 — VehicleSettingManager
            (callVsm("getLaneKeepingAsstSen") as? Int)?.takeIf { it > 0 } ?: -1
        }
    }

    /**
     * Définit la sensibilité ELK.
     * Routage identique à getElkMode().
     */
    fun setElkSensitivity(level: Int): Boolean = when {
        !FirmwareInfo.isVsmBased() -> {
            if (sVsm133 != null) {
                AppLogger.i(TAG, "  ELK SET sensitivity=$level via VSM133")
                if (!VehicleWriteGate.allow("VSM133 setLaneKeepingAsstSen")) {
                    false
                } else {
                    callVsm133("setLaneKeepingAsstSen", level)
                    true
                }
            } else elkBinderSet(TX_ELK_SET_SEN, level)
        }
        FirmwareInfo.isNewGenVsm() || FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132 -> {
            // SWI69/SWI131/SWI132 — CarVehicleSettingClient
            AppLogger.i(TAG, "  ELK SET sensitivity=$level via VSM (Las)")
            // Méthode void : réussite = exécutée sans erreur (avant le 2026-12-16 : toujours true,
            // un refus de la voiture passait pour une réussite).
            callVsmVoid("setLasSensitivity", level)
        }
        else -> {
            // SWI68/SWI165 — VehicleSettingManager
            AppLogger.i(TAG, "  ELK SET sensitivity=$level via VSM")
            // Méthode void : réussite = exécutée sans erreur (avant le 2026-12-16 : toujours true,
            // un refus de la voiture passait pour une réussite).
            callVsmVoid("setLaneKeepingAsstSen", level)
        }
    }

    /**
     * GET via IVehicleSettingService binder — layout smali :
     *   data : [writeInterfaceToken]
     *   transact(code, data, reply, 0)
     *   reply: readException() + readInt()
     */
    private fun elkBinderGet(txCode: Int): Int {
        val binder = sVehicleBinder ?: run {
            AppLogger.d(TAG, "  ELK GET TX=0x${txCode.toString(16)} — sVehicleBinder null")
            return -1
        }
        val data  = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR_VEHICLE)
            val ok = binder.transact(txCode, data, reply, 0)
            if (!ok) {
                AppLogger.d(TAG, "  ELK GET TX=0x${txCode.toString(16)} — transact returned false")
                return -1
            }
            reply.readException()
            val result = reply.readInt()
            result
        } catch (e: Exception) {
            AppLogger.d(TAG, "  ELK GET TX=0x${txCode.toString(16)} exc: ${e.message}")
            -1
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /**
     * SET via IVehicleSettingService binder — layout smali :
     *   data : [writeInterfaceToken, writeInt(value)]
     *   transact(code, data, null, FLAG_ONEWAY=1)
     */
    private fun elkBinderSet(txCode: Int, value: Int): Boolean {
        val binder = sVehicleBinder ?: run {
            AppLogger.d(TAG, "  ELK SET TX=0x${txCode.toString(16)} — sVehicleBinder null")
            return false
        }
        val data = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR_VEHICLE)
            data.writeInt(value)
            binder.transact(txCode, data, null, IBinder.FLAG_ONEWAY)
            AppLogger.i(TAG, "  ELK SET TX=0x${txCode.toString(16)} value=$value ✓")
            true
        } catch (e: Exception) {
            AppLogger.d(TAG, "  ELK SET TX=0x${txCode.toString(16)} exc: ${e.message}")
            false
        } finally {
            data.recycle()
        }
    }

    /**
     * GET via IVehicleSettingService SWI132 (DESCRIPTOR_VSM132, two-way flag=0x0).
     * Retourne la valeur entière lue, ou -1 en cas d'erreur.
     */
    private fun swi132BinderGet(txCode: Int): Int {
        val binder = sVehicleBinder ?: run {
            AppLogger.d(TAG, "  SWI132 GET TX=0x${txCode.toString(16)} — sVehicleBinder null")
            return -1
        }
        val data  = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR_VSM132)
            val ok = binder.transact(txCode, data, reply, 0)
            if (!ok) {
                AppLogger.d(TAG, "  SWI132 GET TX=0x${txCode.toString(16)} — transact false")
                return -1
            }
            reply.readException()
            val result = reply.readInt()
            AppLogger.d(TAG, "  SWI132 GET TX=0x${txCode.toString(16)} = $result")
            result
        } catch (e: Exception) {
            AppLogger.d(TAG, "  SWI132 GET TX=0x${txCode.toString(16)} exc: ${e.message}")
            -1
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /**
     * SET via IVehicleSettingService SWI132 (DESCRIPTOR_VSM132, two-way flag=0x0).
     * Différent de elkBinderSet : utilise le bon DESCRIPTOR et flag two-way.
     */
    private fun swi132BinderSet(txCode: Int, value: Int): Boolean {
        val binder = sVehicleBinder ?: run {
            AppLogger.d(TAG, "  SWI132 SET TX=0x${txCode.toString(16)} — sVehicleBinder null")
            return false
        }
        val data  = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR_VSM132)
            data.writeInt(value)
            binder.transact(txCode, data, reply, 0)
            reply.readException()
            AppLogger.i(TAG, "  SWI132 SET TX=0x${txCode.toString(16)} value=$value ✓")
            true
        } catch (e: Exception) {
            AppLogger.d(TAG, "  SWI132 SET TX=0x${txCode.toString(16)} exc: ${e.message}")
            false
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    // -------------------------------------------------------------------------
    // TSR — Reconnaissance des panneaux de vitesse
    // -------------------------------------------------------------------------

    fun isTsrOn(): Boolean = when {
        FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132 ->
            // Priorité CarVehicleSettingClient (binder vehiclesetting bloqué SELinux)
            // Convention identique SWI69/SWI131 : 0=ON, 1=OFF
            (callVsm("getSLIFWarningState") as? Int)?.let { raw ->
                AppLogger.d(TAG, "  SWI132 TSR GET via VSM → $raw")
                raw == 0
            } ?: (swi132BinderGet(VSM132_TX_GET_SLIF) == 1)  // fallback binder (rarement accessible)
        FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI133 ->
            getIntPropertyVpm(PROP_TSR_MODE) > 0
        FirmwareInfo.isNewGenVsm() ->   // SWI69 + SWI131 — convention inversée : 0=ON, 1=OFF
            (callVsm("getSLIFWarningState") as? Int) == 0
        FirmwareInfo.isVsmBased() ->    // SWI68 + SWI165
            (callVsm("getSpeedAsstSlifWarning") as? Int) == 1
        else -> false
    }

    fun setTsrMode(enabled: Boolean): Boolean {
        AppLogger.i(TAG, "setTsrMode → $enabled")
        return when {
            FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132 -> {
                // Priorité CarVehicleSettingClient — setSLIFWarningState(I)V confirmé dans smali SWI132
                // Convention identique SWI69/SWI131 : 0=activer, 1=désactiver
                if (callVsmVoid("setSLIFWarningState", if (enabled) 0 else 1)) {
                    AppLogger.i(TAG, "  SWI132 TSR → VSM OK")
                    true
                } else {
                    // Fallback binder direct (bloqué SELinux sur la plupart des builds SWI132)
                    AppLogger.w(TAG, "  SWI132 TSR: VSM failed — essai binder TX 0x057")
                    swi132BinderSet(VSM132_TX_SLIF_WARNING, if (enabled) 1 else 0)
                }
            }
            FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI133 -> {
                // SWI133 : le firmware remet OVERSPEED et SPEED_TONE à ON quand le SLIF est réactivé
                // → on sauvegarde avant et on restaure après.
                val prefs = sAppContext?.getSharedPreferences("mg4_settings", 0)
                if (!enabled) {
                    val overspeedOn = isOverspeedAlarmOn()
                    val speedToneOn = isSpeedLimitToneOn()
                    prefs?.edit()
                        ?.putBoolean("tsr_saved_overspeed", overspeedOn)
                        ?.putBoolean("tsr_saved_speed_tone", speedToneOn)
                        ?.apply()
                    AppLogger.i(TAG, "  TSR OFF — sauvegarde overspeed=$overspeedOn speedTone=$speedToneOn")
                }
                // Déjà actif : le firmware ne remet rien à ON, il n'y a rien à restaurer (2026-11-14 —
                // un TSR réécrit à ON alors qu'il l'était remettait l'ancienne valeur sauvegardée
                // par-dessus celle du profil : alerte de limitation rallumée).
                val dejaActif = enabled && isTsrOn()
                val ok = setIntPropertyVpmRecovery(PROP_TSR_MODE, if (enabled) 1 else 0)
                if (enabled && ok && dejaActif) AppLogger.i(TAG, "  TSR déjà actif — alertes laissées telles quelles")
                if (enabled && ok && !dejaActif) {
                    Thread.sleep(400)
                    val savedOverspeed = prefs?.getBoolean("tsr_saved_overspeed", true) ?: true
                    val savedSpeedTone = prefs?.getBoolean("tsr_saved_speed_tone", true) ?: true
                    AppLogger.i(TAG, "  TSR ON — restauration overspeed=$savedOverspeed speedTone=$savedSpeedTone")
                    setOverspeedAlarm(savedOverspeed)
                    setSpeedLimitTone(savedSpeedTone)
                }
                ok
            }
            FirmwareInfo.isNewGenVsm() -> {   // SWI69 + SWI131 — convention inversée : 0=activer, 1=désactiver
                // setSLIFWarningState(I)V est void → callVsmVoid()
                callVsmVoid("setSLIFWarningState", if (enabled) 0 else 1)
            }
            FirmwareInfo.isVsmBased() -> {    // SWI68 + SWI165
                // L'avertissement sonore pourrait être remis à ON lors de la réactivation du TSR
                // → on sauvegarde avant et on restaure après.
                // Sans sauvegarde, c'est la valeur d'avant l'écriture qui revient, et TSR déjà actif rien ne
                // bouge (issue #345 : « ON » d'office rallumait un son que le profil laisse inchangé).
                val prefs = sAppContext?.getSharedPreferences("mg4_settings", 0)
                val avant = laneSound()
                val dejaActif = enabled && isTsrOn()
                if (!enabled && avant != null) {
                    prefs?.edit()?.putBoolean(KEY_TSR_SAVED_SOUND, avant)?.apply()
                    AppLogger.i(TAG, "  TSR OFF — sauvegarde soundWarning=$avant")
                }
                // setSpeedAsstSlifWarning(I)V est void → callVsmVoid()
                if (!callVsmVoid("setSpeedAsstSlifWarning", if (enabled) 1 else 0)) return false
                if (enabled && !dejaActif) {
                    Thread.sleep(400)
                    val remettre = if (prefs?.contains(KEY_TSR_SAVED_SOUND) == true) prefs.getBoolean(KEY_TSR_SAVED_SOUND, true) else avant
                    AppLogger.i(TAG, "  TSR ON — restauration soundWarning=$remettre")
                    if (remettre != null) setLaneSound(remettre)
                }
                true
            }
            else -> false
        }
    }

    /**
     * SWI133 : retourne (overspeed, speedTone) tels que sauvegardés lors du dernier TSR OFF.
     * Utilisé par l'UI pour mettre à jour les switches après la réactivation du TSR, sans
     * relire le hardware (le VPM a une latence de propagation qui renverrait encore ON
     * pendant ~500–1000ms après les écritures internes de setTsrMode).
     */
    fun savedTsrAlerts(): Pair<Boolean, Boolean> {
        val prefs = sAppContext?.getSharedPreferences("mg4_settings", 0)
        return Pair(
            prefs?.getBoolean("tsr_saved_overspeed",  true) ?: true,
            prefs?.getBoolean("tsr_saved_speed_tone", true) ?: true
        )
    }

    // -------------------------------------------------------------------------
    // Économie d'énergie (Endurance Mode)
    // -------------------------------------------------------------------------

    fun isEnergySavingOn(): Boolean = when {
        FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI133 ->
            getIntPropertyVpm(PROP_ENERGY_SAVING) == 1
        FirmwareInfo.isNewGenVsm() || FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132 ->  // SWI69 + SWI131 + SWI132
            (callVsm("getEnduranceMode") as? Int) == 1
        FirmwareInfo.isVsmBased() ->        // SWI68 + SWI165
            (callVsm("getLongerEndurance") as? Int) == 1
        else -> false
    }

    fun setEnergySavingMode(enabled: Boolean): Boolean {
        AppLogger.i(TAG, "setEnergySavingMode → $enabled")
        return when {
            FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI133 ->
                setIntPropertyVpmRecovery(PROP_ENERGY_SAVING, if (enabled) 1 else 0)
            FirmwareInfo.isNewGenVsm() || FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132 -> {  // SWI69 + SWI131 + SWI132
                // setEnduranceMode(I)V est void → callVsmVoid()
                callVsmVoid("setEnduranceMode", if (enabled) 1 else 0)
            }
            FirmwareInfo.isVsmBased() -> {   // SWI68 + SWI165
                // setLongerEndurance(I)V est void → callVsmVoid()
                callVsmVoid("setLongerEndurance", if (enabled) 1 else 0)
            }
            else -> false
        }
    }

    fun isKatman4Ready(): Boolean =
        if (FirmwareInfo.isVsmBased()) sVsm != null && sVsmService != null
        else                           sVpm != null && sVpmService != null
    fun isKatman4VpmCreated(): Boolean      = sVpm != null || sVsm != null

    // -------------------------------------------------------------------------
    // IGNITION_STATE — CarPropertyManager callback (standard AAOS, tous firmwares)
    // -------------------------------------------------------------------------

    /**
     * Enregistre un CarPropertyEventCallback sur PROP_IGNITION_STATE via réflexion.
     * Protégé par [sIgnitionCallbackRegistered] — ne s'exécute qu'une seule fois.
     * Lit l'état courant immédiatement après l'enregistrement : CPM ne notifie que sur changement,
     * donc si la voiture est déjà READY au moment du bind, aucun event ne serait reçu sans cette lecture.
     */
    private fun registerIgnitionPropertyCallback() {
        if (sIgnitionCallbackRegistered) return
        val cpm = sCarPropertyManager ?: return
        try {
            val allRegMethods = cpm.javaClass.methods
                .filter { it.name == "registerCallback" }
                .joinToString(" | ") { m ->
                    "(${m.parameterTypes.joinToString(",") { it.simpleName }})"
                }
            AppLogger.i(TAG, "  IGNITION: CPM.registerCallback variants: $allRegMethods")

            val registerMethod = cpm.javaClass.methods.firstOrNull { m ->
                m.name == "registerCallback" && m.parameterCount == 3
            } ?: run {
                AppLogger.w(TAG, "  IGNITION: NO 3-param registerCallback! Available: $allRegMethods")
                return
            }

            val callbackType = registerMethod.parameterTypes[0]
            AppLogger.i(TAG, "  IGNITION: callbackType=${callbackType.simpleName} isInterface=${callbackType.isInterface}")

            if (!callbackType.isInterface) {
                AppLogger.w(TAG, "  IGNITION: ${callbackType.name} NOT interface — proxy impossible")
                return
            }

            val proxy = java.lang.reflect.Proxy.newProxyInstance(
                callbackType.classLoader, arrayOf(callbackType)
            ) { _, method, args ->
                if (method.name == "onChangeEvent" && args != null) {
                    val cpv = args[0] ?: return@newProxyInstance null
                    try {
                        val value = cpv.javaClass.getMethod("getValue").invoke(cpv) as? Int
                        if (value != null) {
                            AppLogger.i(TAG, "IGNITION_STATE event → $value (${ignitionStateName(value)})")
                            dispatchIgnitionState(value)
                        } else {
                            AppLogger.w(TAG, "  IGNITION: onChangeEvent getValue() retourné null")
                        }
                    } catch (e: Exception) {
                        AppLogger.w(TAG, "  IGNITION: onChangeEvent parse error: ${e.message}")
                    }
                } else if (method.name == "onErrorEvent") {
                    AppLogger.w(TAG, "  IGNITION: onErrorEvent args=${args?.joinToString()}")
                }
                null
            }

            sIgnitionCallbackProxy = proxy   // référence forte pour éviter le GC
            registerMethod.invoke(cpm, proxy, PROP_IGNITION_STATE, 0f)
            sIgnitionCallbackRegistered = true
            AppLogger.i(TAG, "  IGNITION_STATE callback registered ✓ (propId=0x${PROP_IGNITION_STATE.toString(16)})")

            // Lecture immédiate de l'état courant
            Handler(Looper.getMainLooper()).postDelayed({
                val currentState = getCurrentIgnitionState()
                AppLogger.i(TAG, "  IGNITION: état initial lu = $currentState (${ignitionStateName(currentState)})")
                if (currentState > 0) {
                    dispatchIgnitionState(currentState)
                }
            }, 300L)

        } catch (e: Exception) {
            AppLogger.w(TAG, "  IGNITION: registerCallback error: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun dispatchIgnitionState(state: Int) {
        val toNotify = ignitionCallbacks.toList()
        if (toNotify.isEmpty()) return
        Handler(Looper.getMainLooper()).post { toNotify.forEach { it(state) } }
    }

    private fun ignitionStateName(state: Int) = when (state) {
        IgnitionState.ON        -> "ON/READY"
        IgnitionState.OFF       -> "OFF"
        IgnitionState.ACC       -> "ACC"
        IgnitionState.LOCK      -> "LOCK"
        IgnitionState.START     -> "START"
        IgnitionState.UNDEFINED -> "UNDEFINED"
        else                    -> "?"
    }

    // -------------------------------------------------------------------------
    // Katman5 SWI69/SWI131 — ICarGeneralService via CarAdapterClient (queryClient(0x1))
    // -------------------------------------------------------------------------

    private data class Swi69Ctx(
        val ctx: Context,
        val adapterClass: Class<*>,
        val generalClientClass: Class<*>
    )

    private fun findSwi69Classes(context: Context): Swi69Ctx? {
        for (pkg in listOf(LAUNCHER69_PKG, VEHICLE_SETTING_PKG)) {
            try {
                val ctx = context.createPackageContext(
                    pkg,
                    android.content.Context.CONTEXT_INCLUDE_CODE or android.content.Context.CONTEXT_IGNORE_SECURITY
                )
                return Swi69Ctx(
                    ctx,
                    ctx.classLoader.loadClass(CAR_ADAPTER_CLASS),
                    ctx.classLoader.loadClass(CAR_GENERAL_CLIENT_CLASS)
                )
            } catch (_: Exception) {}
        }
        return null
    }

    private fun initKatman5Swi69(context: Context) {
        if (sVcmCallbackRegistered) return

        val classes = findSwi69Classes(context) ?: run {
            AppLogger.w(TAG, "  Katman5 SWI69: CarAdapterClient/CarGeneralClient introuvable — retry in 10s")
            Handler(Looper.getMainLooper()).postDelayed({ initKatman5Swi69(context.applicationContext) }, 10_000)
            return
        }
        val (_, adapterClass, generalClientClass) = classes
        AppLogger.i(TAG, "  Katman5 SWI69: classes chargées ✓")

        fun trySetupGeneralClient(): Boolean {
            if (sVcmCallbackRegistered) return true

            val adapter = try {
                adapterClass.getMethod("getInstance", Context::class.java)
                    .invoke(null, context.applicationContext)
            } catch (_: Exception) { null } ?: return false

            val ibinder = try {
                adapterClass.getMethod("queryClient", Int::class.javaPrimitiveType!!)
                    .invoke(adapter, BIND_CODE_CAR_GENERAL) as? IBinder
            } catch (_: Exception) { null } ?: run {
                AppLogger.d(TAG, "  Katman5 SWI69: queryClient(0x${BIND_CODE_CAR_GENERAL.toString(16)}) → null")
                return false
            }

            val client = try {
                generalClientClass.getConstructor(IBinder::class.java).newInstance(ibinder)
            } catch (e: Exception) {
                AppLogger.w(TAG, "  Katman5 SWI69: CarGeneralClient ctor error: ${e.message}")
                return false
            }
            sCarGeneral = client   // conservé pour la luminosité écran A9 (setScreenBrightness)

            val registMethod = generalClientClass.methods.firstOrNull {
                it.name == "registListener" && it.parameterCount == 1
            } ?: run {
                AppLogger.w(TAG, "  Katman5 SWI69: registListener non trouvé")
                return false
            }

            val callbackType = registMethod.parameterTypes[0]
            if (!callbackType.isInterface) {
                AppLogger.w(TAG, "  Katman5 SWI69: callback non-interface — proxy impossible")
                return false
            }

            // Binder réel nécessaire pour l'enregistrement cross-process via AIDL.
            // ICarGeneralService est dans un processus distant (com.saicmotor.caradapter) :
            // registListener() appelle writeStrongBinder(callback.asBinder()) — un proxy qui
            // retourne null pour asBinder() transmettrait un binder null au service, qui ne
            // pourrait jamais rappeler. On crée donc un Binder concret qui implémente onTransact
            // pour le code 0x7 (TRANSACTION_onIgnitionStateChange, identique sur SWI69 et SWI131).
            val callbackBinder = object : android.os.Binder() {
                override fun onTransact(
                    code: Int, data: android.os.Parcel,
                    reply: android.os.Parcel?, flags: Int
                ): Boolean {
                    return when (code) {
                        0x7 -> { // TRANSACTION_onIgnitionStateChange
                            data.enforceInterface("com.saicmotor.carapi.general.ICarGeneralCallback")
                            val ignition = data.readInt()
                            AppLogger.i(TAG, "  Katman5 SWI69: onTransact ignition=$ignition (${carIgnitionName(ignition)})")
                            dispatchVehicleConditionIgnition(ignition)
                            reply?.writeNoException()
                            true
                        }
                        else -> super.onTransact(code, data, reply, flags)
                    }
                }
            }

            val proxy = try {
                java.lang.reflect.Proxy.newProxyInstance(
                    callbackType.classLoader, arrayOf(callbackType)
                ) { _, method, args ->
                    when (method.name) {
                        "onIgnitionStateChange" -> {
                            // Chemin in-process (rare) — le service appelle directement l'interface
                            val ignition = args?.get(0) as? Int
                            if (ignition != null) {
                                AppLogger.i(TAG, "  Katman5 SWI69: ignition=$ignition (${carIgnitionName(ignition)})")
                                dispatchVehicleConditionIgnition(ignition)
                            }
                        }
                        "asBinder" -> return@newProxyInstance callbackBinder
                    }
                    null
                }
            } catch (e: Exception) {
                AppLogger.w(TAG, "  Katman5 SWI69: proxy creation error: ${e.message}")
                return false
            }

            return try {
                registMethod.invoke(client, proxy)
                sVcmListener = callbackBinder  // référence forte sur le Binder pour éviter le GC
                sVcmCallbackRegistered = true
                AppLogger.i(TAG, "  Katman5 SWI69: ICarGeneralCallback enregistré ✓")

                Handler(Looper.getMainLooper()).postDelayed({
                    try {
                        val ignition = generalClientClass.getMethod("getIgnitionState").invoke(client) as? Int
                        if (ignition != null) {
                            AppLogger.i(TAG, "  Katman5 SWI69: état initial ignition=$ignition")
                            dispatchVehicleConditionIgnition(ignition)
                        }
                    } catch (e: Exception) {
                        AppLogger.d(TAG, "  Katman5 SWI69: getIgnitionState error: ${e.message}")
                    }
                }, 500L)

                true
            } catch (e: Exception) {
                AppLogger.w(TAG, "  Katman5 SWI69: registListener error: ${e.message}")
                false
            }
        }

        if (!trySetupGeneralClient()) {
            val h = Handler(Looper.getMainLooper())
            listOf(2_000L, 5_000L, 10_000L, 20_000L, 30_000L, 60_000L).forEach { delay ->
                h.postDelayed({ if (!sVcmCallbackRegistered) trySetupGeneralClient() }, delay)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Katman5 — VehicleConditionManager (IVehicleConditionService via IHubService)
    // SWI133 / SWI68 / SWI165
    // -------------------------------------------------------------------------

    private fun initKatman5(context: Context) {
        if (sVcmCallbackRegistered) return

        val launcherCtx = listOf(LAUNCHER68_PKG, LAUNCHER69_PKG).firstNotNullOfOrNull { pkg ->
            try {
                context.createPackageContext(
                    pkg,
                    android.content.Context.CONTEXT_INCLUDE_CODE or android.content.Context.CONTEXT_IGNORE_SECURITY
                )
            } catch (_: Exception) { null }
        } ?: run {
            AppLogger.w(TAG, "  Katman5: launcher package introuvable")
            return
        }

        val vcmClass = try {
            launcherCtx.classLoader.loadClass(VCM_CLASS)
        } catch (e: Exception) {
            AppLogger.w(TAG, "  Katman5: classe VCM non trouvée: ${e.message} — retry in 10s")
            Handler(Looper.getMainLooper()).postDelayed({ initKatman5(context.applicationContext) }, 10_000)
            return
        }

        // Tentative 1 : singleton déjà initialisé par le launcher
        val existing = try {
            val f = vcmClass.getDeclaredField("sVehicleConditionManager")
            f.isAccessible = true
            f.get(null)
        } catch (_: Exception) { null }

        if (existing != null) {
            AppLogger.i(TAG, "  Katman5: singleton VCM déjà existant ✓")
            sVcm = existing
            setupVcmCallback(existing)
            return
        }

        // Tentative 2 : appeler init(Context, IVehicleServiceListener)
        val initMethod = vcmClass.methods.firstOrNull { m ->
            m.name == "init" && m.parameterCount == 2 &&
            Context::class.java.isAssignableFrom(m.parameterTypes[0])
        }

        if (initMethod != null) {
            val listenerType = initMethod.parameterTypes[1]
            val listenerArg: Any? = if (listenerType.isInterface) {
                try {
                    java.lang.reflect.Proxy.newProxyInstance(
                        listenerType.classLoader, arrayOf(listenerType)
                    ) { _, method, args ->
                        when (method.name) {
                            "onServiceConnected" -> {
                                AppLogger.i(TAG, "  Katman5: onServiceConnected ✓")
                                val mgr = args?.getOrNull(0)
                                    ?.takeIf { it.javaClass.name.contains("VehicleConditionManager") }
                                val instance = mgr ?: try {
                                    val f = vcmClass.getDeclaredField("sVehicleConditionManager")
                                    f.isAccessible = true
                                    f.get(null)
                                } catch (_: Exception) { null }
                                if (instance != null) {
                                    sVcm = instance
                                    setupVcmCallback(instance)
                                }
                            }
                            "onServiceDisconnected" -> {
                                AppLogger.w(TAG, "  Katman5: onServiceDisconnected")
                                sVcmCallbackRegistered = false
                                sVcmListener = null
                            }
                        }
                        null
                    }
                } catch (e: Exception) {
                    AppLogger.d(TAG, "  Katman5: proxy init error: ${e.message}")
                    null
                }
            } else null

            try {
                initMethod.invoke(null, context.applicationContext, listenerArg)
                AppLogger.i(TAG, "  Katman5: VehicleConditionManager.init() called")
            } catch (e: Exception) {
                AppLogger.w(TAG, "  Katman5: init() error: ${e.message}")
            }
        } else {
            AppLogger.w(TAG, "  Katman5: init(Context, listener) non trouvé")
        }

        // Retries — singleton disponible après connexion asynchrone
        val h = Handler(Looper.getMainLooper())
        listOf(2_000L, 5_000L, 10_000L, 20_000L, 30_000L, 60_000L).forEach { delay ->
            h.postDelayed({
                if (!sVcmCallbackRegistered) {
                    val mgr = try {
                        val f = vcmClass.getDeclaredField("sVehicleConditionManager")
                        f.isAccessible = true
                        f.get(null)
                    } catch (_: Exception) { null }
                    if (mgr != null && sVcm == null) {
                        AppLogger.i(TAG, "  Katman5: singleton récupéré @${delay}ms")
                        sVcm = mgr
                        setupVcmCallback(mgr)
                    } else if (sVcm != null && !sVcmCallbackRegistered) {
                        setupVcmCallback(sVcm!!)
                    }
                }
            }, delay)
        }
    }

    private fun setupVcmCallback(vcm: Any) {
        if (sVcmCallbackRegistered) return

        val registerMethod = vcm.javaClass.methods.firstOrNull { m ->
            m.name == "registerVehicleConditionCallback" && m.parameterCount == 1
        } ?: vcm.javaClass.methods.firstOrNull { m ->
            m.name.startsWith("register") && m.parameterCount == 1 &&
            m.parameterTypes[0].isInterface &&
            m.parameterTypes[0].methods.any { it.name.contains("ConditionChange", ignoreCase = true) }
        } ?: run {
            AppLogger.w(TAG, "  Katman5: registerVehicleConditionCallback non trouvé — méthodes: ${
                vcm.javaClass.methods.filter { it.name.startsWith("register") }.joinToString { it.name }
            }")
            return
        }

        val callbackType = registerMethod.parameterTypes[0]
        AppLogger.i(TAG, "  Katman5: callback type = ${callbackType.name}")

        val proxy = try {
            java.lang.reflect.Proxy.newProxyInstance(
                callbackType.classLoader, arrayOf(callbackType)
            ) { _, method, args ->
                if (method.name.contains("ChangeEvent", ignoreCase = true) && args != null) {
                    val bean = args[0] ?: return@newProxyInstance null
                    try {
                        val ignition = bean.javaClass.getMethod("getVehicleIgnition").invoke(bean) as? Int
                        if (ignition != null) dispatchVehicleConditionIgnition(ignition)
                    } catch (e: Exception) {
                        AppLogger.w(TAG, "  Katman5: onChangeEvent parse error: ${e.message}")
                    }
                }
                null
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "  Katman5: proxy creation error: ${e.message}")
            return
        }

        try {
            registerMethod.invoke(vcm, proxy)
            sVcmListener = proxy
            sVcmCallbackRegistered = true
            AppLogger.i(TAG, "  Katman5: callback enregistré ✓")

            // Lecture immédiate (le callback ne se déclenche que sur CHANGEMENT)
            Handler(Looper.getMainLooper()).postDelayed({
                val ignition = try {
                    vcm.javaClass.getMethod("getVehicleIgnition").invoke(vcm) as? Int
                } catch (_: Exception) { null }
                if (ignition != null) {
                    AppLogger.i(TAG, "  Katman5: état initial = $ignition (${carIgnitionName(ignition)})")
                    dispatchVehicleConditionIgnition(ignition)
                }
            }, 500L)

        } catch (e: Exception) {
            AppLogger.w(TAG, "  Katman5: registerVehicleConditionCallback error: ${e.message}")
        }
    }

    private fun dispatchVehicleConditionIgnition(state: Int) {
        // Ne dispatcher que si l'état change réellement — évite les faux RUN répétés
        // que VehicleConditionManager envoie à chaque changement de condition véhicule
        // (changement de rapport D/N/R, etc.) alors que la voiture est déjà en RUN.
        // Au journal aussi, seulement au changement : en roulant, l'événement arrive toutes les
        // 100 ms (plus de 200 lignes identiques sur les 30 dernières secondes d'un trajet, SWI133).
        if (state == lastVcmIgnition?.state) return
        lastVcmIgnition = IgnitionEvent(state, SystemClock.elapsedRealtime())
        AppLogger.i(TAG, "  Katman5 event: ignition=$state (${carIgnitionName(state)})")
        val toNotify = vehicleConditionCallbacks.toList()
        if (toNotify.isEmpty()) return
        Handler(Looper.getMainLooper()).post { toNotify.forEach { it(state) } }
    }

    private fun carIgnitionName(state: Int) = when (state) {
        CarIgnitionItem.OFF       -> "OFF"
        CarIgnitionItem.ACCESSORY -> "ACC"
        CarIgnitionItem.RUN       -> "RUN/READY"
        CarIgnitionItem.CRANK     -> "CRANK"
        else                      -> "?(${state})"
    }

    // -------------------------------------------------------------------------
    // Diagnostic
    // -------------------------------------------------------------------------

    /**
     * Génère un rapport de diagnostic complet :
     * état des services, tests binder SWI132 en temps réel, dump AppLogger.
     * À appeler sur Dispatchers.IO (les TX binder sont bloquants).
     */
    fun buildDiagnosticReport(appVersion: String): String {
        val sb  = StringBuilder()
        val gen = FirmwareInfo.getGeneration()
        val sdf = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
        val now = sdf.format(java.util.Date())

        sb.appendLine("══ MG4Control — Diagnostic ══")
        sb.appendLine("Generated : $now")
        sb.appendLine("App       : v$appVersion")
        sb.appendLine("Firmware  : ${gen.name}")
        sb.appendLine()

        sb.appendLine("── Services ──")
        sb.appendLine("Katman1 CPM  : ${if (sCarPropertyManager != null) "✓" else "✗"}")
        sb.appendLine("Katman1 HVAC : ${if (sCarHvacManager    != null) "✓" else "✗"}")
        sb.appendLine("Katman4 créé : ${if (isKatman4VpmCreated())      "✓" else "✗"}")
        sb.appendLine("Katman4 prêt : ${if (isKatman4Ready())           "✓" else "✗"}")
        sb.appendLine("Binder vsett : ${if (sVehicleBinder    != null) "✓ OK" else "✗ null"}")
        val katman5Path = if (FirmwareInfo.isNewGenVsm() || gen == FirmwareInfo.Gen.SWI132)
            "ICarGeneralService" else "VehicleConditionMgr"
        sb.appendLine("Katman5 prêt : ${if (sVcmCallbackRegistered) "✓ ($katman5Path)" else "✗ ($katman5Path)"}")
        val ignition = lastVcmIgnition?.state ?: -1
        sb.appendLine("Katman5 ign  : ${carIgnitionName(ignition)} ($ignition)")
        sb.appendLine()

        // Sonde énergie : TOUS les relevés gardés, pas seulement le dernier — c'est leur
        // comparaison (avant et après un trajet, pendant et après une charge) qui répond.
        EnergyProbe.reports.forEach {
            sb.appendLine(it)
            sb.appendLine()
        }
        // Sonde pneus : tous les relevés gardés (Diagnostic et fenêtre Pneus), froids et chauds.
        TyreProbe.reports.forEach {
            sb.appendLine(it)
            sb.appendLine()
        }

        // Énergie intégrée (tension × courant) contre compteurs, trajet par trajet (issue #117) :
        // tout l'historique gardé, pour qu'un seul rapport couvre une semaine de trajets.
        sAppContext?.let { ctx ->
            val comparaisons = com.mg4.control.stats.StatsStore(ctx).energyChecks()
            if (comparaisons.isNotEmpty()) {
                sb.appendLine("── Énergie des trajets : intégrée contre compteurs ──")
                comparaisons.forEach { sb.appendLine(it) }
                sb.appendLine()
            }
        }

        // Alertes de vitesse SWI133 (2026-11-14) : l'appli Réglages d'origine écrit l'une OU l'autre
        // paire selon 0x1010027 (0 → 0x503005b/5c, sinon 0x503004e/4f), avec setIntPropertyRecovery.
        // MG4Control n'écrit que 4e/4f : ce relevé dit laquelle suit l'écran de la voiture.
        if (gen == FirmwareInfo.Gen.SWI133) {
            sb.appendLine("── SWI133 alertes de vitesse (VPM, lecture seule) ──")
            listOf(
                "config 0x1010027 (choisit la paire)" to 0x1010027,
                "TSR 0x5030049" to PROP_TSR_MODE,
                "survitesse 0x503004e" to PROP_OVERSPEED_ALARM,
                "limite changée 0x503004f" to PROP_SPEED_LIMIT_TONE,
                "survitesse (autre) 0x503005b" to 0x503005b,
                "limite changée (autre) 0x503005c" to 0x503005c,
            ).forEach { (nom, id) -> sb.appendLine("$nom = ${getIntPropertyVpm(id)}") }
            sb.appendLine()
        }

        // Sonde lumière/position : relevés des derniers READY et des ouvertures du Diagnostic.
        LightProbe.reports.forEach {
            sb.appendLine(it)
            sb.appendLine()
        }
        if (gen == FirmwareInfo.Gen.SWI132) {

            // ── Binder IVehicleSettingService ─────────────────────────────
            sb.appendLine("── SWI132 Binder (IVehicleSettingService) ──")
            val binderOk = sVehicleBinder != null
            sb.appendLine("Binder présent   : ${if (binderOk) "✓" else "✗ null → toutes alertes KO"}")
            if (binderOk) {
                val alive = try { sVehicleBinder!!.pingBinder() } catch (_: Exception) { false }
                sb.appendLine("pingBinder       : ${if (alive) "✓ vivant" else "✗ mort"}")
                val actualDesc = try { sVehicleBinder!!.interfaceDescriptor ?: "null" }
                                 catch (_: Exception) { "exception" }
                sb.appendLine("Descriptor attendu : $DESCRIPTOR_VSM132")
                sb.appendLine("Descriptor réel    : $actualDesc${
                    if (actualDesc == DESCRIPTOR_VSM132) " ✓" else " ← MISMATCH !"}")
            }
            sb.appendLine()

            // ── Alertes — lecture brute + interprétation ──────────────────
            fun fmtRaw(raw: Int, onVal: Int = 1): String = when {
                raw < 0  -> "$raw ← ERREUR (SELinux ? binder mort ?)"
                raw == onVal -> "$raw → ON ✓"
                raw == 0 -> "$raw → OFF"
                else     -> "$raw → ?"
            }

            sb.appendLine("── SWI132 Alertes (GET) ──")
            val rawOverspeed  = swi132BinderGet(VSM132_TX_GET_OVERSPEED)
            val rawSlif       = swi132BinderGet(VSM132_TX_GET_SLIF)
            val rawSpeedLimit = swi132BinderGet(VSM132_TX_GET_SPEED_LIMIT)
            sb.appendLine("getOverSpeedSoundMode  (0x129) : ${fmtRaw(rawOverspeed)}")
            sb.appendLine("getSLIFWarningState    (0x058) : ${fmtRaw(rawSlif)}")
            sb.appendLine("getSpeedLimitSoundMode (0x12b) : ${fmtRaw(rawSpeedLimit)}")
            sb.appendLine()

            // ── Alertes — test SET aller-retour (écrit la valeur courante) ─
            // Si la valeur brute est lisible (≥ 0), on réécrit la même valeur pour tester
            // que le SET passe (sans modifier l'état réel de la voiture).
            sb.appendLine("── SWI132 Alertes (SET round-trip) ──")
            if (rawOverspeed >= 0) {
                val setOk = swi132BinderSet(VSM132_TX_OVERSPEED_SOUND, rawOverspeed)
                val verify = swi132BinderGet(VSM132_TX_GET_OVERSPEED)
                sb.appendLine("setOverSpeedSoundMode  (0x128) : ${if (setOk) "✓ écrit" else "✗ échec"}" +
                    " → relecture : ${fmtRaw(verify)}")
            } else {
                sb.appendLine("setOverSpeedSoundMode  (0x128) : skip (GET KO)")
            }
            if (rawSpeedLimit >= 0) {
                val setOk = swi132BinderSet(VSM132_TX_SPEED_LIMIT, rawSpeedLimit)
                val verify = swi132BinderGet(VSM132_TX_GET_SPEED_LIMIT)
                sb.appendLine("setSpeedLimitSoundMode (0x12a) : ${if (setOk) "✓ écrit" else "✗ échec"}" +
                    " → relecture : ${fmtRaw(verify)}")
            } else {
                sb.appendLine("setSpeedLimitSoundMode (0x12a) : skip (GET KO)")
            }
            if (rawSlif >= 0) {
                val setOk = swi132BinderSet(VSM132_TX_SLIF_WARNING, rawSlif)
                val verify = swi132BinderGet(VSM132_TX_GET_SLIF)
                sb.appendLine("setSLIFWarningState    (0x057) : ${if (setOk) "✓ écrit" else "✗ échec"}" +
                    " → relecture : ${fmtRaw(verify)}")
            } else {
                sb.appendLine("setSLIFWarningState    (0x057) : skip (GET KO)")
            }
            sb.appendLine()

            // ── CarVehicleSettingClient (Katman4) ─────────────────────────
            sb.appendLine("── SWI132 CarVehicleSettingClient (sVsm=${if (sVsm != null) "✓" else "✗ null"}) ──")
            fun vsmGet(method: String): Int = try {
                (callVsm(method) as? Int) ?: -1
            } catch (_: Exception) { -1 }

            // ACC/TJA
            val accTjaRaw = getAccTjaMode()
            sb.appendLine("getAccTjaState   : ${when (accTjaRaw) {
                Swi68Mode.OFF -> "4 → OFF"
                Swi68Mode.ACC -> "1 → ACC"
                Swi68Mode.TJA -> "2 → TJA"
                -1            -> "-1 ← ERREUR"
                else          -> "$accTjaRaw → ?"
            }}")

            // AEB
            val fcwRaw = vsmGet("getFcwState")
            sb.appendLine("getFcwState      : ${when (fcwRaw) {
                2 -> "2 → AEB ON" ; 1 -> "1 → AEB OFF" ; -1 -> "-1 ← ERREUR" ; else -> "$fcwRaw → ?"
            }}")
            val fcwModeRaw = vsmGet("getFcwAutoBrakeMode")
            sb.appendLine("getFcwAutoBreak  : ${when (fcwModeRaw) {
                1 -> "1 → Alerte" ; 2 -> "2 → Al.+Frein" ; -1 -> "-1 ← ERREUR" ; else -> "$fcwModeRaw → ?"
            }}")
            val fcwSenRaw = vsmGet("getFcwSensitivity")
            sb.appendLine("getFcwSensitiv.  : ${when (fcwSenRaw) {
                1 -> "1 → Faible" ; 2 -> "2 → Standard" ; 3 -> "3 → Élevé" ; -1 -> "-1 ← ERREUR" ; else -> "$fcwSenRaw → ?"
            }}")

            // ELK
            val lasRaw = vsmGet("getLasMode")
            sb.appendLine("getLasMode (ELK) : ${when (lasRaw) {
                1 -> "1 → OFF" ; 2 -> "2 → Alerte" ; 3 -> "3 → Assist" ; 5 -> "5 → Urgence"
                -1 -> "-1 ← ERREUR" ; else -> "$lasRaw → ?"
            }}")

            // ── ALERTES via VSM (nouveau path — confirmé dans smali SWI132) ─
            sb.appendLine()
            sb.appendLine("── SWI132 Alertes via VSM (ICarVehicleSettingService) ──")
            val vsmOverspeed = vsmGet("getOverSpeedSoundMode")
            sb.appendLine("getOverSpeedSoundMode  : ${when {
                vsmOverspeed < 0  -> "-1 ← ERREUR (méthode absente ?)"
                vsmOverspeed == 0 -> "0 → OFF"
                else              -> "$vsmOverspeed → ON"
            }}")
            val vsmSpeedLimit = vsmGet("getSpeedLimitSoundMode")
            sb.appendLine("getSpeedLimitSoundMode : ${when {
                vsmSpeedLimit < 0  -> "-1 ← ERREUR (méthode absente ?)"
                vsmSpeedLimit == 0 -> "0 → OFF"
                else               -> "$vsmSpeedLimit → ON"
            }}")

            // TSR / SLIF
            val vsmSlif = vsmGet("getSLIFWarningState")
            sb.appendLine("getSLIFWarningState    : ${when {
                vsmSlif < 0 -> "-1 ← ERREUR (méthode absente ?)"
                vsmSlif == 0 -> "0 → TSR ON (convention SWI69)"
                vsmSlif == 1 -> "1 → TSR OFF (convention SWI69)"
                else -> "$vsmSlif → ?"
            }}")

            // Son d'alerte de voie (LAS)
            val vsmLasSound = vsmGet("getLasWarningSound")
            sb.appendLine("getLasWarningSound     : ${when {
                vsmLasSound < 0 -> "-1 ← ERREUR (méthode absente ?)"
                vsmLasSound == 2 -> "2 → ON"
                vsmLasSound == 1 -> "1 → OFF"
                else -> "$vsmLasSound → ?"
            }}")

            // Test SET round-trip via VSM (sans modifier l'état réel : on réécrit la valeur courante)
            sb.appendLine()
            sb.appendLine("── SWI132 SET round-trip via VSM ──")
            if (vsmOverspeed >= 0) {
                val setOk = callVsmVoid("setOverSpeedSoundMode", vsmOverspeed)
                val verify = vsmGet("getOverSpeedSoundMode")
                sb.appendLine("setOverSpeedSoundMode  : ${if (setOk) "✓" else "✗"} → relecture : $verify${
                    if (setOk && verify == vsmOverspeed) " ✓ cohérent" else if (setOk) " ← valeur changée !" else ""}")
            } else {
                sb.appendLine("setOverSpeedSoundMode  : skip (GET KO)")
            }
            if (vsmSpeedLimit >= 0) {
                val setOk = callVsmVoid("setSpeedLimitSoundMode", vsmSpeedLimit)
                val verify = vsmGet("getSpeedLimitSoundMode")
                sb.appendLine("setSpeedLimitSoundMode : ${if (setOk) "✓" else "✗"} → relecture : $verify${
                    if (setOk && verify == vsmSpeedLimit) " ✓ cohérent" else if (setOk) " ← valeur changée !" else ""}")
            } else {
                sb.appendLine("setSpeedLimitSoundMode : skip (GET KO)")
            }
            if (vsmSlif >= 0) {
                val setOk = callVsmVoid("setSLIFWarningState", vsmSlif)
                val verify = vsmGet("getSLIFWarningState")
                sb.appendLine("setSLIFWarningState    : ${if (setOk) "✓" else "✗"} → relecture : $verify${
                    if (setOk && verify == vsmSlif) " ✓ cohérent" else if (setOk) " ← valeur changée !" else ""}")
            } else {
                sb.appendLine("setSLIFWarningState    : skip (GET KO)")
            }

            // Éco
            val enduranceRaw = vsmGet("getEnduranceMode")
            sb.appendLine()
            sb.appendLine("getEnduranceMode : ${when (enduranceRaw) {
                1 -> "1 → Éco ON" ; 0 -> "0 → Éco OFF" ; -1 -> "-1 ← ERREUR" ; else -> "$enduranceRaw → ?"
            }}")
            sb.appendLine()
        }

        // Le journal n'est plus recopié ici (2026-11-12) : le diagnostic l'ajoutait une seconde
        // fois à la suite, et 2000 lignes dans la fenêtre ralentiraient son affichage.
        return sb.toString()
    }

    // ── Contrôle audio (CarAdapterService vendor SAIC) — A9 uniquement ──────────
    //
    // Le service vendor `com.saicmotor.caradapter` (descripteur ICarAudioService)
    // n'existe QUE sur la famille A9 (SWI69/131/132). Sur old-SDK (SWI133/68/165)
    // il est absent → on ne tente même pas le bind (cf. initAudio).
    // Codes de transaction vérifiés identiques sur les 3 A9 (ICarAudioService$Stub).

    /** A9 (SWI69/131/132) : loudness via le service vendor caradapter (ICarAudioService). */
    private fun isA9Sound(): Boolean =
        FirmwareInfo.isNewGenVsm() || FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI132

    /** Ancien SDK (SWI133/68/165) : loudness via SmartSoundManager (SDK systemsettings). */
    private fun isOldSdkSound(): Boolean {
        val gen = FirmwareInfo.getGeneration()
        return gen == FirmwareInfo.Gen.SWI133 || gen == FirmwareInfo.Gen.SWI68 || gen == FirmwareInfo.Gen.SWI165
    }

    private const val DESCRIPTOR_CARADAPTER = "com.saicmotor.carapi.ICarAdapterService"
    private const val TX_QUERY_AUDIO_CLIENT = 1
    private const val HELPER_AUDIO_CODE     = 10

    @Volatile private var sCarAdapterBinder: IBinder? = null
    @Volatile private var sAudioHelper: IBinder? = null
    @Volatile private var sAudioDescriptor: String = ""
    @Volatile private var sAudioServiceConn: ServiceConnection? = null

    fun initAudio(context: Context) {
        // Le bind caradapter ne concerne que l'A9. Sur old-SDK, le loudness passe par
        // SmartSoundManager (initialisé dans le flux Katman4), donc rien à binder ici.
        if (!isA9Sound()) return
        if (sAudioHelper?.isBinderAlive == true) return
        if (sAudioServiceConn != null) return
        val intent = Intent().apply {
            setClassName("com.saicmotor.caradapter", "com.saicmotor.caradapter.service.CarAdapterService")
        }
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                sCarAdapterBinder = binder
                AppLogger.i(TAG, "  Audio: CarAdapterService connecté ✓")
                CoroutineScope(Dispatchers.IO).launch { tryGetAudioHelper() }
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                sCarAdapterBinder = null; sAudioHelper = null
            }
        }
        sAudioServiceConn = conn
        try {
            val bound = context.applicationContext.bindService(intent, conn, Context.BIND_AUTO_CREATE)
            if (!bound) {
                sAudioServiceConn = null
                Handler(Looper.getMainLooper()).postDelayed({ if (sAudioHelper == null) initAudio(context.applicationContext) }, 10_000L)
            }
        } catch (e: Exception) { sAudioServiceConn = null; AppLogger.w(TAG, "  Audio: bindService error: ${e.message}") }
    }

    private fun tryGetAudioHelper() {
        val svc = sCarAdapterBinder ?: return
        val data = Parcel.obtain(); val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(DESCRIPTOR_CARADAPTER)
            data.writeInt(HELPER_AUDIO_CODE)
            if (svc.transact(TX_QUERY_AUDIO_CLIENT, data, reply, 0)) {
                reply.readException()
                val helper = reply.readStrongBinder()
                if (helper != null && helper.isBinderAlive) {
                    sAudioHelper = helper; sAudioDescriptor = helper.interfaceDescriptor ?: ""
                    AppLogger.i(TAG, "  Audio: helper OK descriptor='$sAudioDescriptor'")
                } else {
                    Handler(Looper.getMainLooper()).postDelayed({ CoroutineScope(Dispatchers.IO).launch { tryGetAudioHelper() } }, 5_000)
                }
            }
        } finally { data.recycle(); reply.recycle() }
    }

    // ── Volume média — VOL_TYPE_MEDIA=0 ────────────────────────────────────────
    // Routage par firmware : old-SDK (133/68/165) → SmartSoundManager (reflection) ;
    // A9 (69/131/132) → ICarAudioService via binder caradapter (tx getMax=0x5 / getVol=0x6 / setVol=0x7).
    private const val VOL_TYPE_MEDIA    = 0
    private const val AUDIO_GET_MAX_VOL = 0x5
    private const val AUDIO_GET_VOLUME  = 0x6
    private const val AUDIO_SET_VOLUME  = 0x7

    private const val VOL_TAG = "MG4_VOL"

    // ── Volume de navigation (canal Navigation des sons, 2026-11-24) ───────────
    // Lu dans les firmwares. Ancien SDK (SWI133) : SmartSound VOL_TYPE_NAVIGATION = 4, que le
    // service (ISmartSoundBinder.setVolume) traduit en usage 12 = USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
    // celui du son. A9 (SWI69) : CarAdapterAudioManager.getGroupIdFromType REFUSE le type 4
    // (« volume type is illegal ») ; le curseur de navigation des Réglages (« guidage vocal »,
    // SoundSingleModel.onVolumeChanged) est le type 2, traduit en usage 11.
    private const val VOL_TYPE_NAV_OLD_SDK = 4
    private const val VOL_TYPE_NAV_A9      = 2

    /** Max du volume de navigation ; -1 si indisponible (firmware sans voie SAIC). */
    fun getNavVolumeMax(): Int {
        val v = when {
            isOldSdkSound() -> smartSoundGetInt("getMaxVolume", VOL_TYPE_NAV_OLD_SDK)
            isA9Sound()     -> audioGetArg(AUDIO_GET_MAX_VOL, VOL_TYPE_NAV_A9)
            else            -> -1
        }
        AppLogger.i(VOL_TAG, "getNavVolumeMax = $v [oldSdk=${isOldSdkSound()} a9=${isA9Sound()}]")
        return v
    }

    /** Volume de navigation courant ; -1 si indisponible. */
    fun getNavVolume(): Int {
        val v = when {
            isOldSdkSound() -> smartSoundGetInt("getVolume", VOL_TYPE_NAV_OLD_SDK)
            isA9Sound()     -> audioGetArg(AUDIO_GET_VOLUME, VOL_TYPE_NAV_A9)
            else            -> -1
        }
        AppLogger.i(VOL_TAG, "getNavVolume = $v")
        return v
    }

    /** Fixe le volume de navigation. */
    fun setNavVolume(level: Int): Boolean {
        val ok = when {
            isOldSdkSound() -> smartSoundSetVolume(level, VOL_TYPE_NAV_OLD_SDK)
            isA9Sound()     -> audioSet3(AUDIO_SET_VOLUME, VOL_TYPE_NAV_A9, level, 0)
            else            -> false
        }
        AppLogger.i(VOL_TAG, "setNavVolume($level) = $ok")
        return ok
    }

    /**
     * Le volume du son en cours (2026-12-13) : média, guidage GPS, voix, appel ou sonnerie, tel que la voiture
     * le désigne à sa propre touche de volume. Le média si elle ne répond pas. Une annonce CarPlay qui ne
     * baisse pas la musique n'y compte pas : la voiture la laisse de côté, donc nous aussi.
     */
    private fun volumeEnCours(): VolumeTarget {
        val (lu, cible) = when {
            isOldSdkSound() -> smartSoundGetInt("getCurrentAudioUsage").let { "usage $it" to VolumeTarget.ofUsage(it) }
            isA9Sound()     -> typeAudioCourant().let { "type ${it ?: "-"}" to VolumeTarget.ofA9Type(it ?: -1) }
            else            -> "inconnu" to VolumeTarget.MEDIA
        }
        AppLogger.i(VOL_TAG, "son en cours : $lu → volume ${cible.name}")
        return cible
    }

    private fun lireVolume(cible: VolumeTarget, max: Boolean): Int = when {
        isOldSdkSound() -> smartSoundGetInt(if (max) "getMaxVolume" else "getVolume", cible.oldSdkType)
        isA9Sound()     -> audioGetArg(if (max) AUDIO_GET_MAX_VOL else AUDIO_GET_VOLUME, cible.a9Type)
        else            -> -1
    }

    private fun ecrireVolume(cible: VolumeTarget, level: Int): Boolean = when {
        isOldSdkSound() -> smartSoundSetVolume(level, cible.oldSdkType)
        isA9Sound()     -> audioSet3(AUDIO_SET_VOLUME, cible.a9Type, level, 0)
        else            -> false
    }

    /**
     * Voies du volume média, dans l'ordre : SAIC (ancien SDK ou A9), puis le CarAudioManager
     * d'Android Automotive, puis AudioManager — ces deux replis viennent du fork sensoyg (firmware
     * turc DBI68, 2026-10-30), dont le SmartSoundManager ne répondait pas.
     *
     * Lecture, écriture et maximum passent par la MÊME voie : deux voies n'ont pas la même échelle
     * (0–30 côté SAIC, autre chose côté Android), un volume lu sur l'une et rendu sur l'autre serait
     * faux. La voie est la première qui donne un maximum.
     */
    enum class VoieVolume { SAIC, CAR_AUDIO, ANDROID }

    private fun voieVolume(): Pair<VoieVolume, Int>? {
        val saic = when {
            isOldSdkSound() -> smartSoundGetInt("getMaxVolume", VOL_TYPE_MEDIA)
            isA9Sound()     -> audioGetArg(AUDIO_GET_MAX_VOL, VOL_TYPE_MEDIA)
            else            -> -1
        }
        if (saic > 0) return VoieVolume.SAIC to saic
        val car = carAudioLire("getGroupMaxVolume")
        if (car > 0) return VoieVolume.CAR_AUDIO to car
        val android = androidAudioMax()
        if (android > 0) return VoieVolume.ANDROID to android
        return null
    }

    /** Voie du volume en ce moment (null : aucune). Sert à ne rendre un volume que sur sa voie. */
    fun mediaVolumeVoie(): VoieVolume? = voieVolume()?.first

    /** Max du volume média (borne le slider). -1 si indisponible. */
    fun getMediaVolumeMax(): Int {
        val voie = voieVolume()
        val v = voie?.second ?: -1
        AppLogger.i(VOL_TAG, "getMediaVolumeMax = $v via ${voie?.first ?: "aucune"}  [oldSdk=${isOldSdkSound()} a9=${isA9Sound()} smartSound=${sSmartSound != null} audioHelper=${sAudioHelper != null}]")
        return v
    }

    /** Volume média courant. -1 si indisponible. */
    fun getMediaVolume(): Int {
        val voie = voieVolume()?.first
        val v = when (voie) {
            VoieVolume.SAIC      -> if (isOldSdkSound()) smartSoundGetInt("getVolume", VOL_TYPE_MEDIA)
                                    else audioGetArg(AUDIO_GET_VOLUME, VOL_TYPE_MEDIA)
            VoieVolume.CAR_AUDIO -> carAudioLire("getGroupVolume")
            VoieVolume.ANDROID   -> androidAudioGet()
            null                 -> -1
        }
        AppLogger.i(VOL_TAG, "getMediaVolume = $v via ${voie ?: "aucune"}")
        return v
    }

    /** Fixe le volume média. setVolume(type, niveau, flags=0). */
    fun setMediaVolume(level: Int): Boolean {
        val voie = voieVolume()?.first
        val ok = when (voie) {
            VoieVolume.SAIC      -> if (isOldSdkSound()) smartSoundSetVolume(level)
                                    else audioSet3(AUDIO_SET_VOLUME, VOL_TYPE_MEDIA, level, 0)
            VoieVolume.CAR_AUDIO -> carAudioEcrire(level)
            VoieVolume.ANDROID   -> androidAudioSet(level)
            null                 -> false
        }
        AppLogger.i(VOL_TAG, "setMediaVolume($level) = $ok via ${voie ?: "aucune"}")
        return ok
    }

    // ── Replis Android : CarAudioManager (API Car) et AudioManager ─────────────
    // Les deux relisent après écriture : sur un AAOS où le son passe par le service du
    // constructeur, setStreamVolume peut ne rien changer sans lever d'erreur. Un « OK » sans
    // effet ferait croire que la baisse a eu lieu, et la restauration rendrait un volume faux.

    private fun carAudioManager(): Any? = sCar?.let { car ->
        runCatching { car.javaClass.getMethod("getCarManager", String::class.java).invoke(car, "audio") }.getOrNull()
    }

    /** Groupe de volume du média (USAGE_MEDIA = 1) ; 0 si la voiture ne le dit pas. */
    private fun carAudioGroupeMedia(cam: Any): Int = runCatching {
        (cam.javaClass.getMethod("getVolumeGroupIdForUsage", Int::class.javaPrimitiveType)
            .invoke(cam, android.media.AudioAttributes.USAGE_MEDIA) as Number).toInt()
    }.getOrDefault(0)

    /** getGroupVolume / getGroupMaxVolume : (groupe) sur Android 9, (zone, groupe) ensuite. -1 sinon. */
    private fun carAudioLire(methode: String): Int {
        val cam = carAudioManager() ?: return -1
        val groupe = carAudioGroupeMedia(cam)
        val i = Int::class.javaPrimitiveType
        return runCatching { (cam.javaClass.getMethod(methode, i).invoke(cam, groupe) as Number).toInt() }
            .recoverCatching { (cam.javaClass.getMethod(methode, i, i).invoke(cam, 0, groupe) as Number).toInt() }
            .getOrDefault(-1)
    }

    private fun carAudioEcrire(level: Int): Boolean {
        val cam = carAudioManager() ?: return false
        val groupe = carAudioGroupeMedia(cam)
        val i = Int::class.javaPrimitiveType
        val envoye = runCatching { cam.javaClass.getMethod("setGroupVolume", i, i, i).invoke(cam, groupe, level, 0) }
            .recoverCatching { cam.javaClass.getMethod("setGroupVolume", i, i, i, i).invoke(cam, 0, groupe, level, 0) }
            .isSuccess
        return envoye && carAudioLire("getGroupVolume") == level
    }

    private fun audioManager(): AudioManager? = sAppContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private fun androidAudioMax(): Int =
        runCatching { audioManager()?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrNull() ?: -1

    private fun androidAudioGet(): Int =
        runCatching { audioManager()?.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrNull() ?: -1

    /** setStreamVolume, puis pas à pas si la valeur n'a pas suivi ; vrai seulement si elle y est. */
    private fun androidAudioSet(level: Int): Boolean {
        val am = audioManager() ?: return false
        val cible = level.coerceIn(0, androidAudioMax().takeIf { it > 0 } ?: level)
        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, cible, 0) }
        val lu = androidAudioGet()
        if (lu == cible) return true
        if (lu < 0) return false
        val ecart = cible - lu
        val sens = if (ecart > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        runCatching { repeat(kotlin.math.abs(ecart)) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, sens, 0) } }
        return androidAudioGet() == cible
    }

    // old-SDK : SmartSoundManager (reflection)
    private fun smartSoundGetInt(method: String, arg: Int): Int {
        val m = sSmartSound ?: return -1
        return try { m.javaClass.getMethod(method, Int::class.javaPrimitiveType).invoke(m, arg) as? Int ?: -1 }
        catch (_: Exception) { -1 }
    }
    private fun smartSoundGetInt(method: String): Int {
        val m = sSmartSound ?: return -1
        return try { m.javaClass.getMethod(method).invoke(m) as? Int ?: -1 } catch (_: Exception) { -1 }
    }
    private fun smartSoundSetVolume(level: Int, type: Int = VOL_TYPE_MEDIA): Boolean {
        val m = sSmartSound ?: return false
        return try {
            m.javaClass.getMethod("setVolume", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .invoke(m, type, level, 0); true
        } catch (e: Exception) { AppLogger.w(TAG, "setVolume($type) oldSdk exc: ${e.message}"); false }
    }

    // A9 : ICarAudioService via binder. getVolume(usage)/getMaxVolume(usage) = 1 arg ; setVolume(usage,val,flags) = 3 args.
    private fun audioGetArg(txCode: Int, arg: Int): Int {
        val h = sAudioHelper ?: return -1
        if (!h.isBinderAlive) { sAudioHelper = null; return -1 }
        val data = Parcel.obtain(); val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(sAudioDescriptor); data.writeInt(arg)
            if (h.transact(txCode, data, reply, 0)) { reply.readException(); reply.readInt() } else -1
        } catch (_: Exception) { -1 } finally { data.recycle(); reply.recycle() }
    }
    private fun audioSet3(txCode: Int, a: Int, b: Int, c: Int): Boolean {
        val h = sAudioHelper ?: return false
        if (!h.isBinderAlive) { sAudioHelper = null; return false }
        val data = Parcel.obtain(); val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(sAudioDescriptor); data.writeInt(a); data.writeInt(b); data.writeInt(c)
            h.transact(txCode, data, reply, 0).also { if (it) reply.readException() }
        } catch (_: Exception) { false } finally { data.recycle(); reply.recycle() }
    }

    // ── Baisse du volume à l'ouverture d'une porte avant (v1 : SWI133) ──────────
    // Détection via l'API Car AOSP **CarPropertyManager** (service "property") + permission
    // CAR_VENDOR_EXTENSION (déjà déclarée). IDs portes AVANT confirmés par un utilisateur :
    // FL/FR "ratio" (taux d'ouverture, >0 = ouverte) + "mode". Le SDK SAIC (getIntProperty)
    // ne les lisait pas. Poll ~700ms, change-only (log MG4_DOOR), baisse à l'ouverture.
    // Pas de restauration. Connexion Car async (createCar + ServiceConnection).

    private const val DOORWATCH_TAG = "MG4_DOOR"
    // Signal d'ouverture confirmé sur SWI133 : DLOCK_DOOR_OPEN_STS (propriété de zone PORTE),
    // areaId 0x1 = porte AV-gauche, 0x4 = AV-droite ; valeur 1 = ouverte, 0 = fermée.
    private const val DOOR_OPEN_PROP = 0x2640c623
    private val DOOR_FRONT_AREAS = intArrayOf(0x1, 0x4)
    private val sDoorReadLast = HashMap<Int, Int>()
    @Volatile private var sDoorSubProperty = false   // voie A : property.registerListener attachée
    @Volatile private var sDoorSubDoorlock = false   // voie B : doorlock.registerCallback attachée
    @Volatile private var sDoorWatcherOn = false
    @Volatile private var sCarInstance: Any? = null
    @Volatile private var sCarPropMgr: Any? = null   // CarPropertyManager (service "property")
    @Volatile private var sCarDoorMgr: Any? = null   // CarDoorLockManager (service "doorlock")
    @Volatile private var sDoorConnecting = false
    @Volatile private var sAnyFrontOpenPrev = false
    /** Front d'ouverture d'une porte avant, pour les sons d'automatisation (issue #161) : l'une ou l'autre. */
    private val sFrontDoorListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    private val sFrontDoorCloseListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    @Volatile private var sFrontOpenForListeners = false
    @Volatile private var sVolumeBeforeDrop = -1     // volume mémorisé à l'ouverture (pour restauration)

    // ────────────────────────────────────────────────────────────────────────
    // Pistes audio : suivant / précédent / lecture-pause
    // ────────────────────────────────────────────────────────────────────────

    private const val MEDIA_TAG = "MG4_MEDIA"

    /**
     * ⚠️ LES TOUCHES MÉDIA D'ANDROID NE SUFFISENT PAS ICI. Mesuré sur véhicule, pas supposé.
     *
     * `dispatchMediaKeyEvent` ne peut atteindre qu'une **MediaSession**. Or la sonde
     * [runMediaDiag] n'en a trouvé qu'UNE sur la voiture : `com.android.bluetooth`. Ni les
     * sources d'origine (radio, USB) ni Android Auto n'en publient. La touche partait donc dans
     * le vide — sans la moindre erreur, ce qui la rendait indiscernable d'un envoi réussi.
     *
     * Le launcher ne passe pas par là. `MediaPlayControlManager.next()`, décompilé, appelle un
     * binder DIFFÉRENT selon la source active. Tout transite par un service unique,
     * [MEDIA_PKG] / [MEDIA_CLS], dont **l'action de l'intent choisit l'interface rendue**.
     */
    private const val MEDIA_PKG = "com.saicmotor.service.media"
    private const val MEDIA_CLS = "com.saicmotor.service.media.MediaService"

    // Actions de liaison et descripteurs AIDL — relevés dans le smali du launcher SWI133.
    private const val ACT_MEDIA   = "com.saicmotor.service.media.MEDIA_PLAYER_ACTION"
    private const val ACT_CPAA    = "com.saicmotor.service.media.CPAA_PLAYER_ACTION"
    private const val ACT_BT      = "com.saicmotor.service.media.BT_MUSIC_ACTION"
    private const val ACT_USB     = "com.saicmotor.service.media.MUSIC_PLAYER_ACTION"
    private const val ACT_ONLINE  = "com.saicmotor.service.media.ONLINE_MUSIC_ACTION"
    private const val ACT_STATUS  = "com.saicmotor.service.media.PLAY_STATUS_ACTION"

    private const val DESC_MEDIA  = "com.saicmotor.sdk.media.IMediaPlayerBinderInterface"
    private const val DESC_CPAA   = "com.saicmotor.sdk.media.ICpAaBinderInterface"
    private const val DESC_BT     = "com.saicmotor.sdk.media.IBtMusicBinderInterface"
    private const val DESC_USB    = "com.saicmotor.sdk.media.IMusicPlayerBinderInterface"
    private const val DESC_ONLINE = "com.saicmotor.sdk.media.IOnlineMusicBinderInterface"
    private const val DESC_STATUS = "com.saicmotor.sdk.media.IPlayStatusBinderInterface"

    /**
     * Valeurs rendues par `getCurrentMediaSource`.
     *
     * ⚠️ L'espace de valeurs est HYBRIDE, et ça ne se devine pas : le SDK y mélange ses
     * `MEDIA_TYPE_*` (petits entiers) et ses `*_SOURCE_CODE` (0x12, 0x32, 0x46). Il ne suit même
     * pas `MEDIA_TYPE_*` : la voiture annonce 6 pour l'USB, que le SDK appelle ONLINE_MUSIC.
     * Toutes les valeurs ci-dessous sont maintenant relevées ou tirées du SDK ; pour un code
     * inconnu, l'identification de secours plus bas demande aux lecteurs lequel joue.
     */
    private const val SRC_RADIO_MIN = 1       // 1 radio, 2 FM, 3 AM, 4 DAB
    private const val SRC_RADIO_MAX = 4
    private const val SRC_BT        = 5       // certain (relevé véhicule 2026-08-26)
    // Relevés sur SWI133 le 2026-10-15 (cycle de sources, écran conforme) : 6 et 7 étaient
    // inversés en « candidats » — avec l'USB en lecture, les raccourcis média s'adressaient
    // alors au lecteur EN LIGNE.
    private const val SRC_USB       = 6       // certain (relevé véhicule 2026-10-15)
    private const val SRC_ONLINE    = 0xe     // certain (relevé véhicule 2026-10-15)
    private const val SRC_USB_VIDEO = 0x12    // certain (USB_VIDEO_SOURCE_CODE)
    private const val SRC_CARPLAY   = 0x32    // certain (CP_MEDIA_SOURCE_CODE)
    private const val SRC_AA        = 0x46    // certain (AA_MEDIA_SOURCE_CODE)

    /** États de lecture (`MediaConstants`) : seul START vaut « en train de jouer ». */
    private const val PLAYER_STATUS_START = 3

    // ── Service radio : un service à part, avec sa propre interface ──
    private const val RADIO_PKG  = "com.saicmotor.service.radio"
    private const val RADIO_ACT  = "com.saicmotor.service.radio.radioservice"
    private const val DESC_RADIO = "com.saicmotor.sdk.radio.IRadioAppService"
    private const val RADIO_NEXT       = 0xd
    private const val RADIO_PREV       = 0xe
    private const val RADIO_INFO       = 0x13   // getCurrentRadioInfo → RadioBean
    private const val RADIO_PLAY       = 0x1b   // srcPlayRadio
    private const val RADIO_PAUSE      = 0x1c   // srcPauseRadio

    private fun nomSource(v: Int): String = when {
        v == 0 -> "aucune"
        v in SRC_RADIO_MIN..SRC_RADIO_MAX -> "radio"
        v == SRC_BT -> "Bluetooth"
        v == SRC_ONLINE -> "en ligne"
        v == SRC_USB -> "USB"
        v == SRC_USB_VIDEO -> "vidéo USB"
        v == SRC_CARPLAY -> "CarPlay"
        v == SRC_AA -> "Android Auto"
        else -> "inconnue ($v)"
    }

    // ── Projection : le service allgo, hors SDK SAIC ────────────────────────
    //
    // CarPlay et Android Auto ne se pilotent PAS par le même chemin selon le firmware, et les
    // deux voies sont exactement complémentaires — vérifié dans les 6 launchers :
    //   • SWI133 : `ICpAaBinderInterface` du SDK média SAIC ;
    //   • SWI68 / 165 / 69 / 131 / 132 : ce service-ci, celui de la pile de projection allgo,
    //     que le launcher appelle lui-même.
    // Aucun firmware n'a les deux, aucun n'en est dépourvu.
    /**
     * Préfixe des paquets de la pile de projection allgo.
     *
     * Sert à RECONNAÎTRE sa session média pour ne surtout pas s'en servir — voir [sessionMedia].
     */
    private const val PREFIXE_PROJECTION = "com.allgo."

    private const val RUI_PKG = "com.allgo.rui"
    private const val RUI_CLS = "com.allgo.rui.RemoteUIService"
    private const val DESC_RUI = "com.allgo.rui.IRemoteUIService"
    private const val TX_RUI_MEDIA_KEY = 0x12   // sendMediaPlayControlKey(int) : int

    /**
     * Valeurs de `sendMediaPlayControlKey`, relevées dans les méthodes du launcher SWI68 :
     * `playRemoteUIyMusicResource`, `pauseRemoteUIyMusicResource`, `touchNextRemoteUiMusic`,
     * `touchPreviousRemoteUiMusic`. Ce ne sont PAS des keycodes Android — c'est une énumération
     * propre à allgo, qu'il aurait été impossible de deviner.
     *
     * Piste suivante et précédente se donnent en DEUX temps, appui puis relâchement, comme le
     * fait le launcher.
     */
    private const val RUI_PLAY      = 1
    private const val RUI_PAUSE     = 2
    private const val RUI_NEXT_DOWN = 7
    private const val RUI_PREV_DOWN = 8
    private const val RUI_NEXT_UP   = 11
    private const val RUI_PREV_UP   = 12

    /**
     * S'assure que le helper audio A9 est joignable, et le récupère sinon.
     *
     * ⚠️ Sans ça, sa perte était DÉFINITIVE pour la durée du processus, et personne ne s'en
     * apercevait :
     *  • [audioGetArg] et [audioSet3] mettent `sAudioHelper` à null dès que son binder meurt ;
     *  • [initAudio] refuse de refaire la liaison tant que `sAudioServiceConn` existe — or
     *    `onServiceDisconnected` ne l'efface pas ;
     *  • le helper est un binder de SECOND niveau, obtenu par une requête au CarAdapter : même
     *    quand ce dernier va bien, plus rien ne le redemande.
     *
     * Le volume basculait alors en silence sur `AudioManager`, jusqu'à la prochaine ouverture de
     * l'application — la seule à appeler [initAudio]. Vu de l'utilisateur : un volume qui
     * « marchait avant » et ne marche plus, sans rien avoir changé.
     */
    private fun assurerHelperAudio() {
        if (!isA9Sound()) return
        if (sAudioHelper?.isBinderAlive == true) return
        val ctx = sAppContext ?: return

        // Le CarAdapter répond encore : il suffit de lui redemander le helper.
        if (sCarAdapterBinder?.isBinderAlive == true) {
            AppLogger.i(VOL_TAG, "helper audio perdu — nouvelle requête au CarAdapter")
            tryGetAudioHelper()
            if (sAudioHelper?.isBinderAlive == true) return
        }

        // Le service lui-même est parti : on repart d'une liaison neuve. L'ancienne connexion
        // est détachée d'abord, sinon on en accumulerait une par tentative.
        AppLogger.i(VOL_TAG, "CarAdapter injoignable — nouvelle liaison audio")
        sAudioServiceConn?.let { conn ->
            runCatching { ctx.applicationContext.unbindService(conn) }
        }
        sAudioServiceConn = null
        sCarAdapterBinder = null
        initAudio(ctx)

        // La liaison est asynchrone. Sans cette attente, le premier appui échouerait et seul le
        // suivant agirait — un raccourci qui « marche une fois sur deux » est pire qu'un
        // raccourci qui ne marche pas, on ne sait pas quoi en conclure. L'appelant est déjà sur
        // un contexte IO, l'attente ne coûte rien à l'écran.
        val limite = SystemClock.uptimeMillis() + MEDIA_BIND_MS
        while (SystemClock.uptimeMillis() < limite) {
            if (sAudioHelper?.isBinderAlive == true) {
                AppLogger.i(VOL_TAG, "helper audio récupéré")
                return
            }
            try { Thread.sleep(40) } catch (_: InterruptedException) {}
        }
        AppLogger.w(VOL_TAG, "helper audio toujours absent après ${MEDIA_BIND_MS} ms — " +
            "le volume passera par AudioManager")
    }

    /** Envoie une commande à la pile de projection. Rend faux si le service ne répond pas. */
    private fun ruiEnvoyer(valeur: Int): Boolean = ruiCode(valeur) != null

    /** Réponse d'AllGo quand aucun téléphone n'est en projection chez lui. */
    private const val RUI_SANS_TELEPHONE = -1

    /** Comme [ruiEnvoyer], mais rend la réponse d'AllGo ; `null` si le service ne répond pas. */
    private fun ruiCode(valeur: Int): Int? {
        val binder = serviceBinder("", RUI_PKG, RUI_CLS) ?: return null
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESC_RUI)
            data.writeInt(valeur)
            binder.transact(TX_RUI_MEDIA_KEY, data, reply, 0)
            reply.readException()
            // La méthode rend -1 quand aucun téléphone n'est en projection, 0 sinon (décompilé,
            // `RemoteUIService`, SWI69) — sans dire si le téléphone a obéi.
            val retour = if (reply.dataAvail() > 0) reply.readInt() else 0
            AppLogger.i(MEDIA_TAG, "projection : sendMediaPlayControlKey($valeur) → $retour" +
                if (retour == RUI_SANS_TELEPHONE) " (aucun téléphone en projection)" else "")
            retour
        } catch (e: Exception) {
            AppLogger.w(MEDIA_TAG, "projection : commande $valeur refusée — ${(e.cause ?: e).message}")
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /**
     * Commande média de la projection par la voie allgo.
     *
     * [joue] décide du sens de la bascule lecture/pause : ce service n'expose pas d'état, c'est
     * l'appelant qui l'a déjà déterminé (session, ou `isMusicActive` à défaut).
     */
    private fun ruiMedia(cmd: CmdMedia, joue: Boolean): Boolean = when (cmd) {
        // Appui PUIS relâchement : un appui laissé « enfoncé » serait interprété comme une
        // avance rapide, c'est le rôle des deux codes distincts.
        CmdMedia.SUIVANT ->
            ruiEnvoyer(RUI_NEXT_DOWN) && ruiEnvoyer(RUI_NEXT_UP)
        CmdMedia.PRECEDENT ->
            ruiEnvoyer(RUI_PREV_DOWN) && ruiEnvoyer(RUI_PREV_UP)
        CmdMedia.LECTURE_PAUSE ->
            ruiEnvoyer(if (joue) RUI_PAUSE else RUI_PLAY)
    }

    private enum class CmdMedia { SUIVANT, PRECEDENT, LECTURE_PAUSE }

    // Accès croisé : onServiceConnected arrive sur le thread principal, la lecture se fait
    // depuis le contexte IO du raccourci. Des HashMap simples se corrompraient silencieusement.
    private val sMediaBinders = ConcurrentHashMap<String, IBinder>()
    private val sMediaConns = ConcurrentHashMap<String, ServiceConnection>()

    /**
     * Actions dont la liaison n'aboutit pas, avec l'instant du constat.
     *
     * ⚠️ Sans cette mémoire, un service absent du firmware coûtait [MEDIA_BIND_MS] à CHAQUE
     * appui : mesuré sur SWI68, où `CPAA_PLAYER_ACTION` n'existe pas, 1,2 s d'attente avant
     * même d'essayer la voie suivante. Un raccourci de volant qui répond en une seconde et
     * demie passe pour cassé, même quand il finit par agir.
     *
     * Le constat est daté plutôt que définitif : un service peut être simplement lent à
     * démarrer, et l'exclure pour toujours sur un seul échec serait excessif.
     */
    private val sMediaSansReponse = ConcurrentHashMap<String, Long>()

    /** Délai d'attente d'une liaison, en ms. */
    private const val MEDIA_BIND_MS = 1200L

    /** Durée pendant laquelle on ne retente pas une action qui n'a pas répondu. */
    private const val MEDIA_ABSENT_MS = 300_000L

    /**
     * Binder du service média pour une action donnée, ou null.
     *
     * La liaison est asynchrone alors qu'un appui sur le volant attend une action immédiate :
     * on attend donc brièvement le rattachement. C'est sans risque pour l'écran — tout le
     * chemin des raccourcis s'exécute déjà sur un contexte IO.
     *
     * Une action inconnue du firmware (SWI68/165 n'ont ni façade générique ni CarPlay/AA) fait
     * simplement échouer `bindService` : on rend null, et l'appelant passe au repli suivant.
     */
    private fun mediaBinder(action: String, attenteMs: Long = 1200): IBinder? =
        serviceBinder(action, MEDIA_PKG, MEDIA_CLS, attenteMs)

    /**
     * Binder d'un service SAIC, lié à la demande et mis en cache.
     *
     * [cls] est nul pour le service radio : il se lie par paquet + action, pas par classe —
     * c'est ainsi que `RadioOptionManager` procède, et une liaison par classe échouerait.
     */
    private fun serviceBinder(action: String, pkg: String, cls: String?,
                              attenteMs: Long = MEDIA_BIND_MS): IBinder? {
        // Clé de cache : l'action quand il y en a une, sinon le composant visé. Le service de
        // projection allgo se lie en effet par COMPOSANT seul, sans action — deux services
        // différents ne doivent pas se partager une entrée de cache.
        val cle = if (action.isEmpty()) "$pkg/$cls" else action
        sMediaBinders[cle]?.let { if (it.isBinderAlive) return it else sMediaBinders.remove(cle) }
        val ctx = sAppContext ?: return null

        // Cible déjà constatée sans réponse récemment : on rend la main tout de suite plutôt
        // que de refaire attendre l'utilisateur pour le même constat.
        sMediaSansReponse[cle]?.let { instant ->
            if (SystemClock.uptimeMillis() - instant < MEDIA_ABSENT_MS) return null
            sMediaSansReponse.remove(cle)
        }

        if (!sMediaConns.containsKey(cle)) {
            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    if (service != null) sMediaBinders[cle] = service
                    sMediaSansReponse.remove(cle)
                    AppLogger.i(MEDIA_TAG, "lié à ${cle.substringAfterLast('.')}")
                }
                override fun onServiceDisconnected(name: ComponentName?) {
                    sMediaBinders.remove(cle)
                    AppLogger.w(MEDIA_TAG, "liaison perdue : ${cle.substringAfterLast('.')}")
                }
                // Le service existe mais refuse CETTE action : son onBind rend null. Le système
                // nous le dit ici, immédiatement — inutile d'attendre le délai pour le découvrir.
                override fun onNullBinding(name: ComponentName?) {
                    sMediaSansReponse[cle] = SystemClock.uptimeMillis()
                    AppLogger.i(MEDIA_TAG, "${cle.substringAfterLast('.')} : " +
                        "le service ne fournit pas cette interface sur ce firmware")
                }
            }
            sMediaConns[cle] = conn
            val ok = try {
                val intent = if (action.isEmpty()) Intent() else Intent(action)
                if (cls != null) intent.setClassName(pkg, cls) else intent.setPackage(pkg)
                ctx.bindService(intent, conn, Context.BIND_AUTO_CREATE)
            } catch (e: Exception) {
                AppLogger.w(MEDIA_TAG, "bindService ${cle.substringAfterLast('.')} : " +
                    "${(e.cause ?: e).message}")
                false
            }
            if (!ok) {
                sMediaConns.remove(cle)
                sMediaSansReponse[cle] = SystemClock.uptimeMillis()
                AppLogger.w(MEDIA_TAG, "service indisponible pour " +
                    "${cle.substringAfterLast('.')} (absent de ce firmware ?)")
                return null
            }
        }

        val limite = SystemClock.uptimeMillis() + attenteMs
        while (SystemClock.uptimeMillis() < limite) {
            sMediaBinders[cle]?.let { return it }
            try { Thread.sleep(40) } catch (_: InterruptedException) {}
        }
        // Seule une attente COMPLÈTE vaut constat. La sonde de diagnostic interroge avec un
        // délai raccourci : en tirer une conclusion mettrait de côté un service simplement lent,
        // et le raccourci suivant en pâtirait sans raison.
        if (attenteMs >= MEDIA_BIND_MS) {
            sMediaSansReponse[cle] = SystemClock.uptimeMillis()
            AppLogger.w(MEDIA_TAG, "liaison ${cle.substringAfterLast('.')} non établie en " +
                "${attenteMs} ms — mise de côté ${MEDIA_ABSENT_MS / 1000} s")
        } else {
            AppLogger.w(MEDIA_TAG, "liaison ${cle.substringAfterLast('.')} non établie en " +
                "${attenteMs} ms (sondage court, aucun constat retenu)")
        }
        return null
    }

    /**
     * Appelle une méthode SANS ARGUMENT du service média.
     *
     * ⚠️ Volontairement séparé de [binderTransact] : celui-ci écrit un areaId et une valeur —
     * la forme des propriétés véhicule — et passe par le verrou de vitesse. Changer de piste
     * n'est pas un réglage de conduite ; le bloquer au-delà d'une certaine vitesse n'aurait
     * aucun sens.
     *
     * ⚠️ `transact` rend vrai dès que l'appel a été REÇU, pas qu'il a produit un effet. D'où le
     * journal à chaque étape : c'est lui, pas la valeur de retour, qui dira au volant quelle
     * voie a réellement agi.
     */
    private fun mediaTransact(action: String, descripteur: String, code: Int,
                              pkg: String = MEDIA_PKG, cls: String? = MEDIA_CLS,
                              arg: Int? = null): Boolean {
        val binder = serviceBinder(action, pkg, cls) ?: return false
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(descripteur)
            // ⚠️ Toutes ces méthodes ne sont pas sans argument. Omettre celui qu'attend le
            // service ne provoque aucune erreur : il lit un parcel vide et obtient 0 — une
            // valeur parfaitement valide, mais qui n'est pas celle voulue.
            if (arg != null) data.writeInt(arg)
            val ok = binder.transact(code, data, reply, 0)
            reply.readException()
            AppLogger.i(MEDIA_TAG, "${action.substringAfterLast('.')} tx=0x${Integer.toHexString(code)} → $ok")
            ok
        } catch (e: Exception) {
            AppLogger.w(MEDIA_TAG, "${action.substringAfterLast('.')} " +
                "tx=0x${Integer.toHexString(code)} : ${(e.cause ?: e).message}")
            false
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /**
     * Lit un entier rendu par une méthode sans argument du service média, ou null.
     *
     * Un `null` n'est pas un zéro : il signifie « la question n'a pas pu être posée ». Confondre
     * les deux ferait passer une source muette pour une source à l'arrêt.
     */
    private fun mediaLireInt(action: String, descripteur: String, code: Int): Int? {
        val binder = mediaBinder(action) ?: return null
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(descripteur)
            binder.transact(code, data, reply, 0)
            reply.readException()
            reply.readInt()
        } catch (e: Exception) {
            AppLogger.w(MEDIA_TAG, "${action.substringAfterLast('.')} " +
                "lecture tx=0x${Integer.toHexString(code)} : ${(e.cause ?: e).message}")
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /**
     * CarPlay / Android Auto joue-t-il ? `null` si on ne peut pas conclure.
     *
     * `getLastCpAaAudioInfoBean` (tx 0x7) rend un `AudioInfoBean` dont le champ `mPlayState`
     * vaut 3 en lecture — la carte média du launcher le compare à cette valeur exacte. Il faut
     * dérouler le bean dans l'ordre de son `writeToParcel` : id(long), durée(long), puis sept
     * chaînes, deux longs, une chaîne, et enfin **l'état(int)**.
     *
     * Sans cette lecture, la projection retombait sur `isMusicActive`, qui reste vrai deux à
     * trois secondes après une pause : le raccourci renvoyait une pause au lieu d'une reprise,
     * et il fallait patienter avant que la bascule redevienne possible.
     */
    private fun cpAaEnLecture(): Boolean? {
        val binder = serviceBinder(ACT_CPAA, MEDIA_PKG, MEDIA_CLS) ?: return null
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESC_CPAA)
            binder.transact(0x7, data, reply, 0)
            reply.readException()
            if (reply.readInt() == 0) return null       // bean nul : rien à conclure
            reply.readLong(); reply.readLong()          // id, durée
            repeat(7) { reply.readString() }            // nom, pochette, chemin, artiste, utilisateur, avatar, album
            reply.readLong(); reply.readLong()          // ajout, dernière lecture
            reply.readString()                          // position lisible
            val etat = reply.readInt()
            AppLogger.i(MEDIA_TAG, "état projection = $etat ($PLAYER_STATUS_START = en lecture)")
            etat == PLAYER_STATUS_START
        } catch (e: Exception) {
            AppLogger.w(MEDIA_TAG, "état projection illisible : ${(e.cause ?: e).message}")
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }
    /** Bande et état de la radio, lus en une seule interrogation. */
    private data class InfoRadio(val type: Int, val enLecture: Boolean)

    /**
     * Lit le `RadioBean` courant : bande écoutée et lecture en cours. `null` si illisible.
     *
     * Les deux informations viennent du même appel parce qu'elles sont dans le même bean, et
     * qu'une seconde interrogation donnerait au mieux le même résultat, au pire un résultat
     * décalé.
     *
     * ⚠️ Lecture dans l'ordre EXACT de `writeToParcel` : enable(byte), nom(String), rds(byte),
     * pochette(String), fréquence(int), **type(int)**, **état(int)**. C'est le seul endroit du
     * projet couplé à la sérialisation d'un bean SAIC — tout est sous try/catch, et un échec
     * vaut `null`, jamais une supposition.
     *
     * `isPlaying()` du SDK radio se résume à `getRadioState() == 1` ; `next()`/`previous()`, eux,
     * reçoivent `getRadioType()`.
     */
    private fun radioInfo(): InfoRadio? {
        val binder = serviceBinder(RADIO_ACT, RADIO_PKG, null) ?: return null
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESC_RADIO)
            binder.transact(RADIO_INFO, data, reply, 0)
            reply.readException()
            if (reply.readInt() == 0) return null      // bean nul
            reply.readByte(); reply.readString()       // enable, nom
            reply.readByte(); reply.readString()       // rds, pochette
            reply.readInt()                            // fréquence
            val type = reply.readInt()
            val etat = reply.readInt()
            journalMedia("radio : type=$type état=$etat (1 = en lecture)")
            InfoRadio(type, etat == 1)
        } catch (e: Exception) {
            AppLogger.w(MEDIA_TAG, "état radio illisible : ${(e.cause ?: e).message}")
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /** Dernière source courante écrite au journal : une ligne par changement, pas par lecture. */
    @Volatile private var sSourceCouranteLoguee: Int? = null

    /** Source audio réellement active, ou -1 si le service SAIC ne répond pas. */
    private fun mediaSourceCourante(): Int {
        val v = mediaLireInt(ACT_STATUS, DESC_STATUS, 0x9) ?: return -1   // getCurrentMediaSource
        if (v != sSourceCouranteLoguee) {
            sSourceCouranteLoguee = v
            journalMedia("source courante = $v (${nomSource(v)})")
        }
        return v
    }

    /**
     * La source est-elle en train de jouer ?
     *
     * ⚠️ On interroge la SOURCE quand elle sait répondre, et `isMusicActive` seulement à défaut.
     * Ce dernier reste vrai un moment après un arrêt — c'est ce qui obligeait à patienter une à
     * trois secondes entre deux appuis : le second appui relisait « ça joue encore » et envoyait
     * une seconde pause au lieu d'une lecture.
     */
    private fun enLecture(source: Int): Boolean {
        val reel = when (source) {
            // getPlayState : booléen sérialisé en int.
            SRC_BT -> mediaLireInt(ACT_BT, DESC_BT, 0x9)?.let { it != 0 }
            // getPlayerStatus : un état parmi PLAYER_STATUS_*.
            SRC_ONLINE -> mediaLireInt(ACT_ONLINE, DESC_ONLINE, 0x6)?.let { it == PLAYER_STATUS_START }
            // La projection expose son état dans son bean, pas par un getter direct.
            SRC_CARPLAY, SRC_AA -> cpAaEnLecture()
            else -> null
        }
        if (reel != null) {
            journalMedia("état de lecture (source ${nomSource(source)}) = $reel")
            return reel
        }
        // Les sessions AVANT isMusicActive : elles disent un état réel, lui reste vrai
        // plusieurs secondes après un arrêt. Sans cet ordre, la projection sur SWI68 et SWI165 —
        // où l interface CarPlay/AA du SDK n existe pas, donc où l état n est jamais exposé —
        // gardait le drapeau trompeur, et une pause suivie d une reprise renvoyait une pause.
        val parSession = sessionJoue()
        if (parSession != null) {
            journalMedia("état non exposé par ${nomSource(source)} — sessions = $parSession")
            return parSession
        }
        val repli = musiqueEnCours()
        journalMedia("état non exposé par ${nomSource(source)} et sessions muettes — " +
            "repli isMusicActive = $repli")
        return repli
    }

    /** Vrai si quelque chose joue — sert à choisir entre `play` et `pause`. */
    /**
     * Un média joue-t-il ? Pour la valeur « Média en cours » des automatisations, des bulles et de
     * l'écran conducteur (2026-11-12) : `isMusicActive` restait faux avec le lecteur de la voiture,
     * la valeur affichait toujours OFF. Même lecture que la pause en quittant (issue #235), sans
     * journal — elle est relue toutes les 5 s. Sur le fil principal, la liaison au service média
     * pourrait attendre : la dernière valeur lue, à défaut les sessions.
     */
    fun isMediaPlaying(): Boolean? {
        if (Looper.myLooper() == Looper.getMainLooper()) return sDernierMediaJoue ?: sessionJoue() ?: musiqueEnCours()
        sMediaSilencieux.set(true)
        return try {
            mediaJoue().also { sDernierMediaJoue = it }
        } catch (e: Exception) {
            null
        } finally {
            sMediaSilencieux.set(false)
        }
    }

    @Volatile private var sDernierMediaJoue: Boolean? = null
    /** Vrai pendant [isMediaPlaying] : l'état de lecture se relit sans remplir le journal. */
    private val sMediaSilencieux = ThreadLocal<Boolean>()

    private fun journalMedia(message: String) {
        if (sMediaSilencieux.get() != true) AppLogger.i(MEDIA_TAG, message)
    }

    private fun musiqueEnCours(): Boolean =
        (sAppContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.isMusicActive == true

    /**
     * Exécute une commande média en essayant les voies dans l'ordre de fiabilité décroissante.
     *
     * 1. **La source déclarée par le service** : c'est la seule voie déterministe, celle que le
     *    launcher emprunte lui-même.
     * 2. **La façade générique** `MEDIA_PLAYER_ACTION`, qui n'aiguille pas — utile quand la
     *    source courante est illisible ou inconnue de notre table. Absente de SWI68/165.
     * 3. **CarPlay / Android Auto**, interface dédiée. Absente elle aussi de SWI68/165.
     * 4. **La touche média Android**, dernier recours : c'est la seule voie sur les firmwares A9,
     *    où ce service SAIC n'existe pas, et la seule qui atteigne une session Bluetooth.
     */
    /** `getCurrentAudioType` de `ICarAudioService` (A9). */
    private const val AUDIO_GET_CURRENT_TYPE = 0x2c

    /**
     * Type de son en cours déclaré par le véhicule sur A9, ou `null` si indisponible.
     *
     * Valeurs lues dans le service (2026-12-13) : 0 média, 1 appel, 2 navigation et voix, 3 sonnerie,
     * 5 notification (SWI69, SWI132). Elles disent quel VOLUME régler ([volumeEnCours]), pas quelle source
     * joue : la radio et le Bluetooth rendent tous deux 0. Pour choisir la source, la sonde reste un relevé.
     *
     * Le problème mesuré sur SWI132 : quand un téléphone est connecté, la session Bluetooth et
     * celle de la radio se déclarent **toutes deux en lecture**. Relevé sur un essai radio :
     * 18 fois la radio retenue, 16 fois le Bluetooth — un tirage au sort. Départager par
     * l'ordre de la liste ne peut pas marcher.
     *
     * Même code (0x2c) dans le service des quatre extraits A9 : SWI69, SWI131, SWI132 et SWI173 ; seul le
     * launcher SWI131 a une interface plus ancienne. Refusé ailleurs sans effet de bord.
     */
    private fun typeAudioCourant(): Int? {
        if (!isA9Sound()) return null
        val h = sAudioHelper ?: return null
        if (!h.isBinderAlive) return null
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(sAudioDescriptor)
            if (!h.transact(AUDIO_GET_CURRENT_TYPE, data, reply, 0)) return null
            reply.readException()
            reply.readInt()
        } catch (e: Exception) {
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /**
     * Une session est-elle en lecture ? `null` si on ne peut pas les consulter.
     *
     * ⚠️ Sert à décider du sens de la bascule pour la projection, à la place de `isMusicActive`.
     * Ce dernier reste vrai plusieurs secondes après un arrêt — le piège déjà rencontré sur les
     * autres sources : après une pause, on renvoyait une pause au lieu d'une reprise.
     */
    private fun sessionJoue(): Boolean? {
        val ctx = sAppContext ?: return null
        val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            ?: return null
        return try {
            msm.getActiveSessions(null)
                .any { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Pilotage par **session média** — la voie du framework Android.
     *
     * C'est ainsi que le launcher d'origine procède sur les firmwares A9 : son `MediaModel`
     * appelle `MediaSessionManager.getActiveSessions()` puis les `TransportControls` du
     * contrôleur. Chaque source y publie son propre MediaBrowserService (Bluetooth, projection
     * allgo, CarPlay, en ligne, USB). C'est donc la seule voie sur A9, où le service média SAIC
     * n'existe pas — et le seul recours pour CarPlay/Android Auto sur SWI68 et SWI165, dont le
     * SDK média ne contient pas l'interface de projection.
     *
     * ⚠️ SÛRE PAR CONSTRUCTION, contrairement à l'envoi d'une touche média : on ne commande que
     * la session dont l'état DÉCLARE qu'elle joue — c'est-à-dire la source déjà audible. Elle ne
     * peut donc pas réveiller une source endormie, l'erreur qui faisait changer de source.
     * Seule exception, la reprise : elle n'agit que si AUCUNE session ne joue.
     */
    private fun sessionMedia(cmd: CmdMedia): Boolean {
        val ctx = sAppContext ?: return false
        val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            ?: return false
        val sessions: List<MediaController> = try {
            msm.getActiveSessions(null)
        } catch (e: SecurityException) {
            AppLogger.w(MEDIA_TAG, "sessions inaccessibles — MEDIA_CONTENT_CONTROL absente " +
                "de cette build ? (${e.message})")
            return false
        } catch (e: Exception) {
            AppLogger.w(MEDIA_TAG, "sessions illisibles : ${(e.cause ?: e).message}")
            return false
        }

        // SONDE : plusieurs sessions qui se déclarent en lecture EN MÊME TEMPS, c'est le cas
        // qu'on ne sait pas trancher. On le journalise avec le type audio du véhicule — le
        // choix ci-dessous, lui, est inchangé.
        val enLecture = sessions.filter { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        if (enLecture.size > 1) {
            AppLogger.w(MEDIA_TAG, "AMBIGU : ${enLecture.size} sessions se déclarent en lecture " +
                "(${enLecture.joinToString { it.packageName ?: "?" }}) — type audio véhicule = " +
                "${typeAudioCourant() ?: "non exposé"} — retenue : ${enLecture[0].packageName}")
        }
        val joue = enLecture.firstOrNull()
        val cible = joue
            ?: if (cmd == CmdMedia.LECTURE_PAUSE)
                   // ⚠️ Pour REPRENDRE, on ne demande pas un état précis mais une CAPACITÉ.
                   // Exiger STATE_PAUSED était trop strict : mesuré sur SWI132, la radio mise en
                   // pause ne se déclare pas forcément « en pause » — elle peut annoncer arrêtée
                   // ou aucun état. On ne trouvait alors aucune cible et la reprise était
                   // impossible, alors que la pause fonctionnait parfaitement.
                   //
                   // La liste est ordonnée par priorité : la première session capable de
                   // reprendre est la plus récemment active, donc celle que l'utilisateur veut.
                   sessions.firstOrNull {
                       ((it.playbackState?.actions ?: 0L) and
                           (PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE)) != 0L
                   }
               else null

        if (cible == null) {
            AppLogger.i(MEDIA_TAG, "aucune session exploitable parmi ${sessions.size} " +
                "(${sessions.joinToString { "${it.packageName}:${it.playbackState?.state}" }})")
            return false
        }

        // ⚠️ LA SESSION DE PROJECTION EST À ÉCARTER, quoi qu'elle déclare.
        //
        // Mesuré sur deux véhicules : elle annonce PAUSE, PLAY et PLAY_PAUSE (actions=0x240286)
        // et n'en honore AUCUN — sur SWI132, lecture et pause restaient sans effet alors que
        // `déclarée=true`. Elle n'annonce pas non plus les changements de piste, qui ne
        // marchaient pas davantage sur SWI131.
        //
        // Autrement dit, ses déclarations ne valent rien. Le service allgo, lui, fonctionne pour
        // les trois commandes : on lui rend la main immédiatement plutôt que de perdre l'appui
        // dans une session qui acquiesce sans agir.
        if (cible.packageName?.startsWith(PREFIXE_PROJECTION) == true) {
            AppLogger.i(MEDIA_TAG, "session ${cible.packageName} = projection — écartée, " +
                "ses déclarations ne sont pas honorées (voie allgo)")
            return false
        }

        // Une session annonce ce qu'elle sait faire dans `actions`. Ignorer cette déclaration
        // revient à parler dans le vide : `skipToNext()` sur une session qui ne déclare pas
        // ACTION_SKIP_TO_NEXT ne lève rien et ne fait rien — exactement ce qu'a vécu le testeur
        // SWI131 sur Android Auto, session trouvée et en lecture, commande sans effet.
        val actions = cible.playbackState?.actions ?: 0L
        val requise = when (cmd) {
            CmdMedia.SUIVANT -> PlaybackState.ACTION_SKIP_TO_NEXT
            CmdMedia.PRECEDENT -> PlaybackState.ACTION_SKIP_TO_PREVIOUS
            CmdMedia.LECTURE_PAUSE ->
                PlaybackState.ACTION_PLAY_PAUSE or
                    (if (joue != null) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY)
        }
        val declaree = (actions and requise) != 0L
        AppLogger.i(MEDIA_TAG, "session ${cible.packageName} état=${cible.playbackState?.state} " +
            "actions=0x${java.lang.Long.toHexString(actions)} ${cmd.name} déclarée=$declaree")

        return try {
            if (declaree) {
                when (cmd) {
                    CmdMedia.SUIVANT -> cible.transportControls.skipToNext()
                    CmdMedia.PRECEDENT -> cible.transportControls.skipToPrevious()
                    CmdMedia.LECTURE_PAUSE ->
                        if (joue != null) cible.transportControls.pause()
                        else cible.transportControls.play()
                }
            } else {
                // Action non déclarée : on ne tente RIEN par cette voie et on rend la main.
                //
                // Le bouton média envoyé à la session avait été essayé ici — sans effet, mesuré
                // sur SWI68 et SWI131. La vraie réponse pour la projection est le service allgo,
                // et rendre « vrai » à tort empêcherait l'appelant de l'essayer.
                AppLogger.i(MEDIA_TAG, "${cmd.name} non déclarée par ${cible.packageName} — " +
                    "voie session abandonnée")
                return false
            }
            true
        } catch (e: Exception) {
            AppLogger.w(MEDIA_TAG, "commande de session refusée : ${(e.cause ?: e).message}")
            false
        }
    }

    /**
     * Quand le code de source est inconnu, on DEMANDE aux lecteurs lequel joue.
     *
     * C'est ce qui rend le pilotage robuste malgré une table de sources incomplète : on ne
     * commande que celui qui se déclare en lecture, donc jamais une source endormie — c'est
     * exactement l'erreur qui faisait changer de source auparavant.
     */
    private fun sourceQuiJoue(): Int? {
        if (mediaLireInt(ACT_BT, DESC_BT, 0x9)?.let { it != 0 } == true) return SRC_BT
        if (mediaLireInt(ACT_USB, DESC_USB, 0x1e)?.let { it != 0 } == true) return SRC_USB
        if (mediaLireInt(ACT_ONLINE, DESC_ONLINE, 0x6) == PLAYER_STATUS_START) return SRC_ONLINE
        return null
    }

    /**
     * Façade générique `MEDIA_PLAYER_ACTION` — elle s'adresse à la source courante, sans
     * aiguillage. Présente sur SWI133 seulement.
     *
     * ⚠️ `play` (tx 2) attend un TYPE DE MÉDIA : le launcher lui passe
     * `getLastMediaInfoBean().getMediaType()`. `next`, `prev` et `pause` n'attendent rien.
     *
     * On ne l'appelle donc PAS pour reprendre une lecture : l'envoyer sans type ferait lire 0 au
     * service — `MEDIA_TYPE_NONE` — et le résultat serait au mieux sans effet, au pire une
     * source démarrée au hasard. Même principe que la bande radio : sans l'argument, on
     * s'abstient. Cette voie n'est de toute façon qu'un repli ; si un rapport montre qu'on
     * s'y arrête vraiment, on lira le bean pour obtenir le type.
     */
    private fun facadeGenerique(cmd: CmdMedia, joue: Boolean): Boolean {
        if (cmd == CmdMedia.LECTURE_PAUSE && !joue) {
            AppLogger.i(MEDIA_TAG, "façade générique : reprise impossible sans type de média — " +
                "aucune action")
            return false
        }
        return mediaTransact(ACT_MEDIA, DESC_MEDIA, when (cmd) {
            CmdMedia.SUIVANT -> 5
            CmdMedia.PRECEDENT -> 4
            CmdMedia.LECTURE_PAUSE -> 3   // pause : sans argument
        })
    }

    private fun commandeMedia(cmd: CmdMedia): Boolean {
        val src = mediaSourceCourante()

        // Service SAIC muet : c'est le cas des firmwares A9, où il n'existe pas. Trois voies
        // s'y succèdent, de la plus précise à la plus grossière.
        if (src < 0) {
            // Firmwares A9 : le service média SAIC n'existe pas, et leur launcher n'en utilise
            // pas non plus — il pilote les sessions média du framework. C'est donc la voie
            // normale ici, pas un pis-aller.
            AppLogger.i(MEDIA_TAG, "service média SAIC absent — pilotage par session")
            if (sessionMedia(cmd)) return true

            // La session couvre radio, Bluetooth et USB sur ces firmwares. Ce qu'elle ne couvre
            // pas, c'est la projection : elle ne déclare ni piste suivante ni précédente. D'où
            // le service allgo, qui est justement la voie que leur launcher emprunte.
            // L'état vient des sessions, pas d'isMusicActive : c'est la seule source fiable
            // ici, et `sessionMedia` vient justement de les consulter.
            if (ruiMedia(cmd, sessionJoue() ?: musiqueEnCours())) return true

            // Ultime recours, si l'énumération des sessions est refusée : la touche média, mais
            // UNIQUEMENT si quelque chose joue. Sans ce garde-fou, l'envoyer pendant que la
            // radio joue (isMusicActive = faux, mesuré) réveillerait la session Bluetooth et
            // changerait la source — le défaut corrigé plus haut, revenu par la porte de
            // derrière. Contrepartie assumée : pas de reprise d'une lecture déjà arrêtée.
            if (!musiqueEnCours()) {
                AppLogger.i(MEDIA_TAG, "aucune session exploitable et aucune lecture en cours — " +
                    "aucune touche envoyée")
                return false
            }
            return envoyerToucheMedia(when (cmd) {
                CmdMedia.SUIVANT -> KeyEvent.KEYCODE_MEDIA_NEXT
                CmdMedia.PRECEDENT -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                CmdMedia.LECTURE_PAUSE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            })
        }

        // ⚠️ AUCUNE CASCADE ENTRE SOURCES. Essayer les binders l'un après l'autre revenait à
        // commander une source qui ne jouait pas : elle répondait « oui » et se remettait à
        // jouer, ce qui CHANGEAIT la source sous les doigts de l'utilisateur.
        val cible = if (src in SRC_RADIO_MIN..SRC_RADIO_MAX || src == SRC_BT ||
                        src == SRC_ONLINE || src == SRC_USB || src == SRC_CARPLAY ||
                        src == SRC_AA) src
                    else sourceQuiJoue()?.also {
                        AppLogger.i(MEDIA_TAG, "code $src inconnu — lecteur identifié : ${nomSource(it)}")
                    } ?: src

        val ok = when {
            cible in SRC_RADIO_MIN..SRC_RADIO_MAX -> {
                // La radio a son propre service : next/previous y changent de station, et
                // srcPlayRadio/srcPauseRadio sont les commandes que le launcher utilise.
                val info = radioInfo()
                // Un état illisible est traité comme « en lecture » : c'est l'état normal
                // d'une radio qui est la source active, et une pause de trop se corrige d'un
                // second appui — l'inverse laisserait le raccourci sans effet.
                val joue = info?.enLecture != false
                val code = when (cmd) {
                    CmdMedia.SUIVANT -> RADIO_NEXT
                    CmdMedia.PRECEDENT -> RADIO_PREV
                    CmdMedia.LECTURE_PAUSE -> if (joue) RADIO_PAUSE else RADIO_PLAY
                }

                // ⚠️ `next` et `previous` attendent la BANDE écoutée, contrairement à
                // play/pause. Sans elle le service lit 0 et bascule en FM : mesuré sur SWI133,
                // une station DAB retombait systématiquement en FM. Bande inconnue = on
                // s'abstient, plutôt que de changer de bande dans le dos de l'utilisateur.
                val bande = if (cmd == CmdMedia.LECTURE_PAUSE) null else info?.type
                if (cmd != CmdMedia.LECTURE_PAUSE && bande == null) {
                    AppLogger.w(MEDIA_TAG, "radio : bande illisible — aucune action " +
                        "(l'envoyer sans la bande ferait basculer en FM)")
                    return false
                }

                val ok = mediaTransact(RADIO_ACT, DESC_RADIO, code, RADIO_PKG, null, bande)
                // Repli DANS la source uniquement : la façade générique s'adresse à la source
                // courante, elle ne peut donc pas en réveiller une autre.
                if (ok) true else facadeGenerique(cmd, joue)
            }

            cible == SRC_BT -> mediaTransact(ACT_BT, DESC_BT, when (cmd) {
                CmdMedia.SUIVANT -> 5
                CmdMedia.PRECEDENT -> 4
                CmdMedia.LECTURE_PAUSE -> if (enLecture(cible)) 1 else 2
            })

            cible == SRC_USB -> mediaTransact(ACT_USB, DESC_USB, when (cmd) {
                CmdMedia.SUIVANT -> 0x1a          // playNextMusic
                CmdMedia.PRECEDENT -> 0x19        // playLastMusic
                CmdMedia.LECTURE_PAUSE -> 0xc     // playOrPause : vraie bascule
            })

            cible == SRC_ONLINE -> mediaTransact(ACT_ONLINE, DESC_ONLINE, when (cmd) {
                CmdMedia.SUIVANT -> 4
                CmdMedia.PRECEDENT -> 3
                CmdMedia.LECTURE_PAUSE -> if (enLecture(cible)) 1 else 2
            })

            cible == SRC_CARPLAY || cible == SRC_AA -> {
                // L'état n'est lu que si la commande en dépend : inutile d'imposer une lecture
                // binder à « piste suivante », qui n'en a que faire.
                val joue = cmd == CmdMedia.LECTURE_PAUSE && enLecture(cible)
                // Lecture / pause : le service allgo D'ABORD (issue #235, 2026-11-09). Sur SWI133,
                // la voie SAIC accepte la commande sans qu'Android Auto obéisse, alors qu'allgo
                // — installé là aussi — agit tout de suite : la passer en premier supprime ~0,8 s
                // d'attente vérifiée. Ailleurs (SWI68, 165, A9) allgo était déjà la seule voie.
                // Pistes suivante / précédente : inchangées, la voie SAIC d'abord sur SWI133.
                if (cmd == CmdMedia.LECTURE_PAUSE) ruiMedia(cmd, joue) || mediaTransact(ACT_CPAA, DESC_CPAA, if (joue) 2 else 1)
                else mediaTransact(ACT_CPAA, DESC_CPAA, if (cmd == CmdMedia.SUIVANT) 4 else 3) || ruiMedia(cmd, joue)
            }

            else -> {
                AppLogger.i(MEDIA_TAG, "source ${nomSource(cible)} sans lecteur identifié — " +
                    "façade générique")
                facadeGenerique(cmd, enLecture(cible))
            }
        }
        if (ok) return true

        // Repli universel, et sans danger : la voie des sessions ne commande que ce qui joue
        // déjà. C'est elle qui rattrape CarPlay et Android Auto sur SWI68 et SWI165, dont le
        // SDK média ne contient pas l'interface de projection.
        AppLogger.i(MEDIA_TAG, "voie SAIC sans effet sur ${nomSource(cible)} — essai par session")
        return sessionMedia(cmd)
    }

    fun mediaNext(): Boolean = commandeMedia(CmdMedia.SUIVANT)

    fun mediaPrevious(): Boolean = commandeMedia(CmdMedia.PRECEDENT)

    /** Bascule du raccourci : même vérification que la pause en quittant (issue #235). */
    fun mediaPlayPause(): Boolean {
        val joue = mediaJoue()
        return verifierOuSecourir(pause = joue, commandeMedia(CmdMedia.LECTURE_PAUSE))
    }

    /**
     * Un média joue-t-il ? Même lecture que la bascule Lecture/Pause : la source déclarée par le
     * service SAIC (radio par son propre service, USB par `isPlaying`, les autres par leur état),
     * les sessions sur A9. Radio illisible = en lecture, comme dans [commandeMedia].
     */
    private fun mediaJoue(): Boolean {
        val src = mediaSourceCourante()
        if (src < 0) return sessionJoue() ?: musiqueEnCours()
        return when {
            src in SRC_RADIO_MIN..SRC_RADIO_MAX -> radioInfo()?.enLecture != false
            src == SRC_USB -> mediaLireInt(ACT_USB, DESC_USB, 0x1e)?.let { it != 0 } ?: musiqueEnCours()
            src == SRC_BT || src == SRC_ONLINE || src == SRC_CARPLAY || src == SRC_AA -> enLecture(src)
            else -> sourceQuiJoue() != null || enLecture(src)
        }
    }

    /**
     * Pause en quittant la voiture (2026-10-23) : met en pause la source active SI elle joue.
     * Rend vrai si une pause a été envoyée — c'est elle seule que [mediaResumeIfStopped] reprendra.
     * Hors du thread principal (liaisons au service média).
     */
    fun mediaPauseIfPlaying(): Boolean {
        if (!mediaJoue()) {
            AppLogger.i(MEDIA_TAG, "pause demandée : rien ne joue — aucune action")
            return false
        }
        return commandeMedia(CmdMedia.LECTURE_PAUSE).let { envoyee -> verifierOuSecourir(pause = true, envoyee) }
    }

    /**
     * Reprise de ce que [mediaPauseIfPlaying] a mis en pause — sauf si un média joue déjà : le
     * conducteur a relancé lui-même, ou changé de source, et on ne touche à rien.
     */
    fun mediaResumeIfStopped(): Boolean {
        if (mediaJoue()) {
            AppLogger.i(MEDIA_TAG, "reprise demandée : un média joue déjà — aucune action")
            return false
        }
        return commandeMedia(CmdMedia.LECTURE_PAUSE).let { envoyee -> verifierOuSecourir(pause = false, envoyee) }
    }

    // ── Pause / reprise VÉRIFIÉES (issue #235, 2026-11-09) ───────────────────────
    //
    // Sur SWI133, Android Auto par `CPAA_PLAYER_ACTION` : la commande est ACCEPTÉE (tx 2 → true)
    // mais rien ne s'arrête — l'état relu reste « en lecture » (journaux du 2026-11-09). Le code
    // tenait l'envoi pour un succès et n'essayait rien d'autre. Désormais l'état est relu après
    // chaque voie ; s'il n'a pas changé, on passe à la suivante. Toutes sont des commandes
    // EXPLICITES (pause, lecture), jamais des bascules : une voie de trop ne peut rien inverser.

    /** Le temps qu'une source suive avant qu'on relise son état. */
    private const val VERIF_MEDIA_MS = 800L

    /** Paquet de la dernière session mise en pause par [secoursMedia] : c'est elle qu'on relance. */
    @Volatile private var sSessionEnPause: String? = null

    /** La session de la projection qui, elle, n'honore rien (mesuré SWI132) : jamais utilisée. */
    private const val SESSION_PROJECTION_MUETTE = "com.allgo.remoteui.mediabrowserservice"

    private fun etatVoulu(pause: Boolean): Boolean {
        Thread.sleep(VERIF_MEDIA_MS)
        return mediaJoue() != pause
    }

    private fun verifierOuSecourir(pause: Boolean, envoyee: Boolean): Boolean {
        if (envoyee && etatVoulu(pause)) return true
        AppLogger.w(MEDIA_TAG, "${if (pause) "pause" else "reprise"} ${if (envoyee) "envoyée mais sans effet constaté" else "non envoyée"} " +
            "— voies de secours")
        return secoursMedia(pause)
    }

    /**
     * Voies de secours, chacune vérifiée : (1) le service allgo de la projection, (2) la session
     * média qui joue (pause) ou celle qu'on a mise en pause (reprise) — sauf la session muette de
     * la projection —, (3) la touche média d'Android, qui atteint la session active (Android Auto,
     * DiAuto…). Rend vrai dès que l'état voulu est constaté.
     */
    private fun secoursMedia(pause: Boolean): Boolean {
        val src = mediaSourceCourante()
        if (src == SRC_AA || src == SRC_CARPLAY) {
            val ok = ruiEnvoyer(if (pause) RUI_PAUSE else RUI_PLAY)
            AppLogger.i(MEDIA_TAG, "secours 1 : service allgo ${if (pause) "pause" else "lecture"} → $ok")
            if (ok && etatVoulu(pause)) return true
        }
        val parSession = runCatching {
            val msm = sAppContext?.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            val sessions = msm?.getActiveSessions(null).orEmpty().filter { it.packageName != SESSION_PROJECTION_MUETTE }
            val cible = if (pause) sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                else sessions.firstOrNull { it.packageName == sSessionEnPause }
            if (cible == null) false else {
                if (pause) { cible.transportControls.pause(); sSessionEnPause = cible.packageName }
                else cible.transportControls.play()
                AppLogger.i(MEDIA_TAG, "secours 2 : session ${cible.packageName} ${if (pause) "pause" else "lecture"}")
                true
            }
        }.getOrDefault(false)
        if (parSession && etatVoulu(pause)) return true
        val audio = sAppContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val touche = if (pause) KeyEvent.KEYCODE_MEDIA_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY
        val parTouche = runCatching {
            audio?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, touche))
            audio?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, touche))
            audio != null
        }.getOrDefault(false)
        AppLogger.i(MEDIA_TAG, "secours 3 : touche média ${KeyEvent.keyCodeToString(touche)} → $parTouche")
        if (parTouche && etatVoulu(pause)) return true
        AppLogger.w(MEDIA_TAG, "${if (pause) "pause" else "reprise"} : aucune voie n'a pris effet " +
            "(source ${nomSource(src)})")
        return false
    }

    /**
     * Fait passer l'audio sur [source] (raccourci « Cycle de sources audio », 2026-10-15).
     *
     * Il n'existe pas de commande « changer de source » : on demande à la source visée de JOUER,
     * ce qui la met au premier plan — constaté en août 2026, un « suivant » envoyé par erreur au
     * Bluetooth pendant la radio faisait changer de source. Pas de vérification de disponibilité
     * (choix de l'utilisateur) : une source sans rien à jouer reste sans effet audible, l'appui
     * suivant passe à la suivante. Rend vrai si la commande est PARTIE ; le journal dit le reste.
     *
     * Ne pas appeler depuis le thread principal : les liaisons au service média y attendent.
     */
    fun switchAudioSource(source: AudioSource): Boolean {
        AppLogger.i(MEDIA_TAG, "changement de source → ${source.name}")
        // Service média SAIC muet : firmwares A9, où chaque source publie son lecteur Android.
        if (mediaSourceCourante() < 0) {
            // Le Bluetooth passe par l'appli Média, comme sur le launcher : voir [sourceParAppliMedia].
            if (source == AudioSource.BLUETOOTH && sourceParAppliMedia(MEDIA_A9_TYPE_BT, source)) return true
            return sourceParLecteur(source)
        }
        return when (source) {
            AudioSource.RADIO      -> mediaTransact(RADIO_ACT, DESC_RADIO, RADIO_PLAY, RADIO_PKG, null)
            AudioSource.BLUETOOTH  -> mediaTransact(ACT_BT, DESC_BT, 2)            // play
            AudioSource.USB        -> mediaTransact(ACT_USB, DESC_USB, 0xe)        // play
            AudioSource.ONLINE     -> mediaTransact(ACT_ONLINE, DESC_ONLINE, 2)    // play
            // SWI133 par le SDK SAIC, SWI68/165 par le service allgo : celle qui est absente
            // échoue sans effet, comme pour Lecture/Pause.
            AudioSource.PROJECTION -> mediaTransact(ACT_CPAA, DESC_CPAA, 1) || projectionJouer()
        }
    }

    /** Lecteur Android de chaque source sur A9 (dump SWI69) ; la projection passe par allgo. */
    private fun lecteurA9(source: AudioSource): ComponentName? = when (source) {
        AudioSource.RADIO      -> ComponentName("com.saicmotor.radio", "com.saicmotor.radio.service.RadioMBService")
        AudioSource.BLUETOOTH  -> ComponentName("com.android.bluetooth", "com.android.bluetooth.a2dpsink.mbs.A2dpMediaBrowserService")
        AudioSource.USB        -> USB1_A9
        AudioSource.ONLINE     -> ComponentName("com.saicmotor.media", "com.saicmotor.media.mbs.OnlineMediaBrowserService")
        AudioSource.PROJECTION -> null
    }

    // ── A9 : un lecteur USB par port ──
    private val USB1_A9 = ComponentName("com.saicmotor.media", "com.saicmotor.media.mbs.Usb1MediaBrowserService")
    private val USB2_A9 = ComponentName("com.saicmotor.media", "com.saicmotor.media.mbs.Usb2MediaBrowserService")
    /** Contrôleur USB de chaque port, tel que l'appli Média le cherche dans `DiskInfo.sysPath`. */
    private const val USB1_CONTROLEUR = "11271000.usb"
    private const val USB2_CONTROLEUR = "112c1000.usb"

    /**
     * A9 : lecteur(s) USB à viser.
     *
     * ⚠️ L'appli Média a UN lecteur par port, et chacun ne joue que si une clé est montée sur
     * SON port (décompilé SWI69, `isUsb1Mounted` / `isUsb2Mounted`). Viser toujours le port 1
     * laissait l'USB muet dès que la clé était sur l'autre — le cas du testeur SWI69, téléphone
     * branché en filaire pour Android Auto (2026-10-15). On cherche donc le port de la clé avec
     * le même test qu'elle. Port inconnu ou illisible : les deux lecteurs, le port 1 en dernier
     * pour qu'il l'emporte si deux clés sont branchées (le dernier à prendre la sortie la garde).
     */
    private fun lecteursUsbA9(): List<ComponentName> {
        val ports = portsUsbMontes()
        AppLogger.i(MEDIA_TAG, "clés USB montées : " + when {
            ports == null    -> "illisible"
            ports.isEmpty()  -> "aucune"
            else             -> ports.sorted().joinToString { if (it == 0) "port inconnu" else "port $it" }
        })
        return when {
            ports == null   -> listOf(USB2_A9, USB1_A9)
            1 in ports      -> listOf(USB1_A9)
            2 in ports      -> listOf(USB2_A9)
            ports.isEmpty() -> listOf(USB1_A9)   // rien à jouer : le lecteur restera muet
            else            -> listOf(USB2_A9, USB1_A9)
        }
    }

    /**
     * Ports USB portant une clé montée (1, 2, ou 0 pour un port inconnu) ; `null` si illisible.
     * Même test que l'appli Média : volume public, disque USB, chemin de montage présent.
     * `StorageManager.getVolumes` est caché ; il nous est ouvert par la signature plateforme.
     */
    private fun portsUsbMontes(): Set<Int>? {
        val ctx = sAppContext ?: return null
        return try {
            val sm = ctx.getSystemService(Context.STORAGE_SERVICE) ?: return null
            val volumes = sm.javaClass.getMethod("getVolumes").invoke(sm) as? List<*> ?: return null
            volumes.filterNotNull().mapNotNullTo(mutableSetOf()) { v ->
                val c = v.javaClass
                val disk = c.getMethod("getDisk").invoke(v) ?: return@mapNotNullTo null
                val type = c.getMethod("getType").invoke(v) as? Int
                val usb = disk.javaClass.getMethod("isUsb").invoke(disk) as? Boolean
                val monte = c.getMethod("getPath").invoke(v) != null
                if (type != 0 || usb != true || !monte) return@mapNotNullTo null   // 0 = TYPE_PUBLIC
                val sysPath = disk.javaClass.getField("sysPath").get(disk) as? String ?: ""
                when {
                    USB1_CONTROLEUR in sysPath -> 1
                    USB2_CONTROLEUR in sysPath -> 2
                    else -> 0
                }
            }
        } catch (e: Exception) {
            AppLogger.w(MEDIA_TAG, "ports USB illisibles : ${(e.cause ?: e).message}")
            null
        }
    }

    /**
     * Dossiers lisibles des clés USB montées, pour l'import des sons (issue #161). Volumes publics
     * sur disque USB, chemin public puis chemin interne (`/mnt/media_rw/…`, que l'uid système lit
     * aussi) ; en repli, les dossiers de `/storage` autres que la mémoire interne.
     */
    fun usbVolumeRoots(): List<File> {
        val ctx = sAppContext ?: return emptyList()
        val trouves = LinkedHashSet<File>()
        try {
            val sm = ctx.getSystemService(Context.STORAGE_SERVICE)
            val volumes = sm?.javaClass?.getMethod("getVolumes")?.invoke(sm) as? List<*>
            volumes?.filterNotNull()?.forEach { v ->
                val c = v.javaClass
                val disk = c.getMethod("getDisk").invoke(v) ?: return@forEach
                val usb = disk.javaClass.getMethod("isUsb").invoke(disk) as? Boolean
                if (c.getMethod("getType").invoke(v) as? Int != 0 || usb != true) return@forEach   // 0 = TYPE_PUBLIC
                listOf("getPath", "getInternalPath").mapNotNull { m ->
                    runCatching { c.getMethod(m).invoke(v) as? File }.getOrNull()
                }.firstOrNull { it.canRead() && it.listFiles() != null }?.let { trouves += it }
            }
        } catch (e: Exception) {
            AppLogger.w(MEDIA_TAG, "volumes USB illisibles : ${(e.cause ?: e).message}")
        }
        if (trouves.isEmpty()) {
            File("/storage").listFiles()?.filter { it.name != "emulated" && it.name != "self" && it.listFiles() != null }
                ?.forEach { trouves += it }
        }
        return trouves.toList()
    }

    /** Session de DiAuto-MG4, récepteur Android Auto de remplacement (sans fil). */
    private const val DIAUTO_PKG = "com.drivehub.diauto.mg4"

    /**
     * Projection : le récepteur d'origine AllGo d'abord. S'il n'a pas de téléphone (-1) ou ne
     * répond pas, DiAuto-MG4 s'il tourne — installé à côté par certains utilisateurs, il prend
     * le téléphone à la place d'AllGo en sans-fil (testeur SWI69, 2026-10-15 : AllGo rendait -1 à
     * chaque appui). Son `onPlay` transmet « lecture » au téléphone, et c'est lui qui prend la
     * sortie audio de la voiture quand le son arrive (focus étiqueté `key_car_source_type = 70`,
     * lu dans son code source).
     */
    private fun projectionJouer(): Boolean {
        val code = ruiCode(RUI_PLAY)
        if (code != null && code != RUI_SANS_TELEPHONE) return true
        return diautoJouer() || code != null
    }

    private fun diautoJouer(): Boolean {
        val ctx = sAppContext ?: return false
        val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            ?: return false
        // Sa session n'est active que pendant une connexion au téléphone.
        val session = runCatching { msm.getActiveSessions(null) }.getOrNull()
            ?.firstOrNull { it.packageName == DIAUTO_PKG }
        if (session == null) {
            AppLogger.i(MEDIA_TAG, "projection : DiAuto absent ou sans téléphone")
            return false
        }
        return try {
            session.transportControls.play()
            AppLogger.i(MEDIA_TAG, "projection : « lecture » envoyée à DiAuto")
            true
        } catch (e: Exception) {
            AppLogger.w(MEDIA_TAG, "projection : DiAuto refuse la lecture — ${(e.cause ?: e).message}")
            false
        }
    }

    // ── A9 : appli Média SAIC, commandée comme le fait le launcher (identique SWI69/131/132) ──
    private const val MEDIA_A9_PKG     = "com.saicmotor.media"
    private const val MEDIA_A9_SERVICE = "com.saicmotor.media.service.MediaService"
    private const val MEDIA_A9_SWITCH  = 0x8001   // passer sur une source et la lancer
    private const val MEDIA_A9_TYPE_BT = 2        // types : 0 USB1, 1 USB2, 2 Bluetooth, 3 en ligne
    /** Expéditeur inscrit dans la commande : celui du launcher, la seule valeur vue en service. */
    private const val MEDIA_A9_SENDER  = "com.saicmotor.launcher"

    /**
     * A9 : demande à l'appli Média SAIC de passer sur une de ses sources, exactement comme le
     * launcher d'origine (`ModeManager.switchSource` → commande 0x8001 à son `MediaService`).
     *
     * ⚠️ Indispensable pour le Bluetooth, constaté sur SWI69 le 2026-10-15 : « lecture » envoyée
     * au lecteur du système part bien, mais elle ne fait que réveiller le téléphone — la radio
     * garde la sortie. Ce qui fait passer la VOITURE en Bluetooth, c'est le focus audio que
     * l'appli Média prend au nom du Bluetooth (étiquette SAIC `key_car_source_type = 5`) avant
     * de lancer la lecture. Si un appel est en cours, elle refuse le focus et rien ne se passe,
     * comme avec les commandes d'origine.
     *
     * Rend faux si le service est introuvable ou refuse l'envoi : l'appelant se replie alors
     * sur le lecteur.
     */
    private fun sourceParAppliMedia(type: Int, source: AudioSource): Boolean {
        val ctx = sAppContext ?: return false
        val intent = Intent()
            .setComponent(ComponentName(MEDIA_A9_PKG, MEDIA_A9_SERVICE))
            .putExtra(CommandParcelable.EXTRA,
                CommandParcelable(MEDIA_A9_SWITCH, type, MEDIA_A9_SENDER))
        return try {
            val parti = ctx.startService(intent) != null
            AppLogger.i(MEDIA_TAG, "source ${source.name} : " + if (parti)
                "commande 0x${Integer.toHexString(MEDIA_A9_SWITCH)} (type $type) envoyée à l'appli Média SAIC"
            else "service de l'appli Média SAIC introuvable — repli sur le lecteur")
            parti
        } catch (e: Exception) {
            AppLogger.w(MEDIA_TAG, "source ${source.name} : appli Média SAIC injoignable " +
                "(${(e.cause ?: e).message}) — repli sur le lecteur")
            false
        }
    }

    /**
     * Source audio qui joue (point de départ du cycle de sources, 2026-10-16), ou `null` si
     * illisible ou hors de nos sources.
     *
     * Ancien SDK (SWI133/68/165) : `getCurrentMediaSource` du service média SAIC — relevé sur
     * SWI133 et SWI68, et c'est ce que lit leur launcher. A9 (SWI69/131/132) : la source que le
     * SYSTÈME tient lui-même ([sourceSysteme]), ce que lit leur launcher. Même espace de codes
     * ([AudioSource.fromCarCode]).
     *
     * Ne pas appeler depuis le thread principal : le service média peut attendre sa liaison.
     */
    fun currentAudioSource(): AudioSource? {
        val sdk = mediaSourceCourante()
        val parSdk = AudioSource.fromCarCode(sdk)
        if (parSdk != null) return parSdk
        val systeme = sourceSysteme()
        val parSysteme = systeme?.let { AudioSource.fromCarCode(it) }
        AppLogger.i(MEDIA_TAG, "source active (système) = ${systeme ?: "illisible"} → ${parSysteme?.name ?: "inconnue"}")
        return parSysteme
    }

    /**
     * Code de la dernière source multimédia retenue par le système, ou `null`.
     *
     * Décompilé (services.vdex, identique SWI69/131/132/133) : `MediaFocusControl.setLastSourceLock`,
     * appelé à CHAQUE octroi de focus d'usage MEDIA portant l'étiquette `key_car_source_type`, la
     * garde dans `mLastSource` et dans le réglage `audio_setting_last_source`. Les annonces GPS et
     * les appels ne la changent pas. On lit `AudioManager.getLastSource()` (ajout SAIC, comme le
     * launcher A9 à son démarrage) ; à défaut le réglage, écrit pour l'utilisateur courant.
     */
    private fun sourceSysteme(): Int? {
        val ctx = sAppContext ?: return null
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val parApi = runCatching { am?.javaClass?.getMethod("getLastSource")?.invoke(am) as? Int }.getOrNull()
        if (parApi != null && parApi > 0) return parApi
        val parReglage = runCatching {
            android.provider.Settings.System.getInt(ctx.contentResolver, "audio_setting_last_source", -1)
        }.getOrNull()
        return parReglage?.takeIf { it > 0 }
    }

    /** Lecteurs en cours de connexion : gardés en vie le temps que « lecture » parte. */
    private val sLecteursSource = ConcurrentHashMap<String, MediaBrowser>()

    /**
     * A9 : se connecter au lecteur de la source crée sa session, et « lecture » la met au premier
     * plan — le chemin du launcher A9 (`MediaModel`). Asynchrone : rend vrai si la connexion est
     * lancée, le journal dit si le lecteur l'a acceptée et si la lecture est partie. L'USB peut
     * viser deux lecteurs ([lecteursUsbA9]), la projection n'en a pas ([projectionJouer]).
     */
    private fun sourceParLecteur(source: AudioSource): Boolean {
        if (source == AudioSource.PROJECTION) return projectionJouer()
        val composants = if (source == AudioSource.USB) lecteursUsbA9() else listOfNotNull(lecteurA9(source))
        val ctx = sAppContext ?: return false
        composants.forEach { lecteurJouer(ctx, source, it) }
        return composants.isNotEmpty()
    }

    private fun lecteurJouer(ctx: Context, source: AudioSource, composant: ComponentName) {
        val cle = composant.className
        Handler(Looper.getMainLooper()).post {
            sLecteursSource.remove(cle)?.let { runCatching { it.disconnect() } }
            var lecteur: MediaBrowser? = null
            val rappels = object : MediaBrowser.ConnectionCallback() {
                override fun onConnected() {
                    val b = lecteur ?: return
                    try {
                        MediaController(ctx, b.sessionToken).transportControls.play()
                        AppLogger.i(MEDIA_TAG, "source ${source.name} : lecteur ${cle.substringAfterLast('.')} connecté, lecture demandée")
                    } catch (e: Exception) {
                        AppLogger.w(MEDIA_TAG, "source ${source.name} : lecture refusée — ${(e.cause ?: e).message}")
                    }
                    // Libéré un peu plus tard : couper tout de suite pourrait arrêter un lecteur
                    // qui n'a pas encore démarré sa lecture.
                    Handler(Looper.getMainLooper()).postDelayed({
                        if (sLecteursSource.remove(cle, b)) runCatching { b.disconnect() }
                    }, 5_000L)
                }
                override fun onConnectionFailed() {
                    sLecteursSource.remove(cle)
                    AppLogger.w(MEDIA_TAG, "source ${source.name} : le lecteur ${cle.substringAfterLast('.')} refuse la connexion")
                }
                override fun onConnectionSuspended() {
                    sLecteursSource.remove(cle)
                }
            }
            try {
                lecteur = MediaBrowser(ctx, composant, rappels, null).also {
                    sLecteursSource[cle] = it
                    it.connect()
                }
            } catch (e: Exception) {
                sLecteursSource.remove(cle)
                AppLogger.w(MEDIA_TAG, "source ${source.name} : connexion impossible — ${(e.cause ?: e).message}")
            }
        }
    }

    /** Un volume réglé : sa cible, son niveau et son maximum (-1 quand ils ne se lisent pas). */
    class VolumeRegle(val cible: VolumeTarget, val niveau: Int, val max: Int)

    /**
     * Monte ou descend d'un cran le volume du son en cours ([volumeEnCours]). Guidage GPS, voix, appel ou
     * sonnerie : par la voie SAIC ; le média, ou l'un d'eux s'il ne se lit pas : [mediaVolumeStep].
     * Une écriture refusée ne se rabat pas sur le média : la musique bougerait à la place de la voix.
     */
    fun volumeStep(delta: Int): VolumeRegle {
        assurerHelperAudio()
        val cible = volumeEnCours()
        if (cible != VolumeTarget.MEDIA) {
            val actuel = lireVolume(cible, max = false)
            val max = lireVolume(cible, max = true)
            if (actuel >= 0 && max > 0) {
                val vise = VolumeTarget.step(actuel, delta, max)
                val ok = vise == actuel || ecrireVolume(cible, vise)
                AppLogger.i(VOL_TAG, "volume ${cible.name} $actuel → $vise (max $max) = $ok")
                return VolumeRegle(cible, if (ok) vise else actuel, max)
            }
            AppLogger.w(VOL_TAG, "volume ${cible.name} illisible ($actuel/$max) → média")
        }
        mediaVolumeStep(delta)
        return VolumeRegle(VolumeTarget.MEDIA, getMediaVolume(), getMediaVolumeMax())
    }

    /**
     * Monte ou descend le volume média d'un cran.
     *
     * Deux voies, dans cet ordre :
     *  1. la voie **SAIC** ([getMediaVolume] / [setMediaVolume]) — la même que la baisse à
     *     l'ouverture de porte, déjà validée sur véhicule. C'est la seule qui donne un niveau
     *     ABSOLU, donc un log exploitable et un vrai respect des bornes ;
     *  2. à défaut, `AudioManager.adjustStreamVolume`, la voie Android standard. Elle ne dit pas
     *     d'où l'on part, mais elle répond là où les managers SAIC ne sont pas liés — et elle
     *     affiche l'indicateur système, ce qui donne un retour visuel.
     *
     * Contrairement aux touches média, aucune des deux ne dépend d'une application : le volume
     * est un réglage du véhicule.
     */
    private fun mediaVolumeStep(delta: Int): Boolean {
        val actuel = getMediaVolume()
        val max = getMediaVolumeMax()
        if (actuel >= 0 && max > 0) {
            val cible = (actuel + delta).coerceIn(0, max)
            if (cible == actuel) {
                AppLogger.i(VOL_TAG, "volume déjà à la borne ($actuel/$max) — aucune écriture")
                return true
            }
            AppLogger.i(VOL_TAG, "volume $actuel → $cible (max $max, voie SAIC)")
            return setMediaVolume(cible)
        }
        val am = sAppContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am == null) {
            AppLogger.w(VOL_TAG, "volume : ni voie SAIC ni AudioManager — aucune action")
            return false
        }
        return try {
            am.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                if (delta > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                AudioManager.FLAG_SHOW_UI
            )
            AppLogger.i(VOL_TAG, "volume ${if (delta > 0) "+1" else "-1"} " +
                "(voie Android — niveau SAIC illisible, actuel=$actuel max=$max)")
            true
        } catch (e: Exception) {
            AppLogger.w(VOL_TAG, "volume : ${(e.cause ?: e).message}")
            false
        }
    }

    /**
     * Sonde média, LECTURE SEULE — elle n'envoie aucune commande de lecture.
     *
     * Elle a déjà tranché la question de départ : une seule MediaSession existe sur la voiture
     * (`com.android.bluetooth`), ce qui condamnait la voie des touches média. Elle reste utile
     * pour la suite : identifier la valeur de `getCurrentMediaSource` des sources non encore
     * répertoriées (radio, projection), et vérifier quelles interfaces répondent sur un
     * firmware donné.
     */
    fun runMediaDiag() {
        val ctx = sAppContext ?: return
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        AppLogger.i(MEDIA_TAG, "── DIAG média ────────────────────────────────")
        AppLogger.i(MEDIA_TAG, "lecture en cours (isMusicActive) = ${am?.isMusicActive}")
        // Type audio déclaré par le véhicule (A9). À relever une fois par source pour établir
        // la table — voir [typeAudioCourant].
        AppLogger.i(MEDIA_TAG, "type audio véhicule (A9) = ${typeAudioCourant() ?: "non exposé"}")

        // Sessions média : c'est ce qui a montré que les touches média ne pouvaient pas aboutir.
        try {
            val msm = ctx.getSystemService("media_session")
                ?: throw IllegalStateException("MediaSessionManager absent")
            val m = msm.javaClass.getMethod("getActiveSessions", ComponentName::class.java)
            @Suppress("UNCHECKED_CAST")
            val sessions = m.invoke(msm, null) as? List<Any>
            AppLogger.i(MEDIA_TAG, "sessions média actives : ${sessions?.size ?: 0}")
            sessions?.forEach { session ->
                val pkg = runCatching {
                    session.javaClass.getMethod("getPackageName").invoke(session)
                }.getOrNull()
                // Les ACTIONS déclarées valent autant que l'état : une session qui joue mais
                // n'annonce pas SKIP_TO_NEXT laissera « piste suivante » sans effet, et rien
                // dans le comportement ne permet de le deviner.
                val etat = runCatching {
                    session.javaClass.getMethod("getPlaybackState").invoke(session)
                }.getOrNull()
                val num = runCatching {
                    etat?.javaClass?.getMethod("getState")?.invoke(etat) as? Int
                }.getOrNull()
                val actions = runCatching {
                    etat?.javaClass?.getMethod("getActions")?.invoke(etat) as? Long
                }.getOrNull()
                AppLogger.i(MEDIA_TAG, "  session : $pkg état=${num ?: "?"} " +
                    "actions=0x${java.lang.Long.toHexString(actions ?: 0L)}")
            }
        } catch (e: Exception) {
            val cause = e.cause ?: e
            AppLogger.w(MEDIA_TAG, "sessions média illisibles : " +
                "${cause.javaClass.simpleName} — ${cause.message}")
        }

        // Service média SAIC : quelles interfaces répondent, et sur quelle source.
        AppLogger.i(MEDIA_TAG, "service SAIC $MEDIA_PKG :")
        mediaSourceCourante()
        listOf(ACT_MEDIA to "façade générique", ACT_CPAA to "CarPlay/AA", ACT_BT to "Bluetooth",
               ACT_USB to "USB", ACT_ONLINE to "en ligne").forEach { (action, nom) ->
            val lie = mediaBinder(action, attenteMs = 400) != null
            AppLogger.i(MEDIA_TAG, "  $nom (${action.substringAfterLast('.')}) : " +
                if (lie) "lié ✓" else "absent")
        }
        AppLogger.i(MEDIA_TAG, "──────────────────────────────────────────────")
    }

    /**
     * Envoie une touche média au système, qui la remet à la session active.
     *
     * DOWN **puis** UP : une session n'a aucune obligation d'agir sur l'appui, plusieurs
     * n'agissent qu'au relâchement. N'envoyer que le DOWN laisserait en plus une touche
     * « enfoncée » du point de vue du système.
     *
     * ⚠️ Dernier recours uniquement — voir l'avertissement en tête de section.
     */
    private fun envoyerToucheMedia(keyCode: Int): Boolean {
        val am = sAppContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am == null) {
            AppLogger.w(MEDIA_TAG, "AudioManager indisponible — touche média non envoyée")
            return false
        }
        return try {
            val t = SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, keyCode, 0))
            am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, keyCode, 0))
            AppLogger.i(MEDIA_TAG, "touche ${KeyEvent.keyCodeToString(keyCode)} envoyée " +
                "(lecture en cours = ${am.isMusicActive})")
            true
        } catch (e: Exception) {
            AppLogger.w(MEDIA_TAG, "envoi impossible : ${(e.cause ?: e).message}")
            false
        }
    }

    /** Détection réelle de l'ouverture des portes (DLOCK_DOOR_OPEN_STS via CarPropertyManager) :
     *  lisible uniquement sur SWI132 et SWI133 ; ailleurs le prop n'est pas exposé à l'app. */
    fun hasDoorDetection(): Boolean {
        val gen = FirmwareInfo.getGeneration()
        return gen == FirmwareInfo.Gen.SWI132 || gen == FirmwareInfo.Gen.SWI133
    }

    /**
     * Baisse du volume en quittant la voiture : partout où le volume média est pilotable (ancien SDK
     * et A9). Déclencheur : la porte là où elle est lisible ([hasDoorDetection]), sinon la sortie du
     * mode READY en P ([ReadyWatcher]), qui correspond sur MG4 à l'ouverture de la porte conducteur
     * ceinture détachée.
     *
     * Ailleurs (firmware non reconnu), seulement si une voie de repli répond ([voieVolume]) : la
     * carte ne s'affiche pas là où rien ne peut baisser le volume.
     */
    fun hasDoorVolumeFeature(): Boolean = isOldSdkSound() || isA9Sound() || voieVolume() != null

    private fun doorVolumeEnabled(): Boolean {
        // Mode Garage : une portière qui fait chuter le volume est exactement le genre de
        // comportement inexpliqué qu'on ne veut pas laisser observer.
        if (GarageMode.isOn(sAppContext)) return false
        return sAppContext?.getSharedPreferences("mg4_settings", 0)
            ?.getBoolean("door_volume_enabled", false) ?: false
    }

    private fun doorVolumeLevel(): Int =
        sAppContext?.getSharedPreferences("mg4_settings", 0)?.getInt("door_volume_level", 0) ?: 0

    /**
     * « Mettre en pause » au lieu de baisser le volume (demande d'un utilisateur, 2026-10-23).
     * Préférence `door_volume_mode` : "pause", ou rien / "volume" = la baisse d'origine.
     */
    private fun doorPauseMode(): Boolean =
        sAppContext?.getSharedPreferences("mg4_settings", 0)?.getString(KEY_DOOR_MODE, null) == DOOR_MODE_PAUSE

    const val KEY_DOOR_MODE = "door_volume_mode"
    const val DOOR_MODE_VOLUME = "volume"
    const val DOOR_MODE_PAUSE = "pause"
    /** MG4Control a mis le média en pause : seule cette pause-là se reprend. Survit à un redémarrage de l'écran. */
    private const val KEY_MEDIA_PAUSED_BY_US = "door_media_paused"

    private fun doorRestoreEnabled(): Boolean =
        sAppContext?.getSharedPreferences("mg4_settings", 0)?.getBoolean("door_volume_restore", false) ?: false

    /** areaIds des portes choisies par l'utilisateur (gauche=0x1, droite=0x4). */
    private fun doorTriggerAreas(): IntArray {
        val p = sAppContext?.getSharedPreferences("mg4_settings", 0) ?: return DOOR_FRONT_AREAS
        val list = ArrayList<Int>(2)
        if (p.getBoolean("door_volume_left", true)) list += 0x1
        if (p.getBoolean("door_volume_right", true)) list += 0x4
        return list.toIntArray()
    }

    /** Démarrage auto au boot (appelé par init) : ne lance le watcher que si la feature est activée. */
    fun startDoorWatcherIfEnabled() {
        if (hasDoorVolumeFeature() && doorVolumeEnabled()) startDoorVolumeWatcher()
    }

    fun startDoorVolumeWatcher() {
        if (!hasDoorVolumeFeature()) return
        sDoorWatcherOn = true
        if (hasDoorDetection()) connectCarProperty() else ReadyWatcher.add(readyVolumeListener)   // add idempotent
    }

    fun stopDoorVolumeWatcher() {
        sDoorWatcherOn = false           // poll conservé ; on ne déclenche plus la baisse
        if (!hasDoorDetection()) ReadyWatcher.remove(readyVolumeListener)
        AppLogger.i(TAG, "  DoorVolumeWatcher: déclenchement désactivé")
    }

    /**
     * Firmwares sans porte lisible : sortie de READY en P = départ du conducteur → baisse ; retour en
     * READY → restauration si l'utilisateur l'a choisie. La sortie à l'extinction voiture occupée baisse
     * aussi le volume (accepté). Rapport illisible : on baisse quand même (aucun risque, au contraire
     * des vitres). Le premier état connu n'est pas une transition, sauf pour une restauration en
     * attente (écran redémarré entre la baisse et le retour en READY).
     */
    private val readyVolumeListener = ReadyWatcher.Listener { ready, firstRead ->
        if (!sDoorWatcherOn) return@Listener
        if (ready) {
            restoreMediaVolumeAfterDrop(if (firstRead) "READY à l'activation" else "retour en READY")
            return@Listener
        }
        if (firstRead) return@Listener
        if (!doorVolumeEnabled()) return@Listener   // inclut le Mode Garage
        val inPark = isVehicleInPark()
        if (inPark == false) {
            AppLogger.i(DOORWATCH_TAG, "sortie de READY hors P → volume inchangé")
            return@Listener
        }
        dropMediaVolumeForExit("sortie de READY (P=${inPark ?: "illisible"})")
    }

    /** Volume avant la baisse, gardé en préférences : la restauration survit à un redémarrage de l'écran. */
    private const val KEY_VOLUME_BEFORE_DROP = "door_volume_before_drop"
    /** Voie du volume mémorisé ([VoieVolume]) : il n'est rendu que sur celle-ci. */
    private const val KEY_VOLUME_DROP_VOIE = "door_volume_drop_voie"
    @Volatile private var sVolumeDropVoie: VoieVolume? = null

    private fun dropMediaVolumeForExit(origin: String) {
        if (doorPauseMode()) {
            CoroutineScope(Dispatchers.IO).launch {
                val ok = mediaPauseIfPlaying()
                sAppContext?.getSharedPreferences("mg4_settings", 0)?.edit()
                    ?.putBoolean(KEY_MEDIA_PAUSED_BY_US, ok)?.apply()
                AppLogger.i(DOORWATCH_TAG, "$origin → média ${if (ok) "mis en pause" else "laissé (rien ne jouait ou échec)"}")
            }
            return
        }
        val level = doorVolumeLevel()
        CoroutineScope(Dispatchers.IO).launch {
            val before = getMediaVolume()
            if (!com.mg4.control.model.ExitVolume.shouldLower(before, level)) {
                AppLogger.i(DOORWATCH_TAG, "$origin → volume $before déjà ≤ $level : rien à baisser")
                return@launch
            }
            sVolumeBeforeDrop = before
            sVolumeDropVoie = mediaVolumeVoie()
            if (before >= 0) sAppContext?.getSharedPreferences("mg4_settings", 0)?.edit()
                ?.putInt(KEY_VOLUME_BEFORE_DROP, before)
                ?.putString(KEY_VOLUME_DROP_VOIE, sVolumeDropVoie?.name)?.apply()
            val ok = setMediaVolume(level)
            AppLogger.i(DOORWATCH_TAG, "$origin → vol $before→$level = $ok")
        }
    }

    private fun restoreMediaVolumeAfterDrop(origin: String) {
        val prefs = sAppContext?.getSharedPreferences("mg4_settings", 0)
        // Pause : ne se reprend que si c'est NOUS qui l'avons mise, quel que soit le mode réglé
        // depuis — un changement de mode entre l'ouverture et la fermeture ne laisse rien en plan.
        if (prefs?.getBoolean(KEY_MEDIA_PAUSED_BY_US, false) == true) {
            prefs.edit().remove(KEY_MEDIA_PAUSED_BY_US).apply()
            if (!doorRestoreEnabled()) {
                AppLogger.i(DOORWATCH_TAG, "$origin → reprise désactivée (média laissé en pause)")
            } else {
                CoroutineScope(Dispatchers.IO).launch {
                    val ok = mediaResumeIfStopped()
                    AppLogger.i(DOORWATCH_TAG, "$origin → reprise de la lecture = $ok")
                }
            }
        }
        val restore = sVolumeBeforeDrop.takeIf { it >= 0 } ?: prefs?.getInt(KEY_VOLUME_BEFORE_DROP, -1) ?: -1
        val voieNotee = sVolumeDropVoie
            ?: prefs?.getString(KEY_VOLUME_DROP_VOIE, null)?.let { n -> VoieVolume.entries.firstOrNull { it.name == n } }
        sVolumeBeforeDrop = -1
        sVolumeDropVoie = null
        prefs?.edit()?.remove(KEY_VOLUME_BEFORE_DROP)?.remove(KEY_VOLUME_DROP_VOIE)?.apply()
        if (restore < 0) return
        if (!doorRestoreEnabled()) {
            AppLogger.i(DOORWATCH_TAG, "$origin → restauration désactivée (volume laissé tel quel)")
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            // Un volume se rend sur la voie où il a été lu : sur une autre, l'échelle n'est pas la
            // même (voir voieVolume). Voie inconnue = noté avant cette règle, rendu comme avant.
            val voie = mediaVolumeVoie()
            if (voieNotee != null && voie != voieNotee) {
                AppLogger.w(DOORWATCH_TAG, "$origin → volume $restore lu via $voieNotee, voie actuelle $voie : pas de restauration")
                return@launch
            }
            val ok = setMediaVolume(restore)
            AppLogger.i(DOORWATCH_TAG, "$origin → restauration vol $restore = $ok")
        }
    }

    /** Sonde du bouton Diagnostic : logge le volume + l'état des portes à l'instant du clic. */
    fun runDoorVolumeDiag() {
        AppLogger.i(VOL_TAG, "── DIAG (bouton Diagnostic) ──")
        getMediaVolumeMax()
        getMediaVolume()
        if (!hasDoorDetection()) {
            AppLogger.i(DOORWATCH_TAG, "DIAG pas de porte lisible sur ${FirmwareInfo.getGeneration()} → READY brut = " +
                "${readEptReadyRaw() ?: "illisible"} (surveillance ${if (ReadyWatcher.ready != null) "active" else "inactive"})")
            return
        }
        connectCarProperty()   // idempotent ; normalement déjà connecté depuis l'init
        registerDoorCallback() // re-tente la souscription si pas encore posée
        probeDoorSnapshot()
    }

    private fun probeDoorSnapshot() {
        if (sCarPropMgr == null && sCarDoorMgr == null) {
            AppLogger.w(DOORWATCH_TAG, "DIAG porte: aucun manager Car (createCar échec ?)")
            return
        }
        AppLogger.i(DOORWATCH_TAG, "DIAG porte: property=${sCarPropMgr != null} doorlock=${sCarDoorMgr != null}")
        for (area in DOOR_FRONT_AREAS) {
            val v = readDoorOpen(area)
            AppLogger.i(DOORWATCH_TAG, "DIAG area=0x${area.toString(16)} = ${v ?: "illisible"}")
        }
        AppLogger.i(DOORWATCH_TAG, "DIAG souscription: property=$sDoorSubProperty doorlock=$sDoorSubDoorlock état=" +
            if (sDoorReadLast.isEmpty()) "(aucun event reçu)"
            else sDoorReadLast.entries.joinToString { "0x${it.key.toString(16)}=${it.value}" })
    }

    // ── Sonde température (bouton Diagnostic) ─────────────────────────────────
    private const val TEMP_TAG = "MG4_TEMP"
    // Source RÉELLE de la temp (décompilé SystemUI SWI133) : service clim SAIC, PAS une propriété CPM.
    private const val AIRCON_CLASS = "com.saicmotor.sdk.vehiclesettings.manager.AirConditionManager"
    @Volatile private var sAirCondition: Any? = null

    // Voie CPM (secondaire). ⚠ SAIC a INVERSÉ current/set (0x…502/503) par rapport à l'AAOS.
    private const val PROP_HVAC_TEMP_OUTCAR  = 0x15602511  // HVAC_TEMPERATURE_OUTCAR (vendor SAIC = temp extérieure)

    /** Lit un getter float sans argument sur le manager clim SAIC (réflexion). */
    private fun acFloat(name: String): Float? {
        val ac = sAirCondition ?: return null
        return try { ac.javaClass.getMethod(name).invoke(ac) as? Float } catch (_: Exception) { null }
    }
    /** Lit un getter int sans argument sur le manager clim SAIC (réflexion). */
    private fun acInt(name: String): Int? {
        val ac = sAirCondition ?: return null
        return try { ac.javaClass.getMethod(name).invoke(ac) as? Int } catch (_: Exception) { null }
    }

    /**
     * Bind (async) au service clim SAIC — `AirConditionManager`, même SDK que VehicleConditionManager
     * (Katman5). C'est la VRAIE source de la temp extérieure (`getOutCarTemp`), pas une propriété CPM.
     * No-op silencieux si le SDK est absent (ex. A9, autre package). Idempotent.
     */
    private fun initAirCondition(context: Context) {
        if (sAirCondition != null) return
        val launcherCtx = listOf(LAUNCHER68_PKG, LAUNCHER69_PKG).firstNotNullOfOrNull { pkg ->
            try {
                context.createPackageContext(
                    pkg,
                    android.content.Context.CONTEXT_INCLUDE_CODE or android.content.Context.CONTEXT_IGNORE_SECURITY
                )
            } catch (_: Exception) { null }
        } ?: return

        val acClass = try {
            launcherCtx.classLoader.loadClass(AIRCON_CLASS)
        } catch (e: Exception) {
            AppLogger.d(TEMP_TAG, "AirConditionManager absent: ${e.message}")
            return
        }
        fun singleton(): Any? = try { acClass.getMethod("getInstance").invoke(null) } catch (_: Exception) { null }

        val initMethod = acClass.methods.firstOrNull { m ->
            m.name == "init" && m.parameterCount == 2 &&
            Context::class.java.isAssignableFrom(m.parameterTypes[0])
        }
        if (initMethod != null) {
            val listenerType = initMethod.parameterTypes[1]
            val listenerArg: Any? = if (listenerType.isInterface) try {
                java.lang.reflect.Proxy.newProxyInstance(
                    listenerType.classLoader, arrayOf(listenerType)
                ) { _, method, _ ->
                    if (method.name == "onServiceConnected") {
                        AppLogger.i(TEMP_TAG, "AirCondition: onServiceConnected ✓")
                        sAirCondition = singleton()
                    }
                    null
                }
            } catch (_: Exception) { null } else null
            try {
                initMethod.invoke(null, context.applicationContext, listenerArg)
                AppLogger.i(TEMP_TAG, "AirCondition.init() appelé")
            } catch (e: Exception) {
                AppLogger.w(TEMP_TAG, "AirCondition.init() erreur: ${e.message}")
            }
        }
        // Handle immédiat ; la valeur sera valide dès que le service est connecté (async).
        if (sAirCondition == null) sAirCondition = singleton()
    }

    /**
     * Température extérieure en °C, ou null si illisible. Voie OEM (`getOutCarTemp`) puis
     * repli CPM (`HVAC_TEMPERATURE_OUTCAR` @ zone 0x75, validé sur SWI133). Sentinelle SAIC
     * (-10000) et NaN => null. Lecture seule.
     */
    fun getOutsideTempCelsius(): Float? {
        acFloat("getOutCarTemp")?.let { if (!it.isNaN() && it > -1000f) return it }
        getFloatPropertyCPM(PROP_HVAC_TEMP_OUTCAR, AREA_HVAC)?.let { if (!it.isNaN() && it > -1000f) return it }
        return null
    }

    // ── Climatisation ─────────────────────────────────────────────────────────
    private const val CLIM_TAG = "MG4_CLIM"

    /** Pause avant la relecture finale de l'A/C d'un profil ([applyProfileClimate]). */
    private const val AC_RECHECK_MS = 800L

    // ── Voie A9 (SWI69/131/132) : carapi CarHvacClient via queryClient(0x7) ──────
    // Le SDK vehiclesettings est ABSENT sur A9 ; la clim passe par l'adaptateur carapi,
    // exactement comme le power-off (queryClient(0xf)) déjà en place.
    private const val HVAC_SERVICE_CODE  = 0x7
    private const val HVAC_CLIENT_CLASS  = "com.saicmotor.carapi.client.CarHvacClient"

    @Volatile private var sCarHvacA9: Any? = null

    /** Obtient (et mémorise) le CarHvacClient A9. null si indisponible. */
    private fun hvacA9(): Any? {
        sCarHvacA9?.let { return it }
        val cl = sVsm?.javaClass?.classLoader ?: return null
        return try {
            val adapterClass = cl.loadClass(CAR_ADAPTER_CLIENT_CLASS)
            val adapter = adapterClass.getMethod("getInstance", Context::class.java).invoke(null, sAppContext)
            val binder = adapterClass.getMethod("queryClient", Int::class.javaPrimitiveType)
                .invoke(adapter, HVAC_SERVICE_CODE) as? IBinder ?: return null
            val clientClass = cl.loadClass(HVAC_CLIENT_CLASS)
            clientClass.getConstructor(IBinder::class.java).newInstance(binder).also {
                sCarHvacA9 = it
                AppLogger.i(CLIM_TAG, "A9: CarHvacClient obtenu via queryClient(0x7) ✓")
            }
        } catch (e: Exception) {
            AppLogger.d(CLIM_TAG, "A9: CarHvacClient indisponible : ${(e.cause ?: e).message}")
            null
        }
    }

    /**
     * Plage de consigne A9 (issue #325), demandée une fois au `CarModel` du lanceur, comme le fait
     * l'application clim d'origine : `isTempRange16to30CarModel()` (SWI69, SWI132). Lanceur sans
     * cette méthode (SWI131, dont l'application clim ne connaît que 18–32) : 18–32.
     */
    @Volatile private var sPlageA9: com.mg4.control.model.A9Temp.Plage? = null

    /** Tests : oublie la plage retenue. */
    @androidx.annotation.VisibleForTesting
    internal fun oublierPlageA9() { sPlageA9 = null }

    private fun plageA9(): com.mg4.control.model.A9Temp.Plage {
        sPlageA9?.let { return it }
        // Le lanceur n'est pas encore chargé : 18–32 pour cette fois, la question sera reposée.
        val cl = sVsm?.javaClass?.classLoader ?: return com.mg4.control.model.A9Temp.plage(false)
        val seize = try {
            val cls = cl.loadClass("com.saicmotor.carapi.constant.CarModel")
            val modele = cls.getMethod("getInstance", Context::class.java).invoke(null, sAppContext)
            cls.getMethod("isTempRange16to30CarModel").invoke(modele) as? Boolean ?: false
        } catch (e: Throwable) {
            AppLogger.i(CLIM_TAG, "A9 : plage du modèle indisponible (${(e.cause ?: e).javaClass.simpleName}) → 18–32")
            false
        }
        return com.mg4.control.model.A9Temp.plage(seize).also {
            sPlageA9 = it
            AppLogger.i(CLIM_TAG, "A9 : plage de consigne ${if (seize) "LO, 16–30, HI" else "LO, 18–32, HI"} (${it.bornes})")
        }
    }

    /** Lecture sans argument sur le client HVAC A9 (Boolean, Int ou Float selon la méthode). */
    private fun a9Get(name: String): Any? {
        val c = hvacA9() ?: return null
        return try { c.javaClass.getMethod(name).invoke(c) } catch (_: Exception) { null }
    }

    /** Appel sans argument (les `switch…()` : bascules). */
    private fun a9Call(name: String): Boolean {
        val c = hvacA9() ?: return false
        return try { c.javaClass.getMethod(name).invoke(c); true }
        catch (e: Exception) { AppLogger.w(CLIM_TAG, "A9 $name() échec : ${(e.cause ?: e).message}"); false }
    }

    /** Écriture typée (setFanSpeed(Int), setDriverTemperature(Float)). */
    private fun a9Set(name: String, value: Any): Boolean {
        val c = hvacA9() ?: return false
        val type = if (value is Float) Float::class.javaPrimitiveType else Int::class.javaPrimitiveType
        return try { c.javaClass.getMethod(name, type).invoke(c, value); true }
        catch (e: Exception) { AppLogger.w(CLIM_TAG, "A9 $name($value) échec : ${(e.cause ?: e).message}"); false }
    }

    /**
     * Amène une bascule A9 (`switch…()`) jusqu'à l'état voulu — équivalent de [hvacCycleTo],
     * mais l'état se lit par méthode et non par propriété.
     * ⚠️ Bloquant → hors du thread principal.
     */
    private fun a9CycleTo(label: String, getter: String, target: Int, maxSteps: Int, advance: String): Boolean {
        var steps = 0
        while (steps <= maxSteps) {
            val cur = when (val v = a9Get(getter)) {
                is Boolean -> if (v) 1 else 0
                is Int     -> v
                else       -> -1
            }
            if (cur == target) { climLog("A9 $label=$target atteint ($steps avance(s))", true); return true }
            if (cur < 0) { climLog("A9 $label=$target — état illisible", false); return false }
            a9Call(advance)
            steps++
            try { Thread.sleep(400) } catch (_: InterruptedException) {}
        }
        climLog("A9 $label=$target NON atteint", false)
        return false
    }

    /** Écrit une valeur entière sur le manager clim SAIC. false si la méthode échoue. */
    private fun acSet(name: String, value: Int): Boolean {
        val ac = sAirCondition ?: return false
        return try {
            ac.javaClass.getMethod(name, Int::class.javaPrimitiveType).invoke(ac, value)
            true
        } catch (e: Exception) {
            AppLogger.w(CLIM_TAG, "  $name($value) échec : ${(e.cause ?: e).message}")
            false
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  Pilotage climatisation (page Dashboard) — voie OEM AirConditionManager
    //  Les propriétés CarHvacManager ne portent PAS la consigne (0.0 partout) :
    //  tout passe donc par le manager SAIC, seul à exposer lecture ET écriture.
    // ═════════════════════════════════════════════════════════════════════════

    /**
     * Modes de recirculation. Encodage **mesuré sur véhicule** (SWI133) en changeant le mode
     * depuis l'écran de la voiture et en relisant HVAC_AC_LOOP_MODE :
     *   intérieur → 0, extérieur → 1, auto → 2.
     * ⚠️ HVAC_RECIRC_ON (0x15200508) reste à `false` dans les trois cas : propriété inutilisable.
     */
    object LoopMode {
        const val INNER   = 0   // air recyclé
        const val OUTSIDE = 1   // air extérieur
        const val AUTO    = 2
    }

    /**
     * Débit d'air en mode AUTO (issue #178), encodage de la voiture. Relevé dans l'appli clim A9
     * (HvacAS32SettingDialog : 0 = bouton Fort, 1 = Standard, 2 = Confort) ; MG4Dash emploie le
     * même. Une CONSIGNE, pas une bascule : les écrans d'origine écrivent la valeur voulue.
     */
    object AutoVolume {
        const val HIGH   = 0
        const val MEDIUM = 1
        const val LOW    = 2

        fun isValid(v: Int?): Boolean = v != null && v in HIGH..LOW

        fun label(v: Int): String = when (v) {
            HIGH   -> "fort"
            MEDIUM -> "moyen"
            LOW    -> "faible"
            else   -> "?$v"
        }
    }

    /** Mode de recirculation — seule source fiable (l'OEM getLoopMode n'est pas vérifié). */
    private const val PROP_HVAC_LOOP_MODE = 0x15402507
    /**
     * Sens de l'air — `HVAC_BLOWER_DIRECTION`, échelle 0–7 décodée des firmwares (voir [AirFlow]).
     * Les deux familles écrivent ICI, valeur brute : ce n'est pas une bascule.
     */
    private const val PROP_HVAC_BLOWER_DIRECTION = 0x1540250e
    /** Propriété AOSP homonyme (masque de bits, autre échelle) — lue par la sonde seulement. */
    private const val PROP_AOSP_FAN_DIRECTION = 0x15400501
    /** État A/C — encodage mesuré sur véhicule : 1 = allumé, 0 = éteint. */
    private const val PROP_HVAC_AC_ON = 0x15402500
    /** Mode ECO de la clim (`HVAC_ECON_ON`, 1 = actif) : même propriété sur les 6 firmwares. */
    private const val PROP_HVAC_ECON_ON = 0x15402504
    /**
     * Débit d'air en mode AUTO ([AutoVolume]), zone 117. SWI133 : le service de réglages
     * (VehicleSettingBinder.get/setAutoModeAirVolume) lit et écrit cette propriété telle quelle ;
     * A9 : l'adaptateur (CarAdapterHvacManager.get/setCustomAutoModeBlowerConfig) aussi.
     */
    private const val PROP_HVAC_AUTO_VOLUME = 0x15402508

    /**
     * Amène une commande **cyclique** du HVAC SAIC jusqu'à un état voulu.
     *
     * Plusieurs commandes de ce service ignorent leur argument et se contentent d'avancer d'un
     * cran (constaté pour la recirculation, et l'A9 le nomme explicitement `switch…()`). La
     * seule façon fiable d'atteindre un état précis est donc : lire, comparer, avancer, relire.
     *
     * [maxSteps] borne la boucle au nombre d'états du cycle : au-delà, la commande n'agit pas
     * sur ce firmware et on abandonne en le journalisant plutôt que de tourner en rond.
     * ⚠️ Bloquant (~400 ms par cran) → hors du thread principal.
     */
    private fun hvacCycleTo(label: String, propId: Int, target: Int, maxSteps: Int, advance: () -> Unit): Boolean {
        var steps = 0
        while (steps <= maxSteps) {
            val current = getIntPropertyHvac(propId, AREA_HVAC)
            if (current == target) {
                climLog("$label=$target atteint ($steps avance(s))", true)
                return true
            }
            if (current < 0) {
                climLog("$label=$target — état courant illisible", false)
                return false
            }
            advance()
            steps++
            try { Thread.sleep(400) } catch (_: InterruptedException) {}
        }
        climLog("$label=$target NON atteint (lu=${getIntPropertyHvac(propId, AREA_HVAC)})", false)
        return false
    }

    /**
     * Instantané complet de la climatisation, bornes incluses — lu en une passe pour éviter
     * une dizaine d'allers-retours binder à chaque rafraîchissement.
     * Un champ à null = non lisible sur ce firmware ; l'UI grise le contrôle correspondant.
     */
    data class ClimateState(
        val powerOn: Boolean?,
        val tempC: Int?,
        val tempMin: Int,
        val tempMax: Int,
        val fanLevel: Int?,
        val fanMin: Int,
        val fanMax: Int,
        val acOn: Boolean?,
        val autoOn: Boolean?,
        val loopMode: Int?,
        val defrostFront: Boolean?,
        val defrostRear: Boolean?,
        /** Sens de l'air, valeur brute 0–7 ([AirFlow]) ; null si illisible. */
        val airFlow: Int?,
        /** Dernier niveau de ventilation réglé à la main ([lastManualFan]) ; null si jamais vu. */
        val lastManualFan: Int? = null,
        /** Mode ECO de la clim ([setClimateEco]) ; null si illisible. */
        val ecoOn: Boolean? = null,
        /** Débit d'air en mode AUTO ([AutoVolume]) ; null si illisible. */
        val autoVolume: Int? = null,
    ) {
        /**
         * Température et ventilation vues par la logique commune au pop-up HVAC, à la page Clim
         * et aux raccourcis — c'est elle qui sait qu'en AUTO le niveau annoncé (15) n'en est pas un.
         */
        fun reglages() = HvacPopup.Reglages(
            tempC, tempMin, tempMax, fanLevel, fanMin, fanMax, autoOn, lastManualFan, powerOn)
    }

    /**
     * Vrai si le firmware expose le SDK clim SAIC (old-SDK : SWI133/68/165 ; absent sur A9).
     *
     * ⚠️ Critère volontairement **déterministe** : surtout PAS `sAirCondition != null`, qui
     * dépend d'une liaison asynchrone. L'adapter du ViewPager n'appelle getItemCount() qu'une
     * fois, à sa création : si la liaison n'était pas encore faite, la page disparaissait
     * définitivement. Ici la réponse est connue dès le démarrage et ne change jamais.
     * Si la liaison n'est pas encore prête, la page s'affiche avec ses contrôles grisés, puis
     * se remplit au premier rafraîchissement réussi.
     */
    fun hasClimateControl(): Boolean = FirmwareInfo.getGeneration() != FirmwareInfo.Gen.UNKNOWN

    /** Vrai si ce firmware passe par la voie carapi (A9) plutôt que par le SDK vehiclesettings. */
    private fun isClimateA9(): Boolean {
        val gen = FirmwareInfo.getGeneration()
        return gen == FirmwareInfo.Gen.SWI69 ||
               gen == FirmwareInfo.Gen.SWI131 ||
               gen == FirmwareInfo.Gen.SWI132
    }

    /**
     * Lecture complète de l'état clim. null si le service n'est pas (encore) disponible —
     * l'UI grise alors ses contrôles. La liaison est retentée à chaque appel : elle peut
     * n'aboutir qu'après la création de la page (bind asynchrone), auquel cas le prochain
     * rafraîchissement périodique remplit l'écran tout seul.
     */
    fun getClimateState(): ClimateState? =
        (if (isClimateA9()) getClimateStateA9() else getClimateStateOldSdk())
            ?.let { decalerConsigne(it) }
            ?.let { it.copy(lastManualFan = rememberManualFan(it)) }
            ?.also { traceAirFlowChange(it) }
            ?.also { com.mg4.control.model.ClimateTemp.bornesConnues = it.tempMin..it.tempMax }

    /** Décalage de la consigne réglé dans Réglages › Avancé (0 = aucun). */
    private fun decalage(): Int = com.mg4.control.util.SetpointOffsetSetting.degres(sAppContext)

    /**
     * Décalage de la consigne (2026-12-18) : l'état lu sur la voiture, ramené à la température voulue.
     * Consigne ET bornes glissent : LOW et HIGH restent les bornes réelles de la voiture.
     */
    private fun decalerConsigne(s: ClimateState): ClimateState {
        val d = decalage()
        if (d == 0) return s
        return s.copy(tempC = s.tempC?.let { com.mg4.control.model.SetpointOffset.depuisVoiture(it, d) },
            tempMin = s.tempMin - d, tempMax = s.tempMax - d)
    }

    /**
     * Vrai quand la climatisation répond. Au démarrage à froid elle arrive APRÈS
     * CarPropertyManager sur les firmwares A9 (client carapi, obtenu une fois le client de
     * réglages connecté) : un préréglage envoyé avant serait abandonné (issue #121).
     */
    fun isClimateReachable(): Boolean = getClimateState() != null

    // ── Dernier niveau de ventilation réglé à la main ─────────────────────────
    // En AUTO la voiture n'annonce plus de cran : elle rend 15, que les écrans d'origine affichent
    // « AUTO ». Pour en sortir, ces écrans écrivent le dernier niveau qu'ils ont vu, ± 1 ; ils le
    // gardent en mémoire ET en préférences (`mLastVolume` / « air_volume » dans AcCardView du
    // launcher SWI133 et HvacView de SystemUI SWI165). On fait de même.
    private const val PREF_LAST_MANUAL_FAN = "clim_last_manual_fan"
    @Volatile private var sLastManualFan: Int? = null

    /** Retient le niveau lu s'il en est un vrai, et rend le dernier connu. */
    private fun rememberManualFan(state: ClimateState): Int? {
        state.reglages().ventilationReelle
            ?.takeIf { it in state.fanMin..state.fanMax }
            ?.let { noteManualFan(it) }
        return lastManualFan()
    }

    private fun noteManualFan(level: Int) {
        if (sLastManualFan == level) return
        sLastManualFan = level
        sAppContext?.getSharedPreferences("mg4_settings", 0)?.edit()
            ?.putInt(PREF_LAST_MANUAL_FAN, level)?.apply()
    }

    private fun lastManualFan(): Int? = sLastManualFan
        ?: sAppContext?.getSharedPreferences("mg4_settings", 0)
            ?.getInt(PREF_LAST_MANUAL_FAN, -1)?.takeIf { it >= 0 }?.also { sLastManualFan = it }

    private fun getClimateStateOldSdk(): ClimateState? {
        if (sAirCondition == null) sAppContext?.let { initAirCondition(it) }
        if (sAirCondition == null) return null
        // Bornes lues sur la voiture (jamais codées en dur) ; repli sur des valeurs sûres.
        val tMin = acInt("getMinTemp")?.takeIf { it in 0..50 } ?: 16
        val tMax = acInt("getMaxTemp")?.takeIf { it > tMin } ?: 32
        val fMin = acInt("getMinAirVolume")?.takeIf { it >= 0 } ?: 1
        val fMax = acInt("getMaxAirVolume")?.takeIf { it > fMin } ?: 10
        return ClimateState(
            powerOn      = acInt("getHvacPowerStatus")?.takeIf { it >= 0 }?.let { it == 1 },
            tempC        = acInt("getDrvTemp")?.takeIf { it in tMin..tMax },
            tempMin      = tMin,
            tempMax      = tMax,
            fanLevel     = acInt("getAirVolumeLevel")?.takeIf { it >= 0 },
            fanMin       = fMin,
            fanMax       = fMax,
            acOn         = acInt("getAcSwitch")?.takeIf { it >= 0 }?.let { it == 1 },
            autoOn       = acInt("getAutoStatus")?.takeIf { it >= 0 }?.let { it == 1 },
            // Lu via la PROPRIÉTÉ (0/1/2 mesurés sur véhicule), pas via l'OEM getLoopMode.
            loopMode     = getIntPropertyHvac(PROP_HVAC_LOOP_MODE, AREA_HVAC).takeIf { it >= 0 },
            defrostFront = acInt("getFrontWindowDefroster")?.takeIf { it >= 0 }?.let { it == 1 },
            defrostRear  = acInt("getBackWindowDefroster")?.takeIf { it >= 0 }?.let { it == 1 },
            // Propriété d'abord (même voie que le recyclage) ; le getter OEM lit la même chose,
            // en repli si le CarHvacManager n'est pas encore lié.
            airFlow      = getIntPropertyHvac(PROP_HVAC_BLOWER_DIRECTION, AREA_HVAC).takeIf { it in 0..7 }
                ?: acInt("getBlowerDirectionMode")?.takeIf { it in 0..7 },
            // Getter OEM d'abord (le panneau clim d'origine le lit), propriété en repli.
            ecoOn        = (acInt("getEconStatus")?.takeIf { it >= 0 }
                ?: getIntPropertyHvac(PROP_HVAC_ECON_ON, AREA_HVAC).takeIf { it >= 0 })?.let { it == 1 },
            autoVolume   = autoVolumeOldSdk()
        )
    }

    /**
     * État clim sur A9, via CarHvacClient.
     *
     * ⚠️ Les bornes sont ÉCRITES EN DUR, contrairement à l'ancien SDK qui les demande au
     * véhicule : `ICarHvacService` n'expose aucun `getMinTemp` / `getMaxTemp` / niveau de
     * ventilation maximal — vérifié dans le service décompilé. Il n'y a donc rien à lire.
     *
     * Les valeurs ci-dessous ne sont plus des estimations prudentes : elles ont été MESURÉES sur
     * SWI132 (rapports de diagnostic du 2026-08-25, réglages poussés aux extrêmes) puis
     * recoupées avec les constantes du launcher d'origine — variante EH32 :
     * `AUTO_TEMP_MIN_LEVEL=0x12` (18), `AUTO_TEMP_MAX_LEVEL=0x20` (32),
     * `AUTO_FANS_MIN_LEVEL=1`, `AUTO_FANS_MAX_LEVEL=0xb` (11).
     *
     * L'écart entre 18–32 (le launcher) et 17–33 (la mesure) n'est pas une contradiction : 18–32
     * est la plage NUMÉRIQUE, tandis que 17 et 33 sont les positions LO et HI qui l'encadrent.
     *
     * Issue #325 (2026-12-17) : la température dépend du MODÈLE. L'application clim d'origine
     * (SWI69, SWI132) demande `CarModel.isTempRange16to30CarModel()` : LO, 16–30, HI pour l'Europe /
     * Royaume-Uni, l'Australie et d'autres ; LO, 18–32, HI sinon. Même question ici ([plageA9]),
     * avec LO / HI écrits et lus en x,5 °C ([com.mg4.control.model.A9Temp]).
     *
     * Reste supposé : l'encodage de `getAirCirculationStatus()` — même convention que l'old-SDK
     * (0=intérieur, 1=extérieur, 2=auto), à confirmer par la sonde Diagnostic.
     */
    private fun getClimateStateA9(): ClimateState? {
        if (hvacA9() == null) return null
        val plage = plageA9()
        val temp = (a9Get("getDriverTemperature") as? Float)?.takeIf { !it.isNaN() && it > 0f }
            ?.let { com.mg4.control.model.A9Temp.lire(it, plage) }
        return ClimateState(
            powerOn      = a9Get("getHvacPowerStatus") as? Boolean,
            tempC        = temp,
            // LO et HI selon le modèle (issue #325) : 15–31 ou 17–33.
            tempMin      = plage.bornes.first,
            tempMax      = plage.bornes.last,
            fanLevel     = (a9Get("getFanSpeed") as? Int)?.takeIf { it >= 0 },
            fanMin       = 1,         // 0 = éteint, ce qui relève de l'interrupteur, pas du cran
            fanMax       = 11,        // mesuré, et identique à AUTO_FANS_MAX_LEVEL du launcher
            acOn         = a9Get("getACStatus") as? Boolean,
            autoOn       = a9Get("getAutoStatus") as? Boolean,
            loopMode     = (a9Get("getAirCirculationStatus") as? Int)?.takeIf { it >= 0 },
            defrostFront = a9Get("getFrontDefrostStatus") as? Boolean,
            defrostRear  = a9Get("getRearDefrostStatus") as? Boolean,
            airFlow      = (a9Get("getFanDirection") as? Int)?.takeIf { it in 0..7 },
            ecoOn        = a9Get("getEcoStatus") as? Boolean,
            autoVolume   = (a9Get("getCustomAutoModeBlowerConfig") as? Int)?.takeIf { AutoVolume.isValid(it) }
        )
    }

    /** Appelle une méthode sans argument du manager clim (open…/close…). */
    private fun acCall(name: String): Boolean {
        val ac = sAirCondition ?: return false
        return try {
            ac.javaClass.getMethod(name).invoke(ac); true
        } catch (e: Exception) {
            AppLogger.w(CLIM_TAG, "  $name() échec : ${(e.cause ?: e).message}"); false
        }
    }

    // ── Écritures (confort : hors périmètre du verrou de vitesse, cf. T-904) ──
    // Chaque écriture est journalisée : c'est la seule trace exploitable quand un réglage
    // « ne prend pas » sur un firmware donné (le service peut acquiescer sans rien faire).
    private fun climLog(what: String, ok: Boolean) = AppLogger.i(CLIM_TAG, "SET $what → $ok")

    fun setClimatePower(on: Boolean): Boolean =
        if (isClimateA9())
            a9CycleTo("power", "getHvacPowerStatus", if (on) 1 else 0, 2, "switchHvacPowerStatus")
        else
            acCall(if (on) "openHvacPower" else "closeHvacPower").also { climLog("power=$on", it) }

    /** Consigne : Int sur old-SDK, **Float** sur A9 (setDriverTemperature(F)). */
    fun setClimateTemp(celsius: Int): Boolean {
        // Issue #208 : la voiture rallume l'A/C quand la consigne change. Option active : l'état
        // est lu AVANT l'écriture, pour savoir si l'A/C était coupé ([AcKeepOff]).
        if (com.mg4.control.automation.AcKeepOff.isOn(sAppContext))
            com.mg4.control.automation.AcKeepOff.avantConsigne(etatAc())
        // Décalage de la consigne (2026-12-18) : [celsius] est la température voulue, la voiture reçoit la sienne.
        val d = decalage()
        val voiture = com.mg4.control.model.SetpointOffset.versVoiture(celsius, d)
        val note = if (d == 0) "" else " (voulue $celsius, décalage $d)"
        return if (isClimateA9())
            // LO et HI s'écrivent en x,5 °C, comme dans l'application clim d'origine (issue #325).
            com.mg4.control.model.A9Temp.ecrire(voiture, plageA9()).let { v ->
                a9Set("setDriverTemperature", v).also { climLog("A9 temp=$voiture ($v)$note", it) }
            }
        else
            acSet("setDrvTemp", voiture).also { climLog("temp=$voiture$note", it) }
    }

    /** Marche, A/C, AUTO et dégivrage avant, lus en quatre appels ([AcKeepOff]) ; null si la clim est injoignable. */
    data class EtatAc(val power: Boolean?, val ac: Boolean?, val auto: Boolean?, val degivrage: Boolean?)

    fun etatAc(): EtatAc? = try {
        if (isClimateA9()) {
            if (hvacA9() == null) null
            else EtatAc(a9Get("getHvacPowerStatus") as? Boolean, a9Get("getACStatus") as? Boolean,
                a9Get("getAutoStatus") as? Boolean, a9Get("getFrontDefrostStatus") as? Boolean)
        } else {
            if (sAirCondition == null) null
            else EtatAc(acInt("getHvacPowerStatus")?.takeIf { it >= 0 }?.let { it == 1 },
                acInt("getAcSwitch")?.takeIf { it >= 0 }?.let { it == 1 },
                acInt("getAutoStatus")?.takeIf { it >= 0 }?.let { it == 1 },
                acInt("getFrontWindowDefroster")?.takeIf { it >= 0 }?.let { it == 1 })
        }
    } catch (_: Exception) { null }

    /** Consigne de température voulue (lue sur la voiture, décalage retiré), en °C entiers ; null si illisible. */
    fun consigneLue(): Int? = try {
        // La température voulue : la consigne lue, moins le décalage.
        consigneVoiture()?.let { com.mg4.control.model.SetpointOffset.depuisVoiture(it, decalage()) }
    } catch (_: Exception) { null }

    private fun consigneVoiture(): Int? = try {
        if (isClimateA9()) (a9Get("getDriverTemperature") as? Float)?.takeIf { !it.isNaN() && it > 0f }
            ?.let { com.mg4.control.model.A9Temp.lire(it, plageA9()) }
        else acInt("getDrvTemp")?.takeIf { it > 0 }
    } catch (_: Exception) { null }

    /** Un seul appelant à la fois sur l'A/C : deux séries d'appuis entremêlées se fausseraient. */
    private val sAcLock = Any()

    /**
     * Écrire un niveau fait aussi SORTIR du mode AUTO (voir [setClimateAuto]) : le sens de l'air et
     * la recirculation d'avant AUTO sont alors remis ([restaurerApresAuto]).
     */
    fun setClimateFan(level: Int): Boolean {
        // Une seule lecture, et seulement si une entrée en AUTO a été notée.
        val etaitEnAuto = if (sAvantAuto != null) getClimateState()?.reglages()?.enAuto else null
        // AUTO quitté ailleurs (écran d'origine) : l'instantané ne vaut plus rien.
        if (etaitEnAuto == false) sAvantAuto = null
        val ok = (if (isClimateA9())
            a9Set("setFanSpeed", level).also { climLog("A9 fan=$level", it) }
        else
            acSet("setAirVolumeLevel", level).also { climLog("fan=$level", it) })
            .also { if (it) noteManualFan(level) }
        if (ok && etaitEnAuto == true) restaurerApresAuto()
        return ok
    }

    /**
     * Sens de l'air et recirculation juste avant l'entrée en AUTO (2026-10-30, sa demande) : AUTO les
     * change, et en sortir les remet. Un réglage changé PENDANT l'AUTO (pop-up, page Clim, profil)
     * est retiré de l'instantané : c'est ce choix-là qui reste. En mémoire seulement.
     */
    private data class AvantAuto(val air: Int?, val recirc: Int?)
    @Volatile private var sAvantAuto: AvantAuto? = null

    /** Le temps que la voiture quitte AUTO avant de relire ce qu'elle a laissé. */
    private const val SORTIE_AUTO_MS = 800L

    /** Sortie d'AUTO par MG4Control : remet ce qui avait été noté à l'entrée, s'il a changé. Une fois. */
    private fun restaurerApresAuto() {
        val s = sAvantAuto ?: return
        sAvantAuto = null
        if (s.air == null && s.recirc == null) return
        SystemClock.sleep(SORTIE_AUTO_MS)
        val lu = getClimateState() ?: return
        val air = s.air?.takeIf { lu.airFlow != it }
        val recirc = s.recirc?.takeIf { lu.loopMode != it }
        air?.let { setClimateAirFlow(it) }
        recirc?.let { setClimateLoopMode(it) }
        AppLogger.i(CLIM_TAG, "sortie d'AUTO : " + if (air == null && recirc == null) "sens de l'air et recirculation déjà comme avant"
            else "remis comme avant AUTO — " + listOfNotNull(
                air?.let { "air ${lu.airFlow} → $it" }, recirc?.let { "recyclage ${lu.loopMode} → $it" }).joinToString(", "))
    }

    /**
     * A/C — bascule, comme la recirculation. L'encodage de lecture (1=ON, 0=OFF) a été mesuré
     * sur véhicule ; envoyer `setAcStatus(0)` restait sans effet, ce qui trahit un argument
     * ignoré. On avance donc jusqu'à l'état voulu. Deux états ⇒ une bascule suffit.
     */
    fun setClimateAc(on: Boolean): Boolean = synchronized(sAcLock) {
        com.mg4.control.automation.AcKeepOff.noteEcriture()
        if (on) com.mg4.control.automation.AcKeepOff.acDemande()
        if (isClimateA9())
            a9CycleTo("ac", "getACStatus", if (on) 1 else 0, 2, "switchACStatus")
        else
            hvacCycleTo("ac", PROP_HVAC_AC_ON, if (on) 1 else 0, maxSteps = 2) {
                acSet("setAcStatus", 1)
            }
    }

    /**
     * Mode ECO de la clim (2026-10-23) : la clim limite sa puissance pour ménager la batterie.
     *
     * ⚠️ Un APPUI, pas une affectation, sur tous les firmwares : le panneau clim d'origine
     * (HvacView, SystemUI SWI165) envoie toujours `setEconStatus(1)`, et l'adaptateur A9
     * (CarAdapterHvacManager SWI69) fait de `switchEcoStatus()` une écriture de 1 sur
     * `HVAC_ECON_ON`. D'où la bascule relue, comme pour l'A/C.
     */
    fun setClimateEco(on: Boolean): Boolean =
        if (isClimateA9()) a9CycleTo("eco", "getEcoStatus", if (on) 1 else 0, 2, "switchEcoStatus")
        else ecoAncienSdk(on)

    /**
     * Ancien SDK : lire, appuyer si l'état diffère, relire — deux appuis au plus. La lecture passe
     * par le getter du SDK (celui du panneau d'origine), la propriété ne servant qu'en repli.
     * ⚠️ Bloquant (~400 ms par appui) → hors du thread principal.
     */
    private fun ecoAncienSdk(on: Boolean): Boolean {
        for (appuis in 0..2) {
            val lu = acInt("getEconStatus")?.takeIf { it >= 0 }
                ?: getIntPropertyHvac(PROP_HVAC_ECON_ON, AREA_HVAC).takeIf { it >= 0 }
            if (lu == null) {
                climLog("eco=$on — état courant illisible", false)
                return false
            }
            if ((lu == 1) == on) {
                climLog("eco=$on atteint ($appuis appui(s))", true)
                return true
            }
            if (appuis == 2) break
            acSet("setEconStatus", 1)
            try { Thread.sleep(400) } catch (_: InterruptedException) {}
        }
        climLog("eco=$on NON atteint", false)
        return false
    }

    /**
     * Débit d'air en mode AUTO (issue #178) : [AutoVolume.LOW] / [AutoVolume.MEDIUM] /
     * [AutoVolume.HIGH]. Un réglage de la voiture, qu'elle garde même hors AUTO : il servira au
     * prochain passage en AUTO, comme dans l'écran de réglages de la clim d'origine.
     */
    fun setClimateAutoVolume(level: Int): Boolean {
        if (!AutoVolume.isValid(level)) return false
        val ok = when {
            isClimateA9()           -> a9Set("setCustomAutoModeBlowerConfig", level)
            sCarHvacManager != null -> setIntPropertyHvac(PROP_HVAC_AUTO_VOLUME, AREA_HVAC, level)
            // Repli : la voie de l'écran de réglages d'origine, si la propriété n'est pas joignable.
            else -> vsmClim()?.let { vsm ->
                try {
                    vsm.javaClass.getMethod("setAutoModeAirVolume", Int::class.javaPrimitiveType).invoke(vsm, level)
                    true
                } catch (e: Exception) {
                    AppLogger.w(CLIM_TAG, "setAutoModeAirVolume($level) échec : ${(e.cause ?: e).message}")
                    false
                }
            } ?: false
        }
        climLog("débitAuto=${AutoVolume.label(level)} ($level)", ok)
        return ok
    }

    /** Gestionnaire de réglages de l'ancien SDK : SWI133 a le sien, SWI68/165 partagent [sVsm]. */
    private fun vsmClim(): Any? =
        if (FirmwareInfo.getGeneration() == FirmwareInfo.Gen.SWI133) sVsm133 else sVsm

    /**
     * Ancien SDK : la propriété d'abord (ce que lit le service de réglages SWI133), puis le getter
     * du VehicleSettingManager. Sans journal : la page Clim relit l'état toutes les 2 s.
     */
    private fun autoVolumeOldSdk(): Int? {
        getIntPropertyHvac(PROP_HVAC_AUTO_VOLUME, AREA_HVAC).takeIf { AutoVolume.isValid(it) }?.let { return it }
        val vsm = vsmClim() ?: return null
        return try {
            (vsm.javaClass.getMethod("getAutoModeAirVolume").invoke(vsm) as? Int)?.takeIf { AutoVolume.isValid(it) }
        } catch (_: Exception) { null }
    }

    /**
     * Mode AUTO : la voiture règle elle-même la ventilation et le sens de l'air.
     *
     * ⚠️ Sur l'ancien SDK ce n'est PAS une affectation mais un APPUI, comme l'A/C : l'écran clim
     * d'origine (HvacView, SystemUI SWI165) envoie `setAutoStatus(1)` à chaque clic, jamais 0.
     * Un 0 reste sans effet — c'est pourquoi AUTO ne se coupait pas (constaté sur SWI133 le
     * 2026-10-09). Et ces écrans ne « coupent » jamais AUTO : ils en SORTENT en écrivant un
     * niveau de ventilation, le dernier réglé à la main. On fait pareil.
     *
     * On n'appuie pas si AUTO est déjà actif : rien ne dit qu'un second appui ne le couperait pas.
     *
     * En AUTO la voiture choisit aussi le sens de l'air et la recirculation, un instant après
     * l'appui (issue #160). Ceux que l'utilisateur garde à sa main ([ClimateAutoScope]) sont relus
     * avant et remis après ([garderApresAuto]). [ecraseAir] / [ecraseRecirc] : l'appelant (profil,
     * automatisation A/C) écrit lui-même ce réglage juste après — inutile de le remettre.
     * ⚠️ Avec un réglage gardé, bloquant ~1,5 s de plus → hors du fil principal.
     */
    fun setClimateAuto(on: Boolean, ecraseAir: Boolean = false, ecraseRecirc: Boolean = false): Boolean {
        if (!on) {
            // Sortie par la ventilation : [setClimateFan] a déjà tout remis ; sinon (bascule A9), ici.
            val ok = basculerAuto(false)
            if (ok) restaurerApresAuto()
            return ok
        }
        val ctx = sAppContext
        val garderAir = !ecraseAir && !ClimateAutoScope.carSetsAir(ctx)
        val garderRecirc = !ecraseRecirc && !ClimateAutoScope.carSetsLoop(ctx)
        // Déjà en AUTO : la voiture ne rechoisit rien, il n'y a rien à remettre ni à noter.
        val etatAvant = getClimateState()?.takeIf { !it.reglages().enAuto }
        val ok = basculerAuto(true)
        if (ok && etatAvant != null) {
            // Noté pour la sortie d'AUTO ; un réglage écrit ensuite par l'appelant l'en retire.
            sAvantAuto = AvantAuto(air = etatAvant.airFlow?.takeIf { it in 0..6 }, recirc = etatAvant.loopMode)
            AppLogger.i(CLIM_TAG, "entrée en AUTO : avant = air ${etatAvant.airFlow}, recyclage ${etatAvant.loopMode} (remis à la sortie)")
            if (garderAir || garderRecirc) garderApresAuto(etatAvant, garderAir, garderRecirc)
        }
        return ok
    }

    /** Le temps que la voiture fasse ses choix d'AUTO avant de remettre ceux de l'utilisateur. */
    private const val AUTO_REPRISE_MS = 1_500L

    /** Remet le sens de l'air et / ou la recirculation d'avant AUTO, s'ils ont changé. Une fois. */
    private fun garderApresAuto(avant: ClimateState, air: Boolean, recirc: Boolean) {
        SystemClock.sleep(AUTO_REPRISE_MS)
        val lu = getClimateState() ?: return
        val direction = avant.airFlow?.takeIf { air && it in 0..6 }
        val mode = avant.loopMode?.takeIf { recirc }
        val remettreAir = direction != null && lu.airFlow != direction
        val remettreRecirc = mode != null && lu.loopMode != mode
        if (remettreAir) setClimateAirFlow(direction!!)
        if (remettreRecirc) setClimateLoopMode(mode!!)
        AppLogger.i(CLIM_TAG, "AUTO : gardés à la main ${listOfNotNull(if (air) "sens de l'air" else null,
            if (recirc) "recirculation" else null).joinToString(" et ")} — " +
            if (!remettreAir && !remettreRecirc) "la voiture n'y a pas touché"
            else "remis : " + listOfNotNull(
                if (remettreAir) "air ${lu.airFlow} → $direction" else null,
                if (remettreRecirc) "recyclage ${lu.loopMode} → $mode" else null).joinToString(", "))
    }

    private fun basculerAuto(on: Boolean): Boolean {
        if (isClimateA9()) {
            // Bascule relue, validée sur SWI131 ; si elle ne suffit pas à couper, même repli.
            if (a9CycleTo("auto", "getAutoStatus", if (on) 1 else 0, 2, "switchAutoStatus")) return true
            return !on && quitterAutoParLaVentilation()
        }
        val actif = acInt("getAutoStatus")?.takeIf { it >= 0 }?.let { it == 1 }
        if (actif == on) {
            climLog("auto=$on (déjà)", true)
            return true
        }
        return if (on) acSet("setAutoStatus", 1).also { climLog("auto=true (appui)", it) }
               else quitterAutoParLaVentilation()
    }

    private fun quitterAutoParLaVentilation(): Boolean {
        val etat = getClimateState() ?: return false
        val niveau = HvacPopup.niveauDeSortie(etat.reglages())
        return setClimateFan(niveau).also { climLog("auto=false → ventilation manuelle $niveau", it) }
    }

    /**
     * Recirculation — commande **CYCLIQUE**, pas une affectation.
     *
     * Constaté sur véhicule (SWI133) : `setLoopMode(n)` **ignore son argument** et fait avancer
     * d'un cran dans le cycle extérieur → intérieur → auto → extérieur… Les méthodes
     * `openLoopInner/Outside/Auto()` avaient le même défaut (on demandait « intérieur » et la
     * voiture passait en « auto »). Même sémantique que `switchAirCirculationStatus()` sur A9.
     *
     * On procède donc comme les sièges chauffants ([setHvacLevelWithToggle]) : avancer d'un cran
     * puis relire, jusqu'à atteindre la cible. La lecture se fait sur la PROPRIÉTÉ, dont
     * l'encodage a été mesuré (0/1/2) ; l'avance utilise la seule commande observée efficace.
     *
     * Trois modes ⇒ deux avances suffisent depuis n'importe quel état ; au-delà de 3 on
     * abandonne, c'est que la commande n'agit pas sur ce firmware.
     *
     * ⚠️ Bloquant (jusqu'à ~1,2 s) → appeler hors du thread principal.
     */
    fun setClimateLoopMode(target: Int): Boolean {
        if (target !in LoopMode.INNER..LoopMode.AUTO) return false
        // Choisie pendant l'AUTO : c'est elle qui restera à la sortie.
        sAvantAuto?.let { sAvantAuto = it.copy(recirc = null) }
        // 3 modes ⇒ 2 avances suffisent depuis n'importe quel état.
        return if (isClimateA9())
            a9CycleTo("loopMode", "getAirCirculationStatus", target, 3, "switchAirCirculationStatus")
        else
            hvacCycleTo("loopMode", PROP_HVAC_LOOP_MODE, target, maxSteps = 3) {
                acSet("setLoopMode", 1)   // l'argument est ignoré : avance d'un cran
            }
    }

    fun setClimateDefrostFront(on: Boolean): Boolean =
        (if (isClimateA9())
            a9CycleTo("defrostFront", "getFrontDefrostStatus", if (on) 1 else 0, 2, "switchFrontDefrostStatus")
        else
            acCall(if (on) "openFrontWindowDefroster" else "closeFrontWindowDefroster")
                .also { climLog("defrostFront=$on", it) })
            .also { scheduleAirFlowProbe("après dégivrage AV=$on") }

    fun setClimateDefrostRear(on: Boolean): Boolean =
        (if (isClimateA9())
            a9CycleTo("defrostRear", "getRearDefrostStatus", if (on) 1 else 0, 2, "switchRearDefrostStatus")
        else
            acCall(if (on) "openBackWindowDefroster" else "closeBackWindowDefroster")
                .also { climLog("defrostRear=$on", it) })
            .also { scheduleAirFlowProbe("après dégivrage AR=$on") }

    /**
     * Sens de l'air — écriture DIRECTE de la valeur (0–6, voir [AirFlow]), pas une bascule.
     *
     * Vérifié dans le code des services d'origine : l'ancien SDK (`setBlowerDirectionMode`) et A9
     * (`setFanDirection`) écrivent tous deux la valeur brute dans `HVAC_BLOWER_DIRECTION`. Le
     * service ancien SDK refuse hors de 0–7 ; celui d'A9 ignore une 2e écriture dans les 300 ms
     * (anti-rebond du `HvacDataStore`) — sans conséquence pour des appuis au doigt.
     *
     * ⚠️ Pas encore validé sur véhicule : ce que 3, 5 et 6 font du dégivrage avant, et si 5/6
     * sont appliqués. Les sondes MG4_AIR encadrent chaque écriture pour le mesurer.
     */
    fun setClimateAirFlow(direction: Int): Boolean {
        if (direction !in 0..6) return false
        // Choisi pendant l'AUTO : c'est lui qui restera à la sortie.
        sAvantAuto?.let { sAvantAuto = it.copy(air = null) }
        probeAirFlow("avant écriture $direction")
        val ok = if (isClimateA9())
            a9Set("setFanDirection", direction).also { climLog("A9 airFlow=$direction", it) }
        else
            acSet("setBlowerDirectionMode", direction).also { climLog("airFlow=$direction", it) }
        scheduleAirFlowProbe("après écriture $direction")
        return ok
    }

    // ── SONDE TEMPORAIRE sens de l'air ────────────────────────────────────────
    // À retirer une fois validés sur véhicule : le lien dégivrage AV ⇔ valeur 4, l'effet de
    // 3/5/6 sur le dégivrage, et l'application réelle de 5 et 6. Tag dédié pour filtrer.
    private const val AIR_TAG = "MG4_AIR"

    /** Dernier instantané tracé : on ne journalise qu'un CHANGEMENT, pas chaque rafraîchissement. */
    @Volatile private var sLastAirTrace: String? = null

    /**
     * Relevé complet des sources liées au sens de l'air. Lit les DEUX voies (propriété et getter
     * du SDK) et la propriété AOSP homonyme : c'est leur comparaison qui dira laquelle est fiable.
     */
    fun probeAirFlow(origin: String) {
        try {
            val prop = getIntPropertyHvac(PROP_HVAC_BLOWER_DIRECTION, AREA_HVAC)
            val aosp = getIntPropertyHvac(PROP_AOSP_FAN_DIRECTION, AREA_HVAC)
            val msg = if (isClimateA9()) {
                "A9 getFanDirection=${a9Get("getFanDirection")} prop0x1540250e=$prop aosp0x15400501=$aosp " +
                    "dégAV=${a9Get("getFrontDefrostStatus")} dégAR=${a9Get("getRearDefrostStatus")} " +
                    "clim=${a9Get("getHvacPowerStatus")} ventil=${a9Get("getFanSpeed")}"
            } else {
                "prop0x1540250e=$prop getBlowerDirectionMode=${acInt("getBlowerDirectionMode")} aosp0x15400501=$aosp " +
                    "dégAV=${acInt("getFrontWindowDefroster")} dégAR=${acInt("getBackWindowDefroster")} " +
                    "clim=${acInt("getHvacPowerStatus")} ventil=${acInt("getAirVolumeLevel")} A/C=${acInt("getAcSwitch")}"
            }
            AppLogger.i(AIR_TAG, "SONDE [$origin] $msg")
        } catch (e: Exception) {
            AppLogger.w(AIR_TAG, "SONDE [$origin] échec : ${e.message}")
        }
    }

    /** Deux relevés différés : le véhicule met un instant à propager, et le dégivrage peut suivre. */
    private fun scheduleAirFlowProbe(origin: String) {
        kotlin.concurrent.thread(name = "mg4-air-probe", isDaemon = true) {
            try {
                Thread.sleep(1_500)
                probeAirFlow("$origin +1,5 s")
                Thread.sleep(3_000)
                probeAirFlow("$origin +4,5 s")
            } catch (_: InterruptedException) {}
        }
    }

    /**
     * Trace tout changement du sens de l'air ou des dégivrages vu par les rafraîchissements du
     * Dashboard — y compris ceux faits depuis l'écran d'ORIGINE, qui ne passent pas par nous.
     */
    private fun traceAirFlowChange(s: ClimateState) {
        val snap = "air=${s.airFlow} dégAV=${s.defrostFront} dégAR=${s.defrostRear} clim=${s.powerOn}"
        if (snap == sLastAirTrace) return
        val avant = sLastAirTrace
        sLastAirTrace = snap
        AppLogger.i(AIR_TAG, "changement : ${avant ?: "(premier relevé)"} → $snap")
    }

    /**
     * Applique un préréglage complet de climatisation (automatisation température).
     *
     * Met d'abord le système **et l'A/C en marche** : régler une consigne sur une clim éteinte
     * ne produit rien de visible, et l'automatisation semblerait ne pas fonctionner.
     *
     * La consigne et la ventilation sont **clampées aux bornes réelles du véhicule** (lues dans
     * l'état), pas aux bornes de saisie de l'UI — un firmware peut accepter 17–33 quand un autre
     * fait 15–31. Les dégivrages ne sont écrits que si leur état est lisible : sinon on
     * n'enverrait qu'une commande à l'aveugle.
     *
     * ⚠️ Bloquant (plusieurs secondes avec les bascules) → appeler depuis un thread IO.
     */
    /**
     * Applique le bloc clim d'un profil — exactement ce qu'il porte, et rien d'autre.
     *
     * Distinct d'[applyClimatePreset], qui force marche et A/C à ON : un préréglage
     * d'automatisation sert toujours à FAIRE fonctionner la clim, alors qu'un profil doit aussi
     * pouvoir l'éteindre. D'où deux entrées plutôt qu'un paramètre de plus, les deux appelants
     * n'ayant pas la même intention.
     *
     * Les `null` valent « ne pas y toucher », comme dans l'automatisation : un profil qui ne se
     * prononce pas sur le recyclage ou le sens de l'air ne doit pas les modifier au passage.
     */
    fun applyProfileClimate(
        power: Boolean,
        ac: Boolean,
        autoMode: Boolean,
        targetTemp: Int,
        fanLevel: Int,
        loopMode: Int?,
        airFlow: Int?,
        eco: Boolean? = null,
        autoVolume: Int? = null
    ): Boolean {
        val state = getClimateState() ?: run {
            AppLogger.w(CLIM_TAG, "Profil : état clim illisible → abandon")
            return false
        }
        // Clim éteinte : tout le reste n'aurait aucun sens, et écrire une consigne sur une clim
        // à l'arrêt la rallume sur certains firmwares.
        if (!power) {
            val ok = setClimatePower(false)
            AppLogger.i(CLIM_TAG, "Profil : climatisation ÉTEINTE → ok=$ok")
            return ok
        }
        var ok = setClimatePower(true)
        ok = setClimateAc(ac) && ok
        ok = setClimateTemp(targetTemp.coerceIn(state.tempMin, state.tempMax)) && ok

        // ⚠️ Mode auto et ventilation manuelle s'excluent : régler une vitesse fait sortir du
        // mode auto, et activer le mode auto reprend la main sur la vitesse. Appliquer les deux
        // donnerait un état final décidé par le seul ordre des appels, pas par l'utilisateur.
        if (autoMode) {
            // Débit en AUTO (issue #178) avant le passage en AUTO : la voiture démarre l'AUTO
            // directement au bon débit. Ignoré hors AUTO, comme l'éditeur qui grise la ligne.
            if (autoVolume != null) ok = setClimateAutoVolume(autoVolume) && ok
            // Le sens de l'air reste à la voiture en AUTO (issue #314) : en choisir un fait quitter AUTO.
            ok = setClimateAuto(true, ecraseAir = false, ecraseRecirc = loopMode != null) && ok
        } else {
            ok = setClimateFan(fanLevel.coerceIn(state.fanMin, state.fanMax)) && ok
        }

        if (eco != null) ok = setClimateEco(eco) && ok

        // Ligne « Air » puis recirculation, APRÈS la ventilation (issue #177) : voir
        // [airEtRecirculation]. Hors « Inchangé », le profil applique ce qui est affiché :
        // lunette arrière non cochée = dégivrage arrière ÉTEINT.
        ok = airEtRecirculation(state, autoMode, airFlow, loopMode, "Profil") && ok

        // A/C relu et remis EN DERNIER (testeur SWI173, 2026-11-03) : coupé et relu à 0 en début
        // de bloc, il était revenu à ON au profil suivant — quitter AUTO par la ventilation, la
        // recirculation ou ECO peut le rallumer. Une pause d'abord, le temps que la voiture ait
        // fini de réagir aux réglages précédents ; s'il est déjà bon, aucun appui.
        try { Thread.sleep(AC_RECHECK_MS) } catch (_: InterruptedException) {}
        ok = setClimateAc(ac) && ok

        AppLogger.i(CLIM_TAG, "Profil : clim=ON A/C=$ac consigne=$targetTemp " +
            (if (autoMode) "ventilation=AUTO débit=${autoVolume?.let { AutoVolume.label(it) } ?: "inchangé"}"
             else "vent=$fanLevel") +
            " recyclage=${loopMode ?: "inchangé"} eco=${eco ?: "inchangé"} " +
            "air=${airFlow?.let { "boutons=$it valeur=${AirFlow.directionForMask(it)}" } ?: "inchangé"} → ok=$ok")
        return ok
    }

    /** [airFlow] : boutons [AirFlow] de la ligne « Air » de la règle, `null` = inchangé (issue #177). */
    fun applyClimatePreset(
        targetTemp: Int,
        fanLevel: Int,
        airFlow: Int?,
        autoMode: Boolean = false,
        loopMode: Int? = null
    ): Boolean {
        val state = getClimateState() ?: run {
            AppLogger.w(CLIM_TAG, "Préréglage : état clim illisible → abandon")
            return false
        }
        var ok = setClimatePower(true)
        ok = setClimateAc(true) && ok
        ok = setClimateTemp(targetTemp.coerceIn(state.tempMin, state.tempMax)) && ok

        // ⚠️ Mode auto et ventilation manuelle s'excluent : régler une vitesse fait sortir du
        // mode auto, et activer le mode auto reprend la main sur la vitesse. Appliquer les deux
        // donnerait un état final décidé par le seul ordre des appels, pas par l'utilisateur.
        if (autoMode) {
            // Le sens de l'air reste à la voiture en AUTO (issue #314).
            ok = setClimateAuto(true, ecraseAir = false, ecraseRecirc = loopMode != null) && ok
        } else {
            ok = setClimateFan(fanLevel.coerceIn(state.fanMin, state.fanMax)) && ok
        }

        // Sens de l'air puis recirculation, après la ventilation (issue #177). `null` = la règle
        // n'y touche pas : plus de « dégivrage éteint » envoyé d'office, qui changeait le sens de
        // l'air.
        ok = airEtRecirculation(state, autoMode, airFlow, loopMode, "Préréglage") && ok

        AppLogger.i(CLIM_TAG, "Préréglage appliqué : consigne=$targetTemp " +
            (if (autoMode) "ventilation=AUTO" else "vent=$fanLevel") +
            " air=${airFlow?.let { "boutons=$it valeur=${AirFlow.directionForMask(it)}" } ?: "inchangé"} " +
            "recyclage=${loopMode ?: "inchangé"} → ok=$ok")
        return ok
    }

    /** Le temps que la voiture prenne la main en AUTO, puis celui de relire ce qu'elle en a fait. */
    private const val AUTO_SETTLE_MS = 1_500L
    private const val AUTO_VERIFY_MS = 2_000L

    /**
     * Sens de l'air ([airFlow], boutons [AirFlow]) puis recirculation ([loopMode] 0/1/2), écrits
     * APRÈS la ventilation (issue #177). En AUTO la voiture reprend la main sur ces réglages un
     * instant après l'appui : écrite tout de suite, la recirculation était lue « déjà atteinte »
     * (la voiture affichait encore l'ancien état) puis remplacée par Auto, et le sens de l'air
     * aussi. D'où, en AUTO, une pause avant d'écrire, et une relecture après qui corrige une fois.
     * `null` = n'y pas toucher. ⚠️ Bloquant (jusqu'à ~4 s en AUTO) → hors du fil principal.
     *
     * En AUTO, le sens de l'air n'est JAMAIS écrit (issue #314, constaté sur SWI131 et SWI133) : en choisir
     * un fait quitter AUTO, comme sur l'écran d'origine. Le dégivrage arrière et la recirculation, eux,
     * le gardent. La relecture vérifie AUTO aussi : la voiture l'a-t-elle quitté, le journal le dit.
     */
    private fun airEtRecirculation(state: ClimateState, autoMode: Boolean, airFlow: Int?, loopMode: Int?, origine: String): Boolean {
        if (airFlow == null && loopMode == null) return true
        val direction = airFlow?.takeIf { !autoMode }?.let { AirFlow.directionForMask(it) }
        if (autoMode && airFlow != null && AirFlow.directionForMask(airFlow) != null) {
            AppLogger.i(CLIM_TAG, "$origine : en AUTO, sens de l'air laissé à la voiture (choisi : ${AirFlow.directionForMask(airFlow)})")
        }
        val mode = loopMode?.let {
            when (it) {
                0    -> LoopMode.INNER
                1    -> LoopMode.OUTSIDE
                else -> LoopMode.AUTO
            }
        }
        if (autoMode) SystemClock.sleep(AUTO_SETTLE_MS)
        var ok = true
        direction?.let { ok = setClimateAirFlow(it) && ok }
        if (airFlow != null && state.defrostRear != null) {
            ok = setClimateDefrostRear(airFlow and AirFlow.REAR_DEFROST != 0) && ok
        }
        mode?.let { ok = setClimateLoopMode(it) && ok }
        if (!autoMode) return ok

        SystemClock.sleep(AUTO_VERIFY_MS)
        val lu = getClimateState()
        val airChange = direction != null && lu?.airFlow != null && lu.airFlow != direction
        val recircChange = mode != null && lu?.loopMode != null && lu.loopMode != mode
        // AUTO quitté malgré tout (issue #314) : dit, et le résultat n'est pas un succès.
        if (lu?.autoOn == false) {
            AppLogger.w(CLIM_TAG, "$origine : la voiture a QUITTÉ AUTO après le réglage de la recirculation " +
                "ou du dégivrage arrière (air=${lu.airFlow} recyclage=${lu.loopMode})")
            ok = false
        }
        if (!airChange && !recircChange) {
            AppLogger.i(CLIM_TAG, "$origine : après AUTO, sens de l'air et recirculation tenus " +
                "(auto=${lu?.autoOn} air=${lu?.airFlow} recyclage=${lu?.loopMode})")
            return ok
        }
        AppLogger.i(CLIM_TAG, "$origine : après AUTO la voiture a changé " +
            listOfNotNull(
                if (airChange) "le sens de l'air (${lu?.airFlow} au lieu de $direction)" else null,
                if (recircChange) "la recirculation (${lu?.loopMode} au lieu de $mode)" else null,
            ).joinToString(" et ") + " → corrigé une fois")
        if (airChange) ok = setClimateAirFlow(direction!!) && ok
        if (recircChange) ok = setClimateLoopMode(mode!!) && ok
        return ok
    }

    /** Connexion (async) à l'API Car AOSP → CarPropertyManager ("property") ET CarDoorLockManager
     *  ("doorlock"). Selon le firmware, la porte est exposée par l'un ou l'autre → on lit via les deux. */
    private fun connectCarProperty() {
        if (sCarPropMgr != null || sCarDoorMgr != null || sDoorConnecting) return
        val ctx = sAppContext ?: return
        sDoorConnecting = true
        try {
            @SuppressLint("PrivateApi")   // API cachée d'Android, lue par réflexion : l'app tourne en uid système (voulu).
            val carCls = ctx.classLoader.loadClass("android.car.Car")
            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    try {
                        val car = sCarInstance ?: return
                        val getMgr = carCls.getMethod("getCarManager", String::class.java)
                        sCarPropMgr = try { getMgr.invoke(car, "property") } catch (_: Exception) { null }
                        sCarDoorMgr = try { getMgr.invoke(car, "doorlock") } catch (_: Exception) { null }
                        AppLogger.i(DOORWATCH_TAG, "managers: property=${sCarPropMgr != null} doorlock=${sCarDoorMgr != null}")
                        if (sCarPropMgr != null || sCarDoorMgr != null) startDoorPolling()
                        else AppLogger.w(DOORWATCH_TAG, "aucun manager porte disponible")
                    } catch (e: Exception) { AppLogger.w(DOORWATCH_TAG, "getCarManager échec: ${e.message}") }
                }
                override fun onServiceDisconnected(name: ComponentName?) { sCarPropMgr = null; sCarDoorMgr = null; sDoorSubProperty = false; sDoorSubDoorlock = false }
            }
            val car = carCls.getMethod("createCar", Context::class.java, ServiceConnection::class.java)
                .invoke(null, ctx, conn)
            sCarInstance = car
            try { carCls.getMethod("connect").invoke(car) } catch (_: Exception) {}
            AppLogger.i(DOORWATCH_TAG, "connexion Car (property + doorlock)…")
        } catch (e: Exception) {
            sDoorConnecting = false
            AppLogger.w(DOORWATCH_TAG, "Car createCar échec: ${e.message}")
        }
    }

    // Lit DLOCK_DOOR_OPEN_STS(areaId) via CarPropertyManager.getIntProperty puis, en repli,
    // via CarDoorLockManager.getProperty(Integer, propId, areaId).getValue(). null si aucun.
    private fun readDoorOpen(area: Int): Int? {
        sCarPropMgr?.let { m ->
            try {
                return m.javaClass.getMethod("getIntProperty", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                    .invoke(m, DOOR_OPEN_PROP, area) as? Int
            } catch (_: Exception) {}
        }
        sCarDoorMgr?.let { m ->
            try {
                val cpv = m.javaClass.getMethod("getProperty", Class::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                    .invoke(m, Integer::class.java, DOOR_OPEN_PROP, area) ?: return null
                return cpv.javaClass.getMethod("getValue").invoke(cpv) as? Int
            } catch (_: Exception) {}
        }
        return null
    }

    private fun startDoorPolling() {
        registerDoorCallback()   // souscription ON_CHANGE (complète le poll)
        AppLogger.i(DOORWATCH_TAG, "watcher porte actif (property=${sCarPropMgr != null} doorlock=${sCarDoorMgr != null})")
        val h = Handler(Looper.getMainLooper())
        val poll = object : Runnable {
            override fun run() {
                if (sCarPropMgr == null && sCarDoorMgr == null) return
                // DLOCK_DOOR_OPEN_STS sur les portes avant (0x1 gauche / 0x4 droite).
                for (area in DOOR_FRONT_AREAS) {
                    val v = readDoorOpen(area) ?: continue
                    onDoorAreaValue(area, v)
                }
                h.postDelayed(this, 500L)
            }
        }
        h.post(poll)
    }

    /** Point d'entrée unique pour une valeur porte (poll OU événement de souscription).
     *  Met à jour l'état, log en change-only, puis réévalue le déclenchement volume. */
    @Synchronized
    private fun onDoorAreaValue(area: Int, v: Int) {
        val prev = sDoorReadLast[area]
        if (prev == null || prev != v) {
            sDoorReadLast[area] = v
            AppLogger.i(DOORWATCH_TAG, "area=0x${area.toString(16)} ${prev ?: "?"} → $v")
        }
        // Sons d'automatisation : une porte avant vient de s'ouvrir, quelle que soit la baisse du volume.
        val ouverte = DOOR_FRONT_AREAS.any { sDoorReadLast[it] == 1 }
        if (ouverte && !sFrontOpenForListeners) sFrontDoorListeners.forEach { runCatching { it() } }
        // Mes automatisations (2026-11-06) : les portes avant viennent toutes de se refermer.
        if (!ouverte && sFrontOpenForListeners) sFrontDoorCloseListeners.forEach { runCatching { it() } }
        sFrontOpenForListeners = ouverte
        evaluateDoorTrigger()
    }

    /**
     * Prévient [listener] à chaque ouverture d'une porte avant (après une fermeture). Là où la porte
     * est lisible seulement ([hasDoorDetection]) : la connexion à la voiture est ouverte au besoin.
     */
    fun addFrontDoorOpenListener(listener: () -> Unit) {
        if (!hasDoorDetection()) return
        sFrontDoorListeners.addIfAbsent(listener)
        connectCarProperty()   // idempotent
    }

    fun removeFrontDoorOpenListener(listener: () -> Unit) {
        sFrontDoorListeners.remove(listener)
    }

    /**
     * Une porte avant est-elle ouverte ? (Mes automatisations, 2026-11-06.) `null` là où la porte
     * n'est pas lisible ou si aucune lecture ne répond. Ouvre la connexion à la voiture au besoin.
     */
    fun isFrontDoorOpen(): Boolean? {
        if (!hasDoorDetection()) return null
        connectCarProperty()   // idempotent
        val lus = DOOR_FRONT_AREAS.toList().mapNotNull { readDoorOpen(it) }
        return if (lus.isEmpty()) null else lus.any { it == 1 }
    }

    /** Prévient [listener] quand les portes avant sont toutes refermées (après une ouverture). */
    fun addFrontDoorCloseListener(listener: () -> Unit) {
        if (!hasDoorDetection()) return
        sFrontDoorCloseListeners.addIfAbsent(listener)
        connectCarProperty()   // idempotent
    }

    fun removeFrontDoorCloseListener(listener: () -> Unit) {
        sFrontDoorCloseListeners.remove(listener)
    }

    /** Recalcule "au moins une porte choisie ouverte" à partir de l'état accumulé et applique
     *  la baisse (front d'ouverture) / la restauration (front de fermeture). Idempotent. */
    private fun evaluateDoorTrigger() {
        if (!(sDoorWatcherOn && doorVolumeEnabled())) return
        val triggerAreas = doorTriggerAreas()
        val anyOpen = triggerAreas.any { sDoorReadLast[it] == 1 }
        if (anyOpen && !sAnyFrontOpenPrev) {
            dropMediaVolumeForExit("porte ouverte")
        } else if (!anyOpen && sAnyFrontOpenPrev) {
            restoreMediaVolumeAfterDrop("porte fermée")
        }
        sAnyFrontOpenPrev = anyOpen
    }

    /** InvocationHandler commun aux deux interfaces de callback (onChangeEvent/onErrorEvent).
     *  Filtre DLOCK_DOOR_OPEN_STS et alimente onDoorAreaValue. Gère aussi les méthodes Object. */
    private fun doorEventHandler(src: String) = InvocationHandler { proxy, method, args ->
        when (method.name) {
            "onChangeEvent" -> {
                try {
                    val cpv = args?.getOrNull(0)
                    if (cpv != null) {
                        val pid = cpv.javaClass.getMethod("getPropertyId").invoke(cpv) as? Int
                        val area = cpv.javaClass.getMethod("getAreaId").invoke(cpv) as? Int ?: 0
                        val raw = cpv.javaClass.getMethod("getValue").invoke(cpv)
                        val v = when (raw) {
                            is Boolean -> if (raw) 1 else 0
                            is Number  -> raw.toInt()
                            else       -> null
                        }
                        if (pid == DOOR_OPEN_PROP && v != null) {
                            AppLogger.i(DOORWATCH_TAG, "EVENT[$src] area=0x${area.toString(16)} = $v")
                            onDoorAreaValue(area, v)
                        }
                    }
                } catch (e: Exception) { AppLogger.w(DOORWATCH_TAG, "onChangeEvent: ${e.message}") }
                null
            }
            "onErrorEvent" -> { AppLogger.w(DOORWATCH_TAG, "EVENT erreur porte"); null }
            "hashCode"     -> System.identityHashCode(proxy)
            "equals"       -> proxy === args?.getOrNull(0)
            "toString"     -> "MG4DoorListener@" + Integer.toHexString(System.identityHashCode(proxy))
            else           -> null
        }
    }

    /**
     * S'abonne aux changements de DLOCK_DOOR_OPEN_STS. Nécessaire sur SWI69/131/68/165 où le prop
     * n'est PAS lisible à la demande (getProperty lève IllegalArgumentException "Failed to get value")
     * mais poussé en ON_CHANGE. IMPORTANT : le Proxy doit être défini par le classloader de l'APP
     * (android.car est en BootClassLoader → Proxy.newProxyInstance y échoue). On tente DEUX voies :
     *   A) CarPropertyManager.registerListener (service "property")
     *   B) CarDoorLockManager.registerCallback   (service "doorlock", comme la SystemUI d'origine)
     */
    private fun registerDoorCallback() {
        val cl = sAppContext?.classLoader ?: return

        // Voie A — CarPropertyManager.registerListener(CarPropertyEventListener, propId, rate).
        // rate=5f (et non 0f) : si le VHAL déclare la prop CONTINUOUS, un rate 0 = aucune mise à jour.
        if (!sDoorSubProperty) sCarPropMgr?.let { m ->
            try {
                @SuppressLint("PrivateApi")   // API cachée d'Android, lue par réflexion : l'app tourne en uid système (voulu).
                val iface = cl.loadClass("android.car.hardware.property.CarPropertyManager\$CarPropertyEventListener")
                val proxy = Proxy.newProxyInstance(cl, arrayOf(iface), doorEventHandler("property"))
                val ok = m.javaClass.getMethod("registerListener", iface,
                    Int::class.javaPrimitiveType, Float::class.javaPrimitiveType)
                    .invoke(m, proxy, DOOR_OPEN_PROP, 5f)
                sDoorSubProperty = true
                AppLogger.i(DOORWATCH_TAG, "souscription porte (property.registerListener rate=5) OK=$ok")
            } catch (e: Exception) {
                val c = e.cause ?: e
                AppLogger.w(DOORWATCH_TAG, "property.registerListener échec: ${c.javaClass.simpleName}: ${c.message}")
            }
        }

        // Voie B — CarDoorLockManager.registerCallback(CarDoorLockEventCallback) — voie de l'OEM
        if (!sDoorSubDoorlock) sCarDoorMgr?.let { m ->
            try {
                @SuppressLint("PrivateApi")   // API cachée d'Android, lue par réflexion : l'app tourne en uid système (voulu).
                val iface = cl.loadClass("android.car.hardware.doorlock.CarDoorLockManager\$CarDoorLockEventCallback")
                val proxy = Proxy.newProxyInstance(cl, arrayOf(iface), doorEventHandler("doorlock"))
                m.javaClass.getMethod("registerCallback", iface).invoke(m, proxy)
                sDoorSubDoorlock = true
                AppLogger.i(DOORWATCH_TAG, "souscription porte (doorlock.registerCallback) OK")
            } catch (e: Exception) {
                val c = e.cause ?: e
                AppLogger.w(DOORWATCH_TAG, "doorlock.registerCallback échec: ${c.javaClass.simpleName}: ${c.message}")
            }
        }
    }
}
