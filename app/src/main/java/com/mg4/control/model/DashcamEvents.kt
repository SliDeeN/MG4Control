package com.mg4.control.model

import kotlin.math.roundToInt

/** Ce que l'application caméra a vu (protocole 1). */
enum class DashcamEventType { PERSON, VEHICLE, MOVEMENT, IMPACT }
enum class DashcamEventSide { FRONT, REAR, LEFT, RIGHT, UNKNOWN }
enum class DashcamEventLevel { LOW, MEDIUM, HIGH }

/**
 * Un événement de `<préfixe>.action.SURVEILLANCE_EVENT` : personne, véhicule, mouvement (vus par les
 * caméras) ou choc (accéléromètre). Ni image, ni position, ni plaque. [distanceM] et [score] `null`
 * quand l'application ne les connaît pas ; [timeMs] (horloge murale) et [elapsedMs] (depuis le
 * démarrage de l'écran, comparable au nôtre) peuvent manquer.
 */
data class DashcamEvent(
    val id: String,
    val type: DashcamEventType,
    val side: DashcamEventSide,
    val level: DashcamEventLevel,
    val score: Int?,
    val distanceM: Float?,
    val timeMs: Long?,
    val fullRateS: Int,
    val requestId: String,
    val elapsedMs: Long? = null,
)

/**
 * Événements de l'application caméra pendant la surveillance et le camping (2026-12-03) : contrat
 * proposé par le développeur de Rivela 360, avec nos demandes (`reply_package` dans le START,
 * `elapsed_ms`, `request_id` exigé). Partie sans Android : lire, accepter, écrire la pastille.
 */
object DashcamEvents {

    /** Fin de l'action ; le début est le préfixe de l'application, comme `RECORDING_STATE`. */
    const val ACTION = "SURVEILLANCE_EVENT"
    const val PROTOCOL = 1
    /** Au-delà, un événement est périmé (une diffusion retardée, un redémarrage). */
    const val MAX_AGE_MS = 60_000L
    /** Un événement « du futur » de plus que ça est faux. */
    private const val AVANCE_MAX_MS = 5_000L

    /**
     * Lit les extras d'une diffusion ([extras] donne la valeur d'une clé). Les nombres peuvent
     * arriver en nombre ou en texte : un script ou KeyMapper n'envoie que du texte. `null` si
     * l'événement n'est pas exploitable : protocole inconnu, type inconnu, sans identifiant.
     */
    fun parse(extras: (String) -> Any?): DashcamEvent? {
        val protocole = entier(extras("protocol")) ?: return null
        if (protocole != PROTOCOL) return null
        val id = texte(extras("event_id"))?.takeIf { it.isNotBlank() } ?: return null
        val type = when (texte(extras("type"))?.trim()?.lowercase()) {
            "person" -> DashcamEventType.PERSON
            "vehicle" -> DashcamEventType.VEHICLE
            "movement" -> DashcamEventType.MOVEMENT
            "impact" -> DashcamEventType.IMPACT
            else -> return null
        }
        val cote = when (texte(extras("side"))?.trim()?.lowercase()) {
            "front" -> DashcamEventSide.FRONT
            "rear" -> DashcamEventSide.REAR
            "left" -> DashcamEventSide.LEFT
            "right" -> DashcamEventSide.RIGHT
            else -> DashcamEventSide.UNKNOWN
        }
        val niveau = when (texte(extras("level"))?.trim()?.lowercase()) {
            "medium" -> DashcamEventLevel.MEDIUM
            "high" -> DashcamEventLevel.HIGH
            else -> DashcamEventLevel.LOW
        }
        return DashcamEvent(
            id = id, type = type, side = cote, level = niveau,
            score = entier(extras("score"))?.takeIf { it >= 0 },
            distanceM = flottant(extras("distance_m"))?.takeIf { it >= 0f && !it.isNaN() },
            timeMs = long(extras("time_ms"))?.takeIf { it > 0 },
            fullRateS = entier(extras("full_rate_s")) ?: -1,
            requestId = texte(extras("request_id")).orEmpty(),
            elapsedMs = long(extras("elapsed_ms"))?.takeIf { it > 0 },
        )
    }

