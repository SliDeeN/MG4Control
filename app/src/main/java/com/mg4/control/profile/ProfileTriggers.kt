package com.mg4.control.profile

import android.content.Context
import com.mg4.control.debug.AppLogger
import com.mg4.control.hardware.MG4Hardware.CarIgnitionItem
import com.mg4.control.util.FirmwareInfo

/**
 * Moment où le profil s'applique tout seul (Réglages › Avancé, 2026-12-01). Vaut pour toute la chaîne :
 * choix manuel, température, Bluetooth, profil par défaut.
 *
 * ⚠️ « IGNITION_RUN », appelé READY jusqu'ici dans le code, n'est PAS le vrai READY : il arrive au contact,
 * dès que l'écran s'allume. Le vrai READY est SENSOR_EPTRDY ([com.mg4.control.hardware.ReadyWatcher]).
 *
 * @param usesReady un passage en READY applique le profil ([ReadyProfilePolicy] y a donc un sens).
 */
enum class ProfileMoment(val key: String, val usesReady: Boolean) {
    /** Le comportement d'origine, inchangé : au démarrage, puis à chaque IGNITION_RUN. */
    BOTH("both", true),
    /** Au démarrage et au réveil de la voiture (l'écran sort souvent de veille sans redémarrer, issue #28). */
    START("start", false),
    /** Au vrai READY, ou dès sa première lecture si la voiture y est déjà. */
    READY("ready", true);

    companion object {
        private const val PREFS = "mg4_settings"
        private const val KEY = "profile_apply_moment"

        fun of(key: String?): ProfileMoment = entries.firstOrNull { it.key == key } ?: BOTH

        /** Le choix enregistré. */
        fun read(ctx: Context): ProfileMoment =
            of(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

        /** Le choix appliqué : firmware inconnu, le READY ne se lit pas, on reste au comportement d'origine. */
        fun effective(ctx: Context): ProfileMoment = if (available()) read(ctx) else BOTH

        fun available(): Boolean = FirmwareInfo.getGeneration() != FirmwareInfo.Gen.UNKNOWN

        fun save(ctx: Context, m: ProfileMoment) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, m.key).apply()
            AppLogger.i("MG4_PROFILE", "Application automatique du profil → ${m.key}")
        }
    }
}

/**
 * Décide, à chaque événement, si le profil s'applique. Suites relevées en voiture : au réveil, RUN (READY à
 * 0) ; au passage en READY sur SWI133, CRANK puis un second RUN 0,4 à 0,7 s avant le READY ; sur SWI68,
 * aucun second RUN observé.
 *
 * Sans Android : le service fournit les horloges et les actions. Appelé sur le fil principal seulement.
 */
class ProfileTriggers(
    private val moment: () -> ProfileMoment,
    private val anyProfileWritesClimate: () -> Boolean,
    private val readyKnown: () -> Boolean,
    private val later: (Long, () -> Unit) -> Unit,
    private val apply: (String) -> Unit,
    private val climate: (String) -> Unit,
) {
    /** Dernier état d'allumage hors CRANK, simple passage entre deux états. */
    private var dernierStable: Int? = null

    /** La chaîne du démarrage du service s'applique-t-elle ? */
    fun atServiceStart(): Boolean = moment() != ProfileMoment.READY

    /** L'automatisation A/C du démarrage : elle attend le profil s'il peut régler la clim. */
    fun climateAtServiceStart(): Boolean = !climatAttendReady()

    fun onIgnition(state: Int) {
        if (state == CarIgnitionItem.CRANK) return
        val avant = dernierStable
        dernierStable = state
        if (state != CarIgnitionItem.RUN) return

        val m = moment()
        later(SETTLE_MS) {
            // START : un RUN qui suit un RUN (par CRANK) précède le READY, ce n'est pas un réveil.
            if (m == ProfileMoment.BOTH || (m == ProfileMoment.START && avant != CarIgnitionItem.RUN)) apply(ORIGIN_RUN)
            if (!climatAttendReady()) climate(ORIGIN_RUN)
        }
        // READY jamais lu : mieux vaut un profil appliqué au contact que jamais.
        if (m == ProfileMoment.READY && !readyKnown()) later(READY_UNREADABLE_MS) {
            if (moment() == ProfileMoment.READY && !readyKnown()) auReady(ORIGIN_UNREADABLE)
        }
    }

    /** [firstRead] compte autant qu'un passage : la voiture était en READY avant la fin du démarrage. */
    fun onReady(ready: Boolean, firstRead: Boolean) {
        if (!ready || moment() != ProfileMoment.READY) return
        AppLogger.i("MG4_PROFILE", if (firstRead) "READY déjà actif à la première lecture → application du profil"
            else "Passage en READY → application du profil")
        later(SETTLE_MS) { auReady(ORIGIN_READY) }
    }

    private fun auReady(origine: String) {
        apply(origine)
        if (anyProfileWritesClimate()) climate(origine)
    }

    private fun climatAttendReady() = moment() == ProfileMoment.READY && anyProfileWritesClimate()

    companion object {
        /** Laisse la couche véhicule se poser après l'événement. */
        const val SETTLE_MS = 500L
        const val READY_UNREADABLE_MS = 30_000L
        private const val ORIGIN_RUN = "IGNITION_RUN"
        private const val ORIGIN_READY = "READY"
        private const val ORIGIN_UNREADABLE = "READY illisible"
    }
}
