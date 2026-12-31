<p align="center">
  <img src="branding/mg4control-banner-blue.png" alt="MG4Control">
</p>

<p align="center">
  <b>The app that puts you back in charge of your MG4's settings.</b><br>
  Your settings apply themselves at start-up, your buttons do what you want,<br>
  and the driver display finally shows what matters to you.
</p>

<p align="center">
  <a href="https://github.com/SliDeeN/MG4Control/releases/latest"><img src="https://img.shields.io/badge/Download-1f6feb?style=for-the-badge&logo=android&logoColor=white" alt="Download"></a>
  <a href="https://slideen.github.io/MG4Control/en/"><img src="https://img.shields.io/badge/Try_it_online-2ea043?style=for-the-badge&logo=googlechrome&logoColor=white" alt="Try it online"></a>
  <a href="https://github.com/SliDeeN/MG4Control/discussions"><img src="https://img.shields.io/badge/Discussions-6e40c9?style=for-the-badge&logo=github" alt="Discussions"></a>
  <a href="TECHNICAL.md"><img src="https://img.shields.io/badge/Technical_documentation-57606a?style=for-the-badge&logo=readthedocs&logoColor=white" alt="Technical documentation"></a>
</p>

<p align="center">
  <a href="https://github.com/SliDeeN/MG4Control/releases"><img src="https://img.shields.io/github/downloads/SliDeeN/MG4Control/total?label=Downloads&logo=github" alt="Downloads"></a>
  <a href="https://github.com/SliDeeN/MG4Control/stargazers"><img src="https://img.shields.io/github/stars/SliDeeN/MG4Control?label=Stars&logo=github" alt="Stars"></a>
  <a href="https://github.com/SliDeeN/MG4Control/actions/workflows/security.yml"><img src="https://github.com/SliDeeN/MG4Control/actions/workflows/security.yml/badge.svg" alt="Security"></a>
</p>

<p align="center">
  <a href="README.fr.md">🇫🇷 Français</a> · <b>🇬🇧 English</b>
</p>

![Tour of MG4Control: profiles, shortcuts, automations, floating buttons, dashboard, climate pop-up, charging, statistics, driver display and Car keeper](docs/assets/readme/en/demo.gif)

## In short

- 🚗 **No more settings to redo at every start**: a profile applies them for you.
- 🔘 **Your steering wheel buttons, your way**: one action on a short press, another on a long press.
- 📟 **A useful driver display**: consumption, power, tyres or a graph, changed with the joystick.
- 🤖 **Automations**: “when this happens, and if that is true, then do this”.
- 🐶 **A Car keeper**: pre-conditioning, dog mode, surveillance and camping.
- 🔋 **Clear figures**: charging, tyres, trips and consumption.
- 🌍 **12 languages**, light or dark theme, no account.

> [!WARNING]
> MG4Control is an independent community project, neither affiliated with nor endorsed by MG Motor or
> SAIC Motor. Use it at your own risk: a wrong setting can change how the vehicle behaves.

## Contents

