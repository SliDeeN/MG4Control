package com.mg4.control.ui

import android.content.Context
import com.mg4.control.R
import com.mg4.control.api.ExternalApi
import com.mg4.control.bluetooth.BluetoothProfileManager
import com.mg4.control.model.AirFlow
import com.mg4.control.model.ChargePortLock
import com.mg4.control.model.TurnSignal
import com.mg4.control.model.ChargeControl
import com.mg4.control.model.ChargeCurrent
import com.mg4.control.model.DriveMode
import com.mg4.control.model.RegenLevel
import com.mg4.control.automation.CustomRuleStore
import com.mg4.control.automation.RulePlaces
import com.mg4.control.model.RuleEvent
import com.mg4.control.model.RuleKeys
import com.mg4.control.model.RuleSignal
import com.mg4.control.model.RuleWords
import com.mg4.control.model.SunEvent
import com.mg4.control.util.CustomShortcutSettings
import com.mg4.control.profile.ProfileManager
import com.mg4.control.shortcut.ShortcutAction
import java.text.DateFormatSymbols
import java.util.Calendar

/**
 * Les mots de Mes automatisations dans la langue de l'appli (issue #201) : chaînes traduites, noms
 * des profils, des téléphones et des raccourcis. Servent à la liste, à l'éditeur et au journal du
 * moteur.
 */
class AndroidRuleWords(private val ctx: Context) : RuleWords {

    private val profils by lazy { ProfileManager(ctx).getAll().associate { it.id to it.name } }
    private val telephones by lazy {
        runCatching { BluetoothProfileManager.getBondedDevices(ctx) }.getOrNull().orEmpty()
            .associate { it.mac.uppercase() to it.name }
    }
    private val raccourcis by lazy { ShortcutCatalog.items(ctx).associate { it.action.name to it.label } }

    private fun t(id: Int, vararg a: Any): String = ctx.getString(id, *a)

    override fun signal(s: RuleSignal): String = t(signalRes(s))

    override fun unit(s: RuleSignal): String = when (s) {
        RuleSignal.SPEED -> " km/h"
        RuleSignal.SOC -> " %"
        RuleSignal.RANGE, RuleSignal.ODOMETER -> " km"
        RuleSignal.OUTSIDE_TEMP -> " °C"
        RuleSignal.ALTITUDE -> " m"
        RuleSignal.BATTERY_POWER -> " kW"
        RuleSignal.TYRE_TEMP_MAX, RuleSignal.TYRE_TEMP_FL, RuleSignal.TYRE_TEMP_FR, RuleSignal.TYRE_TEMP_RL, RuleSignal.TYRE_TEMP_RR -> " °C"
        else -> ""
    }

    /** Pression des pneus : stockée en kPa, montrée dans l'unité choisie (« 2,2 bar »). */
    override fun number(s: RuleSignal, n: Double): String? {
        if (s == RuleSignal.SEAT_HEAT_LEFT || s == RuleSignal.SEAT_HEAT_RIGHT) return seatLevel(Math.round(n).toInt())
        if (!s.isTyrePressure) return null
        val u = com.mg4.control.util.TyreUnitSetting.unit(ctx)
        return com.mg4.control.model.TyrePressure.format(Math.round(n).toInt(), u, ctx.resources.configuration.locales[0]) + " " + u.label
    }

    /**
     * Niveau d'un siège chauffant en mots (2026-11-24, sa demande) : 0 Arrêt, 1 Faible, 2 Moyen,
     * 3 Fort — le 1 est le plus doux (vert dans le pop-up HVAC). `null` hors de 0..3.
     */
    fun seatLevel(n: Int): String? = when (n) {
        0 -> t(R.string.rule_seat_off)
        1 -> t(R.string.rule_level_low)
        2 -> t(R.string.rule_level_medium)
        3 -> t(if (com.mg4.control.util.FirmwareInfo.seatHeatOnOff()) R.string.climate_on else R.string.rule_level_high)
        else -> null
    }

