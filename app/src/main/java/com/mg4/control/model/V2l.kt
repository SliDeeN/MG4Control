package com.mg4.control.model

import kotlin.math.roundToInt

/**
 * V2L : la voiture alimente des appareils par un adaptateur dans la prise de charge (2026-12-28). Codes relevés
 * dans les services et écrans d'origine (SWI68, SWI165, SWI133) et dans `EvCharge` des A9 (SWI69, SWI131,
 * SWI132) : mêmes propriétés et mêmes valeurs partout, lues par [com.mg4.control.hardware.EnergyReader.v2lRaw].
 *
 * Le statut est celui de la charge, 0x2140f409 : 11 y veut dire « connecteur de décharge V2L branché », bien que
 * la constante SAIC s'appelle aussi « super offboard ».
 */
object V2l {

    enum class Phase { CONNECTED, RUNNING, STOPPED, DONE }

    /** Pourquoi la voiture a coupé. */
    enum class Reason { FAULT, NOT_CONNECTED, OVERLOAD, OVERHEAT, LOCK, FAILED }

    fun phase(statut: Int?): Phase? = when (statut) {
        11 -> Phase.CONNECTED
        13 -> Phase.RUNNING
        14 -> Phase.STOPPED
        15 -> Phase.DONE
        else -> null
    }

    // ── Seuil d'arrêt, 0x2140f42f : la batterie à garder ──
    const val MIN_PCT = 20
    const val MAX_PCT = 80
    private const val PAS_PCT = 10

    /** Les sept crans du curseur. */
    val CRANS: List<Int> = (MIN_PCT..MAX_PCT step PAS_PCT).toList()

    fun cran(pct: Float): Int = ((pct / PAS_PCT).roundToInt() * PAS_PCT).coerceIn(MIN_PCT, MAX_PCT)

    /** Cran → code (20 % → 1 … 80 % → 7). */
    fun code(pct: Int): Int = cran(pct.toFloat()) / PAS_PCT - 1

    /** Code → cran, `null` hors de 1..7. */
    fun pct(code: Int?): Int? = code?.takeIf { it in 1..7 }?.let { (it + 1) * PAS_PCT }

    /** L'écran d'origine refuse de démarrer avec un seuil au-dessus du niveau. Inconnu : la voiture tranchera. */
    fun canStart(stopPct: Int?, soc: Float?): Boolean = stopPct == null || soc == null || stopPct <= soc

    /** Motif d'arrêt : [reason] 0x2140f441 (ancien SDK), sinon [controlResult] 0x2140f431 (A9), où 1 = succès. */
    fun reason(reason: Int?, controlResult: Int?): Reason? = motif(reason) ?: motif(controlResult)

    private fun motif(code: Int?): Reason? = when (code) {
        2 -> Reason.FAULT
        3 -> Reason.NOT_CONNECTED
        4 -> Reason.OVERLOAD
        5 -> Reason.OVERHEAT
        6 -> Reason.LOCK
        7 -> Reason.FAILED
        else -> null
    }

    /** Au-delà, ce n'est plus un temps restant (une semaine) ni une autonomie (plafond du service SAIC). */
    const val MAX_MINUTES = 7 * 24 * 60
    const val MAX_RANGE_KM = 2046

    /**
     * Une grandeur et son drapeau, où 1 = invalide. 1023, la sentinelle des grandeurs de charge, est aussi un
     * temps restant plausible (17 h à faible puissance) : écartée seulement si le drapeau ne dit pas « valide ».
     */
    fun valid(value: Int?, invalid: Int?, max: Int): Int? =
        value?.takeIf { invalid != 1 && it in 0..max && (invalid == 0 || it != ChargeDisplay.SENTINELLE) }

    /** Valeurs brutes d'un relevé. */
    data class Raw(
        val statut: Int?,
        /** Marche / arrêt, 0x2140f430 : mêmes codes que [ChargeControl]. */
        val control: Int?,
        val stopCode: Int?,
        /** Réponse au seuil : 1 pris, 2 au-dessus du niveau, 7 échec. Pour le journal. */
        val response: Int?,
        val reason: Int?,
        val controlResult: Int?,
        val minutes: Int?,
        val minutesInvalid: Int?,
        /** Autonomie qui restera au seuil, en km. */
        val range: Int?,
        val rangeInvalid: Int?,
    )