[🚗 Driving](#-driving) · [🛡️ Safety](#️-safety-and-driver-assistance) · [❄️ Climate](#️-climate-and-comfort) ·
[👤 Profiles](#-profiles) · [🔘 Shortcuts](#-shortcuts-and-floating-buttons) · [🤖 Automations](#-my-automations) ·
[📟 Driver display](#-driver-display) · [🐶 Car keeper](#-car-keeper) · [🔋 Charging](#-charging) ·
[🛞 Tyres](#-tyres) · [📊 Statistics](#-statistics) · [✨ And also](#-and-also) ·
[✅ Compatibility](#-is-my-car-compatible) · [❓ Questions](#-frequently-asked-questions) · [❤️ Get involved](#️-get-involved)

---

## 🚗 Driving

**Drive mode and regeneration on a single screen, without digging through menus.**

![Custom mode: power, steering and pedal](docs/assets/readme/en/conduite.png)

- **Five modes**: Eco, Normal, Sport, Snow and Custom.
- **Custom mode in detail**: power, steering and pedal are set separately.
- **Six regeneration levels**, from *Off* to *1 Pedal*, including *Adaptive*.
- **Energy saving** in one tap.
- **Intelligent battery heating**: turned on or off with a button, and turned off by itself after the
  time you choose, as the car never does it.

> 📍 **To get started**: the MG4Control logo, at the top of the menu, opens the dashboard.

---

## 🛡️ Safety and driver assistance

**Choose once and for all the assistance you keep and the alerts you no longer want.**

![The dashboard's Safety tab](docs/assets/readme/en/securite.png)

- **Cruise control and limiter**: manual or automatic limiter, ACC, ICA or TJA depending on the car.
- **Forward collision assist**: alert only or alert and braking, with its sensitivity.
- **Lane departure**: alert, assist or emergency lane keeping, with its sensitivity. The sound and the
  steering wheel vibration are set separately.
- **Traffic signs, overspeed, speed limit change**: each alert has its own switch.
- **ESC and drowsiness warning**, with the latter's sensitivity.
- **Rear collision warning**, on cars that have it.

> [!IMPORTANT]
> Turning ESC off also turns off forward collision assist: the car enforces it. If you wish, driving
> settings can be locked above a speed of your choice (*Settings* › *Advanced settings*).

---

## ❄️ Climate and comfort

**The whole climate control in one window, on top of the current screen, even over Android Auto or
CarPlay.**

![The climate pop-up](docs/assets/readme/en/climatisation.png)

The right joystick acts directly: up and down for temperature, left and right for the fan, the centre
for AUTO. It needs the accessibility service.

> 📍 **To get started**: assign the *HVAC pop-up* action to a steering wheel button or a bubble. The
> same settings are on the dashboard, *Comfort* tab.

<details>
<summary><b>Everything climate and comfort can do</b></summary>

<br>

- **Heated seats and steering wheel**, where the car can control them (SWI133, SWI68, SWI165).
- **Air direction**: face, feet, windscreen and rear screen, which can be combined.
- **AUTO airflow** low, medium or high, and the climate **ECO mode**.
- **What AUTO controls**: keep your own recirculation when AUTO is on.
- **Keep the A/C off**: the car turns it back on whenever the temperature changes; this option turns
  it off again right away.
- **A/C by outside temperature**: two rules, one for hot weather and one for cold.
- **Set temperature offset**: if your car heats less than asked, MG4Control sends a set temperature
  raised or lowered by up to 10 °C and still shows the one you want (*Settings* › *Advanced settings*).
- **Instead of the original panel**: the car's climate button can open this window (SWI133, SWI68,
  SWI165).
- **Automatic high beams**, **screen brightness**, and the **central screen off** in one press.

</details>

---

## 👤 Profiles

**A profile remembers your driving, safety and comfort settings, and applies them all at once.**
One for the city, one for the highway, one for winter, one for each driver… up to ten.

![The Profiles page, with four profiles](docs/assets/readme/en/profils.png)

### It applies itself

| When | Example |
|---|---|
| **At start-up** | The default profile is applied every time you set off |
| **Your phone is connected** | Each driver gets their own settings back |
| **It is cold or hot** | The *Winter* profile takes over below 3 °C |
| **The battery is getting low** | An economical profile below 20 %, even while driving |
| **On demand** | A steering wheel button, an on-screen bubble or an automation |

### The picker, at your thumb

One press on a steering wheel button opens your profiles on top of any app. The right joystick picks
and confirms (with the accessibility service); brightness, Car keeper and power-off are in the same
place.

![The profile picker, on top of the current screen](docs/assets/readme/en/selecteur-profils.png)

> 📍 **To get started**: *Profiles* › *New profile*. For the steering wheel button: *Shortcuts* ›
> *Hardware buttons* › *Profile picker*.

<details>
<summary><b>Everything profiles can do</b></summary>

<br>

![Editing a profile](docs/assets/readme/en/profil-edition.png)

- **Three independent parts**: Driving, Safety and Comfort each have their own switch. A profile can
  set safety only and leave the rest alone.
- **Leave a setting alone**: regeneration, heating, automatic high beams or climate can stay
  “unchanged”.
- **Climate too**: temperature, fan, A/C, recirculation, defrost, ECO.
- **Floating buttons and driver display of their own** for each profile.
- **Which one wins?** Your manual choice first, then temperature, then the phone, then the default
  profile.
- **The star in the picker**: one tap makes a profile the default one, without applying it.
- **Duplicate, rename, delete** in the ⋮ menu; a long press moves a card.
- **Saved in the car**: if you uninstall the app, it offers to restore them when you reinstall it.

</details>

---

## 🔘 Shortcuts and floating buttons

**Make your buttons do what you want: a short press, a long press, a double press.**

![The steering wheel buttons and their actions](docs/assets/readme/en/raccourcis.png)

About fifty actions to choose from: change profile, mode or regeneration, open the climate pop-up or an
app, close the windows, launch Android Auto, skip to the next track…

### Quick settings

Up to eight settings of your choice, in a window that opens with a button.

![The Quick settings pop-up](docs/assets/readme/en/reglages-rapides.png)

### Floating buttons

Bubbles on top of every app, as many as you like for each profile. A bubble runs an action, or shows a
piece of information: temperature, range, consumption, a tyre's pressure…

Add a second item to a bubble and it becomes a **floating bar**: shortcuts and information side by side,
for instance Android Auto, the climate, the outside temperature and the volume.

Move them with a long press: their position is remembered for each app. And with *Show in*, choose the
apps in which each item appears, for instance a bar for Android Auto only.

![The floating buttons page](docs/assets/readme/en/boutons-flottants.png)

### A more discreet volume

Put *Volume +* and *Volume −* on the right joystick's Up and Down: a small pill takes the place of the
car's large volume bar. During a navigation prompt, the voice is adjusted, not the music.

![The volume pill at the top of the screen](docs/assets/readme/en/volume.gif)

Choose *MG4Control* under *Settings* › *Interface* › *Volume display*. The right joystick needs the
accessibility service; the original volume controls keep the car's bar.

> 📍 **To get started**: *Shortcuts* › *Hardware buttons*, then set **Enable** to *Yes*. Double presses
> and the car's other buttons need the accessibility service: the banner on the page takes you there.

<details>
<summary><b>Everything shortcuts can do</b></summary>

<br>

- **Any button in the car**, on the steering wheel or below the screen, except the left joystick,
  reserved for driver assistance.
- **Per profile**: the same button can do something else depending on the profile.
- **Cycles** through profiles, drive modes, regeneration levels and audio sources, in the order you
  choose.
- **Android Auto / CarPlay**: the shortcut opens whichever the plugged-in phone uses, and restarts its
  detection if needed.
- **Custom shortcuts**: open an app or one of its functions, a link, call a webhook.
- **Bubbles and bars to your taste**: title, icon (190 symbols or the app's own), size, in the top bar,
  hidden in reverse. A **common style** sets the colour, background and opacity of all of them at once;
  each one can have its own.
- **Track mode** of the XPower, where the car has it.
- **Emergency shortcut**: hold the right joystick's centre click for 5 s and MG4Control opens.

</details>

---

## 🤖 My automations

**“When” something happens, “and if” a condition is true, “then” the car takes care of it.**

![Automations](docs/assets/readme/en/automatisations.png)

A few ideas:

| When | And if | Then |
|---|---|---|
| It is 22:30 | The car is charging | Limit charging to 8 A |
| A tyre drops below 2.2 bar | | Show the pressures |
| The hazard lights come on | | Lower the volume |
| The car switches to READY | You are at home, on a Monday | Start navigation to work |

Everything is picked from lists, without writing a line, and **Test** tries the automation before you
save it.

![Editing an automation](docs/assets/readme/en/automatisation-edition.png)

> 📍 **To get started**: *Automation* › *My automations* › *New*. Ready-made templates give you a
> starting point.

> [!NOTE]
> Still experimental: not every combination has been tried in a car. Your feedback is welcome.

<details>
<summary><b>Everything automations can do</b></summary>

<br>

- **Triggers**: car sensors, time, sunrise and sunset, READY, doors, charging, turn signal, phone,
  Android Auto or CarPlay with a given phone, profile change…
- **Conditions**: some sixty values, days, a season, a place, a variable, and *All*, *At least one* or
  *None* groups.
- **Actions**: car settings, climate, windows, volume, sounds, apps, navigation, charging, Yes / No
  question, wait, If / Else, repeat…
- **A question on screen**: one action if you answer Yes, another for No, another with no answer.
- **Share** an automation, export, import, copy and paste.
- **History** of the latest runs, with the result of each action.
- **Live ABRP**: battery, speed and charging sent to A Better Route Planner, if you ask for it (Online
  version).
- **Ready-to-use automations** in the other tabs: profile by temperature or battery, A/C, screen
  brightness, windows and volume when leaving the car, sounds.

</details>

---

## 📟 Driver display

**Your own modules behind the wheel, in place of the original Navigation and Music pages.**

![Four modules: consumption, power, graph and tyres](docs/assets/readme/en/ecran-conducteur-modules.png)

| Module | What it shows |
|---|---|
| **Consumption** | Instant consumption, in Wh/km or kWh/100 km |
| **Power** | The kW used or recovered, with a scale that adapts to your car |
| **Graph** | The last 20, 50 or 100 km: consumption, regeneration, speed, altitude, battery… |
| **Tyres** | Each tyre's pressure and temperature, with the car's alerts |
| **No gauge** | Up to ten pieces of information of your choice |

### Up to ten pieces of information

Prefer figures to a gauge? Take it out and fill the screen with what matters to you: range, live
power and consumption, temperature, trip cost… The fewer you choose, the larger they get.

![Four modules without a gauge, from ten pieces of information to two](docs/assets/readme/en/ecran-conducteur-infos.png)

### Change modules with the joystick

Switch the right joystick to the driver display, as you would for the original pages: **Down** goes to
the next module, **Up** to the previous one. All it takes is at least two modules on the tab.

![The instrument cluster tabs and the module list](docs/assets/readme/en/ecran-conducteur-reglages.png)

### Build them yourself

Tap an area of the preview to set it up, press and hold to move it.

![Customising a module, with its preview](docs/assets/readme/en/ecran-conducteur-editeur.png)

> 📍 **To get started**: *Settings* › *Interface* › *Driver display*, then set **Module on the
> instrument cluster** to *Yes*. Available on **SWI133, SWI68 and SWI165** (joystick seen on SWI133):
> on SWI69, SWI131 and SWI132, the cluster draws everything itself.

<details>
<summary><b>Everything the driver display can do</b></summary>

<br>

- **As many modules as you like**, shared by all profiles; each profile chooses those of its tabs.
- **Up to four pieces of information around the gauge**: live power and consumption, profile, drive mode,
  average, recovered energy, distance, battery, range, temperature, time, altitude, odometer…
- **Dynamic or Discreet style**: a gauge and a counting number, or a thin bar with no scrolling
  number.
- **Colours, icons, sizes and units of your choice**, kilometres or miles, kW or horsepower.
- **Consumption in colour**: green, orange or red depending on your consumption, with thresholds set
  automatically from your trips or by hand; for the information and for the consumption gauge. Below
  5 km/h, live consumption shows the kW instead, in white.
- **Trip counters** since departure, since switch-on or since the last charge, with the **average
  speed** and the **trip cost**, from the average price of your charges.
- **The joystick's centre click**: reset the counters, or change the graph's distance.
- **The tab's page** (Navigation or Music) can stay among your modules: the car's own, or MG4Link's
  while it runs.
- **With MG4Link** (2.3.1-beta16 or later): during an Android Auto session, it leaves the driver display
  to your modules, and its page comes last when you change modules with the joystick.
- **While charging**, a module shows the time left, the power and the energy received.
- **While Car keeper runs**, it shows the countdown, the time left and the set temperature.
- **Without touching the joystick**: “Next module” and “Previous module” also exist for floating
  buttons and automations.

</details>

---

## 🐶 Car keeper

**The car stays on and locked while you are away, in the mode you choose.**

| | |
|:---:|:---:|
| ![Pre-conditioning](docs/assets/readme/en/garde-preclim.jpg) **Pre-conditioning** | ![Dog mode](docs/assets/readme/en/garde-chien.jpg) **Dog mode** |
| ![Surveillance](docs/assets/readme/en/garde-surveillance.jpg) **Surveillance** | ![Camping](docs/assets/readme/en/garde-camping.jpg) **Camping** |

- **Pre-conditioning**: a cabin at the right temperature, right away or at a set time.
- **Dog mode**: the climate runs for two hours, and the screen reassures passers-by.
- **Surveillance**: the screen warns that the car is filming, with a compatible camera app. The climate
  is off, or on if you choose so.
- **Camping**: heating or air conditioning to sleep, with no time limit.

![The Car keeper start window](docs/assets/readme/en/garde-voiture.png)

> 📍 **To get started**: assign the *Car keeper* action to a button, or tap its tile in the profile
> picker. The car must be in P.

> [!CAUTION]
> Never leave an animal without regularly checking that the climate is still running. The car uses its
> battery the whole time, and may stop by itself if it gets too low.

<details>
<summary><b>Everything Car keeper can do</b></summary>

<br>

- **Scheduling**: up to five climate cycles, with a pause in between.
- **Settings for each mode**: locking delay, screen, climate, video… under *Advanced*.
- **Minimum battery**: the program stops before draining it too far.
- **Easy return**: unlocking the car stops everything and restores your climate settings.
- **Your own images**, one per mode, from a USB drive, Downloads or Android.
- **Cameras**: [MG4-360-Camera-App](https://github.com/jamakr4/MG4-360-Camera-App) or
  [MG4_Dashcam](https://github.com/Tommasov/MG4_Dashcam) are started and stopped for you.
- **Deterrent alert**, in Surveillance: on an impact, or when someone comes within 2 m, the screen turns
  red. It needs a camera app that reports events, such as Rivela 360.
- **Consumption** shown while it runs, and a summary at the end.
- **On the driver display**: the countdown, the time left and the set temperature.

![The deterrent alert](docs/assets/readme/en/garde-alerte.jpg)

</details>

---

## 🔋 Charging

**As soon as you plug in, everything is on screen: power, energy, cost and end time.**

![The charging pop-up](docs/assets/readme/en/recharge.png)

- **The limit** is set by dragging the slider, from 40 to 100 %.
- **The AC charging current**: 6 A, 8 A, 16 A or the maximum.
- **Scheduled charging**: start and end times, and whether to keep charging after the end. The car keeps
  the schedule and applies it by itself.
- **Start, stop, lock the charge port**, from the screen.
- **The cost** follows your AC or DC rate, and can be corrected for one charge.
- **V2L**: with an adapter plugged in, start or stop powering your devices, choose the battery level to
  stop at, and see the energy supplied and the range you will keep.

> 📍 **To get started**: *Settings* › *Interface* › *Charging pop-up*. A shortcut also opens it on
> demand. On SWI69, SWI131 and SWI132, the limit can only be set if the battery allows it.

---

## 🛞 Tyres

**The pressure, temperature and status of all four tyres, with the car's alerts.**

![The Tyre pressure pop-up, with an alert](docs/assets/readme/en/pneus.png)

> 📍 **To get started**: assign the *Tyre pressure pop-up* action to a button or a bubble. In bar, PSI
> or kPa.

---

## 📊 Statistics

**Your trips and charges: distance, consumption, recovered energy and cost.**

![The statistics summary](docs/assets/readme/en/statistiques.png)

Each trip unfolds with its energy details and its consumption graph, to which speed and elevation can
be added.

![A trip in detail](docs/assets/readme/en/statistiques-trajet.png)

> 📍 **To get started**: *Statistics*, then set **Record statistics** to *Yes*. Off by default, they
> stay in the car: nothing is sent anywhere.

<details>
<summary><b>Everything statistics can do</b></summary>

<br>

- **Per profile**: filter each driver's trips.
- **Overnight charges**: worked out when the car wakes up, even with the screen off.
- **Your battery**: 51, 64 or 77 kWh, and its state of health.
- **Your prices**: for AC and DC charging, in your currency.
- **CSV export** for a spreadsheet, to Downloads, a USB drive or a folder.
- **Kept** from 30 days to 1 year.

</details>

---

## ✨ And also

| | |
|---|---|
| 🪟 **Windows** | Closed by themselves when you leave the car, or opened slightly by pulse |
| 🔉 **When leaving** | The volume goes down, or the music pauses |
| ☀️ **Automatic brightness** | By the headlights, or by daylight estimated from the weather |
| 🎵 **Sounds** | Your own sounds at start-up, on READY, when a door opens… |
| 📱 **Android Auto / CarPlay** | A phone plugged in before start-up is detected again |
| 🖥️ **Full screen** | The car's bars hidden in the apps you choose |
| 💾 **Backup** | All your settings in one file, to import later |
| 🔧 **Garage mode** | Everything put to sleep with one switch, to leave the car at the workshop |
| ⏻ **Power off** | The car off, the screen on |
| 🎨 **To your taste** | Light or dark theme, text size, menu on the left or right, km or miles |
| 🌍 **12 languages** | French, English, German, Spanish, Italian, Portuguese, Turkish, Polish, Norwegian, Czech, Russian, Ukrainian |
| 🔌 **External API** | For KeyMapper, Tasker and others ([documentation](TECHNICAL.md#external-api-keymapper-tasker)) |

Want to try it first? The [online demo](https://slideen.github.io/MG4Control/en/) reproduces the app in
your browser.

---

## ✅ Is my car compatible?

MG4Control runs on **MG4 Electric** cars with the SAIC MT2712 head unit. Your firmware is shown in
*Settings* › *Info*: it decides which features are available.

### Firmware support

One APK adapts itself to the car's firmware: the whole app runs on every firmware below, all of them
tested on the car. The next table shows which features each firmware exposes.

| Firmware | Status | Notes |
| --- | --- | --- |
| SWI133 | Supported | |
| SWI132 | Supported | |
| SWI68 | Supported | |
| SWI69 | Supported | |
| SWI131 | Supported | |
| SWI165 | Supported | |
| SWI173 | Supported | Asian market, handled as SWI131. Driver display only on cars with the required SAIC app. |
| DBI68 | Supported | Distributor firmware, handled as SWI68. |
| DBI133 | Supported | Distributor firmware, handled as SWI133. |

### Features by firmware

| Feature | SWI133 | SWI132 | SWI68 | SWI69 | SWI131 | SWI165 |
|---|:---:|:---:|:---:|:---:|:---:|:---:|
| Drive mode, regeneration, Custom mode | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| Cruise control, collision assist, lane departure, traffic signs | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| Lane departure sound and vibration | ✅ ³ | ✅ | ✅ | ✅ | ✅ | ✅ |
| Separate overspeed and speed limit change alerts | ✅ | ✅ | ➖ | ➖ | ➖ | ➖ |
| Rear collision warning | ✅ ² | ✅ ² | ✅ ² | ✅ ² | ✅ ² | ✅ ² |
| Climate | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| Heated seats and steering wheel | ✅ | ➖ | ✅ | ➖ | ➖ | ✅ |
| Profiles, shortcuts, floating buttons, automations | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| Driver display | ✅ | ➖ | ✅ | ➖ | ➖ | ✅ |
| Car keeper | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| Charging pop-up | ✅ | ✅ ¹ | ✅ | ✅ ¹ | ✅ ¹ | ✅ |
| Scheduled charging, V2L | ✅ ² | ✅ ² | ✅ ² | ✅ ² | ✅ ² | ✅ ² |
| Tyres, statistics, windows | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| Volume when leaving | on door opening | on door opening | on leaving READY | on leaving READY | on leaving READY | on leaving READY |

¹ The charge limit can only be set if the battery allows it.<br>
² If the car has it; V2L also needs an adapter.<br>
³ In Alert mode only, as in the car.

**SWI173** (Asian market) is handled as SWI131, with the driver display on cars that have the required
SAIC app. **DBI68** and **DBI133** (distributors) are handled as SWI68 and SWI133. An unknown firmware
can use one of the six modes, at your own risk. Some recent features have not been tried on every
firmware yet: tell us what works for you.

**Online or Offline?** Each version comes in two variants: **Online**, for most uses, and **Offline**,
with no network access at all. Install only one.

---

## ❓ Frequently asked questions

<details>
<summary><b>Is there any risk?</b></summary>

<br>

MG4Control uses the car's own commands, but it is not an official app and you use it at your own risk.
Some settings affect safety: take the time to understand what you are changing. Preferably, change
settings while stopped.

</details>

<details>
<summary><b>What is the accessibility service for?</b></summary>

<br>

To receive the steering wheel keys before the car's launcher: double presses, other buttons and the
joystick in windows. Without it, short and long presses on the ★ buttons still work. You turn it on
yourself in the Android settings.

</details>

<details>
<summary><b>A steering wheel button does nothing</b></summary>

<br>

Check that *Shortcuts* › *Hardware buttons* › **Enable** is set to *Yes*. If the car's launcher already
uses that button, it keeps priority: turn on advanced capture with the banner on the page. Also check
that Garage mode is off.

</details>

<details>
<summary><b>Nothing applies by itself any more</b></summary>

<br>

Garage mode may be on: the notification then reads “Garage mode — asleep”. Turn it off in *Settings* ›
*Advanced settings*. If all else fails, hold the right joystick's centre click for 5 s: MG4Control opens
(with the accessibility service).

</details>

<details>
<summary><b>I have to leave my car at the workshop</b></summary>

<br>

Turn on **Garage mode**: profiles, shortcuts, automations and bubbles are put to sleep. Nothing is
erased, everything comes back when you turn it off.

</details>

<details>
<summary><b>Is my data sent anywhere?</b></summary>

<br>

No, unless you ask for it: the update check (GitHub), the weather for automatic brightness (position
rounded to about 10 km), sending to ABRP and your webhooks. Statistics and profiles stay in the car. The
Offline variant has no network access.

</details>

<details>
<summary><b>How do I send a diagnostic?</b></summary>

<br>

Tap the menu logo five times: the *Diagnostic* button appears in *Settings* › *Info*. Reproduce the
problem, then *Save…* to Downloads or a USB drive, and attach the file to your
[report](https://github.com/SliDeeN/MG4Control/issues/new/choose).

</details>

<details>
<summary><b>How do I get versions early?</b></summary>

<br>

Turn on the **beta update channel** in *Settings* › *Advanced settings*. These versions are less proven:
your feedback helps fix them.

</details>

---

## ❤️ Get involved

- 🐛 [Report a bug or suggest an idea](https://github.com/SliDeeN/MG4Control/issues/new/choose)
- 💬 [Talk with other users](https://github.com/SliDeeN/MG4Control/discussions)
- ⭐ Give the project a star
- 📚 [Technical documentation](TECHNICAL.md): how it works in detail, API, building

You enjoy MG4Control and want to support its development?

[![PayPal](https://img.shields.io/badge/Donate-PayPal-blue?logo=paypal)](https://www.paypal.com/paypalme/pfauquembergue)
[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-ffdd00?logo=buy-me-a-coffee&logoColor=black)](https://buymeacoffee.com/slideen)

### Credits

Made with ❤ by **SliDeeN** and **Claude IA**, based on the **DriveHub Dort** app by **Merth4n** and
**hotboy_ist**.

- **confor1max**, **FrAsErTaG**, **sixty4h**, **hojnikb** and **depippi.p**, for testing before every
  release 🙏
- **Skittle6938**, for [winclose](https://github.com/Skittle6938/winclose) (window control), and for
  [MG4Dash](https://github.com/Skittle6938/MG4Dash) (locking from Car keeper, analysis of battery
  heating on SWI69)
- **sensoyg**, for their fork and their tests on the Turkish DBI68 firmware
- **Geekice1**, for the automation sounds prototype

### Licence

**GNU GPL v3** or later from 2.6.6; MIT up to and including 2.6.5. Details in
[`LICENCE.md`](LICENCE.md). Automatic brightness weather data: [Open-Meteo.com](https://open-meteo.com),
under the [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) licence.

MG and MG4 are trademarks of their respective owners, mentioned only to indicate compatibility.

<a href="https://star-history.com/#SliDeeN/MG4Control&Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=slideen/mg4control&type=Date&theme=dark" />
    <img alt="Star history" src="https://api.star-history.com/svg?repos=slideen/mg4control&type=Date" width="600" />
  </picture>
</a>
