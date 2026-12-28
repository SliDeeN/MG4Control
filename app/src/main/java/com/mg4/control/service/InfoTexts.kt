package com.mg4.control.service

import android.content.Context
import com.mg4.control.R
import com.mg4.control.model.BubbleInfo
import com.mg4.control.model.ChargeCurrent
import com.mg4.control.model.ClusterBlock
import com.mg4.control.model.ClusterInfo
import com.mg4.control.model.DistanceUnit
import com.mg4.control.model.DriveMode
import com.mg4.control.model.FloatingButton
import com.mg4.control.model.RegenLevel
import com.mg4.control.model.RuleSignal
import com.mg4.control.model.StatsTracker
import com.mg4.control.model.TripPeriod
import com.mg4.control.profile.ProfileManager
import com.mg4.control.stats.TripCostPrice
import com.mg4.control.ui.AndroidRuleWords
import com.mg4.control.ui.widget.ClusterBlocks
import com.mg4.control.util.ClockOffsetSetting
import com.mg4.control.util.DistanceSetting
import com.mg4.control.util.TyreUnitSetting
import java.util.Date

/**
 * Le texte d'une information affichée par une bulle ou une barre flottante : [of] pour une valeur déjà
 * lue (sorti de [FloatingButtonsOverlay] le 2026-12-24), [widest] pour les plus longues possibles, qui
 * donnent à sa case d'une barre une largeur fixe ([BarCells]).
 */
internal object InfoTexts {

    private fun locale(ctx: Context) = ctx.resources.configuration.locales[0]
    private fun bloc(b: FloatingButton) = ClusterBlock(b.info, unit = b.unit, net = b.net)

    /** Compteur de trajet ([ClusterInfo.TRIP_KEYS]), comme une case de l'écran conducteur. */
    fun trip(ctx: Context, b: FloatingButton, t: ClusterInfo.Trip, prix: ClusterInfo.TripPrice?): String {
        val v = ClusterInfo.tripValue(bloc(b), t, DistanceSetting.unit(ctx), locale(ctx), prix) ?: return BubbleInfo.UNKNOWN
        val unite = ClusterBlocks.unite(ctx, v.second)
        return if (unite.isNullOrEmpty() || v.first == BubbleInfo.UNKNOWN) v.first else "${v.first} $unite"
    }

    /** Consommation en direct : le calcul de la jauge de l'écran conducteur ; des kW sous 5 km/h (2026-12-20). */
    fun live(ctx: Context, b: FloatingButton, kw: Float?, kmh: Float?): String {
        val (texte, unite) = ClusterInfo.liveConsumption(bloc(b), kw, kmh, DistanceSetting.unit(ctx), locale(ctx))
        return if (unite == null) texte else "$texte $unite"
    }

    fun time(ctx: Context, ms: Long): String = android.text.format.DateFormat.getTimeFormat(ctx).format(Date(ms))

    /** L'heure affichée ; horloge d'usine au réveil (~2019) : pas d'heure plutôt qu'une heure fausse. */
    fun now(ctx: Context): String {
        val maintenant = System.currentTimeMillis()
        if (!StatsTracker.clockPlausible(maintenant)) return BubbleInfo.UNKNOWN
        // Décalage de l'heure affichée (issue #311) : l'information seulement, jamais l'horloge.
        return time(ctx, ClockOffsetSetting.shown(ctx, maintenant))
    }

    /** Valeur [lu] du signal [s] : le texte, et l'état d'un oui / non. */
    fun of(ctx: Context, m: AndroidRuleWords, b: FloatingButton, s: RuleSignal, lu: Any?, distance: DistanceUnit): Pair<String, Boolean?> {
        // Temps depuis READY : en chronomètre, ou en minutes sans les secondes (issue #329).
        BubbleInfo.duration(s, lu, b.seconds)?.let { (texte, unite) -> return (if (unite == null) texte else "$texte $unite") to null }
        // Pression des pneus : dans l'unité choisie (bar, PSI, kPa).
        BubbleInfo.pressure(s, lu, TyreUnitSetting.unit(ctx), locale(ctx))?.let { (texte, unite) -> return "$texte $unite" to null }
        // Sièges chauffants : Arrêt / Faible / Moyen / Fort plutôt que 0–3 (2026-11-24).
        BubbleInfo.seatLevel(s, lu)?.let { n -> m.seatLevel(n)?.let { return it to BubbleInfo.toggleState(lu) } }
        // Vitesse et autonomie dans l'unité générale.
        val converti = BubbleInfo.inDistanceUnit(s, lu, distance)
        val v = converti?.first ?: lu
        val unite = converti?.second ?: m.unit(s).ifEmpty { BubbleInfo.extraUnit(s) }
        return BubbleInfo.format(v, unite, ctx.getString(R.string.common_on), ctx.getString(R.string.common_off),
            { m.value(s, it) }, decimal = BubbleInfo.oneDecimal(s)) to BubbleInfo.toggleState(v)
    }