    override fun value(s: RuleSignal, text: String): String = when (s) {
        RuleSignal.GEAR -> if (text == RuleSignal.GEAR_OTHER) t(R.string.rule_gear_other) else text
        RuleSignal.PROFILE -> profils[text] ?: text
        RuleSignal.BT_DEVICE, RuleSignal.PROJECTION_PHONE -> telephones[text.uppercase()] ?: text
        RuleSignal.DRIVE_MODE -> DriveMode.entries.firstOrNull { it.name.equals(text, true) }?.let { driveMode(it) } ?: text
        RuleSignal.REGEN -> RegenLevel.entries.firstOrNull { it.name.equals(text, true) }?.let { regen(it) } ?: text
        RuleSignal.RECIRC -> recircRes(text)?.let { t(it) } ?: text
        RuleSignal.CHARGE_CURRENT -> chargeCurrent(text)
        RuleSignal.TURN_SIGNAL -> when (text) {
            TurnSignal.OFF -> t(R.string.turn_signal_off)
            TurnSignal.LEFT -> t(R.string.turn_signal_left)
            TurnSignal.RIGHT -> t(R.string.turn_signal_right)
            TurnSignal.HAZARD -> t(R.string.turn_signal_hazard)
            else -> text
        }
        else -> text
    }

    override fun yes(label: String) = t(R.string.rule_yes_fmt, label)
    override fun no(label: String) = t(R.string.rule_no_fmt, label)
    override fun event(e: RuleEvent): String = t(eventRes(e))
    override fun forSeconds(text: String, seconds: Int) = t(R.string.rule_for_fmt, text, seconds)
    override fun at(time: String) = t(R.string.rule_at_fmt, time)
    override val and: String get() = t(R.string.rule_and)
    override val or: String get() = t(R.string.rule_or)
    override fun none(text: String) = t(R.string.rule_none_fmt, text)
    override fun range(from: String, to: String) = t(R.string.rule_range_fmt, from, to)

    override fun days(days: List<Int>): String {
        if (days.size == 7) return t(R.string.rule_every_day)
        return days.joinToString(", ") { dayName(it) }
    }

    /** 1 = lundi … 7 = dimanche, en abrégé dans la langue de l'appli. */
    fun dayName(j: Int): String {
        val noms = DateFormatSymbols.getInstance(ctx.resources.configuration.locales[0]).shortWeekdays
        // Calendar : lundi = 2 … dimanche = 1.
        return noms[if (j == 7) Calendar.SUNDAY else j + 1]
    }

    override val always: String get() = t(R.string.rule_always)

    override fun set(key: String, value: String): String {
        // « Commencer la charge » se lit seul, sans « Marche / arrêt de la charge : » devant.
        if (key == RuleKeys.CHARGE_CONTROL) chargeControl(value)?.let { return it }
        if (key == RuleKeys.CHARGE_PORT_LOCK) portLock(value)?.let { return it }
        if (key == RuleKeys.SCREEN) screenRes(value)?.let { return t(it) }
        val nom = keyRes(key)?.let { t(it) } ?: key
        val valeur = when (key) {
            RuleKeys.BRIGHTNESS, RuleKeys.CHARGE_LIMIT -> "$value %"
            RuleKeys.VOLUME -> value
            RuleKeys.VOLUME_STEP -> if (value.startsWith("-")) value else "+$value"
            RuleKeys.AIR_FLOW -> airFlow(value)
            RuleKeys.CHARGE_CURRENT -> chargeCurrent(value)
            RuleKeys.AUTO_VOLUME -> t(when (value) { "0" -> R.string.rule_level_high; "1" -> R.string.rule_level_medium; else -> R.string.rule_level_low })
            in RuleKeys.ALL -> when (value) {
                "1", "true" -> t(R.string.rule_on)
                "0", "false" -> t(R.string.rule_off)
                else -> value
            }
            ExternalApi.SET_STEERING_HEAT, ExternalApi.SET_HVAC_POWER, ExternalApi.SET_HVAC_AC,
            ExternalApi.SET_HVAC_AUTO, ExternalApi.SET_DEFROST_FRONT, ExternalApi.SET_DEFROST_REAR -> when (value) {
                "1", "true" -> t(R.string.rule_on)
                "0", "false" -> t(R.string.rule_off)
                else -> value
            }
            ExternalApi.SET_SEAT_HEAT_LEFT, ExternalApi.SET_SEAT_HEAT_RIGHT -> value.toIntOrNull()?.let { seatLevel(it) } ?: value
            ExternalApi.SET_HVAC_TEMP -> "$value °C"
            ExternalApi.SET_PROFILE -> profils[value] ?: value
            ExternalApi.SET_REGEN -> RegenLevel.entries.firstOrNull { it.name.equals(value, true) }?.let { regen(it) } ?: value
            ExternalApi.SET_DRIVE_MODE -> DriveMode.entries.firstOrNull { it.name.equals(value, true) }?.let { driveMode(it) } ?: value
            ExternalApi.SET_HVAC_RECIRC -> recircRes(value)?.let { t(it) } ?: value
            else -> value
        }
        return t(R.string.rule_set_fmt, nom, valeur)
    }