    /** Ce que montre le pop-up, en plus de ce qu'il partage avec une charge. */
    data class State(
        val phase: Phase,
        /** Au moins une fois en marche depuis le branchement : il y a une courbe et des totaux. */
        val started: Boolean,
        val stopPct: Int?,
        val stopPending: Boolean,
        /** Seuil que la voiture n'a pas pris, montré quelques secondes. */
        val stopRefused: Int?,
        val control: Int?,
        val controlPending: Boolean,
        val controlRefused: Int?,
        val reason: Reason?,
        val minutesLeft: Int?,
        val rangeKeptKm: Int?,
        val usedPct: Float?,
    )
}

/**
 * Un branchement V2L, du câble mis au câble retiré : la phase, les demandes en attente, et la session en cours
 * ([log], la même que pour une charge, où la puissance est celle qui SORT de la batterie). Sans Android ; tenu
 * par le fil de [com.mg4.control.service.ChargeMonitor]. Temps monotone.
 */
class V2lTracker(
    /** Heure à l'horloge pour un temps monotone, ou `null` si elle n'est pas crédible. */
    private val clock: ((Long) -> Long?)?,
) {
    /** Une demande : écrite, puis attendue jusqu'à ce que la voiture la reflète, ou dite refusée un moment. */
    private class Ask {
        var value: Int? = null
        private var since = 0L
        var refused: Int? = null
        private var refusedAt = 0L

        fun ask(v: Int, accepted: Boolean, now: Long) {
            if (accepted) { value = v; since = now; refused = null } else refuse(v, now)
        }

        fun follow(now: Long, taken: (Int) -> Boolean) {
            val v = value
            if (v != null) {
                if (taken(v)) value = null else if (now - since > WAIT_MS) refuse(v, now)
            }
            if (refused != null && now - refusedAt > SHOWN_MS) refused = null
        }

        private fun refuse(v: Int, now: Long) { value = null; refused = v; refusedAt = now }
    }

    var log: ChargeLog? = null
        private set
    var phase = V2l.Phase.CONNECTED
        private set
    private var raw: V2l.Raw? = null
    private var soc: Float? = null
    private val stop = Ask()
    private val control = Ask()

    /** Un relevé ; [kwOut] : puissance qui sort de la batterie. */
    fun read(now: Long, r: V2l.Raw, soc: Float?, kwOut: Float?) {
        raw = r
        soc?.let { this.soc = it }
        V2l.phase(r.statut)?.let { phase = it }
        stop.follow(now) { V2l.pct(r.stopCode) == it }
        control.follow(now) { ChargeControl.pris(it, r.control) }
        val l = log
        if (phase == V2l.Phase.RUNNING) {
            val fin = l?.finMs
            if (l == null || (fin != null && now - fin > RESUME_MS)) log = ChargeLog(now, clock?.invoke(now), this.soc, null)
            else if (fin != null) l.reprendre()
            log?.ajouter(now, kwOut?.coerceAtLeast(0f), this.soc)
        } else l?.terminer(now)
    }

    fun askStop(pct: Int, accepted: Boolean, now: Long) = stop.ask(V2l.cran(pct.toFloat()), accepted, now)
    fun askControl(code: Int, accepted: Boolean, now: Long) = control.ask(code, accepted, now)

    fun state(): V2l.State {
        val r = raw
        val running = phase == V2l.Phase.RUNNING
        return V2l.State(
            phase = phase,
            started = log != null,
            stopPct = stop.value ?: V2l.pct(r?.stopCode),
            stopPending = stop.value != null,
            stopRefused = stop.refused,
            control = control.value ?: r?.control,
            controlPending = control.value != null,
            controlRefused = control.refused,
            reason = if (phase == V2l.Phase.STOPPED) V2l.reason(r?.reason, r?.controlResult) else null,
            minutesLeft = if (running) V2l.valid(r?.minutes, r?.minutesInvalid, V2l.MAX_MINUTES) else null,
            rangeKeptKm = V2l.valid(r?.range, r?.rangeInvalid, V2l.MAX_RANGE_KM),
            usedPct = log?.socDebut?.let { d -> soc?.let { (d - it).coerceAtLeast(0f) } },
        )
    }

    private companion object {
        const val WAIT_MS = 20_000L
        const val SHOWN_MS = 8_000L
        /** Relancé dans ce délai, c'est la même session, comme une charge. */
        const val RESUME_MS = 10 * 60_000L
    }
}