    /** Les plus longs textes que [b] peut montrer : des valeurs extrêmes, écrites comme les vraies. */
    fun widest(ctx: Context, m: AndroidRuleWords, b: FloatingButton): List<String> = when (val cle = b.info) {
        in ClusterInfo.TRIP_KEYS -> listOf(trip(ctx, b, GRAND_TRAJET, ClusterInfo.TripPrice(1f, TripCostPrice.get(ctx)?.currency ?: "€")))
        ClusterInfo.LIVE_CONSUMPTION -> listOf(live(ctx, b, -52f, 90f), live(ctx, b, -188f, 90f), live(ctx, b, -28.8f, 1f))
        // 22 h 58 : quatre chiffres, et « PM » quand l'heure s'écrit sur douze heures.
        BubbleInfo.TIME -> listOf(time(ctx, Date(126, 0, 1, 22, 58).time))
        else -> BubbleInfo.signal(cle)?.let { s -> extremes(ctx, s).map { of(ctx, m, b, s, it, DistanceSetting.unit(ctx)).first } }.orEmpty()
    }

    private val GRAND_TRAJET = ClusterInfo.Trip(averageWhPerKm = 288f, distanceKm = 888.8f, consumedKwh = 88.88f,
        regenWh = 28_880f, powerKw = -188f, averageKmh = 188f)

    private fun extremes(ctx: Context, s: RuleSignal): List<Any> = when (s.kind) {
        RuleSignal.Kind.BOOL -> listOf(true, false)
        RuleSignal.Kind.NUMBER -> when (s) {
            RuleSignal.SOC, RuleSignal.BRIGHTNESS, RuleSignal.CHARGE_LIMIT -> listOf(100.0)
            RuleSignal.OUTSIDE_TEMP -> listOf(-28.8)
            RuleSignal.SPEED -> listOf(188.0)
            RuleSignal.BATTERY_POWER -> listOf(-188.0)
            RuleSignal.HVAC_TEMP, RuleSignal.VOLUME -> listOf(28.0)
            RuleSignal.FAN -> listOf(8.0)
            RuleSignal.SEAT_HEAT_LEFT, RuleSignal.SEAT_HEAT_RIGHT -> listOf(0.0, 1.0, 2.0, 3.0)
            // Avec ses secondes : 9:58:48 ; sans : « 58 min », puis « 9:58 h ».
            RuleSignal.DRIVE_MINUTES -> listOf(58.0, 598.8)
            RuleSignal.ALTITUDE -> listOf(2_888.0)
            RuleSignal.ODOMETER -> listOf(188_888.0)
            // Autonomie en km, pneus en kPa ou en °C : trois chiffres au plus.
            else -> listOf(288.0)
        }
        RuleSignal.Kind.TEXT, RuleSignal.Kind.TEXT_SET -> when (s) {
            RuleSignal.DRIVE_MODE -> DriveMode.entries.map { it.name }
            RuleSignal.REGEN -> RegenLevel.entries.map { it.name }
            RuleSignal.PROFILE -> ProfileManager(ctx).getAll().map { it.id }
            RuleSignal.GEAR -> listOf(RuleSignal.GEAR_PARK, RuleSignal.GEAR_DRIVE, RuleSignal.GEAR_OTHER)
            RuleSignal.RECIRC -> listOf("INNER", "OUTSIDE", "AUTO")
            RuleSignal.CHARGE_CURRENT -> ChargeCurrent.TEXTES
            else -> emptyList()
        }
    }

    /** Totaux de la période de [b], pour ses compteurs. */
    fun period(b: FloatingButton): TripPeriod = TripPeriod.of(b.period)
}