    /**
     * Vrai si l'événement vient du START en cours ([currentRequest], que seule l'application caméra
     * connaît : notre récepteur est ouvert à toutes les applications) et n'a pas plus de
     * [MAX_AGE_MS]. L'âge se lit sur [DashcamEvent.elapsedMs] quand il est là : l'horloge murale de
     * l'écran peut sauter au réveil. Sans aucune heure, l'événement est pris tel quel.
     */
    fun accepts(e: DashcamEvent, currentRequest: String?, nowElapsed: Long, nowWall: Long): Boolean {
        if (currentRequest.isNullOrEmpty() || e.requestId != currentRequest) return false
        val age = e.elapsedMs?.let { nowElapsed - it } ?: e.timeMs?.let { nowWall - it } ?: return true
        return age in -AVANCE_MAX_MS..MAX_AGE_MS
    }

    /**
     * Le texte de la pastille : « Personne · côté gauche · ~2 m · 22:14 ». [word] traduit `person`,
     * `side_left`, `level_high`… ; [distance] écrit des mètres ; [time] est l'heure de réception. Le
     * choc donne sa force à la place du côté, qu'il ne connaît pas. Ce qui est inconnu est omis.
     */
    fun label(e: DashcamEvent, word: (String) -> String, distance: (Int) -> String, time: String?): String {
        val parts = mutableListOf(word(e.type.name.lowercase()))
        if (e.type == DashcamEventType.IMPACT) parts += word("level_" + e.level.name.lowercase())
        else if (e.side != DashcamEventSide.UNKNOWN) parts += word("side_" + e.side.name.lowercase())
        e.distanceM?.let { parts += distance(it.roundToInt().coerceAtLeast(1)) }
        if (time != null) parts += time
        return parts.joinToString(" · ")
    }

    /**
     * Alerte dissuasive de la surveillance (2026-12-03) : un choc, ou une personne à [ALERTE_M] ou moins —
     * de confiance forte si la distance est inconnue. Pas les véhicules ni les mouvements : un parking ou
     * une rue en produisent sans cesse. Le `level` d'une personne est la confiance de l'IA, pas la menace.
     */
    fun isAlert(e: DashcamEvent): Boolean = when (e.type) {
        DashcamEventType.IMPACT -> true
        DashcamEventType.PERSON -> e.distanceM?.let { it <= ALERTE_M } ?: (e.level == DashcamEventLevel.HIGH)
        else -> false
    }

    const val ALERTE_M = 2f

    /** Une couleur par famille : la personne, ce qui bouge (véhicule, mouvement), le choc. */
    fun colorKey(t: DashcamEventType): String = when (t) {
        DashcamEventType.PERSON -> "person"
        DashcamEventType.VEHICLE, DashcamEventType.MOVEMENT -> "motion"
        DashcamEventType.IMPACT -> "impact"
    }

    private fun texte(v: Any?): String? = v?.toString()
    private fun entier(v: Any?): Int? = when (v) { is Number -> v.toInt(); is String -> v.trim().toIntOrNull(); else -> null }
    private fun long(v: Any?): Long? = when (v) { is Number -> v.toLong(); is String -> v.trim().toLongOrNull(); else -> null }
    private fun flottant(v: Any?): Float? = when (v) { is Number -> v.toFloat(); is String -> v.trim().toFloatOrNull(); else -> null }
}

/**
 * Ce que l'écran montre des événements d'une séance : le compteur, le dernier événement (la pastille)
 * et ses mises en évidence. Les instants sont en `elapsedRealtime`. Sans Android.
 */
class DashcamEventBoard {

    /** Le dernier événement retenu, avec la minute du jour de sa réception (l'heure affichée). */
    data class Last(val event: DashcamEvent, val minuteOfDay: Int)

    var count = 0
        private set
    var last: Last? = null
        private set
    private val historique = ArrayDeque<Last>()
    /** Tous les événements retenus, du plus récent au plus ancien, [HISTORIQUE] au plus. */
    val history: List<Last> get() = historique.toList()
    private var evidenceJusqua = 0L
    private var cadreJusqua = 0L
    private var alerte: Last? = null
    private var alerteJusqua = 0L
    private val vus = LinkedHashSet<String>()

    /**
     * Ajoute un événement ; faux si déjà vu (même identifiant). Il devient la pastille, sauf si un
     * événement plus fort est encore mis en évidence : un mouvement ne cache pas un choc. Il compte
     * dans tous les cas.
     */
    fun add(e: DashcamEvent, nowMs: Long, minuteOfDay: Int): Boolean {
        if (!vus.add(e.id)) return false
        if (vus.size > SOUVENIRS) vus.remove(vus.first())
        count++
        historique.addFirst(Last(e, minuteOfDay))
        if (historique.size > HISTORIQUE) historique.removeLast()
        val avant = last?.event
        if (avant == null || !highlighted(nowMs) || e.level >= avant.level) {
            last = Last(e, minuteOfDay)
            val s = if (e.fullRateS > 0) e.fullRateS.coerceAtMost(MAX_EVIDENCE_S) else MAX_EVIDENCE_S
            evidenceJusqua = nowMs + s * 1000L
        }
        if (e.type == DashcamEventType.IMPACT) cadreJusqua = nowMs + CADRE_MS
        if (DashcamEvents.isAlert(e)) {
            alerte = Last(e, minuteOfDay)
            val s = if (e.fullRateS > 0) e.fullRateS.coerceAtMost(MAX_EVIDENCE_S) else MAX_EVIDENCE_S
            alerteJusqua = nowMs + s * 1000L
        }
        return true
    }