    /** Courant de charge AC (#215) : « 6 A », « 16 A », « Max »… ; texte inconnu tel quel. */
    /** Sens de l'air (issue #275) : « Visage + Pieds » plutôt que la valeur brute 0–6. */
    fun airFlow(v: String): String {
        val p = v.toIntOrNull()?.let { AirFlow.partsOf(it) } ?: return v
        return listOfNotNull(
            t(R.string.clim_air_face).takeIf { p.face },
            t(R.string.clim_air_feet).takeIf { p.feet },
            t(R.string.clim_air_windshield_front).takeIf { p.windshield },
        ).joinToString(" + ")
    }

    fun chargeCurrent(v: String): String {
        val code = ChargeCurrent.code(v) ?: return v
        return ChargeCurrent.amperes(code)?.let { "$it A" } ?: t(R.string.charge_current_max)
    }

    /** Valeur de l'action marche / arrêt : « Commencer la charge » ou « Arrêter la charge ». */
    fun chargeControl(v: String): String? = when (ChargeControl.code(v)) {
        ChargeControl.START -> t(R.string.charge_control_start)
        ChargeControl.STOP -> t(R.string.charge_control_stop)
        else -> null
    }

    /** Valeur de l'action du verrou : « Verrouiller la prise » ou « Déverrouiller la prise ». */
    fun portLock(v: String): String? = when (ChargePortLock.code(v)) {
        ChargePortLock.LOCK -> t(R.string.charge_port_lock)
        ChargePortLock.UNLOCK -> t(R.string.charge_port_unlock)
        else -> null
    }

    fun regen(n: RegenLevel): String = t(when (n) {
        RegenLevel.OFF -> R.string.regen_off
        RegenLevel.LOW -> R.string.regen_low
        RegenLevel.MEDIUM -> R.string.regen_medium
        RegenLevel.HIGH -> R.string.regen_high
        RegenLevel.ADAPTIVE -> R.string.regen_adaptive
        RegenLevel.ONE_PEDAL -> R.string.regen_one_pedal
    })

    fun driveMode(m: DriveMode): String = t(when (m) {
        DriveMode.ECO -> R.string.drive_eco
        DriveMode.NORMAL -> R.string.drive_normal
        DriveMode.SPORT -> R.string.drive_sport
        DriveMode.SNOW -> R.string.drive_snow
        DriveMode.CUSTOM -> R.string.drive_custom
    })

    override fun shortcut(name: String): String = raccourcis[name]
        ?: ShortcutAction.entries.firstOrNull { it.name == name }?.name ?: name

