package com.mg4.control.model

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Bulle d'information (issue #236, 2026-11-10, maquette validée) : au lieu de son titre, une bulle
 * affiche une valeur — celles que lisent les automatisations ([RuleSignal]), plus l'heure — en
 * « valeur », « libellé + valeur » ou « icône + valeur » ; au toucher, son action ou rien. Une
 * valeur oui / non colore la bulle comme une bascule. Ici ce qui se décide sans Android.
 */
object BubbleInfo {

    /** L'heure, en plus des signaux du véhicule. */
    const val TIME = "TIME"

    const val STYLE_VALUE = "value"
    const val STYLE_LABEL = "label"
    const val STYLE_ICON = "icon"
    /** Icône au-dessus de la valeur : dans une barre flottante seulement ([FloatingBars.infoStyle], 2026-12-24). */
    const val STYLE_STACK = "stack"

    /** Relecture : toutes les secondes pour ce qui bouge vite, toutes les [SLOW_EVERY] secondes sinon. */
    const val TICK_MS = 1_000L
    const val SLOW_EVERY = 5
    // Temps depuis READY : un chronomètre (2026-11-20), ses secondes doivent défiler. Lu sur
    // l'horloge interne, sans binder : rien ne coûte à le relire chaque seconde.
    // Compteurs de trajet (2026-11-22) : lus en mémoire ([com.mg4.control.service.TripMeter]).
    // Puissance de la batterie (issue #309) : elle bouge à chaque coup d'accélérateur.
    private val RAPIDES = setOf(TIME, RuleSignal.SPEED.name, RuleSignal.DRIVE_MINUTES.name, RuleSignal.BATTERY_POWER.name) +
        ClusterInfo.TRIP_KEYS + ClusterInfo.LIVE_CONSUMPTION

    /** Ce qu'affiche une valeur illisible : jamais un chiffre inventé. */
    const val UNKNOWN = "—"

    /**
     * Ordre du choix : les plus utiles d'abord, puis le reste dans l'ordre des signaux. Ce qui
     * n'a pas de sens sur une bulle (firmware, Wi-Fi par son nom…) n'est pas proposé.
     */
    val FIRST = listOf(RuleSignal.SOC.name, RuleSignal.RANGE.name, RuleSignal.OUTSIDE_TEMP.name, TIME,
        RuleSignal.SPEED.name, RuleSignal.HVAC_TEMP.name, RuleSignal.DRIVE_MODE.name, RuleSignal.REGEN.name,
        RuleSignal.PROFILE.name, RuleSignal.VOLUME.name, RuleSignal.CHARGE_LIMIT.name)
    private val EXCLUS = setOf(RuleSignal.FIRMWARE, RuleSignal.WIFI_SSID, RuleSignal.BT_DEVICE, RuleSignal.PROJECTION_PHONE, RuleSignal.DATA_TODAY_MB,
        RuleSignal.DATA_MONTH_MB, RuleSignal.SUN_UP,
        // Retirée des automatisations (lecture non fiable) : nulle part ailleurs non plus (2026-11-12).
        RuleSignal.KEY_AWAY,
        // Clignotant (2026-11-19) : un déclencheur, sans intérêt affiché dans une bulle.
        RuleSignal.TURN_SIGNAL)

    /** Les choix, dans l'ordre ; [available] écarte ce que la voiture ne sait pas lire. */
    fun choices(available: (RuleSignal) -> Boolean = { true }): List<String> {
        val reste = RuleSignal.entries.filter { it !in EXCLUS && it.name !in FIRST }.map { it.name }
        // Puissance et consommation en direct (2026-12-14), puis compteurs de trajet (2026-11-22) : après les
        // plus utiles, avant le reste.
        val combine = ClusterInfo.TRIP_KEYS + ClusterInfo.LIVE_CONSUMPTION
        return (FIRST + RuleSignal.BATTERY_POWER.name + ClusterInfo.LIVE_CONSUMPTION + ClusterInfo.TRIP_KEYS + reste).distinct()
            .filter { k -> k == TIME || k in combine || signal(k)?.let(available) == true }
    }

    fun isInfo(b: FloatingButton): Boolean = b.info != null
    fun signal(key: String?): RuleSignal? = RuleSignal.entries.firstOrNull { it.name == key }
    fun style(b: FloatingButton): String = b.infoStyle?.takeIf { it == STYLE_VALUE || it == STYLE_ICON } ?: STYLE_LABEL
    /** Au toucher, l'action (vrai pour toute bulle d'avant la fonction). */
    fun tapRuns(b: FloatingButton): Boolean = b.tapAction != false
    fun fast(key: String?): Boolean = key in RAPIDES

    /**
     * Temps depuis READY affiché en chronomètre (variante A, 2026-11-20, à la demande d'un
     * utilisateur qui s'en sert comme minuteur de trajet) : « 12:34 », puis « 1:02:03 » passé
     * une heure. La valeur reste en minutes pour les automatisations ; seul l'affichage change.
     * `null` pour les autres informations ou une valeur illisible.
     */
    fun chrono(s: RuleSignal, value: Any?): String? {
        if (s != RuleSignal.DRIVE_MINUTES) return null
        val minutes = (value as? Number)?.toDouble()?.takeUnless { it.isNaN() } ?: return null
        val total = (minutes * 60.0).toLong().coerceAtLeast(0L)
        val h = total / 3600
        val m = (total % 3600) / 60
        val sec = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
        else String.format(Locale.US, "%d:%02d", m, sec)
    }

    /** Le choix « Secondes » n'a de sens que pour la durée depuis READY (issue #329). */
    fun hasSeconds(key: String?): Boolean = key == RuleSignal.DRIVE_MINUTES.name

