![image info](branding/mg4control-banner-blue.png)

[![Security](https://github.com/SliDeeN/MG4Control/actions/workflows/security.yml/badge.svg)](https://github.com/SliDeeN/MG4Control/actions/workflows/security.yml)
[![Release](https://github.com/SliDeeN/MG4Control/actions/workflows/release.yml/badge.svg)](https://github.com/SliDeeN/MG4Control/actions/workflows/release.yml)
[![Demo](https://img.shields.io/badge/Demo-Essayer%20%C2%B7%20Try%20it-1f6feb?logo=github)](https://slideen.github.io/MG4Control/)
[![Downloads](https://img.shields.io/github/downloads/SliDeeN/MG4Control/total?label=Downloads&logo=github)](https://github.com/SliDeeN/MG4Control/releases)
[![Stars](https://img.shields.io/github/stars/SliDeeN/MG4Control?label=Stars&logo=github)](https://github.com/SliDeeN/MG4Control/stargazers)

> Application Android Automotive pour le contrôle avancé des paramètres de conduite du MG4 électrique.
> Android Automotive app for advanced driving settings control on the MG4 electric vehicle.

> Vous appréciez MG4Control et souhaitez soutenir son développement ?  
You enjoy MG4Control and want to support its development ?  
[![PayPal](https://img.shields.io/badge/Donate-PayPal-blue?logo=paypal)](https://www.paypal.com/paypalme/pfauquembergue)
[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-ffdd00?logo=buy-me-a-coffee&logoColor=black)](https://buymeacoffee.com/slideen)
---

<details>
<summary><strong>🇬🇧 English version</strong></summary>

## Table of Contents
1. [Overview](#overview)
2. [Features](#features)
3. [Compatibility](#compatibility)
4. [Architecture](#architecture)
5. [Project Structure](#project-structure)
6. [Hardware Layers](#hardware-layers)
7. [Profile System](#profile-system)
8. [User Interface](#user-interface)
9. [External API](#external-api-keymapper-tasker)
10. [Build & Installation](#build--installation)
11. [Required Permissions](#required-permissions)
12. [Licence](#licence-1)

---

## Overview

**MG4Control** is a system-level application designed for Android Automotive OS, intended to run on the head unit of MG4 electric vehicles equipped with the **SAIC MT2712** SoC. It provides direct, unified access to driving settings that are unavailable — or poorly accessible — through the stock manufacturer interface.

The app communicates with the vehicle through the proprietary SAIC SDK, accessing Android Automotive services (`CarPropertyManager`, `CarHvacManager`) as well as low-level services exposed by the vehicle's firmware.

> **Important:** This application requires system privileges (`sharedUserId="android.uid.system"`) and must be signed with the ROM's platform key. It cannot run on a standard unlocked device.

> ⚠️ **Warning**
>
> **MG4Control is an independent community project. It is in no way affiliated with, endorsed by, or supported by MG Motor, SAIC Motor, or any of their subsidiaries.**
> Use this application entirely at your own risk. Incorrect settings may affect vehicle behaviour. Proceed with caution.

---

## Features

### Driving Settings
- **Drive mode**: ECO / NORMAL / SPORT / SNOW / CUSTOM
- **Regenerative braking**: Off / Low / Medium / High / Adaptive / One Pedal

#### Custom drive mode
Three settings the vehicle only exposes in that mode: **power** (Eco / Normal / Sport),
**steering** and **pedal force** (Comfort / Normal / Sport). Available on all six firmwares
through three distinct routes — `VehiclePropertyManager` signals on SWI133,
`VehicleSettingManager` methods on SWI68/165, and `CarVehicleSettingClient` methods on A9.

Present in two places, with a different reveal rule:

| Screen | The card appears when |
|---|---|
| Dashboard, Driving tab | the **car** is in Custom mode, including when it was set from the stock screen |
| Profile editor, Driving tab | the **profile** being edited has Custom as its mode |

On the Dashboard, a row whose state the vehicle does not report disappears: the command exists on
every firmware, but nothing guarantees the trim carries the hardware.

> ⚠️ **Warning**
>
> The three settings do not share one scale, and the pedal is a trap: **Normal is 0 there**, not
> the middle value. Power is 1/2/3 on SWI133/68/165 but 2/3/4 on A9, where the car reuses the
> drive-mode scale. The app therefore never handles those numbers — it passes a 0/1/2 index and
> the conversion lives in `MG4Hardware`.

In a profile they are only written when its drive mode is Custom, and a profile saved before this
feature writes nothing until it has been reopened and saved.

#### Intelligent battery heating
The stock option hidden in the battery widget ("Energy consumption" tab) heats the battery while
driving: fast charging gets better but range drops, and once switched on it never switches itself
off. MG4Control puts it ON/OFF on the Dashboard (Driving tab, with the time left before the
automatic switch-off), as a shortcut, and offers to switch it off automatically (see Automation).
One vehicle property, `DRVNG_PTC_HEAT`, on all six firmwares: through the `VehiclePropertyManager`
on SWI133, like SystemUI, directly elsewhere.

> ℹ️ **Note**
>
> The state reads the same way on all six firmwares: 0 = on, 1 = off (1 is written to switch it
> on, 2 to switch it off). On A9, the property is read and written in area 0, as the stock app
> does: before 2.6.10, MG4Control read the state upside down there and the command had no effect
> (#186). As on the stock screen, the option can also be changed while driving. The Diagnostic
> probe (`MG4_BATHEAT`) logs the raw value.
### Safety
- **ESC**: ON / OFF
- **Drowsiness warning**: ON / OFF, with Low / Standard / High sensitivity
- **Rear collision warning** (2.7.3, #334, `RearCollision`, `RearCollisionEquipment`): ON / OFF, on cars
  that declare it. Also in profiles (*Unchanged* by default, `null` in older ones), as a shortcut, a
  Quick settings tile, an automation condition and action, and as information in bubbles, bars and the
  driver display. One vehicle property on every firmware, `AAD_RCW_SEL` (`0x2140a178`), which does not
  read as it is written: read 0 = on, 1 = off; written 2 = on, 1 = off. Equipment follows each stock
  screen's rule on the byte `0x21704222`: 6 on SWI68 / SWI165, 14 on A9, anything but 2 on SWI133; the
  last byte read is kept. When rear driving assistance as a whole is off in the car, the setting is
  greyed out and nothing is written. Log and Diagnostic: `MG4_RCW` (equipment, values before and 1 s
  after each change). Checked in a car on SWI133
- **Forward collision warning (AEB)**: ON / OFF, Alert only or Alert + Braking, sensitivity
- **Lane keeping assist (ELK)**: Alert / Assist / Emergency keeping (not on SWI132), sensitivity
- **Lane departure sound and vibration** (2.7.3, #345, `LaneWarnings`): two switches in the ELK card,
  shown when the car offers them, by the stock pages' own rule: assist on and, on SWI133, Alert mode only.
  They hide when the value is unavailable or unreadable, and are read again 500 ms after a mode change,
  since the car may reset them. `getLaneKeepingWarningSound` / `getLaneKeepingVibration` on SWI133,
  SWI68 and SWI165 (2 = on, 1 = off, 0 = unavailable; binder 0x57 to 0x5a as a fallback on SWI133),
  `getLasWarningSound` / `getLasWarningVibration` on A9 (1 = on, 0 = off). In profiles: ON, OFF or
  *Unchanged* (default); a profile saved before 2.7.3 sends what it used to. Written 300 ms after the mode.
  Also as shortcuts, Quick settings tiles, automation conditions and actions, and information in
  bubbles, bars and the driver display. When not offered, their state is unknown and nothing is written;
  shortcuts and tiles say why. On SWI68 / SWI165, turning TSR back on no longer forces the sound on.
  Checked in a car on SWI133

> ⚠️ **Warning**
>
> Turning the ESC off also turns the forward collision system off — the vehicle enforces that.
> Both return to ON at every start-up. Inside a profile, ESC and drowsiness are written **only if
> that profile configures them**: a profile created before these settings existed leaves them alone.

### Comfort
- **Heated steering wheel**: On / Off
- **Heated seats (left & right)**: Off / Level 1 / 2 / 3, or Off / On on cars whose seats have no levels
- **Shown according to the car**, not to its firmware: the app reads the equipment the car declares and
  follows the rules of the stock climate screen, at each service start and each time the screen opens.
  An unreadable value keeps the last known state. The diagnostic report has a `MG4_HEAT` line with the
  bytes read and the outcome

  | Firmware | Seats | Steering wheel |
  |---|---|---|
  | SWI69, SWI131, SWI132 | `0x21704202`: 2, 255 or unreadable = none, 4 = three levels, other = Off / On | `0x21704211` = 0 (unreadable = none) |
  | SWI173 | same | never |
  | SWI133, SWI68, SWI165 | hidden if `0x21704202` = 2 | hidden if `0x21704246` = 1 |

  Seen in a car on SWI133 and SWI69; the other firmwares follow the decoded screens
- **Climate control**: temperature setpoint, fan speed, power, A/C, AUTO, recirculation
  (inner / outside / auto), front and rear defrost
- **Climate ECO mode**: On / Off — on the Dashboard, in profiles (On / Off / Unchanged) and in the
  HVAC pop-up, next to A/C
- **Airflow in AUTO** (#178): Low / Medium / High, the setting of the stock climate app — on the
  Dashboard, in profiles (applied just before AUTO starts), as an "Airflow in AUTO: cycle" shortcut
  and in the HVAC pop-up. If the car doesn't report this setting, a message says so
- **What AUTO controls** (#160, *Settings → Advanced*): in AUTO, the car sets the fan, the air
  direction and the recirculation. Untick the recirculation to keep yours: MG4Control puts it back
  right after AUTO starts. The air direction always stays with the car (#314): choosing face, feet
  or front windscreen, like choosing a fan level, takes the climate out of AUTO, as on the stock
  screen (seen on SWI131 and SWI133) — the rear defrost and the recirculation do not. When you leave
  AUTO from MG4Control, the previous air direction and recirculation come back, unless they were
  changed in the meantime
- **Keep the A/C off** (#208, *Settings → Advanced*, off by default): the car turns the A/C back
  on whenever the setpoint changes, even after you switched it off by hand. The option switches it
  off again straight away, whether the setpoint came from MG4Control or, on trial, from the stock
  screen — never in AUTO, with front defrost or with the climate off. Profiles re-read the A/C at the
  end and switch it off again if it came back
- **Automatic high beam**: On / Off
- **Screen brightness**: 0 to 100 % on SWI133, SWI68 and SWI165 — 0 is also the stock screen's
  minimum, and the screen stays lit —, 5 to 100 % on the A9 firmwares

### ADAS (Advanced Driver Assistance)
- **SWI133**: Off / Speed Limiter / Auto / ACC / ICA + overspeed alert / speed limit change alert
- **SWI68**: Disable / ACC / TJA + audible warning On / Off
- **SWI69 / SWI131**: Forward Collision Warning (AEB) — On / Off + mode Alert only / Alert + Emergency Braking
- **SWI165**: Disable / ACC / TJA + Forward Collision Warning (AEB) On/Off + Alert / Alert+Braking mode + audible warning

### Physical Button Shortcuts

Everything is set in the Shortcuts tab, **Hardware buttons** sub-tab: one card per key, with its
**Short**, **Long** and **Double** presses. Two paths live side by side, without you having to pick
one:

- **Left and right ★ buttons**, short or long press, set for all profiles — they rely on the
  broadcast the vehicle emits: if the stock launcher already uses that button, the launcher wins.
- **Advanced capture** — any physical key, on the steering wheel **as well as on the panel below
  the screen**, and the ★ buttons as soon as they get a double press or a per-profile setting. It
  goes through an **accessibility service** the user enables themselves in Android: MG4Control then
  sees the key **before** the launcher and can consume it.

A banner at the top of the page says whether advanced capture is on, off, or whether the service
still has to be enabled. **Add a button** waits for a key press in the car (the left joystick stays
reserved for driver assistance). A card's ⋮ menu **renames** the key — a name is suggested from its
Android code (Home, Back, Volume +…) —, restores its original name or removes an added key. The
**Enable** switch, at the end of the row of pills, only affects the steering-wheel keys.

A long press fires **as soon as the 500 ms threshold is reached**, without waiting for the release:
the action always happens at the same moment, while the key is still held. A double press has a
cost worth knowing — on a key carrying one, the short press can no longer fire on release, it waits
another 300 ms to make sure no second press follows. Keys without a double press pay nothing.

> ⚠️ **Warning**
>
> A key registered as an advanced shortcut is claimed **as a whole**. Intercepting a long press
> means consuming the press as it starts, when it is still unknown whether it will be short, long
> or double. Press types left unassigned therefore do *not* fall back to the launcher: they simply
> do nothing.

Available actions — those depending on the firmware do not show up on the others:

| Category | Actions |
|---|---|
| Driving | One Pedal · Custom Regeneration Cycle · Drive mode cycle · Energy saving · Battery heating ON/OFF |
| Safety | ESC · Drowsiness · Drowsiness: sensitivity · Rear collision · Forward collision · ADAS · Traffic signs (TSR) · Overspeed alert · Speed limit change alert · Lane departure sound · Lane departure vibration |
| Comfort | Left seat heating · Right seat heating · Heated steering · Climate ON/OFF · Climate: A/C ON/OFF · Climate: temperature ± · Climate: fan ± · Front defrost · Rear defrost · Recirculation · Airflow in AUTO (cycle) · Automatic high beam ON/OFF · Brightness ± · Turn central screen off / on · HVAC pop-up |
| Windows | Open all windows · Close all windows · Open all windows by pulse · Close all windows by pulse |
| Media | Play / Pause · Next track · Previous track · Volume + · Volume - · Audio source cycle |
| App and vehicle | Apply a profile · Profile picker · Profile cycle · Charging pop-up · Tyre pressure pop-up · Car keeper · Android Auto / CarPlay · Open MG4Control · Launch an app · Custom shortcut · Run an automation · Quick settings pop-up · Next / Previous module (driver display; floating buttons and automations only) · Track mode (circuit) · Android settings · Power the car off |

Comfort and safety actions **re-read the state from the vehicle on every press** instead of
remembering their own: the user also acts from the stock screen, so a remembered state would drift
immediately. An unreadable state means doing nothing — nothing is ever written blind.

The **One Pedal**, **Energy saving**, **Traffic signs (TSR)**, **Overspeed alert**, **Speed limit
change alert**, **Lane departure sound** and **Lane departure vibration** toggles also re-read the real state: a One Pedal
switched on by the start-up profile is switched off on the very first press. Where that state cannot
be read reliably, they fall back on their last command and alternate as before; only the forward
collision A/B cycle still follows a remembered state.

**Turn central screen off / on** (2.7.3, `ScreenOff`) sends the command of the stock button, hidden in the
car's swipe-down menu: broadcasts `com.saicmotor.screen.off` / `com.saicmotor.screen.on` on SWI133, SWI68
and SWI165, `Settings.System` `screen_off_state` (1 / 0) on A9. The car announces the state with
`com.saic.conn.display.report`. A touch also turns the screen back on; a press within 1.5 s of a wake-up is
ignored, because some keys wake the screen by themselves, and so is a press during a call on A9. Also a
Quick settings tile (the pop-up closes with the screen) and an automation action, *Turn screen off* or
*Turn screen on*.

**Shortcuts that open an app toggle back**: when the app (Open MG4Control, Launch an app, a custom
shortcut of the app or app-shortcut kind, Track mode) is already on screen, the press brings back the
previous screen, otherwise the home screen — the app is not closed, music and guidance keep going.
Always on for keys, advanced shortcuts, bubbles and the external API; not for automations.

**★ buttons and advanced capture**: with the capture on, a ★ button is always handled by the capture,
even set for "All profiles" without a double press — the car never sees a ★ that carries a shortcut,
so one press no longer runs both the car's own ★ function and the shortcut. The classic ★ settings are
copied to the capture once per activation, and the "All profiles" setting is mirrored back, so turning
the capture off keeps the same settings. Key code 18 is treated as the right ★ (286).

**Right joystick and advanced capture**: a shortcut set on the right joystick only runs while the
joystick controls the media (`ClusterJoystick.leftToCar`, focus read by `SwcFocus`). On the driver
display, the four directions are left to the car; on the climate, all five keys are — short, double
and long press alike. The centre click on the driver display goes to the module when it has an action,
otherwise to the shortcut. If the focus cannot be read, the shortcut keeps the key. MG4Control's own
joystick pop-ups come first.

**Volume + and Volume -** change the sound being played, like the car's own volume key
(`VolumeTarget`): navigation, voice assistant, call or ringtone, otherwise the media. The car names that
sound itself — `getCurrentAudioUsage()` on the old SDK, `getCurrentAudioType()` on the A9 firmwares,
where navigation and voices share one volume (type 2). If that sound's volume cannot be read, the media is
adjusted; a refused write does not fall back to the media. The automation actions *Volume* and
*Volume + / −* still target the media.

**Volume display** (#315, *Settings → Interface*): the car's volume bar does not show when an MG4Control
shortcut or automation sets the volume. *MG4Control* shows a small pill instead, at the top centre of
the screen, with the level of the sound that was changed; *None* (default) shows nothing. **Display
time** from 1 to 10 s in half-second steps, 3 s by default, counted from the last step. The pill takes no
touch (`VolumeOverlay`). The original volume controls keep the car's bar; the volume drop when leaving
the car and the automation sounds show no pill.

Tapping a press opens the choice of its action: compact tiles, an icon next to each name, with a
search field; *No action* is a button next to *Cancel*. The app, profile or automation it targets is
then picked from a grid of tiles. The floating buttons use the same tiles, without *No action*.

#### Profile-scoped shortcuts
An advanced shortcut carries a key, a press type, an action — and a **profile**, "All profiles" by
default. The same key and press type can therefore carry several shortcuts, one per profile: under
*Sport* the button does one thing, under *Winter* another.

Resolution on press happens in two steps, in this order:
1. a shortcut reserved for the **active profile**;
2. otherwise the one marked **All profiles**;
3. otherwise nothing.

Case 3 is worth knowing: the key is still **consumed**, like any press type left unassigned on a
claimed key — it does not fall back to the launcher.

The **active profile** is the last one applied, whatever the source: startup, ignition, Bluetooth,
temperature automation or a manual choice. It is stored, so it survives a service restart.

> ℹ️ **Note**
>
> It is the last profile **applied**, not the actual state of the vehicle: a setting changed by
> hand from the Dashboard does not invalidate it. The alternative — comparing the vehicle state
> against every profile — would cost a dozen vehicle reads on every key press, for an ambiguous
> result as soon as two profiles look alike.

At the top of the page, **"Settings for:"** picks the profile whose keys you are setting
(advanced capture on); a press with nothing of its own for that profile shows "Like all: …", the
action set for all profiles.

The action settings — **One Pedal return**, **ADAS cycle notches**, **regeneration cycle**,
**mode cycle**, **profile cycle**, **source cycle**, **Quick settings** — each get their own pill,
which appears as soon as the action is assigned to a key or a floating button.

**One Pedal** (#226): the first press turns One Pedal on, the second turns it off. By default
("As before"), MG4Control only turns One Pedal off and the car brings back the regeneration level
it had before by itself; the *1 Pedal* pill lets you pick a fixed level instead — Low, Medium,
High or Adaptive. A level chosen in an earlier version goes back to "As before", and Off is no
longer offered. One Pedal's state is read from the regeneration level **or** from the One Pedal
setting itself, for the shortcut, the bubbles and the automations.

The regeneration cycle is composed on its page: tapping a mode appends it **at the end of the
cycle**, tapping it again removes it, and the order of your taps is the order of the cycle. The five
modes on offer are Low, Medium, High, Adaptive and One Pedal. You can clear everything and start
over; nothing is stored until *Save*, which stays greyed out below two modes — under that, the
shortcut would have nothing left to walk through after the first press. The setting is **global** —
the same sequence for every button triggering the action — and with no setting at all, the original
behaviour stands unchanged (Low → Medium → High → Adaptive). From a level outside the cycle, the press
goes to its first step — except from One Pedal (#310), where it goes to the strongest level of the
cycle (High, otherwise Medium, otherwise Low) to avoid a big jump in braking. A cycle that includes
One Pedal keeps your order.

#### HVAC pop-up
The **HVAC pop-up** action opens the climate controls on top of the current screen — including
when Android Auto or CarPlay fills the screen and hides the stock climate bar. The steering
wheel's right joystick moves no focus there: up/down set the temperature, left/right the fan
speed, the centre click toggles AUTO mode (adjusting the fan speed leaves it). At fan level 1,
pressing left turns the climate off ("OFF"); while it is off, left does nothing, and right **turns
it back on as it was before** — at the same level or in AUTO, like changing the temperature does:
the app sends the power-on command instead of writing a level. The "Climate: fan +" shortcut
follows the same rule. A hint in the header
recalls these gestures, or warns that the joystick is inactive until the accessibility service is
enabled — the window then still works by touch. Chosen by touch: A/C, recirculation, air direction
and, on cars that have them, the heated steering wheel and each seat's
level, one colour per level (green, orange, red). The window closes on a second press of the
shortcut, with its cross, or by itself after the pop-up delay.

The **AUTO** button: a tap turns it on or off; held for 1 s, by touch or with the centre click, it
steps the **airflow in AUTO** one notch — Low → Medium → High → Low — without turning AUTO on or
off. Three notches under "AUTO" always show that airflow, even with AUTO off. An **ECO** tile sits
next to A/C.

**During Android Auto / CarPlay**, the car blocks its climate panel: with the *Climate area during
Android Auto / CarPlay* option (*Settings → Interface*, off by default, suspended in Garage mode),
tapping the climate area of the top bar opens this pop-up instead.

#### Quick settings pop-up
The **Quick settings pop-up** action (#197) opens, on top of the screen, a grid of tiles chosen on
the *Quick settings* page — 8 at most, ordered with the handle: lane departure, its
sensitivity, sound and vibration, cruise / limiter (ACC, TJA or ICA and the limiter, mutually exclusive on the car, make
a single tile), forward collision, rear collision, traffic signs, overspeed alert, automatic high beam,
regeneration (One Pedal included), drive mode, energy saving, battery heating, A/C,
recirculation, defrosters, seats, heated steering wheel, brightness, central screen. By default: lane departure,
cruise / limiter, regeneration, battery heating and drive mode. A two-value tile toggles with
one tap (⇄ mark, teal; a Yes / No tile that is on takes the accent colour); the others open their
values in a **bubble attached to the tile** (above, or below when there is no room), and chips on
the *Quick settings* page choose which values it offers (at least two, all by default). The choice
goes to the car straight away, then is read back. The right joystick moves between the tiles and
the close button, and works the bubble (left / right, centre click to apply, up / down to close
it); a long press on the key that opened it closes it. A setting the car only
accepts when stopped is greyed out while driving. The pop-up closes with its cross, with a second
press on the shortcut, or by itself after the pop-up delay, restarted on every touch.

#### Profile cycle
The **Profile cycle** action steps through the profiles, in an order composed on its page (at
least two profiles; without it, every profile in the order of their list). On each press the
shortcut targets the profile that follows the active one and shows its name; it applies it one
second later, then confirms it on screen. Two quick presses therefore skip a profile without
applying it. If the speed lock refuses the write, nothing changes.

#### Drive mode cycle
The **Drive mode cycle** action (#207) only walks through the modes chosen on the *Mode cycle*
page, in the order you tap them: Eco, Normal, Sport, Snow and Custom, on every firmware (at least
two; without a setting, Eco → Normal → Sport). From a mode outside the cycle, or an unreadable one,
the press goes to the first. The change is allowed while driving, as with the stock button, and
"Mode …" is shown.

#### Audio source cycle
The **Audio source cycle** action switches to the next source of a cycle composed on the
*Source cycle* page, as tiles: radio, Bluetooth, USB, online, CarPlay / Android Auto (at least
two sources; without it, radio then Bluetooth). On each press, *Source: …* shows and the car
switches to it one second later; two quick presses therefore skip a source. There is no "change
source" command: the app asks the target source to play, which brings it to the front, without
pausing anything. Availability is not checked: a source with nothing to play stays silent, and
the next press moves on, because the cycle starts again from the last source chosen, not from
the one playing.

- **SWI133, SWI68, SWI165**: through the SAIC media service, source by source.
- **SWI69, SWI131, SWI132**: Bluetooth goes through the SAIC Media app, like the original source
  key — that app switches the car's audio output to Bluetooth before starting playback. USB
  targets the player of the port the stick is plugged into (one player per port). "Online" is
  not offered: that source does not exist on these firmwares.
- **CarPlay / Android Auto**: through the original AllGo receiver; if it has no phone, the app
  tries wireless Android Auto through DiAuto-MG4.

#### Tyre pressure pop-up
The **Tyre pressure pop-up** action (also from a bubble or an automation) shows the four tyres
around the car seen from above (higher-contrast outline, #279): pressure, temperature and the car's
status for each, everything facing the car. No timer: it stays open until its cross, a tap beside it or a second press. The unit
(bar, PSI or kPa) is chosen in its header or in *Settings → Interface*; it is shared by the pop-up,
the bubbles, the driver display and the automations (by default, the cluster's unit). Each tyre
reads "Normal", "Alert (code n)" in orange, or "No value". The codes follow the logic of the car's
voice: code 6 is only an alert when it hits both tyres of an axle. The pressure comes from
`0x21401553`–`0x21401556` in kPa (252 = 2.5 bar on the cluster), the status from
`0x21401557`–`0x2140155a`, the temperature (°C) from `0x2140155b`–`0x2140155e`, read every 2 s.

#### Track mode
The **Track mode (circuit)** action (#202) opens the XPower *Track mode* hidden in the car's
maintenance app (`com.saic.saicmaintenance`, `com.saicmotor.hmi.trackmode.MainActivity`). It is
only offered where that screen exists: found on SWI133 and SWI68, absent from SWI173 and the A9
firmwares (SWI69, SWI131, SWI132). A second press goes back to the previous screen.

#### Android Auto / CarPlay and Android settings
- **Android Auto / CarPlay**: one press opens Android Auto or CarPlay depending on the connected
  phone — MG4Control asks the car's projection service —, a second press goes back to the previous
  screen. Without a phone, a message says so. If a phone is plugged in by cable but no projection
  starts, the shortcut restarts its detection ("Phone plugged in: trying to detect it again…") and opens Android Auto
  or CarPlay as soon as it is recognised.
- **Phone plugged in before start-up** (#251): an iPhone or Android phone plugged in before the
  head unit starts was seen by neither CarPlay nor Android Auto. Option in *Settings → Advanced*,
  "Android Auto · CarPlay" card (off by default, hidden without the car's AllGo projection
  service): 15 s after start-up, 10 s after the screen wakes from a real sleep, and as soon as the
  option is turned on with a phone plugged in, if no projection is open, MG4Control announces the
  cable-connected phone to the car again, as if it had just been plugged in; with no session 15 s
  later, it resets the USB port and tries once more. At start-up and wake-up, a phone not visible
  yet is looked for every 4 s for one minute, as AA Kick does. Wired CarPlay swaps the USB roles: an
  iPhone that leaves the USB list after the announcement has started CarPlay, so MG4Control waits
  for its session (up to 30 s) instead of resetting the port, and the shortcut opens CarPlay as soon
  as it arrives. An AllGo service that does not answer yet no longer stops anything. An Android
  phone is left to AA Kick when that app is installed (at start-up and wake-up). Nothing happens in
  Garage mode. Diagnostic lines: `MG4_PROJ`.
- **Android settings**: opens the Android settings screen, which the car's launcher does not offer —
  the Android or the Android Automotive one depending on the firmware; if neither opens, a message
  says so. Also a button in *Settings → Info*. Idea taken from **sensoyg**'s fork.

#### Car keeper: pre-conditioning, dog mode, camping, surveillance
The **Car keeper** shortcut (#130, #180) keeps the car **on and locked** while you are away. Its
window always starts on "Now" and is set by touch (the joystick keeps its usual functions); the
car must be in P, checked before anything else.

- **Pre-conditioning** — *Now*: the climate runs for 15 min, 30 min, 1 h or 2 h. *At a set time*, a
  choice offered in this mode only (the three others always start right away): first cycle, cycle length, number of cycles (5 at most) and pause between them; the climate stays
  off while waiting. Temperature and fan level are chosen in the window, the A/C always runs
  (cooling or heating).
- **Camping mode** (#194, *Now* only), to sleep in the car with the heating or the climate on, with
  no time limit. Picking its tile shows a warning every time. Its own settings replace the
  durations: delay before activation (10 s to 10 min), minimum battery (10–60 %), video recording
  (when the camera app can be controlled), night screen (dimmed, full or off) and the messages *Video surveillance
  on* and *eCall on*. It has a full climate panel: temperature, AUTO or manual fan, airflow in AUTO,
  air direction, A/C, ECO, rear defrost and recirculation; in AUTO, the
  face, feet and windscreen buttons are greyed out (#314), here and in the other modes. These settings
  are kept for the next night; choosing camping never is. The car must reach **READY at least once** (foot on the
  brake): outside READY, a "Switch to READY" screen waits, with no time limit and only *Cancel*.
  READY is then no longer watched: the delay runs, the doors **always** lock, and the car stays on,
  heating and climate included, as long as they stay locked. Unlocking stops camping and puts the
  climate back as it was; it also stops below the minimum battery or if the car moves. The video is
  restarted every 115 min, before the camera app's 120 min cap. *Temperature*, on the camping screen,
  changes the setpoint for the current night only, without leaving AUTO
- **Dog mode** (*Now* only): climate for 2 h, screen never dimmed, with a reassuring message for
  passers-by and the setpoint in very large type. A warning reminds you to check regularly that the mode is still running.
- **Surveillance mode**: a dashcam app is needed
  ([MG4-360-Camera-App](https://github.com/jamakr4/MG4-360-Camera-App) or
  [MG4_Dashcam](https://github.com/Tommasov/MG4_Dashcam)) — without one, *Start* is greyed out,
  unless *Surveillance without a camera* is turned on (off by default, after a warning that no
  video will be recorded: warning screen only). The
  car stays on and locked for up to 2 h, with the **climate off** (about 0.2 kW) unless *Advanced* turns it
  on; the screen shows, in a
  fixed red frame, "CAMERA SURVEILLANCE" in red, with a **REC** badge at the bottom left and the recorded
  time (grey and frozen while the car's own camera takes over).

**Recording by the camera app** (#180): with a camera app it can control, such as a recent
MG4-360-Camera-App, MG4Control starts continuous recording as soon as you press *Start*
(surveillance duration plus the countdown, 120 min at most) and stops it however surveillance ends.
The *Car keeper* page has a **Surveillance camera** card: the detected app (checked again each time
the tab is shown), the location (chosen by
the camera app, depending on its storage setting) and *Test USB drive*, with the free space and, for
MG4-360-Camera-App, an estimated recording time. **If several apps can be controlled**, one button per
app sets which one records: the choice applies to surveillance, camping recording and the USB drive
test. With no choice made, it is the first by package name; if the chosen app is uninstalled,
MG4Control falls back to that one and takes your choice up again once reinstalled.

In the window, a line says the app will record and the space on the drive; otherwise a warning shows
in the right-hand column: *Video recording* off under *Advanced*, an app MG4Control can't control, or a version too
old — recording is then started by hand in the app. A recording failure doesn't stop the surveillance.
The state sent back by the app is only used for display. MG4Control starts one app only, but doesn't
stop another one that is already recording.

Any camera app can plug in by declaring, for `com.mg4.control.action.SHORTCUT`, two actions
`<prefix>.action.START_CONTINUOUS` and `STOP_CONTINUOUS` — and, optionally, `TEST_USB_WRITE` (full
contract in [MG4-360-Camera-App issue #96](https://github.com/jamakr4/MG4-360-Camera-App/issues/96)).
System apps are ignored.

**Screens** — while the program runs, each mode has its own full-screen photo, always dark whatever
the theme (it would dazzle at night). All show the battery level and the **power drawn from it, in
watts** (#210), the clock, the lock state, the battery threshold and *Unlock to stop* (hidden if the
doors did not lock):

| Mode | Shown | Animation |
|---|---|---|
| Pre-conditioning | setpoint, outside temperature, fan level, time left and end time, or the current cycle and the wait before the next one | particles |
| Dog mode | message for passers-by, setpoint **in very large type**, start time and time left; the outside temperature is small and set apart, so that nobody mistakes it for the cabin's | particles |
| Surveillance | red title and frame, "filmed all around" notice, climate off or its setpoint, **REC** badge and recorded time, start, time left and end | blue waves around the car, breathing lights |
| Camping | the chosen messages (red title, no frame) or "Good night.", setpoint, outside temperature, running time, **REC** badge | flickering lantern, twinkling stars |

Particles are **orange and rise when the climate heats, blue and fall when it cools** — setpoint against
outside temperature, the cabin one being unreadable —, only while it runs; the setpoint takes their
colour. Animations stop when the screen dims. *Temperature* changes the setpoint while the program runs
(in surveillance, only with the climate on; during a pause, it waits for the next cycle), *Cycles* shows where they
are, *Turn screen off* makes the screen black when camping, *Hide* leaves the program running and *Stop*
asks for confirmation. The top bar shows the battery **with one decimal**, the power and, once a minute
has been measured, the **average power and the energy used** since the start (`KeeperEnergy`).

**End summary** — when a programme ends (except a cancelled countdown or one under a minute), the screen
closes and a window gives the energy, the average power, the battery drop with one decimal ("84.3 → 83.9 %")
and the duration, with what stopped it (unlocking, *Stop*, time up, battery below the threshold, the car
moving). With camera events, it is titled *While you were away* (*During the night* when camping),
counts impacts, people and vehicles or movements and lists them, with a button to open the camera app
(`KeeperEventsPopup`). A short message still appears if the car could not be switched off.

**Camera events** — a camera app that sends its events (Rivela 360) feeds them to MG4Control
(`DashcamEvents`): on the surveillance and camping screens, the latest one shows as a pill — type
(impact, person, vehicle, movement, red / orange / yellow), side, distance, time, with a small car marking
the side — and a counter since the start; an impact flashes the red frame. Each event is marked in the
video, recorded at full frame rate around that moment.

**Deterrent alert** (surveillance, variant B) — on an impact or a person within 2 m, when *Deterrent
alert* is on (default), the screen turns red with "VIDEO RECORDING IN PROGRESS" at full brightness, the
event and a countdown back to the normal screen, for as long as the full-rate video lasts (30 s at most);
a touch closes it and dimming waits.

The **buttons fade out** (0.8 s) after 10 s without a touch, in every mode, counted from the screen and
not from the countdown before it. Any touch brings them back (0.3 s) and does nothing else, also when
the screen is dimmed or black: nothing starts from a button that cannot be seen. They stay while a
window is open.

**Your own images** — *Shortcuts → Car keeper*, **Screen images** card: one image per mode, the same in
every profile, from a USB drive, Downloads or the Android file picker. JPG, PNG or WebP (checked by
content), 20 MB at most, 1440 × 720 px recommended, 960 × 480 at least. The image is straightened (phone
photos), scaled down and copied into the app, then framed on a preview of the screen: drag, zoom
(100–250 %), darken (0–70 %, 15 % by default). With an imported image, pre-conditioning, dog mode and
**every camping screen** have the particles, and surveillance has no animation. *Restore* brings the
original image back. Images are not part of the settings backup.

Before the countdown, a **reminder** tells you to keep the key with you and gives the three ways to
unlock the car: the small button on a front door handle, the key (lock, then unlock, even if the
car is already locked) and the iSmart app. "Don't remind me again" turns it off; the *Reminder
before leaving* switch on the *Car keeper* page turns it back on.

Get out with the key: after an adjustable countdown, **MG4Control locks the doors itself** —
locking with the key would switch the car off. Before getting out, switch the lights and wipers to
OFF **yourself**: the app doesn't do it (the countdown screen reminds you). At the end, the climate goes back to its previous
settings and the car switches off. Everything stops if the car is unlocked (it then stays on), if
it moves, or below an adjustable battery level. While waiting, the screen stays normal, dims (the default) or turns
off, set for each mode (surveillance *Normal* by default, dog mode always on), and *Off* turns it fully black. The floating buttons disappear from the countdown until the end of the program. On SWI133, SWI68 and SWI165, a card on the driver display also shows the countdown, the time
left and the setpoint, or the surveillance in progress with its climate off or its setpoint.

**Settings per mode — *Advanced*** (2.7.2, `KeeperModes`): in the launch window, an *Advanced* button,
remembered for each mode, adds the settings of the mode shown, and a gear opens *Shortcuts → Car keeper*.
Pre-conditioning: lock delay (10–60 s), minimum battery (10–40 %), screen while waiting, video recording
(when the camera app can be controlled, off by default: the camera films from *Start*, *At a set time*
included, until the end of the programme or the app's 120-minute limit) and the full
camping climate (AUTO or manual, AUTO air volume, air direction, A/C, ECO, rear defrost, recirculation),
applied only with *Advanced* on. Dog mode: delay, minimum battery, video recording (when the camera app
can be controlled) and the same climate. Surveillance: delay, minimum battery, screen, deterrent alert, video
recording and a **Climate** choice, *Off* (the default) or *On* with the same climate as dog mode. Its own
settings and the camera status are then on the left, the climate on the right. Camping keeps its settings, its message, air direction, options and recirculation
moving under *Advanced*. Each mode keeps its own values (`PreClimateSettings.keeper`, keys
`keeper_<mode>_…`), first read from the former global settings; delay and battery apply even with
*Advanced* closed. The *Start* button is blue in every mode, surveillance included (painted in place:
`setBackgroundResource` with the resource the view already holds was ignored, and the button stayed
red after a surveillance); it is grey only for a surveillance that cannot start.

Climate during surveillance: `KeeperModeConfig.climateOn` (key `keeper_watch_climate_on`) only counts with
*Advanced* on. At the start it becomes `PreClimateRequest.survClimate`, and the program reads `climateOff`: while
the climate is on it is checked and restarted like in the other modes, the setpoint can be changed from
the screen, and the former settings come back at the end. The temperature and the fan level are the ones shared
by pre-conditioning and dog mode.

With *Advanced*, the middle of the window scrolls. The *Car keeper* page keeps the
cluster card, the reminder before leaving, *Surveillance without a camera*, the camera and the images.

> ⚠️ **Warning**
>
> Never leave a child alone in the car. Dog mode does not replace supervision: a battery that is too
> low, locking with the key or a fault would stop the climate.

The idea of locking from the screen while leaving the car on comes from the "Keep climate on"
feature of [MG4Dash](https://github.com/Skittle6938/MG4Dash).

#### Floating buttons
Bubbles on top of every app, **as many as you like** (Shortcuts tab, *Floating buttons* page): a tap
triggers the shortcut, a long press moves the bubble. Each bubble uses one of the steering-wheel shortcut
actions, with a title (the shortcut's name by default, back when the field is cleared), a size, a text
size and optional bold text. A toggle shows filled when it is on; a value (temperature, fan,
regeneration…) shows briefly after the press, and a halo confirms the tap. **Each profile has its own
items**, which can be copied to other profiles, and the page's switch belongs to the chosen profile. They
hide in reverse, in Garage mode and while Car keeper is running.

The page has two columns: the list of bubbles and bars on the left, with their real look, then *+ Add*,
*Common style* and *Options*; the settings of the chosen one on the right, in three tabs — *Content*, *Size*
and *Style*. *+ Add* asks for a *Shortcut* or an *Information*, then which one. *Duplicate* copies a bubble
or a bar with its settings to the first free spot. The panel follows the scrolling of a long list.

- **A bubble is a bar with a single item** (`FloatingMerge`): ⊕, on the *Items* row, adds a second one and
  the bubble becomes a bar — same place, positions per app, style and *Show in*, icons sized after the
  bubble. The settings that only suit a bubble (*Shows*, title, text size, width) give way to those of a bar
  (direction, icon size, spacing). When a single item is left, the bubble comes back with its settings. Both
  stay stored as two types, `FloatingButton` and `FloatingBar`, with their rank in the list (`pos`); a bar
  that already had a single icon becomes an icon bubble when the page opens

- **Floating bars** (#328, `FloatingBar`): several items on one background, each one a shortcut or a piece
  of information; any number of bars, horizontal or vertical. Items 44 to 96 dp (60 by default), spacing 12
  to 64 dp (32). A touch between two items does nothing; a long press anywhere moves the bar. An icon shows
  the one chosen, otherwise the opened app's own, otherwise the shortcut's symbol; a toggle that is on has
  a filled circle. A bar that would not fit on the screen is refused, with a message
- **Information in a bar** (`BarCells`, `InfoTexts`): the same values as the information bubbles, as *Icon +
  value* (default), *Icon above* or *Value*; only the last two on a vertical bar. Nothing on tap by
  default, or a shortcut. Each cell has a **fixed width**, measured on the longest value it can show, in the
  current language and unit, so the bar never moves; capped at five times the size of an icon, beyond which
  the text shrinks, then is cut
- **Free placement**: an item stays where it is dropped, up to the right edge in a full screen app (the
  space really left by the menu is measured on an invisible one-pixel window). Dropped on the **black
  bar at the top** (#222), a bubble takes its height and gets its own size back when taken out; a bar goes
  over it unchanged. The side menu, when shown, stays above them
- **A position per app** (#328, `FloatingPlaces`): saved on drop for the app in front; elsewhere, the last
  position used. *Reset* forgets them all
- **Show in** (`ShowApps`), per item: the installed apps, with Android Auto, CarPlay, MG4Control and the
  home screen, all ticked by default, with a search, *Tick all* and *Untick all*. An app installed later
  is ticked, unless the user went through *Untick all*. Everything stays visible on the settings page. It
  replaces the global *hide in chosen apps* option (#261), whose apps are unticked on every existing item
  at the first start (`FloatingProfiles.migrateHideApps`)
- The app in front is read every second, and only when a position or *Show in* depends on it: a change
  can take up to a second. It is read through `CentralTasks`: Android 9 lists the tasks of every
  display, last active first, so the SAIC cluster app (`ClusterModuleSettings.IMAGE_APPS`), started on the
  other display during boot, is left out. Otherwise it was taken for the app on screen after a cold start,
  and an item limited to the home screen stayed hidden until another app was opened. The climate area over
  Android Auto / CarPlay, the MG4Link request and the shortcuts that go back to the previous screen
  read it the same way
- **From one position to the next** (#328): an item that has another position in the new app fades out, then
  back in at its place once the screen has settled — the car's menu can follow the app a little late; its state
  is remembered for each app, otherwise 0.4 s without a change, 1 s at most. A shortcut that opens an app fades
  the items out right away and has the app checked every 100 ms; if nothing opens, they come back after 2 s.
  Faded out, an item does not react to touch
- **Anchoring**: Android places a window from the free edge of the screen, which moves when the car's menu or
  the black bar shows or hides. Windows are therefore placed in the real screen (`FLAG_LAYOUT_IN_SCREEN`) and
  anchored to the side the menu never touches: the right, or the left when the menu is on the right
- **Information bubbles** (#236): instead of a title, a bubble can show a value read from the car —
  battery, range, outside temperature, speed, battery power, **live consumption** (same calculation and unit
  as on the driver display, the power in kW below 5 km/h), climate setpoint, drive mode, regeneration, profile,
  volume, time, **altitude** (#254), **odometer** (#268), each tyre's pressure and temperature,
  time since READY as a stopwatch ("12:34", then "1:02:03"; without the seconds as an option, #329:
  "10 min", then "1:02 h"), the six **trip counters** (average, distance, average speed, energy used, energy recovered, trip cost, with their unit, gross / net energy and period — see the
  driver display)… —, as *Value*, *Label + value* or *Icon + value*. On tap: run the action, or nothing
  (display only; a long press still moves the bubble). A bubble created for an information has no shortcut:
  switched to *Title* or *Icon*, it takes that information's name and symbol, and still does nothing on tap
  until a shortcut is chosen. A yes / no value colours it like a toggle;
  the time, the speed, the power, the live consumption and the trip counters are read every second, the rest every 5 s, "—" when the value is unreadable
- **Common style** (`BubbleStyle`), for every profile: colour (nine swatches or the hue picker, blue by
  default), background opacity (0 to 100 %), dark, tinted, light or black background, border or none, and
  **dimming when idle** (40 % after 5 s without a touch; a touch runs the action and makes it sharp
  again). Each item follows it (*Common*) or has its own (*Custom*, which starts from the common style).
  An item set before this feature keeps its look: it is *Custom* as soon as one of these settings was
  changed. An active toggle stays at least 60 % opaque; under 35 %, the text gets an outline
- **Width** of a bubble (#222): *Automatic* or *Fixed* (60 to 240 dp, so it no longer changes with its value)
- **Icon bubbles**: *Shows* Title, Information or **Icon** — the app's own icon when the shortcut
  opens an app (app, custom shortcut, Android Auto / CarPlay), or one of 190 Material symbols, picked
  in a window with categories and search, with or without the title. An information bubble in
  *Icon + value* can also change its icon. A bubble can launch an app directly

#### Custom shortcuts
Shortcuts tab, *Custom shortcuts* page (#172, 20 at most), with a **Test** button. A custom
shortcut can:
- open an app;
- run one of its functions: its Android shortcuts, or the ones its developer exposes to MG4Control
  through the `com.mg4.control.action.SHORTCUT` action;
- send a broadcast (with extras);
- open a link;
- call a webhook, over HTTPS only (online version).

A webhook can **ask for a value** when it is sent (#303): a time (5-minute steps), a number or some text,
with an optional question; the last value is offered next time. `{value}`, `{date}` (today) and
`{tomorrow}` (YYYY-MM-DD) are filled in the address and the body. An optional **token** is sent as
`Authorization: Bearer`; with a token no redirect is followed, and nothing is sent while the head unit is
on its factory clock. The form scrolls, *Test / Cancel / Save* staying visible at the bottom.

It can then be assigned to the steering-wheel buttons, advanced shortcuts and floating buttons.
System targets (`android.`, `com.android.`, `com.saicmotor.`, `com.mg4.control.`) and `intent:`
links are refused, and a webhook's address is masked in the log.

### Automation
Six sub-tabs as pills: **Profiles**, **Climate**, **Screen**, **When leaving**, **Sounds** and
**My automations** (below).

- **Apply a profile from the outside temperature**: threshold, direction (below/above), profile to
  apply, direct execution or confirmation banner
- **Apply a profile from the battery level**: when the charge drops below a threshold set with a
  slider (5–60 %), at start-up or while driving; once per episode, re-armed at every start or after
  charging; direct execution or confirmation banner
- **Confirmation banner**: the question is asked at the bottom of the screen, without hiding
  navigation — the reading and its threshold, the proposed profile, NO and YES. It is answered by
  touch or with the steering wheel's right joystick (YES preselected); on NO, or once the pop-up
  delay has run out, nothing is applied
- **Automatic brightness at start-up**: when the car goes READY, the screen takes a brightness
  chosen from the lights and/or the weather — at least one source, lights only by default.
  **Lights only** (no mobile data, no GPS; the only mode of the offline version): two adjustable
  levels, lights off (80 % by default) and lights on (20 %); the sliders go down to 0 % (5 % on
  the A9 firmwares).
  **Weather** (tick box, as it uses a little data): a four-point adjustable curve (night, dusk,
  overcast, full sun) maps the outdoor light to a brightness. The car does not measure light, so
  it is estimated from the sun height (GPS position + time, computed offline) and the
  [Open-Meteo](https://open-meteo.com) sunshine forecast on a 25-point grid around the car (an
  area of about 60 × 60 km: while driving, the weather where you are), cached for 3 days and
  refreshed every 8 h at most or when leaving the area (~10 KB per request), position rounded to
  ~10 km. With the lights as well, side lights on (garage, tunnel, night): Night point of the
  curve. "Adjust brightness while driving" option: also readjusts at every lights change (tunnel)
  and, with the weather, as soon as the estimated light drifts 10 points; adjusting by hand pauses
  it until the next start. Changes fade over one second. "Test now" button
- **Battery heating switch-off**: switches intelligent battery heating off after a time set with a
  slider (5 to 120 min, 30 by default). The countdown starts when the option is switched on,
  driving or parked — stock screen, SystemUI "low temperature" window, MG4Control or shortcut —,
  or at start-up if it was already on, and only applies to the current trip. A message is shown
  when it switches off
- **Temperature-triggered A/C**: two independent rules (above / below), each with its threshold,
  setpoint, fan level, air direction (*Air* row: face, feet, windscreen, rear screen, or
  Unchanged — #177), automatic mode and recirculation. The air direction is set last. With the
  automatic fan, face, feet and windscreen are greyed out and never written (#314); the rear screen
  and the recirculation are set right after AUTO starts, then checked — AUTO included: if the car
  left it, the log says so
- **Media when leaving the car** (formerly volume drop): as you leave, media volume goes down to the
  level set with a slider — it is never raised when already lower — or, if you prefer, the media is
  **paused**; playback then only resumes if MG4Control was the one that paused it. On all six
  firmwares. Where the car reports its doors (SWI133, SWI132) the trigger is
  a front door opening, with selectable doors and restore on close; elsewhere, no door sensor
  being reachable, **leaving READY state** is used instead and the restore, when asked for,
  happens on the way back to READY. With the option off, these settings stay readable but greyed
  out
- **Sounds** (#161): your own sounds, imported from a USB stick (MP3, M4A, AAC, OGG, WAV or FLAC,
  30 s at most; the file is copied, so the stick can be removed), played at chosen moments —
  MG4Control start-up, entering or leaving READY, shifting to P or D, front door opened (SWI133 and
  SWI132), profile applied. As many sounds as moments, each moment belonging to one sound only.
  **Sound channel**, common to every sound (and the *Play a sound* action): **Navigation** by
  default — the sound plays like a GPS announcement, the music is lowered for a moment and the source
  does not change; each sound's volume is applied to the car's navigation volume (SmartSound type 4
  on the old SDK, type 2 on the A9 firmwares), then put back unless it was changed meanwhile.
  **Media**, the previous behaviour: the media volume is set, the music pauses, and the previous
  audio source is restored afterwards (#190). Volumes set before are converted once to the
  navigation scale; a Media choice is kept. A trigger during playback is ignored; sounds can be kept
  to some profiles
- Each automation opens unfolded when it is on, unfolds when switched on and folds when switched
  off; in between, its chevron — or its title — folds or unfolds the settings freely

#### Automatic power window closing
Card built like the other automations: enable switch next to the description, settings unfolded
with the chevron (the card opens unfolded when the option is on).

- **Close on leaving the car** — car in P and closing armed: when the car leaves READY state
  (seat belt unfastened and driver door opened, or car switched off), every window closes after
  the chosen delay; going back to READY before the end cancels it. Arming is configurable (speed reached and/or time
  switched on, either or both), the delay ranges from 0 to 30 s, and an optional warning beep,
  with adjustable volume, can accompany the countdown. With the option off, these settings stay
  readable but greyed out.
- **Travel time** — only the driver's window has a sensor and its stock automatic travel; the
  other three get a pulse of adjustable length (5 s by default).
- **Advanced: per-window calibration** — measures each window's real travel, more accurate than
  the general time; measurements are kept if the option is switched off.

- **Pulse** (#282) — the *Open / Close all windows by pulse* shortcuts and automation actions move the
  four windows for a short moment, 0.2 to 2 s (0.5 s by default), from wherever they are: to crack
  them open in the sun, for example. *Open* and *Close* buttons try the length.

Travel time, calibration and pulse stay adjustable with the option off: the windows shortcuts use
them too.

> ⚠️ **Warning**
>
> Travels commanded by the app have no anti-pinch protection, except on the driver's window.
> Keep clear of the windows during a closing sequence, especially an automatic one, which starts
> once you are already outside.

#### My automations
Your own **When / And if / Then** rules (#201), in a full-screen, single-column editor in the style
of Home Assistant. The automations above stay separate, as they are.

> ℹ️ **Note**
>
> Experimental: not every trigger, condition and action has been tried in the car yet. Your
> feedback is welcome.

- **When**: a vehicle sensor switching to true, to false or both ways, going above or below a
  threshold, becoming, no longer being or changing — each **for** the time you choose ("Right away"
  by default) —, a time, every X minutes, sunrise or sunset
  (± offset), screen start-up, going READY or leaving READY, shifting to P or D, front door opened
  or front doors closed (where the car reports it), charging, plug, lock, **turn signal** (off,
  left, right, hazard — read every 250 ms while a rule uses it), phone connected or
  disconnected, **a given phone** starting or leaving Android Auto / CarPlay (#320), active profile
  changing, manual run…
- **And if**: *All* / *At least one* / *None* groups, nested three levels deep — time, days,
  season, random, variables, places (GPS) and some sixty vehicle and Android values
  (**battery power** in kW, negative when regenerating, −150 to 320 kW, also a trigger and an information
  bubble but not on the driver display (#309); regeneration, ADAS, climate, seats, lock, brightness, volume, Wi-Fi, Bluetooth, Android Auto /
  CarPlay, media, call, sun up, altitude, **odometer** (0 to 500,000 km in steps of 500), tyre
  pressures and temperatures, tyre alert, AC charging current, turn signal…). *Android Auto / CarPlay*
  also offers *With the phone…* and *Not with the phone…* (#320, `PROJECTION_PHONE` signal): the address of
  the phone being projected, asked to the car's AllGo service (`ProjectionReader`) and compared with the
  paired phones, without waiting for the Bluetooth connection. If the service does not answer or gives no
  address, the value is unknown and the automation does not run
- **Then**: vehicle and climate settings (also to a variable's value, `$NAME`), brightness,
  volume, media (including play and pause), windows, sound (beep with its volume, or your own
  sounds imported from a USB drive, 12 at most, at the chosen volume), open an app, custom
  shortcut, run, enable or stop another automation, remember a value in a variable, add or
  subtract, wait, wait until, If / Else, Repeat, **Yes / No question** in a banner — a block with
  three branches, *If Yes*, *If No*, *With no answer*, then the rest (#301; a former question keeps its
  behaviour; the banner shows the automation name as title and the question on up to two lines) —, navigation,
  Android actions (home, back, close an app, open a settings page), live data to ABRP, **AC
  charging current**, **start / stop charging**, **charge port lock**; the **air direction** is
  picked with the three vent buttons of the Climate page (#275), combinable, the last lit one
  staying on, and read "Face + Feet" in the summary; Wi-Fi,
  Bluetooth and hotspot on trial. "Speak a text aloud" is no longer offered (the car has no Android
  speech engine); an existing action goes through the car's own voice on SWI133 and SWI132
- **Options**: what to do when it is triggered again before it has finished (let it finish or
  restart), debounce, only in READY

Every choice is made in a step window, with Back and a tappable path; a long list opens large,
with categories, search and "Recent". Triggers, conditions and actions are picked the same way: **one
tile per option**, filed in its category, then **its mode on tap** — "Climate" is a single tile,
offering *Set to…* or *Toggle*; a sensor offers its modes and the shortcuts that belong to it under
their own names (*The car goes READY*, *Charge starts*…). Search shows only the tiles, and also
finds them by the words of their modes ("charge starts" finds *Charging*). Values are set with − and + buttons, without a keyboard.
Nothing is stored until *Save*, and *Test* runs the version on screen. **Templates** give a
starting point, including switching the heated steering wheel or a seat off after a while (#173)
and brightness from the sun (#198). The page keeps 30 rules at most, a master switch, the history
of the last 20 runs with their log, variables (renamed everywhere at once, changed or deleted) and
places (renamed, resized, moved to the current position or deleted); JSON export and import
(Downloads, USB drive or another folder — an imported rule arrives switched off): **Share**, on each
card, exports that automation alone, in a file named after it; *Export* offers all of them or a
selection to tick, and *Import* asks which file when it finds several. Seat heating reads Off / Low /
Medium / High. A rule can also
be run from a key or a bubble (*Run an automation*); under its *Button, bubble or automation* trigger,
the editor says what starts it. Two pills on the card count its **runs** and its **refusals** (in
orange), *Test* left out; the last run reads "2 actions succeeded, 0 failed", and the history
gives each action's real result (done, sent or failed, with the reason). The **import keeps the
links** between automations, places, profiles, sounds, shortcuts and ABRP accounts: a window lists
what was linked automatically or by name, and lets you choose a replacement for what is missing
(or *Later*). Every ⋮ menu offers **Copy** and **Cut**;
*Paste* only shows where the item fits (section type, nesting depth) and refuses an automation that
would start itself. A rule's card sums up what an If / Else block does ("if X → A; else → B"); the
*All / At least one / None* selector reads "Conditions met:" and only shows from two conditions.

**Live data to ABRP** (#188, online version only): the *ABRP: live data* action sends A Better
Route Planner the battery level, power, speed, charging state and, if you allow it, the position,
for a chosen account; the same action, set to *Stop sending*, turns it off. Accounts are managed in *My automations ›
ABRP accounts*: typed on screen, or imported from the `mg4control_abrp.txt` file on a USB drive (a
commented template file is provided, with the API key per account or shared). Adjustable cadence
while driving, charging and parked. MG4Control's shared key is limited by ABRP to 2 sends per second
for all users together: a warning says so while it is selected and points to a free personal key.
The **ABRP by profile** template follows the active profile.

The car is only read (every 2 s) when an active rule needs it, and a rule only fires on a clear
"true": an unreadable value triggers nothing, and "becomes true" requires having seen "false"
first. Writes go through the same speed lock as the rest of the app; the position comes from the
T-Box's `fused` provider, then GPS. Garage mode suspends every rule.

### Profile Management
- Save up to **10 custom profiles** (5 before 2.6.9)
- Instant one-tap profile application
- Automatic default profile application **on vehicle startup**, at **READY**, or both
- **Bluetooth pairing**: a profile can be tied to a device and applied when it connects. At service
  start, the paired devices are asked whether they are already connected (hidden
  `BluetoothDevice.isConnected()`, open to a platform-signed app) and those found are added: after an
  update, a crash or a late start, the *Phone connected* condition, the Bluetooth profile at READY and
  the Android Auto log line no longer miss a phone connected before (nothing removed, skipped in Garage
  mode; log line `[BT] déjà connectés au démarrage`)
- **Automatic backup into the vehicle's storage**: it survives uninstalling the app, and on
  reinstall a window lists the profiles found and offers to restore them
- Trigger precedence: manual → temperature → Bluetooth → default profile

### Statistics
A main-menu entry, **off by default**: until it is turned on, nothing is recorded. Everything stays
in the car, in a private file of the app; nothing is sent anywhere unless you export it. Three
sub-tabs:

- **General**: summary over 30 days or the whole history — distance, consumption, energy used,
  recovered and charged, cost. Settings: kWh price for slow and fast charging (up to 100,000, for
  every currency), currency, the car's battery (51, 64 or 77 kWh) and its **state of health**
  (SOH), short-trip filter, retention (30 days to 1 year, 3 months by default) and "Delete all",
  next to **Export**
- **Trips**: each trip with its duration, distance, consumption, energy breakdown and, unfolded,
  its **consumption graph**; a **Profile** row filters the trips
- **Charging**: energy charged, cost and AC / DC sessions, including charges made while the head
  unit was asleep

Trips and charges are listed 50 at a time, with *Show 50 more* and *Show all*.

**Per profile** (#206): each trip is split by the active profile. Changing profile on the way makes
it a **"Mixed"** trip, whose detail gives the split; a stretch shorter than 0.5 km merges into its
neighbour. Filtered on a profile, the tab only counts that profile's share ("24 km of 61 km").
Charges are not filtered.

**Consumption graph**: bars along the trip, coloured by consumption (below 14, 14 to 22, above
22 kWh/100 km), regeneration below zero. Their width is chosen when drawing — 120 bars at most,
never under 200 m: 15 bars of 200 m for 3 km, 2.5 km bars for 300 km. Two buttons, **Speed** and
**Elevation**, each add a band below the bars, never two scales on the same graph; the choice
applies to every trip. The energy comes from the power integrated every second (the counters, in
tenths of a kWh, are too coarse at that scale); one point is kept per 10 s reading, with the GPS
altitude (about 5 KB per hour). A trip recorded before 2.7.0 has no graph.

**CSV export** (#206): *Export* writes three spreadsheet-ready files — trips, charges and trip
stretches per profile — to Downloads/MG4Control, a USB drive (MG4Control folder) or a folder of your
choice. The last destination is remembered, a file with the same name is replaced, and each file is
flushed to the storage before "Saved" is shown. The `odometer_km` column gives the car's total
mileage at the end of the trip (empty for a trip recorded before this version).

Where the figures come from:

| Measure | Source |
|---|---|
| Trip boundaries | Ignition — the car's energy counters restart from zero at the same moment |
| Distance | Integration of the speed every second while driving (falling back on the 10 s readings when a value is missing); the odometer, which only publishes whole kilometres, is the safeguard |
| Trip energy, SWI133 and SWI132 | The car's counters, in tenths of a kWh: total, climate, accessories, regeneration |
| Trip energy, other firmwares | Their counters stay at zero: battery voltage × current, read every second while driving. The breakdown is limited to "Motor" and "Climate control and others", in whole kWh |
| Charge energy, AC | Percentage gained × capacity used: usable capacity of the chosen battery × state of health |
| Charge energy, DC | Measured during the charge (voltage × current); the part not seen is estimated from a table learnt per 1% band (see *Fast charges*) |
| Charge type and power | Type read from the car (AC or DC); power measured if the head unit is awake during the charge, otherwise computed (energy ÷ duration) and labelled as such |

Rules worth knowing:
- **Overnight charge**: the head unit sleeps during the charge and nothing is read. On wake-up, the
  percentage is compared with the last reading and the charge is **reconstructed**. It can be
  **completed** — plug type, start and end times, with − and + buttons — to get its average power
- **Trip cost**: it follows the **average price of the energy actually charged** over the period,
  not the home tariff — otherwise a fast-charger top-up would vanish from the cost. A charge's
  tariff is **corrected** from its detail; the average price and trip costs follow
- **Consumption over a period**: computed on the totals, not by averaging trips — otherwise a 2 km
  trip would weigh as much as a 200 km one
- **Displayed precision**: when a consumption's uncertainty exceeds 10% (short trip, counter in
  tenths of a kWh), it is shown with "≈" and no decimal
- **Short trips**: filter off by default; when on, a trip shorter than the chosen distance (1 km by
  default, 0.1 to 50 km) is not recorded
- **Battery and state of health**: the state of health is set from 50 to 100% in 0.5% steps, with
  the − and + buttons (hold them to scroll), and the capacity used shows below. 100% by default: a
  dealer or an OBD app can measure it. Changing either recalculates the charges recorded from the
  percentage — a measured energy doesn't change; until the battery has been confirmed, the Charging
  tab reminds you
- **Fast charges**: the displayed percentage doesn't track the energy going in (from 62.8 to 70.1%,
  5.0 kWh measured at the battery, while the percentage difference only accounted for 4.2). A DC
  charge's energy is therefore **measured** during the charge, read every 2 s, whether the charging
  pop-up is on or not. The head unit turns off when the car is locked: the part not seen — the end,
  or the start if the screen came back on in the middle of a charge — is estimated from a **table
  learnt per 1% band**, fed by every band seen in full (a band is used from two measurements, the
  most recent ones weigh more, an implausible measurement is rejected). A charge never seen is
  estimated band by band, or from the percentage while the table is empty. The charge's details say
  where its energy comes from: *measured during the charge*, *partly measured*, *estimated from
  previous charges* or *estimated from the battery level*. AC charges, long and mostly done with the
  screen off, are still computed from the percentage
- **Power cuts**: the ongoing trip is saved after each reading, and a trip cut short by the head
  unit switching off is closed at the next start-up. The history is written to a temporary file
  then renamed: a power cut never truncates it
- **Clock**: a head unit woken up by charging may restart on its factory clock (2019); readings
  dated before 2025 are discarded

### Driver display
An option in *Settings → Interface*, **off by default**, wherever SAIC's cluster app is installed
(**SWI133, SWI68, SWI165**, and any other firmware that has it, #231): an
MG4Control module shows in the centre of the instrument cluster, behind the wheel, instead of the
original page of the Navigation and Music tabs.

The cluster is a separate computer. Only a **260 × 260 px** square in its centre comes from the
head unit: SAIC draws it there with a system app (`clusterprojection`), on Android's second display
(no. 1, 800 × 480). MG4Control lays its window exactly over that square, with that app's background
to blend in, as soon as the app starts — without waiting for READY. On the **A9** firmwares (SWI69,
SWI131, SWI132), that app does not exist and the cluster draws everything itself: nothing can show
there, and the card does not appear in the settings.

| Module | Gauge | Large figure | Footer |
|---|---|---|---|
| **Consumption** | Graduated ring, logarithmic scale up to 3,000 Wh/km (300 kWh/100 km) | Wh/km or kWh/100 km while driving; kW drawn when stationary (below 5 km/h); when regenerating, a negative consumption in blue (25 kW recovered at 60 km/h: −41.7 kWh/100 km), the kW recovered below 5 km/h | Trip average · energy recovered |
| **Power** | Graduated arc from 60 kW recovered (left) to 320 kW (right), logarithmic scale | Whole kW while driving (one decimal when stationary), negative when regenerating; below, in large type, the instant consumption, negative and blue when regenerating | Trip average, alone and centred — the battery is already on the cluster |

- **Your own modules** (2.7.1): as many as you like, shared by every profile, each with its name,
  its centre — **Consumption**, **Power**, **Tyres**, **Graph** or **None** —, its style, its unit and
  its slots: 4 around a gauge, 10 without one. "Cluster tabs" lines them up for the Navigation and Music tabs (to move up, move down,
  remove, "+ Add"), per profile; number 1 shows at start-up. "My modules" lists them with the tabs
  and profiles using them; *+ New module* opens the customisation straight away, *Duplicate*
  creates "… Copy", *Delete* also removes it from every profile's tabs. The update turned the
  previous settings into modules without changing anything on screen. The module follows the tab
  shown on the cluster (`IPK_CLUSTER_TAB_BTN_STS`); trip computer, tyre pressure and settings are
  drawn by the cluster itself and keep their page
- **Modules with the right joystick**: once the joystick is switched to the driver display with the
  steering wheel's switch button (`SWC_FUNCTION_CHANGE_SWA` = 1), Down shows the next module of the
  Navigation or Music tab and Up the previous one, in a loop, when the tab has at least two modules;
  nothing is drawn on top (#268). The key is only observed, so no accessibility service is needed, and
  an advanced shortcut on that key does not run there: it is left to the car. The module chosen is kept per
  profile and per tab until the next start-up. *Next module* and *Previous module* are offered to
  floating buttons and automations, whatever the joystick controls; they are no longer offered to
  steering wheel buttons: those that used *Next module* are freed, and a message explains it at launch
- **Joystick centre press** (#295, `ClusterPress`): with the joystick on the driver display, each module
  can have a *short* and a *long* press action, set in its editor — *Nothing* (default), *Reset the
  counters* (blocks chosen among the Consumption module's main value and the trip counter slots, the
  others keep counting; a second press within 3 s confirms) or *Next view* (Graph module: 20 → 50 →
  100 km). A banner on the module confirms; *Centre press hint* (common settings, off by default) shows
  for 3 s at the bottom of the module what both presses do. The press is claimed only on the Navigation
  and Music tabs, when the module has an action; otherwise an advanced shortcut on that key runs
- **The tab's page** (`@native`): an entry of the tab lists, not a module, once per tab and dashed,
  named after its tab (*Navigation*, *Music*); when its turn comes MG4Control draws nothing and the car's
  own navigation or music page shows, or MG4Link's when it runs. The joystick moves between your modules
  and it
- **MG4Link** (#327, `MG4LinkYield`, `MG4LinkPage`): MG4Link's extra map and music page are windows over
  the cluster, like our modules, and the last one opened ends up on top. MG4Link (2.3.1-beta16 or later)
  hides them on request: while a module or the Car keeper card shows on Navigation or Media,
  MG4Control sends `com.allgo.app.androidauto.CLUSTER_YIELD` (package `com.allgo.app.androidauto`,
  extras `hidden` = true and `page` = `navigation` or `media`) for that page only. A request lasts 60 s
  on MG4Link's side; it is repeated every 25 s, and at once when MG4Link comes to the foreground
  (`CentralTasks`, read each tick only while a page is requested) or an Android Auto session starts
  (`ProjectionReader`) — MG4Link only listens while its Android Auto service runs, so a request sent
  before was lost. Changing tab gives the old page back; showing nothing (the tab's page, Garage mode,
  module off, window removed, service stopped) gives the place back at once with `hidden` = false.
  Only what MG4Control draws asks MG4Link to step aside; logged once per change. MG4Link shares the
  stock app's package name: it is recognised by the permission
  `com.allgo.app.androidauto.permission.PROJECTION_TILE`, which only it declares, and its `versionName`
  says whether it can step aside. During an Android Auto session with it (read every 15 s while the
  driver display runs, `ProjectionReader.appareilActif`), the tab's page is added last to the
  Navigation and Music lists unless the user already placed it (`ClusterModules.withTabPage`, applied
  in `ClusterModuleSettings.modulesFor`), so the joystick can reach MG4Link. Settings show that
  automatic entry as a greyed dashed chip, with a line under each tab, and a switch in the common
  settings (*Add the tab's page during MG4Link*, key `cluster_mg4link_page`, on by default, hidden
  without MG4Link). MG4Link's version and the page being added are logged
- **MG4Radio** (1.6.6-beta.6 or later, package `com.saicmotor.radio`) puts the station's artwork on the
  cluster's music page the same way, and obeys the same request (`MG4LinkYield.cibles`), for the
  *media* page only, one broadcast addressed to each app. Same
  60 s, same repeat, and at once when the radio comes to the foreground; if it starts in the background,
  its artwork can cover the module for 25 s at most. The stock radio, same package, ignores the request.
  **MG4Dash** (`app.mg4dash`, 2.7.3), for its built-in radio, gets the same *media* request
- **MG4Play** (`com.allgo.carplay.service`, 2.7.3), native CarPlay, can show a map and the artwork on the
  cluster: it gets both requests, *navigation* and *media*, like MG4Link, with the same action
  (`com.allgo.app.androidauto.CLUSTER_YIELD`), extras and repeat, and at once when it comes to the
  foreground or a CarPlay session starts. The stock CarPlay app, same package, does not know the
  request. The tab's page is not added automatically for it: place it in the list to reach MG4Play
- **Graph module** (#217): 10 to 50 points (50 by default, each at least 200 m) over the last 20, 50
  or 100 km, the latest on the right, as bars or a rounded line (monotone smoothing, never beyond the
  minimum or maximum): consumption (the module's unit, blue below zero), regeneration, average speed,
  altitude (Statistics tracking first, then location), outside temperature, battery or average
  power. Scale from minimum to maximum with a 6 % margin; the axis grows with the recorded km up to
  the chosen distance; dashed average, minimum and maximum lines can be hidden; colour of your
  choice. About 100 km of history, recorded in READY and not charging, kept across restarts
  (atomic write); "Building history" below 400 m
- **Tyres module**: the car seen from above with each tyre's pressure and temperature, and the status
  at the bottom ("Tyres normal" or "Tyre alert" in orange); with no slot, it fills the square
- **Module without a gauge** (centre *None*, `ClusterModule.INFOS`): up to 6 more pieces of information
  take the place of the gauge, 10 in total. Slots 1-2 stay at the top and 3-4 at the bottom, the centre
  rows (5 to 10) share the rest equally; an empty row disappears and the others grow, with larger
  figures. The first time, range, power, outside temperature and trip distance are filled in. Centre
  slots are kept when you go back to a gauge, and can be reset by the joystick centre press. No style or
  gauge settings here
- **Style**: *Dynamic* (the ring or the arc, and the counting figure) or *Discreet*, for those who
  find scrolling figures distracting: a thin graduated bar, fixed figures under the ticks. Power:
  zero marked, regeneration on the left in blue, power on the right in light grey. Consumption: a
  short regeneration zone on the left, then the scale; an "avg" triangle marks the trip average,
  and the bar is green below it, orange above. Same scales as the dynamic style, same information
  slots; the bar follows over two seconds, without jitter, whatever the refresh rate
- **Live consumption colours** (2.7.2, `ConsumptionColors`, `ConsumptionColorSetting`): an option of
  the common settings, off by default. *Live consumption* slots and the **Consumption** gauge turn
  green, orange or red for a low, medium or high consumption (two thresholds in Wh/km, bounds 50–400,
  at least 5 apart). *Automatic* (default) takes the thirds of the Graph module's history
  (`ClusterHistory`, about 100 km in 200 m slices, net consumption above zero): the most frugal third is
  low, the hungriest high; under 25 slices (5 km), the manual thresholds apply. *Manual*: two handles
  on a coloured bar (`ConsumptionBarView`, 0 to 40 kWh/100 km, 15 and 22 by default). Each colour can be
  changed (`#4CC38A`, `#F0A030`, `#E5534B` by default). On the gauge: the ring and its big figure
  (dynamic style) or the bar (discreet style, instead of green below the trip average); in miles, the
  Wh/mi shown are converted back to Wh/km to find the range. Never when regenerating (the
  regeneration colour) nor below 5 km/h (kW, in white); the Power gauge is not affected. While the
  option is on, a fixed colour on a *Live consumption* slot is ignored (it comes back when the option
  is turned off), and the module editor replaces *Value colour* on such a slot and *Consumption colour*
  on the Consumption gauge with a note pointing to the setting. The palette is read once per slow
  tick and the thresholds are logged when they change
- **Advanced customisation** (#229): a pop-up with an animated preview on the left; tap a slot or
  the gauge to set it, long-press it to move it. Selecting the middle area sets the module (name,
  centre, style, consumption unit) and its centre; a slot only shows its own settings. **The gauge**
  sits at the top, middle or bottom; **up to 4 pieces of information** surround it (two rows of two):
  live power and live consumption first, then the trip counters, profile, drive mode, battery, range,
  temperature, time, altitude, odometer, tyres and the bubbles' other values. Each slot: *Value*,
  *Label + value*, *Icon + value* or *Badge* (profile and mode — the last applied profile, in
  capitals, in the colour of its drive mode), three sizes, full width when the neighbour is free,
  its own icon in *Icon + value* (each piece of information has its default symbol; *Choose…* opens
  the bubbles' catalogue, *Default* goes back), and its own unit (the average in Wh/km, kWh/100 km or km/kWh; the power in kW or horsepower). **Live consumption**
  (`ClusterInfo.LIVE_CONSUMPTION`): the gauge's calculation and refresh rate, in kWh/100 km (default) or Wh/km, negative
  and in the regeneration colour when regenerating; below 5 km/h, the power in kW, signed, in white (no range colour). Labels
  are always in capitals, with a short word for long names (TRIP AVG, OUT TEMP, TRIP DIST…, #268).
  **Value colour**: nine swatches, a custom colour or Default (white, the regeneration colour for
  energy recovered and for a negative live consumption) — only the figure takes it, never "—", not for a badge. **Energy used**:
  *Gross* (default) or *Net*, regeneration subtracted, which can go negative. **Trip cost**: the
  period's energy — *Net* by default here, *Gross* on request — times the average price per kWh of your
  charges over the last 30 days, the figure of the Statistics tab; the AC tariff when there was no charge
  or when Statistics are off. The price (`TripCostPrice`) is kept in memory, and computed again after
  a charge, a Statistics settings change, and every hour. **Average speed** (#329, `ClusterInfo.TRIP_SPEED`):
  distance over the time spent in READY, stops included, in km/h or mph, "—" for the first 200 m. **Time
  since READY** can hide its seconds (#329). **Period** of the trip
  counters (average, distance, average speed, energy used and recovered, cost, time since READY): since READY (default),
  since the central screen came on (several READY sessions add up), or since the last charge (reset
  when a charge is seen, or when the battery gained 2 points between two READY sessions); the label
  stays the same. A row with no information disappears on the cluster and the gauge grows. For the
  gauge: thickness, consumption and regeneration colours, trip-average marker, kW under the
  consumption, consumption under the kW — the options follow the gauge chosen in the preview, which
  reopens on the last one chosen —, and **power gauge in kW or horsepower** (round marks: 25, 50, 100,
  200 hp…). With nothing set, the previous layout: the profile badge at the top, average and
  regeneration at the bottom
- **Units**: the **gauge** unit, Wh/km (default) or kWh/100 km, with one decimal below 100 — the
  ring does not move from one unit to the other, its graduations (0 · 100 · 200 · 500 · 1k · 3k Wh/km,
  or 0 · 10 · 20 · 50 · 100 · 300 kWh/100 km) follow the unit — and, separately, the **trip
  average** unit, in its slot: Wh/km, kWh/100 km or km/kWh (by default, the gauge unit)
- **Tightened power scale**: logarithmic, so the arc moves while driving — 20 kW fill a quarter of it,
  50 kW 44%, 100 kW 63%; on the regeneration side, 10 kW make 36%. Graduations 20 · 50 · 100 · 200 · 320
  and 10 · 30 · 60. The fill stops cleanly at zero, without spilling over to the other side
- **Colours**: orange for consumption, blue for regeneration, whatever the value
- **Common settings** (folded, shared by every profile): max power, the **refresh rate** of power,
  speed and gauge, from 0.1 to 1 s (1 s by default; shorter is more responsive, but the figure moves
  more), and the **animation length**, from 0.2 to 2 s (0.8 s by default). The drive mode and the
  profile are read every 10 s
- **The figure counts** from one value to the next (100, 101… 300) instead of jumping, and the
  gauge glides along, over the animation length set; a change of unit (Wh/km → kW when stationary)
  jumps straight away
- **Trip average**: net energy (regeneration deducted) ÷ distance integrated since entering READY,
  shown from 200 m. It is computed on the spot rather than taken from the Statistics tab, which can
  be turned off
- **While charging**, the **charge module** replaces the gauge on the tabs that have one, as soon as
  a charge is detected, AC or fast: in large type the time left to the limit, below it the level to
  a tenth and the end time, the battery bar with the limit mark, then power, energy and duration.
  The badge's lightning bolt pulses and a highlight runs along the bar up to the limit; when done,
  everything freezes and turns green ("Charge complete"). When unplugged or in READY, the gauge
  comes back
- **Per profile**: at the top of the card, "Settings for:" shows the profiles as chips, with
  multiple selection; the on / off switch and the tab lists apply to all the selected ones, and the
  card follows the active profile. Modules are shared. A new profile starts with the module off
- **Distance**: the general *Distance unit* setting (see *Settings*). In miles, the whole module
  switches: gauge in Wh/mi or kWh/100 mi, average in Wh/mi, kWh/100 mi or mi/kWh
- **Max power** (#165): Auto (the default), 125, 150, 180 or 320 kW. Auto learns from
  the peaks actually reached: the scale goes up as soon as it is exceeded and comes down one step
  after five trips that stayed well below. The ticks stay whole numbers
- **Car keeper**: during pre-conditioning, camping or surveillance, a card shows the countdown, the time left
  and the setpoint (switch on the *Car keeper* page)
- **Put back if it disappears**: at ignition, in READY or when the cluster screen wakes up, the
  module is put back in place if it is gone

### Charging pop-up
An option in *Settings → Interface*, **off by default** since 2.6.10, on every firmware: as soon as a
plug is connected, AC or fast, a full-frame pop-up opens on the head unit (at the start of the charge
before 2.7.3) — and also when the app starts in the middle of a charge. It opens once per plug-in
actually seen, not when the car wakes up already plugged in, and if closed it does not come back when
the charge starts within 5 minutes. Charge status (`0x2140f409`) 5 reads as "Connecting". The plug is
checked every 4 s with the car stopped, 10 s in READY; the log gives the status and the plug signals
outside a charge (`MG4_CHARGE`). It has no countdown: it closes with its cross, when the car goes to READY,
or with the **Charging pop-up** shortcut, which also reopens it (with the option off, the shortcut
says where to turn it on). A charger pause of less than 10 minutes remains the same charge.

- **Left**: the battery to a tenth, the level bar, then the estimated end time in large type and
  the time left to the limit
- **Middle**: the curve of power (blue area) and level (green line) **since the start of the
  charge**, not since the pop-up opened — the app logs the charge in the background, one point every
  5 s (a gap if the screen turns off). The kW axis goes up to the highest power reached, the limit
  is a grey dotted line, and a green dotted line joins the current level to the limit at the end
  time given by the car
- **Right**: power (and the maximum reached), energy added, range gained — the change in the car's
  estimated range since the start —, estimated cost and duration

**Charge limit**: the battery bar works as a slider, from 40 to 100% in steps of 10; the targeted
step turns bold, and the limit goes to the car on release (`BMS_CHRG_TRGT_SOC`, the property the
original screen writes). Below the current level, the pop-up warns that the charge will stop; if the
car hasn't taken the new limit after 20 s, it says so. On the **A9** firmwares (SWI69, SWI131,
SWI132), the limit can only be set when the car allows it, following its own charging app's rule
(battery type read at `0x21704244`, codes 7 and 9): not with an LFP battery (MG4 Standard), which
charges to 100%. The bar then shows the level only, a padlock explains why, and the end time aims
for full.

**Price of this charge**: the cost follows the AC or DC tariff from the Statistics tab; the pencil
opens a keyboard-free editor — − and + buttons, selectable step, cost recalculated live, the old one
struck through. *Default tariff* goes back to the Statistics tariff; the corrected price follows the
charge into the Statistics tab.

**AC charging current** (#215): four buttons under the limit, **6 A · 8 A · 16 A · Max** — the only
steps the car has (`0x2140f40b`, codes 1 to 4), on every firmware; greyed out during a fast charge.
Read back like the limit: refused after 20 s, the previous value comes back.

**Start / stop charging** and **charge port lock**, in the header (`0x2140f412`: 1 start, 2 stop, 3
read as "Preparing…"; `0x2140f413`: 1 locked, 2 unlocked): the buttons say the action ("Stop
charging", "Unlock the port"), hidden with the cable unplugged. Unlocking the port during a charge
stops it, as with the car's own screen. The three are also automation actions.

**Without a charge**, the shortcut still opens the pop-up: "No charge in progress", plugged or
unplugged, the range instead of the end time; the port lock button only with something plugged in.

**Scheduled charging** (2.7.3, `ChargeSchedule`, `ChargePlanWindow`): the car's own schedule — one time
slot, every day, kept and applied by the car, MG4Control closed included. A button in the header shows
it ("22:00 – 06:00", "From 22:00" when charging goes on after the end) and opens a small window: on /
off, start and end on a 24-hour bar from noon to noon (dragged by quarter hours; a tapped time is set to
the minute with − and +), and *Keep charging after the end time*, up to the charge limit. It is a
draft: nothing is written before *Confirm*. Same properties on every firmware:

| Property | Role |
|---|---|
| `0x2140f40d` | 1 = on, 2 = off, 3 = on, and keep charging after the end (0 read as off) |
| `0x2140f40e` / `0x2140f40f` | start: hour, minute |
| `0x2140f410` / `0x2140f411` | end: hour, minute |

The hours are written first, then the switch, as the stock screens do. Plugged in before the start time,
the car waits (status 9, or 7 for 15 s outside the slot): the pop-up says "Waiting to charge", the start
time and the time left, and *Start charging* asks the car to begin now. When the end time comes
before the estimated end of the charge, the pop-up shows "Scheduled stop" and marks it on the curve.

**V2L** (2.7.3, `V2l`, `V2lTracker`): with a V2L adapter plugged in (status 11), the same pop-up opens in
purple. Start / stop (`0x2140f430`, 1 / 2), the battery level to stop at (`0x2140f42f`, codes 1 to 7 =
20 to 80%), on the slider in place of the charge limit, and the port lock; power and energy supplied, battery used,
range that will be kept (`0x2140f42d`), estimated stop time (`0x2140f42b`) and the reason for a stop
(`0x2140f441`, or `0x2140f431` on A9: fault, adapter, overload, overheating, lock). Starting is refused
with a stop level above the battery level, as on the stock screen. V2L needs the car on: the pop-up stays
in READY and closes when the adapter is removed. The adapter used to be counted as a charge; the energy
supplied now counts neither in the statistics nor in the trip consumption. Seen in a car on SWI133:
opening when the adapter is plugged in.

### Settings
Screen organised into **four tabs**:
- **Languages**: French, English, German, Spanish, Italian, Portuguese, Turkish, Polish,
  Norwegian (Bokmål, #239), Czech (#257), Russian and Ukrainian (#307, translated by AI; the car's
  `ua` code maps to `uk`) — on first launch, MG4Control takes the car's language if it is translated
  (pop-ups shown before the app is first opened too), otherwise it asks in a window with twelve large
  tiles, two rows of six
- **Interface**: screen shown at startup, appearance (auto / dark / light), text size (standard /
  large / extra large), **full screen** (status and navigation bars hidden, off by default),
  **pop-up closing delay** (1 to 60 s, 10 by default), **charging pop-up** (off by default),
  **climate area during Android Auto / CarPlay** (off by default), **menu side** (Auto — it follows
  the steering wheel side —, Left or Right), **distance unit** (Auto — the car's —, km or miles,
  for the statistics, the driver display and the information bubbles; the CSV export stays in km),
  **tyre pressure unit** (bar, PSI or kPa — also in the pop-up), **displayed clock offset** (#311,
  −60 to +60 min, off by default: shifts only the "Time" information of the bubbles and the driver
  display; the car's clock, the automations, the Statistics and Car keeper keep the exact time),
  **volume display** (#315, see the shortcuts), **module on the
  driver display** (see above)
- **Advanced**: **Garage mode** (see below), **when the profile applies** (see
  [Applying a Profile](#applying-a-profile)), return to the default profile each time the car
  enters READY (option, off by default; no effect when the profile applies at start-up only), **what AUTO controls**, **keep the A/C off**,
  **set temperature offset** (2.7.2, `SetpointOffset`: −10 to +10 °C, 0 = off by default, shared by all
  profiles and in the settings backup — for firmwares (RXX) that heat less than asked by a constant
  gap; applied once in `MG4Hardware`, where the setpoint is read and written: the car's value minus the
  offset is shown, bounds shifted too, LOW and HIGH staying the car's real limits, and the wanted
  temperature plus the offset is sent; every screen, profiles, pre-conditioning and Car keeper,
  automations, the API and ABRP follow; the car's own climate screen shows the value sent), **phone
  re-detection for Android Auto / CarPlay** (see the shortcuts), **full-screen apps** (see below),
  **hide the stock HVAC panel at start-up** and, once on, **open the MG4Control HVAC pop-up instead
  of the stock panel** (SWI133, SWI68, SWI165, off by default: the stock panel opened by the physical
  climate button or the top bar is dismissed and the pop-up shows instead),
  **emergency shortcut** (hold the
  right joystick's centre click for 5 s: MG4Control opens, even in Garage mode, where it offers to
  turn Garage mode off — `GarageRescueDialog`; on by default,
  through the accessibility service), update check at launch, **update alert on the vehicle
  screen**, **beta channel**, power the car off while keeping the screen on, block driving settings
  above a given speed, **external API** and **Profiles API** (see the dedicated section)
- **Info**: update check (over mobile data, the warning gives the real size of the APK, as given by GitHub), APK cleanup, **data usage** (today, current week, current month, last 30
  days), "About" dialog (app version, firmware, QR codes), **Android settings** button, firmware
  indicator, **settings backup** (below), and a Diagnostic button revealed by 5 taps on the logo — its
  "Save…" offers Downloads/MG4Control, a USB drive or a folder of your choice

#### Settings backup (#269)
*Settings → Info*: **Export…** writes every MG4Control setting to `mg4control-reglages.json`
(Downloads/MG4Control, a USB drive or another folder) — profiles, shortcuts, bubbles, driver display,
automations, custom shortcuts… and, if the box is ticked, the statistics history. Never exported:
ABRP accounts and position consent, Webhook custom shortcuts — on import, the screen keeps its own.
Not exported either, being state or learned by the screen: detected menu side, learned power scale,
brightness readings and weather cache, update state, automation variables, trip and graph history,
added sounds, Car keeper images. **Import…** first shows what the file holds (date, version, firmware, profiles,
automations, custom shortcuts, number of settings), then replaces every setting and restarts the
app (remember to turn the accessibility service back on). Settings only move within a firmware
family — SWI133 · A9 (SWI69, SWI131, SWI173) · SWI132 · old SDK (SWI68, SWI165): a file from another
family is refused; another firmware of the same family adds a line to the summary.

#### Full-screen apps (#248)
*Settings → Advanced*, under the "Android Auto · CarPlay" card, off by default. Choose apps (Waze,
ABRP…) for which the car's **top bar**, **side bar** or both are hidden: for each app, *Normal*,
*Banner*, *Bar* or *All* (the window has a search field, by name or package). Android Auto,
CarPlay, launchers and MG4Control are never offered. Each time the switch is turned on, a warning
says the feature changes an Android setting shared by every app and may conflict with a custom
launcher or another app that also manages full screen. SAIC locks the edge swipe: a hidden bar
stays hidden while the app is in front.

Under the hood: Android 9's `Settings.Global "policy_control"` (`immersive.full`, `.status`,
`.navigation`), shared with [MG4Dash](https://github.com/Skittle6938/MG4Dash) under a **common
rule** written with its developer — the same Kotlin function in both apps (`ImmersivePolicy`).
Each owner keeps what it asked for in its own Global key (`mg4control_immersive`,
`mg4dash_immersive`…), the shared `immersive_managed` key remembers what they wrote, and an owner
only ever removes what nobody claims any more; foreign sections and values are kept. MG4Dash
**1.7.3 beta 24** (versionCode 292) or later is required: with an older version, the option is
paused and MG4Control only removes its own entries. A pass runs at start-up, on every change, and
when MG4Dash is installed, updated or removed. Diagnostic lines: `MG4_IMMERSIF`.

### Pop-ups and windows
Since 2.6.8, everything shown in a window shares the same look: rounded cards, large buttons, and
no more keyboard input.

**On top of the car's screen**, whatever app is running:

| Item | Layout |
|---|---|
| Profile picker | Full frame: one card per profile (drive mode in colour, current profile marked "Active", a star and a "DEFAULT" badge on the default one), brightness (Night / Medium / Day and a slider), Open MG4Control, Car keeper, Power the car off |
| HVAC pop-up | Full frame: heating, temperature and fan speed on the joystick, AUTO and its airflow, A/C, ECO and recirculation |
| Quick settings pop-up | Full frame: the chosen tiles, the values of the tapped tile in a bubble attached to it |
| Car keeper | Start window (Now / At a set time for pre-conditioning, dog mode, camping, surveillance), then a full-screen photo scene for the mode, with the windows *Temperature*, *Cycles* and *Stop* |
| Charging pop-up | Full frame: level and charge limit, curve since the start, end time, power, energy, range gained, cost, duration; AC current, start / stop, port lock, scheduled charging. In purple with a V2L adapter: energy supplied, stop level, range kept |
| Tyre pressure pop-up | 760 dp card: the car from above, pressure, temperature and status of each tyre, unit in the header |
| Car keeper end summary | Consumption tiles (energy, average, battery, duration) and, after camera events, their chips and list with *Open* the camera app |
| Automation confirmation | Banner at the bottom of the screen: reading, threshold, proposed profile, NO / YES — or the Yes / No question of one of your automations |
| Update available | Banner: versions, Later / Skip this version / Install update |
| Vehicle power-off | Banner: Cancel / Power off — or "Cannot power off" outside P |

The picker and the HVAC pop-up are driven with the **steering wheel's right joystick**
(accessibility service required); a hint in their header recalls the gestures, or warns that the
joystick is inactive. A banner neither hides nor dims anything: whatever is touched elsewhere goes to
the app underneath. Everything closes by itself after the **pop-up delay** (*Settings → Interface*),
except the charging pop-up, which stays until its cross or READY; on a banner, the countdown is
written on the button that means "no" — the one the delay triggers.

The **shortcut that opens a pop-up closes it**: a second press closes the profile picker just like
the end of the delay (in a Bluetooth conflict, the first profile offered is applied), and the HVAC
and charging pop-ups likewise. When that shortcut is a long press on a right-joystick key, a short press on that
key still navigates — on release —, and a press held up to the threshold closes the window without
navigating: on the HVAC pop-up, closing changes neither the temperature nor the fan speed.

The **profile picker opens on the active profile**: the joystick starts from its card, and the row
scrolls to show it when it is beyond the fifth profile. In a Bluetooth conflict, it starts from the
first card, the one the delay applies.

**Default profile star** (#313): each card has a star in its top-right corner, filled on the default
profile. Tapping an empty star makes that profile the default **without applying it**: the picker stays
open, its delay starts over and a message confirms. By touch only — no joystick gesture changes the
default profile.

**Inside the app**:
- **confirmations** all look alike — an icon, a title, a text, one or two buttons — and their
  colour tells the nature of the action: blue for an ordinary action, orange for a warning, red for
  whatever deletes or powers off;
- an **app** or a **profile** is picked from a scrolling grid of tiles;
- an **advanced shortcut** is edited in two side-by-side lists;
- the **times** and the **tariff** of a charge (Statistics tab), like the **price** of the charge in
  progress (charging pop-up), are set with − and + buttons, without a keyboard — the car's one covers half the screen. Minutes go in steps of five, the
  tariff step is selectable, and holding a button repeats the step.

### Garage mode
A single switch puts MG4Control **fully to sleep**, without uninstalling or reconfiguring
anything. It answers a concrete case: leaving the car at a workshop without a technician seeing
settings change on their own at ignition, or a steering-wheel button doing something unexpected.

What the mode suspends are the **autonomous** behaviours — the ones nobody asked for at that
moment:

| Suspended | Detail |
|---|---|
| Classic shortcuts | The key goes back to the launcher |
| Advanced shortcuts | Claimed keys are **released**: the accessibility service consumes nothing |
| Profile at startup, at ignition and at READY | Bluetooth resolution included |
| Temperature automations | Profile and climate alike |
| Media when leaving the car | |
| My automations | No rule runs, even started from a key |
| Floating buttons | Removed from the screen as soon as it is turned on |
| Driver display | Modules removed from the cluster |
| External API | Third-party commands are refused |
| Update alert on the vehicle screen | |

What it does not touch: the app itself. Opening MG4Control and applying a profile by hand still
works — that is a user action, not a behaviour observable by someone who is only driving.

**Nothing is erased.** Switching it back off restores everything as it was: profiles, shortcuts
and automations.

The persistent notification reads "Garage mode — asleep" while it is on: without that marker, a
forgotten mode would show up as "nothing works any more" with no explanation whatsoever.

> ℹ️ **Note**
>
> Garage mode **replaces** the old "the default profile is applied automatically at launch"
> switch, of which it is the complete version. Anyone who had unchecked it is carried over into
> Garage mode on first launch: stopping the app from acting was the intent.

### Update alert on the vehicle screen
An update is no longer found only by opening MG4Control: a banner appears **at the bottom of the
screen, over the infotainment**, like the profile confirmation one, showing the installed version
against the new one. Four choices:

| Button | Effect |
|---|---|
| **Install update** | Opens MG4Control on the usual update dialog, without repeating the network request |
| **Skip this version** | That version is no longer offered, here or at app launch |
| **Later** | Closes the banner: nothing is remembered, the alert will come back |
| **Stop telling me** | Turns this banner off. The dialog at MG4Control launch stays |

With no answer, the banner closes by itself after the pop-up delay, which means "later". It neither
dims nor blocks anything: the rest of the screen stays usable.

Four safeguards, because nobody triggers this path:
- the check runs **20 s after ignition** — at the moment itself the car's data link is not up yet;
- **six hours minimum** between network requests, the car being on a data plan;
- **nothing shows while driving** (same lock as the profile picker);
- a version already offered is not offered again in the same session — and it is only marked as
  offered if the banner **actually appeared**.

The long-standing "check for updates at launch" switch also turns this banner off: it is a setting
users read as global, and it is.

**Release notes in the app's language** (#191): the GitHub release carries the English text, then
one folded section per language, opened by an invisible `<!-- lang:xx -->` marker. The app only
shows the section of its language, and English when that language has no section.

**Direct install**: once the APK is downloaded and its signature checked, MG4Control installs it
itself — no more trip through the Downloads folder or the Android installer —, through a
`PackageInstaller` session with the internal `INSTALL_INTERNAL` flag, as DiAuto-MG4 does. The app
then restarts by itself and reopens if it was on screen. An older version is refused; if the install
fails, a message says so and the old path is still available.

### Profiles
- Profiles in a **three-column grid**, with apply, set as default, edit and delete; the applied
  profile is marked "Active" straight away
- **⋮ menu on each card**: *Duplicate* ("<name> Copy", placed right after the original, settings
  copied without the paired phone), *Rename* and *Delete*
- **Profile order**: a long press on a card lifts it; drag it into place, in all four directions
  (the grid scrolls by itself near its edges, a banner shows the position) and the order is saved on release.
  This order is the picker's, the "Profile cycle" page buttons' and the default cycle's; in a
  Bluetooth conflict it is the priority — the first of the conflicting profiles is applied when the
  delay runs out
- **Full-screen editor** organised into three categories: Driving, Safety, Comfort
- **One switch per category**, at the top of each tab: switched off, the tab folds away and the
  profile writes nothing there — a profile can cover safety only, or comfort only. At least one is
  needed to save; existing profiles keep their three categories on
- The profile name and the "default profile" setting stay visible across the three tabs
- **Regeneration unchanged**: a switch on the Regeneration section of the Driving tab; when off,
  the profile touches neither the regeneration level nor one-pedal driving, the level buttons grey
  out, and both the list and the picker show it ("Regen unchanged"). Existing profiles keep their
  regeneration
- Heated steering wheel and seats have an **apply** switch: unchecked, the profile leaves the
  setting alone instead of turning it off. On SWI69, SWI131, SWI132 and SWI173, a profile never saved
  with these settings in view counts as unchecked (`heatChosen`)
- **Automatic high beam**: same switch, unchecked by default — existing profiles leave it alone
- **Air conditioning**: an optional block in the Comfort tab, unchecked by default, carrying the
  Dashboard's own controls — on/off, A/C, auto fan, setpoint, fan speed, recirculation, defrosters,
  plus **ECO** and the **airflow in AUTO** (On / Off / Unchanged and Low / Medium / High /
  Unchanged; existing profiles leave them alone)
- **Per profile too**: the floating buttons and the driver display settings

#### The profile's climate block
Unchecked, the profile does not touch the climate: that is the long-standing behaviour, and the
one every stored profile keeps. Checked, it applies what it carries at startup, at ignition, and
on every manual application.

Three rules apply, and they come from the vehicle rather than the interface:

| Rule | Consequence |
|---|---|
| Climate off | Nothing else is written — a setpoint sent to a stopped climate turns it back on with some firmwares |
| AUTO mode | Neither the fan speed nor the air direction (face, feet, front windscreen) is applied: setting them would leave auto mode (#314). The editor greys them out, with a note, and the fan value reads "Auto"; the rear defrost and the recirculation are still applied |
| "Unchanged" | Recirculation and defrosters are left alone — without that value, a profile that says nothing about them would turn them off |

The sliders are bounded for input (15–33 °C, 1–11), but the **real** limits are read from the
vehicle when applying and the setpoint is clamped to them: they differ between A9 and the other
firmwares.

> ℹ️ **Note**
>
> **The profile wins over the A/C automation.** If the profile applied since the app started
> carries a climate block, the temperature automation does nothing and logs it. Without this rule
> both would write over each other at ignition, in an order nothing guarantees. At start-up, when a
> saved profile sets the climate, the automation waits for the start-up profile to be applied —
> about ten seconds at most — before deciding: the previous trip's profile does not count. When the
> profile applies at READY only, the automation waits for READY instead.

### Unknown firmware (UNKNOWN)
- Warning window at startup when the firmware is not recognised, showing the version read from the
  car
- The user can close the app or continue
- "Continue" opens *Settings → Info* directly, where the firmware chips are tappable to force a
  compatibility mode
- The forced choice is persisted in SharedPreferences, survives app restarts and applies from
  start-up, service included
- Distributor firmwares are recognised on their own: **DBI68 = SWI68**, **DBI133 = SWI133** (the
  Turkish DBI68 firmware was validated thanks to **sensoyg**)

---

## Compatibility

| Item | Value |
|------|-------|
| Target vehicle | MG4 Electric (SAIC) |
| OS | Android Automotive 9+ (API 28+) |
| SoC | SAIC MT2712 |
| Screen resolution | 1920 × 720 (forced landscape) |
| Firmware SWI133 | Compatible ✅ |
| Firmware SWI131 | Compatible ✅ |
| Firmware SWI132 | Compatible ✅ |
| Firmware SWI68 | Compatible ✅ |
| Firmware SWI69 | Compatible ✅ |
| Firmware SWI165 | Compatible ✅ |
| Firmware DBI68 (distributor) | Recognised as SWI68 ✅ |
| Firmware DBI133 (distributor) | Recognised as SWI133 |
| Firmware SWI173 (Asian market) | Recognised as SWI131 (#175) |
| UNKNOWN firmware | Forced SWI133/SWI132/SWI68/SWI69/SWI131/SWI165 mode available ⚠️ |

The driver display module needs SAIC's cluster app: SWI133, SWI68, SWI165, and any other firmware
that has it (#231; see
[Driver display](#driver-display)). The charging pop-up works everywhere; on the A9 firmwares, its
charge limit can only be set when the battery allows it (not with LFP — see
[Charging pop-up](#charging-pop-up)). The Track mode shortcut only shows where the car's maintenance
app includes it (seen on SWI133 and SWI68). Settings backups only move within a firmware family.

---

## Architecture

### Overview

```
┌──────────────────────────────────────────────────────┐
│                      UI LAYER                         │
│  MainActivity ─── NavController ─── Fragment Host    │
│  ┌─────────────┐  ┌──────────────┐  ┌─────────────┐ │
│  │  Dashboard  │  │   Profiles   │  │  Settings   │ │
│  └─────────────┘  └──────────────┘  └─────────────┘ │
└──────────────────────────────────────────────────────┘
                         │
┌──────────────────────────────────────────────────────┐
│                  BUSINESS LOGIC                       │
│  ProfileManager  ─  ProfileApplier  ─  FirmwareInfo  │
└──────────────────────────────────────────────────────┘
                         │
┌──────────────────────────────────────────────────────┐
│           HARDWARE ABSTRACTION (MG4Hardware)          │
│  Katman1 (Car API) → Katman2 (Binder) → Katman4      │
│                      (ADAS / SWI133 / SWI68)          │
└──────────────────────────────────────────────────────┘
                         │
┌──────────────────────────────────────────────────────┐
│               SYSTEM SERVICES & BOOT                  │
│       MG4ControlService  ─────  BootReceiver         │
└──────────────────────────────────────────────────────┘
```

### Startup Sequence

```
Vehicle boot
       │
       ▼
BootReceiver.onReceive()
       │
       ▼
MG4ControlService.onCreate()
  └─ MG4Hardware.init()
  └─ Katman1 / Katman4 service discovery
  └─ Apply default profile (unless Garage mode, or READY only)
       │
       ▼
MainActivity (UI)
  └─ Firmware detection (SWI133 / SWI68)
  └─ Top bar setup
  └─ Navigate to DashboardFragment
```

---

## Project Structure

```
MG4Control/
├── app/src/main/
│   ├── java/com/mg4/control/
│   │   ├── MG4App.kt                  # Application — night mode, locale, crash log
│   │   ├── MainActivity.kt            # Main activity, top bar, navigation
│   │   │
│   │   ├── model/
│   │   │   ├── DrivingProfile.kt      # Profile data model
│   │   │   ├── DriveMode.kt           # Drive mode enum (ECO/NORMAL/SPORT/SNOW/CUSTOM)
│   │   │   ├── RegenLevel.kt          # Regen level enum + default shortcut cycle order
│   │   │   ├── StatsTracker.kt        # Statistics: trips and charges (pure state machine, tested)
│   │   │   ├── StatsSummary.kt        # Statistics: aggregates of a period (cost, consumption)
│   │   │   ├── PowerIntegrator.kt     # Energy from voltage × current (firmwares without counters)
│   │   │   ├── ClusterGauge.kt        # Driver display: gauge scales, square placement, trip average
│   │   │   ├── ClusterLayout.kt       # Driver display: layout (gauge + 4 slots, or 10 slots), information, trip cost, units
│   │   │   ├── ClusterModules.kt      # Driver display: module library, tab lists, next-module rank
│   │   │   ├── ClusterPress.kt        # Driver display: joystick centre press, reset targets
│   │   │   ├── ClusterJoystick.kt     # Right joystick: module changes, keys left to the car
│   │   │   ├── ClusterHistory.kt      # Graph module: 200 m slices, axis and bars
│   │   │   ├── SmoothCurve.kt         # Monotone smoothing of the graph line
│   │   │   ├── TripPeriod.kt          # Trip counters: since READY, start-up or last charge
│   │   │   ├── ClockOffset.kt         # Displayed clock offset (#311)
│   │   │   ├── ConsumptionColors.kt   # Driver display: low / medium / high consumption thresholds and colours
│   │   │   ├── MG4LinkYield.kt        # Driver display: CLUSTER_YIELD requests to MG4Link, MG4Play, MG4Radio and MG4Dash, repeat, versions (#327)
│   │   │   ├── SetpointOffset.kt      # Set temperature offset sent to the car
│   │   │   ├── VolumeDisplay.kt       # Volume display: pill or none, display time (#315)
│   │   │   ├── VolumeTarget.kt        # Volume + / -: which sound is being played
│   │   │   ├── TyrePressure.kt        # Tyres: units, status codes, display
│   │   │   ├── TurnSignal.kt          # Turn signal values for automations
│   │   │   ├── AppToggle.kt           # Which shortcuts toggle back to the previous screen
│   │   │   ├── BubbleIcon.kt          # Icon bubbles: content, icon resolved
│   │   │   ├── BubbleInfo.kt          # Information bubbles: values offered and their formatting
│   │   │   ├── ClusterTab.kt          # Driver display: the cluster's tabs
│   │   │   ├── ChargeModule.kt        # Cluster charge module: target, time left, energy
│   │   │   ├── ChargePopupModel.kt    # Charging pop-up: limit, curve scale, charge log
│   │   │   ├── ChargeSchedule.kt      # Scheduled charging: codes, write order, wait, stop before the limit
│   │   │   ├── V2l.kt                 # V2L: codes, stop level, reasons, session of one plug-in
│   │   │   ├── RearCollision.kt       # Rear collision warning: codes, equipment rule (#334)
│   │   │   ├── LaneWarnings.kt        # Lane departure sound and vibration: where offered, codes (#345)
│   │   │   ├── KeeperImages.kt       # Car keeper: modes, rules and framing of imported images
│   │   │   ├── KeeperModes.kt         # Car keeper: settings per mode, advanced climate (surveillance included)
│   │   │   ├── KeeperEnergy.kt        # Car keeper: energy, average power, battery text
│   │   │   ├── DashcamEvents.kt       # Camera app events: table, labels, deterrent alert
│   │   │   ├── PreClimatePlan.kt      # Car keeper: cycles, endings, climate snapshot and restore
│   │   │   ├── HeatEquipment.kt       # Heated seats and wheel: rules of the stock climate screens
│   │   │   ├── FloatingButtons.kt     # Floating buttons: list, sizes, position (+ FloatingSet, FloatingButtonStyle)
│   │   │   ├── CustomShortcut.kt      # Custom shortcuts: types, validation, refused targets
│   │   │   ├── SoundAutomationRules.kt # Sounds: moments, audio source to restore
│   │   │   ├── PowerScale.kt          # Driver display: learned power scale
│   │   │   ├── Projection.kt          # Android Auto / CarPlay: which phone, which app
│   │   │   ├── UsbPhone.kt            # Phone on USB: Apple / Android / AOAP, timing rules (#251)
│   │   │   ├── ImmersivePolicy.kt     # Full-screen apps: common rule with MG4Dash for policy_control (#248)
│   │   │   ├── ImmersiveCleanup.kt    # Full-screen apps: removes only our entries in front of an old MG4Dash
│   │   │   ├── ChargeEnergyLearning.kt # Charge energy: table learnt per 1% band, source kept
│   │   │   ├── TripSegments.kt        # Trip split by profile, "Mixed", a profile's share
│   │   │   ├── TripCurve.kt           # Trip graph: recorded points, bars chosen when drawing
│   │   │   ├── StatsCsv.kt            # CSV export: trips, charges, stretches per profile
│   │   │   ├── QuickSettings.kt       # Quick settings pop-up: chosen tiles
│   │   │   ├── DashcamRemoteModel.kt  # Camera app: contract, detection, REC clock, space on the drive
│   │   │   ├── AbrpTelemetry.kt       # ABRP: reading sent and cadence
│   │   │   ├── BubbleColors.kt        # Floating buttons: colour swatches, text contrast
│   │   │   ├── BubbleStyle.kt         # Floating buttons and bars: common style, or their own
│   │   │   ├── FloatingBar.kt         # Floating bars: items, size, fit; position per app (FloatingPlaces)
│   │   │   ├── FloatingMerge.kt       # A bubble that becomes a bar, and back; order of the list
│   │   │   ├── ShowApps.kt            # "Show in": rules and list of apps
│   │   │   ├── PowerSmoother.kt       # Car keeper: smoothed power drawn from the battery
│   │   │   ├── CustomRule.kt          # My automations: model (+ CustomRuleLogic, CustomRuleText, CustomRuleTemplates)
│   │   │   └── ProfileBackup.kt       # Vehicle backup format
│   │   │
│   │   ├── profile/
│   │   │   ├── ActiveProfile.kt       # Last applied profile (profile-scoped shortcuts)
│   │   │   ├── SpeedAlertWatch.kt     # Speed alerts watched after a profile (SWI133)
│   │   │   ├── ProfileManager.kt      # Profile CRUD (SharedPreferences + Gson)
│   │   │   ├── ProfileApplier.kt      # Applies settings to the vehicle (async)
│   │   │   ├── ProfileTriggers.kt     # When the profile applies: start-up, ignition, actual READY
│   │   │   └── ProfileBackupManager.kt# Backup / restore in vehicle storage
│   │   │
│   │   ├── hardware/
│   │   │   ├── MG4Hardware.kt         # Hardware abstraction (4 layers)
│   │   │   ├── SaicVoice.kt           # The car's voice (SAIC engine com.saicmotor.voicetts)
│   │   │   ├── StatsCollector.kt      # Statistics readings (only when turned on)
│   │   │   ├── ClusterTabReader.kt    # Tab shown on the cluster
│   │   │   ├── SwcFocus.kt            # What the right joystick controls (media, driver display, climate)
│   │   │   ├── BatteryTypeConfig.kt   # Battery type (A9): charge limit adjustable or not
│   │   │   ├── ChargeProbe.kt         # Charging diagnostic probe (MG4_CHARGE log)
│   │   │   ├── DriverSide.kt          # Steering wheel side read from the car (menu side)
│   │   │   ├── HeatEquipmentReader.kt # Heated seats and wheel declared by the car
│   │   │   ├── RearCollisionEquipment.kt # Rear collision warning declared by the car
│   │   │   ├── UsbPhoneKick.kt        # Phone re-detection: USB announcement and port reset (#251)
│   │   │   ├── TyreProbe.kt           # Tyre pressure, temperature and status readings
│   │   │   └── VehicleWriteGate.kt    # Speed lock, enforced inside the write primitives
│   │   │
│   │   ├── backup/
│   │   │   ├── SettingsBackup.kt      # Settings export / import, exclusions, firmware family (#269)
│   │   │   └── AppRestart.kt          # Restart after an import
│   │   │
│   │   ├── stats/
│   │   │   ├── StatsStore.kt          # Statistics history: file, purged on read
│   │   │   ├── TripCostPrice.kt       # Trip cost: average price per kWh over 30 days, kept in memory
│   │   │   └── StatsExport.kt         # Writing exports: Downloads, USB drive, chosen folder
│   │   │
│   │   ├── accessibility/
│   │   │   ├── KeyCaptureService.kt   # Accessibility service — sees keys before the launcher
│   │   │   ├── AccessibilityServiceList.kt # Is the service enabled? (long and short name forms)
│   │   │   └── AdvancedShortcuts.kt   # Storage for (key, press type) → action
│   │   │
│   │   ├── shortcut/
│   │   │   ├── RegenCycle.kt          # User-composed regeneration cycle sequence
│   │   │   ├── DriveModeCycle.kt      # Modes kept in the drive mode cycle
│   │   │   ├── OnePedalReturn.kt      # One Pedal second press: "As before" or a fixed level
│   │   │   └── ShortcutAction.kt      # Action catalogue, shared by both systems
│   │   │
│   │   ├── bluetooth/
│   │   │   └── BluetoothProfileManager.kt # Profile applied when a device connects
│   │   │
│   │   ├── api/
│   │   │   ├── ExternalApi.kt         # External API contract (actions, keys, locks)
│   │   │   ├── ExternalApiReceiver.kt # Third-party intent reception
│   │   │   ├── StateProvider.kt       # State reading (ContentProvider)
│   │   │   ├── ProfilesProvider.kt    # Profiles API: read and apply profiles (ContentProvider)
│   │   │   └── ProfileApiAccess.kt    # Profiles API: apps allowed or denied, signature
│   │   │
│   │   ├── automation/
│   │   │   ├── AutomationSettings.kt        # Profile from temperature
│   │   │   ├── AutomationDecision.kt        # Pure decision (testable off-device)
│   │   │   ├── ClimateAutomationSettings.kt # A/C triggering
│   │   │   ├── SoundAutomation.kt           # Sounds: playback, volume and audio source given back
│   │   │   ├── SoundAutomationSettings.kt   # Sounds: files, moments, profiles
│   │   │   ├── CustomRules.kt              # My automations: engine, readings, triggers
│   │   │   ├── CustomRuleStore.kt          # My automations: saved rules (30 at most)
│   │   │   ├── RuleServices.kt             # My automations: writes, Android, position
│   │   │   ├── AbrpStore.kt                # ABRP accounts, API key, template file import
│   │   │   ├── AbrpStream.kt               # Continuous sending to ABRP (cadence, summarised log)
│   │   │   ├── AcKeepOff.kt                # Keep the A/C off when the setpoint changes
│   │   │   ├── TurnSignalWatcher.kt        # Turn signal read every 250 ms while a rule uses it
│   │   │   └── ClimateAutomationDecision.kt
│   │   │
│   │   ├── ui/
│   │   │   ├── DashboardFragment.kt   # Main screen (3 sub-tabs)
│   │   │   ├── ProfileFragment.kt     # Profile list
│   │   │   ├── ProfileEditFragment.kt # Full-screen editor (3 sub-tabs)
│   │   │   ├── SettingsFragment.kt    # Settings (4 sub-tabs)
│   │   │   ├── ShortcutsFragment.kt   # Shortcuts: hardware buttons and setting pages
│   │   │   ├── AutomationFragment.kt  # Automations
│   │   │   ├── WheelButtonsPage.kt    # Hardware buttons: one card per key, Short / Long / Double
│   │   │   ├── QuickSettingsPage.kt   # Quick settings page: choice and order of the tiles
│   │   │   ├── CustomRulesPage.kt     # My automations: list, history, variables, places
│   │   │   ├── AbrpDialogs.kt         # ABRP accounts: list, account window, template file
│   │   │   ├── DashcamUi.kt           # Texts of the camera app's USB drive test
│   │   │   ├── FlowRow.kt             # Wrapping row (Quick settings chips, ABRP)
│   │   │   ├── CustomRuleEditFragment.kt # When / And if / Then editor (single column)
│   │   │   ├── Assistant.kt           # The editor's step window (Back, path, large window)
│   │   │   ├── RuleValueDialogs.kt    # A rule's values, without a keyboard
│   │   │   ├── TripCurveView.kt       # A trip's consumption graph
│   │   │   ├── ExportDialog.kt        # Destination of an export (+ ImportDialog)
│   │   │   ├── BubbleColorViews.kt    # Bubble colour: swatches and hue picker
│   │   │   ├── FloatingButtonsPage.kt # Floating buttons page, two columns (+ FloatingRows, FloatingButtonEditor, FloatingBarEditor)
│   │   │   ├── StatsFragment.kt       # Statistics (3 sub-tabs)
│   │   │   ├── ProfileAdapter.kt      # Profile RecyclerView adapter
│   │   │   ├── KeeperScene.kt        # Car keeper: what the screen and the framing preview share
│   │   │   ├── KeeperImagesCard.kt   # Car keeper: images card (+ KeeperImportDialog, KeeperFramingDialog)
│   │   │   ├── widget/KeeperEffectView.kt # Car keeper: base of the animations (KeeperAirView, KeeperNightView, KeeperWatchView)
│   │   │   ├── AppDialog.kt           # App windows: confirmation, choice grid, lists, − / + buttons
│   │   │   ├── WebhookAskDialog.kt    # Custom shortcut: value asked before a webhook is sent
│   │   │   ├── GarageRescueDialog.kt  # Emergency shortcut in Garage mode: turn it off?
│   │   │   ├── ImmersiveAppsDialog.kt # Full-screen apps: Normal / Banner / Bar / All per app
│   │   │   ├── RestoreProfilesDialog.kt # "Restore profiles?" — lists the profiles found
│   │   │   ├── StatsDialogs.kt        # Complete a charge, fix a tariff (no keyboard)
│   │   │   ├── ClusterSettingsPreview.kt # Driver display preview in the settings (simulated trip)
│   │   │   ├── ClusterLayoutEditor.kt # Driver display: advanced customisation (preview, slots, drag and drop)
│   │   │   ├── widget/ClusterBlocks.kt # Driver display: values of the information slots
│   │   │   ├── InfoIcons.kt           # Information icons (slots and bubbles)
│   │   │   ├── ShortcutIcons.kt       # Action icons of the action picker
│   │   │   ├── BubbleIcons.kt         # Icon bubbles: app icons, symbol picker (+ BubbleSymbols)
│   │   │   ├── ShowAppsDialog.kt      # "Show in": the apps where a bubble or a bar shows
│   │   │   ├── widget/ClusterGraphs.kt # Graph module drawing
│   │   │   ├── widget/TyreCarView.kt  # The car seen from above (tyre pop-up and module)
│   │   │   ├── RuleLaunchers.kt       # My automations: what starts an on-demand rule
│   │   │   ├── widget/ClusterGaugeView.kt # Driver display module (ring, arc or discreet bar; charge)
│   │   │   ├── widget/ConsumptionBarView.kt # Consumption colours: the two-handle bar
│   │   │   ├── widget/ChargeCurveView.kt # Charging pop-up curve
│   │   │   ├── widget/ChargeLimitSliderView.kt # Battery bar, charge-limit slider
│   │   │   ├── widget/ChargeScheduleBarView.kt # Scheduled charging: the 24-hour bar and its handles
│   │   │   ├── widget/SegmentSwitch.kt # "No | Yes" segmented switch
│   │   │   └── widget/RailButton.kt   # Menu entries and sub-tab pills
│   │   │
│   │   ├── service/
│   │   │   ├── MG4ControlService.kt   # Foreground service (boot, shortcuts, external API)
│   │   │   ├── OverlayKit.kt          # Base of pop-ups and banners: scale, backgrounds, room on screen
│   │   │   ├── OverlayNavigation.kt   # Right-joystick navigation inside a pop-up
│   │   │   ├── ProfilePickerOverlay.kt# Profile picker (full-frame pop-up)
│   │   │   ├── HvacPopupOverlay.kt    # HVAC pop-up (+ HvacPopupSkin.kt, its painting)
│   │   │   ├── ProfileConfirmOverlay.kt # YES/NO banner for automations
│   │   │   ├── VehiclePowerOffOverlay.kt # Power-off confirmation banner
│   │   │   ├── UpdateOverlay.kt      # "Update available" banner on the vehicle screen
│   │   │   ├── ChargeMonitor.kt       # Background charge tracking (pop-up and statistics)
│   │   │   ├── ChargePopupOverlay.kt  # Charging pop-up (full frame), V2L included
│   │   │   ├── ChargePlanWindow.kt    # Charging pop-up: the "Scheduled charging" window
│   │   │   ├── PreClimate.kt          # Car keeper: program, locking, stops (+ window and follow-up screen)
│   │   │   ├── DashcamRemote.kt       # Surveillance: camera app START / STOP, REC state, drive test
│   │   │   ├── KeeperEventsPopup.kt   # Car keeper: end summary, camera events
│   │   │   ├── FloatingButtonsOverlay.kt # Bubbles and bars on top of every app (+ FloatingBarView, FloatingButtonState, FloatingHalo)
│   │   │   ├── BarCells.kt            # Information in a floating bar: cell of fixed width
│   │   │   ├── InfoTexts.kt           # Text of an information (bubbles and bars), longest possible values
│   │   │   ├── CustomShortcutRunner.kt # Runs a custom shortcut
│   │   │   ├── QuickSettingsOverlay.kt # Quick settings pop-up (+ QuickTiles, reading and writing the tiles)
│   │   │   ├── VehicleCommands.kt     # Writes shared by the external API and the automations
│   │   │   ├── ProjectionShortcut.kt  # Android Auto / CarPlay shortcut (+ ProjectionHvacZone, climate area)
│   │   │   ├── ProjectionKick.kt      # Phone re-detection at start-up, wake-up and from the shortcut (#251)
│   │   │   ├── ImmersiveApps.kt       # Full-screen apps: choice, passes, watching MG4Dash (#248)
│   │   │   ├── TyrePopupOverlay.kt    # Tyre pressure pop-up
│   │   │   ├── TripMeter.kt           # Trip counters since start-up and since the last charge
│   │   │   ├── VolumeOverlay.kt       # Volume pill at the top of the screen
│   │   │   ├── AppToggleRunner.kt     # Back to the previous screen when the app is already in front
│   │   │   ├── CentralTasks.kt        # App in front and recent tasks on the central screen, without the cluster app
│   │   │   ├── SaicHvacPanel.kt       # Stock HVAC panel: dismissal and replacement by the pop-up
│   │   │   └── ClusterModuleOverlay.kt # Module window on the cluster display, readings and tab
│   │   │
│   │   ├── receiver/
│   │   │   ├── BootReceiver.kt        # System boot receiver
│   │   │   └── PackageReplacedReceiver.kt # Restart after an update
│   │   │
│   │   ├── util/
│   │   │   ├── FirmwareInfo.kt        # Firmware detection + forced mode
│   │   │   ├── ClusterModuleSettings.kt # Driver display: on/off, module per tab, style, layout, units, refresh, animation
│   │   │   ├── RemovedShortcuts.kt    # Frees the wheel buttons that used "Next module", message at launch
│   │   │   ├── DistanceSetting.kt     # General distance unit: Auto / km / miles
│   │   │   ├── ClockOffsetSetting.kt  # Displayed clock offset, stored in minutes
│   │   │   ├── ConsumptionColorSetting.kt # Consumption colours: on/off, Automatic / Manual, thresholds, colours
│   │   │   ├── MG4LinkPage.kt         # MG4Link: installed version, Android Auto session, the tab's page switch
│   │   │   ├── SetpointOffsetSetting.kt # Set temperature offset, in degrees
│   │   │   ├── VolumeDisplaySetting.kt # Volume display: choice and display time
│   │   │   ├── ClimateAutoScope.kt    # What AUTO controls: recirculation left to the car or kept
│   │   │   ├── ChargePopupSettings.kt # Charging pop-up: on or off
│   │   │   ├── AndroidSettings.kt     # Opens the Android settings (button and shortcut)
│   │   │   ├── TrackMode.kt           # Track mode: available on this car? open it
│   │   │   ├── TyreUnitSetting.kt     # Tyre pressure unit shared by the pop-up, bubbles and cluster
│   │   │   ├── ClusterHistoryStore.kt # Graph module history file (atomic write)
│   │   │   ├── FloatingButtonSettings.kt # Floating buttons, per profile (+ FloatingProfiles)
│   │   │   ├── CustomShortcutSettings.kt # Saved custom shortcuts
│   │   │   ├── KeeperImageStore.kt   # Car keeper: reading, copy and settings of imported images
│   │   │   ├── PreClimateSettings.kt  # Car keeper: page settings and last choices
│   │   │   ├── GarageMode.kt          # Garage mode — puts every automatism to sleep
│   │   │   ├── NavSide.kt             # Menu side: Auto / Left / Right
│   │   │   ├── ButtonLines.kt         # Button labels on two lines, otherwise "…"
│   │   │   ├── FirmwareHelper.kt      # Full firmware version string reader (async)
│   │   │   ├── LocaleHelper.kt        # Language management (12 languages) and text size
│   │   │   ├── ScreenOff.kt           # Central screen off / on: the stock command, state announced by the car
│   │   │   ├── DashcamApp.kt          # Car keeper: controllable camera apps and the chosen one, outdated or missing
│   │   │   ├── ThemeHelper.kt         # Auto / dark / light theme
│   │   │   └── DataUsage.kt           # Data usage (Ethernet interface)
│   │   │
│   │   ├── update/
│   │   │   ├── UpdateChecker.kt       # GitHub release check (stable and beta)
│   │   │   ├── UpdateDialogManager.kt # Update dialog + DownloadManager
│   │   │   ├── UpdateNotifier.kt     # When to announce an update on the vehicle screen
│   │   │   ├── UpdateInfo.kt          # Description of an available version
│   │   │   ├── ApkSecurity.kt         # Signature check of the downloaded APK
│   │   │   ├── SilentInstaller.kt     # Install without confirmation (PackageInstaller session)
│   │   │   ├── InstallResultReceiver.kt # Install result
│   │   │   └── ApkCleanup.kt          # Old APK cleanup
│   │   │
│   │   └── debug/
│   │       ├── AppLogger.kt           # In-memory log ring buffer
│   │       └── CrashLogger.kt         # Crash trace written to disk
│   │
│   ├── res/
│   │   ├── layout/                    # Screens, dialogs and list items
│   │   ├── navigation/nav_graph.xml   # Dashboard → Profiles / Settings / Shortcuts / …
│   │   ├── values/strings.xml         # French strings (+ values-en, -de, -es, -it, -pt, -tr, -pl, -nb, -cs, -ru, -uk)
│   │   ├── values/colors.xml          # Light palette
│   │   └── values-night/colors.xml    # Dark palette (same token names)
│   │
│   └── AndroidManifest.xml
│
└── mockup/
    └── index.html                     # Interactive HTML mockup (1280×480)
```

---

## Hardware Layers

`MG4Hardware` is organized into **4 access layers**, from highest to lowest level, with automatic fallback on failure.

### Katman1 — Android Automotive Car API
Primary layer. Uses official Android Automotive APIs:
- `CarPropertyManager` → drive modes, regeneration, one-pedal
- `CarHvacManager` → seat heating, steering wheel heating

The connection is initialized via reflection on `Car.createCar()` with multiple overloads tried in sequence. Pending actions are queued and executed once the service is ready, with exponential backoff retry (2 s → 60 s).

### Katman2 — Raw Binder (fallback)
Falls back to `ServiceManager.getService("vehiclesetting")` with direct `binderTransact()` calls. Usually blocked by SELinux in production builds.

### Katman4 — ADAS Services (firmware-specific)
Dedicated layer for ADAS functions, dynamically loaded according to the detected firmware generation:

| Firmware | Service | Mechanism |
|----------|---------|-----------|
| **SWI133** | `VehiclePropertyManager` | Loaded from the launcher APK via `ClassLoader` + reflection on `mIVehiclePropertyService`. Uses `getMixProperty()` / `setMixProperty()` |
| **SWI68** | `VehicleSettingManager` | Static singleton loaded via reflection. Uses `setAccTjaMode()` / `setLaneKeepingWarningSound()` |
| **SWI69 / SWI131** | `VehicleSettingManager` | Same singleton as SWI68. Uses `setFcwState()` / `getFcwState()` / `setFcwAutoBrakeMode()` / `setFcwSensitivity()` for AEB. Values confirmed empirically on real hardware: `setFcwState(1)` = DISABLE, `setFcwState(2)` = ENABLE. |
| **SWI165** | `VehicleSettingManager` | Same SDK as SWI68 (`com.saicmotor.sdk.vehiclesettings`). ADAS via `setAccTjaMode()`. AEB via `setAutoEmergencyBraking(1/2)` as the main toggle + `setFcwAlarmMode(1/2)` + `setFcwAutoBrakeMode(1/2)`. Values: 1=OFF, 2=ON. |

### Firmware Detection

```kotlin
// util/FirmwareInfo.kt
val gen = FirmwareInfo.getGeneration()  // Reads ro.build.mt2712.version
// → Gen.SWI133 | Gen.SWI68 | Gen.UNKNOWN
```

The result is cached and used throughout the app to branch firmware-specific code paths.

---

## Profile System

### `DrivingProfile` Model

```kotlin
data class DrivingProfile(
    val id: String,             // Unique UUID
    val name: String,           // Display name
    val driveMode: DriveMode,   // ECO / NORMAL / SPORT / SNOW / CUSTOM
    val regenLevel: RegenLevel, // OFF / LOW / MEDIUM / HIGH / ADAPTIVE / ONE_PEDAL
    val steeringHeat: Boolean,
    val seatHeatLeft: Int,      // 0–3
    val seatHeatRight: Int,     // 0–3
    // Whether heating is applied at all, decoupled from its value: null or true = apply
    val steeringHeatEnabled: Boolean?,
    val seatHeatEnabled: Boolean?,
    val regenEnabled: Boolean?, // Regeneration: null or true = apply, false = unchanged
    // ADAS
    val overspeedAlarm: Boolean,
    val speedLimitTone: Boolean,
    val adasMode: Int,          // 0=Off 1=Limiter 2=Auto 3=ACC 4=ICA
    val swi68AdasMode: Int,     // Swi68Mode.OFF / ACC / TJA
    val swi132LimiterConfigured: Boolean,
    val swi132SasMode: Int,     // 0=Off 2=Manual 3=Smart
    // Forward collision
    val aebEnabled: Boolean,
    val aebMode: Int,           // 1=Alert 2=Alert+Braking
    val aebSensitivity: Int,    // 0=unset 1=Low 2=Standard 3=High
    // Lane keeping
    val elkMode: Int,           // 0=unset 1=OFF 2=Alert 3=Assist 5=Emergency
    val elkSensitivity: Int,
    val laneChosen: Boolean?,   // true = saved with the two below; otherwise the older fields count:
    val laneSound: Boolean?,    //   soundWarning, or lasAudibleWarning / lasVibrationReminder on SWI132
    val laneVibration: Boolean?, // null = unchanged
    // Misc
    val energySaving: Boolean,
    val tsrEnabled: Boolean,
    val isDefault: Boolean,
    // ESC / drowsiness: null = unset, the profile leaves them alone
    val escEnabled: Boolean?,
    val drowsinessEnabled: Boolean?,
    val drowsinessSensitivity: Int?,  // 1=Low 2=Standard 3=High
    val rearCollision: Boolean?,      // Rear collision warning; null = the profile leaves it alone
    val autoHighBeam: Boolean?,       // Automatic high beam; null = the profile leaves it alone
    val btDeviceMac: String?          // Paired Bluetooth device
)
```

> **Why these fields are nullable:** Gson does not call the Kotlin constructor. A declared default
> of `= true` would therefore **not** apply to already-saved profiles — the field is missing from
> the JSON, the JVM writes `false`, and the ESC would end up disabled on every old profile. `null`
> means "profile older than this feature", and the accessors decide what to do.

### Persistence

Profiles are serialized to JSON via **Gson** and stored in `SharedPreferences`. Maximum **10 profiles** per device
(`ProfileManager.MAX_PROFILES`). Beyond five, the picker scrolls its cards and the "Profile cycle" page moves to two
rows of five. A version older than 2.6.9 reads and applies all ten, but creates no more and only restores five from
the vehicle backup.

### Applying a Profile

**When** (*Settings → Advanced*, `ProfileTriggers.kt`). `IGNITION_RUN` (Katman5) is **not** READY: it
arrives when the ignition comes on, with the screen. The actual READY is `SENSOR_EPTRDY`
(`ReadyWatcher`, read every second). On SWI133, going READY sends CRANK then a second RUN 0.4 to 0.7 s
earlier; no second RUN has been seen on SWI68.

| Choice | The profile applies |
|---|---|
| **Start-up and READY** (default) | at service start, then at each `IGNITION_RUN` — unchanged |
| **Start-up** | at service start and at each waking `IGNITION_RUN`; a RUN following a RUN (through CRANK) is ignored |
| **READY** | at each actual READY, or at its first reading when the car is already there; if READY cannot be read 30 s after RUN, the profile is applied anyway |

It covers the whole chain (manual, temperature, Bluetooth, default). Unknown firmware: the choice is
hidden and the default behaviour applies.

`ProfileApplier.apply()` executes hardware calls in the following order on `Dispatchers.IO`:
1. Drive mode (fast — binder call)
2. Regen level (fast — binder call)
3. Heated steering wheel (~2 s — state confirmation polling)
4. Left seat heating (~7 s — toggle polling)
5. Right seat heating (~7 s — toggle polling)
6. Wait for Katman4, then firmware ADAS, forward collision, drowsiness, lane keeping,
   automatic high beam
7. ESC, after the rest (#277): at least 5 s after the RUN event, three matching readings 500 ms
   apart, car stopped, then a single toggle checked for about 4 s — cancelled if the ignition changes,
   Garage mode turns on or a newer profile is applied. Right after a warm start, the ECUs can report
   a transient state

A profile with **One Pedal** is re-checked every second for 30 s, then 3 s after READY: if the car has
cancelled it, MG4Control writes it again, twice at most during those 30 s.

Safety settings are **skipped when the profile does not configure them**, rather than written to a
default: the ESC write is a toggle driven by a prior read, so aiming for "ON" from a doubtful read
would disable it.

---

## User Interface

### Navigation
Since 2.7.0, the **main menu** is a column on the left: the MG4Control logo, which brings you back
to the dashboard (five quick taps reveal the Diagnostic), then Profiles, Shortcuts, Automation,
Statistics and Settings. A second press on the entry on screen returns to the dashboard. *Settings
→ Interface → Menu side* moves it to the right: **Auto** (default) follows the steering wheel side
read from the car (`0x2170421e`, byte 0; the last side read is used at the next start), **Left** and
**Right** force it.

The app uses a **NavController** with **8 destinations**:

```
DashboardFragment (start)
    ├──► ProfileFragment ──► ProfileEditFragment  (create / edit, full screen)
    ├──► ShortcutsFragment
    ├──► AutomationFragment ──► CustomRuleEditFragment  (My automations editor)
    ├──► StatsFragment
    └──► SettingsFragment
```

### Sub-tabs
Six screens share the same pattern: a row of **pills** at the top picks the sub-tab (it scrolls when
it overflows, and moves to the right with the menu), the content scrolls below, and whatever belongs
to no sub-tab stays in a persistent header (profile name, master switch) or footer (Cancel / Save).

| Screen | Sub-tabs |
|---|---|
| Dashboard | Driving · Safety · Comfort |
| Profile editor | Driving · Safety · Comfort |
| Shortcuts | Hardware buttons · 1 Pedal · ADAS · Regen cycle · Mode cycle · Profile cycle · Source cycle · Car keeper · Quick settings · Floating buttons · Custom shortcuts — an action's page only shows when it is assigned |
| Automation | Profiles · Climate · Screen · When leaving · Sounds · My automations |
| Statistics | General · Trips · Charging |
| Settings | Languages · Interface · Advanced · Info |

A tab whose page has no visible section left on the current firmware is **hidden** — better no tab
than a tab opening an empty page. Every screen reopens the last sub-tab shown, for the session.

### Sizing
Sizes taken from DiAuto-MG4, tuned for readability while driving: titles **22sp**, text
**18–19sp**, buttons **64dp** high, "No | Yes" segmented switches **64dp / 21sp**, sub-tab pills
**62dp / 21sp**, cards with a **24dp** radius, main menu **184dp**. A button label goes on two lines
when there is room, otherwise it ends with "…" (`util/ButtonLines`), depending on the language and
the text size.

### Windows and pop-ups
- **App windows** — `ui/AppDialog`: a rounded card with no chrome, at the width it is given (an
  Android dialog's default width is too narrow for a car screen). `confirmer` for a simple
  confirmation, with a neutral, warning or danger tone; `choisir` for a grid of tiles; `options`
  for a single-choice list; `segments` for a segmented choice; `repeter` for a − or + button that
  repeats while held. Every new yes / no in the app goes through `AppDialog.confirmer`.
- **Pop-ups and banners** — `service/OverlayKit`: their layouts are written for a base card
  (1108 × 392 dp) and inflated with a corrected density, to take the same share of the screen
  everywhere. If the window granted is smaller than expected, the card is shrunk as a whole and the
  `MG4_OVERLAY` log gives the room found. Tints are set in code: these layouts are inflated outside
  the activity, without the AppCompat factory.

### Color Palette

The app follows the light or dark theme. Light values live in `res/values/colors.xml`, dark ones in
`res/values-night/colors.xml` — **same token names on both sides**, which is the only rule to
follow when adding a colour.

| Token | Light | Dark | Usage |
|-------|-------|------|-------|
| `dash_bg` | `#F2F5FA` | `#0C111B` | App background |
| `dash_card` | `#FFFFFF` | `#151E2C` | Cards |
| `dash_section` | `#EEF2F8` | `#1B2636` | Inner sections |
| `dash_border` | `#D5DEEA` | `#2A384B` | Borders and dividers |
| `dash_btn` | `#EEF2F8` | `#1B2636` | Inactive button background |
| `dash_text_lo` | `#7A8699` | `#7F8DA3` | Section headers |
| `dash_accent` | `#1F5FC4` | `#A6C8FF` | Active selection (blue) |
| `dash_accent_dim` | `#DCE8FB` | `#22344F` | Active selection background |
| `dash_eco` | `#16A34A` | `#22C55E` | ECO mode (green) |
| `dash_warn` | `#D97706` | `#F59E0B` | Warning (amber) |
| `dash_danger` | `#E11D48` | `#F43F5E` | Delete / danger actions |
| `text_primary` | `#101826` | `#F1F5FC` | Primary text |
| `text_secondary` | `#556274` | `#A8B6CA` | Secondary text |

Every `*_dim` colour is the background paired with its vivid counterpart: `dash_eco_dim`,
`dash_warn_dim` and `dash_danger_dim` follow the same principle as `dash_accent_dim`.

> **Naming pitfall:** `bg_dark` is `#F2F5FA` in the light theme. The name dates back to when the
> app only had a dark theme; it means the general background, not a dark colour.

---

## External API (KeyMapper, Tasker…)

Lets a third-party app trigger MG4Control functions (issue #79).

> **Disabled by default.** Turn it on in *Settings → Advanced settings → "External API"*, with an
> explicit confirmation. While disabled, every incoming command is refused and logged. Once
> enabled, **any installed app** can send these intents: they are protected by no permission,
> because KeyMapper and Tasker ship from the Play Store and can never hold a `signature` one.

### Direct actions — one intent action per command

No extras required. This is the form usable from **KeyMapper**, whose intent editor only offers
the type (*Broadcast receiver*) and the action string.

| Action | Effect |
|---|---|
| `com.mg4.control.action.ONE_PEDAL` | Toggle One Pedal; when turned off, the previous level or the chosen one |
| `com.mg4.control.action.ENERGY_SAVING_TOGGLE` | Energy saving |
| `com.mg4.control.action.PROFILE_PICKER` | Show the on-screen profile picker |
| `com.mg4.control.action.OPEN_APP` | Open MG4Control |

These are **toggles**: each send flips the state, there is no "set to ON".

> **Deliberately out of the API.** `VEHICLE_POWER_OFF`, `ADAS_CYCLE`, `AEB_CYCLE`, `TSR_TOGGLE`,
> `OVERSPEED_ALARM`, `SPEED_LIMIT_TONE`, `SOUND_WARNING`, `REAR_COLLISION_TOGGLE` and `LANE_VIBRATION_TOGGLE` are **not** exposed: they affect active
> safety or shut the vehicle down. The refusal also covers `EXECUTE` — removing them from the direct
> actions alone would have protected nothing. They remain available from the app and the steering
> wheel shortcuts.

**In KeyMapper**: add an action → *Intent* (version 2.3.0 minimum) → type **Broadcast receiver** →
paste the string into the *Action* field.

### `EXECUTE` — for Tasker, adb, scripts

`com.mg4.control.action.EXECUTE` with a string extra `action` holding **the name of any shortcut
action**, except the ones listed above as out of the API. That covers far more than the four direct
actions: `REGEN_CYCLE`, `SEAT_HEAT_LEFT_CYCLE`, `HVAC_RECIRC_CYCLE`, `BRIGHTNESS_UP`… — the exact
names are the ones in `shortcut/ShortcutAction.kt`.

Two of them need an extra, and therefore cannot exist as a direct action:

- `APPLY_PROFILE` — requires a `profile` extra: the profile name, case-insensitive
- `OPEN_CUSTOM_APP` — opens the app configured in the shortcuts screen

```bash
adb shell am broadcast -a com.mg4.control.action.EXECUTE \
  --es action APPLY_PROFILE --es profile "Home commute"
```

### `SET` — write a value directly

`com.mg4.control.action.SET` with the `key` and `value` extras:

| `key` | accepted `value` |
|---|---|
| `drive_mode` | `ECO` `NORMAL` `SPORT` `SNOW` `CUSTOM` |
| `regen` | `OFF` `LOW` `MEDIUM` `HIGH` `ADAPTIVE` `ONE_PEDAL` |
| `seat_heat_left` | `0` to `3` |
| `seat_heat_right` | `0` to `3` |
| `steering_heat` | `0`/`1` or `false`/`true` |
| `profile` | profile name |
| `hvac_power` | `0`/`1` — climate on/off |
| `ac` | `0`/`1` — A/C compressor |
| `hvac_auto` | `0`/`1` — automatic mode |
| `hvac_temp` | °C, clamped to the vehicle's real bounds |
| `hvac_fan` | fan level, clamped to the real bounds |
| `hvac_recirc` | `INNER` `OUTSIDE` `AUTO` (or `0` `1` `2`) |
| `defrost_front` | `0`/`1` |
| `defrost_rear` | `0`/`1` |

The `hvac_*` and `defrost_*` keys are ignored when the firmware exposes no climate control.
Setpoint and fan are clamped to bounds **read from the vehicle**, which differ across firmwares.
These are hardware toggles that step one notch at a time: expect a few seconds before the final
state is reached.

```bash
adb shell am broadcast -a com.mg4.control.action.SET --es key drive_mode --es value SPORT
```

#### `NEXT` / `PREV` / `TOGGLE` — cycling without knowing the state

Instead of a setpoint, `value` accepts **`NEXT`** (next notch), **`PREV`** (previous notch) or
**`TOGGLE`** (an alias of `NEXT`, easier to read on a boolean). The new value is computed from the
state read on the vehicle, so a single steering-wheel button can mean "seat heat +1". The cycle
**wraps around**: past the maximum, the next notch returns to the minimum.

```bash
adb shell am broadcast -a com.mg4.control.action.SET --es key seat_heat_left --es value NEXT
adb shell am broadcast -a com.mg4.control.action.SET --es key ac --es value TOGGLE
```

Cyclable keys: `seat_heat_left`, `seat_heat_right`, `steering_heat`, `hvac_power`, `ac`,
`hvac_auto`, `hvac_temp`, `hvac_fan`, `hvac_recirc`, `defrost_front`, `defrost_rear`.

`drive_mode`, `regen` and `profile` are **deliberately excluded**: the drive-mode enum is not
filtered per firmware (cycling could select a mode the car does not have), regen availability
depends on the current state (no level at all in Snow mode, One Pedal only while Energy Saving is
on), and there is no notion of a "current profile".

When the current state cannot be read, the command is **refused without writing anything** rather
than assuming a starting point — a guessed origin would move the value down while you press to
move it up. Refusals are logged (`adb logcat -s MG4_API`).

### Reading state — ContentProvider

`content://com.mg4.control.state/state` (or `com.mg4.control.offline.state` for the offline
variant — the authority follows the applicationId). A **single**-row cursor:

`drive_mode`, `regen`, `seat_heat_left`, `seat_heat_right`, `steering_heat`, `speed_kmh`,
`outside_temp_c`, `tsr`, `energy_saving`, `aeb_enabled`, `firmware`, `profiles` (names separated
by `|`), `default_profile`.

An unreadable value is `null`, never `0` — a zero would be indistinguishable from "seat off" or
"vehicle stopped". Tasker can query a ContentProvider, KeyMapper cannot.

Unlike broadcasts, a provider knows its caller: every read is logged by package name, and the
`external_api_allowlist` preference (comma-separated packages, empty = all allowed) is actually
enforced.

### Profiles API — for trusted apps

A launcher or another **trusted app** can read the profiles and apply one (#288), through a separate
ContentProvider. It works **even when the external API is off**, but only for the apps you have
allowed: an unknown app's first request opens an *Allow* / *Deny* window on top of the screen, which
has to be answered. The answer is kept with the app's signing certificate: another app installed later
under the same name is blocked. *Settings → Advanced → "Profiles API"* lists the apps and their
answer; *Remove* forgets it, and the app will ask again.

`content://com.mg4.control.profiles/profiles` (or `com.mg4.control.offline.profiles` for the offline
variant):

| Access | Answer |
|---|---|
| `query` | One row per profile, in the app's order: `id`, `name`, `drive_mode`, `active`, `default`, `position` — `null` if the app is not allowed |
| `call("status")` | `status`: `allowed`, `denied`, `pending` (window shown) or `changed` (signature different from the allowed one) |
| `call("apply", "<id or name>")` | `ok` and `profile` (the applied id), or `ok` = false and `error`: `not_allowed`, `unknown_profile`, `service_not_running` |
| `ContentObserver` | Notified when the active profile or the list of profiles changes |

It only reads and applies profiles: no other command goes through it. Every request is logged under
the `MG4_API` tag, with the caller's name.

### Security and diagnostics

The **speed lock** (*Settings → "Block driving settings above a given speed"*) also covers the API,
since it sits in the write primitives. Note that it is itself **disabled by default** — if you have
not enabled it, no speed limit applies to external commands. Comfort settings (seats, steering
wheel heating) are never affected.

Every command, accepted or refused, is traced under the **`MG4_API`** tag (visible via the
Diagnostic button). To test the app independently of KeyMapper:

```bash
adb shell am broadcast -a com.mg4.control.action.PROFILE_PICKER
```

Complete silence = stale APK or service not running. `REFUS … API externe désactivée` = the
Settings toggle was never confirmed.

---

## Build & Installation

You can download the latest version of MG4Control directly from the releases page: https://github.com/SliDeeN/MG4Control/releases
All you need is a USB drive and access to the AAOS settings to install the APK.


You can also compile the project yourself:

### Prerequisites
- Android Studio Hedgehog (2023.1) or later
- JDK 17+
- Android SDK API 34

### Debug Build

```bash
# Using Android Studio's bundled JDK
JAVA_HOME="/path/to/Android Studio/jbr" ./gradlew assembleDebug
```

Output APK location:
```
app/build/outputs/apk/debug/app-debug.apk
```

### Installing on the Vehicle

The application must be signed with the ROM's system key. On a development system:

```bash
adb push app-debug.apk /sdcard/
adb shell pm install -r --system /sdcard/app-debug.apk
```

> On a production ROM, the APK must be included in the system build or installed through an OEM-specific mechanism.

---

## Required Permissions

| Permission | Reason |
|-----------|--------|
| `FOREGROUND_SERVICE` | Persistent foreground service for auto-apply |
| `WAKE_LOCK` | Prevents sleep during settings application |
| `RECEIVE_BOOT_COMPLETED` | Auto-start on vehicle boot |
| `CAR_POWERTRAIN` | Drive mode and regeneration control |
| `CONTROL_CAR_CLIMATE` | Seat and steering wheel heating control |
| `CAR_VENDOR_EXTENSION` | SAIC proprietary extensions |
| `CAR_ENERGY` | Battery / powertrain information |
| `INTERNET` | Update check (GitHub API) |
| `DOWNLOAD_WITHOUT_NOTIFICATION` | Silent download of the update APK |
| `WRITE_EXTERNAL_STORAGE` | Saving the APK into the Downloads folder |

---

## Licence

| Versions | Licence |
|---|---|
| up to and including **2.6.5** | MIT — [`LICENSE.MIT`](LICENSE.MIT) |
| from **2.6.6** onwards | **GNU GPL v3** or later — [`COPYING`](COPYING) |

Already published versions stay under MIT: a granted licence cannot be revoked. From 2.6.6, any
modified version you redistribute must also be released under the GPL, **source code included**.

The MIT notice is retained for the code published under that regime before the switch, third-party
contributions included. Details in [`LICENCE.md`](LICENCE.md).

Weather data for automatic brightness: [Open-Meteo.com](https://open-meteo.com), licensed under
[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

</details>

<details>
<summary><strong>🇫🇷 Version française</strong></summary>

## Table des matières
1. [Présentation](#présentation)
2. [Fonctionnalités](#fonctionnalités)
3. [Compatibilité](#compatibilité)
4. [Architecture](#architecture)
5. [Structure du projet](#structure-du-projet)
6. [Couches matérielles](#couches-matérielles)
7. [Système de profils](#système-de-profils)
8. [Interface utilisateur](#interface-utilisateur)
9. [API externe](#api-externe-keymapper-tasker)
10. [Compilation et installation](#compilation-et-installation)
11. [Permissions requises](#permissions-requises)
12. [Licence](#licence)

---

## Présentation

**MG4Control** est une application système conçue pour Android Automotive OS, destinée à fonctionner sur les écrans de bord des véhicules MG4 équipés du SoC **SAIC MT2712**. Elle offre un accès direct et unifié aux réglages de conduite qui ne sont pas accessibles — ou difficilement accessibles — via l'interface constructeur.

L'application communique avec le véhicule via le SDK propriétaire SAIC, en accédant aux services Android Automotive (`CarPropertyManager`, `CarHvacManager`) ainsi qu'aux services de bas niveau exposés par le firmware du véhicule.

> **Important :** Cette application nécessite des privilèges système (`sharedUserId="android.uid.system"`) et doit être signée avec la clé de la ROM. Elle ne peut pas fonctionner sur un appareil standard débloqué.

> ⚠️ **Attention**
>
> **MG4Control est un projet communautaire indépendant. Il n'est en aucun cas affilié, approuvé ou soutenu par MG Motor, SAIC Motor ou l'une de leurs filiales.**
> L'utilisation de cette application se fait entièrement à vos risques. Des réglages incorrects peuvent affecter le comportement du véhicule. Procédez avec précaution.

---

## Fonctionnalités

### Paramètres de conduite
- **Mode de conduite** : ECO / NORMAL / SPORT / SNOW / CUSTOM
- **Régénération** : Off / Faible / Moyen / Fort / Adaptatif / 1 Pédale

#### Mode de conduite Personnalisé
Trois réglages que le véhicule n'expose que dans ce mode : **puissance** (Éco / Normal / Sport),
**direction** et **force sur la pédale** (Confort / Normal / Sport). Disponibles sur les six
firmwares, par trois voies distinctes — signaux `VehiclePropertyManager` en SWI133, méthodes
`VehicleSettingManager` en SWI68/165, méthodes `CarVehicleSettingClient` sur A9.

Présents à deux endroits, avec une règle d'apparition différente :

| Écran | La carte apparaît quand |
|---|---|
| Dashboard, onglet Conduite | la **voiture** est en mode Personnalisé, y compris si le mode a été mis depuis l'écran d'origine |
| Éditeur de profil, onglet Conduite | le **profil** en cours d'édition a Personnalisé pour mode |

Sur le Dashboard, une ligne dont le véhicule ne rend pas l'état disparaît : la commande existe sur
tous les firmwares, mais rien ne garantit que la finition porte l'équipement.

> ⚠️ **Attention**
>
> Les trois réglages n'ont pas la même échelle côté véhicule, et la pédale est un piège :
> **Normal y vaut 0**, pas la valeur du milieu. La puissance vaut 1/2/3 en SWI133/68/165 mais
> 2/3/4 sur A9, où la voiture réutilise l'échelle des modes de conduite. L'application ne
> manipule donc jamais ces nombres — elle passe un index 0/1/2 et la conversion vit dans
> `MG4Hardware`.

Dans un profil, ils ne sont écrits que si son mode de conduite est Personnalisé, et un profil
enregistré avant cette fonctionnalité n'écrit rien tant qu'il n'a pas été rouvert et sauvegardé.

#### Chauffage intelligent de la batterie
L'option d'origine cachée dans le widget batterie (onglet « Consommation d'énergie ») chauffe la
batterie en roulant : la recharge rapide est meilleure, mais l'autonomie baisse, et une fois
activée elle ne se coupe jamais d'elle-même. MG4Control la met en ON/OFF sur le Dashboard (onglet
Conduite, avec le temps restant avant la coupure automatique), en raccourci, et propose de la
couper automatiquement (voir Automatisation). Une seule propriété véhicule, `DRVNG_PTC_HEAT`, sur
les six firmwares : par le `VehiclePropertyManager` en SWI133, comme SystemUI, directement ailleurs.

> ℹ️ **Note**
>
> L'état se lit de la même façon sur les six firmwares : 0 = activé, 1 = désactivé (on écrit
> 1 pour activer, 2 pour désactiver). Sur A9, la propriété se lit et s'écrit en zone 0, comme
> le fait l'application d'origine : avant la 2.6.10, MG4Control y lisait l'état à l'envers et la
> commande restait sans effet (#186). Comme sur l'écran d'origine, l'option se change aussi en
> roulant. La sonde du Diagnostic (`MG4_BATHEAT`) relève la valeur brute.
### Sécurité
- **ESC** : ON / OFF
- **Avertissement de somnolence** : ON / OFF, avec sensibilité Faible / Standard / Élevé
- **Alerte de collision arrière** (2.7.3, #334, `RearCollision`, `RearCollisionEquipment`) : ON / OFF, sur
  les voitures qui la déclarent. Aussi dans les profils (*Inchangé* par défaut, `null` dans les anciens),
  en raccourci, en tuile des Réglages rapides, en condition et en action d'automatisation, et en
  information dans les bulles, les barres et l'écran conducteur. Une seule propriété sur tous les
  firmwares, `AAD_RCW_SEL` (`0x2140a178`), qui ne se relit pas comme elle s'écrit : lue, 0 = ON et
  1 = OFF ; écrite, 2 = ON et 1 = OFF. L'équipement suit la règle de chaque écran d'origine sur l'octet
  `0x21704222` : 6 sur SWI68 / SWI165, 14 sur A9, tout sauf 2 sur SWI133 ; le dernier octet lu est gardé.
  Quand l'aide à la conduite arrière entière est coupée dans la voiture, le réglage est grisé et rien
  n'est écrit. Journal et Diagnostic : `MG4_RCW` (équipement, valeurs avant et 1 s après chaque
  changement). Vérifiée en voiture sur SWI133
- **Anti-collision avant (AEB)** : ON / OFF, mode Alerte seule ou Alerte + Freinage, sensibilité
- **Assistant de sortie de voie (ELK)** : Alerte / Aider / Maintien d'urgence (pas sur SWI132), sensibilité
- **Son et vibration de sortie de voie** (2.7.3, #345, `LaneWarnings`) : deux interrupteurs dans la carte
  ELK, montrés quand la voiture les propose, selon la règle de ses propres pages : assistant allumé et, sur
  SWI133, mode Alerte seulement. Ils se cachent si la valeur est indisponible ou illisible, et sont relus
  500 ms après un changement de mode, car la voiture peut les remettre. `getLaneKeepingWarningSound` /
  `getLaneKeepingVibration` sur SWI133, SWI68 et SWI165 (2 = ON, 1 = OFF, 0 = indisponible ; binder 0x57 à
  0x5a en secours sur SWI133), `getLasWarningSound` / `getLasWarningVibration` sur A9 (1 = ON, 0 = OFF).
  Dans les profils : ON, OFF ou *Inchangé* (par défaut) ; un profil enregistré avant la 2.7.3 envoie ce
  qu'il envoyait. Écrits 300 ms après le mode. Aussi en raccourcis, en tuiles des Réglages rapides, en
  conditions et actions d'automatisation, et en informations dans les bulles, les barres et l'écran
  conducteur. Quand ils ne sont pas proposés, leur état est inconnu et rien n'est écrit ; raccourcis et
  tuiles disent pourquoi. Sur SWI68 / SWI165, rallumer le TSR ne remet plus le son sur ON. Vérifiés en
  voiture sur SWI133

> ⚠️ **Attention**
>
> Couper l'ESC coupe aussi l'anti-collision avant — c'est le véhicule qui l'impose. Les deux
> reviennent sur ON à chaque démarrage. Dans un profil, ESC et somnolence ne sont écrits **que si
> le profil les configure** : un profil créé avant ces réglages n'y touche pas.

### Confort
- **Volant chauffant** : On / Off
- **Sièges chauffants gauche et droit** : Off / Niveau 1 / 2 / 3, ou Off / On sur les voitures dont les
  sièges n'ont pas de niveaux
- **Affichés selon la voiture**, pas selon son firmware : l'application lit l'équipement que la voiture
  déclare et suit les règles de l'écran de climatisation d'origine, à chaque démarrage du service et à
  chaque ouverture de l'écran. Une valeur illisible garde le dernier état connu. Le rapport de diagnostic
  a une ligne `MG4_HEAT` avec les octets lus et la décision

  | Firmware | Sièges | Volant |
  |---|---|---|
  | SWI69, SWI131, SWI132 | `0x21704202` : 2, 255 ou illisible = aucun, 4 = trois niveaux, autre = Off / On | `0x21704211` = 0 (illisible = aucun) |
  | SWI173 | idem | jamais |
  | SWI133, SWI68, SWI165 | masqués si `0x21704202` = 2 | masqué si `0x21704246` = 1 |

  Vu en voiture sur SWI133 et SWI69 ; les autres firmwares suivent les écrans décodés
- **Climatisation** : consigne de température, ventilation, marche/arrêt, A/C, AUTO,
  recirculation (intérieur / extérieur / auto), dégivrage avant et arrière
- **Mode ECO de la clim** : On / Off — sur le Dashboard, dans les profils (Activé / Désactivé /
  Inchangé) et dans le pop-up HVAC, à côté de l'A/C
- **Débit d'air en AUTO** (#178) : Faible / Moyen / Fort, le réglage de l'application clim
  d'origine — sur le Dashboard, dans les profils (appliqué juste avant l'entrée en AUTO), en
  raccourci « Débit en AUTO : cycle » et dans le pop-up HVAC. Si la voiture ne renseigne pas ce
  réglage, un message le signale
- **Ce que règle AUTO** (#160, *Réglages → Avancé*) : en AUTO, la voiture règle la ventilation,
  le sens de l'air et la recirculation. Décochez la recirculation pour garder la vôtre : MG4Control
  la remet juste après l'entrée en AUTO. Le sens de l'air reste toujours à la voiture (#314) :
  choisir visage, pieds ou pare-brise avant, comme choisir un cran de ventilation, fait quitter AUTO,
  comme sur l'écran d'origine (constaté sur SWI131 et SWI133) — pas le dégivrage arrière ni la
  recirculation. En quittant AUTO depuis MG4Control, le sens de l'air et la recirculation d'avant
  reviennent, sauf s'ils ont été changés entre-temps
- **Garder l'A/C coupé** (#208, *Réglages → Avancé*, désactivé par défaut) : la voiture rallume
  l'A/C dès que la consigne change, même coupé à la main. L'option le recoupe aussitôt, que la
  consigne vienne de MG4Control ou, à l'essai, de l'écran d'origine — jamais en AUTO, en dégivrage
  avant ni clim éteinte. Les profils, eux, relisent l'A/C à la fin et le recoupent s'il est revenu
- **Gestion automatique des feux de route** : On / Off
- **Luminosité de l'écran** : de 0 à 100 % sur SWI133, SWI68 et SWI165 — 0 est aussi le minimum de
  l'écran d'origine, qui reste allumé —, de 5 à 100 % sur les firmwares A9

### ADAS (Assistance à la conduite)
- **SWI133** : Off / Limiteur / Auto / ACC / ICA + alertes excès de vitesse / changement de limite
- **SWI68** : Désactiver / ACC / TJA + avertissement sonore On / Off
- **SWI69 / SWI131** : Anti-collision avant (AEB) — On / Off + mode Alerte uniquement / Alerte + Freinage
- **SWI165** : Désactiver / ACC / TJA + Anti-collision avant (AEB) On/Off + mode Alerte / Alerte+Freinage + avertissement sonore

### Raccourcis sur boutons physiques

Tout se règle dans l'onglet Raccourcis, sous-onglet **Boutons physiques** : une carte par touche,
avec ses appuis **Court**, **Long** et **Double**. Deux chemins y cohabitent, sans qu'on ait à les
choisir :

- **Boutons ★ gauche et droit**, en appui court ou long, réglés pour tous les profils — ils reposent
  sur le broadcast émis par le véhicule : si le launcher officiel utilise déjà le bouton, il reste
  prioritaire.
- **Capture avancée** — n'importe quelle touche physique, au volant **comme sur la façade sous
  l'écran**, et les boutons ★ dès qu'ils reçoivent un double appui ou un réglage par profil. Elle
  passe par un **service d'accessibilité** que l'utilisateur active lui-même dans Android :
  MG4Control voit alors la touche **avant** le launcher et peut la consommer.

Un bandeau en haut de la page dit si la capture avancée est active, inactive ou si le service reste
à activer. **Ajouter un bouton** attend l'appui d'une touche de la voiture (le joystick gauche reste
réservé à l'aide à la conduite). Le menu ⋮ d'une carte **renomme** la touche — un nom est proposé
d'après son code Android (Accueil, Retour, Volume +…) —, lui rend son nom d'origine ou retire une
touche ajoutée. L'interrupteur **Activer**, au bout de la rangée de pastilles, ne concerne que les
touches du volant.

L'appui long part **dès le seuil de 500 ms atteint**, sans attendre le relâchement : l'action se
déclenche toujours au même moment, la touche encore enfoncée. Le double appui, lui, a un coût à
connaître — sur une touche qui en porte un, l'appui court ne peut plus partir au relâchement, il
attend 300 ms de plus pour s'assurer qu'aucun second appui n'arrive. Les touches sans double appui
ne paient rien.

> ⚠️ **Attention**
>
> Une touche enregistrée en raccourci avancé est réclamée **en bloc**. Pour intercepter un appui
> long il faut consommer l'appui dès son début, or à cet instant on ignore encore s'il sera court,
> long ou double. Les types d'appui laissés libres ne retombent donc pas sur le launcher : ils ne
> font rien.

Actions disponibles — celles qui dépendent du firmware n'apparaissent pas sur les autres :

| Catégorie | Actions |
|---|---|
| Conduite | 1 Pédale · Cycle Régénération Personnalisé · Cycle des modes de conduite · Éco. énergie · Chauffage de la batterie ON/OFF |
| Sécurité | ESC · Somnolence · Somnolence : sensibilité · Collision arrière · Système Anticollision · ADAS · Panneaux (TSR) · Alerte survitesse · Alerte changement de limite · Son de sortie de voie · Vibration de sortie de voie |
| Confort | Siège chauffant gauche · Siège chauffant droit · Volant chauffant · Clim ON/OFF · Clim : A/C ON/OFF · Clim : température ± · Clim : ventilation ± · Dégivrage avant · Dégivrage arrière · Recirculation · Débit en AUTO (cycle) · Feux de route automatiques ON/OFF · Luminosité ± · Éteindre / allumer l'écran central · Pop-up HVAC |
| Vitres | Ouvrir toutes les vitres · Fermer toutes les vitres · Ouvrir toutes les vitres par impulsion · Fermer toutes les vitres par impulsion |
| Média | Lecture / Pause · Piste suivante · Piste précédente · Volume + · Volume - · Cycle de sources audio |
| Application et véhicule | Lancer un profil · Sélecteur de profils · Cycle de profils · Pop-up de charge · Pop-up Pression des pneus · Garde-voiture · Android Auto / CarPlay · Ouvrir MG4Control · Lancer une application · Raccourci perso · Lancer une automatisation · Pop-up Réglages rapides · Module suivant / précédent (écran conducteur ; boutons flottants et automatisations seulement) · Track mode (circuit) · Paramètres Android · Éteindre la voiture |

Les actions de confort et de sécurité **relisent l'état sur le véhicule à chaque pression** au lieu
de mémoriser le leur : l'utilisateur agit aussi depuis l'écran d'origine, un état gardé en mémoire
dériverait dès le premier usage. Un état illisible vaut abstention — rien n'est écrit à l'aveugle.

Les bascules **1 Pédale**, **Éco. énergie**, **Panneaux (TSR)**, **Alerte survitesse**, **Alerte
changement de limite**, **Son** et **Vibration de sortie de voie** relisent elles aussi l'état réel : un mode
1 Pédale activé par le profil au démarrage est coupé dès le premier appui. Là où cet état ne se lit
pas de façon sûre, elles retombent sur leur dernière consigne et alternent comme avant ; seul le
cycle anticollision A/B suit encore un état mémorisé.

**Éteindre / allumer l'écran central** (2.7.3, `ScreenOff`) envoie la commande du bouton d'origine, caché
dans le menu que l'on fait glisser depuis le haut : diffusions `com.saicmotor.screen.off` /
`com.saicmotor.screen.on` sur SWI133, SWI68 et SWI165, `Settings.System` `screen_off_state` (1 / 0) sur A9.
La voiture annonce l'état par `com.saic.conn.display.report`. Un toucher rallume aussi l'écran ; un appui
dans les 1,5 s après un réveil est ignoré, car certaines touches réveillent l'écran d'elles-mêmes, ainsi
qu'un appui pendant un appel sur A9. Aussi en tuile des Réglages rapides (le pop-up se ferme avec l'écran) et
en action d'automatisation, *Éteindre l'écran* ou *Allumer l'écran*.

**Les raccourcis qui ouvrent une application font l'aller-retour** : quand l'application (Ouvrir
MG4Control, Lancer une application, un raccourci perso de type application ou fonction
d'application, Track mode) est déjà à l'écran, l'appui ramène l'écran d'avant, sinon l'accueil —
l'application n'est pas fermée, la musique et le guidage continuent. Toujours actif pour les
touches, les raccourcis avancés, les bulles et l'API externe ; pas pour les automatisations.

**Boutons ★ et capture avancée** : capture activée, un bouton ★ passe toujours par la capture, même
réglé pour « Tous les profils » sans double appui — la voiture ne voit jamais un ★ qui porte un
raccourci, donc un appui ne lance plus à la fois la fonction ★ de la voiture et le raccourci. Les
réglages ★ classiques sont recopiés dans la capture une fois par activation, et le réglage « Tous
les profils » est recopié en retour : couper la capture garde les mêmes réglages. Le code de
touche 18 vaut ★ droite (286).

**Joystick droit et capture avancée** : un raccourci posé sur le joystick droit ne part que si le
joystick commande le média (`ClusterJoystick.leftToCar`, lu par `SwcFocus`). Sur l'écran conducteur,
les quatre directions sont laissées à la voiture ; sur la clim, les cinq touches le sont — appui
court, double ou long. Le clic central sur l'écran conducteur revient au module s'il a une action,
sinon au raccourci. Si ce que commande le joystick ne se lit pas, le raccourci garde la touche. Les
pop-ups de MG4Control pilotés au joystick passent avant.

**Volume + et Volume -** règlent le son en cours, comme la touche de volume de la voiture
(`VolumeTarget`) : navigation, assistant vocal, appel ou sonnerie, sinon le média. C'est la voiture qui
désigne ce son — `getCurrentAudioUsage()` sur l'ancien SDK, `getCurrentAudioType()` sur les firmwares
A9, où la navigation et les voix partagent un volume (type 2). Si le volume de ce son ne se lit pas, le
média est réglé ; une écriture refusée ne se rabat pas sur le média. Les actions d'automatisation
*Volume* et *Volume + / −* visent toujours le média.

**Affichage du volume** (#315, *Réglages → Interface*) : la barre de volume de la voiture ne s'affiche
pas quand un raccourci ou une automatisation de MG4Control règle le volume. *MG4Control* montre à la
place une petite pastille, en haut au centre de l'écran, avec le niveau du son réglé ; *Aucun* (par
défaut) n'affiche rien. **Durée d'affichage** de 1 à 10 s par demi-seconde, 3 s par défaut, comptée
depuis le dernier cran. La pastille ne prend aucun toucher (`VolumeOverlay`). Les commandes de volume
d'origine gardent la barre de la voiture ; la baisse du volume en quittant la voiture et les sons des
automatisations n'affichent pas de pastille.

Toucher un appui ouvre le choix de sa fonction : des tuiles compactes, un pictogramme à côté de chaque
nom, avec une recherche ; *Aucune action* est un bouton à côté d'*Annuler*. L'application, le profil ou
l'automatisation visés se choisissent ensuite dans une grille de tuiles. Les boutons flottants utilisent
les mêmes tuiles, sans *Aucune action*.

#### Raccourcis associés à un profil
Un raccourci avancé porte une touche, un type d'appui, une fonction — et un **profil**, « Tous les
profils » par défaut. La même touche et le même appui peuvent donc porter plusieurs raccourcis, un
par profil : sous *Sport* le bouton fait une chose, sous *Hiver* une autre.

La résolution à l'appui se fait en deux crans, dans cet ordre :
1. un raccourci réservé au **profil actif** ;
2. sinon celui marqué **Tous les profils** ;
3. sinon rien.

Le cas 3 mérite d'être connu : la touche reste **consommée**, comme n'importe quel type d'appui
laissé libre sur une touche réclamée — elle ne retombe pas sur le launcher.

Le **profil actif** est le dernier appliqué, quelle qu'en soit la source : démarrage, contact,
Bluetooth, automatisation température ou choix manuel. Il est enregistré, donc il survit à un
redémarrage du service.

> ℹ️ **Note**
>
> C'est le dernier profil **appliqué**, pas l'état réel du véhicule : un réglage changé à la main
> depuis le Dashboard ne l'invalide pas. L'alternative — comparer l'état du véhicule à chaque
> profil — coûterait une dizaine de lectures véhicule à chaque appui, pour un résultat ambigu dès
> que deux profils se ressemblent.

En haut de la page, **« Réglage pour : »** choisit le profil dont on règle les touches (capture
avancée active) ; un appui qui n'a rien de propre à ce profil affiche « Comme tous : … », la
fonction réglée pour tous les profils.

Les réglages d'action — **retour du mode 1 Pédale**, **crans du cycle ADAS**, **cycle de
régénération**, **cycle des modes**, **cycle de profils**, **cycle de sources**, **Réglages
rapides** — ont chacun leur pastille, qui apparaît dès que la fonction est attribuée à une touche
ou à un bouton flottant.

**1 Pédale** (#226) : le premier appui active le One Pedal, le second le coupe. Par défaut
(« Comme avant »), MG4Control ne fait que couper le One Pedal et la voiture remet d'elle-même le
niveau de régénération qu'elle avait avant ; la pastille *1 Pédale* permet de choisir à la place un
niveau fixe — Faible, Moyen, Fort ou Adaptatif. Un niveau choisi dans une version précédente repasse
sur « Comme avant », et Off n'est plus proposé. L'état du One Pedal est lu sur le niveau de
régénération **ou** sur le réglage One Pedal lui-même, pour le raccourci, les bulles et les
automatisations.

Le cycle de régénération se compose sur sa page : toucher un mode l'ajoute **en fin de cycle**,
le toucher à nouveau le retire, et l'ordre des appuis est celui du cycle. Les cinq modes proposés
sont Faible, Moyen, Fort, Adaptatif et 1 Pédale. On peut tout effacer pour recomposer de zéro ;
rien n'est enregistré avant *Sauvegarder*, qui reste grisé sous deux modes — en dessous, le
raccourci n'aurait plus rien à parcourir après le premier appui. Le réglage est **global** — la
même séquence pour tous les boutons qui déclenchent la fonction — et sans réglage, le comportement
d'origine reste inchangé (Faible → Moyen → Fort → Adaptatif). Depuis un niveau hors du cycle, l'appui
va au premier cran — sauf depuis 1 Pédale (#310), où il va au cran le plus fort du cycle (Fort, sinon
Moyen, sinon Faible), pour éviter un grand écart de freinage. Un cycle qui contient 1 Pédale garde
votre ordre.

#### Pop-up HVAC
L'action **Pop-up HVAC** ouvre la climatisation par-dessus l'écran en cours — y compris quand
Android Auto ou CarPlay occupe tout l'écran et masque le bandeau clim d'origine. Le joystick droit
du volant n'y déplace aucun focus : haut/bas règlent la température, gauche/droite la ventilation,
le clic central bascule le mode AUTO (régler la ventilation en fait sortir). Au cran 1, un appui
à gauche éteint la clim (« OFF ») ; éteinte, gauche ne la rallume pas, et droite la **rallume
telle qu'elle était avant l'arrêt** — au même cran ou en AUTO, comme quand on change la
température : l'application envoie l'ordre « allumer » au lieu d'écrire un cran. Le raccourci
« Clim : ventilation + » suit la même règle. Un repère dans
l'en-tête rappelle ces gestes, ou prévient que le joystick est inactif tant que le service
d'accessibilité n'est pas activé — la fenêtre reste alors utilisable au doigt. Se choisissent au
doigt : l'A/C, la recirculation, le sens de l'air et, sur les voitures qui en ont,
le volant chauffant et le niveau de chaque siège, avec une couleur par niveau (vert,
orange, rouge). La fenêtre se referme d'un second appui sur le raccourci, par sa croix, ou seule
après le délai des pop-ups.

Le bouton **AUTO** : un appui court l'allume ou le coupe ; tenu 1 s, au doigt ou au clic central,
il fait avancer le **débit en AUTO** d'un cran — Faible → Moyen → Fort → Faible — sans allumer ni
couper AUTO. Trois crans sous « AUTO » montrent ce débit en permanence, AUTO coupé compris. Une
tuile **ECO** se touche à côté de l'A/C.

**Pendant Android Auto / CarPlay**, la voiture bloque son panneau clim : avec l'option *Zone clim
pendant Android Auto / CarPlay* (*Réglages → Interface*, désactivée par défaut, suspendue en Mode
Garage), toucher la zone clim de la barre du haut ouvre ce pop-up à la place.

#### Pop-up Réglages rapides
L'action **Pop-up Réglages rapides** (#197) ouvre par-dessus l'écran une grille de tuiles choisies
sur la page *Réglages rapides* — 8 au plus, rangées à la poignée : sortie de voie, sa sensibilité,
son son et sa vibration, régulateur / limiteur (ACC, TJA ou ICA et limiteur, exclusifs côté voiture, ne font qu'une tuile),
anti-collision, collision arrière, panneaux, alerte survitesse, feux de route automatiques, récupération (1 Pédale
comprise), mode de conduite, économie d'énergie, chauffage de la batterie, A/C, recirculation,
dégivrages, sièges, volant chauffant, luminosité, écran central. Par défaut : sortie de voie, régulateur /
limiteur, récupération, chauffage de la batterie et mode de conduite. Une tuile à deux valeurs
bascule d'un toucher (marque ⇄, couleur turquoise ; une tuile Oui / Non allumée prend la couleur
d'accent) ; les autres ouvrent leurs valeurs dans une **bulle accrochée à la tuile** (au-dessus, ou
dessous faute de place), et des puces de la page *Réglages rapides* choisissent quelles valeurs elle
propose (deux au moins, toutes par défaut). Le choix part aussitôt à la voiture, puis est relu. Le
joystick droit passe d'une tuile à l'autre et à la croix, et règle la bulle (gauche / droite, clic
central pour appliquer, haut / bas pour la refermer) ; un appui long sur la touche qui l'a ouvert le
referme. Un réglage que la voiture
n'accepte qu'à l'arrêt est grisé en roulant. Le pop-up se ferme par sa croix, par un second appui
sur le raccourci ou seul après le délai des pop-ups, relancé à chaque toucher.

#### Cycle de profils
L'action **Cycle de profils** fait défiler les profils, dans un ordre composé sur sa page (au
moins deux profils ; sans réglage, tous les profils dans l'ordre de leur liste). À chaque appui le
raccourci vise le profil qui suit le profil actif et affiche son nom ; il l'applique une seconde
plus tard, puis le confirme à l'écran. Deux appuis rapprochés sautent donc un profil sans
l'appliquer. Si le verrou de vitesse refuse l'écriture, rien ne change.

#### Cycle des modes de conduite
L'action **Cycle des modes de conduite** (#207) ne parcourt que les modes choisis sur la page *Cycle
des modes*, dans l'ordre des touchers : Éco, Normal, Sport, Neige et Personnalisé, sur tous les
firmwares (au moins deux ; sans réglage, Éco → Normal → Sport). Depuis un mode hors du cycle, ou
illisible, l'appui mène au premier. Le changement est permis en roulant, comme avec le bouton
d'origine, et « Mode … » s'affiche.

#### Cycle de sources audio
L'action **Cycle de sources audio** passe à la source suivante d'un cycle composé sur la page
*Cycle sources*, en tuiles : radio, Bluetooth, USB, en ligne, CarPlay / Android Auto (au moins
deux sources ; sans réglage, radio puis Bluetooth). À chaque appui, *Source : …* s'affiche et la
voiture y passe une seconde plus tard ; deux appuis rapprochés sautent donc une source. Il
n'existe pas de commande « changer de source » : l'application demande à la source visée de
jouer, ce qui la met au premier plan, sans rien mettre en pause. La disponibilité n'est pas
vérifiée : une source sans rien à jouer reste muette, et l'appui suivant passe à la suivante,
car le cycle repart de la dernière source choisie, pas de celle qui joue.

- **SWI133, SWI68, SWI165** : par le service média SAIC, source par source.
- **SWI69, SWI131, SWI132** : le Bluetooth passe par l'application Média SAIC, comme la touche de
  source d'origine — c'est elle qui fait passer la sortie audio de la voiture en Bluetooth avant
  de lancer la lecture. L'USB vise le lecteur du port où la clé est branchée (un lecteur par
  port). « En ligne » n'est pas proposé : cette source n'existe pas sur ces firmwares.
- **CarPlay / Android Auto** : par le récepteur d'origine AllGo ; s'il n'a pas de téléphone,
  l'application essaie Android Auto sans fil par DiAuto-MG4.

#### Pop-up Pression des pneus
L'action **Pop-up Pression des pneus** (aussi depuis une bulle ou une automatisation) montre les
quatre pneus autour de la voiture vue de dessus (contour plus contrasté, #279) : pression, température
et état de chacun, tout tourné vers la voiture. Pas de minuterie : il reste ouvert jusqu'à sa croix, un toucher à côté ou un
second appui. L'unité (bar, PSI ou kPa) se choisit dans son en-tête ou dans *Réglages → Interface* ;
elle est commune au pop-up, aux bulles, à l'écran conducteur et aux automatisations (par défaut,
celle du combiné). Chaque pneu dit « Normal », « Alerte (code n) » en orange, ou « Pas de valeur ».
Les codes suivent la logique de la voix de la voiture : le code 6 n'est une alerte que s'il touche
les deux pneus d'un essieu. Pression lue en `0x21401553`–`0x21401556`, en kPa (252 = 2,5 bar au
combiné), état en `0x21401557`–`0x2140155a`, température (°C) en `0x2140155b`–`0x2140155e`, relus
toutes les 2 s.

#### Track mode
L'action **Track mode (circuit)** (#202) ouvre le *Track mode* de l'XPower caché dans l'application
d'entretien de la voiture (`com.saic.saicmaintenance`, `com.saicmotor.hmi.trackmode.MainActivity`).
Elle n'est proposée que là où cet écran existe : trouvé sur SWI133 et SWI68, absent de SWI173 et des
firmwares A9 (SWI69, SWI131, SWI132). Un second appui ramène l'écran d'avant.

#### Android Auto / CarPlay et Paramètres Android
- **Android Auto / CarPlay** : un appui ouvre Android Auto ou CarPlay selon le téléphone branché —
  MG4Control le demande au service de projection de la voiture —, un second ramène à l'écran
  précédent. Sans téléphone, un message le dit. Si un téléphone est branché par câble sans
  qu'aucune projection ne démarre, le raccourci relance sa détection (« Téléphone branché : nouvelle
  tentative de détection… ») puis ouvre Android Auto ou CarPlay dès qu'il est reconnu.
- **Téléphone branché avant le démarrage** (#251) : un iPhone ou un téléphone Android branché avant
  le démarrage de l'écran n'était vu ni par CarPlay ni par Android Auto. Option dans *Réglages →
  Avancé*, carte « Android Auto · CarPlay » (désactivée par défaut, masquée sans le service de
  projection AllGo de la voiture) : 15 s après le démarrage, 10 s après le réveil de l'écran après
  une vraie mise en veille, et dès l'activation de l'option avec un téléphone branché, si aucune
  projection n'est ouverte, MG4Control signale de nouveau le téléphone branché à la voiture, comme
  s'il venait d'être branché ; sans session 15 s plus tard, il réinitialise la prise USB et
  recommence une fois. Au démarrage et au réveil, un téléphone pas encore visible est cherché toutes
  les 4 s pendant une minute, comme le fait AA Kick. Le CarPlay filaire inverse les rôles USB : un
  iPhone qui quitte la liste USB après l'annonce a lancé CarPlay, MG4Control attend donc sa session
  (jusqu'à 30 s) au lieu de réinitialiser la prise, et le raccourci ouvre CarPlay dès qu'elle
  arrive. Un service AllGo qui ne répond pas encore n'arrête plus rien. Un téléphone Android est
  laissé à AA Kick quand cette application est installée (au démarrage et au réveil). Rien ne se
  passe en Mode Garage. Lignes du Diagnostic : `MG4_PROJ`.
- **Paramètres Android** : ouvre l'écran des paramètres d'Android, que le launcher de la voiture ne
  propose pas — celui d'Android ou d'Android Automotive selon le firmware ; si aucun ne s'ouvre, un
  message le dit. Aussi en bouton dans *Réglages → Infos*. Idée reprise du fork de **sensoyg**.

#### Garde-voiture : pré-climatisation, mode chien, camping, surveillance
Le raccourci **Garde-voiture** (#130, #180) garde la voiture **allumée et verrouillée** pendant
votre absence. Sa fenêtre démarre toujours sur « Maintenant » et se règle au toucher (le joystick
garde ses fonctions habituelles) ; la voiture doit être en P, vérifié avant toute chose.

- **Pré-climatisation** — *Maintenant* : la clim tourne 15 min, 30 min, 1 h ou 2 h. *À une
  heure*, un choix proposé dans ce mode seulement (les trois autres partent toujours tout de suite) : premier cycle, durée d'un cycle, nombre de cycles (5 au plus) et pause entre deux ; la
  clim reste coupée en attendant. Température et ventilation se choisissent dans la fenêtre, l'A/C
  tourne toujours (refroidir ou réchauffer).
- **Mode camping** (#194, *Maintenant* seulement), pour dormir dans la voiture avec le chauffage ou
  la clim, sans limite de durée. Choisir sa tuile affiche à chaque fois un avertissement. Ses propres
  réglages remplacent les durées : délai avant activation (10 s à 10 min), batterie minimum
  (10–60 %), enregistrement vidéo (si l'application caméra se pilote), écran la nuit (atténué, plein ou éteint)
  et les messages *Surveillance vidéo active* et *eCall actif*. Il a un panneau de clim complet :
  température, AUTO ou ventilation manuelle, débit en AUTO, sens de l'air, A/C, ECO, dégivrage arrière
  et recirculation ; en AUTO, les boutons visage, pieds et pare-brise sont grisés (#314), ici et dans
  les autres modes. Ces réglages sont retenus pour la nuit suivante ; le choix du camping, jamais. La
  voiture doit passer **au moins une fois en READY** (pied sur le frein) : hors READY, un écran
  « Passez en READY » attend, sans limite, avec seulement *Annuler*. READY n'est ensuite plus
  surveillé : le délai s'écoule, les portes se verrouillent **toujours**, et la voiture reste allumée,
  chauffage et clim compris, tant qu'elles restent verrouillées. Déverrouiller arrête le camping et
  remet la clim comme avant ; il s'arrête aussi sous la batterie minimum ou si la voiture roule. La
  vidéo est relancée toutes les 115 min, avant le plafond de 120 min de l'application caméra.
  *Température*, sur l'écran du camping, change la consigne pour la nuit en cours seulement, sans quitter
  AUTO
- **Mode chien** (*Maintenant* seulement) : clim pendant 2 h, écran jamais atténué, avec un message
  rassurant pour les passants et la consigne en très grand. Un avertissement rappelle de vérifier régulièrement que le mode tourne toujours.
- **Mode Surveillance** : il faut une application dashcam
  ([MG4-360-Camera-App](https://github.com/jamakr4/MG4-360-Camera-App) ou
  [MG4_Dashcam](https://github.com/Tommasov/MG4_Dashcam)) — sans elle, *Démarrer* est grisé, sauf
  si *Surveillance sans caméra* est activée (désactivée par défaut, après un avertissement : aucune
  vidéo n'est enregistrée, seulement l'écran d'avertissement). La
  voiture reste allumée et verrouillée jusqu'à 2 h, **clim coupée** (environ 0,2 kW) sauf si *Avancés*
  l'allume ; l'écran
  affiche, dans un cadre rouge fixe, « SURVEILLANCE CAMÉRA » en rouge, avec une pastille **REC** en bas à
  gauche et la durée filmée (grise et figée quand la caméra d'origine de la voiture prend la main).

**Enregistrement par l'application caméra** (#180) : avec une application caméra qu'il sait piloter,
comme une version récente de MG4-360-Camera-App, MG4Control lance l'enregistrement continu dès
*Démarrer* (durée de la surveillance plus le décompte, 120 min au plus) et l'arrête à toutes les fins.
La page *Garde-voiture* a une carte **Caméra de surveillance** : l'application détectée (relue à chaque
affichage de l'onglet), l'emplacement (choisi par l'application caméra, selon son réglage de stockage) et *Tester la clé USB*,
avec l'espace libre et, pour MG4-360-Camera-App, une durée d'enregistrement estimée. **Si plusieurs
applications savent être pilotées**, un bouton par application fixe celle qui filme : le choix vaut pour
la surveillance, l'enregistrement du camping et le test de la clé USB. Sans choix, c'est la première par
nom de paquet ; si l'application choisie est désinstallée, MG4Control revient à celle-ci et reprend votre
choix à la réinstallation.

Dans la fenêtre, une ligne dit que l'application filmera et la place sur la clé ; sinon un avertissement
s'affiche dans la colonne de droite : *Enregistrement vidéo* coupé dans *Avancés*, application que MG4Control ne
sait pas piloter, ou version trop ancienne — l'enregistrement se lance alors à la main dans
l'application. Un échec d'enregistrement n'arrête pas la surveillance. L'état renvoyé par l'application
ne sert qu'à l'affichage. MG4Control ne lance qu'une application, mais n'arrête pas une autre qui filme
déjà.

Toute application caméra peut s'y brancher en déclarant pour `com.mg4.control.action.SHORTCUT` deux
actions `<préfixe>.action.START_CONTINUOUS` et `STOP_CONTINUOUS` — et, en option, `TEST_USB_WRITE`
(contrat détaillé dans
[l'issue #96 de MG4-360-Camera-App](https://github.com/jamakr4/MG4-360-Camera-App/issues/96)). Les
applications système sont ignorées.

**Écrans** — pendant le programme, chaque mode a sa photo en plein écran, toujours sombre quel que soit
le thème (elle éblouirait la nuit). Tous affichent la batterie et la **puissance qui en est tirée, en
watts** (#210), l'heure, l'état des portes, le seuil de batterie et *Déverrouillez pour arrêter* (masqué
si les portes ne se sont pas verrouillées) :

| Mode | Affiché | Animation |
|---|---|---|
| Pré-climatisation | consigne, température extérieure, ventilation, temps restant et heure de fin, ou cycle en cours et attente du suivant | particules |
| Mode chien | message pour les passants, consigne **en très grand**, heure de départ et temps restant ; la température extérieure est en petit et à l'écart, pour que personne ne la prenne pour celle de l'habitacle | particules |
| Surveillance | titre et cadre rouges, « filmé en continu, à 360° », clim coupée ou sa consigne, pastille **REC** et durée filmée, départ, temps restant et fin | ondes bleues autour de la voiture, feux qui respirent |
| Camping | les messages choisis (titre rouge, sans cadre) ou « Bonne nuit. », consigne, température extérieure, durée, pastille **REC** | lanterne qui vacille, étoiles qui scintillent |

Les particules sont **orange et montent quand la clim chauffe, bleues et descendent quand elle refroidit**
— consigne comparée à l'extérieur, la température de l'habitacle n'étant pas lisible —, seulement quand
elle tourne ; la consigne prend leur couleur. Les animations s'arrêtent quand l'écran s'atténue.
*Température* change la consigne pendant le programme (en surveillance, seulement clim allumée ; pendant une
pause, elle attend le cycle suivant), *Cycles* montre où ils en sont, *Éteindre l'écran* le rend noir en
camping, *Masquer* laisse le programme tourner et *Arrêter* demande confirmation. La barre du haut montre
la batterie **à une décimale**, la puissance et, une fois une minute mesurée, la **puissance moyenne et
l'énergie consommée** depuis le départ (`KeeperEnergy`).

**Bilan de fin** — à la fin d'un programme (sauf un décompte annulé ou moins d'une minute), l'écran se
ferme et une fenêtre donne l'énergie, la puissance moyenne, la baisse de batterie à une décimale
(« 84,3 → 83,9 % ») et la durée, avec ce qui l'a arrêté (déverrouillage, *Arrêter*, durée écoulée,
batterie sous le seuil, voiture qui roule). Avec des événements caméra, elle s'intitule *Pendant votre
absence* (*Pendant la nuit* en camping), compte chocs, personnes et véhicules ou mouvements et les liste,
avec un bouton pour ouvrir l'application caméra (`KeeperEventsPopup`). Un court message apparaît
toujours si la voiture n'a pas pu être éteinte.

**Événements de la caméra** — une application caméra qui envoie ses événements (Rivela 360) les transmet
à MG4Control (`DashcamEvents`) : sur les écrans de surveillance et de camping, le dernier s'affiche en
pastille — type (choc, personne, véhicule, mouvement, rouge / orange / jaune), côté, distance, heure, une
petite voiture marquant le côté — avec un compteur depuis le départ ; un choc fait clignoter le cadre
rouge. Chaque événement est marqué dans la vidéo, filmée en pleine cadence autour de l'instant.

**Alerte dissuasive** (surveillance, variante B) — sur un choc ou une personne à 2 m au plus, si *Alerte
dissuasive* est active (par défaut), l'écran passe au rouge avec « ENREGISTREMENT VIDÉO EN COURS » à
pleine luminosité, l'événement et le retour à l'écran normal décompté, tant que dure la vidéo pleine
cadence (30 s au plus) ; un toucher la ferme et l'atténuation attend.

Les **boutons s'effacent en fondu** (0,8 s) après 10 s sans toucher, dans tous les modes, comptées depuis
l'écran et non depuis le décompte qui le précède. N'importe quel toucher les ramène (0,3 s) et ne fait
rien d'autre, y compris écran atténué ou noir : rien ne part d'un bouton qu'on ne voit pas. Ils restent
tant qu'une fenêtre est ouverte.

**Vos propres images** — *Raccourcis → Garde-voiture*, carte **Images des écrans** : une image par mode,
la même dans tous les profils, depuis une clé USB, les Téléchargements ou le sélecteur d'Android. JPG,
PNG ou WebP (vérifiés par le contenu), 20 Mo au plus, 1440 × 720 px conseillés, 960 × 480 au minimum.
L'image est redressée (photos de téléphone), réduite et copiée dans l'application, puis cadrée sur un
aperçu de l'écran : la glisser, zoomer (100–250 %), assombrir (0–70 %, 15 % par défaut). Avec une image
importée, la pré-climatisation, le mode chien et **tous les écrans du camping** ont les particules, et la
surveillance n'a pas d'animation. *Rétablir* ramène l'image d'origine. Les images ne sont pas dans la
sauvegarde des réglages.

Avant le décompte, un **rappel** dit de garder la clé sur soi et donne les trois façons de
déverrouiller la voiture : le petit bouton d'une poignée de porte avant, la clé (verrouiller puis
déverrouiller, même si la voiture l'est déjà) et l'application iSmart. « Ne plus me rappeler » le
coupe ; l'interrupteur *Rappel avant le départ* de la page *Garde-voiture* le remet.

Sortez avec la clé : après un décompte réglable, **MG4Control verrouille lui-même les portes** —
verrouiller avec la clé éteindrait la voiture. Avant de sortir, mettez **vous-même** les feux et
les essuie-glaces sur OFF : l'application ne s'en charge pas (l'écran de décompte le rappelle). À la fin, la clim retrouve ses réglages d'avant et
la voiture s'éteint. Tout s'arrête si la voiture est déverrouillée (elle reste alors allumée), si
elle roule, ou sous un niveau de batterie réglable. Pendant l'attente, l'écran reste normal, s'atténue (par défaut)
ou s'éteint, réglé pour chaque mode (surveillance *Normal* par défaut, mode chien toujours allumé), et
*Éteint* le rend entièrement noir. Les boutons flottants disparaissent du décompte jusqu'à la fin du programme. Sur SWI133, SWI68 et SWI165, une fiche sur l'écran conducteur montre aussi le décompte,
le temps restant et la consigne, ou la surveillance en cours avec sa clim coupée ou sa consigne.

**Réglages par mode — *Avancés*** (2.7.2, `KeeperModes`) : dans la fenêtre de lancement, un bouton
*Avancés*, retenu pour chaque mode, ajoute les réglages du mode montré, et une roue dentée ouvre
*Raccourcis → Garde-voiture*. Pré-climatisation : délai de verrouillage (10–60 s), batterie minimum
(10–40 %), écran pendant l'attente, enregistrement vidéo (si l'application caméra se pilote, coupé par
défaut : la caméra filme dès *Démarrer*, *À une heure* compris, jusqu'à la fin du programme ou la limite
de 120 minutes de l'application) et toute la clim du camping (AUTO ou manuel, débit en AUTO, sens de
l'air, A/C, ECO, dégivrage arrière, recirculation), appliquée seulement *Avancés* coché. Mode chien :
délai, batterie minimum, enregistrement vidéo (si l'application caméra se pilote) et la même clim.
Surveillance : délai, batterie minimum, écran, alerte dissuasive, enregistrement vidéo et un choix
**Climatisation**, *Coupée* (par défaut) ou *Allumée* avec la même clim que le mode chien. Ses propres réglages
et l'état de la caméra sont alors à gauche, la clim à droite. Le camping
garde ses réglages, son message, le sens de l'air, les options et la recirculation passant sous
*Avancés*. Chaque mode garde ses valeurs (`PreClimateSettings.keeper`, clés `keeper_<mode>_…`), lues
d'abord dans les anciens réglages communs ; délai et batterie valent même *Avancés* fermé. Le bouton
*Démarrer* est bleu dans tous les modes, surveillance comprise (peint sur place : `setBackgroundResource`
avec la ressource que la vue porte déjà était ignoré, et le bouton restait rouge après une surveillance) ;
il n'est gris que pour une surveillance qui ne peut pas démarrer.

Clim pendant la surveillance : `KeeperModeConfig.climateOn` (clé `keeper_watch_climate_on`) ne compte
qu'*Avancés* coché. Au départ, il devient `PreClimateRequest.survClimate`, et le programme lit `climateOff` :
allumée, la clim est relue et relancée comme dans les autres modes, la consigne se change depuis l'écran, et les
réglages d'avant reviennent à la fin. La température et la ventilation sont celles que partagent la
pré-climatisation et le mode chien.

Avec *Avancés*, le milieu de la fenêtre défile. La page *Garde-voiture* garde la fiche du combiné, le rappel
avant le départ, *Surveillance sans caméra*, la caméra et les images.

> ⚠️ **Attention**
>
> Ne laissez jamais un enfant seul dans la voiture. Le mode chien ne remplace pas une
> surveillance : une batterie trop faible, un verrouillage à la clé ou un incident couperaient la
> clim.

L'idée de verrouiller depuis l'écran en laissant la voiture allumée vient de la fonction « Keep
climate on » de [MG4Dash](https://github.com/Skittle6938/MG4Dash).

#### Boutons flottants
Des bulles posées par-dessus toutes les applications, **autant que vous voulez** (onglet Raccourcis,
page *Boutons flottants*) : un toucher déclenche le raccourci, un appui long déplace la bulle. Chaque
bulle reprend une action des raccourcis du volant, avec un titre (le nom du raccourci par défaut, qui
revient quand on vide le champ), une taille, une taille de texte et du gras au choix. Une bascule
s'affiche pleine quand elle est activée ; une valeur (température, ventilation, régénération…) s'affiche
un instant après l'appui, et un halo confirme le toucher. **Chaque profil a ses propres éléments**,
copiables vers d'autres profils, et l'interrupteur de la page vaut pour le profil choisi. Ils se cachent
en marche arrière, en Mode Garage et pendant le Garde-voiture.

La page a deux colonnes : à gauche, la liste des bulles et des barres avec leur vrai style, puis
*+ Ajouter*, *Style commun* et *Options* ; à droite, les réglages de celle qui est choisie en trois onglets —
*Contenu*, *Taille* et *Style*. *+ Ajouter* demande un *Raccourci* ou une *Information*, puis lequel ou
laquelle. *Dupliquer* copie une bulle ou une barre avec ses réglages, à la première place libre. Le panneau
suit le défilement d'une longue liste.

- **Une bulle est une barre à un seul élément** (`FloatingMerge`) : ⊕, sur la ligne *Éléments*, en ajoute un
  deuxième et la bulle devient une barre — même place, mêmes places par application, même style et même
  *Afficher dans*, icônes à la taille de la bulle. Les réglages propres à une bulle (*Affiche*, titre, taille du
  texte, largeur) laissent la place à ceux d'une barre (sens, taille des éléments, espacement). Quand il ne
  reste qu'un élément, la bulle revient avec ses réglages. Les deux restent enregistrées sous deux types,
  `FloatingButton` et `FloatingBar`, avec leur rang dans la liste (`pos`) ; une barre qui n'avait déjà qu'une
  icône devient une bulle-icône à l'ouverture de la page

- **Barres flottantes** (#328, `FloatingBar`) : plusieurs éléments sur un même fond, chacun un raccourci ou
  une information ; autant de barres que vous voulez, à l'horizontale ou à la verticale. Éléments de 44 à
  96 dp (60 par défaut), espacement de 12 à 64 dp (32). Toucher entre deux éléments ne lance rien ; un appui
  long n'importe où déplace la barre. Une icône montre celle choisie, sinon celle de l'application ouverte,
  sinon le symbole du raccourci ; une bascule activée a un rond plein. Une barre qui ne tiendrait pas à
  l'écran est refusée, avec un message
- **Des informations dans une barre** (`BarCells`, `InfoTexts`) : les mêmes valeurs que les bulles
  d'information, en *Icône + valeur* (par défaut), *Icône au-dessus* ou *Valeur* ; les deux derniers seulement
  à la verticale. Rien au toucher par défaut, ou un raccourci. Chaque case a une **largeur fixe**,
  mesurée sur la plus longue valeur qu'elle peut montrer, dans la langue et l'unité du moment : la barre ne
  bouge jamais ; cinq fois la taille d'une icône au plus, au-delà le texte rétrécit, puis se coupe
- **Placement libre** : un élément reste là où il est lâché, jusqu'au bord droit dans une application en
  plein écran (la place vraiment laissée par le menu est mesurée sur une fenêtre invisible d'un pixel).
  Lâchée sur la **barre noire du haut** (#222), une bulle en prend la hauteur et retrouve sa taille quand
  on l'en sort ; une barre passe par-dessus sans changer. Le menu de gauche, affiché, reste au-dessus
- **Une place par application** (#328, `FloatingPlaces`) : enregistrée au lâcher pour l'application au
  premier plan ; ailleurs, la dernière place utilisée. *Réinitialiser* les oublie toutes
- **Afficher dans** (`ShowApps`), propre à chaque élément : les applications installées, avec Android
  Auto, CarPlay, MG4Control et l'écran d'accueil, toutes cochées par défaut, avec une recherche, *Tout
  cocher* et *Tout décocher*. Une application installée plus tard est cochée, sauf si l'on est passé par
  *Tout décocher*. Tout reste visible sur la page de réglage. Remplace l'option commune *masquer dans
  certaines applications* (#261), dont les applications sont décochées sur chaque élément existant au
  premier démarrage (`FloatingProfiles.migrateHideApps`)
- L'application au premier plan est lue chaque seconde, et seulement si une place ou *Afficher dans* en
  dépend : un changement peut prendre jusqu'à une seconde. Elle est lue par `CentralTasks` : Android 9
  donne les tâches de tous les écrans, la dernière active d'abord, et l'application SAIC du combiné
  (`ClusterModuleSettings.IMAGE_APPS`), lancée sur l'autre écran pendant le démarrage, est donc écartée.
  Sinon, elle passait pour l'application à l'écran après un démarrage à froid, et un élément réservé à
  l'accueil restait caché jusqu'à l'ouverture d'une autre application. La zone clim par-dessus Android
  Auto / CarPlay, la demande à MG4Link et les raccourcis qui ramènent à l'écran d'avant la lisent de même
- **D'une place à l'autre** (#328) : un élément qui a une autre place dans la nouvelle application s'efface, puis
  réapparaît à la sienne une fois l'écran établi — le menu de la voiture suit parfois l'application avec un peu
  de retard ; son état est retenu pour chaque application, sinon 0,4 s sans changement, 1 s au plus. Un raccourci
  qui ouvre une application efface les éléments dès l'appui et fait relire l'application toutes les 100 ms ; si
  rien ne s'ouvre, ils reviennent après 2 s. Effacé, un élément ne réagit pas au toucher
- **Accrochage** : Android place une fenêtre par rapport au bord libre de l'écran, qui bouge quand le menu de la
  voiture ou la barre noire apparaît ou disparaît. Les fenêtres sont donc placées dans l'écran réel
  (`FLAG_LAYOUT_IN_SCREEN`) et accrochées au côté que le menu ne touche jamais : le droit, ou le gauche si le
  menu est à droite
- **Bulles d'information** (#236) : au lieu d'un titre, une bulle peut afficher une valeur lue sur
  la voiture — batterie, autonomie, température extérieure, vitesse, puissance de la batterie, **consommation en
  direct** (même calcul et mêmes unités que sur l'écran conducteur, la puissance en kW sous 5 km/h), consigne de clim, mode de
  conduite, régénération, profil, volume, heure, **altitude** (#254), **compteur kilométrique**
  (#268), pression et température de chaque pneu, temps depuis READY en chronomètre (« 12:34 », puis
  « 1:02:03 » ; sans les secondes au choix, #329 : « 10 min », puis « 1:02 h »), les six **compteurs de
  trajet** (moyenne, distance, vitesse moyenne, énergie consommée, énergie
  récupérée, coût du trajet, avec leur unité, l'énergie brute ou nette et la période — cf. écran conducteur)… —, en
  *Valeur*, *Libellé + valeur* ou *Icône + valeur*. Au toucher : lancer l'action, ou rien (affichage seul ; l'appui long déplace toujours la
  bulle). Une bulle créée pour une information n'a pas de raccourci : passée à *Titre* ou *Icône*, elle prend
  le nom et le symbole de cette information, et ne fait toujours rien au toucher tant qu'aucun raccourci
  n'est choisi. Une valeur oui / non la colore comme une bascule ; l'heure, la vitesse, la puissance, la consommation en direct et les
  compteurs de trajet sont relus chaque seconde, le reste toutes les 5 s, « — » quand la valeur est illisible
- **Style commun** (`BubbleStyle`), pour tous les profils : couleur (neuf pastilles ou le sélecteur de
  teinte, bleue par défaut), opacité du fond (0 à 100 %), fond sombre, teinté, clair ou noir, bordure ou
  non, et **atténuation au repos** (40 % après 5 s sans toucher ; un toucher lance l'action et rend
  l'élément net). Chaque élément le suit (*Commun*) ou a le sien (*Personnalisé*, qui part du style
  commun). Un élément réglé avant cette fonction garde son allure : il est *Personnalisé* dès qu'un de ces
  réglages avait été changé. Une bascule active reste opaque à 60 % au moins ; sous 35 %, le texte prend
  un contour
- **Largeur** d'une bulle (#222) : *Automatique* ou *Fixe* (60 à 240 dp, elle ne change plus avec sa valeur)
- **Bulles-icônes** : *Affiche* Titre, Information ou **Icône** — l'icône de l'application quand le
  raccourci ouvre une application (application, raccourci perso, Android Auto / CarPlay), ou l'un des
  190 symboles Material, choisi dans une fenêtre à catégories et recherche, avec ou sans le titre. Une bulle d'information en *Icône + valeur* peut aussi changer d'icône. Une bulle peut
  lancer directement une application

#### Raccourcis perso
Onglet Raccourcis, page *Raccourcis perso* (#172, 20 au plus), avec un bouton **Tester**. Un
raccourci perso peut :
- ouvrir une application ;
- lancer une de ses fonctions : ses raccourcis Android, ou celles que son développeur expose à
  MG4Control par l'action `com.mg4.control.action.SHORTCUT` ;
- envoyer une diffusion (avec extras) ;
- ouvrir un lien ;
- appeler un webhook, en HTTPS seulement (version en ligne).

Un webhook peut **demander une valeur** à l'envoi (#303) : une heure (par 5 minutes), un nombre ou un
texte, avec une question facultative ; la dernière valeur est proposée la fois suivante. `{value}`,
`{date}` (aujourd'hui) et `{tomorrow}` (AAAA-MM-JJ) sont remplis dans l'adresse et le corps. Un **jeton**
facultatif part en `Authorization: Bearer` ; avec un jeton, aucune redirection n'est suivie, et rien ne
part tant que l'écran est sur son horloge d'usine. La fiche défile, *Tester / Annuler / Enregistrer*
restant visibles en bas.

Il s'attribue ensuite aux boutons du volant, aux raccourcis avancés et aux boutons flottants. Les
cibles système (`android.`, `com.android.`, `com.saicmotor.`, `com.mg4.control.`) et les liens
`intent:` sont refusés, et l'adresse d'un webhook est masquée dans le journal.

### Automatisation
Six sous-onglets en pastilles : **Profils**, **Climatisation**, **Écran**, **En quittant**, **Sons**
et **Mes automatisations** (ci-dessous).

- **Application d'un profil selon la température extérieure** : seuil, sens
  (inférieure/supérieure), profil à appliquer, exécution directe ou bandeau de confirmation
- **Application d'un profil selon la batterie** : quand le niveau passe sous un seuil réglable au
  curseur (5–60 %), au démarrage comme en roulant ; une fois par épisode, réarmée à chaque
  démarrage ou après une recharge ; exécution directe ou bandeau de confirmation
- **Bandeau de confirmation** : la question se pose en bas de l'écran, sans masquer la navigation
  — la mesure et son seuil, le profil proposé, NON et OUI. Elle se répond au doigt ou au joystick
  droit du volant (OUI présélectionné) ; NON, ou le délai des pop-ups écoulé, et rien n'est appliqué
- **Luminosité automatique au démarrage** : au passage en READY, l'écran prend une luminosité
  choisie d'après les feux et/ou la météo — au moins une source, les feux seuls par défaut.
  **Feux seuls** (ni données mobiles, ni GPS ; seul mode de la version hors ligne) : deux
  luminosités réglables, feux éteints (80 % par défaut) et feux allumés (20 %) ; les curseurs
  descendent à 0 % (5 % sur les firmwares A9).
  **Météo** (case à cocher, elle consomme un peu de données) : une courbe à quatre points réglables
  (nuit, crépuscule, temps couvert, plein soleil) associe la luminosité à la lumière extérieure.
  La voiture ne mesurant pas la lumière, elle est estimée d'après la hauteur du soleil (position
  GPS + heure, calcul sans réseau) et la prévision d'ensoleillement
  [Open-Meteo](https://open-meteo.com) sur une grille de 25 points autour de la voiture (zone
  d'environ 60 × 60 km : en roulant, la météo de l'endroit où l'on est), mise en cache pour 3 jours
  et actualisée toutes les 8 h au plus ou en sortant de la zone (~10 Ko par requête), position
  arrondie à ~10 km. Avec les feux en plus, feux de position allumés (garage, tunnel, nuit) :
  point Nuit de la courbe. Option « Ajuster la luminosité pendant la conduite » : réajuste aussi à
  chaque bascule des feux (tunnel) et, avec la météo, dès que la lumière estimée s'écarte de
  10 points ; un réglage à la main suspend tout jusqu'au prochain démarrage. Changements en fondu
  d'une seconde. Bouton « Tester maintenant »
- **Coupure du chauffage de la batterie** : coupe le chauffage intelligent de la batterie après un
  temps réglable au curseur (5 à 120 min, 30 par défaut). Le décompte part de l'activation, en
  roulant ou à l'arrêt — écran d'origine, fenêtre « température basse » de SystemUI, MG4Control
  ou raccourci —, ou du démarrage si l'option était déjà activée, et ne vaut que pour le trajet en
  cours. Un message s'affiche à la coupure
- **Déclenchement A/C via la température** : deux règles indépendantes (température supérieure /
  inférieure), chacune avec son seuil, sa consigne, sa ventilation, le sens de l'air (ligne *Air* :
  visage, pieds, pare-brise avant, lunette arrière, ou Inchangé — #177), le mode automatique et la
  recirculation. Le sens de l'air est posé en dernier. Avec la ventilation automatique, visage, pieds
  et pare-brise sont grisés et jamais écrits (#314) ; la lunette arrière et la recirculation sont
  posées juste après l'entrée en AUTO, puis vérifiées — AUTO compris : si la voiture l'a quitté, le
  journal le dit
- **Média en quittant la voiture** (anciennement baisse du volume) : au moment du départ, le
  volume média descend au niveau choisi au curseur — il n'est jamais remonté s'il est déjà plus
  bas — ou, au choix, le média se met en **pause** ; la lecture ne reprend alors que si c'est
  MG4Control qui l'avait arrêtée. Sur les six firmwares. Là où la voiture signale ses portes (SWI133,
  SWI132), le déclencheur est l'ouverture d'une porte avant, avec choix des portes et restauration
  à la fermeture ; ailleurs, faute de capteur atteignable, c'est la **sortie du mode READY** qui
  sert de signal et la restauration, si elle est demandée, se fait au retour en READY. Option
  coupée, ces réglages restent lisibles mais grisés
- **Sons** (#161) : vos propres sons, importés d'une clé USB (MP3, M4A, AAC, OGG, WAV ou FLAC,
  30 s au plus ; le fichier est copié, la clé peut être retirée), joués à des moments choisis —
  démarrage de MG4Control, entrée ou sortie de READY, passage en P ou en D, porte avant ouverte
  (SWI133 et SWI132), profil appliqué. Autant de sons que de moments, chaque moment n'appartenant
  qu'à un son. **Canal des sons**, commun à tous les sons (et à l'action *Jouer un son*) :
  **Navigation** par défaut — le son passe comme une annonce du GPS, la musique baisse un instant et
  la source ne change pas ; le volume de chaque son s'applique au volume de navigation de la voiture
  (SmartSound type 4 sur l'ancien SDK, type 2 sur les firmwares A9), puis il est rendu, sauf s'il a
  été changé entre-temps. **Média**, le fonctionnement d'avant : le volume média est réglé, la
  musique se met en pause, et la source audio d'avant est remise ensuite (#190). Les volumes réglés
  avant sont convertis une fois vers l'échelle de la navigation ; un choix Média est gardé. Un
  déclenchement pendant la lecture est ignoré ; les sons peuvent être réservés à certains profils
- Chaque automatisation s'ouvre dépliée si elle est active, se déplie quand on l'active et se
  replie quand on la coupe ; entre-temps, son chevron — ou son titre — déplie ou replie librement le
  paramétrage

#### Fermeture automatique des vitres électriques
Carte construite comme les autres automatisations : interrupteur d'activation à côté de la
description, réglages dépliés au chevron (carte ouverte d'office quand l'option est activée).

- **Fermeture en quittant la voiture** — voiture en P et fermeture armée : quand la voiture sort
  du mode READY (ceinture détachée et porte conducteur ouverte, ou extinction), toutes les vitres
  se ferment après le délai choisi ; un retour en READY avant la fin annule. L'armement se règle (vitesse atteinte
  et/ou durée d'allumage, l'une ou l'autre ou les deux), le délai va de 0 à 30 s, et un bip
  d'avertissement facultatif, au volume réglable, peut accompagner le décompte. Option coupée,
  ces réglages restent lisibles mais grisés.
- **Durée de course** — seule la vitre conducteur a un capteur et sa course automatique
  d'origine ; les trois autres reçoivent une impulsion de durée réglable (5 s par défaut).
- **Avancé : calibrage par vitre** — mesure la course réelle de chaque vitre, plus juste que la
  durée générale ; les mesures restent enregistrées si l'option est désactivée.

- **Impulsion** (#282) — les raccourcis et actions d'automatisation *Ouvrir / Fermer toutes les vitres
  par impulsion* bougent les quatre vitres un court instant, de 0,2 à 2 s (0,5 s par défaut), d'où
  qu'elles soient : pour les entrouvrir au soleil, par exemple. Les boutons *Ouvrir* et *Fermer*
  essaient la durée.

Durée de course, calibrage et impulsion restent réglables option coupée : ils servent aussi aux
raccourcis des vitres.

> ⚠️ **Attention**
>
> Les courses commandées par l'application n'ont pas l'anti-pincement du véhicule, sauf sur la
> vitre conducteur. Personne près des vitres pendant une fermeture, et en particulier pendant une
> fermeture automatique, qui part alors que vous êtes déjà dehors.

#### Mes automatisations
Vos propres règles **Quand / Et si / Alors** (#201), dans un éditeur plein écran sur une seule
colonne, façon Home Assistant. Les automatisations ci-dessus restent à part, telles quelles.

> ℹ️ **Note**
>
> Expérimental : chaque déclencheur, condition et action n'a pas encore été essayé en voiture.
> Vos retours sont les bienvenus.

- **Quand** : un capteur du véhicule qui bascule vers vrai, vers faux ou dans les deux sens, qui
  passe au-dessus ou en dessous d'un seuil, qui devient, n'est plus ou change — chacun **pendant**
  la durée de votre choix (« Tout de suite » par défaut) —, une heure, toutes les X minutes, lever ou coucher du soleil (± décalage), démarrage de l'écran, passage en READY ou sortie
  de READY, passage en P ou en D, porte avant ouverte ou portes avant refermées (là où la voiture le
  signale), charge, prise, verrouillage, **clignotant** (éteint, gauche, droit, warnings — relu toutes
  les 250 ms tant qu'une automatisation s'en sert), téléphone connecté ou déconnecté, **un téléphone
  précis** qui ouvre ou quitte Android Auto / CarPlay (#320), changement de profil actif, lancement
  manuel…
- **Et si** : groupes *Toutes* / *Au moins une* / *Aucune*, imbriqués sur trois niveaux — heure,
  jours, saison, hasard, variables, lieux (GPS) et une soixantaine de valeurs du véhicule et
  d'Android (**puissance de la batterie** en kW, négative en récupération, de −150 à 320 kW, aussi
  déclencheur et bulle d'information mais pas sur l'écran conducteur, #309 ; récupération, ADAS, clim, sièges, verrouillage, luminosité, volume, Wi-Fi, Bluetooth,
  Android Auto / CarPlay, média, appel, soleil levé, altitude, **compteur kilométrique** (0 à
  500 000 km par pas de 500), pressions et températures des pneus, alerte pneu, courant de charge AC,
  clignotant…). *Android Auto / CarPlay* propose aussi *Avec le téléphone…* et *Pas avec le téléphone…*
  (#320, signal `PROJECTION_PHONE`) : l'adresse du téléphone en projection, demandée au service AllGo de la
  voiture (`ProjectionReader`) et comparée aux téléphones appairés, sans attendre la connexion Bluetooth. Si
  le service ne répond pas ou ne donne pas l'adresse, la valeur est inconnue et l'automatisation ne part pas
- **Alors** : réglages du véhicule et de la clim (aussi à la valeur d'une variable, `$NOM`),
  luminosité, volume, média (dont lecture et pause), vitres, son (bip avec son volume, ou vos sons
  importés d'une clé USB, 12 au plus, au volume choisi), ouvrir une application, raccourci perso, lancer,
  activer ou arrêter une autre automatisation, retenir une valeur dans une variable, ajouter ou
  retirer, attendre, attendre que, Si / Sinon, Répéter, **question Oui / Non** en bandeau — un bloc à
  trois branches, *Si Oui*, *Si Non*, *Sans réponse*, puis la suite (#301 ; une ancienne question garde
  son comportement ; le bandeau montre le nom de l'automatisation en titre et la question sur deux
  lignes au plus) —, navigation,
  actions Android (retour à l'accueil, retour, fermer une application, ouvrir une page des paramètres),
  données en direct vers ABRP, **courant de charge AC**, **démarrer / arrêter la charge**, **verrou de
  la prise** ; le **sens de l'air** se choisit avec les trois boutons de bouches de la page Clim
  (#275), cumulables, le dernier allumé restant allumé, et se lit « Visage + Pieds » dans le résumé ;
  Wi-Fi, Bluetooth et point d'accès à l'essai. « Lire un texte à voix
  haute » n'est plus proposé (la voiture n'a pas de moteur vocal Android) ; une action existante
  passe par la voix de la voiture sur SWI133 et SWI132
- **Options** : que faire si elle est redéclenchée avant d'avoir fini (laisser finir ou
  recommencer), anti-rebond, seulement en READY

Chaque choix se fait dans une fenêtre à étapes, avec Retour et un chemin touchable ; une longue
liste s'ouvre en grand, avec catégories, recherche et « Récents ». Déclencheurs, conditions et
actions se choisissent de la même façon : **une tuile par option**, rangée dans sa catégorie, puis
**son mode au toucher** — « Clim » est une seule tuile, qui propose *Régler sur…* ou *Bascule* ; un
capteur propose ses modes et les raccourcis qui en relèvent sous leur nom (*La voiture passe en
READY*, *Début de charge*…). La recherche ne montre que les tuiles, et les trouve aussi par les mots
de leurs modes (« début de charge » trouve *En charge*). Les valeurs se règlent aux
boutons − et +, sans clavier. Rien n'est enregistré avant *Enregistrer*, et *Tester* lance la
version affichée. Des **modèles** servent de départ, dont l'arrêt du volant ou d'un siège chauffant
après un temps (#173) et la luminosité selon le soleil (#198). La page garde 30 règles au plus, un
interrupteur général, l'historique des 20 dernières exécutions avec leur journal, les variables
(renommées partout d'un coup, modifiées ou supprimées) et les lieux (renommés, agrandis, déplacés à
la position actuelle ou supprimés) ; export et import en JSON (Téléchargements, clé USB ou autre
dossier — une règle importée arrive coupée) : **Partager**, sur chaque carte, exporte cette
automatisation seule, dans un fichier à son nom ; *Exporter* propose toutes les automatisations ou une
sélection à cocher, et *Importer* demande quel fichier lire quand il en trouve plusieurs. Le chauffage
des sièges se lit Arrêt / Faible / Moyen / Fort. Une règle se lance aussi depuis une touche ou une bulle
(*Lancer une automatisation*) ; sous son déclencheur *Bouton, bulle ou automatisation*, l'éditeur dit
ce qui la lance. Deux pastilles sur la carte comptent ses **lancements** et ses **refus** (en
orange), hors *Tester* ; la dernière exécution se lit « 2 actions réussies, 0 en échec », et
l'historique donne le vrai résultat de chaque action (faite, envoyée ou en échec, avec la raison).
L'**import garde les liens** entre automatisations, lieux, profils, sons, raccourcis et comptes
ABRP : une fenêtre liste ce qui a été relié automatiquement ou par son nom, et fait choisir un
remplaçant pour ce qui manque (ou *Plus tard*). Chaque menu ⋮ propose **Copier** et **Couper** ; *Coller* n'apparaît
que là où l'élément a sa place (type de section, profondeur) et refuse une automatisation qui se
lancerait elle-même. La carte d'une règle résume ce que fait un bloc Si / Sinon (« si X → A ;
sinon → B ») ; le sélecteur *Toutes / Au moins une / Aucune* s'intitule « Conditions remplies : » et
n'apparaît qu'à partir de deux conditions.

**Données en direct vers ABRP** (#188, version en ligne seulement) : l'action *ABRP : données en
direct* envoie à A Better Route Planner le niveau de batterie, la puissance, la vitesse, l'état de
charge et, si vous l'acceptez, la position, pour un compte choisi ; la même action, réglée sur
*Arrêter l'envoi*, le coupe.
Les comptes se gèrent dans *Mes automatisations › Comptes ABRP* : saisis à l'écran, ou importés du
fichier `mg4control_abrp.txt` d'une clé USB (un fichier modèle commenté est fourni, avec la clé API
par compte ou commune). Cadence réglable en roulant, en charge et à l'arrêt. La clé partagée de
MG4Control est limitée par ABRP à 2 envois par seconde pour tous les utilisateurs réunis : un
avertissement le rappelle tant qu'elle est choisie et renvoie vers une clé personnelle gratuite. Le
modèle **ABRP selon le profil** suit le profil actif.

La voiture n'est relevée (toutes les 2 s) que si une règle active en a besoin, et une règle ne part
que sur un « vrai » franc : une valeur illisible ne déclenche rien, et « devient vrai » exige
d'avoir vu « faux » d'abord. Les écritures passent par le même verrou de vitesse que le reste de
l'application ; la position vient du fournisseur `fused` de la T-Box, puis du GPS. Le Mode Garage
suspend toutes les règles.

### Gestion de profils
- Sauvegarde jusqu'à **10 profils** personnalisés (5 avant la 2.6.9)
- Application instantanée d'un profil en un clic
- Application automatique du profil par défaut **au démarrage du véhicule**, au **READY**, ou les deux
- **Association Bluetooth** : un profil peut être lié à un appareil et s'applique à sa connexion. Au
  démarrage du service, les appareils appairés sont interrogés (`BluetoothDevice.isConnected()`, cachée,
  ouverte à une application signée plateforme) et ceux déjà connectés sont ajoutés : après une mise à
  jour, un plantage ou un démarrage tardif, la condition *Téléphone connecté*, le profil Bluetooth au
  READY et la ligne Android Auto du journal ne ratent plus un téléphone connecté avant (rien n'est
  retiré, rien en mode Garage ; ligne de journal `[BT] déjà connectés au démarrage`)
- **Sauvegarde automatique dans la mémoire du véhicule** : elle survit à la désinstallation de
  l'application, et à la réinstallation une fenêtre liste les profils retrouvés et propose de les
  restaurer
- Précédence entre déclencheurs : manuel → température → Bluetooth → profil par défaut

### Statistiques
Entrée du menu principal, **désactivée par défaut** : tant qu'elle n'est pas activée, rien n'est
relevé. Tout reste dans la voiture, dans un fichier privé de l'application ; rien n'est envoyé
ailleurs, sauf export demandé. Trois sous-onglets :

- **Général** : résumé sur 30 jours ou sur tout l'historique — distance, consommation, énergie
  consommée, récupérée et rechargée, coût. Réglages : prix du kWh en charge lente et en charge rapide
  (jusqu'à 100 000, pour toutes les monnaies), monnaie, batterie de la voiture (51, 64 ou 77 kWh)
  et son **état de santé** (SOH), filtre des petits trajets, durée de conservation (30 jours à 1 an, 3 mois par défaut) et
  « Tout supprimer », à côté d'**Exporter**
- **Trajets** : chaque trajet avec sa durée, sa distance, sa consommation, le détail de l'énergie
  et, déplié, son **graphique de consommation** ; une rangée **Profil** filtre les trajets
- **Recharge** : énergie rechargée, coût et sessions AC / DC, y compris les charges faites pendant
  que le boîtier dormait

Trajets et recharges s'affichent par 50, avec *Afficher 50 de plus* et *Tout afficher*.

**Par profil** (#206) : chaque trajet est découpé selon le profil actif. Un changement de profil
en route en fait un trajet **« Mixte »**, dont le détail donne la répartition ; une portion de
moins de 0,5 km se fond dans sa voisine. Filtré sur un profil, l'onglet ne compte que la part de ce
profil (« 24 km sur 61 km »). Les recharges ne sont pas filtrées.

**Graphique de consommation** : des barres le long du trajet, colorées selon la consommation (sous
14, de 14 à 22, au-delà de 22 kWh/100 km), la récupération sous zéro. Leur largeur est choisie à
l'affichage — 120 barres au plus, jamais moins de 200 m : 15 barres de 200 m pour 3 km, des barres
de 2,5 km pour 300 km. Deux boutons, **Vitesse** et **Dénivelé**, ajoutent chacun une bande sous
les barres, jamais deux échelles sur le même graphique ; le choix vaut pour tous les trajets.
L'énergie vient de la puissance intégrée à la seconde (les compteurs au dixième de kWh sont trop
grossiers à cette échelle) ; un point est gardé par relevé de 10 s, avec l'altitude GPS (environ
5 Ko par heure). Un trajet d'avant la 2.7.0 n'a pas de graphique.

**Export CSV** (#206) : *Exporter* écrit trois fichiers prêts pour un tableur — trajets, recharges
et portions de trajet par profil — dans Téléchargements/MG4Control, sur une clé USB (dossier
MG4Control) ou dans un dossier au choix. La dernière destination est retenue, un fichier du même nom
est remplacé, et chaque fichier est écrit jusqu'au support avant d'annoncer « Enregistré ». La
colonne `odometer_km` donne le kilométrage total de la voiture à la fin du trajet (vide pour un trajet
enregistré avant cette version).

D'où viennent les chiffres :

| Mesure | Source |
|---|---|
| Bornes d'un trajet | Le contact — les compteurs d'énergie de la voiture repartent de zéro au même moment |
| Distance | Intégration de la vitesse à la seconde en roulant (repli sur les relevés de 10 s si une valeur manque) ; l'odomètre, qui ne publie que le kilomètre entier, sert de garde-fou |
| Énergie d'un trajet, SWI133 et SWI132 | Compteurs de la voiture, au dixième de kWh : total, climatisation, accessoires, récupération |
| Énergie d'un trajet, autres firmwares | Leurs compteurs restent à zéro : tension × courant de la batterie, relevés chaque seconde en roulant. Le détail se limite à « Moteur » et « Climatisation et autres », au kWh entier |
| Énergie d'une charge, alternatif | Écart de pourcentage × capacité retenue : capacité utile de la batterie choisie × état de santé |
| Énergie d'une charge, continu | Mesurée pendant la charge (tension × courant) ; la partie non vue est estimée d'après une table apprise par tranche de 1 % (cf. *Charges rapides*) |
| Type et puissance d'une charge | Type lu sur la voiture (alternatif ou continu) ; puissance mesurée si le boîtier est éveillé pendant la charge, sinon calculée (énergie ÷ durée) et annoncée comme telle |

Règles à connaître :
- **Charge de nuit** : le boîtier s'éteint pendant la charge et rien n'est relevé. Au réveil, le
  pourcentage est comparé au dernier relevé et la charge est **reconstituée**. On peut la
  **compléter** — type de prise, heures de début et de fin, aux boutons − et + — pour obtenir sa
  puissance moyenne
- **Coût d'un trajet** : il suit le **prix moyen de l'énergie réellement rechargée** sur la période,
  pas le tarif domicile — sans quoi un plein en borne rapide disparaîtrait du coût. Le tarif d'une
  charge se **corrige** depuis son détail ; le prix moyen et le coût des trajets suivent
- **Consommation d'une période** : calculée sur les totaux, pas en moyennant les trajets — un trajet
  de 2 km pèserait sinon autant qu'un trajet de 200 km
- **Précision affichée** : quand l'incertitude d'une consommation dépasse 10 % (trajet court, compteur
  au dixième de kWh), elle s'affiche avec « ≈ » et sans décimale
- **Petits trajets** : filtre désactivé par défaut ; activé, un trajet plus court que la distance
  choisie (1 km par défaut, de 0,1 à 50 km) n'est pas enregistré
- **Batterie et état de santé** : l'état de santé se règle de 50 à 100 % par pas de 0,5 %, aux
  boutons − et + (maintenus, ils défilent), et la capacité retenue s'affiche dessous. 100 % par
  défaut : un concessionnaire ou une application OBD peut le mesurer. Changer l'un ou l'autre recalcule
  les recharges enregistrées d'après le pourcentage — une énergie mesurée ne bouge pas ; tant que la
  batterie n'a pas été confirmée, l'onglet Recharge le rappelle
- **Charges rapides** : le pourcentage affiché ne suit pas l'énergie entrée (de 62,8 à 70,1 %,
  5,0 kWh mesurés côté batterie, quand l'écart de pourcentage n'en comptait que 4,2). L'énergie
  d'une charge en continu est donc **mesurée** pendant la charge, relevée toutes les 2 s, pop-up de
  charge activé ou non. L'écran central s'éteint au verrouillage : la partie non vue — la fin, ou
  le début si l'écran s'est rallumé en pleine charge — est estimée d'après une **table apprise par
  tranche de 1 %**, nourrie par chaque tranche vue en entier (une tranche sert dès deux mesures,
  les plus récentes comptent davantage, une mesure invraisemblable est refusée). Une charge jamais
  vue est estimée tranche par tranche, ou d'après le pourcentage tant que la table est vide. Le
  détail de la charge dit d'où vient son énergie : *mesurée pendant la charge*, *mesurée en
  partie*, *estimée d'après les charges déjà vues* ou *estimée d'après le niveau de batterie*. Les
  charges en alternatif, longues et faites surtout écran éteint, restent calculées d'après le
  pourcentage
- **Coupures** : le trajet en cours est enregistré après chaque relevé, et un trajet interrompu par
  l'extinction du boîtier est clos au démarrage suivant. L'historique est écrit dans un fichier
  temporaire puis renommé : une coupure d'alimentation ne le tronque jamais
- **Horloge** : un boîtier réveillé par la charge peut repartir sur son horloge d'usine (2019) ; les
  relevés datés d'avant 2025 sont écartés

### Écran conducteur
Option de *Réglages → Interface*, **désactivée par défaut**, partout où l'application SAIC du
combiné est installée (**SWI133, SWI68, SWI165**, et tout autre firmware qui l'a, #231) : un module MG4Control s'affiche au centre du combiné, derrière le volant, à la place de
la page d'origine des onglets Navigation et Musique.

Le combiné est un calculateur à part. Seul un carré de **260 × 260 px**, au centre, vient de
l'écran central : SAIC l'y dessine avec une application système (`clusterprojection`), sur le second
écran d'Android (n° 1, 800 × 480). MG4Control pose sa fenêtre exactement sur ce carré, avec le fond
de cette application pour s'y fondre, dès le démarrage de l'application — sans attendre le READY.
Sur les firmwares **A9** (SWI69, SWI131, SWI132), cette application n'existe pas et le combiné
dessine tout lui-même : rien ne peut s'y afficher, et la carte n'apparaît pas dans les réglages.

| Module | Jauge | Grand chiffre | Pied |
|---|---|---|---|
| **Consommation** | Anneau gradué, échelle logarithmique jusqu'à 3 000 Wh/km (300 kWh/100 km) | Wh/km ou kWh/100 km en roulant ; kW consommés à l'arrêt (sous 5 km/h) ; en récupération, une consommation négative en bleu (25 kW récupérés à 60 km/h : −41,7 kWh/100 km), les kW récupérés sous 5 km/h | Moyenne du trajet · énergie récupérée |
| **Puissance** | Arc gradué de 60 kW récupérés (à gauche) à 320 kW (à droite), échelle logarithmique | kW entiers en roulant (une décimale à l'arrêt), négatifs en récupération ; dessous, en grand, la consommation instantanée, négative et bleue en récupération | Moyenne du trajet, seule et centrée — la batterie est déjà sur le combiné |

- **Vos propres modules** (2.7.1) : autant que vous voulez, communs à tous les profils, chacun avec
  son nom, son centre — **Consommation**, **Puissance**, **Pneus**, **Graphique** ou **Aucun** —, son
  style, son unité et ses cases : 4 autour d'une jauge, 10 sans jauge. « Onglets du combiné » les range pour les onglets Navigation et Musique (à
  avancer, reculer, retirer, « + Ajouter »), par profil ; le n° 1 s'affiche au démarrage. « Mes
  modules » les liste avec les onglets et profils qui s'en servent ; *+ Nouveau module* ouvre
  directement la personnalisation, *Dupliquer* crée « … Copie », *Supprimer* le retire aussi des
  onglets de tous les profils. La mise à jour a repris les réglages d'avant en modules, sans rien
  changer à l'écran. Le module suit l'onglet affiché sur le combiné (`IPK_CLUSTER_TAB_BTN_STS`) ;
  ordinateur de bord, pression des pneus et réglages sont dessinés par le combiné lui-même et
  gardent leur page
- **Modules au joystick droit** : une fois le joystick basculé sur l'écran conducteur avec le bouton de
  bascule du volant (`SWC_FUNCTION_CHANGE_SWA` = 1), Bas affiche le module suivant de l'onglet
  Navigation ou Musique et Haut le précédent, en boucle, si l'onglet a au moins deux modules ; rien
  n'est dessiné par-dessus (#268). La touche est seulement observée : le service d'accessibilité n'est
  pas nécessaire, et un raccourci avancé posé sur cette touche n'y part pas : elle est laissée à la
  voiture. Le
  module choisi est retenu par profil et par onglet jusqu'au prochain démarrage. *Module suivant* et
  *Module précédent* sont proposés aux boutons flottants et aux automatisations, quel que soit l'écran
  que commande le joystick ; ils ne le sont plus aux boutons du volant : ceux qui portaient *Module
  suivant* sont libérés, et un message l'explique au lancement
- **Clic central du joystick** (#295, `ClusterPress`) : joystick sur l'écran conducteur, chaque module
  peut avoir une action à l'appui *court* et une à l'appui *long*, réglées dans son éditeur — *Rien*
  (par défaut), *Remettre les compteurs à zéro* (blocs choisis parmi l'information principale du module
  Consommation et les cases des compteurs de trajet, les autres gardent leur compte ; un second appui
  dans les 3 s confirme) ou *Vue suivante* (module Graphique : 20 → 50 → 100 km). Un bandeau sur le
  module confirme ; *Aide du clic central* (réglages communs, désactivée par défaut) montre 3 s en bas du
  module ce que font les deux appuis. Le clic n'est pris que sur les onglets Navigation et Musique,
  quand le module a une action ; sinon, un raccourci avancé posé sur cette touche part
- **Page de l'onglet** (`@native`) : une entrée des listes d'onglet, pas un module, une fois par onglet
  et en pointillés, nommée d'après son onglet (*Navigation*, *Musique*) ; à son tour, MG4Control ne
  dessine rien et la page navigation ou musique de la voiture s'affiche, ou celle de MG4Link quand il
  tourne. Le joystick passe de vos modules à elle
- **MG4Link** (#327, `MG4LinkYield`, `MG4LinkPage`) : la carte et la page musique de MG4Link sont des
  fenêtres posées sur le combiné, comme nos modules, et la dernière ouverte passe devant. MG4Link
  (2.3.1-beta16 ou plus récent) les masque à la demande : tant qu'un module ou la carte du Garde-voiture
  s'affiche sur Navigation ou Musique, MG4Control envoie `com.allgo.app.androidauto.CLUSTER_YIELD`
  (paquet `com.allgo.app.androidauto`, extras `hidden` = true et `page` = `navigation` ou `media`) pour
  cette page seulement. Une demande vaut 60 s côté MG4Link ; elle est répétée toutes les 25 s, et tout
  de suite quand MG4Link passe au premier plan (`CentralTasks`, lu à chaque relevé seulement quand
  une page est demandée) ou qu'une session Android Auto commence (`ProjectionReader`) — MG4Link n'écoute
  que pendant que son service Android Auto tourne, une demande envoyée avant était perdue. Changer
  d'onglet rend l'ancienne page ; ne plus rien afficher (page de l'onglet, mode Garage, module coupé,
  fenêtre retirée, service arrêté) rend la place aussitôt, avec `hidden` = false. Seul ce que dessine
  MG4Control demande à MG4Link de s'effacer ; journalisé une fois par changement. MG4Link porte le nom de
  paquet de l'application d'origine : on le reconnaît à la permission
  `com.allgo.app.androidauto.permission.PROJECTION_TILE`, qu'il est seul à déclarer, et son
  `versionName` dit s'il sait s'effacer. Pendant une session Android Auto avec lui (relue toutes les
  15 s tant que l'écran conducteur tourne, `ProjectionReader.appareilActif`), la page de l'onglet
  s'ajoute en dernier aux listes Navigation et Musique si l'utilisateur ne l'y a pas déjà placée
  (`ClusterModules.withTabPage`, appliqué dans `ClusterModuleSettings.modulesFor`) : le joystick y amène
  MG4Link. Les Réglages montrent cette entrée automatique en puce pointillée grisée, avec une ligne sous
  chaque onglet, et un interrupteur des réglages communs (*Ajouter la page de l'onglet pendant MG4Link*,
  clé `cluster_mg4link_page`, activé par défaut, masqué sans MG4Link). La version de MG4Link et la page
  ajoutée sont journalisées
- **MG4Radio** (1.6.6-beta.6 ou plus récent, paquet `com.saicmotor.radio`) pose de la même façon la
  pochette de la station sur la page musique du combiné, et obéit à la même demande
  (`MG4LinkYield.cibles`), pour la page *media* seulement, une diffusion adressée à chaque application.
  Même durée de 60 s, même répétition, et tout de suite quand la
  radio passe au premier plan ; si elle démarre en arrière-plan, sa pochette peut couvrir le module 25 s
  au plus. La radio d'origine, même paquet, ignore la demande. **MG4Dash** (`app.mg4dash`, 2.7.3), pour
  sa radio intégrée, reçoit la même demande sur la page *media*
- **MG4Play** (`com.allgo.carplay.service`, 2.7.3), CarPlay natif, peut montrer une carte et la pochette
  sur le combiné : il reçoit les deux demandes, *navigation* et *media*, comme MG4Link, avec la même
  action (`com.allgo.app.androidauto.CLUSTER_YIELD`), les mêmes extras et la même répétition, et tout de
  suite quand il passe au premier plan ou qu'une session CarPlay commence. L'application CarPlay
  d'origine, même paquet, ne connaît pas la demande. La page de l'onglet n'est pas ajoutée d'elle-même
  pour lui : placez-la dans la liste pour voir MG4Play
- **Module Graphique** (#217) : 10 à 50 points (50 par défaut, chacun d'au moins 200 m) sur les
  derniers 20, 50 ou 100 km, le plus récent à droite, en barres ou en courbe arrondie (lissage
  monotone, jamais au-delà du minimum ou du maximum) : consommation (unité du module, en bleu sous
  zéro), récupération, vitesse moyenne, altitude (suivi des Statistiques d'abord, puis la
  localisation), température extérieure, batterie ou puissance moyenne. Échelle du minimum au
  maximum avec 6 % de marge ; l'axe s'allonge avec les km enregistrés jusqu'à la distance choisie ;
  lignes pointillées de moyenne, minimum et maximum masquables ; couleur au choix. Environ 100 km
  d'historique, enregistré en READY et hors charge, gardé d'un redémarrage à l'autre (écriture
  atomique) ; « Historique en cours » sous 400 m
- **Module Pneus** : la voiture vue de dessus avec la pression et la température de chaque pneu, et
  l'état en bas (« Pneus normaux » ou « Alerte pneu » en orange) ; sans case, il remplit le carré
- **Module sans jauge** (centre *Aucun*, `ClusterModule.INFOS`) : jusqu'à 6 informations de plus
  prennent la place de la jauge, 10 au total. Les cases 1-2 restent en haut et 3-4 en bas, les rangées
  du centre (5 à 10) se partagent le reste à parts égales ; une rangée vide disparaît et les autres
  s'agrandissent, avec des chiffres plus grands. La première fois, autonomie, puissance, température
  extérieure et distance du trajet sont posées d'office. Les cases du centre sont gardées si l'on revient
  à une jauge, et le clic central du joystick peut les remettre à zéro. Ni style ni réglages de jauge ici
- **Style** : *Dynamique* (l'anneau ou l'arc, et le chiffre qui compte) ou *Discret*, pour qui
  trouve distrayants les chiffres qui défilent : une barre fine graduée, des chiffres fixes sous les
  crans. Puissance : le zéro marqué, la récupération à gauche en bleu, la puissance à droite en gris
  clair. Consommation : une courte zone de récupération à gauche, puis l'échelle ; un triangle
  « moy. » marque la moyenne du trajet, et la barre est verte en dessous, orange au-dessus. Mêmes
  échelles que le style dynamique, mêmes cases d'information ; la barre suit en deux
  secondes, sans trembler, quelle que soit l'actualisation
- **Couleurs de la consommation en direct** (2.7.2, `ConsumptionColors`, `ConsumptionColorSetting`) :
  une option des réglages communs, désactivée par défaut. Les cases *Consommation en direct* et la jauge
  **Consommation** passent au vert, à l'orange ou au rouge pour une consommation faible, moyenne ou
  élevée (deux seuils en Wh/km, bornes 50–400, écart de 5 au moins). *Automatique* (par défaut) prend les
  tiers de l'historique du module Graphique (`ClusterHistory`, environ 100 km en tranches de 200 m,
  consommation nette au-dessus de zéro) : le tiers le plus sobre est faible, le plus gourmand élevé ;
  sous 25 tranches (5 km), les seuils manuels s'appliquent. *Manuel* : deux poignées sur une barre
  colorée (`ConsumptionBarView`, de 0 à 40 kWh/100 km, 15 et 22 par défaut). Chaque couleur se change
  (`#4CC38A`, `#F0A030`, `#E5534B` par défaut). Sur la jauge : l'anneau et son grand chiffre (style
  dynamique) ou la barre (style discret, au lieu du vert sous la moyenne du trajet) ; en miles, les
  Wh/mi affichés sont ramenés en Wh/km pour trouver la tranche. Jamais en récupération (la couleur de
  la récupération) ni sous 5 km/h (des kW, en blanc) ; la jauge Puissance n'est pas concernée. Option
  active, la couleur fixe d'une case *Consommation en direct* est ignorée (elle revient quand l'option
  est coupée), et l'éditeur de module remplace *Couleur de la valeur* sur une telle case et *Couleur de
  la consommation* sur la jauge Consommation par une note qui renvoie au réglage. La palette est lue
  une fois par relevé lent et les seuils sont journalisés quand ils changent
- **Personnalisation avancée** (#229) : un popup avec un aperçu animé à gauche ; on touche une
  case ou la jauge pour la régler, on la presse longuement pour la déplacer. La zone du milieu règle
  le module (nom, centre, style, unité de consommation) et son centre ; une case ne montre que ses
  propres réglages. **La jauge** se place en haut, au milieu ou en bas ; **jusqu'à 4 informations**
  l'entourent (deux rangées de deux) : puissance et consommation en direct, en tête de la liste, profil, mode de conduite, moyenne, énergie récupérée,
  distance, énergie consommée, coût du trajet, batterie, autonomie, température, heure, altitude,
  compteur kilométrique, pneus et les autres valeurs des bulles. Chaque case : *Valeur*, *Libellé +
  valeur*, *Icône + valeur* ou *Pastille* (profil et mode — le dernier profil appliqué, en
  capitales, dans la couleur de son mode de conduite), trois tailles, toute la largeur si la voisine
  est libre, son icône en *Icône + valeur* (chaque information a son symbole par défaut ; *Choisir…*
  ouvre le catalogue des bulles, *Par défaut* y revient), et son unité (la moyenne en Wh/km, kWh/100 km ou km/kWh ; la puissance en kW ou en
  chevaux). **Consommation en direct** (`ClusterInfo.LIVE_CONSUMPTION`) : le calcul et le rythme de la jauge, en
  kWh/100 km (par défaut) ou en Wh/km, négative et dans la couleur de la récupération quand la voiture récupère ; sous
  5 km/h, la puissance en kW, signée, en blanc (sans couleur de tranche). Les libellés sont toujours en capitales, avec un mot court pour les noms longs (MOY.
  TRAJET, TEMP. EXT., DIST. TRAJET…, #268). **Couleur de la valeur** : neuf pastilles, une couleur
  personnalisée ou Par défaut (blanc, la couleur de la récupération pour l'énergie récupérée et pour une consommation en direct négative) — seul
  le chiffre la prend, jamais « — », pas pour une pastille. **Énergie consommée** : *Brute* (par
  défaut) ou *Nette*, récupération déduite, qui peut devenir négative. **Coût du trajet** : l'énergie de
  la période — *Nette* par défaut ici, *Brute* au choix — multipliée par le prix moyen du kWh de vos
  charges des 30 derniers jours, celui de l'onglet Statistiques ; le tarif AC sans charge sur la période ou
  Statistiques coupées. Ce prix (`TripCostPrice`) est gardé en mémoire, et recalculé après une charge, un
  changement des réglages des Statistiques, et toutes les heures. **Vitesse moyenne** (#329,
  `ClusterInfo.TRIP_SPEED`) : la distance divisée par le temps passé en READY, arrêts compris, en km/h ou
  en mph, « — » pendant les 200 premiers mètres. Le **temps depuis READY** peut masquer ses secondes
  (#329). **Période** des compteurs de
  trajet (moyenne, distance, vitesse moyenne, énergie consommée et récupérée, coût, temps depuis READY) : depuis READY (par
  défaut), depuis l'allumage de l'écran central (plusieurs passages en READY s'additionnent) ou
  depuis la dernière charge (remis à zéro quand une charge est vue, ou quand la batterie a pris 2
  points entre deux passages en READY) ; le libellé ne change pas. Une rangée sans information disparaît sur le combiné et la jauge s'agrandit. Pour la
  jauge : épaisseur, couleurs de la consommation et de la récupération, repère de la moyenne du
  trajet, kW sous la consommation, consommation sous les kW — les options suivent la jauge choisie
  dans l'aperçu, qui se rouvre sur la dernière choisie —, et **jauge de puissance en kW ou en
  chevaux** (graduations rondes : 25, 50, 100, 200 ch…). Sans réglage, la disposition d'avant :
  pastille du profil en haut, moyenne et récupération en bas
- **Unités** : celle de la **jauge**, Wh/km (par défaut) ou kWh/100 km, avec une décimale sous 100 —
  l'anneau ne bouge pas d'une unité à l'autre, ses graduations (0 · 100 · 200 · 500 · 1k · 3k Wh/km,
  ou 0 · 10 · 20 · 50 · 100 · 300 kWh/100 km) suivent l'unité — et, à part, celle de la **moyenne du
  trajet**, dans sa case : Wh/km, kWh/100 km ou km/kWh (par défaut, celle de la jauge)
- **Échelle de puissance resserrée** : logarithmique, pour que l'arc bouge en roulant — 20 kW en
  remplissent un quart, 50 kW 44 %, 100 kW 63 % ; côté récupération, 10 kW font 36 %. Graduations
  20 · 50 · 100 · 200 · 320 et 10 · 30 · 60. Le remplissage s'arrête net au zéro, sans déborder de
  l'autre côté
- **Couleurs** : orange pour la consommation, bleu pour la récupération, quelle que soit la valeur
- **Réglages communs** (repliés, communs à tous les profils) : puissance maxi, l'**actualisation** de
  la puissance, de la vitesse et de la jauge, de 0,1 à 1 s (1 s par défaut ; plus court, plus
  réactif, mais le chiffre bouge davantage), et la **durée de l'animation**, de 0,2 à 2 s (0,8 s par
  défaut). Le mode de conduite et le profil sont relus toutes les 10 s
- **Le chiffre compte** d'une valeur à la suivante (100, 101… 300) au lieu de sauter, et la jauge
  glisse avec lui, sur la durée d'animation réglée ; un changement d'unité (Wh/km → kW à l'arrêt)
  saute directement
- **Moyenne du trajet** : énergie nette (récupération déduite) ÷ distance intégrée depuis le passage
  en READY, affichée à partir de 200 m. Elle est calculée sur place plutôt que reprise de l'onglet
  Statistiques, qui peut être désactivé
- **Pendant une charge**, le **module de charge** remplace la jauge sur les onglets qui en ont une,
  dès que la charge est détectée, en AC comme en rapide : en grand le temps restant jusqu'à la
  limite, dessous le niveau au dixième et l'heure de fin, la barre de batterie avec le repère de la
  limite, puis puissance, énergie et durée. L'éclair de la pastille pulse et un reflet court sur la
  barre jusqu'à la limite ; à la fin, tout se fige et passe au vert (« Charge terminée »). Au
  débranchement ou au READY, la jauge revient
- **Par profil** : en haut de la carte, « Réglage de : » montre les profils en puces, à sélection
  multiple ; l'interrupteur et les listes des onglets s'appliquent à tous ceux sélectionnés, et la
  carte suit le profil actif. Les modules sont communs. Un nouveau profil démarre avec le module
  coupé
- **Distance** : le réglage général *Unité de distance* (cf. *Réglages*). En miles, tout le
  module bascule : jauge en Wh/mi ou kWh/100 mi, moyenne en Wh/mi, kWh/100 mi ou mi/kWh
- **Puissance maxi** (#165) : Auto (par défaut), 125, 150, 180 ou 320 kW. Auto apprend
  des pointes réellement atteintes : l'échelle monte dès qu'elle est dépassée et redescend d'un
  cran après cinq trajets restés bien en dessous. Les graduations restent des nombres entiers
- **Garde-voiture** : pendant une pré-climatisation, un camping ou une surveillance, une fiche montre le
  décompte, le temps restant et la consigne (interrupteur sur la page *Garde-voiture*)
- **Recollé s'il disparaît** : au contact, au READY ou au réveil de l'écran du combiné, le module
  est remis en place s'il n'y est plus

### Pop-up de charge
Option de *Réglages → Interface*, **désactivée par défaut** depuis la 2.6.10, sur tous les firmwares : dès qu'une
prise est branchée, en AC comme en rapide, un pop-up plein cadre s'ouvre sur l'écran central (au début
de la charge avant la 2.7.3) — et aussi quand l'application démarre en pleine charge. Il s'ouvre une fois
par branchement réellement vu, pas au réveil d'une voiture déjà branchée, et, fermé, il ne revient pas si
la charge démarre dans les 5 minutes. Le statut de charge (`0x2140f409`) 5 se lit « Connexion en cours ».
La prise est regardée toutes les 4 s voiture à l'arrêt, 10 s en READY ; le journal donne le statut et les
signaux de prise hors charge (`MG4_CHARGE`). Il n'a pas de décompte : il se ferme par sa croix, au
passage en READY, ou d'un appui sur le raccourci **Pop-up de charge**, qui le rouvre aussi (option
coupée, le raccourci dit où l'activer). Une pause de la borne de moins de 10 minutes reste la même
charge.

- **À gauche** : la batterie au dixième, la barre de niveau, puis l'heure de fin estimée en grand et
  le temps restant jusqu'à la limite
- **Au milieu** : la courbe de la puissance (aire bleue) et du niveau (ligne verte) **depuis le début
  de la charge**, pas depuis l'ouverture du pop-up — l'application relève la charge en arrière-plan,
  un point toutes les 5 s (un trou si l'écran s'éteint). L'axe des kW monte jusqu'à la puissance
  maximale atteinte, la limite est en pointillé gris, et un pointillé vert relie le niveau actuel à
  la limite, à l'heure de fin donnée par la voiture
- **À droite** : puissance (et le maximum atteint), énergie ajoutée, autonomie gagnée — l'écart de
  l'autonomie estimée par la voiture depuis le début —, coût estimé et durée

**Limite de charge** : la barre de batterie sert de curseur, de 40 à 100 % par pas de 10 ; le cran
visé passe en gras, et la limite part à la voiture au relâchement (`BMS_CHRG_TRGT_SOC`, la propriété
qu'écrit l'écran d'origine). Sous le niveau actuel, le pop-up prévient que la charge s'arrêtera ; si
la voiture n'a pas pris la nouvelle limite au bout de 20 s, il le dit. Sur les firmwares **A9**
(SWI69, SWI131, SWI132), la limite ne se règle que si la voiture le permet, selon la règle de son
application de charge (type de batterie lu en `0x21704244`, codes 7 et 9) : pas sur une batterie LFP
(MG4 Standard), qui charge jusqu'à 100 %. La barre montre alors le seul niveau, un cadenas
l'explique, et l'heure de fin vise le plein.

**Prix de cette charge** : le coût suit le tarif AC ou DC de l'onglet Statistiques ; le crayon ouvre
un éditeur sans clavier — boutons − et +, pas au choix, coût recalculé en direct, l'ancien barré.
*Tarif par défaut* revient au tarif des Statistiques ; le prix corrigé suit la charge dans l'onglet
Statistiques.

**Courant de charge AC** (#215) : quatre boutons sous la limite, **6 A · 8 A · 16 A · Max** — les
seuls crans de la voiture (`0x2140f40b`, codes 1 à 4), sur tous les firmwares ; grisés pendant une
charge rapide. Relu comme la limite : refusé au bout de 20 s, l'ancienne valeur revient.

**Démarrer / arrêter la charge** et **verrou de la prise**, dans l'en-tête (`0x2140f412` : 1
démarrer, 2 arrêter, 3 lu comme « Préparation… » ; `0x2140f413` : 1 verrouillée, 2 déverrouillée) :
les boutons disent l'action (« Arrêter la charge », « Déverrouiller la prise »), cachés câble
débranché. Déverrouiller la prise pendant une charge l'arrête, comme avec l'écran de la voiture.
Les trois sont aussi des actions d'automatisation.

**Sans charge**, le raccourci ouvre quand même le pop-up : « Aucune charge en cours », branchée ou
débranchée, l'autonomie à la place de l'heure de fin ; le bouton du verrou seulement si quelque chose est
branché.

**Charge programmée** (2.7.3, `ChargeSchedule`, `ChargePlanWindow`) : la programmation de la voiture — une
seule plage, tous les jours, que la voiture garde et applique elle-même, MG4Control fermé compris. Un
bouton de l'en-tête la montre (« 22:00 – 06:00 », « Dès 22:00 » si la charge continue après la fin) et
ouvre une petite fenêtre : marche / arrêt, début et fin sur une barre de 24 h, de midi à midi (glissée
par quarts d'heure ; une heure touchée se règle à la minute avec − et +), et *Continuer après l'heure de
fin*, jusqu'à la limite de charge. C'est un brouillon : rien n'est écrit avant *Valider*. Mêmes
propriétés sur tous les firmwares :

| Propriété | Rôle |
|---|---|
| `0x2140f40d` | 1 = active, 2 = coupée, 3 = active, et la charge continue après la fin (0 lu comme coupée) |
| `0x2140f40e` / `0x2140f40f` | début : heure, minute |
| `0x2140f410` / `0x2140f411` | fin : heure, minute |

Les heures sont écrites d'abord, puis l'interrupteur, comme le font les écrans d'origine. Branchée avant
l'heure, la voiture attend (statut 9, ou 7 depuis 15 s hors de la plage) : le pop-up dit « En attente »,
l'heure de début et le temps qui reste, et *Commencer la charge* demande à la voiture de démarrer tout
de suite. Quand l'heure de fin tombe avant la fin estimée de la charge, le pop-up annonce « Arrêt
programmé » et le marque sur la courbe.

**V2L** (2.7.3, `V2l`, `V2lTracker`) : adaptateur V2L branché (statut 11), le même pop-up s'ouvre, en
violet. Démarrer / arrêter (`0x2140f430`, 1 / 2), le niveau de batterie où s'arrêter (`0x2140f42f`, codes
1 à 7 = 20 à 80 %), au curseur à la place de la limite de charge, et le verrou de la prise ; puissance et
énergie fournies, batterie utilisée, autonomie qui restera (`0x2140f42d`), heure d'arrêt estimée (`0x2140f42b`) et motif
d'un arrêt (`0x2140f441`, ou `0x2140f431` sur A9 : défaut, adaptateur, surcharge, surchauffe, verrou). Le
démarrage est refusé avec un niveau d'arrêt au-dessus de la batterie, comme sur l'écran d'origine. Le V2L
demande la voiture allumée : le pop-up reste en READY et se ferme quand l'adaptateur est retiré.
L'adaptateur était compté comme une charge ; l'énergie fournie n'entre plus ni dans les statistiques, ni
dans la consommation du trajet. Vu en voiture sur SWI133 : l'ouverture au branchement de l'adaptateur.

### Réglages
Écran organisé en **quatre onglets** :
- **Langues** : français, anglais, allemand, espagnol, italien, portugais, turc, polonais,
  norvégien (bokmål, #239), tchèque (#257), russe et ukrainien (#307, traduits par IA ; le code `ua` de la
  voiture renvoie à `uk`) — au premier lancement, MG4Control prend la langue de la voiture si elle est
  traduite (les pop-ups affichés avant la première ouverture aussi), sinon il la demande dans une fenêtre
  à douze grandes tuiles, deux rangées de six
- **Interface** : écran affiché au démarrage, apparence (auto / sombre / clair), taille du texte
  (standard / grand / très grand), **plein écran** (barres d'état et de navigation masquées,
  désactivé par défaut), **délai avant la fermeture des pop-ups** (1 à 60 s, 10 par défaut),
  **pop-up de charge** (désactivé par défaut), **zone clim pendant Android Auto / CarPlay**
  (désactivée par défaut), **côté du menu** (Auto — il suit le côté du volant —, Gauche ou Droite),
  **unité de distance** (Auto — celle de la voiture —, km ou miles, pour les statistiques, l'écran
  conducteur et les bulles d'information ; l'export CSV reste en km), **unité de pression des
  pneus** (bar, PSI ou kPa — aussi dans le pop-up), **décalage de l'heure affichée** (#311, de −60 à
  +60 min, désactivé par défaut : ne décale que l'information « Heure » des bulles et de l'écran
  conducteur ; l'horloge de la voiture, les automatisations, les Statistiques et le Garde-voiture gardent
  l'heure exacte), **affichage du volume** (#315, cf. raccourcis), **module sur l'écran conducteur** (cf. ci-dessus)
- **Réglages avancés** : **Mode Garage** (cf. ci-dessous), **moment d'application du profil** (cf.
  [Application d'un profil](#application-dun-profil)), retour au profil par défaut à chaque
  passage en READY (option, décochée ; sans effet si le profil s'applique au démarrage seul), **ce que règle AUTO**, **garder l'A/C coupé**,
  **décalage de la consigne de température** (2.7.2, `SetpointOffset` : de −10 à +10 °C, 0 = désactivé
  par défaut, commun à tous les profils et dans la sauvegarde des réglages — pour les firmwares (RXX)
  qui chauffent moins que demandé, d'un écart constant ; appliqué une seule fois dans `MG4Hardware`, là
  où la consigne est lue et écrite : la valeur de la voiture moins le décalage s'affiche, bornes
  décalées aussi, LOW et HIGH restant les vraies limites de la voiture, et la température voulue plus
  le décalage est envoyée ; tous les écrans, profils, pré-climatisation et Garde-voiture,
  automatisations, l'API et ABRP suivent ; l'écran de clim de la voiture affiche la valeur envoyée), **nouvelle
  détection du téléphone pour Android Auto / CarPlay** (cf. raccourcis), **applications en plein
  écran** (cf. ci-dessous), **masquer le panneau clim d'origine au démarrage** puis, une fois
  activé, **ouvrir le pop-up HVAC de MG4Control au lieu du panneau d'origine** (SWI133, SWI68,
  SWI165, désactivés par défaut : le panneau d'origine ouvert par la touche clim physique ou la
  barre du haut est refermé et le pop-up s'affiche à sa place), **raccourci de secours** (clic central
  du joystick droit tenu 5 s : MG4Control s'ouvre, même en Mode Garage, où il propose de le désactiver
  — `GarageRescueDialog` ; activé par défaut, par le
  service d'accessibilité), vérification des mises à jour au lancement, **alerte de mise à jour sur
  l'écran du véhicule**, **canal bêta**, extinction du véhicule écran allumé, blocage des réglages
  de conduite au-delà d'une vitesse donnée, **API externe** et **API Profils** (cf. section dédiée)
- **Infos** : vérification des mises à jour (en données mobiles, l'avertissement donne la vraie taille de l'APK, celle de GitHub), nettoyage des APK, **consommation de données**
  (aujourd'hui, semaine en cours, mois courant, 30 derniers jours), dialog « À propos » (version de
  l'application, firmware, QR codes), bouton **Paramètres Android**, indicateur de firmware,
  **sauvegarde des réglages** (ci-dessous), et bouton Diagnostic révélé par 5 clics sur le logo —
  son « Enregistrer… » propose Téléchargements/MG4Control, une clé USB ou un dossier au choix

#### Sauvegarde des réglages (#269)
*Réglages → Infos* : **Exporter…** écrit tous les réglages de MG4Control dans
`mg4control-reglages.json` (Téléchargements/MG4Control, une clé USB ou un autre dossier) — profils,
raccourcis, bulles, écran conducteur, automatisations, raccourcis perso… et, si la case est cochée,
l'historique des statistiques. Jamais exportés : les comptes ABRP et l'accord pour la position, les
raccourcis perso Webhook — à l'import, l'écran garde les siens. Pas exportés non plus, parce que ce
sont des états ou des valeurs apprises par l'écran : côté du menu détecté, échelle de puissance
apprise, relevés et cache météo de la luminosité, état des mises à jour, variables des
automatisations, historiques de trajet et du graphique, sons ajoutés, images du Garde-voiture. **Importer…** montre d'abord
ce que contient le fichier (date, version, firmware, profils, automatisations, raccourcis perso,
nombre de réglages), puis remplace tous les réglages et redémarre l'application (pensez à
réactiver le service d'accessibilité). Les réglages ne passent qu'à l'intérieur d'une famille de
firmwares — SWI133 · A9 (SWI69, SWI131, SWI173) · SWI132 · ancien SDK (SWI68, SWI165) : un fichier
d'une autre famille est refusé ; un autre firmware de la même famille ajoute une ligne au résumé.

#### Applications en plein écran (#248)
*Réglages → Avancé*, sous la carte « Android Auto · CarPlay », désactivée par défaut. Choisissez
des applications (Waze, ABRP…) pour lesquelles le **bandeau du haut**, la **barre latérale** de la
voiture ou les deux sont cachés : pour chaque application, *Normal*, *Bandeau*, *Barre* ou *Tout*
(la fenêtre a une recherche, par nom ou par paquet). Android Auto, CarPlay, les lanceurs et
MG4Control ne sont jamais proposés. À chaque activation, un avertissement rappelle que la fonction
modifie un réglage d'Android partagé par toutes les applications et peut entrer en conflit avec un
lanceur personnalisé ou une autre application qui gère aussi le plein écran. SAIC bloque le
glissement depuis le bord : une barre cachée le reste tant que l'application est devant.

Sous le capot : le réglage `Settings.Global "policy_control"` d'Android 9 (`immersive.full`,
`.status`, `.navigation`), partagé avec [MG4Dash](https://github.com/Skittle6938/MG4Dash) selon une
**règle commune** écrite avec son développeur — la même fonction Kotlin dans les deux applications
(`ImmersivePolicy`). Chaque propriétaire garde ce qu'il a demandé dans sa propre clé Global
(`mg4control_immersive`, `mg4dash_immersive`…), la clé commune `immersive_managed` retient ce qu'ils
ont écrit, et un propriétaire ne retire que ce que plus personne ne réclame ; les sections et
valeurs étrangères sont gardées. Il faut MG4Dash **1.7.3 beta 24** (versionCode 292) ou plus
récent : avec une version plus ancienne, l'option est en pause et MG4Control ne retire que ses
propres entrées. Un passage a lieu au démarrage, à chaque changement, et quand MG4Dash est
installé, mis à jour ou désinstallé. Lignes du Diagnostic : `MG4_IMMERSIF`.

### Pop-ups et fenêtres
Depuis la 2.6.8, tout ce qui s'affiche en fenêtre partage la même présentation : cartes arrondies,
gros boutons, et plus aucune saisie au clavier.

**Par-dessus l'écran de la voiture**, quelle que soit l'application en cours :

| Élément | Présentation |
|---|---|
| Sélecteur de profils | Plein cadre : une carte par profil (mode de conduite en couleur, profil en cours marqué « Actif », une étoile et un badge « PAR DÉFAUT » sur celui par défaut), luminosité (Nuit / Moyen / Jour et curseur), Ouvrir MG4Control, Garde-voiture, Éteindre la voiture |
| Pop-up HVAC | Plein cadre : chauffages, température et ventilation au joystick, AUTO et son débit, A/C, ECO et recirculation |
| Pop-up Réglages rapides | Plein cadre : les tuiles choisies, les valeurs de la tuile touchée dans une bulle accrochée à elle |
| Garde-voiture | Fenêtre de lancement (Maintenant / À une heure pour la pré-climatisation, mode chien, camping, surveillance), puis une scène plein écran, en photo, pour le mode, avec les fenêtres *Température*, *Cycles* et *Arrêter* |
| Pop-up de charge | Plein cadre : niveau et limite de charge, courbe depuis le début, heure de fin, puissance, énergie, autonomie gagnée, coût, durée ; courant AC, démarrer / arrêter, verrou de la prise, charge programmée. En violet avec un adaptateur V2L : énergie fournie, niveau d'arrêt, autonomie gardée |
| Pop-up Pression des pneus | Carte de 760 dp : la voiture vue de dessus, pression, température et état de chaque pneu, unité dans l'en-tête |
| Bilan de fin du Garde-voiture | Tuiles de consommation (énergie, moyenne, batterie, durée) et, après des événements caméra, leurs pastilles et leur liste, avec *Ouvrir* l'application caméra |
| Confirmation d'une automatisation | Bandeau en bas de l'écran : mesure, seuil, profil proposé, NON / OUI — ou la question Oui / Non d'une de vos automatisations |
| Mise à jour disponible | Bandeau : versions, Plus tard / Ignorer cette version / Installer la MAJ |
| Extinction du véhicule | Bandeau : Annuler / Éteindre — ou « Extinction impossible » hors de P |

Le sélecteur et le pop-up HVAC se pilotent au **joystick droit du volant** (service d'accessibilité
requis) ; un repère dans leur en-tête rappelle les gestes, ou prévient que le joystick est inactif.
Un bandeau ne masque ni n'assombrit rien : ce qui est touché ailleurs va à l'application du dessous.
Tout se referme seul après le **délai des pop-ups** (*Réglages → Interface*), sauf le pop-up de
charge, qui reste jusqu'à sa croix ou au READY ; sur un bandeau, le décompte est écrit sur le bouton
qui vaut « non » — c'est lui que le délai déclenche.

Le **raccourci qui ouvre un pop-up le referme** : un second appui ferme le sélecteur de profils
comme la fin du délai (en cas de conflit Bluetooth, le premier profil proposé s'applique), et de même
les pop-ups HVAC et de charge. Quand ce raccourci est un appui long sur une touche du joystick droit, un appui court
sur cette touche continue de naviguer — au relâchement —, et un appui maintenu jusqu'au seuil
referme la fenêtre sans naviguer : au pop-up HVAC, refermer ne change ni la température ni la
ventilation.

Le **sélecteur de profils s'ouvre sur le profil actif** : le joystick part de sa carte, et la rangée
défile pour la montrer s'il est au-delà du cinquième profil. En conflit Bluetooth, il part de la
première carte, celle qu'applique le délai.

**Étoile du profil par défaut** (#313) : chaque carte a une étoile en haut à droite, pleine sur le
profil par défaut. Toucher une étoile vide fait de ce profil celui par défaut **sans l'appliquer** : le
sélecteur reste ouvert, son délai repart et un message confirme. Au doigt seulement — aucun geste du
joystick ne change le profil par défaut.

**Dans l'application** :
- les **confirmations** se ressemblent toutes — un pictogramme, un titre, un texte, un ou deux
  boutons — et leur couleur dit la nature de l'action : bleu pour une action ordinaire, orange pour
  un avertissement, rouge pour ce qui efface ou éteint ;
- une **application** ou un **profil** se choisit dans une grille de tuiles qui défile ;
- un **raccourci avancé** se modifie dans deux listes côte à côte ;
- les **horaires** et le **tarif** d'une recharge (onglet Statistiques), comme le **prix** de la
  charge en cours (pop-up de charge), se règlent aux boutons − et +, sans clavier — celui de la voiture couvre la moitié de l'écran. Les minutes vont de cinq en
  cinq, le pas du tarif se choisit, et un appui maintenu répète le pas.

### Mode Garage
Un seul interrupteur met MG4Control **en veille complète**, sans rien désinstaller ni
reconfigurer. Il répond à un cas concret : laisser la voiture à l'atelier sans qu'un technicien
voie des réglages changer seuls au contact, ni un bouton du volant faire autre chose que prévu.

Ce que le mode suspend, ce sont les comportements **autonomes** — ceux que personne n'a demandés
sur le moment :

| Suspendu | Détail |
|---|---|
| Raccourcis classiques | La touche repart au launcher |
| Raccourcis avancés | Les touches réclamées sont **rendues** : le service d'accessibilité ne consomme plus rien |
| Profil au démarrage, au contact et au READY | Y compris la résolution Bluetooth |
| Automatisations par température | Profil comme climatisation |
| Média en quittant la voiture | |
| Mes automatisations | Aucune règle ne part, même lancée par une touche |
| Boutons flottants | Retirés de l'écran dès l'activation |
| Écran conducteur | Modules retirés du combiné |
| API externe | Les commandes tierces sont refusées |
| Alerte de mise à jour sur l'écran du véhicule | |

Ce qu'il ne touche pas : l'application elle-même. Ouvrir MG4Control et appliquer un profil à la
main reste possible — c'est une action de l'utilisateur, pas un comportement observable par
quelqu'un qui ne fait que rouler.

**Rien n'est effacé.** Repasser l'interrupteur sur OFF rend l'ensemble à l'identique, profils,
raccourcis et automatisations compris.

La notification persistante affiche « Mode Garage — en veille » tant qu'il est actif : sans ce
repère, un mode oublié se manifesterait par « plus rien ne marche » sans la moindre explication.

> ℹ️ **Note**
>
> Le Mode Garage **remplace** l'ancien interrupteur « le profil par défaut s'applique
> automatiquement au lancement », dont il est la version complète. Qui l'avait décoché est repris
> en Mode Garage activé à la première ouverture : couper l'application était bien l'intention.

### Alerte de mise à jour sur l'écran du véhicule
Une mise à jour ne se découvre plus seulement en ouvrant MG4Control : un bandeau apparaît **en bas
de l'écran, par-dessus l'infodivertissement**, comme celui de la confirmation de profil, et annonce
la version installée face à la nouvelle. Quatre choix :

| Bouton | Effet |
|---|---|
| **Installer la MAJ** | Ouvre MG4Control sur le dialogue de mise à jour habituel, sans refaire la requête réseau |
| **Ignorer cette version** | Cette version n'est plus proposée, ni ici ni au lancement de l'application |
| **Plus tard** | Referme le bandeau : rien n'est retenu, l'annonce reviendra |
| **Ne plus me prévenir** | Coupe ce bandeau. Le dialogue au lancement de MG4Control, lui, reste |

Sans réponse, le bandeau se referme seul après le délai des pop-ups, ce qui vaut « plus tard ». Il
n'assombrit ni ne bloque rien : le reste de l'écran reste utilisable.

Quatre garde-fous, parce que ce chemin n'est déclenché par personne :
- la vérification a lieu **20 s après le coup de contact** — au moment même, la liaison données de
  la voiture n'est pas encore montée ;
- **six heures minimum** entre deux interrogations réseau, la voiture étant sur un forfait données ;
- **rien ne s'affiche en roulant** (même verrou que le sélecteur de profils) ;
- une version déjà proposée ne l'est plus dans la même session — et le marquage n'a lieu que si le
  bandeau est **réellement apparu**.

L'interrupteur historique « vérifier les mises à jour au lancement » coupe aussi ce bandeau : c'est
un réglage que l'utilisateur croit global, et il l'est.

**Notes de version dans la langue de l'application** (#191) : la release GitHub porte le texte
anglais, puis une section repliée par langue, ouverte par une marque invisible
`<!-- lang:xx -->`. L'application n'affiche que la section de sa langue, et l'anglais si cette
langue n'a pas de section.

**Installation sans détour** : une fois l'APK téléchargé et sa signature vérifiée, MG4Control
l'installe lui-même — plus de passage par le dossier Téléchargements ni par l'installeur Android —,
par une session `PackageInstaller` avec le drapeau interne `INSTALL_INTERNAL`, comme DiAuto-MG4.
L'application se relance ensuite d'elle-même et se rouvre si elle était à l'écran. Une version plus
ancienne est refusée ; en cas d'échec, un message le dit et l'ancienne voie reste possible.

### Profils
- Profils en **grille de trois colonnes**, avec application, définition par défaut, modification,
  suppression ; le profil appliqué est marqué « Actif » tout de suite
- **Menu ⋮ de chaque carte** : *Dupliquer* (« <nom> Copie », placé juste après l'original, réglages
  copiés sans le téléphone associé), *Renommer* et *Supprimer*
- **Ordre des profils** : un appui long sur une carte la soulève ; on la fait glisser à sa place,
  dans les quatre directions (la grille défile seule près de ses bords, un bandeau indique la position) et l'ordre est
  enregistré au relâcher. Cet ordre est celui du sélecteur, des boutons de la page « Cycle profils »
  et du cycle par défaut ; en conflit Bluetooth, c'est la priorité — le premier des profils en
  conflit s'applique à la fin du délai
- **Éditeur en plein écran** organisé en trois catégories : Conduite, Sécurité, Confort
- **Un interrupteur par catégorie**, en tête de chaque onglet : coupée, l'onglet se replie et le
  profil n'y écrit rien — un profil peut ne régler que la sécurité, ou que le confort. Il en faut au
  moins une pour enregistrer ; les profils déjà créés gardent leurs trois catégories actives
- Le nom du profil et le réglage « profil par défaut » restent visibles sur les trois onglets
- **Régénération inchangée** : un interrupteur sur la section Régénération de l'onglet Conduite ;
  coupé, le profil ne touche ni au niveau de régénération ni à la conduite à une pédale, les boutons
  de niveau se grisent, et la liste comme le sélecteur l'indiquent (« Régén. inchangée »). Les
  profils déjà créés gardent leur régénération
- Volant et sièges chauffants disposent d'un interrupteur de **prise en compte** : décoché, le
  profil ne touche pas au réglage au lieu de l'éteindre. Sur SWI69, SWI131, SWI132 et SWI173, un profil
  jamais enregistré avec ces réglages affichés compte comme décoché (`heatChosen`)
- **Gestion automatique des feux de route** : même interrupteur, décoché par défaut — un profil
  existant n'y touche donc pas
- **Climatisation** : bloc facultatif de l'onglet Confort, décoché par défaut, reprenant les
  commandes du Dashboard — marche/arrêt, A/C, ventilation automatique, consigne, vitesse,
  recyclage et dégivrages, plus **ECO** et le **débit en AUTO** (Activé / Désactivé / Inchangé et
  Faible / Moyen / Fort / Inchangé ; les profils existants n'y touchent pas)
- **Par profil aussi** : les boutons flottants et les réglages de l'écran conducteur

#### Bloc climatisation du profil
Décoché, le profil ne touche pas à la climatisation : c'est le comportement de toujours, et celui
de tous les profils déjà enregistrés. Coché, il applique ce qu'il porte au démarrage, au contact
et à chaque application manuelle.

Trois règles s'y appliquent, qui viennent du véhicule et non de l'interface :

| Règle | Conséquence |
|---|---|
| Clim éteinte | Rien d'autre n'est écrit — une consigne posée sur une clim à l'arrêt la rallume sur certains firmwares |
| Mode AUTO | Ni la vitesse de ventilation ni le sens de l'air (visage, pieds, pare-brise avant) ne sont appliqués : les régler ferait sortir du mode auto (#314). L'éditeur les grise, avec une note, et la ventilation affiche « Auto » ; le dégivrage arrière et la recirculation restent appliqués |
| « Inchangé » | Recyclage et dégivrages ne sont pas touchés — sans cette valeur, un profil qui ne s'en préoccupe pas les éteindrait |

Les curseurs sont bornés à la saisie (15–33 °C, 1–11), mais les **vraies** limites sont lues sur le
véhicule au moment d'appliquer et la consigne y est clampée : elles diffèrent entre A9 et les
autres firmwares.

> ℹ️ **Note**
>
> **Le profil est prioritaire sur l'automatisation A/C.** Si le profil appliqué depuis le démarrage
> de l'application porte un bloc climatisation, l'automatisation par température ne fait rien et le
> journalise. Sans cette règle les deux s'écriraient dessus au contact, dans un ordre que rien ne
> garantit. Au démarrage, quand un profil enregistré règle la climatisation, l'automatisation attend
> que le profil du démarrage soit appliqué — une dizaine de secondes au plus — avant de décider : le
> profil du trajet précédent ne compte pas. Si le profil s'applique au READY seul, elle attend le READY.

### Compatibilité firmware inconnue (UNKNOWN)
- Fenêtre d'avertissement au démarrage si le firmware n'est pas reconnu, avec la version lue sur
  la voiture
- L'utilisateur peut fermer l'application ou continuer
- « Continuer » ouvre directement *Réglages → Infos*, où les pastilles de firmware sont cliquables
  pour forcer un mode de compatibilité
- Le choix forcé est persisté en SharedPreferences, survit aux redémarrages de l'app et
  s'applique dès le démarrage, service compris
- Les firmwares de distributeur sont reconnus d'eux-mêmes : **DBI68 = SWI68**, **DBI133 = SWI133**
  (le firmware turc DBI68 a été validé grâce à **sensoyg**)

---

## Compatibilité

| Élément | Valeur |
|---------|--------|
| Véhicule cible | MG4 Electric (SAIC) |
| OS | Android Automotive 9+ (API 28+) |
| SoC | SAIC MT2712 |
| Résolution d'écran | 1920 × 720 (orientation paysage forcée) |
| Firmware SWI133 | Compatible ✅ |
| Firmware SWI131 | Compatible ✅ |
| Firmware SWI132 | Compatible ✅ |
| Firmware SWI68 | Compatible ✅ |
| Firmware SWI69 | Compatible ✅ |
| Firmware SWI165 | Compatible ✅ |
| Firmware DBI68 (distributeur) | Reconnu comme SWI68 ✅ |
| Firmware DBI133 (distributeur) | Reconnu comme SWI133 |
| Firmware SWI173 (marché asiatique) | Reconnu comme SWI131 (#175) |
| Firmware UNKNOWN | Mode forcé SWI133/SWI132/SWI68/SWI69/SWI131/SWI165 disponible ⚠️ |

Le module sur l'écran conducteur demande l'application SAIC du combiné : SWI133, SWI68, SWI165, et tout
autre firmware qui l'a (#231 ; cf.
[Écran conducteur](#écran-conducteur)). Le pop-up de charge fonctionne partout ; sur les A9, sa
limite de charge ne se règle que si la batterie le permet (pas en LFP — cf.
[Pop-up de charge](#pop-up-de-charge)). Le raccourci Track mode n'apparaît que là où l'application
d'entretien de la voiture le contient (vu sur SWI133 et SWI68). Les sauvegardes de réglages ne passent
qu'à l'intérieur d'une famille de firmwares.

---

## Architecture

### Vue d'ensemble

```
┌──────────────────────────────────────────────────────┐
│                    INTERFACE                          │
│  MainActivity ─── NavController ─── Fragment Host   │
│  ┌─────────────┐  ┌──────────────┐  ┌─────────────┐ │
│  │  Dashboard  │  │   Profils    │  │  Réglages   │ │
│  └─────────────┘  └──────────────┘  └─────────────┘ │
└──────────────────────────────────────────────────────┘
                         │
┌──────────────────────────────────────────────────────┐
│                 COUCHE MÉTIER                         │
│  ProfileManager  ─  ProfileApplier  ─  FirmwareInfo  │
└──────────────────────────────────────────────────────┘
                         │
┌──────────────────────────────────────────────────────┐
│            ABSTRACTION MATÉRIELLE (MG4Hardware)       │
│  Katman1 (Car API) → Katman2 (Binder) → Katman4      │
│                      (ADAS / SWI133 / SWI68)          │
└──────────────────────────────────────────────────────┘
                         │
┌──────────────────────────────────────────────────────┐
│              SERVICES SYSTÈME & BOOT                  │
│      MG4ControlService  ─────  BootReceiver          │
└──────────────────────────────────────────────────────┘
```

### Démarrage de l'application

```
Démarrage véhicule
       │
       ▼
BootReceiver.onReceive()
       │
       ▼
MG4ControlService.onCreate()
  └─ MG4Hardware.init()
  └─ Découverte des services Katman1 / Katman4
  └─ Application du profil par défaut (sauf Mode Garage, ou READY seul)
       │
       ▼
MainActivity (IHM)
  └─ FirmwareInfo.initWithContext()     ← charge mode forcé (SharedPreferences)
  └─ Détection du firmware (SWI133 / SWI68 / UNKNOWN)
  └─ Configuration de la top bar (chips firmware)
  └─ checkUnknownFirmware()             ← dialog si UNKNOWN et non forcé
  └─ Navigation vers DashboardFragment
```

---

## Structure du projet

```
MG4Control/
├── app/src/main/
│   ├── java/com/mg4/control/
│   │   ├── MG4App.kt                  # Application — mode nuit, locale, journal de plantage
│   │   ├── MainActivity.kt            # Activité principale, top bar, navigation
│   │   │
│   │   ├── model/
│   │   │   ├── DrivingProfile.kt      # Modèle de données d'un profil
│   │   │   ├── DriveMode.kt           # Enum modes de conduite (ECO/NORMAL/SPORT/SNOW/CUSTOM)
│   │   │   ├── RegenLevel.kt          # Enum niveaux de régénération + ordre du cycle par défaut
│   │   │   ├── StatsTracker.kt        # Statistiques : trajets et charges (machine à états pure, testée)
│   │   │   ├── StatsSummary.kt        # Statistiques : agrégats d'une période (coût, consommation)
│   │   │   ├── PowerIntegrator.kt     # Énergie par tension × courant (firmwares sans compteurs)
│   │   │   ├── ClusterGauge.kt        # Écran conducteur : échelles des jauges, place du carré, moyenne du trajet
│   │   │   ├── ClusterLayout.kt       # Écran conducteur : disposition (jauge + 4 cases, ou 10 cases), informations, coût du trajet, unités
│   │   │   ├── ClusterModules.kt      # Écran conducteur : bibliothèque de modules, listes par onglet, rang du module suivant
│   │   │   ├── ClusterPress.kt        # Écran conducteur : clic central du joystick, blocs remis à zéro
│   │   │   ├── ClusterJoystick.kt     # Joystick droit : changement de module, touches laissées à la voiture
│   │   │   ├── ClusterHistory.kt      # Module Graphique : tranches de 200 m, axe et barres
│   │   │   ├── SmoothCurve.kt         # Lissage monotone de la courbe du graphique
│   │   │   ├── TripPeriod.kt          # Compteurs de trajet : depuis READY, le démarrage ou la dernière charge
│   │   │   ├── ClockOffset.kt         # Décalage de l'heure affichée (#311)
│   │   │   ├── ConsumptionColors.kt   # Écran conducteur : seuils et couleurs de la consommation faible / moyenne / élevée
│   │   │   ├── MG4LinkYield.kt        # Écran conducteur : demandes CLUSTER_YIELD à MG4Link, MG4Play, MG4Radio et MG4Dash, relance, versions (#327)
│   │   │   ├── SetpointOffset.kt      # Décalage de la consigne de température envoyée à la voiture
│   │   │   ├── VolumeDisplay.kt       # Affichage du volume : pastille ou rien, durée (#315)
│   │   │   ├── VolumeTarget.kt        # Volume + / - : quel son est en cours
│   │   │   ├── TyrePressure.kt        # Pneus : unités, codes d'état, affichage
│   │   │   ├── TurnSignal.kt          # Valeurs du clignotant pour les automatisations
│   │   │   ├── AppToggle.kt           # Raccourcis qui ramènent l'écran d'avant
│   │   │   ├── BubbleIcon.kt          # Bulles-icônes : contenu, icône retenue
│   │   │   ├── BubbleInfo.kt          # Bulles d'information : valeurs proposées et leur mise en forme
│   │   │   ├── ClusterTab.kt          # Écran conducteur : onglets du combiné
│   │   │   ├── ChargeModule.kt        # Module de charge du combiné : cible, temps restant, énergie
│   │   │   ├── ChargePopupModel.kt    # Pop-up de charge : limite, échelle de la courbe, relevés de la charge
│   │   │   ├── ChargeSchedule.kt      # Charge programmée : codes, ordre d'écriture, attente, arrêt avant la limite
│   │   │   ├── V2l.kt                 # V2L : codes, niveau d'arrêt, motifs, session d'un branchement
│   │   │   ├── RearCollision.kt       # Alerte de collision arrière : codes, règle d'équipement (#334)
│   │   │   ├── LaneWarnings.kt        # Son et vibration de sortie de voie : où proposés, codes (#345)
│   │   │   ├── KeeperImages.kt       # Garde-voiture : modes, règles et cadrage des images importées
│   │   │   ├── KeeperModes.kt         # Garde-voiture : réglages par mode, clim avancée (surveillance comprise)
│   │   │   ├── KeeperEnergy.kt        # Garde-voiture : énergie, puissance moyenne, texte de la batterie
│   │   │   ├── DashcamEvents.kt       # Événements de l'application caméra : tableau, libellés, alerte dissuasive
│   │   │   ├── HeatEquipment.kt       # Sièges et volant chauffants : règles des écrans d'origine
│   │   │   ├── PreClimatePlan.kt      # Garde-voiture : cycles, fins, instantané et rétablissement de la clim
│   │   │   ├── FloatingButtons.kt     # Boutons flottants : liste, tailles, place (+ FloatingSet, FloatingButtonStyle)
│   │   │   ├── CustomShortcut.kt      # Raccourcis perso : types, validation, cibles refusées
│   │   │   ├── SoundAutomationRules.kt # Sons : moments, source audio à remettre
│   │   │   ├── PowerScale.kt          # Écran conducteur : fin d'échelle de puissance apprise
│   │   │   ├── Projection.kt          # Android Auto / CarPlay : quel téléphone, quelle application
│   │   │   ├── UsbPhone.kt            # Téléphone en USB : Apple / Android / AOAP, règles de temps (#251)
│   │   │   ├── ImmersivePolicy.kt     # Applications en plein écran : règle commune avec MG4Dash pour policy_control (#248)
│   │   │   ├── ImmersiveCleanup.kt    # Applications en plein écran : ne retire que nos entrées devant un ancien MG4Dash
│   │   │   ├── ChargeEnergyLearning.kt # Énergie des charges : table apprise par tranche de 1 %, source retenue
│   │   │   ├── TripSegments.kt        # Trajet découpé par profil, « Mixte », part d'un profil
│   │   │   ├── TripCurve.kt           # Graphique d'un trajet : points relevés, barres choisies à l'affichage
│   │   │   ├── StatsCsv.kt            # Export CSV : trajets, recharges, portions par profil
│   │   │   ├── QuickSettings.kt       # Pop-up Réglages rapides : tuiles choisies
│   │   │   ├── DashcamRemoteModel.kt  # Application caméra : contrat, détection, compteur REC, place sur la clé
│   │   │   ├── AbrpTelemetry.kt       # ABRP : relevé envoyé et cadence
│   │   │   ├── BubbleColors.kt        # Boutons flottants : pastilles de couleur, contraste du texte
│   │   │   ├── BubbleStyle.kt         # Boutons et barres flottants : style commun, ou le leur
│   │   │   ├── FloatingBar.kt         # Barres flottantes : éléments, taille, encombrement ; place par application (FloatingPlaces)
│   │   │   ├── FloatingMerge.kt       # Une bulle qui devient une barre, et l'inverse ; ordre de la liste
│   │   │   ├── ShowApps.kt            # « Afficher dans » : règles et liste des applications
│   │   │   ├── PowerSmoother.kt       # Garde-voiture : puissance tirée de la batterie, lissée
│   │   │   ├── CustomRule.kt          # Mes automatisations : modèle (+ CustomRuleLogic, CustomRuleText, CustomRuleTemplates)
│   │   │   └── ProfileBackup.kt       # Format de la sauvegarde véhicule
│   │   │
│   │   ├── profile/
│   │   │   ├── ActiveProfile.kt       # Dernier profil appliqué (raccourcis par profil)
│   │   │   ├── SpeedAlertWatch.kt     # Alertes de vitesse surveillées après un profil (SWI133)
│   │   │   ├── ProfileManager.kt      # CRUD profils (SharedPreferences + Gson)
│   │   │   ├── ProfileApplier.kt      # Application des réglages au véhicule (async)
│   │   │   ├── ProfileTriggers.kt     # Quand le profil s'applique : démarrage, contact, vrai READY
│   │   │   └── ProfileBackupManager.kt# Sauvegarde / restauration en mémoire véhicule
│   │   │
│   │   ├── hardware/
│   │   │   ├── MG4Hardware.kt         # Abstraction matérielle (4 couches)
│   │   │   ├── SaicVoice.kt           # Voix de la voiture (moteur SAIC com.saicmotor.voicetts)
│   │   │   ├── StatsCollector.kt      # Relevés des statistiques (seulement si elles sont activées)
│   │   │   ├── ClusterTabReader.kt    # Onglet affiché sur le combiné
│   │   │   ├── SwcFocus.kt            # Ce que commande le joystick droit (médias, écran conducteur, clim)
│   │   │   ├── BatteryTypeConfig.kt   # Type de batterie (A9) : limite de charge réglable ou non
│   │   │   ├── ChargeProbe.kt         # Sonde de diagnostic de la charge (journal MG4_CHARGE)
│   │   │   ├── DriverSide.kt          # Côté du volant lu sur la voiture (côté du menu)
│   │   │   ├── HeatEquipmentReader.kt # Sièges et volant chauffants déclarés par la voiture
│   │   │   ├── RearCollisionEquipment.kt # Alerte de collision arrière déclarée par la voiture
│   │   │   ├── UsbPhoneKick.kt        # Nouvelle détection du téléphone : annonce USB et remise à zéro de la prise (#251)
│   │   │   ├── TyreProbe.kt           # Relevés de pression, température et état des pneus
│   │   │   └── VehicleWriteGate.kt    # Verrou de vitesse posé dans les primitives d'écriture
│   │   │
│   │   ├── backup/
│   │   │   ├── SettingsBackup.kt      # Export / import des réglages, exclusions, famille de firmwares (#269)
│   │   │   └── AppRestart.kt          # Redémarrage après un import
│   │   │
│   │   ├── stats/
│   │   │   ├── StatsStore.kt          # Historique des statistiques : fichier, purge à la lecture
│   │   │   ├── TripCostPrice.kt       # Coût du trajet : prix moyen du kWh sur 30 jours, gardé en mémoire
│   │   │   └── StatsExport.kt         # Écriture des exports : Téléchargements, clé USB, dossier choisi
│   │   │
│   │   ├── accessibility/
│   │   │   ├── KeyCaptureService.kt   # Service d'accessibilité — voit les touches avant le launcher
│   │   │   ├── AccessibilityServiceList.kt # Le service est-il activé ? (formes longue et courte du nom)
│   │   │   └── AdvancedShortcuts.kt   # Stockage (touche, type d'appui) → action
│   │   │
│   │   ├── shortcut/
│   │   │   ├── RegenCycle.kt          # Séquence du cycle de régénération choisie par l'utilisateur
│   │   │   ├── DriveModeCycle.kt      # Modes retenus du cycle des modes de conduite
│   │   │   ├── OnePedalReturn.kt      # 1 Pédale au second appui : « Comme avant » ou niveau fixe
│   │   │   └── ShortcutAction.kt      # Catalogue des actions, partagé par les deux systèmes
│   │   │
│   │   ├── bluetooth/
│   │   │   └── BluetoothProfileManager.kt # Profil appliqué à la connexion d'un appareil
│   │   │
│   │   ├── api/
│   │   │   ├── ExternalApi.kt         # Contrat de l'API externe (actions, clés, verrous)
│   │   │   ├── ExternalApiReceiver.kt # Réception des intents tiers
│   │   │   ├── StateProvider.kt       # Lecture de l'état (ContentProvider)
│   │   │   ├── ProfilesProvider.kt    # API Profils : lire et appliquer les profils (ContentProvider)
│   │   │   └── ProfileApiAccess.kt    # API Profils : applications autorisées ou refusées, signature
│   │   │
│   │   ├── automation/
│   │   │   ├── AutomationSettings.kt        # Profil selon la température
│   │   │   ├── AutomationDecision.kt        # Décision pure (testable hors Android)
│   │   │   ├── ClimateAutomationSettings.kt # Déclenchement A/C
│   │   │   ├── SoundAutomation.kt           # Sons : lecture, volume et source audio rendus
│   │   │   ├── SoundAutomationSettings.kt   # Sons : fichiers, moments, profils
│   │   │   ├── CustomRules.kt              # Mes automatisations : moteur, relevés, déclencheurs
│   │   │   ├── CustomRuleStore.kt          # Mes automatisations : règles enregistrées (30 au plus)
│   │   │   ├── RuleServices.kt             # Mes automatisations : écritures, Android, position
│   │   │   ├── AbrpStore.kt                # Comptes ABRP, clé API, import du fichier modèle
│   │   │   ├── AbrpStream.kt               # Envoi continu vers ABRP (cadence, journal résumé)
│   │   │   ├── AcKeepOff.kt                # Garder l'A/C coupé quand la consigne change
│   │   │   ├── TurnSignalWatcher.kt        # Clignotant relu toutes les 250 ms quand une règle s'en sert
│   │   │   └── ClimateAutomationDecision.kt
│   │   │
│   │   ├── ui/
│   │   │   ├── DashboardFragment.kt   # Écran principal (3 sous-onglets)
│   │   │   ├── ProfileFragment.kt     # Liste des profils
│   │   │   ├── ProfileEditFragment.kt # Éditeur plein écran (3 sous-onglets)
│   │   │   ├── SettingsFragment.kt    # Réglages (4 sous-onglets)
│   │   │   ├── ShortcutsFragment.kt   # Raccourcis : boutons physiques et pages de réglage
│   │   │   ├── AutomationFragment.kt  # Automatisations
│   │   │   ├── WheelButtonsPage.kt    # Boutons physiques : une carte par touche, Court / Long / Double
│   │   │   ├── QuickSettingsPage.kt   # Page Réglages rapides : choix et ordre des tuiles
│   │   │   ├── CustomRulesPage.kt     # Mes automatisations : liste, historique, variables, lieux
│   │   │   ├── AbrpDialogs.kt         # Comptes ABRP : liste, fenêtre d'un compte, fichier modèle
│   │   │   ├── DashcamUi.kt           # Textes du test de la clé USB de l'application caméra
│   │   │   ├── FlowRow.kt             # Rangée qui passe à la ligne (puces des Réglages rapides, ABRP)
│   │   │   ├── CustomRuleEditFragment.kt # Éditeur Quand / Et si / Alors (une colonne)
│   │   │   ├── Assistant.kt           # Fenêtre à étapes de l'éditeur (Retour, chemin, grande fenêtre)
│   │   │   ├── RuleValueDialogs.kt    # Valeurs d'une règle, sans clavier
│   │   │   ├── TripCurveView.kt       # Graphique de consommation d'un trajet
│   │   │   ├── ExportDialog.kt        # Choix de la destination d'un export (+ ImportDialog)
│   │   │   ├── BubbleColorViews.kt    # Couleur des bulles : pastilles et sélecteur de teinte
│   │   │   ├── FloatingButtonsPage.kt # Page des boutons flottants, deux colonnes (+ FloatingRows, FloatingButtonEditor, FloatingBarEditor)
│   │   │   ├── StatsFragment.kt       # Statistiques (3 sous-onglets)
│   │   │   ├── ProfileAdapter.kt      # Adaptateur RecyclerView profils
│   │   │   ├── KeeperScene.kt        # Garde-voiture : ce que partagent l'écran et l'aperçu du cadrage
│   │   │   ├── KeeperImagesCard.kt   # Garde-voiture : carte des images (+ KeeperImportDialog, KeeperFramingDialog)
│   │   │   ├── widget/KeeperEffectView.kt # Garde-voiture : socle des animations (KeeperAirView, KeeperNightView, KeeperWatchView)
│   │   │   ├── AppDialog.kt           # Fenêtres de l'app : confirmation, grille de choix, listes, boutons − / +
│   │   │   ├── WebhookAskDialog.kt    # Raccourci perso : valeur demandée avant l'envoi d'un webhook
│   │   │   ├── GarageRescueDialog.kt  # Raccourci de secours en Mode Garage : le désactiver ?
│   │   │   ├── ImmersiveAppsDialog.kt # Applications en plein écran : Normal / Bandeau / Barre / Tout par application
│   │   │   ├── RestoreProfilesDialog.kt # « Restaurer les profils ? » — liste des profils retrouvés
│   │   │   ├── StatsDialogs.kt        # Compléter une recharge, corriger un tarif (sans clavier)
│   │   │   ├── ClusterSettingsPreview.kt # Aperçu de l'écran conducteur dans les réglages (trajet simulé)
│   │   │   ├── ClusterLayoutEditor.kt # Écran conducteur : personnalisation avancée (aperçu, cases, glisser-déposer)
│   │   │   ├── widget/ClusterBlocks.kt # Écran conducteur : valeurs des cases d'information
│   │   │   ├── InfoIcons.kt           # Pictogrammes des informations (cases et bulles)
│   │   │   ├── ShortcutIcons.kt       # Pictogrammes du choix d'une action
│   │   │   ├── BubbleIcons.kt         # Bulles-icônes : icônes d'applications, choix du symbole (+ BubbleSymbols)
│   │   │   ├── ShowAppsDialog.kt      # « Afficher dans » : les applications où s'affiche une bulle ou une barre
│   │   │   ├── widget/ClusterGraphs.kt # Dessin du module Graphique
│   │   │   ├── widget/TyreCarView.kt  # La voiture vue de dessus (pop-up et module des pneus)
│   │   │   ├── RuleLaunchers.kt       # Mes automatisations : ce qui lance une règle à la demande
│   │   │   ├── widget/ClusterGaugeView.kt # Module de l'écran conducteur (anneau, arc ou barre discrète ; charge)
│   │   │   ├── widget/ConsumptionBarView.kt # Couleurs de la consommation : la barre à deux poignées
│   │   │   ├── widget/ChargeCurveView.kt # Courbe du pop-up de charge
│   │   │   ├── widget/ChargeLimitSliderView.kt # Barre de batterie, curseur de la limite de charge
│   │   │   ├── widget/ChargeScheduleBarView.kt # Charge programmée : la barre de 24 h et ses poignées
│   │   │   ├── widget/SegmentSwitch.kt # Interrupteur « Non | Oui » en segments
│   │   │   └── widget/RailButton.kt   # Entrées du menu et pastilles de sous-onglet
│   │   │
│   │   ├── service/
│   │   │   ├── MG4ControlService.kt   # Service de premier plan (boot, raccourcis, API externe)
│   │   │   ├── OverlayKit.kt          # Socle des pop-ups et bandeaux : échelle, fonds, place à l'écran
│   │   │   ├── OverlayNavigation.kt   # Navigation au joystick droit dans un pop-up
│   │   │   ├── ProfilePickerOverlay.kt# Sélecteur de profils (pop-up plein cadre)
│   │   │   ├── HvacPopupOverlay.kt    # Pop-up HVAC (+ HvacPopupSkin.kt, sa peinture)
│   │   │   ├── ProfileConfirmOverlay.kt # Bandeau OUI/NON des automatisations
│   │   │   ├── VehiclePowerOffOverlay.kt # Bandeau de confirmation d'extinction
│   │   │   ├── UpdateOverlay.kt      # Bandeau « MAJ disponible » sur l'écran du véhicule
│   │   │   ├── ChargeMonitor.kt       # Suivi de charge en arrière-plan (pop-up et statistiques)
│   │   │   ├── ChargePopupOverlay.kt  # Pop-up de charge (plein cadre), V2L compris
│   │   │   ├── ChargePlanWindow.kt    # Pop-up de charge : la fenêtre « Charge programmée »
│   │   │   ├── PreClimate.kt          # Garde-voiture : programme, verrouillage, arrêts (+ fenêtre et écran de suivi)
│   │   │   ├── DashcamRemote.kt       # Surveillance : START / STOP de l'application caméra, état REC, test de la clé
│   │   │   ├── KeeperEventsPopup.kt   # Garde-voiture : bilan de fin, événements caméra
│   │   │   ├── FloatingButtonsOverlay.kt # Bulles et barres par-dessus les applications (+ FloatingBarView, FloatingButtonState, FloatingHalo)
│   │   │   ├── BarCells.kt            # Informations d'une barre flottante : case de largeur fixe
│   │   │   ├── InfoTexts.kt           # Texte d'une information (bulles et barres), plus longues valeurs possibles
│   │   │   ├── CustomShortcutRunner.kt # Exécution d'un raccourci perso
│   │   │   ├── QuickSettingsOverlay.kt # Pop-up Réglages rapides (+ QuickTiles, lecture et écriture des tuiles)
│   │   │   ├── VehicleCommands.kt     # Écritures partagées par l'API externe et les automatisations
│   │   │   ├── ProjectionShortcut.kt  # Raccourci Android Auto / CarPlay (+ ProjectionHvacZone, zone clim)
│   │   │   ├── ProjectionKick.kt      # Nouvelle détection du téléphone : démarrage, réveil, raccourci (#251)
│   │   │   ├── ImmersiveApps.kt       # Applications en plein écran : choix, passages, suivi de MG4Dash (#248)
│   │   │   ├── TyrePopupOverlay.kt    # Pop-up Pression des pneus
│   │   │   ├── TripMeter.kt           # Compteurs de trajet depuis le démarrage et depuis la dernière charge
│   │   │   ├── VolumeOverlay.kt       # Pastille du volume en haut de l'écran
│   │   │   ├── AppToggleRunner.kt     # Retour à l'écran d'avant quand l'application est déjà devant
│   │   │   ├── CentralTasks.kt        # Application à l'écran et tâches récentes de l'écran central, sans celle du combiné
│   │   │   ├── SaicHvacPanel.kt       # Panneau clim d'origine : fermeture et remplacement par le pop-up
│   │   │   └── ClusterModuleOverlay.kt # Fenêtre du module sur l'écran du combiné, relevés et onglet
│   │   │
│   │   ├── receiver/
│   │   │   ├── BootReceiver.kt        # Récepteur de démarrage système
│   │   │   └── PackageReplacedReceiver.kt # Relance après une mise à jour
│   │   │
│   │   ├── util/
│   │   │   ├── FirmwareInfo.kt        # Détection firmware + mode forcé
│   │   │   ├── ClusterModuleSettings.kt # Écran conducteur : activation, module par onglet, style, disposition, unités, actualisation, animation
│   │   │   ├── RemovedShortcuts.kt    # Libère les boutons du volant qui portaient « Module suivant », message au lancement
│   │   │   ├── DistanceSetting.kt     # Unité de distance générale : Auto / km / miles
│   │   │   ├── ClockOffsetSetting.kt  # Décalage de l'heure affichée, en minutes
│   │   │   ├── ConsumptionColorSetting.kt # Couleurs de la consommation : activation, Automatique / Manuel, seuils, couleurs
│   │   │   ├── MG4LinkPage.kt         # MG4Link : version installée, session Android Auto, interrupteur de la page de l'onglet
│   │   │   ├── SetpointOffsetSetting.kt # Décalage de la consigne, en degrés
│   │   │   ├── VolumeDisplaySetting.kt # Affichage du volume : choix et durée
│   │   │   ├── ClimateAutoScope.kt    # Ce que règle AUTO : recirculation laissée à la voiture ou gardée
│   │   │   ├── ChargePopupSettings.kt # Pop-up de charge : activé ou non
│   │   │   ├── AndroidSettings.kt     # Ouverture des paramètres Android (bouton et raccourci)
│   │   │   ├── TrackMode.kt           # Track mode : présent sur cette voiture ? l'ouvrir
│   │   │   ├── TyreUnitSetting.kt     # Unité de pression commune au pop-up, aux bulles et au combiné
│   │   │   ├── ClusterHistoryStore.kt # Fichier de l'historique du module Graphique (écriture atomique)
│   │   │   ├── FloatingButtonSettings.kt # Boutons flottants, par profil (+ FloatingProfiles)
│   │   │   ├── CustomShortcutSettings.kt # Raccourcis perso enregistrés
│   │   │   ├── KeeperImageStore.kt   # Garde-voiture : lecture, copie et réglages des images importées
│   │   │   ├── PreClimateSettings.kt  # Garde-voiture : réglages de la page et derniers choix
│   │   │   ├── GarageMode.kt          # Mode Garage — met tous les automatismes en veille
│   │   │   ├── NavSide.kt             # Côté du menu : Auto / Gauche / Droite
│   │   │   ├── ButtonLines.kt         # Libellés de bouton sur deux lignes, sinon « … »
│   │   │   ├── FirmwareHelper.kt      # Lecture version firmware complète (async)
│   │   │   ├── LocaleHelper.kt        # Gestion de la langue (12 langues) et de la taille du texte
│   │   │   ├── ScreenOff.kt           # Écran central éteint / allumé : la commande d'origine, l'état annoncé par la voiture
│   │   │   ├── DashcamApp.kt          # Garde-voiture : applications caméra pilotables et celle choisie, ancienne ou absente
│   │   │   ├── ThemeHelper.kt         # Thème auto / sombre / clair
│   │   │   └── DataUsage.kt           # Consommation de données (interface Ethernet)
│   │   │
│   │   ├── update/
│   │   │   ├── UpdateChecker.kt       # Vérification des releases GitHub (stable et bêta)
│   │   │   ├── UpdateDialogManager.kt # Dialog MAJ + DownloadManager
│   │   │   ├── UpdateNotifier.kt     # Quand signaler une MAJ sur l'écran du véhicule
│   │   │   ├── UpdateInfo.kt          # Description d'une version disponible
│   │   │   ├── ApkSecurity.kt         # Contrôle de signature de l'APK téléchargé
│   │   │   ├── SilentInstaller.kt     # Installation sans confirmation (session PackageInstaller)
│   │   │   ├── InstallResultReceiver.kt # Résultat de l'installation
│   │   │   └── ApkCleanup.kt          # Nettoyage des anciens APK
│   │   │
│   │   └── debug/
│   │       ├── AppLogger.kt           # Buffer de logs en mémoire
│   │       └── CrashLogger.kt         # Trace de plantage écrite sur disque
│   │
│   ├── res/
│   │   ├── layout/                    # Écrans, dialogs et items de liste
│   │   ├── navigation/nav_graph.xml   # Dashboard → Profils / Réglages / Raccourcis / …
│   │   ├── values/strings.xml         # Chaînes FR (+ values-en, -de, -es, -it, -pt, -tr, -pl, -nb, -cs, -ru, -uk)
│   │   ├── values/colors.xml          # Palette claire
│   │   └── values-night/colors.xml    # Palette sombre (mêmes noms de token)
│   │
│   └── AndroidManifest.xml
│
└── mockup/
    └── index.html                     # Maquette interactive HTML 1280×480
```

---

## Couches matérielles

`MG4Hardware` est organisé en **4 couches d'accès**, du plus haut niveau au plus bas, avec repli automatique en cas d'échec.

### Katman1 — Android Automotive Car API
Couche principale. Utilise les APIs officielles Android Automotive :
- `CarPropertyManager` → modes de conduite, régénération, pédale unique
- `CarHvacManager` → siège chauffant, volant chauffant

La connexion est initialisée par réflexion sur `Car.createCar()` avec plusieurs surcharges tentées successivement. Les actions en attente sont mises en file d'attente et exécutées dès que le service est prêt.

### Katman2 — Raw Binder (fallback)
Repli sur `ServiceManager.getService("vehiclesetting")` avec appels `binderTransact()` directs. Souvent bloqué par SELinux en production.

### Katman4 — Services ADAS (firmware-specific)
Couche dédiée aux fonctions ADAS, chargée dynamiquement selon la génération de firmware :

| Firmware | Service | Mécanisme |
|----------|---------|-----------|
| **SWI133** | `VehiclePropertyManager` | Chargé depuis l'APK launcher via `ClassLoader` + réflexion sur `mIVehiclePropertyService`. Utilise `getMixProperty()` / `setMixProperty()` |
| **SWI68** | `VehicleSettingManager` | Singleton statique chargé via réflexion. Utilise `setAccTjaMode()` / `setLaneKeepingWarningSound()` |
| **SWI69 / SWI131** | `VehicleSettingManager` | Même singleton que SWI68. Utilise `setFcwState()` / `getFcwState()` / `setFcwAutoBrakeMode()` / `setFcwSensitivity()` pour l'AEB. Valeurs confirmées empiriquement sur véhicule réel : `setFcwState(1)` = DÉSACTIVER, `setFcwState(2)` = ACTIVER. |
| **SWI165** | `VehicleSettingManager` | Même SDK que SWI68 (`com.saicmotor.sdk.vehiclesettings`). ADAS via `setAccTjaMode()`. AEB via `setAutoEmergencyBraking(1/2)` comme toggle principal + `setFcwAlarmMode(1/2)` + `setFcwAutoBrakeMode(1/2)`. Modes : 1=OFF, 2=ON. |

### Détection du firmware

```kotlin
// util/FirmwareInfo.kt
FirmwareInfo.initWithContext(context)   // Charge le mode forcé depuis SharedPreferences
val gen = FirmwareInfo.getGeneration()  // Lit ro.build.mt2712.version
// → Gen.SWI133 | Gen.SWI68 | Gen.UNKNOWN

// Si firmware inconnu, l'utilisateur peut forcer un mode :
FirmwareInfo.forceGeneration(context, FirmwareInfo.Gen.SWI133)
FirmwareInfo.isForced(context)          // true si mode forcé actif
FirmwareInfo.getDetectedString()        // Ex : "SWI69-12345" (brut)
```

Le résultat est mis en cache. Si le firmware est `UNKNOWN` et aucun mode forcé, un dialog d'avertissement s'affiche au démarrage. L'utilisateur peut choisir de continuer et forcer SWI133 ou SWI68 via les chips de la top bar.

---

## Système de profils

### Modèle `DrivingProfile`

```kotlin
data class DrivingProfile(
    val id: String,             // UUID unique
    val name: String,           // Nom affiché
    val driveMode: DriveMode,   // ECO / NORMAL / SPORT / SNOW / CUSTOM
    val regenLevel: RegenLevel, // OFF / LOW / MEDIUM / HIGH / ADAPTIVE / ONE_PEDAL
    val steeringHeat: Boolean,
    val seatHeatLeft: Int,      // 0–3
    val seatHeatRight: Int,     // 0–3
    // Prise en compte du chauffage, décorrélée de la valeur : null ou true = appliquer
    val steeringHeatEnabled: Boolean?,
    val seatHeatEnabled: Boolean?,
    val regenEnabled: Boolean?, // Régénération : null ou true = appliquer, false = inchangée
    // ADAS
    val overspeedAlarm: Boolean,
    val speedLimitTone: Boolean,
    val adasMode: Int,          // 0=Off 1=Lim 2=Auto 3=ACC 4=ICA
    val swi68AdasMode: Int,     // Swi68Mode.OFF / ACC / TJA
    val swi132LimiterConfigured: Boolean,
    val swi132SasMode: Int,     // 0=Désactivé 2=Manuel 3=Intelligent
    // Anti-collision avant
    val aebEnabled: Boolean,
    val aebMode: Int,           // 1=Alerte 2=Alerte+Freinage
    val aebSensitivity: Int,    // 0=non configuré 1=Faible 2=Standard 3=Élevé
    // Sortie de voie
    val elkMode: Int,           // 0=non configuré 1=OFF 2=Alerte 3=Aider 5=Maintien
    val elkSensitivity: Int,
    val laneChosen: Boolean?,   // true = enregistré avec les deux suivants ; sinon les anciens champs comptent :
    val laneSound: Boolean?,    //   soundWarning, ou lasAudibleWarning / lasVibrationReminder sur SWI132
    val laneVibration: Boolean?, // null = inchangé
    // Divers
    val energySaving: Boolean,
    val tsrEnabled: Boolean,
    val isDefault: Boolean,
    // ESC / somnolence : null = non configuré, le profil n'y touche pas
    val escEnabled: Boolean?,
    val drowsinessEnabled: Boolean?,
    val drowsinessSensitivity: Int?,  // 1=Faible 2=Standard 3=Élevé
    val rearCollision: Boolean?,      // Alerte de collision arrière ; null = le profil n'y touche pas
    val autoHighBeam: Boolean?,       // Feux de route auto ; null = le profil n'y touche pas
    val btDeviceMac: String?          // Appareil Bluetooth associé
)
```

> **Pourquoi ces champs sont nullables :** Gson n'appelle pas le constructeur Kotlin. Un défaut
> déclaré `= true` ne s'appliquerait donc **pas** aux profils déjà enregistrés — champ absent du
> JSON, la JVM met `false`, et l'ESC se retrouverait désactivé sur tous les anciens profils.
> `null` signifie « profil antérieur à cette fonctionnalité », et ce sont les accesseurs qui
> tranchent.

### Persistance

Les profils sont sérialisés en JSON via **Gson** et stockés dans `SharedPreferences`. Maximum **10 profils** par appareil
(`ProfileManager.MAX_PROFILES`). Au-delà de cinq, le sélecteur fait défiler ses cartes et la page « Cycle profils »
passe sur deux rangées de cinq. Une version antérieure à la 2.6.9 lit et applique les dix, mais n'en crée plus et n'en
restaure que cinq depuis la sauvegarde du véhicule.

### Application d'un profil

**Quand** (*Réglages → Avancé*, `ProfileTriggers.kt`). `IGNITION_RUN` (Katman5) n'est **pas** le READY :
il arrive au contact, avec l'écran. Le vrai READY est `SENSOR_EPTRDY` (`ReadyWatcher`, lu chaque seconde).
Sur SWI133, le passage en READY envoie CRANK puis un second RUN 0,4 à 0,7 s plus tôt ; sur SWI68, aucun
second RUN n'a été observé.

| Choix | Le profil s'applique |
|---|---|
| **Démarrage et READY** (par défaut) | au démarrage du service, puis à chaque `IGNITION_RUN` — inchangé |
| **Démarrage** | au démarrage du service et à chaque `IGNITION_RUN` de réveil ; un RUN qui suit un RUN (par CRANK) est ignoré |
| **READY** | à chaque vrai READY, ou dès sa première lecture si la voiture y est déjà ; si le READY reste illisible 30 s après RUN, le profil s'applique quand même |

Le choix vaut pour toute la chaîne (manuel, température, Bluetooth, défaut). Firmware inconnu : le choix
est masqué et le comportement par défaut s'applique.

`ProfileApplier.apply()` exécute les appels matériels dans l'ordre suivant sur `Dispatchers.IO` :
1. Mode de conduite (rapide — binder)
2. Niveau de régénération (rapide — binder)
3. Volant chauffant (~2 s — polling de confirmation d'état)
4. Siège gauche (~7 s — polling par toggle)
5. Siège droit (~7 s — polling par toggle)
6. Attente Katman4, puis ADAS selon firmware, anti-collision avant, somnolence, sortie de voie,
   feux de route automatiques
7. ESC, après le reste (#277) : au moins 5 s après l'événement RUN, trois lectures concordantes à
   500 ms d'écart, voiture arrêtée, puis une seule bascule vérifiée pendant environ 4 s — annulé si le
   contact change, si le Mode Garage s'active ou si un profil plus récent est appliqué. Juste après un
   démarrage à chaud, les calculateurs peuvent donner un état transitoire

Un profil avec **One Pedal** est relu chaque seconde pendant 30 s, puis 3 s après le READY : si la
voiture l'a annulé, MG4Control le réécrit, deux fois au plus pendant ces 30 s.

Les réglages de sécurité sont **omis quand le profil ne les configure pas**, plutôt qu'écrits à une
valeur par défaut : l'écriture de l'ESC est une bascule pilotée par une relecture, viser « ON » à
partir d'une lecture douteuse le désactiverait.

---

## Interface utilisateur

### Navigation
Depuis la 2.7.0, le **menu principal** est une colonne à gauche : le logo MG4Control, qui ramène au
tableau de bord (cinq appuis rapides révèlent le Diagnostic), puis Profils, Raccourcis,
Automatisation, Statistiques et Réglages. Un second appui sur l'entrée affichée revient au tableau
de bord. *Réglages → Interface → Côté du menu* le passe à droite : **Auto** (par défaut) suit le côté
du volant lu sur la voiture (`0x2170421e`, octet 0 ; le dernier côté lu sert au démarrage suivant),
**Gauche** et **Droite** le forcent.

L'application utilise un **NavController** avec **8 destinations** :

```
DashboardFragment (départ)
    ├──► ProfileFragment ──► ProfileEditFragment  (création / édition, plein écran)
    ├──► ShortcutsFragment
    ├──► AutomationFragment ──► CustomRuleEditFragment  (éditeur de Mes automatisations)
    ├──► StatsFragment
    └──► SettingsFragment
```

### Sous-onglets
Six écrans partagent le même motif : une rangée de **pastilles** en haut choisit le sous-onglet (elle
défile si elle déborde, et passe à droite avec le menu), le contenu défile dessous, et ce qui
n'appartient à aucun sous-onglet reste dans un bandeau persistant (nom du profil, interrupteur
maître) ou en pied de page (Annuler / Enregistrer).

| Écran | Sous-onglets |
|---|---|
| Dashboard | Conduite · Sécurité · Confort |
| Éditeur de profil | Conduite · Sécurité · Confort |
| Raccourcis | Boutons physiques · 1 Pédale · ADAS · Cycle regen · Cycle des modes · Cycle profils · Cycle sources · Garde-voiture · Réglages rapides · Boutons flottants · Raccourcis perso — la page d'une fonction n'apparaît que si elle est attribuée |
| Automatisation | Profils · Climatisation · Écran · En quittant · Sons · Mes automatisations |
| Statistiques | Général · Trajets · Recharge |
| Réglages | Langues · Interface · Réglages avancés · Infos |

Un onglet dont la page n'a plus aucune section visible sur le firmware courant est **masqué** —
mieux vaut pas d'onglet qu'un onglet qui ouvre une page vide. Chaque écran rouvre le dernier
sous-onglet affiché, le temps de la session.

### Dimensionnement
Tailles reprises de DiAuto-MG4, calées sur la lisibilité au volant : titres **22sp**, textes
**18–19sp**, boutons **64dp** de haut, interrupteurs « Non | Oui » en segments **64dp / 21sp**,
pastilles de sous-onglet **62dp / 21sp**, cartes au rayon **24dp**, menu principal **184dp**. Un
libellé de bouton passe sur deux lignes s'il y a la place, sinon il finit par « … » (`util/ButtonLines`),
selon la langue et la taille du texte.

### Fenêtres et pop-ups
- **Fenêtres de l'application** — `ui/AppDialog` : une carte arrondie sans décor, à la largeur
  qu'on lui donne (celle par défaut d'un dialogue Android est trop étroite pour un écran de
  voiture). `confirmer` pour une confirmation simple, au ton neutre, d'alerte ou de danger ;
  `choisir` pour une grille de tuiles ; `options` pour une liste à choix unique ; `segments` pour un
  choix à cases ; `repeter` pour un bouton − ou + qui se répète quand on le maintient. Tout nouveau
  oui / non de l'application passe par `AppDialog.confirmer`.
- **Pop-ups et bandeaux** — `service/OverlayKit` : leurs mises en page sont écrites pour une carte
  de base (1108 × 392 dp) et gonflées avec une densité corrigée, pour occuper la même part de
  l'écran partout. Si la fenêtre accordée est plus petite que prévu, la carte est réduite d'un
  bloc et le journal `MG4_OVERLAY` donne la place trouvée. Les teintes sont posées par le code :
  ces mises en page sont gonflées hors de l'activité, sans la fabrique AppCompat.

### Palette de couleurs

L'application suit le thème clair ou sombre. Les valeurs claires sont dans
`res/values/colors.xml`, les sombres dans `res/values-night/colors.xml` — **mêmes noms de token
des deux côtés**, c'est la seule règle à respecter en ajoutant une couleur.

| Token | Clair | Sombre | Usage |
|-------|-------|--------|-------|
| `dash_bg` | `#F2F5FA` | `#0C111B` | Fond général |
| `dash_card` | `#FFFFFF` | `#151E2C` | Cartes |
| `dash_section` | `#EEF2F8` | `#1B2636` | Sections internes |
| `dash_border` | `#D5DEEA` | `#2A384B` | Bordures et séparateurs |
| `dash_btn` | `#EEF2F8` | `#1B2636` | Fond de bouton inactif |
| `dash_text_lo` | `#7A8699` | `#7F8DA3` | En-têtes de section |
| `dash_accent` | `#1F5FC4` | `#A6C8FF` | Sélection active (bleu) |
| `dash_accent_dim` | `#DCE8FB` | `#22344F` | Fond de la sélection active |
| `dash_eco` | `#16A34A` | `#22C55E` | Mode ECO (vert) |
| `dash_warn` | `#D97706` | `#F59E0B` | Avertissement (orange) |
| `dash_danger` | `#E11D48` | `#F43F5E` | Suppression / danger |
| `text_primary` | `#101826` | `#F1F5FC` | Texte principal |
| `text_secondary` | `#556274` | `#A8B6CA` | Texte secondaire |

Chaque couleur `*_dim` est le fond associé à sa couleur vive : `dash_eco_dim`, `dash_warn_dim` et
`dash_danger_dim` suivent le même principe que `dash_accent_dim`.

> **Piège de nommage :** `bg_dark` vaut `#F2F5FA` en thème clair. Le nom date d'une époque où
> l'application n'avait qu'un thème sombre ; il désigne le fond général, pas une couleur foncée.

---

## API externe (KeyMapper, Tasker…)

Permet à une application tierce de déclencher les fonctions de MG4Control (issue #79).

> **Désactivée par défaut.** Elle s'active dans *Réglages → Réglages avancés → « API externe »*,
> avec une confirmation explicite. Tant qu'elle est désactivée, toute commande reçue est refusée
> et journalisée. Une fois activée, **n'importe quelle application installée** peut envoyer ces
> intents : ils ne sont protégés par aucune permission, car KeyMapper et Tasker viennent du Play
> Store et ne peuvent pas en détenir une de niveau `signature`.

### Actions directes — une action d'intent par commande

Aucun extra requis : c'est la forme utilisable depuis **KeyMapper**, dont l'éditeur d'intent ne
propose que le type (*Broadcast receiver*) et la chaîne d'action.

| Action | Effet |
|---|---|
| `com.mg4.control.action.ONE_PEDAL` | Bascule 1 Pédale ; au retour, le niveau d'avant ou le niveau choisi |
| `com.mg4.control.action.ENERGY_SAVING_TOGGLE` | Économie d'énergie |
| `com.mg4.control.action.PROFILE_PICKER` | Ouvre le sélecteur de profil à l'écran |
| `com.mg4.control.action.OPEN_APP` | Ouvre MG4Control |

Ce sont des **bascules** : chaque envoi inverse l'état, il n'existe pas de « mettre à ON ».

> **Commandes volontairement hors API.** `VEHICLE_POWER_OFF`, `ADAS_CYCLE`, `AEB_CYCLE`,
> `TSR_TOGGLE`, `OVERSPEED_ALARM`, `SPEED_LIMIT_TONE`, `SOUND_WARNING`, `REAR_COLLISION_TOGGLE` et `LANE_VIBRATION_TOGGLE` ne sont **pas** exposées :
> elles touchent à la sécurité active ou coupent le véhicule. Le refus s'applique aussi à
> `EXECUTE` — les retirer des seules actions directes n'aurait rien protégé. Elles restent
> pilotables depuis l'application et les raccourcis volant.

**Dans KeyMapper** : ajouter une action → *Intent* (version 2.3.0 minimum) → type
**Broadcast receiver** → coller la chaîne dans le champ *Action*.

### `EXECUTE` — pour Tasker, adb, scripts

`com.mg4.control.action.EXECUTE` avec un extra texte `action` valant **le nom d'une action de
raccourci**, à l'exception de celles listées ci-dessus comme hors API. Cela couvre donc bien plus
que les quatre actions directes : `REGEN_CYCLE`, `SEAT_HEAT_LEFT_CYCLE`, `HVAC_RECIRC_CYCLE`,
`BRIGHTNESS_UP`… — les noms exacts sont ceux de `shortcut/ShortcutAction.kt`.

Deux d'entre elles réclament un extra, et ne peuvent donc pas exister en action directe :

- `APPLY_PROFILE` — exige un extra `profile` : le nom du profil, insensible à la casse
- `OPEN_CUSTOM_APP` — ouvre l'application configurée dans les raccourcis

```bash
adb shell am broadcast -a com.mg4.control.action.EXECUTE \
  --es action APPLY_PROFILE --es profile "Trajet domicile"
```

### `SET` — écriture directe d'une valeur

`com.mg4.control.action.SET` avec les extras `key` et `value` :

| `key` | `value` accepté |
|---|---|
| `drive_mode` | `ECO` `NORMAL` `SPORT` `SNOW` `CUSTOM` |
| `regen` | `OFF` `LOW` `MEDIUM` `HIGH` `ADAPTIVE` `ONE_PEDAL` |
| `seat_heat_left` | `0` à `3` |
| `seat_heat_right` | `0` à `3` |
| `steering_heat` | `0`/`1` ou `false`/`true` |
| `profile` | nom du profil |
| `hvac_power` | `0`/`1` — marche/arrêt de la clim |
| `ac` | `0`/`1` — compresseur A/C |
| `hvac_auto` | `0`/`1` — mode automatique |
| `hvac_temp` | °C, clampé aux bornes réelles du véhicule |
| `hvac_fan` | niveau de ventilation, clampé aux bornes réelles |
| `hvac_recirc` | `INNER` `OUTSIDE` `AUTO` (ou `0` `1` `2`) |
| `defrost_front` | `0`/`1` |
| `defrost_rear` | `0`/`1` |

Les clés `hvac_*` et `defrost_*` sont ignorées si le firmware n'expose pas la climatisation.
Consigne et ventilation sont clampées aux bornes **lues sur le véhicule**, qui diffèrent d'un
firmware à l'autre. Ces commandes sont des bascules matérielles qui avancent d'un cran à la fois :
comptez quelques secondes avant que l'état final soit atteint.

```bash
adb shell am broadcast -a com.mg4.control.action.SET --es key drive_mode --es value SPORT
```

#### `NEXT` / `PREV` / `TOGGLE` — cycler sans connaître l'état

À la place d'une consigne, `value` accepte **`NEXT`** (cran suivant), **`PREV`** (cran précédent)
ou **`TOGGLE`** (alias de `NEXT`, plus lisible sur un booléen). La nouvelle valeur est calculée à
partir de l'état lu sur le véhicule, ce qui permet d'assigner « siège chauffant +1 » à un seul
bouton de volant. Le cycle **reboucle** : au maximum, le cran suivant revient au minimum.

```bash
adb shell am broadcast -a com.mg4.control.action.SET --es key seat_heat_left --es value NEXT
adb shell am broadcast -a com.mg4.control.action.SET --es key ac --es value TOGGLE
```

Clés cyclables : `seat_heat_left`, `seat_heat_right`, `steering_heat`, `hvac_power`, `ac`,
`hvac_auto`, `hvac_temp`, `hvac_fan`, `hvac_recirc`, `defrost_front`, `defrost_rear`.

`drive_mode`, `regen` et `profile` en sont **volontairement exclus** : l'énumération des modes de
conduite n'est pas filtrée par firmware (on cyclerait vers un mode absent du véhicule), la
disponibilité de la régénération dépend de l'état courant (aucun niveau en mode Neige, One Pedal
seul quand Éco énergie est actif), et il n'existe pas de notion de « profil courant ».

Si l'état courant est illisible, la commande est **refusée sans rien écrire** plutôt que de partir
d'une valeur supposée — un point de départ deviné ferait descendre la valeur alors que vous
appuyez pour la monter. Le refus est journalisé (`adb logcat -s MG4_API`).

### Lecture de l'état — ContentProvider

`content://com.mg4.control.state/state` (ou `com.mg4.control.offline.state` pour la variante
offline — l'authority suit l'applicationId). Un curseur d'**une** ligne :

`drive_mode`, `regen`, `seat_heat_left`, `seat_heat_right`, `steering_heat`, `speed_kmh`,
`outside_temp_c`, `tsr`, `energy_saving`, `aeb_enabled`, `firmware`, `profiles` (noms séparés
par `|`), `default_profile`.

Une valeur illisible vaut `null`, jamais `0` — un zéro se confondrait avec « siège éteint » ou
« véhicule à l'arrêt ». Tasker sait interroger un ContentProvider, KeyMapper non.

Contrairement aux broadcasts, un provider connaît son appelant : chaque lecture est journalisée
nominativement, et la préférence `external_api_allowlist` (liste de paquets séparés par des
virgules, vide = tous acceptés) est réellement appliquée.

### API Profils — pour les applications de confiance

Un launcher ou une autre **application de confiance** peut lire les profils et en appliquer un (#288),
par un ContentProvider séparé. Il marche **même quand l'API externe est désactivée**, mais seulement
pour les applications que vous avez autorisées : la première demande d'une application inconnue ouvre
par-dessus l'écran une fenêtre *Autoriser* / *Refuser*, à laquelle il faut répondre. La réponse est
retenue avec le certificat de signature de l'application : une autre, installée plus tard sous le même
nom, est bloquée. *Réglages → Réglages avancés → « API Profils »* liste les applications et leur
réponse ; *Retirer* l'oublie, et l'application redemandera.

`content://com.mg4.control.profiles/profiles` (ou `com.mg4.control.offline.profiles` pour la variante
offline) :

| Accès | Réponse |
|---|---|
| `query` | Une ligne par profil, dans l'ordre de l'application : `id`, `name`, `drive_mode`, `active`, `default`, `position` — `null` si l'application n'est pas autorisée |
| `call("status")` | `status` : `allowed`, `denied`, `pending` (fenêtre affichée) ou `changed` (signature différente de celle autorisée) |
| `call("apply", "<id ou nom>")` | `ok` et `profile` (l'id appliqué), ou `ok` = false et `error` : `not_allowed`, `unknown_profile`, `service_not_running` |
| `ContentObserver` | Prévenu quand le profil actif ou la liste des profils change |

Elle ne fait que lire et appliquer des profils : aucune autre commande n'y passe. Chaque demande est
journalisée sous le tag `MG4_API`, avec le nom de l'appelant.

### Sécurité et diagnostic

Le **verrou de vitesse** (*Réglages → « Bloquer les réglages de conduite au-delà d'une certaine
vitesse »*) s'applique aussi à l'API, puisqu'il est posé dans les primitives d'écriture. Attention :
il est lui-même **désactivé par défaut** — s'il ne l'est pas, aucune limite de vitesse ne
s'applique aux commandes externes. Le confort (sièges, volant chauffants) n'est jamais concerné.

Toute commande, acceptée ou refusée, est tracée au tag **`MG4_API`** (visible via le bouton
Diagnostic). Pour tester l'application indépendamment de KeyMapper :

```bash
adb shell am broadcast -a com.mg4.control.action.PROFILE_PICKER
```

Silence complet = APK pas à jour ou service arrêté. `REFUS … API externe désactivée` =
l'interrupteur des Réglages n'a pas été confirmé.

---

## Compilation et installation

Vous pouvez directement télécharger la dernière version de MG4Control via les releases : https://github.com/SliDeeN/MG4Control/releases
Il ne vous faut qu'une clé USB et l'accès aux paramètres AAOS afin d'installer l'APK.


Vous pouvez aussi compiler vous même le projet :

### Prérequis
- Android Studio Hedgehog (2023.1) ou supérieur
- JDK 17+
- Android SDK API 34

### Build debug

```bash
# Avec le JDK d'Android Studio
JAVA_HOME="/path/to/Android Studio/jbr" ./gradlew assembleDebug
```

L'APK se trouve dans :
```
app/build/outputs/apk/debug/app-debug.apk
```

### Installation sur le véhicule

L'application nécessite d'être signée avec la clé système de la ROM. Sur un système de développement :

```bash
adb push app-debug.apk /sdcard/
adb shell pm install -r --system /sdcard/app-debug.apk
```

> Sur une ROM de production, l'APK doit être incluse dans le build système ou installée via un mécanisme OEM spécifique.

---

## Permissions requises

| Permission | Justification |
|-----------|---------------|
| `FOREGROUND_SERVICE` | Service de premier plan pour l'auto-apply |
| `WAKE_LOCK` | Empêche le sleep pendant l'application des réglages |
| `RECEIVE_BOOT_COMPLETED` | Démarrage automatique au boot |
| `CAR_POWERTRAIN` | Contrôle du mode de conduite et de la régénération |
| `CONTROL_CAR_CLIMATE` | Contrôle des sièges et du volant chauffants |
| `CAR_VENDOR_EXTENSION` | Extensions propriétaires SAIC |
| `CAR_ENERGY` | Informations batterie / motorisation |
| `INTERNET` | Vérification des mises à jour (GitHub API) |
| `DOWNLOAD_WITHOUT_NOTIFICATION` | Téléchargement silencieux de l'APK de mise à jour |
| `WRITE_EXTERNAL_STORAGE` | Enregistrement APK dans le dossier Téléchargements |

---

## Licence

| Versions | Licence |
|---|---|
| jusqu'à **2.6.5** incluse | MIT — [`LICENSE.MIT`](LICENSE.MIT) |
| à partir de **2.6.6** | **GNU GPL v3** ou ultérieure — [`COPYING`](COPYING) |

Les versions déjà publiées restent sous MIT : une licence accordée ne se révoque pas. À partir de
la 2.6.6, toute version modifiée que vous redistribuez doit l'être sous GPL, **code source
inclus**.

L'avis MIT est conservé pour le code publié sous ce régime avant le basculement, contributions de
tiers comprises. Détails dans [`LICENCE.md`](LICENCE.md).

Données météo de la luminosité automatique : [Open-Meteo.com](https://open-meteo.com), sous licence
[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

</details>

---

## Credits

Made with ❤ by **SliDeeN** and **Claude IA**

Based on the **DriveHub Dort** app developed by **Merth4n** & **hotboy_ist**

Thanks to **confor1max**, **FrAsErTaG**, **sixty4h**, **hojnikb** and **depippi.p** for testing before every release 🙏

Window control owes a lot to **[winclose](https://github.com/Skittle6938/winclose)** by
**Skittle6938**: the window identifiers and command values, and the idea of closing them
automatically when leaving the car, taken over and then extended to all six firmwares. Thank you 🙏

Thanks also to **sensoyg** for their fork and their tests on the Turkish DBI68 firmware, to **Skittle6938**
([MG4Dash](https://github.com/Skittle6938/MG4Dash)) for locking from the Car keeper screen and the
analysis of battery heating on SWI69, and to **Geekice1** for the automation sounds prototype 🙏

[![GitHub](https://img.shields.io/badge/GitHub-SliDeeN%2FMG4Control-181717?logo=github)](https://github.com/SliDeeN/MG4Control)

<a href="https://star-history.com/#SliDeeN/MG4Control&Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=slideen/mg4control&type=Date&theme=dark" />
    <img alt="Star history" src="https://api.star-history.com/svg?repos=slideen/mg4control&type=Date" width="600" />
  </picture>
</a>