    /** La pastille s'anime (côté qui pulse) jusqu'à la fin de la vidéo pleine cadence. */
    fun highlighted(nowMs: Long): Boolean = last != null && nowMs < evidenceJusqua

    /** Le cadre rouge clignote après un choc. */
    fun flashing(nowMs: Long): Boolean = nowMs < cadreJusqua

    /** L'événement qui tient l'alerte dissuasive, tant qu'elle dure ; `null` sinon. */
    fun alert(nowMs: Long): Last? = alerte?.takeIf { nowMs < alerteJusqua }

    /** Secondes avant le retour à l'écran normal (arrondi au-dessus). */
    fun alertSecondsLeft(nowMs: Long): Int = ((alerteJusqua - nowMs + 999) / 1000).toInt().coerceAtLeast(0)

    /** Un toucher sur l'écran : l'alerte se ferme ; un nouvel événement sérieux la relancera. */
    fun dismissAlert() {
        alerte = null
        alerteJusqua = 0
    }

    /** `event_count` de `RECORDING_STATE` : rattrape des événements manqués, jamais à la baisse. */
    fun catchUp(n: Int) {
        if (n > count) count = n
    }

    fun reset() {
        count = 0
        last = null
        evidenceJusqua = 0
        cadreJusqua = 0
        vus.clear()
        historique.clear()
        dismissAlert()
    }

    private companion object {
        const val MAX_EVIDENCE_S = 30
        const val CADRE_MS = 3_000L
        const val SOUVENIRS = 64
        const val HISTORIQUE = 50
    }
}

/**
 * Bilan de fin d'une surveillance ou d'une nuit de camping qui a filmé (2026-12-03) : ce que montre la
 * fenêtre « Pendant votre absence » / « Pendant la nuit ». [events] du plus récent au plus ancien ;
 * [count] peut dépasser leur nombre (plus de 50, ou rattrapés par l'état de l'application).
 */
data class DashcamEventReport(
    val camping: Boolean,
    /** Minutes depuis minuit. */
    val startMinute: Int,
    val endMinute: Int,
    val end: PreClimateEnd,
    val count: Int,
    val events: List<DashcamEventBoard.Last>,
    val appName: String?,
    val appPackage: String?,
    /** Le programme terminé (2026-12-03) : surveillance ou camping par défaut, comme avant. */
    val kind: KeeperKind = if (camping) KeeperKind.CAMPING else KeeperKind.SURVEILLANCE,
    /** Sa consommation ; `null` = moins d'une minute mesurée. */
    val energy: KeeperSessionEnergy? = null,
) {
    val impacts: Int get() = events.count { it.event.type == DashcamEventType.IMPACT }
    val persons: Int get() = events.count { it.event.type == DashcamEventType.PERSON }
    val motions: Int get() = events.count { it.event.type == DashcamEventType.VEHICLE || it.event.type == DashcamEventType.MOVEMENT }
    /** Événements comptés mais pas détaillés dans la liste. */
    val hidden: Int get() = (count - events.size).coerceAtLeast(0)

    companion object {
        /** Seulement s'il s'est passé quelque chose ; jamais pour un décompte annulé. */
        fun shows(end: PreClimateEnd, count: Int): Boolean = shows(end, count, null)

        /** Des événements, ou une consommation mesurée (2026-12-03) ; jamais pour un décompte annulé. */
        fun shows(end: PreClimateEnd, count: Int, energy: KeeperSessionEnergy?): Boolean =
            end != PreClimateEnd.CANCELLED && (count > 0 || energy != null)

        /** Pas de fenêtre en roulant : on attend l'arrêt. Vitesse illisible (voiture éteinte) : à l'arrêt. */
        fun mustWait(speedKmh: Float?): Boolean = speedKmh != null && speedKmh > ARRET_KMH

        private const val ARRET_KMH = 3f
    }
}