    override fun profile(id: String) = t(R.string.rule_act_profile_fmt, profils[id] ?: id)
    override fun waitFor(seconds: Int) = t(R.string.rule_act_wait_fmt, seconds)
    override fun ifThen(condition: String) = t(R.string.rule_act_if_fmt, condition)
    override fun ifSummary(condition: String, then: String, otherwise: String?) =
        t(R.string.rule_sum_if_fmt, condition, then) + (otherwise?.let { t(R.string.rule_sum_else_fmt, it) } ?: "")
    override fun repeat(times: Int) = t(R.string.rule_repeat_fmt, times)
    override fun notify(text: String) = t(R.string.rule_act_notify_fmt, text)
    override val stop: String get() = t(R.string.rule_act_stop)
    override fun abrpStart(id: String) =
        t(R.string.abrp_rule_start_fmt, com.mg4.control.automation.AbrpStore.account(ctx, id)?.name ?: t(R.string.abrp_account_missing))
    override val abrpStop: String get() = t(R.string.abrp_rule_stop)

    // ── Étape 3 ──
    private val regles by lazy { CustomRuleStore.all(ctx).associate { it.id to it.name } }
    private val lieux by lazy { RulePlaces.all(ctx).associate { it.id to it.name } }

    private fun appli(paquet: String): String = runCatching {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(paquet, 0)).toString()
    }.getOrDefault(paquet)

    /** « 1 déc. » : jour et mois abrégé, dans la langue de l'appli. */
    fun monthDay(md: Int): String {
        val mois = DateFormatSymbols.getInstance(ctx.resources.configuration.locales[0]).shortMonths
        return "${md % 100} ${mois.getOrNull(md / 100 - 1) ?: "?"}"
    }

    fun placeName(id: String): String = lieux[id] ?: id

    override fun every(minutes: Int) = t(R.string.rule_every_fmt, minutes)
    override fun changes(signal: String) = t(R.string.rule_changes_fmt, signal)
    override val manual: String get() = t(R.string.rule_manual)
    override fun sun(e: SunEvent, offset: Int): String {
        val base = t(if (e == SunEvent.SUNRISE) R.string.rule_sunrise else R.string.rule_sunset)
        return if (offset == 0) base else base + " " + (if (offset > 0) "+" else "−") + t(R.string.rule_minutes_fmt, kotlin.math.abs(offset))
    }
    override fun random(percent: Int) = t(R.string.rule_random_fmt, percent)
    override fun season(from: Int, to: Int) = t(R.string.rule_season_fmt, monthDay(from), monthDay(to))
    override fun variable(name: String, test: String) = "$name $test"
    override fun place(id: String, inside: Boolean) = t(if (inside) R.string.rule_in_place_fmt else R.string.rule_out_place_fmt, placeName(id))
    override fun waitUntil(condition: String, seconds: Int) = t(R.string.rule_wait_until_fmt, condition, seconds)
    override fun confirm(text: String) = t(R.string.rule_confirm_fmt, text)
    override fun playSound(name: String) = t(R.string.rule_play_sound_fmt, name)
    override fun openApp(pkg: String) = t(R.string.rule_open_app_fmt, appli(pkg))
    override fun customShortcut(id: String) = t(R.string.rule_custom_shortcut_fmt, CustomShortcutSettings.get(ctx, id)?.name ?: id)
    override fun ruleEnable(id: String, on: Boolean) = t(if (on) R.string.rule_enable_fmt else R.string.rule_disable_fmt, regles[id] ?: id)
    override fun runRule(id: String) = t(R.string.rule_run_fmt, regles[id] ?: id)
    override fun setVariable(name: String, value: String) = "$name = $value"
    override fun saveValue(signal: String, variable: String) = t(R.string.rule_save_value_fmt, signal, variable)
    override fun setFromVariable(key: String, variable: String) =
        t(R.string.rule_set_from_var_fmt, keyRes(key)?.let { t(it) } ?: key, variable)
    override val beep: String get() = t(R.string.rule_sound_beep)
    override fun variableAdd(name: String, delta: String) = t(R.string.rule_var_add_fmt, name, delta)
    override fun ruleStop(id: String) = t(R.string.rule_stop_rule_fmt, regles[id] ?: id)
    override fun media(play: Boolean) = t(if (play) R.string.rule_act_media_play else R.string.rule_act_media_pause)
    // Actions Android (2026-11-09).
    override fun androidKey(home: Boolean) = t(if (home) R.string.rule_android_home else R.string.rule_android_back)
    override fun closeApp(pkg: String) = t(R.string.rule_close_app_fmt, appli(pkg))
    override fun openSettings(page: String) = t(R.string.rule_open_settings_fmt, settingsPage(page))
    /** Nom d'une page des paramètres Android ([com.mg4.control.model.AndroidActions.SETTINGS_PAGES]). */
    fun settingsPage(page: String): String = t(when (page) {
        "wifi" -> R.string.rule_settings_page_wifi
        "bluetooth" -> R.string.rule_settings_page_bluetooth
        "hotspot" -> R.string.rule_settings_page_hotspot
        "sound" -> R.string.rule_settings_page_sound
        "display" -> R.string.rule_settings_page_display
        "apps" -> R.string.rule_settings_page_apps
        "accessibility" -> R.string.rule_settings_page_accessibility
        "date" -> R.string.rule_settings_page_date
        "language" -> R.string.rule_settings_page_language
        "storage" -> R.string.rule_settings_page_storage
        else -> R.string.rule_unknown
    })
    override fun speak(text: String) = t(R.string.rule_speak_fmt, text)
    override fun navigate(dest: String) = t(R.string.rule_navigate_fmt, placeName(dest))
    override val unknown: String get() = t(R.string.rule_unknown)
    override val on: String get() = t(R.string.rule_on)
    override val off: String get() = t(R.string.rule_off)

    companion object {
        fun signalRes(s: RuleSignal): Int = when (s) {
            RuleSignal.READY -> R.string.rule_sig_ready
            RuleSignal.GEAR -> R.string.rule_sig_gear
            RuleSignal.SPEED -> R.string.rule_sig_speed
            RuleSignal.SOC -> R.string.rule_sig_soc
            RuleSignal.RANGE -> R.string.rule_sig_range
            RuleSignal.CHARGING -> R.string.rule_sig_charging
            RuleSignal.OUTSIDE_TEMP -> R.string.rule_sig_outside_temp
            RuleSignal.HVAC_ON -> R.string.rule_sig_hvac
            RuleSignal.BT_DEVICE -> R.string.rule_sig_bt
            RuleSignal.PROFILE -> R.string.rule_sig_profile
            RuleSignal.DRIVE_MODE -> R.string.rule_sig_drive_mode
            RuleSignal.REGEN -> R.string.rule_key_regen
            RuleSignal.ONE_PEDAL -> R.string.rule_sig_one_pedal
            RuleSignal.ENERGY_SAVING -> R.string.rule_sig_energy_saving
            RuleSignal.AEB -> R.string.rule_sig_aeb
            RuleSignal.TSR -> R.string.rule_sig_tsr
            RuleSignal.ESC -> R.string.rule_sig_esc
            RuleSignal.DROWSINESS -> R.string.rule_sig_drowsiness
            RuleSignal.REAR_COLLISION -> R.string.rule_sig_rear_collision
            RuleSignal.LANE_SOUND -> R.string.shortcuts_action_sound
            RuleSignal.LANE_VIBRATION -> R.string.shortcuts_action_lane_vibration
            RuleSignal.OVERSPEED_ALARM -> R.string.rule_sig_overspeed
            RuleSignal.AC_ON -> R.string.rule_key_ac
            RuleSignal.HVAC_AUTO -> R.string.rule_key_hvac_auto
            RuleSignal.HVAC_ECO -> R.string.rule_sig_hvac_eco
            RuleSignal.HVAC_TEMP -> R.string.rule_key_hvac_temp
            RuleSignal.FAN -> R.string.rule_key_hvac_fan
            RuleSignal.RECIRC -> R.string.rule_key_recirc
            RuleSignal.DEFROST_FRONT -> R.string.rule_key_defrost_front
            RuleSignal.DEFROST_REAR -> R.string.rule_key_defrost_rear
            RuleSignal.SEAT_HEAT_LEFT -> R.string.rule_key_seat_left
            RuleSignal.SEAT_HEAT_RIGHT -> R.string.rule_key_seat_right
            RuleSignal.STEERING_HEAT -> R.string.rule_key_steering
            RuleSignal.BATTERY_HEAT -> R.string.rule_key_battery_heat
            RuleSignal.FRONT_DOOR -> R.string.rule_sig_front_door
            RuleSignal.TURN_SIGNAL -> R.string.rule_sig_turn_signal
            RuleSignal.LOCKED -> R.string.rule_sig_locked
            RuleSignal.KEY_AWAY -> R.string.rule_sig_key_away
            RuleSignal.BRIGHTNESS -> R.string.rule_sig_brightness
            RuleSignal.VOLUME -> R.string.rule_sig_volume
            RuleSignal.NIGHT -> R.string.rule_sig_night
            RuleSignal.DRIVE_MINUTES -> R.string.rule_sig_drive_minutes
            RuleSignal.DATA_TODAY_MB -> R.string.rule_sig_data_today
            RuleSignal.DATA_MONTH_MB -> R.string.rule_sig_data_month
            RuleSignal.CHARGE_LIMIT -> R.string.rule_sig_charge_limit
            RuleSignal.CHARGE_CURRENT -> R.string.charge_popup_current
            RuleSignal.PLUGGED -> R.string.rule_sig_plugged
            RuleSignal.CHARGE_DC -> R.string.rule_sig_charge_dc
            RuleSignal.FIRMWARE -> R.string.rule_sig_firmware
            RuleSignal.PROJECTION, RuleSignal.PROJECTION_PHONE -> R.string.rule_sig_projection
            RuleSignal.WIFI_ON -> R.string.rule_sig_wifi_on
            RuleSignal.WIFI_SSID -> R.string.rule_sig_wifi_ssid
            RuleSignal.BT_ON -> R.string.rule_sig_bt_on
            RuleSignal.HOTSPOT_ON -> R.string.rule_sig_hotspot
            RuleSignal.MEDIA_PLAYING -> R.string.rule_sig_media_playing
            RuleSignal.IN_CALL -> R.string.rule_sig_in_call
            RuleSignal.SUN_UP -> R.string.rule_sig_sun_up
            RuleSignal.ALTITUDE -> R.string.rule_sig_altitude
            RuleSignal.ODOMETER -> R.string.rule_sig_odometer
            RuleSignal.BATTERY_POWER -> R.string.rule_sig_battery_power
            RuleSignal.TYRE_PRESSURE_MIN -> R.string.rule_sig_tyre_min
            RuleSignal.TYRE_PRESSURE_FL -> R.string.rule_sig_tyre_fl
            RuleSignal.TYRE_PRESSURE_FR -> R.string.rule_sig_tyre_fr
            RuleSignal.TYRE_PRESSURE_RL -> R.string.rule_sig_tyre_rl
            RuleSignal.TYRE_PRESSURE_RR -> R.string.rule_sig_tyre_rr
            RuleSignal.TYRE_TEMP_MAX -> R.string.rule_sig_tyre_temp_max
            RuleSignal.TYRE_ALERT -> R.string.rule_sig_tyre_alert
            RuleSignal.TYRE_TEMP_FL -> R.string.rule_sig_tyre_temp_fl
            RuleSignal.TYRE_TEMP_FR -> R.string.rule_sig_tyre_temp_fr
            RuleSignal.TYRE_TEMP_RL -> R.string.rule_sig_tyre_temp_rl
            RuleSignal.TYRE_TEMP_RR -> R.string.rule_sig_tyre_temp_rr
        }

        fun eventRes(e: RuleEvent): Int = when (e) {
            RuleEvent.APP_START -> R.string.rule_event_app_start
            RuleEvent.FRONT_DOOR_OPEN -> R.string.rule_event_door
            RuleEvent.FRONT_DOOR_CLOSE -> R.string.rule_event_door_close
        }

        fun keyRes(key: String): Int? = when (key) {
            ExternalApi.SET_DRIVE_MODE -> R.string.rule_sig_drive_mode
            ExternalApi.SET_REGEN -> R.string.rule_key_regen
            ExternalApi.SET_SEAT_HEAT_LEFT -> R.string.rule_key_seat_left
            ExternalApi.SET_SEAT_HEAT_RIGHT -> R.string.rule_key_seat_right
            ExternalApi.SET_STEERING_HEAT -> R.string.rule_key_steering
            ExternalApi.SET_PROFILE -> R.string.rule_sig_profile
            ExternalApi.SET_HVAC_POWER -> R.string.rule_key_hvac
            ExternalApi.SET_HVAC_AC -> R.string.rule_key_ac
            ExternalApi.SET_HVAC_AUTO -> R.string.rule_key_hvac_auto
            ExternalApi.SET_HVAC_TEMP -> R.string.rule_key_hvac_temp
            ExternalApi.SET_HVAC_FAN -> R.string.rule_key_hvac_fan
            ExternalApi.SET_HVAC_RECIRC -> R.string.rule_key_recirc
            ExternalApi.SET_DEFROST_FRONT -> R.string.rule_key_defrost_front
            ExternalApi.SET_DEFROST_REAR -> R.string.rule_key_defrost_rear
            RuleKeys.BRIGHTNESS -> R.string.rule_sig_brightness
            RuleKeys.SCREEN -> R.string.rule_key_screen
            RuleKeys.VOLUME -> R.string.rule_sig_volume
            RuleKeys.VOLUME_STEP -> R.string.rule_key_volume_step
            RuleKeys.ONE_PEDAL -> R.string.rule_sig_one_pedal
            RuleKeys.ENERGY_SAVING -> R.string.rule_sig_energy_saving
            RuleKeys.AEB -> R.string.rule_sig_aeb
            RuleKeys.TSR -> R.string.rule_sig_tsr
            RuleKeys.ESC -> R.string.rule_sig_esc
            RuleKeys.DROWSINESS -> R.string.rule_sig_drowsiness
            RuleKeys.REAR_COLLISION -> R.string.rule_sig_rear_collision
            RuleKeys.LANE_SOUND -> R.string.shortcuts_action_sound
            RuleKeys.LANE_VIBRATION -> R.string.shortcuts_action_lane_vibration
            RuleKeys.OVERSPEED_ALARM -> R.string.rule_sig_overspeed
            RuleKeys.SPEED_LIMIT_TONE -> R.string.rule_key_speed_limit_tone
            RuleKeys.HVAC_ECO -> R.string.rule_sig_hvac_eco
            RuleKeys.AIR_FLOW -> R.string.rule_key_air_flow
            RuleKeys.AUTO_VOLUME -> R.string.rule_key_auto_volume
            RuleKeys.AUTO_HIGH_BEAM -> R.string.rule_key_auto_high_beam
            RuleKeys.BATTERY_HEAT -> R.string.rule_key_battery_heat
            RuleKeys.CHARGE_LIMIT -> R.string.rule_sig_charge_limit
            RuleKeys.CHARGE_CURRENT -> R.string.charge_popup_current
            RuleKeys.CHARGE_CONTROL -> R.string.rule_key_charge_control
            RuleKeys.CHARGE_PORT_LOCK -> R.string.rule_key_charge_port_lock
            RuleKeys.WIFI -> R.string.rule_sig_wifi_on
            RuleKeys.BLUETOOTH -> R.string.rule_sig_bt_on
            RuleKeys.HOTSPOT -> R.string.rule_sig_hotspot
            else -> null
        }

        /** « Éteindre l'écran » / « Allumer l'écran » se lisent seuls. */
        fun screenRes(v: String): Int? = when (v) {
            "0", "false" -> R.string.rule_screen_off
            "1", "true" -> R.string.rule_screen_on
            else -> null
        }

        fun recircRes(v: String): Int? = when (v.uppercase()) {
            "INNER", "0" -> R.string.rule_recirc_inner
            "OUTSIDE", "1" -> R.string.rule_recirc_outside
            "AUTO", "2" -> R.string.rule_recirc_auto
            else -> null
        }
    }
}