    /**
     * Durée affichée et son unité (issue #329, 2026-12-22) : le [chrono], ou sans les secondes
     * ([seconds] = `false`) « 10 » min puis « 1:02 » h ; jamais arrondie vers le haut. `null` comme [chrono].
     */
    fun duration(s: RuleSignal, value: Any?, seconds: Boolean?): Pair<String, String?>? {
        val c = chrono(s, value) ?: return null
        if (seconds != false) return c to null
        val court = c.substringBeforeLast(':')
        return court to (if (':' in court) "h" else "min")
    }

    /** Unités que la liste des automatisations n'écrit pas, mais qu'une bulle doit montrer. */
    fun extraUnit(s: RuleSignal): String = when (s) {
        RuleSignal.HVAC_TEMP -> " °C"
        RuleSignal.BRIGHTNESS, RuleSignal.CHARGE_LIMIT -> " %"
        RuleSignal.DRIVE_MINUTES -> " min"
        else -> ""
    }

    /**
     * Texte d'une valeur lue : oui / non en [on] / [off], nombre entier ou à une décimale suivi de
     * [unit], texte passé par [name] (mode de conduite, profil…), [UNKNOWN] si illisible.
     */
    fun format(value: Any?, unit: String, on: String, off: String, name: (String) -> String = { it },
               locale: Locale = Locale.getDefault(), decimal: Boolean = false): String = when (value) {
        null -> UNKNOWN
        is Boolean -> if (value) on else off
        // Décimale dans la langue de l'écran (« 21,5 °C ») : c'est un affichage, pas une donnée machine.
        is Number -> value.toDouble().let { n ->
            if (n.isNaN()) UNKNOWN
            else (if (n % 1.0 == 0.0 && !decimal) n.toLong().toString() else String.format(locale, "%.1f", n)) + unit
        }
        is Collection<*> -> value.joinToString(", ") { name(it.toString()) }.ifEmpty { UNKNOWN }
        else -> value.toString().takeIf { it.isNotBlank() }?.let(name) ?: UNKNOWN
    }

    /**
     * Niveau d'un siège chauffant (2026-11-24) : l'entier 0–3 lu, à mettre en mots par l'écran
     * (Arrêt / Faible / Moyen / Fort) ; `null` pour les autres informations ou une valeur illisible.
     */
    fun seatLevel(s: RuleSignal, value: Any?): Int? {
        if (s != RuleSignal.SEAT_HEAT_LEFT && s != RuleSignal.SEAT_HEAT_RIGHT) return null
        val n = (value as? Number)?.toDouble()?.takeUnless { it.isNaN() } ?: return null
        return Math.round(n).toInt().takeIf { it in 0..3 }
    }

    /**
     * Pression d'un pneu (2026-11-20) : lue en kPa, montrée dans l'unité choisie — le texte et
     * l'unité ; `null` pour les autres informations, ou sans valeur lisible.
     */
    fun pressure(s: RuleSignal, value: Any?, unit: TyrePressure.PressureUnit, locale: Locale): Pair<String, String>? {
        if (!s.isTyrePressure) return null
        val kpa = (value as? Number)?.toDouble()?.takeUnless { it.isNaN() }?.let { Math.round(it).toInt() } ?: return null
        return TyrePressure.format(kpa, unit, locale) to unit.label
    }

    /**
     * Vitesse, autonomie et altitude dans l'unité de distance générale (2026-11-10) : la valeur (en miles,
     * arrondie à l'entier) et son unité ; `null` pour les autres informations. En km, rien ne change.
     */
    fun inDistanceUnit(s: RuleSignal, value: Any?, unit: DistanceUnit): Pair<Any?, String>? {
        val n = (value as? Number)?.toFloat()?.takeUnless { it.isNaN() }
        return when (s) {
            RuleSignal.SPEED ->
                (if (unit == DistanceUnit.KM || n == null) value else unit.speedFromKmh(n).roundToInt()) to " ${unit.speedShort}"
            // Odomètre (issue #268) : comme l'autonomie, en miles avec l'unité générale.
            RuleSignal.RANGE, RuleSignal.ODOMETER ->
                (if (unit == DistanceUnit.KM || n == null) value else unit.fromKm(n).roundToInt()) to " ${unit.short}"
            // Altitude (2026-11-16) : pieds en miles, mètres sinon.
            RuleSignal.ALTITUDE ->
                (if (unit == DistanceUnit.KM || n == null) value else unit.altitudeFromM(n).roundToInt()) to " ${unit.altitudeShort}"
            else -> null
        }
    }

    /** Toujours une décimale (2026-11-20) : la température extérieure s'affiche « 9,0 °C », pas « 9 °C ». */
    fun oneDecimal(s: RuleSignal): Boolean = s == RuleSignal.OUTSIDE_TEMP

    /** Une valeur oui / non colore la bulle comme une bascule (choix du 2026-11-10) ; sinon rien. */
    fun toggleState(value: Any?): Boolean? = value as? Boolean
}

/**
 * Puissance lissée pour la « Consommation en direct » d'une bulle (2026-12-14), comme la jauge de l'écran
 * conducteur ([ClusterGauge.smooth]) : une seule fois par relevé, même avec plusieurs bulles, et à neuf
 * après une lecture ratée ou un long trou.
 */
class LivePower {
    private var lisse: Float? = null
    private var dernierMs = 0L

    fun add(kw: Float?, nowMs: Long): Float? {
        val ecart = nowMs - dernierMs
        if (lisse != null && ecart < BubbleInfo.TICK_MS / 2) return lisse
        dernierMs = nowMs
        lisse = kw?.takeUnless { it.isNaN() }?.let { if (ecart > TROU_MS) it else ClusterGauge.smooth(lisse, it) }
        return lisse
    }

    private companion object { const val TROU_MS = 3_000L }
}
