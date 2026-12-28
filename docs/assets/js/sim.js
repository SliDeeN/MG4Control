/* ==========================================================================
   MG4Control : simulateur interactif
   ---------------------------------------------------------------------------
   Reproduit l'interface de l'application (écran 1920 × 720) et son
   comportement, d'après le code source (app/src/main/java/com/mg4/control).
   Toutes les maquettes de la page partagent UN véhicule virtuel : ce que vous
   réglez dans l'une se retrouve dans les autres.
   Les libellés viennent directement des strings.xml de l'app (strings.js).
   ========================================================================== */
(function () {
  'use strict';

  const STR = window.MG4_STRINGS || {};
  const FIRMWARES = ['SWI133', 'SWI132', 'SWI68', 'SWI69', 'SWI131', 'SWI165', 'SWI173', 'UNKNOWN'];
  const LS_KEY = 'mg4sim.fw.v1';

  // ── Outils ────────────────────────────────────────────────────────────────
  const esc = (s) => String(s == null ? '' : s).replace(/[&<>"']/g, (c) =>
    ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const clamp = (v, a, b) => Math.max(a, Math.min(b, v));
  const uid = () => Math.random().toString(36).slice(2, 10);
  const siteLang = () => document.documentElement.getAttribute('data-lang') || 'fr';
  const L = (fr, en) => (siteLang() === 'en' ? en : fr);
  const appLang = () => state.appLang || siteLang();

  function fmt(s, args) {
    let i = 0;
    return s.replace(/%(\d+)\$(0\d+)?([sd])|%([sd])/g, (m, pos, pad) => {
      const idx = pos ? parseInt(pos, 10) - 1 : i++;
      const v = args[idx] != null ? String(args[idx]) : '';
      return pad ? v.padStart(parseInt(pad, 10), '0') : v;
    }).replace(/%%/g, '%');
  }
  /** Chaîne de l'app, dans la langue de l'app simulée (repli sur le français, comme Android). */
  function S(key, ...args) {
    const t = (STR[appLang()] || {})[key] ?? (STR.fr || {})[key] ?? key;
    return args.length ? fmt(t, args) : t.replace(/%%/g, '%');
  }
  /** Pluriel de l'app (<plurals>, clés « nom#one », « nom#few »…), choisi comme Android le fait. */
  function P(key, n, ...args) {
    const l = appLang(), d = STR[l] || {}, f = STR.fr || {}, m10 = n % 10, m100 = n % 100;
    const q = n === 1 || (l === 'fr' && n === 0) ? 'one' : l === 'pl' ? (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14) ? 'few' : 'many') : l === 'cs' && n >= 2 && n <= 4 ? 'few'
      : l === 'ru' || l === 'uk' ? (m10 === 1 && m100 !== 11 ? 'one' : m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14) ? 'few' : 'many') : 'other';
    const t = d[key + '#' + q] ?? d[key + '#other'] ?? f[key + '#' + q] ?? f[key + '#other'] ?? key;
    return fmt(t, [n, ...args]);
  }

  // ── Modèle ────────────────────────────────────────────────────────────────
  const APP_VERSION = document.querySelector('.eyebrow .pill')?.textContent.trim().replace(/^v/, '') || '2.7.1';
  const SIM_ASSETS = new URL('../img/', document.currentScript?.src || document.baseURI);
  const DRIVE = ['ECO', 'NORMAL', 'SPORT', 'SNOW', 'CUSTOM'];
  const DRIVE_LABEL = { ECO: 'Eco', NORMAL: 'Normal', SPORT: 'Sport', SNOW: 'Snow', CUSTOM: 'Custom' };
  const REGEN_LABEL = { LOW: 'Low', MEDIUM: 'Medium', HIGH: 'High', ADAPTIVE: 'Adaptive', OFF: 'Off', ONE_PEDAL: 'One Pedal' };
  const REGEN_CYCLE = ['LOW', 'MEDIUM', 'HIGH', 'ADAPTIVE'];
  const ELK = { OFF: 1, ALERT: 2, ASSIST: 3, EMERGENCY: 5 };
  const LOOP = { INNER: 0, OUTSIDE: 1, AUTO: 2 };
  const KEY_NAMES = {
    17: ['Étoile gauche', 'Left star'], 286: ['Étoile droite', 'Right star'], 18: ['Étoile droite', 'Right star'],
    297: ['Joystick haut', 'Joystick up'], 298: ['Joystick bas', 'Joystick down'],
    299: ['Joystick gauche', 'Joystick left'], 300: ['Joystick droite', 'Joystick right'], 301: ['Joystick centre', 'Joystick centre']
  };
  const APPS = ['ABRP', 'Bluetooth', 'Chargemap', 'Deezer', 'Files', 'Google Maps', 'MG Launcher', 'Radio', 'Settings', 'Spotify', 'TomTom GO', 'Waze', 'YouTube', 'YouTube Music'];
  const IMMERSIVE_MODES = { NORMAL: 'immersive_mode_normal', STATUS: 'immersive_mode_status', NAVIGATION: 'immersive_mode_nav', FULL: 'immersive_mode_full' };
  const IMMERSIVE_PACKAGES = {
    'Google Maps': 'com.google.android.apps.maps', Spotify: 'com.spotify.music', Waze: 'com.waze',
    YouTube: 'com.google.android.youtube', 'YouTube Music': 'com.google.android.apps.youtube.music'
  };

  const SCREEN_WIDTH = 1920;
  const SCREEN_HEIGHT = 720;

  /** Plafond de ProfileManager.MAX_PROFILES : dix depuis la 2.6.9. */
  const MAX_PROFILES = 10;
  /** Réglages de l'écran conducteur gardés par profil (lus dès l'état initial). */
  const CL_DEFAULTS = { cluster: false, clusterNav: 'consumption', clusterMedia: 'none', clusterStyle: 'dynamic',
    clusterPill: 'profile', clusterUnit: 'wh', clusterAvg: null, clusterDist: 'auto', clusterPowerMax: 'auto',
    clusterLayout: null, clusterRefresh: 1000, clusterAnim: 800, navMods: ['mc', 'mg'], mediaMods: ['mt'] };
  /** Copie neuve : les listes de modules d'un profil ne sont jamais partagées avec un autre. */
  const clDefaults = () => JSON.parse(JSON.stringify(CL_DEFAULTS));
  const COLOR_PALETTE = ['#A6C8FF', '#38BDF8', '#22C55E', '#FACC15', '#F97316', '#F43F5E', '#E879F9', '#A78BFA', '#F1F5FC'];
  const parseColor = (value) => {
    const hex = /^#?([0-9a-f]{6})$/i.exec(value.trim());
    return hex ? '#' + hex[1].toUpperCase() : null;
  };
  const ST_PAGE_SIZE = 50;
  function mkProfile(o) {
    return Object.assign({
      id: uid(), name: '', driveMode: 'NORMAL', regen: 'MEDIUM', energy: false, tsr: true,
      adas: 0, overspeed: true, speedTone: true, sound: true,
      aebOn: true, aebMode: 2, aebSen: 2,
      elkOn: true, elkMode: ELK.EMERGENCY, elkSen: 2, elkSound: true, elkVib: true,
      esc: true, dms: true, dmsSen: 2,
      steeringApply: true, steeringOn: false, seatApply: true, seatL: 0, seatR: 0,
      bt: null,
      // Interrupteur général de chaque catégorie : coupée, le profil n'y écrit rien.
      cat: { drive: true, safety: true, comfort: true },
      // Régénération « inchangée » (issue #140) : false = ni le niveau ni One Pedal ne sont écrits.
      regenOn: true,
      // Réglages du mode Personnalisé (null = non configuré) et bloc climatisation
      customPower: null, customSteer: null, customPedal: null,
      // Chauffages vus dans l'éditeur sur une voiture A9 : sans cette marque, le profil n'y touche pas.
      heatChosen: false,
      hvac: { enabled: false, power: true, ac: true, auto: false, temp: 21, fan: 4, loop: null, air: null, eco: null, autoVol: null }
    }, o);
  }
  /** Délai avant fermeture des pop-ups, en secondes (Réglages › Interface) : 1 à 60, 10 par défaut. */
  function popupDelay() { const v = +state.settings.popupDelay; return v >= 1 && v <= 60 ? Math.round(v) : 10; }
  /** Catégorie d'un profil prise en compte ? Absente (profil d'avant la fonction) = oui. */
  function catOn(p, k) { return !(p.cat && p.cat[k] === false); }
  const WINDOWS = ['FL', 'FR', 'RL', 'RR'];
  const WIN_KEY = { FL: 'win_front_left', FR: 'win_front_right', RL: 'win_rear_left', RR: 'win_rear_right' };
  const AIR = { FACE: 1, FEET: 2, WS: 4, REAR: 8 };

  /** Historique d'exemple de l'écran Statistiques (valeurs plausibles, pas des mesures). */
  /** Les trois batteries de la MG4 : capacité nominale → capacité utile, en kWh. */
  const BATTERIES = { 51: 50.8, 64: 61.7, 77: 74.4 };
  /** Capacité retenue : capacité utile × état de santé (StatsSettings.effectiveCapacityKwh). */
  const capacityKwh = (nominal, soh) => BATTERIES[nominal] * (soh == null ? 100 : soh) / 100;
  const chargeKwh = (c, cap) => Math.round((c.soc[1] - c.soc[0]) * cap / 10) / 10;
  function sampleStats() {
    const day = 86400000, now = Date.now();
    const at = (d, h, m) => { const t = new Date(now - d * day); t.setHours(h, m, 0, 0); return t.getTime(); };
    const trip = (d, h, m, min, km, kwh, speed, extra) => Object.assign({
      start: at(d, h, m), end: at(d, h, m) + min * 60000, km, kwh, speed,
      motor: +(kwh * 0.86).toFixed(1), climate: +(kwh * 0.09).toFixed(1), acc: +(kwh * 0.05).toFixed(1), regen: +(kwh * 0.14).toFixed(1),
      soc: [0, 0], temp: 14
    }, extra || {});
    const trips = [
      trip(0, 8, 12, 27, 23.4, 3.9, 52, { soc: [81, 76], temp: 11 }),
      trip(1, 18, 3, 31, 24.1, 4.3, 47, { soc: [58, 52], temp: 16 }),
      trip(1, 7, 55, 29, 23.8, 4.0, 49, { soc: [64, 58], temp: 9 }),
      trip(3, 14, 20, 138, 186.2, 34.7, 81, { soc: [96, 41], temp: 18 }),
      trip(5, 11, 40, 6, 1.9, 0.5, 19, { soc: [70, 69], temp: 12, short: true }),
      trip(6, 17, 48, 33, 25.0, 4.4, 45, { soc: [77, 70], temp: 13 }),
      trip(9, 9, 5, 42, 31.6, 5.6, 45, { soc: [88, 79], temp: 7 })
    ];
    const charges = [
      { start: at(1, 22, 30), end: at(0, 5, 10), type: 'AC', kwh: 23.6, soc: [52, 90], temp: 8, reconstructed: true, timesKnown: false },
      // Charge rapide vue par l'application : énergie MESURÉE, plus que l'écart de % × capacité (issue #156).
      { start: at(3, 16, 55), end: at(3, 17, 31), type: 'DC', kwh: 36.1, soc: [41, 94], temp: 18, powerMeasured: 60.2, source: 'MEASURED' },
      // Charges de nuit : la fin tombe le lendemain, donc un jour de moins dans le passé (d - 1).
      { start: at(4, 21, 5), end: at(3, 3, 40), type: 'AC', kwh: 18.0, soc: [67, 96], temp: 10, reconstructed: true, timesKnown: true, powerComputed: 2.7 },
      { start: at(8, 20, 40), end: at(7, 2, 20), type: 'AC', kwh: 16.1, soc: [62, 88], temp: 6, powerMeasured: 2.9, fixedPrice: 0.152 }
    ];
    charges.forEach((c) => { if (!c.source) c.kwh = chargeKwh(c, BATTERIES[64]); });
    return { trips, charges };
  }

  function initialState() {
    const daily = mkProfile({ name: L('Quotidien', 'Daily'), driveMode: 'NORMAL', regen: 'ADAPTIVE', adas: 0 });
    const road = mkProfile({ name: L('Autoroute', 'Motorway'), driveMode: 'ECO', regen: 'LOW', adas: 3, bt: 'A4:C1:38:5E:22:10' });
    const winter = mkProfile({ name: L('Hiver', 'Winter'), driveMode: 'NORMAL', regen: 'MEDIUM', steeringOn: true, seatL: 3, seatR: 2, bt: '5C:F9:38:07:AB:41',
      hvac: { enabled: true, power: true, ac: false, auto: true, temp: 22, fan: 4, loop: 1, air: AIR.FEET | AIR.WS | AIR.REAR } });
    let fw = 'SWI133';
    try { const saved = localStorage.getItem(LS_KEY); if (saved && FIRMWARES.includes(saved)) fw = saved; } catch (e) { /* stockage indisponible */ }
    const sample = sampleStats();
    const st = {
      fw, forced: null, fwDismissed: false, appLang: null, appTasks: ['MG4Control'],
      activeProfileId: daily.id,
      car: {
        on: true, ready: true, ruleReadyAt: Date.now() - 754000, speed: 0, inPark: true, maxSpeed: 0, outside: 12,
        custom: { power: 1, steer: 1, pedal: 1 },
        windows: { FL: 0, FR: 0, RL: 0, RR: 0 },
        driveMode: 'NORMAL', regen: 'ADAPTIVE', energy: false,
        adas: 0, tsr: true, overspeed: true, speedTone: true, savedAlerts: [true, true], sound: true,
        aebOn: true, aebMode: 2, aebSen: 2,
        elkMode: ELK.EMERGENCY, elkLast: ELK.EMERGENCY, elkSen: 2, elkSound: true, elkVib: true,
        esc: true, dms: true, dmsSen: 2,
        steering: false, seatL: 0, seatR: 0,
        // Chauffages déclarés par la voiture (HeatEquipment), un choix par famille de firmware : none, seats
        // (3 niveaux, sans volant), onoff (A9 : sièges allumés ou éteints, et volant), full.
        heatEq: { a9: 'none', old: 'full' },
        clim: { power: true, ac: true, auto: true, temp: 21, fan: 3, loop: LOOP.AUTO, defF: false, defR: false, eco: false, autoVol: 1, tMin: 15, tMax: 31, fMin: 1, fMax: 10,
                air: { face: true, feet: false, ws: false } },
        brightness: 70, volume: 14, volMax: 30, prevVolume: null, navVol: 12, navPrompt: false,
        soc: 64, lights: false, batHeat: false, highBeam: true,
        // Portes verrouillées (Garde-voiture), unité de distance de la voiture, projection à l'écran.
        locked: false, distUnit: 'km', projection: null, rhd: false, mg4Dash: 'absent', mg4Link: 'absent',
        doors: { L: false, R: false }, hvacStartupClosed: false,
        media: { playing: false, track: 3, source: 'RADIO' },
        // Recharge simulée (véhicule virtuel) et limite de charge réglée sur la voiture.
        charge: null, chargeLimit: 80,
        // Pneus [pression kPa, température °C, code d'état] (relevé SWI133 : 252 kPa = 2,5 bar) ;
        // clignotant ; verrou de la prise (1 verrouillée, 2 déverrouillée) ; courant AC (1 = 6 A … 4 = Max).
        tyres: { FL: [252, 16, 0], FR: [250, 16, 0], RL: [248, 15, 0], RR: [256, 15, 0] }, turn: 'OFF', portLock: 1, acCurrent: 4, graphHistoryKm: 100,
        // Compteur kilométrique (issue #268, 0x21401566) : valeur d'exemple.
        odo: 11356
      },
      profiles: [daily, road, winter],
      defaultId: daily.id,
      lastManual: null,
      settings: { ...CL_DEFAULTS, defaultScreen: 'dashboard', theme: 'auto', api: false, autoUpdate: true, beta: false, gate: false, gateMax: 30,
                  garage: false, textSize: 'standard', updOverlay: true, profMoment: 'both', readyDefault: false, popupDelay: 10,
                  // Pop-up de charge (ChargePopupSettings) : désactivé par défaut depuis la 2.6.10,
                  // comme la zone clim pendant la projection.
                  chargePopup: false, tyreUnit: 'bar',
                  // Plein écran, zone clim pendant Android Auto / CarPlay, raccourci de secours,
                  // « Ce que règle AUTO », distance et fin d'échelle de puissance du combiné.
                  fullscreen: false, hvacZone: false, rescue: true, scopeLoop: true, clockOffset: 0, setpOffset: 0, mg4linkPage: true,
                  consoColors: { on: false, auto: true, low: 150, high: 220, colors: ['#4CC38A', '#F0A030', '#E5534B'] }, volDisplay: 'none', volShow: 3,
                  // Unité de distance générale et dernière jauge ouverte dans l'éditeur du combiné.
                  distUnit: 'auto', clLayMod: null,
                  // Côté du menu (NavSide) et « Garder l'A/C coupé » (#208, désactivé par défaut).
                  navSide: 'auto', keepAcOff: false, hideHvacStartup: false, replaceHvac: false,
                  // Relance de la détection du téléphone branché (#251) ; applications en plein écran (#248),
                  // une application → 'FULL' | 'STATUS' | 'NAVIGATION'. Tous deux désactivés par défaut.
                  projKick: false, immersive: false, immersiveApps: {} },
      sc: {
        enabled: true,
        map: { btn1_single: 'PROFILE_PICKER', btn1_long: 'ONE_PEDAL', btn2_single: 'NONE', btn2_long: 'ADAS_CYCLE' },
        extra: {},
        fallback: 'PREV', adasA: 3, adasB: 0, aebA: 1, aebB: 2,
        regenCycle: null,          // séquence composée (null = ordre d'origine)
        profileCycle: null,        // cycle de profils composé (null = tous les profils, dans l'ordre de la liste)
        audioCycle: null,          // cycle de sources audio composé (null = radio puis Bluetooth)
        audioLast: null,           // dernière source choisie par le raccourci, d'où repart l'appui suivant
        toggles: {},
        advOn: false, advService: false,
        // Raccourcis perso (CustomShortcuts) : APP, FUNCTION, BROADCAST, LINK ou WEBHOOK.
        custom: [{ id: 'cs1', name: L('Waze : maison', 'Waze: home'), kind: 'LINK', link: 'waze://?favorite=home&navigate=yes' }],
        adv: [],                   // { key, press, action, scope (profil ; null = tous), app?, profileId?, customId?, ruleId? (cible) }
        keys: [], keyNames: {},    // touches ajoutées par capture, noms donnés aux touches
        driveCycle: null           // cycle des modes de conduite composé (null = Éco → Normal → Sport)
      },
      // Mesures du calibrage par vitre (ms), conservées même quand l'option avancée est éteinte.
      winCal: { FL: 'sensor', FR: null, RL: null, RR: null },
      winCalAdv: false,            // option « Calibrage par vitre » (PowerWindows.advancedCalibration)
      winCourse: 5000,             // durée de course générale, 2 à 10 s par pas de 0,5 s
      winPulse: 500,               // impulsion des vitres (#282), 0,2 à 2 s par pas de 0,1 s
      winAuto: { on: false, speedOn: true, speed: 20, timeOn: true, time: 5, both: false, delay: 5, beep: true, beepVol: 60 },
      stats: { enabled: false, period: 30, currency: '€', priceAc: 0.187, priceDc: 0.45, battery: 64, batteryConfirmed: false, soh: 100, skipShort: false, minTrip: 1, retention: 90,
               trips: sample.trips, charges: sample.charges },
      auto: {
        // Une carte n'est dépliée que si son automatisation est active (activer déplie, couper replie).
        p: { on: false, open: false, dir: 'BELOW', thr: 5, profileId: winter.id, autoExec: false },
        b: { on: false, open: false, thr: 20, profileId: road.id, autoExec: false, fired: false },
        bri: { on: false, open: false, lights: true, forecast: false, follow: true, day: 80, night: 20, last: '' },
        bh: { on: false, open: false, minutes: 30 },
        c: {
          // Mode de déclenchement : 'start' (au démarrage seulement, défaut), 'once' ou 'ready'.
          on: false, open: false, trigger: 'start', evaluated: false, fired: false,
          // air : boutons cumulables (issue #177) ; null = « Inchangé ». La règle froide reprend ses dégivrages d'avant.
          hot: { on: true, thr: 28, target: 20, fan: 4, air: null, auto: false, recircForce: true, recirc: LOOP.INNER },
          cold: { on: true, thr: 5, target: 24, fan: 4, air: AIR.WS | AIR.REAR, auto: false, recircForce: false, recirc: LOOP.AUTO }
        }
      },
      // mode : baisser le volume ou mettre en pause ; paused = c'est MG4Control qui a mis en pause.
      door: { on: false, open: false, level: 6, restore: true, L: true, R: true, mode: 'volume', paused: false },
      // Boutons flottants : un jeu par profil (FloatingSets), masquage en marche arrière commun.
      // Style commun à tous les profils (BubbleStyle, 2026-12-22).
      floating: { hideReverse: true, sets: {}, style: {} },
      // Garde-voiture : derniers choix de la fenêtre et réglages de sa page (PreClimateSettings).
      preclim: { camping: false, camp: { delay: 60, soc: 30, record: true, screen: 'dim', msgCam: true, msgEcall: false, temp: 19, auto: true, fan: 3, ac: true, eco: false, air: 2, loop: 2 }, cam: 'ok', cam2: false, camSel: 0, usb: null, nocam: false,
                 // Réglages par mode (KeeperModeConfig, 2026-12-09) : délai, batterie, écran, vidéo, alerte, clim avancée.
                 cfg: { warm: { adv: false, lock: 20, soc: 20, screen: 'dim', record: false, deter: true, clim: { auto: false, vol: 2, air: 3, ac: true, eco: false, loop: 2 } },
                        dog: { adv: false, lock: 20, soc: 20, screen: 'normal', record: false, deter: true, clim: { auto: false, vol: 2, air: 3, ac: true, eco: false, loop: 2 } },
                        // Surveillance : `on` = clim allumée au lieu d'être coupée (KeeperModeConfig.climateOn, 2026-12-14).
                        watch: { adv: false, on: false, lock: 20, soc: 20, screen: 'normal', record: true, deter: true, clim: { auto: false, vol: 2, air: 3, ac: true, eco: false, loop: 2 } } },
                 campAdv: false, mode: 'now', dur: 60, temp: null, fan: null, dog: false, surv: false, at: { first: null, run: 15, runs: 1, pause: 30 },
                 cluster: true, unlock: true,
                 // Images des écrans (KeeperImageStore) : une par mode ; null = celle d'origine.
                 img: { warm: null, dog: null, watch: null, camp: null } },
      pc: null,                    // programme en cours (pcStart)
      profileApi: null,            // API Profils : l'application qui a demandé l'accès, { name, pkg, ok }
      // Sons d'automatisation : un son par moment au plus (SoundAutomationSettings).
      sound: { on: false, open: false, slots: [{ file: null, dur: 0, vol: 15, events: [] }], profiles: null, busyUntil: 0, channel: 'nav' },
      clLearned: 150,              // fin d'échelle apprise de la jauge de puissance (Auto)
      bt: { devices: [{ mac: 'A4:C1:38:5E:22:10', name: 'Pixel 8' }, { mac: '5C:F9:38:07:AB:41', name: 'iPhone 15' }], connected: [] },
      diagUnlocked: false,
      // 2.7.0 : réglages rapides (null = tuiles par défaut), Mes automatisations.
      quick: { tiles: null, values: {} },
      rules: { engine: true, hist: [], variables: {}, places: [], sounds: [], accounts: [], android: { wifi: true, ssid: 'MG4 Wi-Fi', bluetooth: true, hotspot: false }, list: [
        { id: 'r1', name: L('Message au démarrage', 'Startup message'), on: true, trg: [{ k: 'app_start' }], cond: [], act: [{ k: 'notify', msg: L('MG4Control est prêt', 'MG4Control is ready') }], opt: { ready: false, restart: false }, last: null },
        { id: 'r2', name: L('Volant chauffant : arrêt après 15 min', 'Heated steering wheel: off after 15 min'), on: false, trg: [{ k: 'steering_on', for: 900 }], cond: [],
          act: [{ k: 'set', key: 'steering', v: false }, { k: 'notify', msg: L('Volant chauffant coupé après 15 min', 'Heated steering wheel switched off after 15 min') }], opt: { ready: false, restart: false }, last: null },
        { id: 'r3', name: L('Luminosité jour / nuit selon le soleil', 'Day / night brightness from the sun'), on: false, trg: [{ k: 'sunrise' }, { k: 'sunset' }, { k: 'ready' }], cond: [],
          act: [{ k: 'if', c: { k: 'sun_up', is: true }, then: [{ k: 'brightness', v: 80 }], else: [{ k: 'brightness', v: 25 }] }], opt: { ready: false, restart: false }, last: null }
      ] }
    };
    // Statistiques par profil (#206) : chaque trajet d'exemple découpé par profil, un trajet « Mixte ».
    const segs = [[[daily, 1]], [[daily, 0.58], [road, 0.42]], [[daily, 1]], [[road, 1]], [[daily, 1]], [[winter, 1]], [[winter, 0.7], [daily, 0.3]]];
    st.stats.trips.forEach((t, i) => { t.segs = (segs[i] || [[daily, 1]]).map(([p, f]) => ({ pid: p.id, km: +(t.km * f).toFixed(1) })); t.seed = i + 1; });
    // Écran conducteur par profil : chaque profil part des réglages communs d'avant.
    st.clCfg = {};
    st.profiles.forEach((p) => { st.clCfg[p.id] = clDefaults(); });
    // Bibliothèque de modules de l'écran conducteur (2.7.1) : commune à tous les profils ; chaque
    // profil range des modules par onglet, le joystick droit passe de l'un à l'autre (joyCluster : il commande l'écran conducteur).
    st.clLib = [
      { id: 'mc', name: L('Consommation', 'Consumption'), type: 'consumption', style: 'dynamic', unit: 'wh', layout: null },
      { id: 'mp', name: L('Puissance', 'Power'), type: 'power', style: 'dynamic', unit: 'wh', layout: null },
      { id: 'mt', name: L('Pneus', 'Tyres'), type: 'tyres', style: 'dynamic', unit: 'wh', layout: null },
      { id: 'mg', name: L('Graphique', 'Graph'), type: 'graph', style: 'dynamic', unit: 'wh', layout: null, gInfo: 'consumption', gKm: 50 },
    ];
    st.clRot = {}; st.clTab = 'nav'; st.clBanner = null; st.joyCluster = false; st.clZero = {}; st.clResetAsk = null; st.clHint = null;
    return st;
  }

  let state = initialState();

  /**
   * La voiture rallume l'A/C dès que la consigne change, même coupé à la main (#208) ; avec
   * l'option, MG4Control le recoupe 0,7 s après. Jamais en AUTO, en dégivrage avant, clim éteinte.
   */
  function acAfterTemp(wasOn) {
    const cl = state.car.clim;
    if (wasOn || cl.auto || !cl.power || cl.defF) return;
    cl.ac = true;
    if (state.settings.keepAcOff && !(state.settings.garage)) {
      setTimeout(() => { if (cl.ac) { cl.ac = false; hud(S('settings_keep_ac_title') + ' → OFF'); commit(); } }, 700);
    }
  }

  // ── Capacités par firmware (miroir de FirmwareInfo / MG4Hardware) ─────────
  function gen() {
    const fw = state.fw === 'UNKNOWN' && state.forced ? state.forced : state.fw;
    return fw === 'SWI173' ? 'SWI131' : fw;
  }
  /**
   * Plage de consigne (issue #325) : LOW et HIGH en sont les bornes. SWI131 / SWI173 et SWI165 ne
   * connaissent que LOW, 18–32, HIGH ; ailleurs, la voiture d'Europe de la démo : LOW, 16–30, HIGH.
   */
  function syncClimRange() {
    const cl = state.car && state.car.clim; if (!cl) return;
    const [a, b] = ['SWI131', 'SWI165'].includes(gen()) ? [17, 33] : [15, 31];
    if (cl.tMin !== a || cl.tMax !== b) { cl.tMin = a; cl.tMax = b; cl.temp = clamp(cl.temp, a, b); }
  }
  /** « LOW » / « HIGH » aux bornes de la consigne, sinon [f] du nombre (ClimateTemp.texte). */
  const tempTxt = (t, cl, f) => (t <= cl.tMin ? 'LOW' : t >= cl.tMax ? 'HIGH' : f(t));
  const tempC = (t) => tempTxt(t, car().clim, (x) => S('preclim_value_celsius', x));
  function caps() {
    syncClimRange();
    const g = gen();
    const known = g !== 'UNKNOWN';
    const vsm = ['SWI68', 'SWI69', 'SWI131', 'SWI132', 'SWI165'].includes(g);
    const s132 = g === 'SWI132', a9 = ['SWI69', 'SWI131', 'SWI132'].includes(g);
    // Sièges et volant chauffants : ce que la voiture déclare, pas le firmware. Jamais de volant sur SWI173.
    const eq = known ? car().heatEq[a9 ? 'a9' : 'old'] : 'none';
    const heatSeat = eq !== 'none', heatWheel = heatSeat && eq !== 'seats' && state.fw !== 'SWI173';
    return {
      g, known, vsm, s132,
      twoAlerts: !vsm || s132,                         // survitesse + changement de limite
      heat: heatSeat || heatWheel, heatSeat, heatWheel, seatOnOff: eq === 'onoff',
      clim: known, esc: known, bri: known, power: known,
      replaceHvac: ['SWI133', 'SWI165', 'SWI68'].includes(g),
      // Track mode (#202) : l'écran d'entretien SAIC ne le propose que sur ces deux firmwares.
      track: ['SWI133', 'SWI68'].includes(g),
      door: known,                                     // carte « Baisse du volume » : partout où le volume est pilotable
      beam: known, batHeat: known,                     // feux de route automatiques, chauffage de la batterie
      counters: g === 'SWI132' || g === 'SWI133',      // compteurs d'énergie du véhicule ; sinon l'énergie est calculée
      doorSensor: g === 'SWI132' || g === 'SWI133',    // portes lisibles ; sinon sortie de READY
      cluster: state.fw === 'SWI173' || ['SWI133', 'SWI68', 'SWI165'].includes(g), // caripk sur l'image SWI173 référencée
      a9,                                              // FirmwareInfo.isA9 : pas de musique en ligne
      fifth: (!vsm || s132) ? 'adas_ica' : 'adas_tja'
    };
  }
  const garage = () => state.settings.garage;
  const activeProfile = () => state.profiles.find((p) => p.id === state.activeProfileId) || null;

  // ── Écran conducteur par profil : toute la carte suit le profil actif ───────
  function clCfg(id) { return state.clCfg[id] ??= clDefaults(); }
  /** Écrit un réglage du combiné pour le profil suivi (et ce qui est à l'écran). */
  function clSet(key, v) { state.settings[key] = v; const id = flFollowed(); if (id) clCfg(id)[key] = v; }
  function clSync() { const id = flFollowed(); Object.assign(state.settings, id ? clCfg(id) : clDefaults()); clMirror(); }

  // ── Bibliothèque de modules (ClusterModuleDefs) ───────────────────────────
  const CL_TYPES = ['consumption', 'power', 'tyres', 'graph', 'infos'];
  const clTypeName = (t) => S({ consumption: 'settings_cluster_consumption', power: 'settings_cluster_power', tyres: 'settings_cluster_tyres', graph: 'settings_cluster_graph', infos: 'cluster_type_infos' }[t] || 'settings_cluster_consumption');
  /**
   * « Page d'origine » (2026-12-05) : une entrée des listes d'onglet, pas un module. Nommée d'après son onglet
   * (2026-12-20) : « Navigation » ou « Musique » ; la page de la voiture, ou celle de MG4Link quand il tourne.
   */
  const CL_NATIVE = '@native';
  const clNativeName = (tab) => S(tab === 'media' ? 'settings_cluster_row_media' : 'settings_cluster_row_nav');
  const clDef = (id) => id === CL_NATIVE ? { id, type: 'native', name: clNativeName(state.clTab) } : state.clLib.find((d) => d.id === id) || null;
  const clField = (tab) => (tab === 'media' ? 'mediaMods' : 'navMods');
  /** Les modules d'un onglet, dans l'ordre ; un module supprimé de la bibliothèque n'y est plus. */
  const clList = (cfg, tab) => (cfg[clField(tab)] || []).filter((id) => clDef(id));
  /**
   * MG4Link (#327, 2026-12-20, MG4LinkPage) : installé (reconnu à sa permission), dans une version qui sait
   * s'effacer (2.3.1-beta16 et plus), réglage actif et session Android Auto en cours : la page de l'onglet
   * s'ajoute en dernier aux modules si elle n'y est pas déjà (ClusterModules.withTabPage). Les réglages
   * montrent la liste de l'utilisateur ; le joystick et le combiné, la liste complète.
   */
  const mlInstalled = () => car().mg4Link !== 'absent';
  const mlSession = () => car().mg4Link === 'compatible' && state.settings.mg4linkPage !== false && car().projection === 'Android Auto';
  const clRotList = (cfg, tab) => { const l = clList(cfg, tab); return mlSession() && !l.includes(CL_NATIVE) ? l.concat(CL_NATIVE) : l; };
  /** Disposition par défaut d'un type : les pneus prennent tout le carré, sans case. */
  const clDefaultLayout = (d) => {
    if (d.type === 'tyres') return { gauge: 'middle', slots: [null, null, null, null] };
    const L = clLayoutOf({ clusterPill: 'profile', clusterUnit: d.unit || 'wh', clusterLayout: null });
    return d.type === 'infos' ? { ...L, slots: L.slots.concat(clDefaultCenter()), noGauge: true } : L;
  };
  /** Centre « Aucun » (2026-12-12) : six cases de plus, Info 5 à 10, à la place de la jauge ; quatre remplies d'office. */
  const clDefaultCenter = () => ['RANGE', 'POWER', 'OUTSIDE_TEMP', 'TRIP_DISTANCE'].map((info) => ({ info, style: 'label' })).concat([null, null]);
  /** Les cases que montre une disposition : quatre autour d'une jauge, dix sans jauge. */
  const clSlots = (L) => Array.from({ length: L.noGauge ? 10 : 4 }, (_, i) => (L.slots || [])[i] || null);
  /**
   * Un autre centre (ClusterModuleDefs.withType) : les cases restent, celles du centre gardées derrière une jauge.
   * Sans jauge et rien au centre : quatre informations d'office ; vers une jauge et rien autour : ses cases par défaut.
   */
  function clWithType(c, type) {
    const all = Array.from({ length: 10 }, (_, i) => (c.L.slots || [])[i] || null), around = all.slice(0, 4), centre = all.slice(4);
    c.type = type;
    if (type === 'infos') c.L = { ...c.L, slots: around.concat(centre.some(Boolean) ? centre : clDefaultCenter()) };
    else if (type !== 'tyres' && !around.some(Boolean)) { const D = clDefaultLayout(c); c.L = { ...D, slots: D.slots.slice(0, 4).concat(centre) }; }
    else c.L = { ...c.L, slots: centre.some(Boolean) ? all : around };
    if (type === 'infos') c.L.noGauge = true; else delete c.L.noGauge;
  }
  /** Le module montré sur un onglet : le n° retenu pour ce profil et cet onglet (en mémoire seulement). */
  function clShown(cfg, tab, pid) {
    const l = clRotList(cfg, tab); if (!l.length) return null;
    return clDef(l[(state.clRot[(pid || '') + tab] || 0) % l.length]);
  }
  /** Ce qu'affiche le combiné, recopié dans les réglages que lisent les dessins (style, unité, disposition). */
  function clMirror() {
    const s = state.settings, pid = flFollowed(), nav = clShown(s, 'nav', pid), media = clShown(s, 'media', pid);
    s.clusterNav = nav && nav.type !== 'native' ? nav.type : 'none'; s.clusterMedia = media && media.type !== 'native' ? media.type : 'none';
    const cur = (state.clTab === 'media' ? media : nav) || null;
    s.clusterShown = cur ? cur.id : null;
    if (cur && cur.type !== 'native') { s.clusterStyle = cur.style || 'dynamic'; s.clusterUnit = cur.unit || 'wh'; s.clusterLayout = cur.layout || clDefaultLayout(cur); }
  }
  /**
   * Bulle ou automatisation : le module suivant (1) ou précédent (-1) de l'onglet affiché, en boucle. Il faut deux
   * modules ; pas de nom en pastille sur le combiné (issue #268).
   */
  function clStep(step) {
    const tab = state.clTab || 'nav', pid = flFollowed(), l = clRotList(state.settings, tab);
    if (!caps().cluster || !state.settings.cluster) return L('Écran conducteur : module coupé', 'Driver display: module off');
    if (l.length < 2) return S(l.length ? 'cluster_tab_note_one' : 'cluster_tab_note_none');
    const key = (pid || '') + tab;
    state.clRot[key] = ((state.clRot[key] || 0) + step + l.length) % l.length;
    clMirror(); clHintShow();
    return clShown(state.settings, tab, pid).name;
  }
  /**
   * Joystick droit (ClusterJoystick) : Bas = suivant, Haut = précédent, quand il commande l'écran conducteur et que
   * l'onglet a au moins deux modules — pas pendant une charge ni le Garde-voiture, qui prennent la place du module.
   */
  /**
   * Clic central du joystick (issue #295) : l'action réglée sur le module affiché, appui court ou long. Rien par
   * défaut ; « Vue suivante » change la distance du graphique, « Remise à zéro » demande un second appui dans les 3 s.
   */
  const clPressOf = (d, long) => { const p = (long ? d.pressLong : d.pressShort) || { kind: 'none' }; return p.kind === 'view' && d.type !== 'graph' ? { kind: 'none' } : p; };
  /** Blocs que la remise à zéro peut viser : l'information principale de Consommation, les cases des compteurs de trajet. */
  const clPressEligible = (d) => (d.type === 'consumption' ? ['g'] : []).concat(clSlots(d.layout || clDefaultLayout(d)).map((b, i) => (b && tripPeriodOk(b.info) ? String(i) : null)).filter(Boolean));
  const clPressTargets = (d, p) => { const ok = clPressEligible(d); return p.targets ? p.targets.filter((t) => ok.includes(t)) : ok; };
  const clBan = (text, ms) => { state.clBanner = { text, until: performance.now() + (ms || 2500) }; };
  function clHintShow() {
    if (!state.settings.clusterPressHint) return;
    const d = clDef(state.settings.clusterShown); if (!d || d.type === 'native') return;
    const nm = (p) => (p.kind === 'view' ? S('cluster_hint_view') : p.kind === 'reset' ? S('cluster_hint_reset') : null);
    const a = nm(clPressOf(d, false)), b = nm(clPressOf(d, true));
    const t = [a && S('cluster_hint_press', a), b && S('cluster_hint_hold', b)].filter(Boolean).join(' · ');
    state.clHint = t ? { text: t, until: performance.now() + 3000 } : null;
  }
  function clPress(long) {
    if (!state.joyCluster || !caps().cluster || !state.settings.cluster || car().charge || state.pc) return null;
    const d = clDef(state.settings.clusterShown); if (!d || d.type === 'native') return null;
    const p = clPressOf(d, long);
    if (p.kind === 'view') { const ks = [20, 50, 100]; d.gKm = ks[(ks.indexOf(d.gKm || 50) + 1) % 3]; clBan(d.gKm + ' km'); return S('cluster_press_view') + ' · ' + d.gKm + ' km'; }
    if (p.kind !== 'reset') return null;
    const t = clPressTargets(d, p);
    if (!t.length) { clBan(S('cluster_press_nothing')); return S('cluster_press_nothing'); }
    const now = performance.now(), ask = state.clResetAsk;
    if (!ask || ask.id !== d.id || now > ask.until) { state.clResetAsk = { id: d.id, until: now + 3000 }; clBan(S('cluster_press_reset_confirm'), 3000); return S('cluster_press_reset_confirm'); }
    state.clResetAsk = null;
    // Les cases visées repartent de zéro : leur valeur du moment est retenue au prochain dessin, puis soustraite.
    t.forEach((x) => { if (x !== 'g') state.clZero[d.id + ':' + x] = { pending: true }; });
    clBan(S('cluster_press_reset_done')); return S('cluster_press_reset_done');
  }
  /** Le module affiché a-t-il une action au clic central ? Sinon la touche garde son raccourci. */
  function clHasPress() {
    const d = clDef(state.settings.clusterShown);
    return !!d && d.type !== 'native' && caps().cluster && state.settings.cluster && [false, true].some((long) => clPressOf(d, long).kind !== 'none');
  }
  function clJoystick(code) {
    const step = code === 298 ? 1 : code === 297 ? -1 : 0;
    if (!step || !state.joyCluster || !caps().cluster || !state.settings.cluster || car().charge || state.pc) return null;
    if (clRotList(state.settings, state.clTab || 'nav').length < 2) return null;
    return clStep(step);
  }

  // ── Pneus (2026-11-20) : pression lue en kPa, montrée dans l'unité choisie ─
  const TYRES = ['FL', 'FR', 'RL', 'RR'];
  const TYRE_UNITS = { bar: 'bar', psi: 'PSI', kpa: 'kPa' };
  const tyreUnit = () => state.settings.tyreUnit || 'bar';
  const tyreFmt = (kpa, u) => kpa == null ? '–' : u === 'psi' ? String(Math.round(kpa * 0.145038)) : u === 'kpa' ? String(Math.round(kpa)) :
    (kpa / 100).toLocaleString(appLang() === 'en' ? 'en-GB' : appLang(), { minimumFractionDigits: 1, maximumFractionDigits: 1 });
  /** Codes d'état (logique de la voix SAIC) : ≤ 1 normal ; 6 seulement sur les deux pneus d'un essieu ; le reste, alerte. */
  function tyreAlert(w) {
    const t = car().tyres, st = t[w][2];
    if (st == null) return 'none';
    if (st <= 1) return 'ok';
    if (st === 6) return t[{ FL: 'FR', FR: 'FL', RL: 'RR', RR: 'RL' }[w]][2] === 6 ? 'alert' : 'six';
    return 'alert';
  }
  const tyreAny = () => TYRES.some((w) => tyreAlert(w) === 'alert');
  const tyreMin = () => Math.min(...TYRES.map((w) => car().tyres[w][0]));
  const tyreHot = () => Math.max(...TYRES.map((w) => car().tyres[w][1]));
  /** Temps depuis READY en chronomètre : « 12:34 », puis « 1:02:03 ». */
  function clChrono() {
    const c = car(); if (!c.ready) return '0:00';
    const t = Math.max(0, Math.floor((Date.now() - (c.ruleReadyAt || Date.now())) / 1000)), h = Math.floor(t / 3600), m = Math.floor(t % 3600 / 60), sec = t % 60;
    return h ? h + ':' + String(m).padStart(2, '0') + ':' + String(sec).padStart(2, '0') : m + ':' + String(sec).padStart(2, '0');
  }
  /**
   * Période des compteurs de trajet (TripPeriod, 2026-11-22) : depuis READY (le trajet en cours, comme
   * avant), depuis le démarrage de l'écran central ou depuis la dernière charge. La maquette ajoute au
   * trajet en cours des sessions READY d'exemple ; les libellés ne changent pas avec la période.
   */
  const TRIP_PERIODS = ['ready', 'boot', 'charge'];
  const TRIP_EXTRA = { boot: { km: 23.8, kwh: 3.9, regenKwh: 0.42, min: 31 }, charge: { km: 86.5, kwh: 14.6, regenKwh: 1.7, min: 118 } };
  const tripPeriodOk = (i) => ['TRIP_AVERAGE', 'TRIP_DISTANCE', 'TRIP_SPEED', 'TRIP_ENERGY', 'TRIP_REGEN', 'TRIP_COST', 'DRIVE_MINUTES'].includes(i);
  /** Énergie nette ou brute : l'énergie consommée est brute par défaut, le coût net par défaut (ClusterInfo.isNet). */
  const tripNet = (b) => (b.info === 'TRIP_COST' ? b.net !== false : b.net === true);
  const tripNetVal = (info, net) => (info === 'TRIP_COST' ? (net ? null : false) : net || null);
  /** Prix du kWh du coût du trajet : la moyenne des charges des 30 derniers jours, sinon le tarif AC (TripCostPrice). */
  function tripPrice() {
    const st = state.stats, l = st.enabled ? st.charges.filter((c) => (c.end || c.start) >= Date.now() - 30 * 86400000) : [];
    const kwh = l.reduce((a, c) => a + c.kwh, 0);
    return kwh > 0 ? l.reduce((a, c) => a + c.kwh * (c.fixedPrice != null ? c.fixedPrice : c.type === 'DC' ? st.priceDc : st.priceAc), 0) / kwh : st.priceAc;
  }
  function tripOf(d, period) {
    const x = TRIP_EXTRA[period];
    if (!x) return d;
    const km = (d.km || 0) + x.km, kwh = (d.kwh || 0) + x.kwh, regenWh = (d.regenWh || 0) + x.regenKwh * 1000;
    return { ...d, km, kwh, regenWh, avgWh: km < 0.2 ? null : (kwh * 1000 - regenWh) / km };
  }
  /** Vitesse moyenne (#329) : distance ÷ temps en READY, arrêts compris ; rien sous 200 m. Le trajet en cours est simulé à 46 km/h. */
  const tripSpeed = (km, period) => { const x = TRIP_EXTRA[period] || { km: 0, min: 0 }; return km == null || km < 0.2 ? null : km / (Math.max(0, km - x.km) / 46 + x.min / 60); };
  /** Temps depuis READY ; [secs] faux (#329) : « 10 min », puis « 1:02 h ». */
  function chronoPeriod(period, secs) {
    const x = TRIP_EXTRA[period], c = car();
    if (secs === false) {
      const m = Math.floor((x ? x.min : 0) + (c.ready ? Math.max(0, (Date.now() - (c.ruleReadyAt || Date.now())) / 60000) : 0));
      return m < 60 ? [String(m), 'min'] : [Math.floor(m / 60) + ':' + String(m % 60).padStart(2, '0'), 'h'];
    }
    if (!x) return clChrono();
    const t = Math.floor(x.min * 60 + (c.ready ? Math.max(0, (Date.now() - (c.ruleReadyAt || Date.now())) / 1000) : 0));
    const h = Math.floor(t / 3600), m = Math.floor(t % 3600 / 60), sec = t % 60;
    return h ? h + ':' + String(m).padStart(2, '0') + ':' + String(sec).padStart(2, '0') : m + ':' + String(sec).padStart(2, '0');
  }

  // ── Module « Graphique » (issue #217) : les derniers km, en tranches de 200 m ─
  const CLG_INFOS = ['consumption', 'regen', 'speed', 'altitude', 'temp', 'soc', 'power'];
  const CLG_POINTS = [10, 20, 30, 40, 50];
  const clgName = (i) => S('cluster_graph_info_' + (CLG_INFOS.includes(i) ? i : 'consumption'));
  /** 100 km simulés (ClusterGraphs.SIMULE) : une descente vers 30 km avant maintenant, de la récupération. */
  const CLG_BINS = (() => {
    const out = [], ramp = (k, a, b) => Math.min(1, Math.max(0, (k - a) / (b - a)));
    for (let n = 0; n < 500; n++) {
      const k = n * 0.2, desc = k >= 64 && k <= 76;
      const whKm = desc ? -40 - 30 * Math.sin(k) : 150 + 50 * Math.sin(k / 6) + 30 * Math.sin(k / 2.3), kmh = 70 + 30 * Math.sin(k / 9) + 10 * Math.sin(k / 2);
      out.push({ km: 0.2, wh: whKm * 0.2, regen: Math.max(0, desc ? 60 : 15 + 10 * Math.sin(k / 4)) * 0.2, s: 0.2 / kmh * 3600,
        alt: 300 + 120 * Math.sin(k / 12) - 140 * ramp(k, 64, 76) + 140 * ramp(k, 76, 96), temp: 9 + 3 * Math.sin(k / 15), soc: 80 - k * 0.16 });
    }
    return out;
  })();
  /**
   * Couleurs de la consommation en direct (2026-12-20, ConsumptionColors) : faible, moyenne ou élevée selon deux
   * seuils en Wh/km. Automatique : les tiers des derniers km gardés pour le module Graphique (25 tranches de 200 m
   * au moins, sinon les seuils manuels). Jamais en récupération ni sous 5 km/h.
   */
  const CC_DEF = { on: false, auto: true, low: 150, high: 220, colors: ['#4CC38A', '#F0A030', '#E5534B'] };
  const ccCfg = () => { const s = state.settings; if (!s.consoColors) s.consoColors = JSON.parse(JSON.stringify(CC_DEF)); return s.consoColors; };
  const ccClamp = (low, high) => { const l = clamp(Math.round(low), 50, 395); return { low: l, high: clamp(Math.round(high), l + 5, 400) }; };
  const clgHistory = () => CLG_BINS.slice(0, Math.round((car().graphHistoryKm ?? 100) / 0.2));
  function ccAuto() {
    const v = clgHistory().filter((b) => b.km > 0).map((b) => b.wh / b.km).filter((x) => x > 0).sort((a, b) => a - b);
    if (v.length < 25) return null;
    const q = (p) => v[Math.round((v.length - 1) * p)];
    return ccClamp(q(1 / 3), q(2 / 3));
  }
  const ccSeuils = () => { const c = ccCfg(); return (c.auto && ccAuto()) || ccClamp(c.low, c.high); };
  const ccPalette = () => { const c = ccCfg(); return c.on ? { ...ccSeuils(), colors: c.colors } : null; };
  const ccColor = (wh, p) => (!p || wh == null || wh <= 0 ? null : p.colors[wh < p.low ? 0 : wh < p.high ? 1 : 2]);
  /** Un seuil en Wh/km dans l'unité d'affichage : kWh/100 km ou kWh/100 mi, une décimale. */
  const ccTxt = (wh) => cl1(wh / 10 * (clMiles() ? MI_KM : 1));
  /** Les barres (ClusterHistory.series) : tranches regroupées depuis la plus récente. */
  function clgSeries(bins, info, total, bars) {
    const pas = total / bars, g = Array.from({ length: bars }, () => []);
    let back = 0;
    for (let i = bins.length - 1; i >= 0; i--) {
      const b = bins[i], mid = back + b.km / 2; back += b.km;
      if (mid >= total) break;
      g[bars - 1 - Math.min(bars - 1, Math.floor(mid / pas))].push(b);
    }
    return g.map((x) => {
      if (!x.length) return null;
      const km = x.reduce((a, b) => a + b.km, 0), sec = x.reduce((a, b) => a + b.s, 0);
      const avg = (f) => {
        const read = x.filter((bin) => Number.isFinite(f(bin))), distance = read.reduce((sum, bin) => sum + bin.km, 0);
        return distance > 0 ? read.reduce((sum, bin) => sum + f(bin) * bin.km, 0) / distance : null;
      };
      switch (info) {
        case 'regen': return x.reduce((a, b) => a + b.regen, 0) / km;
        case 'speed': return km / sec * 3600;
        case 'power': return x.reduce((a, b) => a + b.wh, 0) / sec * 3.6;
        case 'altitude': return avg((b) => b.alt);
        case 'temp': return avg((b) => b.temp);
        case 'soc': return x.find((bin) => bin.soc != null)?.soc ?? null;
        default: return x.reduce((a, b) => a + b.wh, 0) / km;
      }
    });
  }
  const MI_KM = 1.609344;
  /** Miles ? « Auto » suit l'unité réglée sur la voiture (0x2140f439). */
  // Unité de distance : un réglage général depuis le 2026-11-10 (Réglages › Interface), plus du combiné.
  const clMiles = () => { const d = state.settings.distUnit || 'auto'; return (d === 'auto' ? state.car.distUnit : d) === 'mi'; };
  /** Fin d'échelle de la jauge de puissance : choisie, ou apprise en roulant (Auto). */
  const clPowerFull = (cfg) => { const v = (cfg || state.settings).clusterPowerMax; return v && v !== 'auto' ? +v : state.clLearned; };
  const POWER_STEPS = [100, 125, 150, 180, 200, 250, 320];
  /** Auto : l'échelle monte dès qu'une pointe la dépasse (marge de 5 %), au palier suivant (PowerScale.apresReleve). */
  function learnPower(kw) {
    if (kw * 1.05 <= state.clLearned) return;
    const next = POWER_STEPS.find((p) => p >= kw * 1.05) || 320;
    if (next > state.clLearned) { state.clLearned = next; commit(); }
  }

  // ── Boutons flottants : un jeu par profil ─────────────────────────────────
  function flSet(id) { const f = state.floating; if (!f.sets[id]) f.sets[id] = { on: true, list: [] }; return f.sets[id]; }
  function flFind(id) { for (const k of Object.keys(state.floating.sets)) { const b = state.floating.sets[k].list.find((x) => x.id === id); if (b) return b; } return null; }
  /** Une barre flottante (#328) a des icônes, `items` ; un bouton, non. `bar` = posé sur la barre noire du haut. */
  const flIsBar = (b) => !!(b && b.items);
  /** Boutons et icônes des barres, à plat. */
  const flAll = (set) => set.list.flatMap((b) => b.items || [b]);
  /** Application au premier plan, choisie dans le véhicule virtuel. */
  const frontApp = () => (state.appTasks[0] !== 'MG4Control' ? state.appTasks[0] : car().projection || 'MG4Control');
  /** Style : le sien, ou le style commun (BubbleStyles.resolve). */
  const FL_LOOK = ['color', 'opacity', 'fill', 'noBorder', 'dim'];
  const flLook = (b) => { const c = state.floating.style; return b.own ? { ...b, color: b.color || c.color } : { ...b, ...Object.fromEntries(FL_LOOK.map((k) => [k, c[k]])) }; };
  /** « Afficher dans » (ShowApps) : partout sauf dans `apps`, ou seulement dans `apps` si `only` ; rien = partout. */
  const FL_HOME = 'MG Launcher';
  const flShowApps = () => ['Android Auto', 'CarPlay', 'MG4Control', FL_HOME, ...APPS.filter((n) => n !== FL_HOME)];
  const flAppName = (n) => (n === FL_HOME ? S('floating_show_home') : n);
  const flShown = (b, app) => !b.showIn || b.showIn.apps.includes(app) === !!b.showIn.only;
  function flShowRule(ticked, only) {
    const all = flShowApps();
    if (all.every((n) => ticked.includes(n))) return null;
    return only || !ticked.length ? { only: true, apps: all.filter((n) => ticked.includes(n)) } : { apps: all.filter((n) => !ticked.includes(n)) };
  }
  function flShowText(b) {
    const all = flShowApps(), yes = all.filter((n) => flShown(b, n)), no = all.filter((n) => !flShown(b, n)), names = (l) => l.map(flAppName).join(', ');
    return !no.length ? S('floating_show_everywhere') : !yes.length ? S('floating_show_nowhere') : yes.length <= 2 ? names(yes)
      : no.length <= 2 ? S('floating_show_except', names(no)) : S('floating_show_count', yes.length);
  }
  /** Place dans [app] : la sienne, sinon la dernière utilisée (FloatingPlaces.of). */
  const flPlace = (b, app) => (b.places && b.places[app]) || b;
  /** Barres : cotes en dp (FloatingBars), dessinées aux deux tiers comme l'écran de 1920 × 720. */
  const FL_K = 2 / 3;
  const flBarSize = (b) => b.sizeDp || 60, flBarGap = (b) => b.gapDp || 32;
  /** Un élément de barre est un raccourci, ou une information (2026-12-24) : sa case est plus large, de largeur fixe. */
  const flIsInfo = (x) => !!(x && x.content === 'info' && x.info);
  /** Affichage d'une information dans une barre (FloatingBars.infoStyle) : à la verticale, l'icône passe au-dessus. */
  const flChosen = (x) => (x.infoStyle === 'value' || x.infoStyle === 'stack' ? x.infoStyle : 'icon');
  const flBarStyle = (b, x) => (flChosen(x) === 'icon' && b.vertical ? 'stack' : flChosen(x));
  const flCell = (b, x) => (flIsInfo(x) ? Math.max(flBarSize(b), flInfoWidth(b, x)) : flBarSize(b));
  /** Longueur de la barre dans son sens, et l'autre côté de ses cases, en dp. */
  const flBarLen = (b) => 28 + b.items.reduce((a, x) => a + (b.vertical ? flBarSize(b) : flCell(b, x)), 0) + (b.items.length - 1) * flBarGap(b);
  const flBarAcross = (b) => (b.vertical ? Math.max(...b.items.map((x) => flCell(b, x))) : flBarSize(b));
  const flBarRoom = (b) => (b.vertical ? 640 : 1778) - 32;
  const flBarMax = (b) => Math.max(0, b.items.length + Math.floor((flBarRoom(b) - flBarLen(b)) / (flBarSize(b) + flBarGap(b))));
  const flBarFits = (b) => flBarLen(b) <= flBarRoom(b);
  /**
   * Un bouton est une barre à un seul élément (FloatingMerge, 2026-12-24) : un deuxième élément en fait une
   * barre, à sa place et avec son style ; quand il n'en reste qu'un, le bouton revient avec ses réglages.
   */
  const FL_ITEM = ['action', 'customId', 'title', 'content', 'info', 'from', 'infoStyle', 'icon', 'iconTitle', 'tap', 'size', 'text', 'bold', 'width', 'unit', 'net', 'period', 'seconds'];
  const flDp = (size) => 44 + 0.52 * size;
  const flSideOf = (size) => clamp(Math.round(flDp(size) * 6 / 7), 44, 96);
  function flToBar(b, plus) {
    const first = { id: uid() };
    FL_ITEM.forEach((k) => { if (b[k] !== undefined) first[k] = b[k]; delete b[k]; });
    if (first.content === 'icon' && !first.icon && !flApps(first)[0]) first.icon = 'sym:touch_app';
    return Object.assign(b, { items: [first, plus], sizeDp: flSideOf(first.size) });
  }
  function flToButton(b) {
    const x = b.items[0], side = flBarSize(b);
    const size = x.size != null && flSideOf(x.size) === side ? x.size : clamp(Math.round((side * 7 / 6 - 44) / 0.52), 0, 100);
    if (x.content === 'icon' && !x.icon && !flApps(x)[0]) x.icon = 'act';
    ['items', 'vertical', 'sizeDp', 'gapDp'].forEach((k) => delete b[k]);
    return Object.assign(b, { text: 16, bold: false }, x, { id: b.id, size, infoStyle: x.infoStyle === 'stack' || (flIsInfo(x) && !x.infoStyle) ? 'icon' : x.infoStyle });
  }
  /** Place d'origine : en colonnes de six à droite, puis vers la gauche. */
  const flSpot = (i) => ({ x: 0.88 - 0.13 * (Math.floor(i / 6) % 6), y: 0.22 + 0.13 * (i % 6) });
  const flNew = (v) => { const [action, customId] = v.split(':'); return { id: uid(), action, customId: customId || null, title: null, size: 50, text: 16, bold: false }; };
  /** Bouton ou élément créé par une information : pas de raccourci, « Rien » au toucher. */
  const flNewInfo = (info, style) => ({ ...flNew(''), content: 'info', info, from: info, infoStyle: style, tap: 'none' });
  /** Un raccourci né dans une barre : une icône, celle de son application ou le pictogramme de son action. */
  const flNewIcon = (v) => ({ ...flNew(v), content: 'icon' });
  /** Le toucher lance-t-il quelque chose ? (BubbleInfo.tapRuns) */
  const flTapRuns = (b) => !!b.action && b.tap !== 'none';
  /** Profil dont les bulles sont à l'écran : l'actif, sinon le profil par défaut, sinon le premier. */
  function flFollowed() { const p = activeProfile() || state.profiles.find((x) => x.id === state.defaultId) || state.profiles[0]; return p ? p.id : null; }

  // ── Abonnements / rendu groupé ────────────────────────────────────────────
  const instances = [];
  const listeners = new Set();
  // Rendu groupé en fin de tâche (micro-tâche) : ne dépend pas des images affichées,
  // contrairement à requestAnimationFrame qui s'arrête quand l'onglet n'est pas peint.
  let pending = false;
  function commit() {
    if (pending) return;
    pending = true;
    queueMicrotask(() => {
      pending = false;
      instances.forEach((i) => i.render());
      listeners.forEach((f) => f());
    });
  }
  /** Maquette la plus visible à l'écran : c'est elle qui reçoit volant, démarrage et API. */
  function activeSim() {
    let best = null, r = -1;
    const h = window.innerHeight;
    instances.forEach((i) => {
      const b = i.el.getBoundingClientRect();
      const vis = b.height > 0 ? Math.max(0, Math.min(b.bottom, h) - Math.max(b.top, 0)) / b.height : 0;
      if (vis > r) { r = vis; best = i; }
    });
    return best;
  }
  function toastActive(t, ms) { const s = activeSim(); if (s) s.toast(t, ms); }
  function hud(t) { toastActive('🎛 ' + t, 2600); }
  /** Volume réglé par un raccourci ou une automatisation : la pastille de MG4Control, si elle est choisie (#315). */
  function volPill(level) { const s = activeSim(); if (s && state.settings.volDisplay === 'mg4') s.volPill(level, state.car.volMax); }

  // ── Verrou de vitesse (VehicleWriteGate) ─────────────────────────────────
  function gateOk(silent) {
    const s = state.settings;
    if (!s.gate || state.car.speed <= s.gateMax) return true;
    if (!silent) toastActive(S('write_refused_moving', String(state.car.speed), s.gateMax));
    return false;
  }

  // ── Écritures véhicule ────────────────────────────────────────────────────
  const car = () => state.car;
  /** Écrit la régénération ; en passant en One Pedal, la voiture retient le niveau d'avant (issue #226). */
  function putRegen(c, l) { if (l === 'ONE_PEDAL' && c.regen !== 'ONE_PEDAL') c.regenPrev = c.regen; c.regen = l; }
  const W = {
    drive(m) { if (!gateOk()) return false; car().driveMode = m; return true; },
    regen(l) {
      if (!gateOk()) return false;
      const c = car();
      if (c.driveMode === 'SNOW' || (c.energy && l !== 'ONE_PEDAL')) return false;
      putRegen(c, l); return true;
    },
    energy(on) { if (!gateOk()) return false; if (car().driveMode === 'SNOW') return false; car().energy = on; return true; },
    adas(i) { if (!gateOk()) return false; car().adas = i; return true; },
    tsr(on) {
      if (!gateOk()) return false;
      const c = car(), k = caps();
      c.tsr = on;
      if (k.twoAlerts) {
        if (!on) { c.savedAlerts = [c.overspeed, c.speedTone]; c.overspeed = false; c.speedTone = false; }
        else if (k.s132) { c.overspeed = true; c.speedTone = true; }
        else { c.overspeed = c.savedAlerts[0]; c.speedTone = c.savedAlerts[1]; }
      }
      return true;
    },
    bool(field, on) { if (!gateOk()) return false; car()[field] = on; return true; },
    aebMode(m) { if (!gateOk()) return false; car().aebMode = m; return true; },
    aebSen(s) { if (!gateOk()) return false; car().aebSen = s; return true; },
    elkOn(on) { if (!gateOk()) return false; const c = car(); c.elkMode = on ? c.elkLast : ELK.OFF; return true; },
    elkMode(m) { if (!gateOk()) return false; const c = car(); c.elkLast = m; c.elkMode = m; return true; },
    elkSen(s) { if (!gateOk()) return false; car().elkSen = s; return true; },
    esc(on) { if (!gateOk()) return false; const c = car(); c.esc = on; if (!on) c.aebOn = false; return true; },
    dmsSen(s) { if (!gateOk()) return false; car().dmsSen = s; return true; },
    custom(field, v) { if (!gateOk()) return false; car().custom[field] = v; return true; }
  };

  /** Bloc climatisation d'un profil (mêmes règles que MG4Hardware.applyProfileClimate). */
  function applyProfileClimate(h) {
    const cl = car().clim;
    if (!h.power) { cl.power = false; return; }          // clim éteinte : rien d'autre n'est écrit
    cl.power = true; cl.ac = h.ac; cl.auto = h.auto;
    if (h.eco != null) cl.eco = h.eco;                    // null = « Inchangé »
    if (h.autoVol != null) cl.autoVol = h.autoVol;
    cl.temp = clamp(h.temp, cl.tMin, cl.tMax);           // bornes réelles lues sur le véhicule
    if (!h.auto) cl.fan = clamp(h.fan, cl.fMin, cl.fMax); // en AUTO, la vitesse n'est pas appliquée
    if (h.loop != null) cl.loop = h.loop;                 // null = « Inchangé »
    if (h.air != null) {
      const face = !!(h.air & AIR.FACE), feet = !!(h.air & AIR.FEET), ws = !!(h.air & AIR.WS);
      if (!h.auto && (face || feet || ws)) cl.air = { face, feet, ws };   // en AUTO, le choisir ferait quitter AUTO (#314)
      cl.defR = !!(h.air & AIR.REAR);
    }
  }

  // ── Application d'un profil (ProfileApplier) ─────────────────────────────
  function applyProfile(p, opts) {
    opts = opts || {};
    const c = car(), k = caps();
    // Catégorie coupée dans le profil = rien n'en est écrit, la voiture garde ses réglages.
    const drive = catOn(p, 'drive'), safety = catOn(p, 'safety'), comfort = catOn(p, 'comfort');
    // Le verrou de vitesse ne concerne que la conduite et la sécurité : un profil qui ne
    // règle que le confort n'a rien à se voir refuser.
    const drivingOk = drive || safety ? gateOk(true) : true;
    if (drivingOk && drive) {
      c.driveMode = p.driveMode;
      if (p.driveMode !== 'SNOW' && p.regenOn !== false) putRegen(c, p.regen);
      if (k.known) c.energy = p.driveMode === 'SNOW' ? false : p.energy;
      // Les trois réglages du mode Personnalisé, écrits seulement si le profil est en CUSTOM.
      if (p.driveMode === 'CUSTOM') {
        if (p.customPower != null) c.custom.power = p.customPower;
        if (p.customSteer != null) c.custom.steer = p.customSteer;
        if (p.customPedal != null) c.custom.pedal = p.customPedal;
      }
    }
    if (drivingOk && safety) {
      if (k.known) c.tsr = p.tsr;
      c.adas = p.adas;
      if (k.twoAlerts) { c.overspeed = p.tsr ? p.overspeed : false; c.speedTone = p.tsr ? p.speedTone : false; }
      else c.sound = p.sound;
      if (k.known) {
        c.aebOn = p.aebOn; c.aebMode = p.aebMode; c.aebSen = p.aebSen;
        const m = k.s132 && p.elkMode === ELK.EMERGENCY ? ELK.ALERT : p.elkMode;
        c.elkLast = m; c.elkMode = p.elkOn ? m : ELK.OFF; c.elkSen = p.elkSen;
        if (k.s132) { c.elkSound = p.elkSound; c.elkVib = p.elkVib; }
      }
      if (k.esc) {
        c.esc = p.esc; if (!p.esc) c.aebOn = false;
        c.dms = p.dms; c.dmsSen = p.dmsSen;
      }
    }
    // Le confort n'est jamais bloqué par le verrou de vitesse.
    if (comfort && k.heat && (!k.a9 || p.heatChosen)) {
      if (p.steeringApply && k.heatWheel) c.steering = p.steeringOn;
      if (p.seatApply && k.heatSeat) { c.seatL = seatShown(p.seatL); c.seatR = seatShown(p.seatR); }
    }
    if (comfort && k.beam && p.beam != null) c.highBeam = p.beam;
    if (comfort && p.hvac && p.hvac.enabled && k.clim) applyProfileClimate(p.hvac);
    const changed = state.activeProfileId !== p.id;
    state.activeProfileId = p.id;
    if (changed) setTimeout(() => ruleEvent('profile_change'), 0);   // « profil actif » des raccourcis par profil
    Object.assign(state.settings, clCfg(p.id)); clMirror();   // son écran conducteur
    soundFire('profile');
    if (opts.manual) state.lastManual = p.id;
    commit();
    if (!drivingOk) { toastActive(S('write_refused_moving', String(c.speed), state.settings.gateMax)); return false; }
    // Seul « Appliquer maintenant » (liste des profils) affiche un toast dans l'app ; ailleurs, note du simulateur.
    if (opts.toast) toastActive(S('profile_applied', p.name));
    else if (opts.cycle) toastActive(S('profile_cycle_applied', p.name));   // Toast du raccourci « Cycle de profils »
    else hud(L('Profil « ', 'Profile “') + p.name + L(' » appliqué', '” applied') + (opts.via ? ' · ' + opts.via : ''));
    return true;
  }

  // ── Démarrage du véhicule : précédence des déclencheurs ───────────────────
  const tempDecision = (cfg, temp) => cfg.on && (cfg.dir === 'BELOW' ? temp <= cfg.thr : temp >= cfg.thr);
  function fallbackBtDefault(trace) {
    const btProfiles = state.profiles.filter((p) => p.bt && state.bt.connected.includes(p.bt));
    if (btProfiles.length > 1) {
      // Conflit : plusieurs téléphones associés connectés → sélecteur restreint, 1er profil au délai.
      trace.push(L('Conflit Bluetooth → sélecteur limité aux profils des téléphones connectés', 'Bluetooth conflict → picker limited to the connected phones’ profiles'));
      const sim = activeSim();
      if (sim) sim.openPicker(btProfiles.map((p) => p.id), () => applyProfile(btProfiles[0], { via: 'Bluetooth' }));
      return;
    }
    const btP = btProfiles[0];
    if (btP) { trace.push(L('Bluetooth : « ', 'Bluetooth: “') + btP.name + L(' »', '”')); applyProfile(btP, { via: 'Bluetooth' }); return; }
    const def = state.profiles.find((p) => p.id === state.defaultId);
    if (def) { trace.push(L('Profil par défaut : « ', 'Default profile: “') + def.name + L(' »', '”')); applyProfile(def, { via: L('profil par défaut', 'default profile') }); return; }
    trace.push(L('Aucun profil à appliquer', 'No profile to apply'));
  }
  /** « Décalage de l'heure affichée » (#311) : l'information « Heure » des bulles et de l'écran conducteur seulement. */
  const shownHM = () => new Intl.DateTimeFormat(appLang() === 'en' ? 'en-GB' : appLang(), { hour: '2-digit', minute: '2-digit' }).format(Date.now() + (state.settings.clockOffset || 0) * 60000);
  /** Altitude GPS (#254) du véhicule virtuel, en mètres : une colline douce tant qu'on roule. */
  const altM = () => { const c = car(); return Math.round(c.altitude ?? (412 + (c.speed ? 18 * Math.sin(Date.now() / 60000) : 0))); };
  const altTxt = (miles) => miles ? [String(Math.round(altM() / 0.3048)), 'ft'] : [String(altM()), 'm'];
  const nowHM = () => new Intl.DateTimeFormat(appLang() === 'en' ? 'en-GB' : appLang(), { hour: '2-digit', minute: '2-digit' }).format(Date.now());
  /** Changer de batterie recalcule l'énergie des recharges enregistrées, comme dans l'app. */
  function setBattery(nominal) {
    const st = state.stats;
    if (!BATTERIES[nominal]) return;
    st.battery = nominal; st.batteryConfirmed = true;
    recomputeCharges();
  }
  /** État de santé : 50 à 100 % par pas de 0,5 (StatsSettings.stepSoh) ; recalcule les recharges, lui aussi. */
  function setSoh(dir) {
    const st = state.stats;
    st.soh = clamp(Math.round((st.soh + dir * 0.5) * 2) / 2, 50, 100);
    recomputeCharges();
  }
  function recomputeCharges() {
    const st = state.stats, cap = capacityKwh(st.battery, st.soh);
    // Seules les charges au pourcentage suivent la batterie : une énergie mesurée ne bouge pas.
    st.charges.forEach((c) => { if (!c.source || c.source === 'PERCENT') c.kwh = chargeKwh(c, cap); });
  }

  // ── Recharge simulée (ChargeMonitor) ──────────────────────────────────────
  // Le véhicule virtuel branche une borne : la charge avance en accéléré (un relevé toutes les
  // 0,5 s vaut 20 s en DC, 3 min en AC), le pop-up de charge s'ouvre à son début, le module du
  // combiné la montre, et elle entre dans les Statistiques au débranchement.
  const CHARGE_TICK_MS = 500;
  const CHARGE_SIM_MS = { DC: 20000, AC: 180000 };
  /** En charge rapide, le pourcentage monte moins vite que l'énergie entrée (issue #156). */
  const SOC_LAG = { DC: 1.15, AC: 1 };
  let chargeTimer = null, chargeTickN = 0;
  /** Puissance selon le niveau : la courbe d'une borne rapide (DC), une wallbox de 7,2 kW (AC). */
  function chargeKwAt(type, soc) {
    if (type === 'AC') return soc < 95 ? 7.2 : Math.max(1.5, 7.2 - (soc - 95) * 1.1);
    if (soc < 20) return 92 + soc * 1.1;
    if (soc < 55) return 114 - (soc - 20) * 0.35;
    return Math.max(18, 101.75 - (soc - 55) * 2.6);
  }
  const chargeCap = () => capacityKwh(state.stats.battery, state.stats.soh);
  /**
   * Limite réglable (ChargeLimitSupport) : toujours sur l'ancien SDK ; sur A9 selon le type de
   * batterie — dans la maquette, la 51 kWh fait la Standard en LFP (non), 64 et 77 kWh (NMC) oui.
   */
  const chargeLimitAdjustable = () => !caps().a9 || state.stats.battery !== 51;
  /** Niveau visé : la limite réglée, ou le plein quand elle n'est pas réglable. */
  const chargeTarget = () => (chargeLimitAdjustable() ? car().chargeLimit : 100);
  /** Autonomie estimée par la voiture : « Autonomie gagnée » en est l'écart depuis le début. */
  const rangeKm = (soc) => Math.round(soc / 100 * chargeCap() * 1000 / 165);
  /** Temps restant jusqu'au niveau visé, en temps simulé (null : atteint, ou charge finie). */
  function chargeRemainingMs(ch) {
    const target = chargeTarget(), cap = chargeCap();
    if (ch.done || ch.soc >= target) return null;
    let h = 0;
    for (let x = ch.soc; x < target; x += 0.5) h += Math.min(0.5, target - x) / 100 * cap * SOC_LAG[ch.type] / chargeKwAt(ch.type, x);
    return h * 3.6e6;
  }
  /** Courant de charge AC (#215) : 6 A, 8 A, 16 A ou Max ; la puissance suit en AC. */
  const CHARGE_CURRENTS = ['6A', '8A', '16A', 'MAX'];
  const chargeCurrentText = (value) => value === 'MAX' ? S('charge_current_max') : String(value).replace(/A$/, ' A');
  const acFactor = (ch) => (ch.type === 'AC' ? ({ 1: 6 / 16, 2: 8 / 16 }[car().acCurrent] || 1) : 1);
  function setChargeCurrent(value) {
    const index = CHARGE_CURRENTS.indexOf(value);
    if (index < 0) return false;
    car().acCurrent = index + 1;
    const ch = car().charge;
    if (ch?.type === 'AC' && !ch.done && !ch.stopped) ch.kw = chargeKwAt(ch.type, ch.soc) * acFactor(ch);
    return true;
  }
  function setChargeControl(value) {
    const ch = car().charge;
    if (!ch || !['START', 'STOP'].includes(value)) return false;
    ch.stopped = value === 'STOP';
    if (!ch.stopped) resumeCharge();
    ch.kw = ch.stopped || ch.done ? 0 : chargeKwAt(ch.type, ch.soc) * acFactor(ch);
    return true;
  }
  function setChargePortLock(value) {
    if (!['LOCK', 'UNLOCK'].includes(value)) return false;
    car().portLock = value === 'LOCK' ? 1 : 2;
    if (value === 'UNLOCK' && car().charge && !car().charge.done) setChargeControl('STOP');
    return true;
  }
  function startCharge(type) {
    const c = car();
    if (c.charge) stopCharge();
    // Branchée, la voiture n'est jamais en READY.
    c.speed = 0; c.ready = false;
    const kw = chargeKwAt(type, c.soc);
    c.charge = { type, soc: c.soc, soc0: c.soc, kwh: 0, kw, kwMax: kw, simMs: 0, pts: [{ t: 0, kw, soc: c.soc }], range0: rangeKm(c.soc), price: null, done: false, doneAt: null, stopped: false };
    clearInterval(chargeTimer);
    chargeTimer = setInterval(chargeTick, CHARGE_TICK_MS);
    // Le pop-up s'ouvre à chaque début de charge, si l'option est active (ChargeMonitor).
    if (state.settings.chargePopup) { const s = activeSim(); if (s) s.openChargePopup(); }
    commit();
    ruleEvent('charge_start');
  }
  function chargeTick() {
    const c = car(), ch = c.charge;
    if (!ch) { clearInterval(chargeTimer); chargeTimer = null; return; }
    if (ch.done || ch.stopped) return;
    const target = chargeTarget();
    if (ch.soc >= target) { ch.done = true; ch.kw = 0; ch.doneAt = Date.now(); }
    else {
      const dt = CHARGE_SIM_MS[ch.type], kw = chargeKwAt(ch.type, ch.soc) * acFactor(ch) * (1 + (Math.random() - 0.5) * 0.03), e = kw * dt / 3.6e6;
      ch.kwh += e; ch.simMs += dt; ch.kw = kw; ch.kwMax = Math.max(ch.kwMax, kw);
      ch.soc = Math.min(target, ch.soc + e * 100 / (chargeCap() * SOC_LAG[ch.type]));
      if (ch.soc >= target - 1e-6) { ch.done = true; ch.kw = 0; ch.doneAt = Date.now(); }
      ch.pts.push({ t: ch.simMs, kw, soc: ch.soc });
      c.soc = Math.floor(ch.soc);
    }
    // Les fenêtres de charge suivent chaque relevé ; le reste, toutes les deux secondes.
    instances.forEach((i) => {
      if (i.ui.overlay?.type === 'charge') i.render();
    });
    if (++chargeTickN % 4 === 0 || ch.done) listeners.forEach((f) => f());
  }
  /** Limite relevée au-dessus du niveau : une charge finie reprend. */
  function resumeCharge() {
    const ch = car().charge;
    if (!ch || !ch.done || ch.soc >= chargeTarget()) return;
    ch.done = false; ch.doneAt = null; ch.kw = chargeKwAt(ch.type, ch.soc);
  }
  /** Débranchement : le pop-up se ferme, la session entre dans les Statistiques (si activées). */
  function stopCharge() {
    const c = car(), ch = c.charge;
    if (!ch) return;
    clearInterval(chargeTimer); chargeTimer = null;
    c.charge = null;
    ruleEvent('charge_end');
    instances.forEach((i) => { const o = i.ui.overlay; if (o && o.type === 'charge') { i.ui.overlay = null; i.render(); } });
    const st = state.stats;
    if (st.enabled && ch.soc - ch.soc0 >= 0.5 && ch.simMs > 0) {
      const end = Date.now(), cap = chargeCap();
      const session = { start: end - ch.simMs, end, type: ch.type, soc: [Math.round(ch.soc0), Math.round(ch.soc)], temp: c.outside,
        powerMeasured: Math.round(ch.kwh / (ch.simMs / 3.6e6) * 10) / 10 };
      // DC vue de bout en bout : l'énergie mesurée ; AC : l'écart de pourcentage × capacité, comme avant.
      if (ch.type === 'DC') { session.kwh = Math.round(ch.kwh * 10) / 10; session.source = 'MEASURED'; }
      else session.kwh = chargeKwh(session, cap);
      if (ch.price != null) session.fixedPrice = ch.price;
      st.charges.unshift(session);
    }
    commit();
  }
  /** Luminosité automatique, version « feux seuls » : niveau jour ou nuit selon l'état des feux. */
  function autoBrightness() {
    const c = car(), b = state.auto.bri;
    const v = c.lights ? b.night : b.day;
    c.brightness = v;
    b.last = S('autobri_status_lights', nowHM(), S(c.lights ? 'autobri_source_lights' : 'autobri_source_lights_off'), v);
    hud(S('autobri_title') + ' → ' + v + ' %');
  }
  /** Profil selon la batterie : une fois par épisode, au démarrage ou au franchissement du seuil. */
  function batteryAutomation(trace) {
    const c = car(), ab = state.auto.b;
    if (!ab.on || garage()) return;
    if (c.soc >= ab.thr) { ab.fired = false; return; }
    if (ab.fired) return;
    const p = state.profiles.find((x) => x.id === ab.profileId);
    if (!p) return;
    ab.fired = true;
    if (ab.autoExec) {
      applyProfile(p, { via: L('batterie', 'battery') });
      if (trace) trace.push(L('Batterie sous le seuil → « ', 'Battery below threshold → “') + p.name + L(' » (exécution directe)', '” (direct)'));
    } else {
      const sim = activeSim();
      if (sim) sim.showConfirm(p, () => {}, { thr: ab.thr, soc: c.soc });
      if (trace) trace.push(L('Batterie sous le seuil → popup de confirmation', 'Battery below threshold → confirmation popup'));
    }
  }
  /** Moment d'application du profil ; firmware inconnu : le READY ne se lit pas, comportement d'origine. */
  const profMoment = () => (caps().known ? state.settings.profMoment : 'both');
  function ignition() {
    const c = car();
    // Branchée, la voiture n'est pas en READY : y revenir débranche, et le pop-up se ferme.
    if (c.charge) stopCharge();
    const wasReady = c.ready, wasOn = c.on;
    if (!wasOn || wasReady) c.hvacStartupClosed = false;
    c.on = true; c.ready = true; c.maxSpeed = c.speed; c.readyAt = Date.now(); c.ruleReadyAt = Date.now();
    c.esc = true; c.aebOn = true; // la voiture les rétablit à chaque démarrage
    // Un retour en READY après un arrêt en cours de trajet garde le profil choisi à la main ;
    // tout autre appel est un nouveau démarrage, qui l'oublie (extinction de la voiture).
    if (!(wasOn && !wasReady)) state.lastManual = null;
    if (wasReady) { state.auto.c.evaluated = false; state.auto.c.fired = false; }
    cancelLeaving(!wasReady);
    const trace = [];
    if (garage()) {
      trace.push(L('Mode Garage : rien n\'est appliqué (profils, Bluetooth et automatisations en veille)', 'Garage mode: nothing is applied (profiles, Bluetooth and automations asleep)'));
      commit(); emit('ignition', { trace }); return trace;
    }
    // Profil choisi à la main pendant le trajet : réappliqué (ReadyProfilePolicy), sauf si l'option
    // « Revenir au profil par défaut à chaque passage en READY » le fait oublier — la chaîne
    // habituelle décide alors : température, Bluetooth, puis profil par défaut.
    // Moment d'application (ProfileMoment) : « Démarrage » seul, un simple retour en READY n'applique rien.
    const when = profMoment(), skipped = when === 'start' && wasOn && !wasReady;
    let manual = state.lastManual && state.profiles.find((x) => x.id === state.lastManual);
    if (manual && state.settings.readyDefault && when !== 'start') {
      trace.push(L('Choix manuel « ', 'Manual choice “') + manual.name + L(' » oublié (option « Revenir au profil par défaut »)', '” forgotten (“Return to the default profile” option)'));
      state.lastManual = null; manual = null;
    }
    const a = state.auto.p;
    const p = state.profiles.find((x) => x.id === a.profileId);
    if (skipped) trace.push(L('Passage en READY : aucun profil appliqué (réglage « Démarrage »)', 'Switch to READY: no profile applied (“Start-up” setting)'));
    else if (manual) {
      trace.push(L('Choix manuel du trajet : « ', 'Manual choice of this trip: “') + manual.name + L(' » réappliqué', '” re-applied'));
      applyProfile(manual, { via: L('choix manuel', 'manual choice') });
    } else if (p && tempDecision(a, c.outside)) {
      if (a.autoExec) { trace.push(L('Température → « ', 'Temperature → “') + p.name + L(' » (exécution directe)', '” (direct)')); applyProfile(p, { via: L('température', 'temperature') }); }
      else {
        trace.push(L('Température → popup de confirmation', 'Temperature → confirmation popup'));
        const sim = activeSim();
        if (sim) sim.showConfirm(p, () => fallbackBtDefault([]));
      }
    } else fallbackBtDefault(trace);
    // Automatisation climatisation : un profil actif qui porte un bloc clim l'emporte.
    const cc = state.auto.c;
    const ap = activeProfile();
    if (cc.on && caps().clim && ap && ap.hvac && ap.hvac.enabled && catOn(ap, 'comfort')) {
      trace.push(L('Automatisation A/C ignorée : le profil « ', 'A/C automation skipped: profile “') + ap.name + L(' » porte sa propre climatisation', '” carries its own climate'));
      cc.evaluated = true;         // le profil a décidé de la climatisation pour ce démarrage
    } else if (cc.on && caps().clim && (cc.trigger === 'start' ? cc.evaluated : cc.trigger === 'once' && cc.fired)) {
      trace.push(L('Automatisation A/C non relancée : décision déjà prise depuis le démarrage (mode « ', 'A/C automation not re-run: decision already taken since start-up (mode “') +
        S('ac_auto_trigger_' + cc.trigger) + L(' »)', '”)'));
    } else if (cc.on && caps().clim) {
      cc.evaluated = true;         // la température du véhicule virtuel est toujours lisible
      let rule = null;
      if (cc.hot.on && c.outside >= cc.hot.thr) rule = 'hot';
      else if (cc.cold.on && c.outside <= cc.cold.thr) rule = 'cold';
      if (rule) {
        const r = cc[rule];
        cc.fired = true;
        Object.assign(c.clim, {
          power: true, ac: true,
          temp: clamp(r.target, c.clim.tMin, c.clim.tMax), fan: clamp(r.fan, c.clim.fMin, c.clim.fMax),
          auto: r.auto
        });
        // Ligne Air (issue #177) : appliquée en dernier ; la lunette arrière est le dégivrage arrière.
        if (r.air != null) {
          const face = !!(r.air & AIR.FACE), feet = !!(r.air & AIR.FEET), ws = !!(r.air & AIR.WS);
          if (!r.auto && (face || feet || ws)) c.clim.air = { face, feet, ws };
          c.clim.defR = !!(r.air & AIR.REAR);
        }
        if (r.recircForce) c.clim.loop = r.recirc;
        setTimeout(() => hud(rule === 'hot'
          ? L('Automatisation A/C : règle « chaud » appliquée', 'A/C automation: “hot” rule applied')
          : L('Automatisation A/C : règle « froid » appliquée', 'A/C automation: “cold” rule applied')), 2700);
      }
    }
    // Profil selon la batterie : réarmé à chaque démarrage, évalué après la chaîne des profils.
    state.auto.b.fired = false;
    batteryAutomation(trace);
    soundFire('ready_on');
    if (state.auto.bri.on && caps().bri) autoBrightness();
    commit();
    emit('ignition', { trace });
    if (state.car.ready) { ruleEvent('ready'); ruleEvent('ready_on'); }
    return trace;
  }

  // ── Vitres électriques : moteur de déplacement ───────────────────────────
  // La position n'est plus affichée (l'app ne la montre plus) : elle sert à l'assistant de calibration.
  const WIN_TRAVEL_MS = 6000;       // course automatique native du conducteur (WindowCommand.AUTO_TRAVEL_MS)
  const winMotion = {};
  let winTimer = null;
  /**
   * Durée d'une course complète, comme PowerWindows : course native pour le conducteur ; pour les
   * autres, la mesure du calibrage par vitre si l'option avancée est allumée, sinon la durée générale.
   */
  function winCourseMs(w, dir) {
    const cal = state.winCal[w];
    if (cal === 'sensor') return WIN_TRAVEL_MS;
    if (state.winCalAdv && cal) return dir > 0 ? cal.down : cal.up;
    return state.winCourse;
  }
  function moveWindow(w, dir) {
    if (!dir) delete winMotion[w]; else winMotion[w] = dir;
    if (!winTimer && Object.keys(winMotion).length) winTimer = setInterval(winTick, 150);
    commit();
  }
  function winTick() {
    Object.keys(winMotion).forEach((w) => {
      const dir = winMotion[w];
      const pos = clamp(car().windows[w] + dir * 100 * 150 / winCourseMs(w, dir), 0, 100);
      car().windows[w] = Math.round(pos * 10) / 10;
      if (pos <= 0 || pos >= 100) delete winMotion[w];
    });
    if (!Object.keys(winMotion).length) { clearInterval(winTimer); winTimer = null; }
    commit();
  }
  const allWindows = (dir) => WINDOWS.forEach((w) => moveWindow(w, dir));
  /** Note du simulateur : dans la maquette on ne voit pas les vitres, on dit donc ce qui part. */
  function winAllNote(dir) {
    const calibrated = state.winCalAdv && WINDOWS.some((w) => state.winCal[w] && state.winCal[w] !== 'sensor');
    return (dir < 0 ? L('Toutes les vitres se ferment', 'All windows are closing') : L('Toutes les vitres s\'ouvrent', 'All windows are opening')) +
      L(' · conducteur : course d\'origine · autres : ', ' · driver: native travel · others: ') +
      (calibrated ? L('durée mesurée, sinon ', 'measured time, otherwise ') : '') + fmtS(state.winCourse) + ' s';
  }
  function winArmed() {
    const a = state.winAuto, c = car();
    const speedOk = a.speedOn && c.maxSpeed >= a.speed;
    const timeOk = a.timeOn && c.readyAt && (Date.now() - c.readyAt) >= a.time * 60000;
    if (a.speedOn && a.timeOn && a.both) return speedOk && timeOk;
    return speedOk || timeOk;
  }

  // ── Sortie du mode READY (porte conducteur ouverte ou extinction, voiture en P) ──
  let leaveTimer = null;
  function leaveCar() {
    const c = car(), k = caps();
    if (!c.ready) return [];
    c.ready = false;
    setTimeout(() => ruleEvent('ready_off'), 0);
    const trace = [L('Sortie de READY', 'Leaving READY')];
    if (!garage()) {
      // Baisse du volume : sur les firmwares sans capteur de porte, c'est ce signal qui sert.
      if (k.door && !k.doorSensor && state.door.on) trace.push(doorDrop());
      soundFire('ready_off');
      const a = state.winAuto;
      if (a.on) {
        if (c.speed > 0) trace.push(L('vitres : voiture pas en P', 'windows: car not in P'));
        else if (!winArmed()) trace.push(L('fermeture des vitres non armée (conditions de roulage non atteintes)', 'window closing not armed (driving conditions not met)'));
        else {
          let left = a.delay;
          trace.push(L('fermeture des vitres dans ', 'windows closing in ') + left + ' s');
          const step = () => {
            if (left <= 0) { leaveTimer = null; allWindows(-1); hud(L('Fermeture automatique : ', 'Auto close: ') + winAllNote(-1)); return; }
            hud((a.beep ? '🔔 ' : '') + L('Vitres : fermeture dans ', 'Windows: closing in ') + left + ' s');
            left -= 1;
            leaveTimer = setTimeout(step, 1000);
          };
          step();
        }
      }
    }
    commit();
    return trace;
  }
  function cancelLeaving(backToReady) {
    const c = car();
    if (leaveTimer) { clearTimeout(leaveTimer); leaveTimer = null; hud(L('Retour en READY : fermeture des vitres annulée', 'Back to READY: window closing cancelled')); }
    if (backToReady && !caps().doorSensor) doorRestore();
    void c;
  }
  /** Média en quittant la voiture : baisse du volume, ou pause — seulement si un média joue. */
  function doorDrop() {
    const c = car(), d = state.door;
    if (d.mode === 'pause') {
      if (!c.media.playing) return L('pause : aucun média ne joue', 'pause: no media playing');
      c.media.playing = false; d.paused = true;
      return L('média mis en pause', 'media paused');
    }
    if (c.prevVolume == null) c.prevVolume = c.volume;
    c.volume = Math.min(c.volume, d.level);
    return L('volume média abaissé à ', 'media volume lowered to ') + c.volume;
  }
  /** Retour : volume rendu, ou lecture reprise si c'est MG4Control qui l'avait mise en pause. */
  function doorRestore() {
    const c = car(), d = state.door;
    let msg = '';
    if (d.paused) { if (d.restore && !c.media.playing) { c.media.playing = true; msg = L('lecture reprise', 'playback resumed'); } d.paused = false; }
    if (c.prevVolume != null) { if (d.restore) { c.volume = c.prevVolume; msg = L('volume restauré à ', 'volume restored to ') + c.volume; } c.prevVolume = null; }
    return msg;
  }

  // ── Sons d'automatisation (SoundAutomation) ───────────────────────────────
  const SOUND_EVENTS = ['app_start', 'ready_on', 'ready_off', 'park', 'drive', 'door', 'profile'];
  /** Fichiers d'exemple de la clé USB : plus de 30 s, un fichier n'est pas proposé. */
  const USB_SOUNDS = [['Bienvenue.mp3', 4.2], ['Carillon.mp3', 2.1], ['Droid.ogg', 3.4], ['Au revoir.m4a', 2.8], ['Klaxon doux.wav', 1.2]];
  /** Un moment, au plus un son ; ignoré tant qu'un son joue (garde-fou de la durée). */
  function soundFire(ev) {
    const sd = state.sound;
    if (!sd.on || garage() || !caps().door) return;
    const now = Date.now();
    if (now < sd.busyUntil) return;
    const p = activeProfile();
    if (sd.profiles && !(p && sd.profiles.includes(p.id))) return;
    const i = sd.slots.findIndex((x) => x.file && x.events.includes(ev));
    if (i < 0) return;
    const sl = sd.slots[i];
    sd.busyUntil = now + sl.dur * 1000;
    setTimeout(() => hud('🔊 ' + S('sound_slot', i + 1) + ' · ' + sl.file + ' · ' + S('sound_event_' + ev) + ' · ' + S(sd.channel === 'media' ? 'sound_channel_media' : 'sound_channel_nav') + ' · ' + S('sound_row_volume', sl.vol)), 60);
  }

  // ── AUTO de la clim (MG4Hardware.setClimateAuto, issue #160) ──────────────
  // La voiture règle la ventilation, le sens de l'air et la recirculation ; « Ce que règle AUTO »
  // garde la vôtre (le sens de l'air, lui, est toujours à la voiture : #314). Sortir d'AUTO remet ceux d'avant, sauf ce qui a été changé entre-temps.
  let avantAuto = null;
  function setClimAuto(on) {
    const cl = car().clim, s = state.settings;
    if (on === cl.auto) return;
    if (on) {
      avantAuto = { air: Object.assign({}, cl.air), loop: cl.loop };
      cl.auto = true;
      cl.air = { face: true, feet: true, ws: false };   // choix de la voiture (exemple)
      if (s.scopeLoop) cl.loop = LOOP.AUTO;
      return;
    }
    cl.auto = false;
    if (avantAuto) { if (avantAuto.air) cl.air = avantAuto.air; if (avantAuto.loop != null) cl.loop = avantAuto.loop; avantAuto = null; }
  }
  /** Un réglage changé pendant l'AUTO reste : il sort de l'instantané. */
  function autoTouched(what) { if (avantAuto) avantAuto[what] = null; }
  /** Choisir un sens de l'air fait sortir la voiture d'AUTO (#314), comme un niveau de ventilation. */
  function setAir(next) { autoTouched('air'); setClimAuto(false); car().clim.air = next; }
  const AUTOVOL_KEY = ['clim_autovol_high', 'clim_autovol_medium', 'clim_autovol_low'];

  // ── Android Auto / CarPlay (ProjectionShortcut) ───────────────────────────
  /** Le téléphone branché décide ; un second appui ramène à l'écran précédent. */
  function projectionToggle() {
    const c = car();
    if (c.projection) { c.projection = null; commit(); hud(L('Retour à l\'écran précédent', 'Back to the previous screen')); return 'projection'; }
    const mac = state.bt.connected[0];
    if (!mac) { toastActive(S('projection_no_phone'), 3000); return ''; }
    const dev = state.bt.devices.find((x) => x.mac === mac);
    c.projection = dev && /iphone/i.test(dev.name) ? 'CarPlay' : 'Android Auto';
    commit();
    return 'projection';
  }

  // ── Raccourcis perso (CustomShortcutRunner) ───────────────────────────────
  const CS_KINDS = ['APP', 'FUNCTION', 'BROADCAST', 'LINK', 'WEBHOOK'];
  const CS_KIND_KEY = { APP: 'custom_kind_app', FUNCTION: 'custom_kind_function', BROADCAST: 'custom_kind_broadcast', LINK: 'custom_kind_link', WEBHOOK: 'custom_kind_webhook' };
  /** Fonctions proposées : raccourcis Android des applications, et celles exposées à MG4Control (convention). */
  const CS_FUNCS = [['Spotify · ' + 'Search', 'custom_tag_shortcut'], ['Waze · Home', 'custom_tag_shortcut'], ['MG4 Dashcam · Event', 'custom_tag_declared']];
  const customTarget = (cs) => ({ APP: cs.app, FUNCTION: cs.fn, BROADCAST: cs.action, LINK: cs.link, WEBHOOK: cs.url }[cs.kind] || '');
  const customName = (id) => { const cs = state.sc.custom.find((x) => x.id === id); return cs ? cs.name : '?'; };
  /** Ce qui empêche d'enregistrer (CustomShortcuts.problem), ou null. */
  function customProblem(cs) {
    if (!(cs.name || '').trim()) return S('custom_problem_name');
    switch (cs.kind) {
      case 'APP': return cs.app ? null : S('custom_problem_target');
      case 'FUNCTION': return cs.fn ? null : S('custom_problem_target');
      case 'BROADCAST':
        if (!(cs.action || '').trim()) return S('custom_problem_action');
        if (/^(android\.|com\.android\.|com\.saicmotor\.|com\.mg4\.control\.)/.test(cs.action.trim())) return S('custom_problem_action_reserved');
        return cs.target ? null : S('custom_problem_target');
      case 'LINK': return /^[a-z][a-z0-9+.-]*:\/\/?./i.test((cs.link || '').trim()) && !/^intent:/i.test(cs.link) ? null : S('custom_problem_link');
      case 'WEBHOOK': return /^https:\/\/[^\s/]+\.[^\s]+/i.test((cs.url || '').trim()) ? null : S('custom_problem_url');
      default: return S('custom_problem_kind');
    }
  }
  /** Message seulement en cas d'échec, sauf le webhook (réponse du serveur) ; la maquette note ce qui part. */
  function visitApp(name, toggle = false) {
    if (toggle && state.appTasks[0] === name) {
      state.appTasks.shift();
      if (!state.appTasks.length) state.appTasks.push('MG Launcher');
    } else state.appTasks = [name, ...state.appTasks.filter((app) => app !== name)];
    return state.appTasks[0];
  }
  /** Valeur proposée : la dernière envoyée ; une heure part de 07:00, minutes par 5. */
  const csAskInit = (cs) => cs.last != null ? cs.last : cs.ask === 'time' ? '07:00' : cs.ask === 'number' ? '21' : '';
  /** {value}, {date} aujourd'hui et {tomorrow} demain (AAAA-MM-JJ) dans l'adresse et le corps. */
  function csFill(t, v) {
    const d = (k) => { const x = new Date(Date.now() + k * 86400000); return x.getFullYear() + '-' + String(x.getMonth() + 1).padStart(2, '0') + '-' + String(x.getDate()).padStart(2, '0'); };
    return String(t || '').split('{value}').join(v).split('{date}').join(d(0)).split('{tomorrow}').join(d(1));
  }
  function runCustom(extra, toggle = true) {
    const cs = extra && state.sc.custom.find((x) => x.id === extra.customId);
    if (!cs) { toastActive(S('custom_missing')); return ''; }
    if (cs.kind === 'APP') visitApp(cs.app, toggle);
    // Valeur demandée (#303) : une fenêtre la demande avant l'envoi ; la dernière est proposée.
    if (cs.kind === 'WEBHOOK' && cs.ask && cs.ask !== 'none') { const s = activeSim(); if (s) { s.ui.dialog = { type: 'csAsk', id: cs.id, v: csAskInit(cs) }; s.render(); } return 'custom'; }
    if (cs.kind === 'WEBHOOK') toastActive(S('custom_webhook_result', cs.name, 200));
    else hud(S('shortcuts_custom_prefix') + ' ' + cs.name + ' → ' + customTarget(cs));
    return 'custom';
  }

  // ── Garde-voiture (PreClimate) : pré-climatisation, mode chien, surveillance ──
  // Simulation accélérée : le décompte avant verrouillage va quatre fois plus vite, une seconde de
  // clim vaut une minute, une seconde d'attente (« À une heure ») dix minutes.
  let pcTimer = null;
  const PC_TICK = 250;
  const PC_DIALOGS = ['pcStopQ', 'pcRuns', 'pcSetTemp'];
  const PC_DAY = 1440;
  const pcMinute = () => { const t = new Date(); return t.getHours() * 60 + t.getMinutes() + t.getSeconds() / 60; };
  const pcClock = (minute) => {
    const m = (Math.round(minute) % PC_DAY + PC_DAY) % PC_DAY;
    return String(Math.floor(m / 60)).padStart(2, '0') + ':' + String(m % 60).padStart(2, '0');
  };
  const pcFirst = (at, now) => at.first ?? (Math.ceil((now + 1) / 5) * 5) % PC_DAY;
  /** La clim reste coupée pendant tout le programme (PreClimateRequest.climateOff). */
  const pcClimOff = (r) => !!r.surv && !r.survClim;
  const pcCanStart = () => car().inPark && car().speed === 0;
  /** Mode camping (2026-11-24, remplace « ∞ ») : sans limite, READY demandé une seule fois au lancement (#194). */
  const PC_INF = 100000;
  /** Délais avant activation du camping (CampingPlan.DELAYS_S). */
  const CAMP_DELAYS = [10, 20, 30, 45, 60, 120, 180, 300, 600];
  const campDelay = (s) => s < 60 ? s + ' s' : clDur(s / 60);
  /** Cycles [début, fin], en minutes depuis le départ (PreClimatePlan) ; le mode chien dure 2 h. */
  function pcPlan(r, now) {
    if (r.mode !== 'at' || r.dog || r.surv) return [[0, r.dog && !r.surv ? 120 : r.camping ? PC_INF : r.dur]];
    const delay = pcFirst(r.at, now) - now, first = delay < 1 ? delay + PC_DAY : delay;
    const out = [];
    for (let i = 0; i < r.at.runs; i++) { const a = first + i * (r.at.run + r.at.pause); out.push([a, a + r.at.run]); }
    return out;
  }
  function pcClim(on) {
    const cl = car().clim, r = state.pc.req;
    if (!on) { cl.power = false; return; }
    // Camping : ses propres réglages (température, AUTO ou ventilation, A/C, recirculation).
    const air = (m) => ({ face: !!(m & AIR.FACE), feet: !!(m & AIR.FEET), ws: !!(m & AIR.WS) });
    if (r.camping) { const k = r.camp; Object.assign(cl, { power: true, ac: k.ac, auto: k.auto, temp: clamp(k.temp, cl.tMin, cl.tMax), fan: clamp(k.fan, cl.fMin, cl.fMax), loop: k.loop, air: air(k.air) }); return; }
    // Avancés (pré-climatisation, chien, surveillance clim allumée) : AUTO ou manuel, sens de l'air, A/C, recirculation choisis.
    if (r.adv) { const k = r.clim; Object.assign(cl, { power: true, ac: k.ac, auto: k.auto, temp: clamp(r.temp, cl.tMin, cl.tMax), fan: clamp(r.fan, cl.fMin, cl.fMax), loop: k.loop, air: air(k.air) }); return; }
    // Le compresseur tourne toujours : refroidir comme réchauffer.
    Object.assign(cl, { power: true, ac: true, auto: false, temp: clamp(r.temp, cl.tMin, cl.tMax), fan: clamp(r.fan, cl.fMin, cl.fMax) });
  }
  function pcStart(r) {
    const cl = car().clim;
    const started = pcMinute();
    // Surveillance : l'application caméra pilotable filme dès « Démarrer » (START), si l'interrupteur est allumé.
    const rec = state.preclim.cam === 'ok' && !!(r.camping ? r.camp.record : r.record);
    // Camping (#194) : hors READY, le décompte attend que la voiture passe une fois en READY.
    const total = r.camping ? r.camp.delay : r.lock;
    state.pc = { req: JSON.parse(JSON.stringify(r)), phase: r.camping && !car().ready ? 'ready' : 'cd', left: total, total, min: 0, plan: pcPlan(r, started), rec,
                 wh: 0, liveMin: 0, soc0: null, events: [], alert: null,
                 snap: { power: cl.power, ac: cl.ac, auto: cl.auto, temp: cl.temp, fan: cl.fan, loop: cl.loop }, hidden: false, wake: Date.now(), started };
    // « À une heure » conserve la clim pendant le décompte et applique le premier état au verrouillage.
    if (pcClimOff(r)) cl.power = false;
    else if (r.mode === 'now') pcClim(true);
    clearInterval(pcTimer); pcTimer = setInterval(pcTick, PC_TICK);
    commit();
  }
  function pcTick() {
    const pc = state.pc, c = car();
    if (!pc) { clearInterval(pcTimer); pcTimer = null; return; }
    if (c.speed > 3) return pcEnd('driving');
    // READY vu : tout repart de cet instant ; READY n'est plus regardé ensuite.
    if (pc.phase === 'ready') { if (c.ready) { pc.phase = 'cd'; pc.left = pc.total; pc.started = pcMinute(); } return commit(); }
    if (pc.phase === 'cd') {
      pc.left -= 1;
      pc.min = (pc.total - pc.left) / 60;
      if (pc.left <= 0) {
        pc.phase = 'live'; c.locked = true; pc.wake = Date.now();
        if (pc.req.mode === 'at') pcClim(pc.plan.some(([a, b]) => pc.min >= a && pc.min < b));
      }
      return commit();
    }
    if (!c.locked) return pcEnd('back');
    if (pcSoc() < (pc.req.camping ? pc.req.camp.soc : pc.req.soc)) return pcEnd('battery');
    const cur = pc.plan.find(([a, b]) => pc.min >= a && pc.min < b);
    const next = pc.plan.find(([a]) => a > pc.min);
    if (!cur && !next) return pcEnd('done');
    const m0 = pc.min;
    pc.min = Math.min(pc.min + (cur ? 1 : 10) * PC_TICK / 1000, cur ? cur[1] : next[0]);
    // Consommation (2026-12-03) : la puissance relevée, intégrée sur le temps simulé.
    if (pc.soc0 == null) pc.soc0 = c.soc;
    pc.wh += pcPowerNum() * (pc.min - m0) / 60; pc.liveMin += pc.min - m0;
    if (pc.min >= pc.plan[pc.plan.length - 1][1]) return pcEnd('done');
    const running = pc.plan.some(([a, b]) => pc.min >= a && pc.min < b);
    if (!pcClimOff(pc.req) && running !== !!cur) pcClim(running);
    commit();
  }
  /** Fin : la clim retrouve toujours ses réglages d'avant ; la voiture ne s'éteint qu'à la fin du programme ou batterie faible. */
  function pcEnd(kind) {
    const pc = state.pc, c = car();
    if (!pc) return;
    clearInterval(pcTimer); pcTimer = null;
    Object.assign(c.clim, pc.snap);
    if (kind === 'done' || kind === 'battery') { c.on = false; c.ready = false; }
    // L'écran se ferme ; un bilan suit (2026-12-03), sauf un décompte annulé ou un programme de moins d'une minute.
    const sum = pc.phase === 'live' && pc.liveMin >= 1 ? { type: 'pcSum', kind, m: pcMode(pc.req), wh: pc.wh, min: pc.liveMin, soc0: pc.soc0, soc1: pcSoc(), events: pc.events,
      from: pcClock(Math.floor(pc.started + pc.total / 60)), to: pcClock(Math.floor(pc.started + pc.min)) } : null;
    state.pc = null;
    const u = (activeSim() || {}).ui;
    if (u && u.dialog && PC_DIALOGS.includes(u.dialog.type)) u.dialog = null;
    if (u && sum) u.dialog = sum;
    commit();
  }
  /** Démonstration : arrêter le programme en cours sans bilan de fin. */
  function pcQuiet() { if (state.pc) { state.pc.phase = 'cd'; pcEnd('cancelled'); } }
  /** La fiche du combiné (ClusterGaugeView.PreClim) : seulement sur les firmwares qui l'affichent. */
  function pcClusterInfo() {
    const pc = state.pc;
    if (!pc || !state.preclim.cluster || !caps().cluster) return null;
    const plan = pc.plan, cur = plan.find(([a, b]) => pc.min >= a && pc.min < b), next = plan.find(([a]) => a > pc.min);
    const left = pc.phase === 'cd' || pc.phase === 'ready' ? null : cur ? cur[1] - pc.min : next ? next[0] - pc.min : 0;
    return { cd: pc.phase === 'cd' ? Math.max(0, Math.ceil(pc.left)) : null, needReady: pc.phase === 'ready', surv: pc.req.surv, survClim: !!pc.req.survClim, dog: pc.req.dog, camp: !!pc.req.camping, running: !!cur, left,
             unl: !!pc.req.camping, ran: pc.min,
             cycle: plan.length > 1 ? [plan.indexOf(cur || next) + 1, plan.length] : null, temp: pc.req.temp, off: pcClock(pc.started + plan[plan.length - 1][1]) };
  }

  // ── Actions des raccourcis (MG4ControlService.executeShortcut) ────────────
  const ACTION_KEY = {
    NONE: 'shortcuts_action_none', ONE_PEDAL: 'shortcuts_action_one_pedal', REGEN_CYCLE: 'shortcuts_action_regen_cycle',
    AEB_CYCLE: 'shortcuts_action_aeb', SOUND_WARNING: 'shortcuts_action_sound', OVERSPEED_ALARM: 'shortcuts_action_overspeed',
    SPEED_LIMIT_TONE: 'shortcuts_action_speed_limit', ADAS_CYCLE: 'shortcuts_action_adas', ENERGY_SAVING_TOGGLE: 'shortcuts_action_energy_saving',
    TSR_TOGGLE: 'shortcuts_action_tsr', ESC_TOGGLE: 'shortcuts_action_esc', DROWSINESS_TOGGLE: 'shortcuts_action_drowsiness',
    DROWSINESS_SEN_CYCLE: 'shortcuts_action_drowsiness_sen', SEAT_HEAT_LEFT_CYCLE: 'shortcuts_action_seat_heat_left',
    SEAT_HEAT_RIGHT_CYCLE: 'shortcuts_action_seat_heat_right', STEERING_HEAT_TOGGLE: 'shortcuts_action_steering_heat',
    HVAC_TOGGLE: 'shortcuts_action_hvac_toggle', HVAC_AC_TOGGLE: 'shortcuts_action_hvac_ac_toggle', HVAC_TEMP_UP: 'shortcuts_action_hvac_temp_up', HVAC_TEMP_DOWN: 'shortcuts_action_hvac_temp_down',
    HVAC_FAN_UP: 'shortcuts_action_hvac_fan_up', HVAC_FAN_DOWN: 'shortcuts_action_hvac_fan_down', DEFROST_FRONT_TOGGLE: 'shortcuts_action_defrost_front',
    DEFROST_REAR_TOGGLE: 'shortcuts_action_defrost_rear', HVAC_RECIRC_CYCLE: 'shortcuts_action_hvac_recirc',
    HVAC_POPUP: 'shortcuts_action_hvac_popup', CHARGE_POPUP: 'shortcuts_action_charge_popup', TYRE_POPUP: 'shortcuts_action_tyre_popup',
    TRACK_MODE: 'shortcuts_action_track_mode', THEME_TOGGLE: 'shortcuts_action_theme_toggle', CLUSTER_NEXT_MODULE: 'shortcuts_action_cluster_next', CLUSTER_PREV_MODULE: 'shortcuts_action_cluster_prev',
    BRIGHTNESS_UP: 'shortcuts_action_brightness_up', BRIGHTNESS_DOWN: 'shortcuts_action_brightness_down',
    AUTO_HIGH_BEAM_TOGGLE: 'shortcuts_action_auto_high_beam', BATTERY_HEAT_TOGGLE: 'shortcuts_action_battery_heat',
    MEDIA_NEXT: 'shortcuts_action_media_next', MEDIA_PREVIOUS: 'shortcuts_action_media_prev', MEDIA_PLAY_PAUSE: 'shortcuts_action_media_play_pause',
    VOLUME_UP: 'shortcuts_action_volume_up', VOLUME_DOWN: 'shortcuts_action_volume_down',
    DRIVE_MODE_CYCLE: 'shortcuts_action_drive_cycle', QUICK_SETTINGS: 'shortcuts_action_quick_settings', RUN_RULE: 'shortcuts_action_run_rule',
    APPLY_PROFILE: 'shortcuts_action_apply_profile', PROFILE_PICKER: 'shortcuts_action_profile_picker',
    PROFILE_CYCLE: 'shortcuts_action_profile_cycle', AUDIO_SOURCE_CYCLE: 'shortcuts_action_audio_cycle',
    OPEN_APP: 'shortcuts_action_open_app', OPEN_CUSTOM_APP: 'shortcuts_action_open_custom_app', ANDROID_SETTINGS: 'shortcuts_action_android_settings', VEHICLE_POWER_OFF: 'shortcuts_action_vehicle_power_off',
    WINDOWS_OPEN_ALL: 'shortcuts_action_windows_open', WINDOWS_CLOSE_ALL: 'shortcuts_action_windows_close',
    WINDOWS_PULSE_OPEN: 'shortcuts_action_windows_pulse_open', WINDOWS_PULSE_CLOSE: 'shortcuts_action_windows_pulse_close',
    HVAC_AUTO_VOLUME_CYCLE: 'shortcuts_action_hvac_autovol', PRE_CLIMATE: 'shortcuts_action_preclim',
    PROJECTION: 'shortcuts_action_projection', CUSTOM: 'shortcuts_action_custom'
  };
  /** Pictogramme de chaque action (ShortcutIcons, 2026-11-26) — [côté, tracé, trait, evenodd] ; généré depuis l'application. */
  const SC_ICONS = {"ic_sym_invert_colors":[24,"M12,4.81L12,19c-3.31,0 -6,-2.63 -6,-5.87c0,-1.56 0.62,-3.03 1.75,-4.14L12,4.81M12,2L6.35,7.56l0,0C4.9,8.99 4,10.96 4,13.13C4,17.48 7.58,21 12,21c4.42,0 8,-3.52 8,-7.87c0,-2.17 -0.9,-4.14 -2.35,-5.57l0,0L12,2z",0,0],"ic_rail_pedal":[24,"M8,4h8a2,2 0,0 1,2 2v12a2,2 0,0 1,-2 2h-8a2,2 0,0 1,-2 -2v-12a2,2 0,0 1,2 -2z M9,8h6 M9,12h6 M9,16h6",1,0],"ic_sym_ac_unit":[24,"M22,11h-4.17l3.24,-3.24 -1.41,-1.42L15,11h-2V9l4.66,-4.66 -1.42,-1.41L13,6.17V2h-2v4.17L7.76,2.93 6.34,4.34 11,9v2H9L4.34,6.34 2.93,7.76 6.17,11H2v2h4.17l-3.24,3.24 1.41,1.42L9,13h2v2l-4.66,4.66 1.42,1.41L11,17.83V22h2v-4.17l3.24,3.24 1.42,-1.41L13,15v-2h2l4.66,4.66 1.41,-1.42L17.83,13H22v-2z",0,0],"ic_sym_air":[24,"M14.5,17c0,1.65 -1.35,3 -3,3s-3,-1.35 -3,-3h2c0,0.55 0.45,1 1,1s1,-0.45 1,-1s-0.45,-1 -1,-1H2v-2h9.5C13.15,14 14.5,15.35 14.5,17zM19,6.5C19,4.57 17.43,3 15.5,3S12,4.57 12,6.5h2C14,5.67 14.67,5 15.5,5S17,5.67 17,6.5S16.33,8 15.5,8H2v2h13.5C17.43,10 19,8.43 19,6.5zM18.5,11H2v2h16.5c0.83,0 1.5,0.67 1.5,1.5S19.33,16 18.5,16v2c1.93,0 3.5,-1.57 3.5,-3.5S20.43,11 18.5,11z",0,0],"ic_sym_airline_seat_recline_normal":[24,"M7.59,5.41c-0.78,-0.78 -0.78,-2.05 0,-2.83s2.05,-0.78 2.83,0 0.78,2.05 0,2.83c-0.79,0.79 -2.05,0.79 -2.83,0zM6,16L6,7L4,7v9c0,2.76 2.24,5 5,5h6v-2L9,19c-1.66,0 -3,-1.34 -3,-3zM20,20.07L14.93,15L11.5,15v-3.68c1.4,1.15 3.6,2.16 5.5,2.16v-2.16c-1.66,0.02 -3.61,-0.87 -4.67,-2.04l-1.4,-1.55c-0.19,-0.21 -0.43,-0.38 -0.69,-0.5 -0.29,-0.14 -0.62,-0.23 -0.96,-0.23h-0.03C8.01,7 7,8.01 7,9.25L7,15c0,1.66 1.34,3 3,3h5.07l3.5,3.5L20,20.07z",0,0],"ic_sym_apps":[24,"M4,8h4L8,4L4,4v4zM10,20h4v-4h-4v4zM4,20h4v-4L4,16v4zM4,14h4v-4L4,10v4zM10,14h4v-4h-4v4zM16,4v4h4L20,4h-4zM10,8h4L14,4h-4v4zM16,14h4v-4h-4v4zM16,20h4v-4h-4v4z",0,0],"ic_sym_autorenew":[24,"M12,6v3l4,-4 -4,-4v3c-4.42,0 -8,3.58 -8,8 0,1.57 0.46,3.03 1.24,4.26L6.7,14.8c-0.45,-0.83 -0.7,-1.79 -0.7,-2.8 0,-3.31 2.69,-6 6,-6zM18.76,7.74L17.3,9.2c0.44,0.84 0.7,1.79 0.7,2.8 0,3.31 -2.69,6 -6,6v-3l-4,4 4,4v-3c4.42,0 8,-3.58 8,-8 0,-1.57 -0.46,-3.03 -1.24,-4.26z",0,0],"ic_sym_battery_saver":[24,"M16,4h-2V2h-4v2H8C7.45,4 7,4.45 7,5v16c0,0.55 0.45,1 1,1h8c0.55,0 1,-0.45 1,-1V5C17,4.45 16.55,4 16,4zM15,14h-2v2h-2v-2H9v-2h2v-2h2v2h2V14z",0,0],"ic_sym_bolt":[24,"M11,21h-1l1,-7H7.5c-0.88,0 -0.33,-0.75 -0.31,-0.78C8.48,10.94 10.42,7.54 13.01,3h1l-1,7h3.51c0.4,0 0.62,0.19 0.4,0.66C12.97,17.55 11,21 11,21z",0,0],"ic_sym_brightness_high":[24,"M20,8.69L20,4h-4.69L12,0.69 8.69,4L4,4v4.69L0.69,12 4,15.31L4,20h4.69L12,23.31 15.31,20L20,20v-4.69L23.31,12 20,8.69zM18,14.48L18,18h-3.52L12,20.48 9.52,18L6,18v-3.52L3.52,12 6,9.52L6,6h3.52L12,3.52 14.48,6L18,6v3.52L20.48,12 18,14.48zM12,6c-3.31,0 -6,2.69 -6,6s2.69,6 6,6 6,-2.69 6,-6 -2.69,-6 -6,-6zM12,16c-2.21,0 -4,-1.79 -4,-4s1.79,-4 4,-4 4,1.79 4,4 -1.79,4 -4,4z M12,12m-2.5,0a2.5,2.5 0,1 1,5 0a2.5,2.5 0,1 1,-5 0",0,0],"ic_sym_brightness_low":[24,"M20,8.69L20,4h-4.69L12,0.69 8.69,4L4,4v4.69L0.69,12 4,15.31L4,20h4.69L12,23.31 15.31,20L20,20v-4.69L23.31,12 20,8.69zM18,14.48L18,18h-3.52L12,20.48 9.52,18L6,18v-3.52L3.52,12 6,9.52L6,6h3.52L12,3.52 14.48,6L18,6v3.52L20.48,12 18,14.48zM12,6c-3.31,0 -6,2.69 -6,6s2.69,6 6,6 6,-2.69 6,-6 -2.69,-6 -6,-6zM12,16c-2.21,0 -4,-1.79 -4,-4s1.79,-4 4,-4 4,1.79 4,4 -1.79,4 -4,4z",0,0],"ic_sym_cancel":[24,"M12,2C6.47,2 2,6.47 2,12s4.47,10 10,10 10,-4.47 10,-10S17.53,2 12,2zM12,20c-4.41,0 -8,-3.59 -8,-8s3.59,-8 8,-8 8,3.59 8,8 -3.59,8 -8,8zM15.59,7L12,10.59 8.41,7 7,8.41 10.59,12 7,15.59 8.41,17 12,13.41 15.59,17 17,15.59 13.41,12 17,8.41z",0,0],"ic_sym_car_crash":[24,"M18,1c-2.76,0 -5,2.24 -5,5s2.24,5 5,5s5,-2.24 5,-5S20.76,1 18,1zM18.5,7h-1V3h1V7zM18.5,8v1h-1V8H18.5zM6,13.5C6,12.67 6.67,12 7.5,12S9,12.67 9,13.5S8.33,15 7.5,15S6,14.33 6,13.5zM19,12.93c0.65,-0.09 1.34,-0.28 2,-0.6h0V19c0,0.55 -0.45,1 -1,1h-1c-0.55,0 -1,-0.45 -1,-1v-1H6v1c0,0.55 -0.45,1 -1,1H4c-0.55,0 -1,-0.45 -1,-1v-8l2.08,-5.99C5.29,4.42 5.84,4 6.5,4l4.79,0C11.1,4.63 11,5.31 11,6H6.85L5.81,9h5.86v0c0.36,0.75 0.84,1.43 1.43,2L5,11v5h14L19,12.93zM17.91,13c-0.89,-0.01 -1.74,-0.19 -2.53,-0.51C15.15,12.76 15,13.11 15,13.5c0,0.83 0.67,1.5 1.5,1.5s1.5,-0.67 1.5,-1.5C18,13.32 17.97,13.16 17.91,13z",0,0],"ic_sym_cast":[24,"M21,3L3,3c-1.1,0 -2,0.9 -2,2v3h2L3,5h18v14h-7v2h7c1.1,0 2,-0.9 2,-2L23,5c0,-1.1 -0.9,-2 -2,-2zM1,18v3h3c0,-1.66 -1.34,-3 -3,-3zM1,14v2c2.76,0 5,2.24 5,5h2c0,-3.87 -3.13,-7 -7,-7zM1,10v2c4.97,0 9,4.03 9,9h2c0,-6.08 -4.93,-11 -11,-11z",0,0],"ic_sym_dark_mode":[24,"M9.37,5.51C9.19,6.15 9.1,6.82 9.1,7.5c0,4.08 3.32,7.4 7.4,7.4c0.68,0 1.35,-0.09 1.99,-0.27C17.45,17.19 14.93,19 12,19c-3.86,0 -7,-3.14 -7,-7C5,9.07 6.81,6.55 9.37,5.51zM12,3c-4.97,0 -9,4.03 -9,9s4.03,9 9,9s9,-4.03 9,-9c0,-0.46 -0.04,-0.92 -0.1,-1.36c-0.98,1.37 -2.58,2.26 -4.4,2.26c-2.98,0 -5.4,-2.42 -5.4,-5.4c0,-1.81 0.89,-3.42 2.26,-4.4C12.92,3.04 12.46,3 12,3L12,3z",0,0],"ic_sym_device_thermostat":[24,"M15,13V5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v8c-1.21,0.91 -2,2.37 -2,4c0,2.76 2.24,5 5,5s5,-2.24 5,-5C17,15.37 16.21,13.91 15,13zM11,11V5c0,-0.55 0.45,-1 1,-1s1,0.45 1,1v1h-1v1h1v1v1h-1v1h1v1H11z",0,0],"ic_sym_directions_car":[24,"M18.92,6.01C18.72,5.42 18.16,5 17.5,5h-11c-0.66,0 -1.21,0.42 -1.42,1.01L3,12v8c0,0.55 0.45,1 1,1h1c0.55,0 1,-0.45 1,-1v-1h12v1c0,0.55 0.45,1 1,1h1c0.55,0 1,-0.45 1,-1v-8l-2.08,-5.99zM6.85,7h10.29l1.08,3.11H5.77L6.85,7zM19,17H5v-5h14v5z M7.5,14.5m-1.5,0a1.5,1.5 0,1 1,3 0a1.5,1.5 0,1 1,-3 0 M16.5,14.5m-1.5,0a1.5,1.5 0,1 1,3 0a1.5,1.5 0,1 1,-3 0",0,0],"ic_sym_equalizer":[24,"M10,20h4L14,4h-4v16zM4,20h4v-8L4,12v8zM16,9v11h4L20,9h-4z",0,0],"ic_sym_ev_station":[24,"M19.77,7.23l0.01,-0.01 -3.72,-3.72L15,4.56l2.11,2.11c-0.94,0.36 -1.61,1.26 -1.61,2.33 0,1.38 1.12,2.5 2.5,2.5 0.36,0 0.69,-0.08 1,-0.21v7.21c0,0.55 -0.45,1 -1,1s-1,-0.45 -1,-1L17,14c0,-1.1 -0.9,-2 -2,-2h-1L14,5c0,-1.1 -0.9,-2 -2,-2L6,3c-1.1,0 -2,0.9 -2,2v16h10v-7.5h1.5v5c0,1.38 1.12,2.5 2.5,2.5s2.5,-1.12 2.5,-2.5L20.5,9c0,-0.69 -0.28,-1.32 -0.73,-1.77zM12,11v8L6,19L6,5h6v6zM18,10c-0.55,0 -1,-0.45 -1,-1s0.45,-1 1,-1 1,0.45 1,1 -0.45,1 -1,1zM10,6l-4,7.5h2L8,18l4,-7h-2z",0,0],"ic_sym_garage":[24,"M20,2H4C2.9,2 2,2.9 2,4v16c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V4C22,2.9 21.1,2 20,2zM20,20H4V4h16V20z M9,13m-1,0a1,1 0,1 1,2 0a1,1 0,1 1,-2 0 M15,13m-1,0a1,1 0,1 1,2 0a1,1 0,1 1,-2 0 M5.78,18.5h0.44C6.65,18.5 7,18.14 7,17.69V16.5h10v1.19c0,0.45 0.34,0.81 0.78,0.81h0.44c0.43,0 0.78,-0.36 0.78,-0.81v-6.5c-0.82,-2.46 -1.34,-4.03 -1.56,-4.69c-0.05,-0.16 -0.12,-0.29 -0.19,-0.4c-0.02,-0.02 -0.03,-0.04 -0.05,-0.07c-0.38,-0.52 -0.92,-0.53 -0.92,-0.53H7.72c0,0 -0.54,0.01 -0.92,0.54C6.78,6.06 6.77,6.08 6.75,6.1C6.68,6.21 6.61,6.34 6.56,6.5C6.34,7.16 5.82,8.72 5,11.19v6.5C5,18.14 5.35,18.5 5.78,18.5zM8.33,7.5h7.34l0.23,0.69l0.43,1.31H7.67L8.33,7.5zM7,11.51V11.5h10v0.01v2.99H7V11.51z",0,0],"ic_sym_highlight":[24,"M6,14l3,3v5h6v-5l3,-3L18,9L6,9v5zM8,11h8v2.17l-3,3L13,20h-2v-3.83l-3,-3L8,11zM11,2h2v3h-2zM3.502,5.874L4.916,4.46l2.122,2.12 -1.414,1.415zM16.96,6.582l2.123,-2.12 1.413,1.416 -2.123,2.12z",0,0],"ic_sym_home":[24,"M12,5.69l5,4.5V18h-2v-6H9v6H7v-7.81l5,-4.5M12,3L2,12h3v8h6v-6h2v6h6v-8h3L12,3z",0,0],"ic_sym_hvac":[24,"M19,3H5C3.9,3 3,3.9 3,5v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V5C21,3.9 20.1,3 19,3zM19,19H5V5h14V19z M12,18c3.31,0 6,-2.69 6,-6s-2.69,-6 -6,-6s-6,2.69 -6,6S8.69,18 12,18zM15.44,10c0.26,0.45 0.44,0.96 0.51,1.5h-7.9c0.07,-0.54 0.24,-1.05 0.51,-1.5H15.44zM15.95,12.5c-0.07,0.54 -0.24,1.05 -0.51,1.5H8.56c-0.26,-0.45 -0.44,-0.96 -0.51,-1.5H15.95zM9.38,15h5.24c-0.7,0.61 -1.61,1 -2.62,1S10.09,15.61 9.38,15zM14.62,9H9.38c0.7,-0.61 1.61,-1 2.62,-1S13.91,8.39 14.62,9z",0,0],"ic_sym_local_fire_department":[24,"M19.48,12.35c-1.57,-4.08 -7.16,-4.3 -5.81,-10.23c0.1,-0.44 -0.37,-0.78 -0.75,-0.55C9.29,3.71 6.68,8 8.87,13.62c0.18,0.46 -0.36,0.89 -0.75,0.59c-1.81,-1.37 -2,-3.34 -1.84,-4.75c0.06,-0.52 -0.62,-0.77 -0.91,-0.34C4.69,10.16 4,11.84 4,14.37c0.38,5.6 5.11,7.32 6.81,7.54c2.43,0.31 5.06,-0.14 6.95,-1.87C19.84,18.11 20.6,15.03 19.48,12.35zM10.2,17.38c1.44,-0.35 2.18,-1.39 2.38,-2.31c0.33,-1.43 -0.96,-2.83 -0.09,-5.09c0.33,1.87 3.27,3.04 3.27,5.08C15.84,17.59 13.1,19.76 10.2,17.38z",0,0],"ic_sym_notifications":[24,"M12,22c1.1,0 2,-0.9 2,-2h-4c0,1.1 0.9,2 2,2zM18,16v-5c0,-3.07 -1.63,-5.64 -4.5,-6.32L13.5,4c0,-0.83 -0.67,-1.5 -1.5,-1.5s-1.5,0.67 -1.5,1.5v0.68C7.64,5.36 6,7.92 6,11v5l-2,2v1h16v-1l-2,-2zM16,17L8,17v-6c0,-2.48 1.51,-4.5 4,-4.5s4,2.02 4,4.5v6z",0,0],"ic_sym_people":[24,"M9,13.75c-2.34,0 -7,1.17 -7,3.5L2,19h14v-1.75c0,-2.33 -4.66,-3.5 -7,-3.5zM4.34,17c0.84,-0.58 2.87,-1.25 4.66,-1.25s3.82,0.67 4.66,1.25L4.34,17zM9,12c1.93,0 3.5,-1.57 3.5,-3.5S10.93,5 9,5 5.5,6.57 5.5,8.5 7.07,12 9,12zM9,7c0.83,0 1.5,0.67 1.5,1.5S9.83,10 9,10s-1.5,-0.67 -1.5,-1.5S8.17,7 9,7zM16.04,13.81c1.16,0.84 1.96,1.96 1.96,3.44L18,19h4v-1.75c0,-2.02 -3.5,-3.17 -5.96,-3.44zM15,12c1.93,0 3.5,-1.57 3.5,-3.5S16.93,5 15,5c-0.54,0 -1.04,0.13 -1.5,0.35 0.63,0.89 1,1.98 1,3.15s-0.37,2.26 -1,3.15c0.46,0.22 0.96,0.35 1.5,0.35z",0,0],"ic_sym_person":[24,"M12,6c1.1,0 2,0.9 2,2s-0.9,2 -2,2 -2,-0.9 -2,-2 0.9,-2 2,-2m0,10c2.7,0 5.8,1.29 6,2L6,18c0.23,-0.72 3.31,-2 6,-2m0,-12C9.79,4 8,5.79 8,8s1.79,4 4,4 4,-1.79 4,-4 -1.79,-4 -4,-4zM12,14c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z",0,0],"ic_sym_play_arrow":[24,"M10,8.64L15.27,12 10,15.36V8.64M8,5v14l11,-7L8,5z",0,0],"ic_sym_play_circle":[24,"M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10s10,-4.48 10,-10S17.52,2 12,2zM12,20c-4.41,0 -8,-3.59 -8,-8s3.59,-8 8,-8s8,3.59 8,8S16.41,20 12,20zM9.5,16.5l7,-4.5l-7,-4.5V16.5z",0,0],"ic_sym_power_settings_new":[24,"M13,3h-2v10h2L13,3zM17.83,5.17l-1.42,1.42C17.99,7.86 19,9.81 19,12c0,3.87 -3.13,7 -7,7s-7,-3.13 -7,-7c0,-2.19 1.01,-4.14 2.58,-5.42L6.17,5.17C4.23,6.82 3,9.26 3,12c0,4.97 4.03,9 9,9s9,-4.03 9,-9c0,-2.74 -1.23,-5.18 -3.17,-6.83z",0,0],"ic_sym_radio":[24,"M20,6L8.3,6l8.26,-3.34L15.88,1 3.24,6.15C2.51,6.43 2,7.17 2,8v12c0,1.1 0.89,2 2,2h16c1.11,0 2,-0.9 2,-2L22,8c0,-1.11 -0.89,-2 -2,-2zM20,8v3h-2L18,9h-2v2L4,11L4,8h16zM4,20v-7h16v7L4,20z M8,16.48m-2.5,0a2.5,2.5 0,1 1,5 0a2.5,2.5 0,1 1,-5 0",0,0],"ic_sym_repeat":[24,"M7,7h10v3l4,-4 -4,-4v3L5,5v6h2L7,7zM17,17L7,17v-3l-4,4 4,4v-3h12v-6h-2v4z",0,0],"ic_sym_security":[24,"M12,1L3,5v6c0,5.55 3.84,10.74 9,12 5.16,-1.26 9,-6.45 9,-12L21,5l-9,-4zM12,11.99h7c-0.53,4.12 -3.28,7.79 -7,8.94L12,12L5,12L5,6.3l7,-3.11v8.8z",0,0],"ic_sym_settings":[24,"M19.43,12.98c0.04,-0.32 0.07,-0.64 0.07,-0.98 0,-0.34 -0.03,-0.66 -0.07,-0.98l2.11,-1.65c0.19,-0.15 0.24,-0.42 0.12,-0.64l-2,-3.46c-0.09,-0.16 -0.26,-0.25 -0.44,-0.25 -0.06,0 -0.12,0.01 -0.17,0.03l-2.49,1c-0.52,-0.4 -1.08,-0.73 -1.69,-0.98l-0.38,-2.65C14.46,2.18 14.25,2 14,2h-4c-0.25,0 -0.46,0.18 -0.49,0.42l-0.38,2.65c-0.61,0.25 -1.17,0.59 -1.69,0.98l-2.49,-1c-0.06,-0.02 -0.12,-0.03 -0.18,-0.03 -0.17,0 -0.34,0.09 -0.43,0.25l-2,3.46c-0.13,0.22 -0.07,0.49 0.12,0.64l2.11,1.65c-0.04,0.32 -0.07,0.65 -0.07,0.98 0,0.33 0.03,0.66 0.07,0.98l-2.11,1.65c-0.19,0.15 -0.24,0.42 -0.12,0.64l2,3.46c0.09,0.16 0.26,0.25 0.44,0.25 0.06,0 0.12,-0.01 0.17,-0.03l2.49,-1c0.52,0.4 1.08,0.73 1.69,0.98l0.38,2.65c0.03,0.24 0.24,0.42 0.49,0.42h4c0.25,0 0.46,-0.18 0.49,-0.42l0.38,-2.65c0.61,-0.25 1.17,-0.59 1.69,-0.98l2.49,1c0.06,0.02 0.12,0.03 0.18,0.03 0.17,0 0.34,-0.09 0.43,-0.25l2,-3.46c0.12,-0.22 0.07,-0.49 -0.12,-0.64l-2.11,-1.65zM17.45,11.27c0.04,0.31 0.05,0.52 0.05,0.73 0,0.21 -0.02,0.43 -0.05,0.73l-0.14,1.13 0.89,0.7 1.08,0.84 -0.7,1.21 -1.27,-0.51 -1.04,-0.42 -0.9,0.68c-0.43,0.32 -0.84,0.56 -1.25,0.73l-1.06,0.43 -0.16,1.13 -0.2,1.35h-1.4l-0.19,-1.35 -0.16,-1.13 -1.06,-0.43c-0.43,-0.18 -0.83,-0.41 -1.23,-0.71l-0.91,-0.7 -1.06,0.43 -1.27,0.51 -0.7,-1.21 1.08,-0.84 0.89,-0.7 -0.14,-1.13c-0.03,-0.31 -0.05,-0.54 -0.05,-0.74s0.02,-0.43 0.05,-0.73l0.14,-1.13 -0.89,-0.7 -1.08,-0.84 0.7,-1.21 1.27,0.51 1.04,0.42 0.9,-0.68c0.43,-0.32 0.84,-0.56 1.25,-0.73l1.06,-0.43 0.16,-1.13 0.2,-1.35h1.39l0.19,1.35 0.16,1.13 1.06,0.43c0.43,0.18 0.83,0.41 1.23,0.71l0.91,0.7 1.06,-0.43 1.27,-0.51 0.7,1.21 -1.07,0.85 -0.89,0.7 0.14,1.13zM12,8c-2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4 -1.79,-4 -4,-4zM12,14c-1.1,0 -2,-0.9 -2,-2s0.9,-2 2,-2 2,0.9 2,2 -0.9,2 -2,2z",0,0],"ic_sym_skip_next":[24,"M6,18l8.5,-6L6,6v12zM8,9.86L11.03,12 8,14.14L8,9.86zM16,6h2v12h-2z",0,0],"ic_sym_skip_previous":[24,"M6,6h2v12L6,18zM9.5,12l8.5,6L18,6l-8.5,6zM16,14.14L12.97,12 16,9.86v4.28z",0,0],"ic_sym_speed":[24,"M20.38,8.57l-1.23,1.85a8,8 0,0 1,-0.22 7.58H5.07A8,8 0,0 1,15.58 6.85l1.85,-1.23A10,10 0,0 0,3.35 19a2,2 0,0 0,1.72 1h13.85a2,2 0,0 0,1.74 -1,10 10,0 0,0 -0.27,-10.44z M10.59,15.41a2,2 0,0 0,2.83 0l5.66,-8.49 -8.49,5.66a2,2 0,0 0,0 2.83z",0,0],"ic_sym_sports_motorsports":[24,"M21.96,11.22C21.57,7.01 17.76,4 13.56,4c-0.19,0 -0.38,0.01 -0.57,0.02C2,4.74 2,17.2 2,17.2V18c0,1.1 0.9,2 2,2h10C18.67,20 22.41,15.99 21.96,11.22zM5.26,11.56c0.57,-1.29 1.28,-2.35 2.14,-3.19l3.62,1.53c0.6,0.25 0.98,0.83 0.98,1.48c0,0.89 -0.72,1.61 -1.61,1.61H4.72C4.87,12.53 5.04,12.05 5.26,11.56zM18.44,16.04C17.3,17.29 15.68,18 14,18H4v-0.8c0,-0.02 0.01,-0.92 0.24,-2.2h6.15c1.99,0 3.61,-1.62 3.61,-3.61c0,-1.45 -0.87,-2.76 -2.2,-3.32L9.3,7.01c1.1,-0.57 2.37,-0.9 3.82,-0.99C13.27,6 13.42,6 13.56,6c3.31,0 6.13,2.37 6.41,5.41C20.13,13.13 19.59,14.77 18.44,16.04z",0,0],"ic_sym_arrow_downward":[24,"M20,12l-1.41,-1.41L13,16.17V4h-2v12.17l-5.58,-5.59L4,12l8,8 8,-8z",0,0],"ic_sym_arrow_upward":[24,"M4,12l1.41,1.41L11,7.83V20h2V7.83l5.58,5.59L20,12l-8,-8 -8,8z",0,0],"ic_sym_sync":[24,"M12,4L12,1L8,5l4,4L12,6c3.31,0 6,2.69 6,6 0,1.01 -0.25,1.97 -0.7,2.8l1.46,1.46C19.54,15.03 20,13.57 20,12c0,-4.42 -3.58,-8 -8,-8zM12,18c-3.31,0 -6,-2.69 -6,-6 0,-1.01 0.25,-1.97 0.7,-2.8L5.24,7.74C4.46,8.97 4,10.43 4,12c0,4.42 3.58,8 8,8v3l4,-4 -4,-4v3z",0,0],"ic_sym_tire_repair":[24,"M19,8c-0.55,0 -1,-0.45 -1,-1c0,-0.28 0.11,-0.53 0.29,-0.71c0.4,-0.4 2.46,-1.04 2.46,-1.04s-0.64,2.06 -1.04,2.46C19.53,7.89 19.28,8 19,8zM20,13v5c0,1.65 -1.35,3 -3,3s-3,-1.35 -3,-3v-2c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1v3c0,1.1 -0.9,2 -2,2H4c-1.1,0 -2,-0.9 -2,-2V5c0,-1.1 0.9,-2 2,-2h6c1.1,0 2,0.9 2,2v8.17c0.31,-0.11 0.65,-0.17 1,-0.17c1.65,0 3,1.35 3,3v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1v-5h-1l0,-1.42c-1.77,-0.77 -3,-2.53 -3,-4.58c0,-2.76 2.24,-5 5,-5s5,2.24 5,5c0,2.05 -1.23,3.81 -3,4.58L21,13H20zM22,7c0,-1.66 -1.34,-3 -3,-3s-3,1.34 -3,3s1.34,3 3,3S22,8.66 22,7zM10,7L8,9V6.17L9.17,5H4.83L6,6.17V9L4,7v2.17l2,2V14l-2,-2v2.17l2,2V19l-2,-2v2h6v-2l-2,2v-2.83l2,-2V12l-2,2v-2.83l2,-2V7z",0,0],"ic_sym_tune":[24,"M3,17v2h6v-2L3,17zM3,5v2h10L13,5L3,5zM13,21v-2h8v-2h-8v-2h-2v6h2zM7,9v2L3,11v2h4v2h2L9,9L7,9zM21,13v-2L11,11v2h10zM15,9h2L17,7h4L21,5h-4L17,3h-2v6z",0,0],"ic_sym_visibility":[24,"M12,6c3.79,0 7.17,2.13 8.82,5.5C19.17,14.87 15.79,17 12,17s-7.17,-2.13 -8.82,-5.5C4.83,8.13 8.21,6 12,6m0,-2C7,4 2.73,7.11 1,11.5 2.73,15.89 7,19 12,19s9.27,-3.11 11,-7.5C21.27,7.11 17,4 12,4zM12,9c1.38,0 2.5,1.12 2.5,2.5S13.38,14 12,14s-2.5,-1.12 -2.5,-2.5S10.62,9 12,9m0,-2c-2.48,0 -4.5,2.02 -4.5,4.5S9.52,16 12,16s4.5,-2.02 4.5,-4.5S14.48,7 12,7z",0,0],"ic_sym_volume_down":[24,"M16,7.97v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02 0,-1.77 -1.02,-3.29 -2.5,-4.03zM5,9v6h4l5,5L14,4L9,9L5,9zM12,8.83v6.34L9.83,13L7,13v-2h2.83L12,8.83z",0,0],"ic_sym_volume_up":[24,"M3,9v6h4l5,5L12,4L7,9L3,9zM10,8.83v6.34L7.83,13L5,13v-2h2.83L10,8.83zM16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02zM14,3.23v2.06c2.89,0.86 5,3.54 5,6.71s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77 0,-4.28 -2.99,-7.86 -7,-8.77z",0,0],"ic_sym_warning":[24,"M1,21h22L12,2 1,21zM13,18h-2v-2h2v2zM13,14h-2v-4h2v4z",0,0],"ic_sym_waves":[24,"M17,16.99c-1.35,0 -2.2,0.42 -2.95,0.8 -0.65,0.33 -1.18,0.6 -2.05,0.6 -0.9,0 -1.4,-0.25 -2.05,-0.6 -0.75,-0.38 -1.57,-0.8 -2.95,-0.8s-2.2,0.42 -2.95,0.8c-0.65,0.33 -1.17,0.6 -2.05,0.6v1.95c1.35,0 2.2,-0.42 2.95,-0.8 0.65,-0.33 1.17,-0.6 2.05,-0.6s1.4,0.25 2.05,0.6c0.75,0.38 1.57,0.8 2.95,0.8s2.2,-0.42 2.95,-0.8c0.65,-0.33 1.18,-0.6 2.05,-0.6 0.9,0 1.4,0.25 2.05,0.6 0.75,0.38 1.58,0.8 2.95,0.8v-1.95c-0.9,0 -1.4,-0.25 -2.05,-0.6 -0.75,-0.38 -1.6,-0.8 -2.95,-0.8zM17,12.54c-1.35,0 -2.2,0.43 -2.95,0.8 -0.65,0.32 -1.18,0.6 -2.05,0.6 -0.9,0 -1.4,-0.25 -2.05,-0.6 -0.75,-0.38 -1.57,-0.8 -2.95,-0.8s-2.2,0.43 -2.95,0.8c-0.65,0.32 -1.17,0.6 -2.05,0.6v1.95c1.35,0 2.2,-0.43 2.95,-0.8 0.65,-0.35 1.15,-0.6 2.05,-0.6s1.4,0.25 2.05,0.6c0.75,0.38 1.57,0.8 2.95,0.8s2.2,-0.43 2.95,-0.8c0.65,-0.35 1.15,-0.6 2.05,-0.6s1.4,0.25 2.05,0.6c0.75,0.38 1.58,0.8 2.95,0.8v-1.95c-0.9,0 -1.4,-0.25 -2.05,-0.6 -0.75,-0.38 -1.6,-0.8 -2.95,-0.8zM19.95,4.46c-0.75,-0.38 -1.58,-0.8 -2.95,-0.8s-2.2,0.42 -2.95,0.8c-0.65,0.32 -1.18,0.6 -2.05,0.6 -0.9,0 -1.4,-0.25 -2.05,-0.6 -0.75,-0.37 -1.57,-0.8 -2.95,-0.8s-2.2,0.42 -2.95,0.8c-0.65,0.33 -1.17,0.6 -2.05,0.6v1.93c1.35,0 2.2,-0.43 2.95,-0.8 0.65,-0.33 1.17,-0.6 2.05,-0.6s1.4,0.25 2.05,0.6c0.75,0.38 1.57,0.8 2.95,0.8s2.2,-0.43 2.95,-0.8c0.65,-0.32 1.18,-0.6 2.05,-0.6 0.9,0 1.4,0.25 2.05,0.6 0.75,0.38 1.58,0.8 2.95,0.8L22,5.04c-0.9,0 -1.4,-0.25 -2.05,-0.58zM17,8.09c-1.35,0 -2.2,0.43 -2.95,0.8 -0.65,0.35 -1.15,0.6 -2.05,0.6s-1.4,-0.25 -2.05,-0.6c-0.75,-0.38 -1.57,-0.8 -2.95,-0.8s-2.2,0.43 -2.95,0.8c-0.65,0.35 -1.15,0.6 -2.05,0.6v1.95c1.35,0 2.2,-0.43 2.95,-0.8 0.65,-0.32 1.18,-0.6 2.05,-0.6s1.4,0.25 2.05,0.6c0.75,0.38 1.57,0.8 2.95,0.8s2.2,-0.43 2.95,-0.8c0.65,-0.32 1.18,-0.6 2.05,-0.6 0.9,0 1.4,0.25 2.05,0.6 0.75,0.38 1.58,0.8 2.95,0.8L22,9.49c-0.9,0 -1.4,-0.25 -2.05,-0.6 -0.75,-0.38 -1.6,-0.8 -2.95,-0.8z",0,0],"ic_sym_whatshot":[24,"M11.57,13.16c-1.36,0.28 -2.17,1.16 -2.17,2.41 0,1.34 1.11,2.42 2.49,2.42 2.05,0 3.71,-1.66 3.71,-3.71 0,-1.07 -0.15,-2.12 -0.46,-3.12 -0.79,1.07 -2.2,1.72 -3.57,2zM13.5,0.67s0.74,2.65 0.74,4.8c0,2.06 -1.35,3.73 -3.41,3.73 -2.07,0 -3.63,-1.67 -3.63,-3.73l0.03,-0.36C5.21,7.51 4,10.62 4,14c0,4.42 3.58,8 8,8s8,-3.58 8,-8C20,8.61 17.41,3.8 13.5,0.67zM12,20c-3.31,0 -6,-2.69 -6,-6 0,-1.53 0.3,-3.04 0.86,-4.43 1.01,1.01 2.41,1.63 3.97,1.63 2.66,0 4.75,-1.83 5.28,-4.43C17.34,8.97 18,11.44 18,14c0,3.31 -2.69,6 -6,6z",0,0],"ic_window_down":[960,"M480,616L240,376L296,320L480,504L664,320L720,376L480,616Z",0,0],"ic_window_up":[960,"M480,432L296,616L240,560L480,320L720,560L664,616L480,432Z",0,0]};
  const SC_ICON = {"NONE":"ic_sym_cancel","THEME_TOGGLE":"ic_sym_invert_colors","ONE_PEDAL":"ic_rail_pedal","REGEN_CYCLE":"ic_sym_autorenew","DRIVE_MODE_CYCLE":"ic_sym_speed","AEB_CYCLE":"ic_sym_car_crash","SOUND_WARNING":"ic_sym_notifications","OVERSPEED_ALARM":"ic_sym_warning","SPEED_LIMIT_TONE":"ic_sym_notifications","ADAS_CYCLE":"ic_sym_directions_car","ENERGY_SAVING_TOGGLE":"ic_sym_battery_saver","TSR_TOGGLE":"ic_sym_visibility","ESC_TOGGLE":"ic_sym_security","DROWSINESS_TOGGLE":"ic_sym_dark_mode","DROWSINESS_SEN_CYCLE":"ic_sym_equalizer","SEAT_HEAT_LEFT_CYCLE":"ic_sym_airline_seat_recline_normal","SEAT_HEAT_RIGHT_CYCLE":"ic_sym_airline_seat_recline_normal","STEERING_HEAT_TOGGLE":"ic_sym_whatshot","HVAC_TOGGLE":"ic_sym_hvac","HVAC_POPUP":"ic_sym_hvac","HVAC_AC_TOGGLE":"ic_sym_ac_unit","HVAC_TEMP_UP":"ic_sym_device_thermostat","HVAC_TEMP_DOWN":"ic_sym_device_thermostat","HVAC_FAN_UP":"ic_sym_air","HVAC_FAN_DOWN":"ic_sym_air","HVAC_AUTO_VOLUME_CYCLE":"ic_sym_air","DEFROST_FRONT_TOGGLE":"ic_sym_waves","DEFROST_REAR_TOGGLE":"ic_sym_waves","HVAC_RECIRC_CYCLE":"ic_sym_sync","AUTO_HIGH_BEAM_TOGGLE":"ic_sym_highlight","BATTERY_HEAT_TOGGLE":"ic_sym_local_fire_department","BRIGHTNESS_UP":"ic_sym_brightness_high","BRIGHTNESS_DOWN":"ic_sym_brightness_low","MEDIA_NEXT":"ic_sym_skip_next","MEDIA_PREVIOUS":"ic_sym_skip_previous","MEDIA_PLAY_PAUSE":"ic_sym_play_arrow","VOLUME_UP":"ic_sym_volume_up","VOLUME_DOWN":"ic_sym_volume_down","WINDOWS_OPEN_ALL":"ic_window_down","WINDOWS_PULSE_OPEN":"ic_window_down","WINDOWS_CLOSE_ALL":"ic_window_up","WINDOWS_PULSE_CLOSE":"ic_window_up","APPLY_PROFILE":"ic_sym_person","PROFILE_PICKER":"ic_sym_people","PROFILE_CYCLE":"ic_sym_repeat","AUDIO_SOURCE_CYCLE":"ic_sym_radio","CHARGE_POPUP":"ic_sym_ev_station","TYRE_POPUP":"ic_sym_tire_repair","CLUSTER_NEXT_MODULE":"ic_sym_arrow_downward","CLUSTER_PREV_MODULE":"ic_sym_arrow_upward","QUICK_SETTINGS":"ic_sym_tune","PRE_CLIMATE":"ic_sym_garage","PROJECTION":"ic_sym_cast","TRACK_MODE":"ic_sym_sports_motorsports","OPEN_APP":"ic_sym_home","OPEN_CUSTOM_APP":"ic_sym_apps","ANDROID_SETTINGS":"ic_sym_settings","CUSTOM":"ic_sym_bolt","RUN_RULE":"ic_sym_play_circle","VEHICLE_POWER_OFF":"ic_sym_power_settings_new"};
  const SC_ICON_ELSE = null;
  const scIcoSvg = (a) => { const i = SC_ICONS[SC_ICON[a] || SC_ICON_ELSE]; if (!i) return '';
    return '<svg class="ico" viewBox="0 0 ' + i[0] + ' ' + i[0] + '" aria-hidden="true"><path d="' + i[1] + '"' + (i[2] ? ' fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"' : ' fill="currentColor"') +
      (i[3] ? ' fill-rule="evenodd"' : '') + '/></svg>'; };
  const REGEN_SELECTABLE = ['LOW', 'MEDIUM', 'HIGH', 'ADAPTIVE', 'ONE_PEDAL'];
  /** Pictogrammes des tuiles « Cycle sources » (ic_source_*.xml). */
  const SRC_ICON = Object.fromEntries(Object.entries({
    RADIO: 'M3.24,6.15C2.51,6.43 2,7.17 2,8v12c0,1.1 0.89,2 2,2h16c1.11,0 2,-0.9 2,-2V8c0,-1.11 -0.89,-2 -2,-2H8.3l8.26,-3.34L15.88,1 3.24,6.15zM7,20c-1.66,0 -3,-1.34 -3,-3s1.34,-3 3,-3 3,1.34 3,3 -1.34,3 -3,3zM20,12h-2v-2h-2v2H4V8h16v4z',
    BLUETOOTH: 'M17.71,7.71L12,2h-1v7.59L6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 11,14.41V22h1l5.71,-5.71 -4.3,-4.29 4.3,-4.29zM13,5.83l1.88,1.88L13,9.59V5.83zM14.88,16.29L13,18.17v-3.76l1.88,1.88z',
    USB: 'M15,7v4h1v2h-3V5h2l-3,-4 -3,4h2v8H8v-2.07c0.7,-0.37 1.2,-1.08 1.2,-1.93 0,-1.21 -0.99,-2.2 -2.2,-2.2 -1.21,0 -2.2,0.99 -2.2,2.2 0,0.85 0.5,1.56 1.2,1.93V13c0,1.11 0.89,2 2,2h3v3.05c-0.71,0.37 -1.2,1.1 -1.2,1.95 0,1.22 0.99,2.2 2.2,2.2 1.21,0 2.2,-0.98 2.2,-2.2 0,-0.85 -0.49,-1.58 -1.2,-1.95V15h3c1.11,0 2,-0.89 2,-2v-2h1V7h-4z',
    ONLINE: 'M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM11,19.93c-3.95,-0.49 -7,-3.85 -7,-7.93 0,-0.62 0.08,-1.21 0.21,-1.79L9,15v1c0,1.1 0.9,2 2,2v1.93zM17.9,17.39c-0.26,-0.81 -1,-1.39 -1.9,-1.39h-1v-3c0,-0.55 -0.45,-1 -1,-1L8,12v-2h2c0.55,0 1,-0.45 1,-1L11,7h2c1.1,0 2,-0.9 2,-2v-0.41c2.93,1.19 5,4.06 5,7.41 0,2.08 -0.8,3.97 -2.1,5.39z',
    PROJECTION: 'M16,1L8,1C6.34,1 5,2.34 5,4v16c0,1.66 1.34,3 3,3h8c1.66,0 3,-1.34 3,-3L19,4c0,-1.66 -1.34,-3 -3,-3zM14,21h-4v-1h4v1zM17.25,18L6.75,18L6.75,4h10.5v14z'
  }).map(([k, d]) => [k, '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="' + d + '"/></svg>']));
  const regenOrder = () => (state.sc.regenCycle && state.sc.regenCycle.length >= 2 ? state.sc.regenCycle : REGEN_CYCLE);
  /** Cycle de profils en vigueur (ProfileCycle.resolve) : profils supprimés retirés ; sans réglage, tous les profils. */
  const profileOrder = () => {
    const ids = state.profiles.map((p) => p.id);
    const kept = (state.sc.profileCycle || []).filter((id) => ids.includes(id));
    return kept.length ? kept : ids;
  };
  // Profil visé par le raccourci « Cycle de profils », tant qu'il attend d'être appliqué (ProfileCycleShortcut).
  let cycleTarget = null, cycleTimer = null;
  // ── Cycle de sources audio (AudioSourceCycle) ──
  const AUDIO_SOURCES = ['RADIO', 'BLUETOOTH', 'USB', 'ONLINE', 'PROJECTION'];
  const AUDIO_LABEL = { RADIO: 'audio_source_radio', BLUETOOTH: 'audio_source_bluetooth', USB: 'audio_source_usb', ONLINE: 'audio_source_online', PROJECTION: 'audio_source_projection' };
  /** Sources proposées (AudioSourceCycle.offertes) : la musique en ligne n'existe pas sur les A9. */
  const audioOffered = () => (caps().a9 ? AUDIO_SOURCES.filter((x) => x !== 'ONLINE') : AUDIO_SOURCES);
  /** Cycle en vigueur (AudioSourceCycle.resolve) : moins de deux sources proposées → radio puis Bluetooth. */
  const audioOrder = () => {
    const kept = (state.sc.audioCycle || []).filter((x) => audioOffered().includes(x));
    return kept.length >= 2 ? kept : ['RADIO', 'BLUETOOTH'];
  };
  // Source visée par le raccourci, tant qu'elle attend (AudioSourceCycleShortcut).
  let audioTarget = null, audioTimer = null;
  /** Liste des actions proposées, filtrée par firmware (ShortcutsFragment.baseActionItems). */
  function availableActions() {
    const k = caps();
    const a = ['NONE', 'ONE_PEDAL', 'REGEN_CYCLE', 'DRIVE_MODE_CYCLE'];
    if (k.known) a.push('AEB_CYCLE');
    if (k.vsm && !k.s132) a.push('SOUND_WARNING');
    if (k.twoAlerts && k.known) a.push('OVERSPEED_ALARM', 'SPEED_LIMIT_TONE');
    if (k.known) a.push('ADAS_CYCLE', 'ENERGY_SAVING_TOGGLE', 'TSR_TOGGLE');
    if (k.esc) a.push('ESC_TOGGLE', 'DROWSINESS_TOGGLE', 'DROWSINESS_SEN_CYCLE');
    a.push('SEAT_HEAT_LEFT_CYCLE', 'SEAT_HEAT_RIGHT_CYCLE', 'STEERING_HEAT_TOGGLE');
    if (k.clim) a.push('HVAC_TOGGLE', 'HVAC_AC_TOGGLE', 'HVAC_TEMP_UP', 'HVAC_TEMP_DOWN', 'HVAC_FAN_UP', 'HVAC_FAN_DOWN', 'DEFROST_FRONT_TOGGLE', 'DEFROST_REAR_TOGGLE', 'HVAC_RECIRC_CYCLE', 'HVAC_POPUP', 'HVAC_AUTO_VOLUME_CYCLE');
    if (k.bri) a.push('BRIGHTNESS_UP', 'BRIGHTNESS_DOWN');
    if (k.beam) a.push('AUTO_HIGH_BEAM_TOGGLE');
    if (k.batHeat) a.push('BATTERY_HEAT_TOGGLE');
    a.push('MEDIA_NEXT', 'MEDIA_PREVIOUS', 'MEDIA_PLAY_PAUSE', 'VOLUME_UP', 'VOLUME_DOWN',
      'WINDOWS_OPEN_ALL', 'WINDOWS_CLOSE_ALL', 'WINDOWS_PULSE_OPEN', 'WINDOWS_PULSE_CLOSE', 'APPLY_PROFILE', 'PROFILE_PICKER', 'PROFILE_CYCLE', 'AUDIO_SOURCE_CYCLE', 'CHARGE_POPUP', 'TYRE_POPUP', 'OPEN_APP', 'OPEN_CUSTOM_APP', 'ANDROID_SETTINGS');
    if (k.cluster) a.push('CLUSTER_NEXT_MODULE', 'CLUSTER_PREV_MODULE');
    if (k.track) a.push('TRACK_MODE');
    a.push('THEME_TOGGLE');   // le thème de MG4Control : rien dans la voiture, aucun filtre
    if (k.known && k.clim) a.push('PRE_CLIMATE');
    if (k.known) a.push('QUICK_SETTINGS');
    a.push('PROJECTION', 'CUSTOM', 'RUN_RULE');
    if (k.power) a.push('VEHICLE_POWER_OFF');
    return a;
  }
  /** Boutons du volant : pas les modules de l'écran conducteur, que change le joystick droit (ShortcutAction.onWheel). */
  const wheelActions = () => availableActions().filter((a) => a !== 'CLUSTER_NEXT_MODULE' && a !== 'CLUSTER_PREV_MODULE');
  const onOff = (b) => (b ? 'ON' : 'OFF');
  const adasLabel = (i) => S(['adas_off', 'adas_limiteur_short', 'adas_auto', 'adas_acc', caps().fifth][i] || 'adas_off');
  const regenName = (l) => S({ OFF: 'regen_off', LOW: 'regen_low', MEDIUM: 'regen_medium', HIGH: 'regen_high', ADAPTIVE: 'regen_adaptive', ONE_PEDAL: 'regen_one_pedal' }[l]);
  const levelName = (n) => (n ? S('climate_level_' + n) : S('climate_off'));
  /** Sièges sans niveaux : allumé = 3, éteint = 0 (SeatHeat.shown). */
  const seatShown = (n) => (n && caps().seatOnOff ? 3 : n);
  const seatNext = (n) => (caps().seatOnOff ? (n ? 0 : 3) : (n + 3) % 4);
  const seatOpts = () => (caps().seatOnOff ? [0, 3] : [0, 1, 2, 3]);
  const seatTile = (n) => (n && caps().seatOnOff ? S('climate_on') : levelName(n));
  /** Niveau d'un siège chauffant en mots (AndroidRuleWords.seatLevel, 2026-11-24) : Arrêt, Faible, Moyen, Fort. */
  const seatWord = (n) => n && caps().seatOnOff ? S('climate_on') : S(['rule_seat_off', 'rule_level_low', 'rule_level_medium', 'rule_level_high'][n] || 'rule_seat_off');
  const sensName = (n) => S(['sens_low', 'sens_medium', 'sens_high'][n - 1] || 'sens_medium');
  const loopName = (n) => S(['clim_loop_inner', 'clim_loop_outside', 'clim_loop_auto'][n]);

  /**
   * Exécute une action de raccourci. `extra` porte l'application ou le profil cible.
   * Les actions historiques basculent un état mémorisé ; les plus récentes relisent le
   * véhicule à chaque appui (« lue puis écrite »).
   */
  function runAction(action, extra, fromRule = false) {
    const c = car(), sc = state.sc, k = caps();
    const flip = () => { const v = !sc.toggles[action]; sc.toggles[action] = v; return v; };
    let msg = '';
    switch (action) {
      case 'NONE': return '';
      case 'ONE_PEDAL': {
        const v = c.regen !== 'ONE_PEDAL';   // état lu sur le véhicule
        // Second appui : « Comme avant » (défaut) = la voiture remet le niveau d'avant ; sinon le niveau choisi.
        const fixe = ['LOW', 'MEDIUM', 'HIGH', 'ADAPTIVE'].includes(sc.fallback) ? sc.fallback : null;
        const lvl = v ? 'ONE_PEDAL' : fixe || (c.regenPrev && c.regenPrev !== 'ONE_PEDAL' ? c.regenPrev : 'MEDIUM');
        if (!gateOk()) return '';
        if (c.driveMode === 'SNOW') { msg = L('Régénération indisponible en mode SNOW', 'Regeneration unavailable in SNOW mode'); break; }
        putRegen(c, lvl); msg = S('drive_section_regen') + ' → ' + regenName(lvl); break;
      }
      case 'REGEN_CYCLE': {
        // Repart du niveau LU sur le véhicule ; hors séquence → premier cran.
        const order = regenOrder();
        const idx = order.indexOf(c.regen);
        // Depuis One Pedal hors du cycle : le cran le plus fort du cycle (#310), pas Regen 1.
        const strong = c.regen === 'ONE_PEDAL' ? ['HIGH', 'MEDIUM', 'LOW'].find((x) => order.includes(x)) : null;
        const next = idx < 0 ? strong || order[0] : order[(idx + 1) % order.length];
        if (c.driveMode === 'SNOW' || (c.energy && next !== 'ONE_PEDAL')) { msg = L('Régénération indisponible (SNOW / Éco. énergie)', 'Regeneration unavailable (SNOW / energy saving)'); break; }
        if (W.regen(next)) msg = S('drive_section_regen') + ' → ' + regenName(next); break;
      }
      case 'WINDOWS_OPEN_ALL': allWindows(1); msg = S('shortcuts_action_windows_open'); break;
      case 'WINDOWS_CLOSE_ALL': allWindows(-1); msg = S('shortcuts_action_windows_close'); break;
      // Impulsion (#282) : les quatre vitres bougent un court instant, depuis leur position.
      case 'WINDOWS_PULSE_OPEN': case 'WINDOWS_PULSE_CLOSE': msg = S(ACTION_KEY[action]) + ' · ' + fmtS(state.winPulse) + ' s'; break;
      case 'AEB_CYCLE': { const v = flip(); const m = v ? sc.aebA : sc.aebB; if (W.aebMode(m)) msg = S('aeb_card_title') + ' → ' + (m === 1 ? S('adas_aeb_alarm') : S('adas_aeb_alarm_brake')); break; }
      case 'SOUND_WARNING': { const v = !c.sound; if (W.bool('sound', v)) msg = S('adas_sound_warning') + ' → ' + onOff(v); break; }
      case 'OVERSPEED_ALARM': { const v = !c.overspeed; if (W.bool('overspeed', v)) msg = S('adas_overspeed_alarm') + ' → ' + onOff(v); break; }
      case 'SPEED_LIMIT_TONE': { const v = !c.speedTone; if (W.bool('speedTone', v)) msg = S('adas_speed_limit_tone') + ' → ' + onOff(v); break; }
      case 'ADAS_CYCLE': { const v = flip(); const m = v ? sc.adasA : sc.adasB; if (W.adas(m)) msg = 'ADAS → ' + adasLabel(m); break; }
      case 'ENERGY_SAVING_TOGGLE': { const v = !c.energy; if (c.driveMode === 'SNOW') { msg = L('Indisponible en mode SNOW', 'Unavailable in SNOW mode'); break; } if (W.energy(v)) msg = S('drive_energy_saving') + ' → ' + onOff(v); break; }
      case 'TSR_TOGGLE': { const v = !c.tsr; if (W.tsr(v)) msg = S('adas_tsr') + ' → ' + onOff(v); break; }
      case 'ESC_TOGGLE': { const v = !c.esc; if (W.esc(v)) msg = 'ESC → ' + onOff(v) + (v ? '' : L(' (anticollision avant coupée aussi)', ' (forward collision also off)')); break; }
      case 'DROWSINESS_TOGGLE': { const v = !c.dms; if (W.bool('dms', v)) msg = S('safety_drowsiness') + ' → ' + onOff(v); break; }
      case 'DROWSINESS_SEN_CYCLE': { const v = c.dmsSen % 3 + 1; if (W.dmsSen(v)) msg = S('safety_drowsiness_sensitivity') + ' → ' + sensName(v); break; }
      case 'SEAT_HEAT_LEFT_CYCLE': if (!k.heatSeat) { msg = L('Sans effet : pas de sièges chauffants sur cette voiture', 'No effect: no heated seats on this car'); break; }
        c.seatL = seatNext(c.seatL); msg = S('climate_seat_left') + ' → ' + seatWord(c.seatL); break;   // un cran descend : Off → 3 → 2 → 1 → Off
      case 'SEAT_HEAT_RIGHT_CYCLE': if (!k.heatSeat) { msg = L('Sans effet : pas de sièges chauffants sur cette voiture', 'No effect: no heated seats on this car'); break; }
        c.seatR = seatNext(c.seatR); msg = S('climate_seat_right') + ' → ' + seatWord(c.seatR); break;
      case 'STEERING_HEAT_TOGGLE': if (!k.heatWheel) { msg = L('Sans effet : pas de volant chauffant sur cette voiture', 'No effect: no heated steering wheel on this car'); break; }
        c.steering = !c.steering; msg = S('climate_steering_heat') + ' → ' + onOff(c.steering); break;
      case 'HVAC_TOGGLE': c.clim.power = !c.clim.power; msg = S('clim_card_title') + ' → ' + onOff(c.clim.power); break;
      case 'HVAC_AC_TOGGLE': c.clim.ac = !c.clim.ac; msg = S('clim_ac') + ' → ' + onOff(c.clim.ac); break;
      case 'AUTO_HIGH_BEAM_TOGGLE': c.highBeam = !c.highBeam; msg = S('lighting_auto_high_beam') + ' → ' + onOff(c.highBeam); break;
      case 'BATTERY_HEAT_TOGGLE': c.batHeat = !c.batHeat; msg = S('batheat_section') + ' → ' + onOff(c.batHeat); break;
      case 'HVAC_TEMP_UP': case 'HVAC_TEMP_DOWN':
        acAfterTemp(c.clim.ac);
        c.clim.temp = clamp(c.clim.temp + (action === 'HVAC_TEMP_UP' ? 1 : -1), c.clim.tMin, c.clim.tMax); msg = S('clim_temperature') + ' → ' + tempTxt(c.clim.temp, c.clim, (t) => t + ' °C'); break;
      case 'HVAC_FAN_UP': case 'HVAC_FAN_DOWN':
        // Clim éteinte : « plus » la rallume, et la voiture reprend son cran ou AUTO d'avant
        // l'arrêt ; « moins » ne fait rien.
        if (!c.clim.power) {
          if (action === 'HVAC_FAN_DOWN') { msg = L('Clim éteinte : rien à faire', 'Climate off: nothing to do'); break; }
          c.clim.power = true;
          msg = S('clim_fan') + ' → ' + (c.clim.auto ? S('clim_auto').toUpperCase() : c.clim.fan) + L(' (état d\'avant l\'arrêt)', ' (state before switch-off)'); break;
        }
        setClimAuto(false);   // un niveau réglé à la main fait sortir d'AUTO
        c.clim.fan = clamp(c.clim.fan + (action === 'HVAC_FAN_UP' ? 1 : -1), c.clim.fMin, c.clim.fMax); msg = S('clim_fan') + ' → ' + c.clim.fan; break;
      case 'DEFROST_FRONT_TOGGLE': c.clim.defF = !c.clim.defF; msg = S('ac_auto_def_front') + ' → ' + onOff(c.clim.defF); break;
      case 'DEFROST_REAR_TOGGLE': c.clim.defR = !c.clim.defR; msg = S('ac_auto_def_rear') + ' → ' + onOff(c.clim.defR); break;
      case 'HVAC_AUTO_VOLUME_CYCLE':
        // Faible → Moyen → Fort → Faible… (0 = fort, 1 = moyen, 2 = faible, comme la voiture).
        c.clim.autoVol = (c.clim.autoVol + 2) % 3; msg = S('clim_section_autovol') + ' → ' + S(AUTOVOL_KEY[c.clim.autoVol]); break;
      case 'HVAC_RECIRC_CYCLE': autoTouched('loop'); c.clim.loop = (c.clim.loop + 1) % 3; msg = S('clim_section_loop') + ' → ' + loopName(c.clim.loop); break;
      case 'BRIGHTNESS_UP': case 'BRIGHTNESS_DOWN':
        // « − » ne remonte jamais un écran déjà sous le plancher (réglé ailleurs plus bas).
        c.brightness = action === 'BRIGHTNESS_DOWN' && c.brightness <= briMin() ? c.brightness : clamp(c.brightness + (action === 'BRIGHTNESS_UP' ? 10 : -10), briMin(), 100); msg = S('overlay_brightness_title') + ' → ' + c.brightness + ' %'; break;
      case 'MEDIA_NEXT': c.media.track++; msg = '⏭ ' + S('shortcuts_action_media_next'); break;
      case 'MEDIA_PREVIOUS': c.media.track = Math.max(1, c.media.track - 1); msg = '⏮ ' + S('shortcuts_action_media_prev'); break;
      case 'MEDIA_PLAY_PAUSE': c.media.playing = !c.media.playing; msg = (c.media.playing ? '▶ ' : '⏸ ') + S('shortcuts_action_media_play_pause'); break;
      case 'VOLUME_UP': case 'VOLUME_DOWN': {
        // Le son en cours, comme la touche de la voiture : la voix du GPS pendant une annonce, sinon le média.
        const f = c.navPrompt ? 'navVol' : 'volume';
        c[f] = clamp(c[f] + (action === 'VOLUME_UP' ? 1 : -1), 0, c.volMax); volPill(c[f]);
        msg = (c.navPrompt ? L('Volume de la navigation → ', 'Navigation volume → ') : L('Volume média → ', 'Media volume → ')) + c[f]; break;
      }
      case 'APPLY_PROFILE': {
        const p = extra && state.profiles.find((x) => x.id === extra.profileId);
        if (!p) { hud(L('Profil introuvable : rien n\x27est appliqué', 'Profile not found: nothing is applied')); return ''; }
        applyProfile(p, { manual: true }); return 'profile';
      }
      case 'PROFILE_CYCLE': {
        // Verrou de vitesse : rien ne bouge, ni le profil visé ni le profil actif ; c'est lui qui affiche son message.
        if (!gateOk()) return '';
        const order = profileOrder();
        if (!order.length) { toastActive(S('shortcuts_no_profiles')); return ''; }
        // Repart du profil VISÉ tant qu'il n'est pas appliqué, sinon du profil actif ; hors cycle → le premier.
        const i = order.indexOf(cycleTarget || state.activeProfileId);
        const id = i < 0 ? order[0] : order[(i + 1) % order.length];
        cycleTarget = id;
        toastActive(S('profile_cycle_target', state.profiles.find((x) => x.id === id).name));
        // Appliqué une seconde après le DERNIER appui : deux appuis rapprochés sautent un profil.
        clearTimeout(cycleTimer);
        cycleTimer = setTimeout(() => {
          cycleTarget = null;
          const p = state.profiles.find((x) => x.id === id);
          if (p) applyProfile(p, { manual: true, cycle: true });
        }, 1000);
        return 'profile';
      }
      case 'AUDIO_SOURCE_CYCLE': {
        // Repart de la source VISÉE tant qu'elle attend, sinon de la DERNIÈRE CHOISIE par le raccourci
        // (jamais de celle qui joue) ; hors cycle → la première. Disponibilité non vérifiée, par choix.
        const order = audioOrder();
        const i = order.indexOf(audioTarget || sc.audioLast);
        const src = i < 0 ? order[0] : order[(i + 1) % order.length];
        audioTarget = src;
        toastActive(S('audio_cycle_target', S(AUDIO_LABEL[src])));
        // Une seconde après le DERNIER appui : « lecture » à la source visée, rien n'est mis en pause.
        clearTimeout(audioTimer);
        audioTimer = setTimeout(() => { audioTarget = null; sc.audioLast = src; c.media.source = src; c.media.playing = true; commit(); }, 1000);
        return 'audio';
      }
      case 'PROFILE_PICKER': { const s = activeSim(); if (s) s.togglePicker(); return 'picker'; }
      case 'HVAC_POPUP': { const s = activeSim(); if (s) s.toggleHvacPopup(); return 'hvac'; }
      case 'CHARGE_POPUP': { const s = activeSim(); if (s) s.toggleChargePopup(); return 'charge'; }
      case 'TYRE_POPUP': { const s = activeSim(); if (s) s.toggleTyrePopup(); return 'tyre'; }
      case 'TRACK_MODE': msg = L('Application au premier plan : ', 'Foreground app: ') + visitApp('Track mode', !fromRule); break;
      case 'CLUSTER_NEXT_MODULE': case 'CLUSTER_PREV_MODULE': msg = clStep(action === 'CLUSTER_NEXT_MODULE' ? 1 : -1); break;
      case 'OPEN_APP': {
        const s = activeSim(), wasClosed = s?.ui.screen === 'closed';
        if (wasClosed) s.go(state.settings.defaultScreen);
        msg = L('Application au premier plan : ', 'Foreground app: ') + visitApp('MG4Control', !fromRule && !wasClosed); break;
      }
      case 'OPEN_CUSTOM_APP': msg = L('Application au premier plan : ', 'Foreground app: ') + visitApp(extra?.app || '?', !fromRule); break;
      case 'ANDROID_SETTINGS': msg = L('Simulation : sur la voiture, l\'écran des paramètres Android s\'ouvre', 'Simulation: in the car, the Android settings screen opens'); break;
      case 'VEHICLE_POWER_OFF': { const s = activeSim(); if (s) s.askPowerOff(); return 'power'; }
      case 'PRE_CLIMATE': { const s = activeSim(); if (s) s.togglePreclim(); return 'preclim'; }
      case 'PROJECTION': return projectionToggle();
      case 'DRIVE_MODE_CYCLE': {
        // Cycle des modes (#207) : repart du mode LU ; hors cycle ou illisible → le premier. Permis en roulant.
        const order = driveOrder(), i = order.indexOf(c.driveMode), m = i < 0 ? order[0] : order[(i + 1) % order.length];
        c.driveMode = m; msg = S('drive_section_mode') + ' → ' + driveName(m); break;
      }
      case 'THEME_TOGGLE': {
        // Thème de MG4Control (ThemeToggle) : l'inverse de ce qui est affiché ; depuis Auto, le réglage devient fixe.
        const nx = appTheme() === 'dark' ? 'light' : 'dark';
        state.settings.theme = nx;
        msg = S('settings_theme') + ' → ' + S(nx === 'light' ? 'floating_value_theme_light' : 'floating_value_theme_dark'); break;
      }
      case 'QUICK_SETTINGS': { const s = activeSim(); if (s) s.toggleQuick(); return 'quick'; }
      case 'RUN_RULE': {
        const r = extra && state.rules.list.find((x) => x.id === extra.ruleId);
        if (!r) { hud(S('rule_none_to_pick')); return ''; }
        if (!rulesOn()) { hud(S('rule_engine_switch') + ' : OFF'); return ''; }
        runRule(r, S('rule_trg_manual')); return 'rule';
      }
      case 'CUSTOM': { const result = runCustom(extra, !fromRule); commit(); return result; }
      default: return '';
    }
    commit();
    if (msg) hud(msg);
    return msg;
  }

  // ── Touches du volant : raccourcis classiques et avancés ─────────────────
  const LONG_MS = 500, DOUBLE_MS = 300;
  const keyRt = {};         // état par touche
  const keyListeners = new Set();
  function emit(type, data) { keyListeners.forEach((f) => f(type, data)); }
  const isStar = (code) => code === 17 || code === 286 || code === 18;
  const starSlot = (code) => (code === 17 ? 'btn1' : 'btn2');
  const advActive = () => state.sc.advOn && state.sc.advService && !garage();
  /** Raccourci avancé pour (touche, appui) : d'abord celui du profil actif, puis « Tous les profils ». */
  function advFor(code, press) {
    const list = state.sc.adv.filter((x) => x.key === code && x.press === press);
    return list.find((x) => x.scope && x.scope === state.activeProfileId) || list.find((x) => !x.scope);
  }
  /** Touche interceptée seulement si elle porte une action pour le profil actif (AdvancedShortcuts.isClaimedNow). */
  function claimed(code) {
    if (!advActive()) return false;
    return ['single', 'long', 'double'].some((p) => advFor(code, p));
  }

  function fire(code, press, path) {
    let action = 'NONE', extra = null;
    if (path === 'adv') { const a = advFor(code, press); if (a) { action = a.action; extra = a; } }
    else if (path === 'classic') { const slot = starSlot(code) + '_' + press; action = state.sc.map[slot] || 'NONE'; extra = state.sc.extra[slot]; }
    // Un appui court sans action n'est pas perdu : il est rendu au système (fonction d'origine).
    if (path === 'adv' && action === 'NONE' && press === 'single') { emit('fire', { code, press, path: 'replay', action: null }); return; }
    emit('fire', { code, press, path, action, scope: extra && extra.scope });
    if (action !== 'NONE') runAction(action, extra);
  }

  const JOYSTICK = { 297: 'up', 298: 'down', 299: 'left', 300: 'right', 301: 'ok' };
  /**
   * Joystick dans un pop-up ouvert (KeyCaptureService, issue #137). Si la touche porte, en appui
   * long, le raccourci qui ouvre ce pop-up : relâchée avant le seuil, elle navigue — au
   * relâchement ; tenue jusqu'au seuil, elle referme le pop-up SANS naviguer (au pop-up HVAC,
   * naviguer d'abord aurait changé un réglage). Sinon elle navigue tout de suite.
   */
  function popupKey(code, action, nav, close) {
    const a = advActive() && advFor(code, 'long');
    if (!a || a.action !== action) { keyRt[code] = { capture: true }; nav(); return; }
    const rt = keyRt[code] = { capture: true, pending: nav };
    rt.closeTimer = setTimeout(() => {
      rt.pending = null;
      emit('fire', { code, press: 'long', path: 'adv', action, scope: a.scope });
      close();
    }, LONG_MS);
  }
  // Raccourci de secours (Réglages › Avancé) : clic central du joystick droit tenu 5 s → MG4Control,
  // Mode Garage compris. La touche n'est pas prise : elle suit son chemin habituel.
  let rescueT = null;
  function rescue() {
    const s = activeSim();
    if (s) { s.ui.overlay = null; s.ui.dialog = null; s.go(state.settings.defaultScreen); }
    // En mode Garage, MG4Control propose d'en sortir (GarageRescueDialog, 2026-12-07).
    if (s && garage()) { s.ui.dialog = { type: 'garageRescue' }; s.render(); }
    hud(L('Raccourci de secours : MG4Control ouvert', 'Emergency shortcut: MG4Control opened'));
  }
  function keyDown(code) {
    if (code === 301) { clearTimeout(rescueT); if (state.settings.rescue && state.sc.advService) rescueT = setTimeout(rescue, 5000); }
    const rec = instances.find((i) => i.ui.adv.rec);
    if (rec) { rec.captureKey(code); emit('capture', { code }); keyRt[code] = { capture: true }; return; }
    // Sélecteur de profils ouvert → le joystick droit y navigue (service d'accessibilité requis).
    const picker = instances.find((i) => i.ui.overlay && i.ui.overlay.type === 'picker');
    if (picker && JOYSTICK[code] && state.sc.advService && !garage()) {
      popupKey(code, 'PROFILE_PICKER', () => { picker.navigate(JOYSTICK[code]); emit('nav', { code, dir: JOYSTICK[code] }); }, () => picker.togglePicker());
      return;
    }
    // Bandeau de confirmation affiché → le joystick y choisit entre NON et OUI (même condition).
    const confirm = instances.find((i) => i.ui.overlay && i.ui.overlay.type === 'confirm');
    if (confirm && JOYSTICK[code] && state.sc.advService && !garage()) {
      keyRt[code] = { capture: true };
      confirm.confirmKey(JOYSTICK[code]);
      emit('nav', { code, dir: JOYSTICK[code], popup: 'confirm' });
      return;
    }
    // Pop-up HVAC ouvert → le joystick y règle directement la clim (même condition).
    const hvac = instances.find((i) => i.ui.overlay && i.ui.overlay.type === 'hvac');
    if (hvac && JOYSTICK[code] && state.sc.advService && !garage()) {
      // Centre TENU 1 s : le débit en AUTO avance d'un cran, sans toucher à AUTO (issue #178) ;
      // relâché avant, la bascule AUTO.
      if (code === 301) {
        const rt = keyRt[code] = { capture: true, pending: () => { hvac.hvacKey('ok'); emit('nav', { code, dir: 'ok', popup: 'hvac' }); } };
        rt.closeTimer = setTimeout(() => { rt.pending = null; hvac.hvacVolStep(); }, 1000);
        return;
      }
      popupKey(code, 'HVAC_POPUP', () => { hvac.hvacKey(JOYSTICK[code]); emit('nav', { code, dir: JOYSTICK[code], popup: 'hvac' }); }, () => hvac.toggleHvacPopup());
      return;
    }
    // Joystick sur l'écran conducteur (ClusterJoystick.leftToCar) : ses quatre directions sont à la voiture, même avec
    // un raccourci ; le clic central va au module s'il a une action, sinon au raccourci.
    const toCar = state.joyCluster && JOYSTICK[code] && (code !== 301 || clHasPress());
    const path = toCar ? 'launcher' : claimed(code) ? 'adv' : (isStar(code) && state.sc.enabled && !garage() ? 'classic' : 'launcher');
    const rt = keyRt[code] = Object.assign(keyRt[code] || {}, { t0: performance.now(), path, longFired: false, dblFired: false, capture: false });
    emit('down', { code, path });
    if (path === 'adv') {
      if (rt.window) {
        clearTimeout(rt.window); rt.window = null;
        if (advFor(code, 'double')) { rt.dblFired = true; fire(code, 'double', path); return; }
        fire(code, 'single', path);   // double disparu entre-temps : le premier appui se conclut en simple
      }
      if (advFor(code, 'long')) rt.longTimer = setTimeout(() => { rt.longTimer = null; rt.longFired = true; fire(code, 'long', path); }, LONG_MS);
    } else if (path === 'classic') {
      rt.longTimer = setTimeout(() => { rt.longTimer = null; rt.longFired = true; fire(code, 'long', path); }, LONG_MS);
    }
  }
  function keyUp(code) {
    if (code === 301) clearTimeout(rescueT);
    const rt = keyRt[code];
    if (!rt) return;
    if (rt.capture) {
      rt.capture = false;
      // Relâchée avant le seuil : ce n'était pas le raccourci du pop-up, c'était un déplacement.
      if (rt.pending) { clearTimeout(rt.closeTimer); const nav = rt.pending; rt.pending = null; nav(); }
      return;
    }
    if (rt.longTimer) { clearTimeout(rt.longTimer); rt.longTimer = null; }
    const held = Math.round(performance.now() - rt.t0);
    emit('up', { code, path: rt.path, held });
    // Joystick sur l'écran conducteur : la touche est seulement observée, et un appui long ne compte pas.
    if (rt.path === 'launcher' && code === 301) {
      const msg = clPress(held >= LONG_MS);
      if (msg) { hud(msg); emit('cluster', { code, name: msg }); commit(); return; }
    }
    if (rt.path === 'launcher' && held < LONG_MS) {
      const msg = clJoystick(code);
      if (msg) { hud(msg); emit('cluster', { code, name: msg }); commit(); return; }
    }
    if (rt.path === 'launcher') { emit('fire', { code, press: held >= LONG_MS ? 'long' : 'single', path: 'launcher', action: null }); return; }
    if (rt.dblFired || rt.longFired) return;
    if (rt.path === 'classic') { fire(code, 'single', 'classic'); return; }
    // Raccourci avancé : attendre la fenêtre du double appui si la touche en porte un.
    // (Un appui maintenu sans appui long configuré se conclut, lui aussi, en appui simple.)
    if (!advFor(code, 'double')) { fire(code, 'single', 'adv'); return; }
    emit('window', { code });
    rt.window = setTimeout(() => { rt.window = null; fire(code, 'single', 'adv'); }, DOUBLE_MS);
  }

  // ── API externe (ExternalApiReceiver) ────────────────────────────────────
  const API_DIRECT = { ONE_PEDAL: 'ONE_PEDAL', ENERGY_SAVING_TOGGLE: 'ENERGY_SAVING_TOGGLE', PROFILE_PICKER: 'PROFILE_PICKER', OPEN_APP: 'OPEN_APP' };
  const API_FORBIDDEN = ['VEHICLE_POWER_OFF', 'ADAS_CYCLE', 'AEB_CYCLE', 'TSR_TOGGLE', 'OVERSPEED_ALARM', 'SPEED_LIMIT_TONE', 'SOUND_WARNING'];
  const CYCLABLE = ['seat_heat_left', 'seat_heat_right', 'steering_heat', 'hvac_power', 'ac', 'hvac_auto', 'hvac_temp', 'hvac_fan', 'hvac_recirc', 'defrost_front', 'defrost_rear'];

  function apiExec(cmd) {
    const log = (ok, t) => ({ ok, text: 'MG4_API  ' + t });
    if (!state.settings.api) return log(false, 'REFUS ' + cmd.intent + ' : API externe désactivée (Réglages → Réglages avancés)');
    if (garage() && cmd.type !== 'read') return log(false, 'REFUS ' + cmd.intent + ' : Mode Garage actif');
    const findProfile = (name) => state.profiles.find((p) => p.name.toLowerCase() === String(name || '').trim().toLowerCase() || p.id === name);
    if (cmd.type === 'direct') {
      const a = API_DIRECT[cmd.action];
      if (!a) return log(false, 'REFUS action inconnue : ' + cmd.action);
      runAction(a); commit();
      return log(true, 'OK ' + cmd.action);
    }
    if (cmd.type === 'execute') {
      if (API_FORBIDDEN.includes(cmd.action)) return log(false, 'REFUS ' + cmd.action + ' : commande volontairement hors API (sécurité active, extinction)');
      if (!ACTION_KEY[cmd.action] || cmd.action === 'NONE') return log(false, 'REFUS action inconnue : ' + cmd.action);
      if (cmd.action === 'APPLY_PROFILE') {
        const p = findProfile(cmd.profile);
        if (!p) return log(false, 'REFUS APPLY_PROFILE : aucun profil nommé "' + (cmd.profile || '') + '"');
        applyProfile(p, { manual: true }); return log(true, 'OK EXECUTE APPLY_PROFILE "' + p.name + '"');
      }
      if (cmd.action === 'OPEN_CUSTOM_APP') {
        const slot = Object.keys(state.sc.extra).find((s) => state.sc.extra[s] && state.sc.extra[s].app);
        const app = slot ? state.sc.extra[slot].app : null;
        if (!app) return log(false, 'REFUS OPEN_CUSTOM_APP : aucune application configurée dans les raccourcis');
        runAction('OPEN_CUSTOM_APP', { app }); return log(true, 'OK EXECUTE OPEN_CUSTOM_APP → ' + app);
      }
      if (!availableActions().includes(cmd.action)) return log(false, 'REFUS ' + cmd.action + ' : indisponible sur ce firmware');
      runAction(cmd.action); commit();
      return log(true, 'OK EXECUTE ' + cmd.action);
    }
    if (cmd.type === 'set') return apiSet(cmd.key, String(cmd.value || '').trim(), log, findProfile);
    return log(false, 'REFUS intent inconnu');
  }

  function apiSet(key, raw, log, findProfile) {
    const c = car(), k = caps();
    const up = raw.toUpperCase();
    const isCycle = ['NEXT', 'PREV', 'TOGGLE'].includes(up);
    if (isCycle && !CYCLABLE.includes(key)) return log(false, 'REFUS SET ' + key + '=' + up + ' : clé non cyclable (drive_mode, regen et profile en sont exclus)');
    if ((key.startsWith('hvac_') || key === 'ac' || key.startsWith('defrost_')) && !k.clim) return log(false, 'IGNORÉ SET ' + key + ' : climatisation non exposée par ce firmware');
    const step = up === 'PREV' ? -1 : 1;
    const parseBool = (cur) => {
      if (isCycle) return !cur;
      if (up === '1' || up === 'TRUE') return true;
      if (up === '0' || up === 'FALSE') return false;
      return undefined;
    };
    const cyc = (cur, min, max) => (cur + step > max ? min : cur + step < min ? max : cur + step);
    let done = '';
    switch (key) {
      case 'drive_mode':
        if (!DRIVE.includes(up)) return log(false, 'REFUS SET drive_mode : valeur invalide (' + raw + ')');
        if (!W.drive(up)) return log(false, 'REFUS SET drive_mode : verrou de vitesse');
        done = up; break;
      case 'regen':
        if (!REGEN_LABEL[up]) return log(false, 'REFUS SET regen : valeur invalide (' + raw + ')');
        if (!gateOk()) return log(false, 'REFUS SET regen : verrou de vitesse');
        if (!W.regen(up)) return log(false, 'REFUS SET regen=' + up + ' : niveau indisponible dans l\'état actuel (SNOW ou Éco. énergie)');
        done = up; break;
      case 'seat_heat_left': case 'seat_heat_right': {
        const f = key === 'seat_heat_left' ? 'seatL' : 'seatR';
        if (!k.heatSeat) return log(false, 'IGNORÉ SET ' + key + ' : pas de sièges chauffants sur cette voiture');
        const v = isCycle ? (k.seatOnOff ? seatNext(c[f]) : cyc(c[f], 0, 3)) : parseInt(raw, 10);
        if (!(v >= 0 && v <= 3)) return log(false, 'REFUS SET ' + key + ' : valeur de 0 à 3 attendue');
        c[f] = seatShown(v); done = String(v); break;
      }
      case 'steering_heat': {
        if (!k.heatWheel) return log(false, 'IGNORÉ SET steering_heat : pas de volant chauffant sur cette voiture');
        const v = parseBool(c.steering); if (v === undefined) return log(false, 'REFUS SET steering_heat : 0/1 ou true/false attendu');
        c.steering = v; done = onOff(v); break;
      }
      case 'profile': {
        const p = findProfile(raw); if (!p) return log(false, 'REFUS SET profile : aucun profil nommé "' + raw + '"');
        applyProfile(p, { manual: true }); done = '"' + p.name + '"'; break;
      }
      case 'hvac_power': case 'ac': case 'hvac_auto': case 'defrost_front': case 'defrost_rear': {
        const f = { hvac_power: 'power', ac: 'ac', hvac_auto: 'auto', defrost_front: 'defF', defrost_rear: 'defR' }[key];
        const v = parseBool(c.clim[f]); if (v === undefined) return log(false, 'REFUS SET ' + key + ' : 0/1 attendu');
        c.clim[f] = v; done = onOff(v); break;
      }
      case 'hvac_temp': {
        const v = isCycle ? cyc(c.clim.temp, c.clim.tMin, c.clim.tMax) : Math.round(parseFloat(raw));
        if (isNaN(v)) return log(false, 'REFUS SET hvac_temp : nombre attendu');
        c.clim.temp = clamp(v, c.clim.tMin, c.clim.tMax); done = c.clim.temp + ' °C' + (c.clim.temp !== v ? ' (ramené entre ' + c.clim.tMin + ' et ' + c.clim.tMax + ')' : ''); break;
      }
      case 'hvac_fan': {
        const v = isCycle ? cyc(c.clim.fan, c.clim.fMin, c.clim.fMax) : parseInt(raw, 10);
        if (isNaN(v)) return log(false, 'REFUS SET hvac_fan : nombre attendu');
        c.clim.auto = false; c.clim.fan = clamp(v, c.clim.fMin, c.clim.fMax); done = String(c.clim.fan) + (c.clim.fan !== v ? ' (ramené entre ' + c.clim.fMin + ' et ' + c.clim.fMax + ')' : ''); break;
      }
      case 'hvac_recirc': {
        let v = isCycle ? cyc(c.clim.loop, 0, 2) : ({ INNER: 0, OUTSIDE: 1, AUTO: 2, 0: 0, 1: 1, 2: 2 })[up];
        if (v === undefined) return log(false, 'REFUS SET hvac_recirc : INNER, OUTSIDE ou AUTO attendu');
        c.clim.loop = v; done = ['INNER', 'OUTSIDE', 'AUTO'][v]; break;
      }
      default: return log(false, 'REFUS SET : clé inconnue (' + key + ')');
    }
    commit();
    return log(true, 'OK SET ' + key + ' = ' + done);
  }

  /** Ligne du ContentProvider content://com.mg4.control.state/state */
  function providerRow() {
    const c = car(), k = caps();
    const def = state.profiles.find((p) => p.id === state.defaultId);
    return {
      drive_mode: c.driveMode, regen: c.regen,
      seat_heat_left: k.heatSeat ? c.seatL : null, seat_heat_right: k.heatSeat ? c.seatR : null,
      steering_heat: k.heatWheel ? (c.steering ? 1 : 0) : null,
      speed_kmh: c.speed, outside_temp_c: c.outside,
      tsr: k.known ? (c.tsr ? 1 : 0) : null, energy_saving: k.known ? (c.energy ? 1 : 0) : null,
      aeb_enabled: k.known ? (c.aebOn ? 1 : 0) : null, firmware: gen(),
      profiles: state.profiles.map((p) => p.name).join('|'), default_profile: def ? def.name : null
    };
  }

  // ══════════════════════════════════════════════════════════════════════════
  //  Instance de maquette
  // ══════════════════════════════════════════════════════════════════════════
  const ICON_CHEV = '<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M6 9l6 6 6-6"/></svg>';

  function appTheme() {
    const t = state.settings.theme;
    if (t === 'dark' || t === 'light') return t;
    const d = document.documentElement.getAttribute('data-theme');
    if (d === 'dark' || d === 'light') return d;
    return window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
  }

  // ══ 2.7.0 ════════════════════════════════════════════════════════════════
  /** Plancher de luminosité (MG4Hardware.brightnessMinPercent) : 0 % sur l'ancien SDK, 5 % sur les A9. */
  const briMin = () => (caps().a9 ? 5 : 0);
  const driveName = (m) => S('drive_' + String(m).toLowerCase());

  /** Cycle des modes de conduite (#207, DriveModeCycle) : défaut Éco → Normal → Sport, deux modes au moins. */
  const DRIVE_CYCLE = ['ECO', 'NORMAL', 'SPORT'];
  const driveOrder = () => (state.sc.driveCycle && state.sc.driveCycle.length >= 2 ? state.sc.driveCycle : DRIVE_CYCLE);

  // ── Réglages rapides (#197, QuickTiles) ──────────────────────────────────
  const QT_DEFAULT = ['ELK_MODE', 'CRUISE', 'REGEN', 'BATTERY_HEAT', 'DRIVE_MODE'];
  const QT_MAX = 8;
  const ynOpts = () => [[false, S('rule_off')], [true, S('rule_on')]];
  /**
   * Une tuile : son nom, ses valeurs, sa lecture et son écriture — les mêmes que le tableau de bord.
   * stop : réglage que la voiture n'accepte qu'à l'arrêt (grisé en roulant).
   */
  const QT = {
    ELK_MODE: { key: 'quick_tile_elk', ok: (k) => k.known, opts: () => [[ELK.OFF, S('climate_off')], [ELK.ALERT, S('elk_mode_alert')], [ELK.ASSIST, S('elk_mode_assist')]].concat(caps().s132 ? [] : [[ELK.EMERGENCY, S('elk_mode_emergency')]]),
      get: () => car().elkMode, set: (v) => (v === ELK.OFF ? W.elkOn(false) : W.elkMode(v)) },
    ELK_SENSITIVITY: { key: 'quick_tile_elk_sens', ok: (k) => k.known, opts: () => [[1, S('sens_low')], [2, S('sens_medium')], [3, S('sens_high')]], get: () => car().elkSen, set: (v) => W.elkSen(v) },
    CRUISE: { key: 'quick_tile_cruise', ok: (k) => k.known, opts: () => [0, 1, 2, 3, 4].map((i) => [i, adasLabel(i)]), get: () => car().adas, set: (v) => W.adas(v) },
    AEB: { key: 'quick_tile_aeb', ok: (k) => k.known, stop: true, opts: ynOpts, get: () => car().aebOn, set: (v) => W.bool('aebOn', v) },
    TSR: { key: 'quick_tile_tsr', ok: (k) => k.known, opts: ynOpts, get: () => car().tsr, set: (v) => W.tsr(v) },
    OVERSPEED_ALARM: { key: 'quick_tile_overspeed', ok: (k) => k.known && k.twoAlerts, opts: ynOpts, get: () => car().overspeed, set: (v) => W.bool('overspeed', v) },
    AUTO_HIGH_BEAM: { key: 'quick_tile_high_beam', ok: (k) => k.beam, opts: ynOpts, get: () => car().highBeam, set: (v) => { car().highBeam = v; return true; } },
    REGEN: { key: 'quick_tile_regen', ok: () => true, opts: () => ['OFF', 'LOW', 'MEDIUM', 'HIGH', 'ADAPTIVE', 'ONE_PEDAL'].map((l) => [l, regenName(l)]), get: () => car().regen, set: (v) => W.regen(v) },
    DRIVE_MODE: { key: 'quick_tile_drive', ok: () => true, opts: () => DRIVE.map((m) => [m, driveName(m)]), get: () => car().driveMode, set: (v) => W.drive(v) },
    ENERGY_SAVING: { key: 'quick_tile_energy', ok: (k) => k.known, opts: ynOpts, get: () => car().energy, set: (v) => W.energy(v) },
    BATTERY_HEAT: { key: 'quick_tile_battery_heat', ok: (k) => k.batHeat, opts: ynOpts, get: () => car().batHeat, set: (v) => { car().batHeat = v; return true; } },
    AC: { key: 'quick_tile_ac', ok: (k) => k.clim, opts: ynOpts, get: () => car().clim.ac, set: (v) => { car().clim.ac = v; return true; } },
    RECIRC: { key: 'quick_tile_recirc', ok: (k) => k.clim, opts: () => [[0, S('recirc_inner')], [1, S('recirc_outside')], [2, S('recirc_auto')]], get: () => car().clim.loop, set: (v) => { car().clim.loop = v; return true; } },
    DEFROST_FRONT: { key: 'quick_tile_defrost_front', ok: (k) => k.clim, opts: ynOpts, get: () => car().clim.defF, set: (v) => { car().clim.defF = v; return true; } },
    DEFROST_REAR: { key: 'quick_tile_defrost_rear', ok: (k) => k.clim, opts: ynOpts, get: () => car().clim.defR, set: (v) => { car().clim.defR = v; return true; } },
    SEAT_LEFT: { key: 'quick_tile_seat_left', ok: (k) => k.heatSeat, opts: () => seatOpts().map((n) => [n, seatTile(n)]), get: () => car().seatL, set: (v) => { car().seatL = v; return true; } },
    SEAT_RIGHT: { key: 'quick_tile_seat_right', ok: (k) => k.heatSeat, opts: () => seatOpts().map((n) => [n, seatTile(n)]), get: () => car().seatR, set: (v) => { car().seatR = v; return true; } },
    STEERING_HEAT: { key: 'quick_tile_steering', ok: (k) => k.heatWheel, opts: ynOpts, get: () => car().steering, set: (v) => { car().steering = v; return true; } },
    BRIGHTNESS: { key: 'quick_tile_brightness', ok: (k) => k.bri, opts: () => [20, 40, 60, 80, 100].map((n) => [n, n + ' %']), get: () => car().brightness, set: (v) => { car().brightness = v; return true; } }
  };
  const QT_GROUPS = [
    ['rule_cat_adas', 'shield', ['ELK_MODE', 'ELK_SENSITIVITY', 'CRUISE', 'AEB', 'TSR', 'OVERSPEED_ALARM', 'AUTO_HIGH_BEAM']],
    ['rule_cat_driving', 'steering', ['REGEN', 'DRIVE_MODE', 'ENERGY_SAVING']],
    ['rule_cat_battery', 'battery', ['BATTERY_HEAT']],
    ['rule_cat_climate', 'temperature', ['AC', 'RECIRC', 'DEFROST_FRONT', 'DEFROST_REAR']],
    ['rule_cat_comfort', 'armchair', ['SEAT_LEFT', 'SEAT_RIGHT', 'STEERING_HEAT']],
    ['rule_cat_screen_sound', 'sun', ['BRIGHTNESS']]
  ];
  /** Case d'un raccourci perso (#326) : « CUSTOM:<id> », l'identifiant ; sinon null. */
  const qtCustom = (t) => (String(t).startsWith('CUSTOM:') ? String(t).slice(7) : null);
  const qtName = (t) => (qtCustom(t) ? customName(qtCustom(t)) : S(QT[t].key));
  /** Réglages disponibles et raccourcis perso qui existent encore (QuickTiles.entries). */
  const qtTiles = () => (state.quick.tiles || QT_DEFAULT).filter((t) =>
    qtCustom(t) ? state.sc.custom.some((x) => x.id === qtCustom(t)) : QT[t] && QT[t].ok(caps()));
  const qtOptions = (t) => {
    const all = QT[t].opts();
    const kept = all.filter(([v]) => state.quick.values[t]?.includes(v));
    return kept.length >= 2 ? kept : all;
  };
  const qtValue = (t) => { const d = QT[t], v = d.get(), o = d.opts().find(([x]) => x === v); return o ? o[1] : String(v); };

  // ── Mes automatisations (CustomRules) : version de démonstration du moteur ─────
  const RULES_MAX = 30;
  const DAY_KEYS = [1, 2, 3, 4, 5, 6, 7];
  const dayName = (d) => new Intl.DateTimeFormat(appLang() === 'en' ? 'en-GB' : appLang(), { weekday: 'short' }).format(new Date(2024, 0, d));   // 1er janv. 2024 = lundi
  const hm = (h, m) => String(h).padStart(2, '0') + ':' + String(m).padStart(2, '0');
  const lc = (t) => t.charAt(0).toLowerCase() + t.slice(1);
  const ruleName = (id) => { const r = state.rules.list.find((x) => x.id === id); return r ? r.name : '?'; };
  const profName = (id) => { const p = state.profiles.find((x) => x.id === id); return p ? p.name : '?'; };
  /** Lever et coucher du soleil approchés (Paris) : la démonstration n'a pas de position GPS. */
  function sunTimes(d) {
    const doy = Math.floor((d - new Date(d.getFullYear(), 0, 0)) / 864e5);
    const len = 12.2 + 3.9 * Math.sin(2 * Math.PI * (doy - 80) / 365);
    const noon = 13.7 + (d.getTimezoneOffset() === -120 ? 1 : 0) - 0.25 * Math.sin(4 * Math.PI * (doy - 3) / 365);
    return [noon - len / 2, noon + len / 2];
  }
  const sunUp = () => { const n = new Date(), h = n.getHours() + n.getMinutes() / 60, [a, b] = sunTimes(n); return h >= a && h < b; };
  /** Échelle 0-6 de la voiture (AirFlow) : visage, visage + pieds, pieds, pieds + pare-brise, pare-brise, les trois, visage + pare-brise. */
  const AIR_MASKS = [AIR.FACE, AIR.FACE | AIR.FEET, AIR.FEET, AIR.FEET | AIR.WS, AIR.WS, AIR.FACE | AIR.FEET | AIR.WS, AIR.FACE | AIR.WS];
  const airFlowTxt = (v) => { const m = AIR_MASKS[v]; return m == null ? String(v) : [[AIR.FACE, 'clim_air_face'], [AIR.FEET, 'clim_air_feet'], [AIR.WS, 'clim_air_windshield_front']].filter(([f]) => m & f).map(([, k]) => S(k)).join(' + '); };
  const valTxt = (key, v) => {
    if (typeof v === 'boolean') return S(v ? 'rule_on' : 'rule_off');
    if (key === 'recirc') return S(['rule_recirc_inner', 'rule_recirc_outside', 'rule_recirc_auto'][v]);
    if (key === 'air_flow') return airFlowTxt(v);
    if (key === 'auto_volume') return S(['rule_level_high', 'rule_level_medium', 'rule_level_low'][v]);
    if (key === 'drive_mode') return driveName(v);
    if (key === 'regen') return regenName(v);
    if (key === 'charge_current') return chargeCurrentText(v);
    if (key === 'charge_control') return S(v === 'START' ? 'charge_control_start' : 'charge_control_stop');
    if (key === 'charge_port_lock') return S(v === 'LOCK' ? 'charge_port_lock' : 'charge_port_unlock');
    if (key.startsWith('seat')) return seatWord(v);
    if (key === 'volume_step' && v > 0) return '+' + v;
    return String(v) + (SET_KEYS[key]?.unit || '');
  };
  const anyFirmware = () => true;
  const SET_KEYS = {
    drive_mode: { opts: DRIVE, label: 'rule_sig_drive_mode', ok: anyFirmware, run: W.drive },
    regen: { opts: ['OFF', ...REGEN_SELECTABLE], ok: anyFirmware, run: W.regen },
    one_pedal: { bool: true, label: 'rule_sig_one_pedal', ok: anyFirmware, run: (v) => W.regen(v ? 'ONE_PEDAL' : car().regen === 'ONE_PEDAL' ? car().regenPrev || 'MEDIUM' : car().regen) },
    energy_saving: { bool: true, label: 'rule_sig_energy_saving', ok: anyFirmware, run: W.energy },
    seat_left: { k: 'seatL', get opts() { return seatOpts(); }, ok: anyFirmware }, seat_right: { k: 'seatR', get opts() { return seatOpts(); }, ok: anyFirmware },
    steering: { k: 'steering', bool: true, ok: anyFirmware }, hvac: { k: 'clim.power', bool: true, ok: (k) => k.clim },
    ac: { k: 'clim.ac', bool: true, ok: (k) => k.clim }, hvac_auto: { k: 'clim.auto', bool: true, ok: (k) => k.clim },
    hvac_eco: { k: 'clim.eco', bool: true, label: 'rule_sig_hvac_eco', ok: (k) => k.clim },
    hvac_temp: { k: 'clim.temp', min: 16, max: 30, value: 21, unit: ' °C', ok: (k) => k.clim },
    hvac_fan: { min: 1, max: 7, value: 3, ok: (k) => k.clim, run: (v) => { car().clim.auto = false; car().clim.fan = v; return true; } },
    air_flow: { min: 0, max: 6, value: 1, ok: (k) => k.clim, run: (v) => {
      const mask = AIR_MASKS[v];
      setAir({ face: !!(mask & AIR.FACE), feet: !!(mask & AIR.FEET), ws: !!(mask & AIR.WS) }); return true;
    } },
    auto_volume: { k: 'clim.autoVol', opts: [0, 1, 2], value: 1, ok: (k) => k.clim },
    recirc: { k: 'clim.loop', opts: [0, 1, 2], value: 2, ok: (k) => k.clim },
    defrost_front: { k: 'clim.defF', bool: true, ok: (k) => k.clim }, defrost_rear: { k: 'clim.defR', bool: true, ok: (k) => k.clim },
    battery_heat: { k: 'batHeat', bool: true, ok: (k) => k.batHeat }, auto_high_beam: { k: 'highBeam', bool: true, ok: (k) => k.beam },
    charge_limit: { min: 40, max: 100, value: 80, step: 10, unit: ' %', label: 'rule_sig_charge_limit', ok: anyFirmware, run: (v) => { car().chargeLimit = v; resumeCharge(); return true; } },
    charge_current: { opts: CHARGE_CURRENTS, label: 'charge_popup_current', ok: anyFirmware, run: setChargeCurrent },
    charge_control: { opts: ['START', 'STOP'], ok: anyFirmware, run: setChargeControl },
    charge_port_lock: { opts: ['LOCK', 'UNLOCK'], ok: anyFirmware, run: setChargePortLock },
    brightness: { k: 'brightness', min: 0, max: 100, value: 50, step: 5, unit: ' %', label: 'rule_sig_brightness', ok: (k) => k.bri },
    volume: { k: 'volume', min: 0, max: () => car().volMax, value: 10, label: 'rule_sig_volume', ok: anyFirmware },
    volume_step: { min: -10, max: 10, value: 2, ok: anyFirmware, run: (v) => { car().volume = clamp(car().volume + v, 0, car().volMax); volPill(car().volume); return true; } },
    aeb: { bool: true, label: 'rule_sig_aeb', ok: anyFirmware, run: (v) => W.bool('aebOn', v) },
    tsr: { bool: true, label: 'rule_sig_tsr', ok: anyFirmware, run: W.tsr },
    esc: { bool: true, label: 'rule_sig_esc', ok: (k) => k.esc, run: W.esc },
    drowsiness: { bool: true, label: 'rule_sig_drowsiness', ok: (k) => k.esc, run: (v) => W.bool('dms', v) },
    overspeed_alarm: { bool: true, label: 'rule_sig_overspeed', ok: anyFirmware, run: (v) => W.bool('overspeed', v) },
    speed_limit_tone: { bool: true, ok: anyFirmware, run: (v) => W.bool('speedTone', v) },
    wifi: { bool: true, label: 'rule_sig_wifi_on', ok: anyFirmware, run: (v) => { state.rules.android.wifi = v; return true; } },
    bluetooth: { bool: true, label: 'rule_sig_bt_on', ok: anyFirmware, run: (v) => { state.rules.android.bluetooth = v; if (!v) state.bt.connected = []; return true; } },
    hotspot: { bool: true, label: 'rule_sig_hotspot', ok: anyFirmware, run: (v) => { state.rules.android.hotspot = v; return true; } }
  };
  const rSetName = (key) => S(SET_KEYS[key]?.label || 'rule_key_' + key);
  const rSetDefault = (key) => { const s = SET_KEYS[key]; return s.value ?? (s.bool ? true : s.opts?.[0]); };
  const carGet = (path) => path.split('.').reduce((o, p) => o[p], car());
  const carPut = (path, v) => { const ps = path.split('.'), last = ps.pop(); ps.reduce((o, p) => o[p], car())[last] = v; };

  // Parité avec CustomRuleEditFragment.signaux(), borne() et choixTexte().
  const ruleRegen = () => ['OFF', ...REGEN_SELECTABLE].map((v) => [v, regenName(v)]);
  const ruleDrive = () => DRIVE.map((v) => [v, driveName(v)]);
  const ruleRecirc = () => ['INNER', 'OUTSIDE', 'AUTO'].map((v, i) => [v, valTxt('recirc', i)]);
  const ruleBool = (label, cat, read, cap) => ({ label, cat, read, cap, type: 'bool' });
  /** Puissance batterie (#309) : ce que la batterie fournit, en kW ; négative quand elle reçoit (récupération, charge). */
  function batPowerKw() {
    const c = car(); if (c.charge) return c.charge.done ? 0 : -Math.round(c.charge.kw * 10) / 10;
    if (!c.on) return 0;
    const v = c.speed; return Math.round((v < 2 ? 1.8 : (125 + 0.0075 * v * v) * v / 1000) * 10) / 10;
  }
  const ruleNum = (label, cat, read, number, cap, changes = false) => ({ label, cat, read, cap, type: 'number', number, changes });
  const ruleText = (label, cat, read, choices, cap) => ({ label, cat, read, choices, cap, type: 'text' });
  const R_SIGNALS = {
    READY: ruleBool('rule_sig_ready', 'driving', () => car().ready),
    GEAR: ruleText('rule_sig_gear', 'driving', () => car().inPark ? 'P' : 'D', () => [['P', 'P'], ['D', 'D'], ['OTHER', S('rule_gear_other')]]),
    SPEED: ruleNum('rule_sig_speed', 'driving', () => car().speed, [0, 200, 50, 5, ' km/h']),
    DRIVE_MODE: ruleText('rule_sig_drive_mode', 'driving', () => car().driveMode, ruleDrive),
    REGEN: ruleText('rule_key_regen', 'driving', () => car().regen, ruleRegen),
    ONE_PEDAL: ruleBool('rule_sig_one_pedal', 'driving', () => car().regen === 'ONE_PEDAL'),
    ENERGY_SAVING: ruleBool('rule_sig_energy_saving', 'driving', () => car().energy),
    DRIVE_MINUTES: ruleNum('rule_sig_drive_minutes', 'driving', () => car().ready ? (Date.now() - (car().ruleReadyAt || Date.now())) / 60000 : 0, [0, 600, 30, 5]),
    SOC: ruleNum('rule_sig_soc', 'battery', () => car().soc, [0, 100, 50, 1, ' %']),
    BATTERY_POWER: ruleNum('rule_sig_battery_power', 'battery', () => batPowerKw(), [-150, 320, 50, 5, ' kW']),
    RANGE: ruleNum('rule_sig_range', 'battery', () => rangeKm(car().soc), [0, 700, 100, 5, ' km']),
    CHARGING: ruleBool('rule_sig_charging', 'battery', () => !!car().charge && !car().charge.done),
    PLUGGED: ruleBool('rule_sig_plugged', 'battery', () => !!car().charge),
    CHARGE_DC: ruleBool('rule_sig_charge_dc', 'battery', () => car().charge?.type === 'DC'),
    CHARGE_LIMIT: ruleNum('rule_sig_charge_limit', 'battery', () => car().chargeLimit, [40, 100, 80, 10], null, true),
    CHARGE_CURRENT: ruleText('charge_popup_current', 'battery', () => CHARGE_CURRENTS[car().acCurrent - 1] || null, () => CHARGE_CURRENTS.map((v) => [v, chargeCurrentText(v)])),
    BATTERY_HEAT: ruleBool('rule_key_battery_heat', 'battery', () => car().batHeat, 'batHeat'),
    OUTSIDE_TEMP: ruleNum('rule_sig_outside_temp', 'climate', () => car().outside, [-30, 50, 20, 1, ' °C']),
    NIGHT: ruleBool('rule_sig_night', 'car', () => car().lights),
    SUN_UP: ruleBool('rule_sig_sun_up', 'screen_sound', sunUp),
    ALTITUDE: ruleNum('rule_sig_altitude', 'places', altM, [0, 4000, 500, 50, ' m']),
    HVAC_ON: ruleBool('rule_sig_hvac', 'climate', () => car().clim.power, 'clim'),
    AC_ON: ruleBool('rule_key_ac', 'climate', () => car().clim.ac, 'clim'),
    HVAC_AUTO: ruleBool('rule_key_hvac_auto', 'climate', () => car().clim.auto, 'clim'),
    HVAC_ECO: ruleBool('rule_sig_hvac_eco', 'climate', () => car().clim.eco, 'clim'),
    HVAC_TEMP: ruleNum('rule_key_hvac_temp', 'climate', () => car().clim.temp, [16, 30, 21, 1], 'clim', true),
    FAN: ruleNum('rule_key_hvac_fan', 'climate', () => car().clim.fan, [0, 7, 3, 1], 'clim', true),
    RECIRC: ruleText('rule_key_recirc', 'climate', () => ['INNER', 'OUTSIDE', 'AUTO'][car().clim.loop], ruleRecirc, 'clim'),
    DEFROST_FRONT: ruleBool('rule_key_defrost_front', 'climate', () => car().clim.defF, 'clim'),
    DEFROST_REAR: ruleBool('rule_key_defrost_rear', 'climate', () => car().clim.defR, 'clim'),
    SEAT_HEAT_LEFT: ruleNum('rule_key_seat_left', 'comfort', () => caps().heatSeat ? car().seatL : null, [0, 3, 0, 1], null, true),
    SEAT_HEAT_RIGHT: ruleNum('rule_key_seat_right', 'comfort', () => caps().heatSeat ? car().seatR : null, [0, 3, 0, 1], null, true),
    STEERING_HEAT: ruleBool('rule_key_steering', 'comfort', () => caps().heatWheel ? car().steering : null),
    AEB: ruleBool('rule_sig_aeb', 'adas', () => car().aebOn),
    TSR: ruleBool('rule_sig_tsr', 'adas', () => car().tsr),
    ESC: ruleBool('rule_sig_esc', 'adas', () => car().esc, 'esc'),
    DROWSINESS: ruleBool('rule_sig_drowsiness', 'adas', () => car().dms, 'esc'),
    OVERSPEED_ALARM: ruleBool('rule_sig_overspeed', 'adas', () => car().overspeed),
    LOCKED: ruleBool('rule_sig_locked', 'car', () => car().locked),
    FRONT_DOOR: ruleBool('rule_sig_front_door', 'car', () => car().doors.L || car().doors.R, 'doorSensor'),
    // Clignotant (2026-11-19) : 0 éteint, 1 gauche, 2 droit, 3 warnings ; se manœuvre dans le véhicule virtuel.
    TURN_SIGNAL: ruleText('rule_sig_turn_signal', 'car', () => car().turn || 'OFF', () => [['OFF', S('turn_signal_off')], ['LEFT', S('turn_signal_left')], ['RIGHT', S('turn_signal_right')], ['HAZARD', S('turn_signal_hazard')]]),
    // Pneus (2026-11-20) : pressions en kPa (252 = 2,5 bar), températures en °C, alerte de la voiture.
    TYRE_PRESSURE_MIN: ruleNum('rule_sig_tyre_min', 'car', tyreMin, [100, 400, 220, 5, ' kPa']),
    TYRE_PRESSURE_FL: ruleNum('rule_sig_tyre_fl', 'car', () => car().tyres.FL[0], [100, 400, 220, 5, ' kPa']),
    TYRE_PRESSURE_FR: ruleNum('rule_sig_tyre_fr', 'car', () => car().tyres.FR[0], [100, 400, 220, 5, ' kPa']),
    TYRE_PRESSURE_RL: ruleNum('rule_sig_tyre_rl', 'car', () => car().tyres.RL[0], [100, 400, 220, 5, ' kPa']),
    TYRE_PRESSURE_RR: ruleNum('rule_sig_tyre_rr', 'car', () => car().tyres.RR[0], [100, 400, 220, 5, ' kPa']),
    TYRE_TEMP_MAX: ruleNum('rule_sig_tyre_temp_max', 'car', tyreHot, [-20, 120, 60, 1, ' °C']),
    TYRE_TEMP_FL: ruleNum('rule_sig_tyre_temp_fl', 'car', () => car().tyres.FL[1], [-20, 120, 60, 1, ' °C']),
    TYRE_TEMP_FR: ruleNum('rule_sig_tyre_temp_fr', 'car', () => car().tyres.FR[1], [-20, 120, 60, 1, ' °C']),
    TYRE_TEMP_RL: ruleNum('rule_sig_tyre_temp_rl', 'car', () => car().tyres.RL[1], [-20, 120, 60, 1, ' °C']),
    TYRE_TEMP_RR: ruleNum('rule_sig_tyre_temp_rr', 'car', () => car().tyres.RR[1], [-20, 120, 60, 1, ' °C']),
    TYRE_ALERT: ruleBool('rule_sig_tyre_alert', 'car', tyreAny),
    // Compteur kilométrique (issue #268) : 0 à 500 000 km par pas de 500.
    ODOMETER: ruleNum('rule_sig_odometer', 'car', () => car().odo, [0, 500000, 20000, 500, ' km']),
    PROFILE: ruleText('rule_sig_profile', 'driving', () => state.activeProfileId, () => state.profiles.map((p) => [p.id, p.name])),
    BT_DEVICE: ruleText('rule_sig_bt', 'places', () => state.bt.connected.slice().sort(), () => state.bt.devices.map((d) => [d.mac, d.name])),
    BT_ON: ruleBool('rule_sig_bt_on', 'connections', () => state.rules.android.bluetooth),
    WIFI_ON: ruleBool('rule_sig_wifi_on', 'connections', () => state.rules.android.wifi),
    WIFI_SSID: ruleText('rule_sig_wifi_ssid', 'connections', () => state.rules.android.wifi ? state.rules.android.ssid : null),
    HOTSPOT_ON: ruleBool('rule_sig_hotspot', 'connections', () => state.rules.android.hotspot),
    PROJECTION: ruleBool('rule_sig_projection', 'connections', () => !!car().projection),
    // Le téléphone en projection (#320) : dans l'entrée « Android Auto / CarPlay », pas dans la liste.
    PROJECTION_PHONE: { ...ruleText('rule_sig_projection', 'connections', () => { const p = car().projection, d = p && state.bt.devices.find((x) => /iphone/i.test(x.name) === (p === 'CarPlay')); return d ? [d.mac] : []; },
      () => state.bt.devices.map((d) => [d.mac, d.name])), inside: 'PROJECTION' },
    MEDIA_PLAYING: ruleBool('rule_sig_media_playing', 'screen_sound', () => car().media.playing),
    IN_CALL: ruleBool('rule_sig_in_call', 'connections', () => state.rules.android.call ?? false),
    BRIGHTNESS: ruleNum('rule_sig_brightness', 'screen_sound', () => car().brightness, [0, 100, 50, 5], 'bri', true),
    VOLUME: ruleNum('rule_sig_volume', 'screen_sound', () => car().volume, [0, 40, 10, 1], null, true),
    DATA_TODAY_MB: ruleNum('rule_sig_data_today', 'connections', () => 38, [0, 50000, 500, 50]),
    DATA_MONTH_MB: ruleNum('rule_sig_data_month', 'connections', () => 900, [0, 50000, 500, 50]),
    FIRMWARE: ruleText('rule_sig_firmware', 'system', gen, () => FIRMWARES.filter((f) => f !== 'SWI173').map((f) => [f, f]))
  };
  const rSignals = () => Object.entries(R_SIGNALS).filter(([, s]) => !s.inside && (!s.cap || caps()[s.cap]));
  const rSignalName = (id) => S(R_SIGNALS[id]?.label || 'rule_unknown');
  const rRead = (id) => { const s = R_SIGNALS[id]; return s && (!s.cap || caps()[s.cap]) ? s.read() : null; };
  const rOps = { yes: 'segment_yes', no: 'segment_no', above: 'rule_op_above', below: 'rule_op_below', is: 'rule_op_is', not: 'rule_op_is_not' };
  function rCompare(op, value, expected) {
    if (value == null || (typeof value === 'number' && !Number.isFinite(value))) return null;
    if (op === 'yes' || op === 'no') return value === (op === 'yes');
    if (op === 'above') return value > expected;
    if (op === 'below') return value < expected;
    const equal = Array.isArray(value) ? value.includes(expected) : value === expected;
    return op === 'not' ? !equal : equal;
  }
  const rSignalTxt = (c) => {
    const s = R_SIGNALS[c.sig], label = rSignalName(c.sig);
    if (c.op === 'yes' || c.op === 'no') return S(c.op === 'yes' ? 'rule_yes_fmt' : 'rule_no_fmt', label);
    if (c.sig.startsWith('TYRE_PRESSURE_')) return label + ' ' + lc(S(rOps[c.op])) + ' ' + tyreFmt(c.v, tyreUnit()) + ' ' + TYRE_UNITS[tyreUnit()];
    const value = s?.choices?.().find(([v]) => v === c.v)?.[1] ?? c.v;
    return label + ' ' + lc(S(rOps[c.op])) + ' ' + value + (s?.number?.[4] || '');
  };

  /**
   * Catalogue : catégorie (comme la grande fenêtre de l'éditeur), texte d'une ligne, valeurs par
   * défaut et, pour un déclencheur à valeur, l'état vrai/faux relevé à chaque seconde.
   */
  const R_TRG = {
    compare: { name: () => S('rule_choose_signal'), txt: rSignalTxt, val: (t) => rCompare(t.op, rRead(t.sig), t.v) },
    changed: { name: () => S('rule_choose_signal'), txt: (t) => S('rule_changes_fmt', rSignalName(t.sig)), chg: (t) => {
      const value = rRead(t.sig); return Array.isArray(value) ? JSON.stringify(value) : value;
    } },
    place: { def: { id: '', op: 'yes' }, name: () => S('rule_trg_place'), txt: (t) => R_COND.place.txt(t), val: (t) => R_COND.place.ok(t) },
    ready: { cat: 'car', name: () => S('rule_yes_fmt', S('rule_sig_ready')), txt: () => S('rule_yes_fmt', S('rule_sig_ready')) },
    app_start: { cat: 'car', name: () => S('rule_event_app_start'), txt: () => S('rule_event_app_start') },
    door: { cat: 'car', ok: (k) => k.doorSensor, name: () => S('rule_event_door'), txt: () => S('rule_event_door'), st: () => !!(car().doors.L || car().doors.R) },
    soc_below: { cat: 'charge', def: { v: 20 }, name: () => S('rule_sig_soc') + ' · ' + lc(S('rule_op_below')), txt: (t) => S('rule_sig_soc') + ' ' + lc(S('rule_op_below')) + ' ' + t.v + ' %', val: (t) => car().soc < t.v },
    charge_start: { cat: 'charge', name: () => S('rule_trg_charge_start'), txt: () => S('rule_trg_charge_start'), st: () => !!car().charge },
    charge_end: { cat: 'charge', name: () => S('rule_trg_charge_end'), txt: () => S('rule_trg_charge_end'), st: () => !car().charge },
    temp_below: { cat: 'car', def: { v: 5 }, name: () => S('rule_sig_outside_temp') + ' · ' + lc(S('rule_op_below')), txt: (t) => S('rule_sig_outside_temp') + ' ' + lc(S('rule_op_below')) + ' ' + t.v + ' °C', val: (t) => car().outside < t.v },
    temp_above: { cat: 'car', def: { v: 28 }, name: () => S('rule_sig_outside_temp') + ' · ' + lc(S('rule_op_above')), txt: (t) => S('rule_sig_outside_temp') + ' ' + lc(S('rule_op_above')) + ' ' + t.v + ' °C', val: (t) => car().outside > t.v },
    alt_below: { cat: 'places', def: { v: 500 }, name: () => S('rule_sig_altitude') + ' · ' + lc(S('rule_op_below')), txt: (t) => S('rule_sig_altitude') + ' ' + lc(S('rule_op_below')) + ' ' + t.v + ' m', val: (t) => altM() < t.v },
    alt_above: { cat: 'places', def: { v: 1000 }, name: () => S('rule_sig_altitude') + ' · ' + lc(S('rule_op_above')), txt: (t) => S('rule_sig_altitude') + ' ' + lc(S('rule_op_above')) + ' ' + t.v + ' m', val: (t) => altM() > t.v },
    steering_for: { cat: 'car', ok: (k) => k.heatWheel, def: { min: 15 }, name: () => S('rule_yes_fmt', S('rule_key_steering')) + ' · ' + S('rule_for_title').replace(/ ?\?$/, ''),
      txt: (t) => S('rule_yes_fmt', S('rule_key_steering')) + ' · ' + S('rule_minutes_fmt', t.min), val: () => car().steering, hold: (t) => t.min * 60 },
    seat_for: { cat: 'car', ok: (k) => k.heatSeat, def: { min: 20 }, name: () => S('rule_key_seat_left') + ' > ' + S('rule_seat_off').toLowerCase(),
      txt: (t) => S('rule_key_seat_left') + ' > ' + S('rule_seat_off').toLowerCase() + ' · ' + S('rule_minutes_fmt', t.min), val: () => car().seatL > 0, hold: (t) => t.min * 60 },
    time: { cat: 'time', def: { h: 7, m: 30 }, name: () => S('rule_trg_time'), txt: (t) => S('rule_at_fmt', hm(t.h, t.m)) },
    every: { cat: 'time', def: { min: 15 }, name: () => S('rule_trg_every'), txt: (t) => S('rule_every_fmt', t.min) },
    sunrise: { cat: 'time', def: { offset: 0 }, name: () => S('rule_sunrise'), txt: (t) => rSunLabel('rule_sunrise', t.offset) },
    sunset: { cat: 'time', def: { offset: 0 }, name: () => S('rule_sunset'), txt: (t) => rSunLabel('rule_sunset', t.offset) },
    manual: { cat: 'time', name: () => S('rule_trg_manual'), txt: () => S('rule_trg_manual') },
    ready_on: { cat: 'car', name: () => S('rule_trg_ready_on'), txt: () => S('rule_trg_ready_on'), st: () => !!car().ready },
    ready_off: { cat: 'car', name: () => S('rule_trg_ready_off'), txt: () => S('rule_trg_ready_off'), st: () => !car().ready },
    door_close: { cat: 'car', ok: (k) => k.doorSensor, name: () => S('rule_event_door_close'), txt: () => S('rule_event_door_close'), st: () => !car().doors.L && !car().doors.R },
    profile_change: { cat: 'car', name: () => S('rule_trg_profile_changes'), txt: () => S('rule_trg_profile_changes') },
    // Modes d'un capteur (2026-11-12) : « Bascule (les deux sens) » = la valeur change ; vrai / faux / seuil.
    ready_change: { name: () => S('rule_sig_ready'), txt: () => S('rule_changes_fmt', S('rule_sig_ready')), chg: () => !!car().ready },
    door_change: { ok: (k) => k.doorSensor, name: () => S('rule_sig_front_door'), txt: () => S('rule_changes_fmt', S('rule_sig_front_door')), chg: () => !!(car().doors.L || car().doors.R) },
    soc_above: { def: { v: 80 }, name: () => S('rule_sig_soc'), txt: (t) => S('rule_sig_soc') + ' ' + lc(S('rule_op_above')) + ' ' + t.v + ' %', val: (t) => car().soc > t.v },
    charging_change: { name: () => S('rule_sig_charging'), txt: () => S('rule_changes_fmt', S('rule_sig_charging')), chg: () => !!car().charge },
    steering_on: { ok: (k) => k.heatWheel, name: () => S('rule_key_steering'), txt: () => S('rule_yes_fmt', S('rule_key_steering')), val: () => !!car().steering },
    steering_off: { ok: (k) => k.heatWheel, name: () => S('rule_key_steering'), txt: () => S('rule_no_fmt', S('rule_key_steering')), val: () => !car().steering },
    steering_change: { ok: (k) => k.heatWheel, name: () => S('rule_key_steering'), txt: () => S('rule_changes_fmt', S('rule_key_steering')), chg: () => !!car().steering },
    seat_above: { ok: (k) => k.heatSeat, def: { v: 0 }, name: () => S('rule_key_seat_left'), txt: (t) => S('rule_key_seat_left') + ' ' + lc(S('rule_op_above')) + ' ' + t.v, val: (t) => car().seatL > t.v },
    seat_below: { ok: (k) => k.heatSeat, def: { v: 1 }, name: () => S('rule_key_seat_left'), txt: (t) => S('rule_key_seat_left') + ' ' + lc(S('rule_op_below')) + ' ' + t.v, val: (t) => car().seatL < t.v }
  };
  const rSunLabel = (key, offset) => S(key) + (offset ? ' ' + (offset > 0 ? '+' : '−') + S('rule_minutes_fmt', Math.abs(offset)) : '');
  const rGroups = { all: 'rule_cond_group_all', any: 'rule_cond_group_any', not: 'rule_cond_group_not' };
  const rPlaceName = (id) => state.rules.places.find((p) => p.id === id)?.name || S('rule_unknown');
  const rMonthDay = (month, day) => new Intl.DateTimeFormat(appLang(), { month: 'short', day: 'numeric' }).format(new Date(2024, month - 1, day));
  const rCondValue = (c) => R_COND[c.k]?.ok(c) ?? null;
  function rGroupValue(op, values) {
    if (!values.length) return true;
    if (op === 'all') return values.includes(false) ? false : values.includes(null) ? null : true;
    if (values.includes(true)) return op === 'any';
    return values.includes(null) ? null : op === 'not';
  }
  const rEvalGroup = (conditions, op = 'all') => rGroupValue(op, conditions.map(rCondValue));
  const R_COND = {
    compare: { name: () => S('rule_choose_signal'), txt: rSignalTxt, ok: (c) => rCompare(c.op, rRead(c.sig), c.v) },
    group: { def: { op: 'all', children: [] }, name: () => S('rule_cond_group_all'),
      txt: (c) => S(rGroups[c.op]) + (c.children.length ? ' · ' + c.children.map((v) => rTxt('cond', v)).join(c.op === 'all' ? S('rule_and') : S('rule_or')) : ''),
      ok: (c) => rEvalGroup(c.children, c.op) },
    season: { def: { m0: 12, d0: 1, m1: 2, d1: 28 }, name: () => S('rule_cond_season'),
      txt: (c) => S('rule_season_fmt', rMonthDay(c.m0, c.d0), rMonthDay(c.m1, c.d1)),
      ok: (c) => {
        const n = new Date(), day = (n.getMonth() + 1) * 100 + n.getDate(), start = c.m0 * 100 + c.d0, end = c.m1 * 100 + c.d1;
        return start <= end ? day >= start && day <= end : day >= start || day <= end;
      } },
    variable: { def: { name: '', op: 'yes', v: 0 }, name: () => S('rule_cond_variable'),
      txt: (c) => (c.name || S('rule_cond_variable')) + ' · ' + S(rOps[c.op]) + (['yes', 'no'].includes(c.op) ? '' : ' ' + c.v),
      ok: (c) => {
        const value = Object.hasOwn(state.rules.variables, c.name) ? state.rules.variables[c.name] : null;
        if (value == null) return null;
        if (c.op === 'yes' || c.op === 'no') {
          const bool = [true, 1, '1', 'true'].includes(value) ? true : [false, 0, '0', 'false'].includes(value) ? false : null;
          return rCompare(c.op, bool);
        }
        return rCompare(c.op, +value, c.v);
      } },
    place: { def: { id: '', op: 'yes' }, name: () => S('rule_cond_place'),
      txt: (c) => S(c.op === 'yes' ? 'rule_in_place_fmt' : 'rule_out_place_fmt', rPlaceName(c.id)),
      ok: (c) => rCompare(c.op, state.rules.places.find((p) => p.id === c.id)?.inside) },
    time_range: { cat: 'time', def: { a: [22, 0], b: [6, 0] }, name: () => S('rule_cond_time'), txt: (c) => S('rule_range_fmt', hm(c.a[0], c.a[1]), hm(c.b[0], c.b[1])),
      ok: (c) => { const n = new Date(), x = n.getHours() * 60 + n.getMinutes(), a = c.a[0] * 60 + c.a[1], b = c.b[0] * 60 + c.b[1]; return a === b || (a < b ? x >= a && x < b : x >= a || x < b); } },
    days: { cat: 'time', def: { d: [1, 2, 3, 4, 5] }, name: () => S('rule_cond_days'), txt: (c) => (c.d.length === 7 ? S('rule_every_day') : c.d.map(dayName).join(', ')), ok: (c) => c.d.includes(new Date().getDay() || 7) },
    sun_up: { cat: 'time', def: { is: true }, name: () => S('rule_sig_sun_up'), txt: (c) => S(c.is ? 'rule_yes_fmt' : 'rule_no_fmt', S('rule_sig_sun_up')), ok: (c) => sunUp() === c.is },
    random: { cat: 'time', def: { p: 50 }, name: () => S('rule_cond_random'), txt: (c) => S('rule_random_fmt', c.p), ok: (c) => Math.random() * 100 < c.p },
    temp_below: { cat: 'car', def: { v: 5 }, name: () => R_TRG.temp_below.name(), txt: (c) => R_TRG.temp_below.txt(c), ok: (c) => car().outside < c.v },
    temp_above: { cat: 'car', def: { v: 28 }, name: () => R_TRG.temp_above.name(), txt: (c) => R_TRG.temp_above.txt(c), ok: (c) => car().outside > c.v },
    alt_below: { cat: 'places', def: { v: 500 }, name: () => R_TRG.alt_below.name(), txt: (c) => R_TRG.alt_below.txt(c), ok: (c) => altM() < c.v },
    alt_above: { cat: 'places', def: { v: 1000 }, name: () => R_TRG.alt_above.name(), txt: (c) => R_TRG.alt_above.txt(c), ok: (c) => altM() > c.v },
    soc_below: { cat: 'charge', def: { v: 20 }, name: () => R_TRG.soc_below.name(), txt: (c) => R_TRG.soc_below.txt(c), ok: (c) => car().soc < c.v },
    soc_above: { def: { v: 80 }, name: () => S('rule_sig_soc'), txt: (c) => R_TRG.soc_above.txt(c), ok: (c) => car().soc > c.v },
    ready: { cat: 'car', def: { is: true }, name: () => S('rule_sig_ready'), txt: (c) => S(c.is ? 'rule_yes_fmt' : 'rule_no_fmt', S('rule_sig_ready')), ok: (c) => !!car().ready === c.is },
    drive_mode: { cat: 'car', def: { m: 'ECO' }, name: () => S('rule_sig_drive_mode'), txt: (c) => S('rule_set_fmt', S('rule_sig_drive_mode'), driveName(c.m)), ok: (c) => car().driveMode === c.m }
  };
  const R_ACT = {
    set: { cat: 'climate', def: { key: 'hvac', v: true }, name: () => S('rule_choose_setting'),
      txt: (a) => a.variable ? S('rule_set_from_var_fmt', rSetName(a.key), a.variable) : S('rule_set_fmt', rSetName(a.key), valTxt(a.key, a.v)) },
    profile: { cat: 'driving', name: () => S('rule_subject_profile'), txt: (a) => S('rule_act_profile_fmt', profName(a.id)) },
    brightness: { cat: 'screen', ok: (k) => k.bri, def: { v: 60 }, name: () => S('rule_sig_brightness'), txt: (a) => S('rule_set_fmt', S('rule_sig_brightness'), a.v + ' %') },
    volume: { cat: 'screen', def: { v: 10 }, name: () => S('rule_sig_volume'), txt: (a) => S('rule_set_fmt', S('rule_sig_volume'), a.v) },
    windows: { cat: 'comfort', def: { close: true }, name: () => S('rule_act_windows'), txt: (a) => S(a.close ? 'shortcuts_action_windows_close' : 'shortcuts_action_windows_open') },
    shortcut: { cat: 'shortcuts', def: { a: 'HVAC_POPUP' }, name: () => S('rule_choose_shortcut'), txt: (a) => S(ACTION_KEY[a.a] || 'rule_unknown') },
    run_rule: { cat: 'shortcuts', name: () => S('rule_act_rule'), txt: (a) => S('rule_run_fmt', ruleName(a.id)) },
    notify: { cat: 'screen', def: { msg: '' }, name: () => S('rule_act_notify'), txt: (a) => S('rule_act_notify_fmt', a.msg) },
    speak: { cat: 'screen', def: { msg: '' }, name: () => S('rule_act_speak'), txt: (a) => S('rule_speak_fmt', a.msg) },
    confirm: { cat: 'flow', def: { msg: '', s: 15, then: [], else: [{ k: 'stop' }], none: [{ k: 'stop' }] }, name: () => S('rule_act_confirm'), txt: (a) => S('rule_confirm_fmt', a.msg) },
    wait: { cat: 'flow', def: { s: 10 }, name: () => S('rule_act_wait'), txt: (a) => S('rule_act_wait_fmt', a.s) },
    wait_until: { cat: 'flow', def: { s: 60, until: [] }, name: () => S('rule_act_wait_until'), txt: (a) => S('rule_wait_until_fmt', rConditionSummary(a), a.s) },
    if: { cat: 'flow', name: () => S('rule_act_if'), txt: (a) => S('rule_act_if_fmt', rConditionSummary(a)) },
    repeat: { cat: 'flow', def: { count: 2, then: [] }, name: () => S('rule_act_repeat'), txt: (a) => S('rule_repeat_fmt', a.count) },
    stop: { cat: 'flow', name: () => S('rule_act_stop'), txt: () => S('rule_act_stop') },
    media: { cat: 'screen', def: { play: false }, name: () => S('rule_subject_playback'), txt: (a) => S(a.play ? 'rule_act_media_play' : 'rule_act_media_pause') },
    android: { def: { w: 'home' }, name: () => S('rule_act_android'), txt: (a) => {
      if (a.w === 'close' && a.target) return S('rule_close_app_fmt', a.target);
      if (a.w === 'settings' && a.target) return S('rule_open_settings_fmt', S('rule_settings_page_' + a.target));
      return S(R_ANDROID[a.w] || 'rule_unknown');
    } },
    sound: { cat: 'media', def: { sound: 'beep', volume: 70 }, name: () => S('rule_act_sound'),
      txt: (a) => S('rule_play_sound_fmt', rSoundChoices().find(([id]) => id === (a.sound || 'beep'))?.[1] || S('rule_unknown')) },
    open_app: { def: { target: '' }, name: () => S('rule_act_app'), txt: (a) => S('rule_open_app_fmt', a.target) },
    custom: { def: { id: '' }, name: () => S('rule_act_custom'), txt: (a) => S('rule_custom_shortcut_fmt', customName(a.id)) },
    navigate: { def: { id: '' }, name: () => S('rule_act_navigate'), txt: (a) => S('rule_navigate_fmt', rPlaceName(a.id)) },
    variable: { def: { name: '', op: 'true', v: 0 }, name: () => S('rule_act_variable'),
      txt: (a) => a.op === 'add' ? S('rule_var_add_fmt', a.name, (a.v >= 0 ? '+' : '') + a.v) :
        a.name + ' = ' + (a.op === 'number' ? a.v : S('rule_var_' + a.op)) },
    save_value: { def: { sig: 'SOC', name: '' }, name: () => S('rule_act_save_value'), txt: (a) => S('rule_save_value_fmt', rSignalName(a.sig), a.name) },
    stop_rule: { cat: 'shortcuts', name: () => S('rule_rule_stop'), txt: (a) => S('rule_stop_rule_fmt', ruleName(a.id)) },
    rule_enable: { def: { on: true, id: '' }, name: () => S('rule_act_rule'), txt: (a) => S(a.on ? 'rule_enable_fmt' : 'rule_disable_fmt', ruleName(a.id)) },
    abrp: { def: { on: true, id: '' }, name: () => S('abrp_rule_action'), txt: (a) => a.on ?
      S('abrp_rule_start_fmt', state.rules.accounts.find((r) => r.id === a.id)?.name || S('abrp_account_missing')) : S('abrp_rule_stop') }
  };
  const R_ANDROID = { home: 'rule_android_home', back: 'rule_android_back', close: 'rule_android_close_app', settings: 'rule_android_settings' };
  const R_ANDROID_PAGES = ['wifi', 'bluetooth', 'hotspot', 'sound', 'display', 'apps', 'accessibility', 'date', 'language', 'storage'];
  const rClosableApps = () => APPS.filter((p) => !['MG Launcher', 'Bluetooth', 'Radio', 'Settings', 'Files'].includes(p));
  const rVariableName = (name) => (name || '').trim().toUpperCase().slice(0, 32);
  const rSoundChoices = () => [['beep', S('rule_sound_beep')], ...state.rules.sounds.map((s) => [s.id, s.name]),
    ...state.sound.slots.flatMap((s, i) => s.file ? [['page:' + i, S('rule_sound_page_fmt', s.file)]] : [])];
  const rConditions = (a) => a.conditions || a.until || (a.c ? [a.c] : []);
  const rConditionText = (list, op = 'all') => {
    if (!list.length) return S('rule_always');
    const text = list.map((c) => rTxt('cond', c)).join(S(op === 'all' ? 'rule_and' : 'rule_or'));
    return op === 'not' ? S('rule_none_fmt', text) : text;
  };
  const rConditionSummary = (a) => rConditionText(rConditions(a), a.conditionOp);
  /** Les moments : un déclencheur qui n'est pas un état n'a pas de « Pendant ». */
  const R_MOMENTS = ['app_start', 'time', 'every', 'sunrise', 'sunset', 'manual'];
  const R_TRIGGER_LABELS = {
    READY: { yes: 'rule_trg_ready_on', no: 'rule_trg_ready_off' },
    CHARGING: { yes: 'rule_trg_charge_start', no: 'rule_trg_charge_end' },
    PLUGGED: { yes: 'rule_trg_plugged', no: 'rule_trg_unplugged' },
    LOCKED: { yes: 'rule_trg_locked', no: 'rule_trg_unlocked' },
    BT_DEVICE: { is: 'rule_trg_phone', not: 'rule_trg_phone_off' },
    PROJECTION_PHONE: { is: 'rule_trg_phone', not: 'rule_trg_phone_off' }
  };
  /** Ordre des catégories de la grande fenêtre (Cat de l'éditeur). */
  const R_CATS = ['car', 'time', 'places', 'driving', 'battery', 'climate', 'comfort', 'adas', 'media', 'screen_sound', 'screen_apps', 'connections', 'shortcuts', 'flow', 'system', 'advanced'];
  /**
   * Les tuiles d'une fenêtre de choix (2026-11-12) : une par option (capteur, réglage, action…),
   * avec ses modes — un mode s'applique au toucher, plusieurs se choisissent ensuite. Pour les
   * actions, un réglage et les raccourcis qui agissent sur la même chose ne font qu'une tuile.
   */
  function rSubjects(kind, path = kind) {
    const k = caps(), out = [];
    const subj = (id, cat, name, modes) => { const m = modes.filter(Boolean); if (m.length) out.push({ id, cat, name, modes: m }); };
    const md = (label, key, pre) => ({ label, k: key, pre: pre || {} });
    const depth = (path.match(kind === 'cond' ? /\.children/g : /\.(then|else|none)/g) || []).length;
    if (kind !== 'act') {
      const trigger = kind === 'trg';
      for (const [id, sig] of rSignals()) {
        const label = rSignalName(id);
        const pre = sig.type === 'number' ? { v: sig.number[2] } : { v: sig.choices?.()[0]?.[0] ?? '' };
        const ops = sig.type === 'bool' ? ['yes', 'no'] : sig.type === 'number' ? ['above', 'below'] : ['is', 'not'];
        const trgLabels = { yes: 'rule_mode_to_true', no: 'rule_mode_to_false', above: 'rule_mode_above', below: 'rule_mode_below', is: 'rule_mode_becomes', not: 'rule_mode_stops' };
        let modes = ops.map((op) => md(S(trigger ? R_TRIGGER_LABELS[id]?.[op] || trgLabels[op] : rOps[op]), 'compare', { sig: id, op, ...pre }));
        if (trigger && id === 'GEAR') modes.unshift(md(S('rule_trg_gear_p'), 'compare', { sig: id, op: 'is', v: 'P' }),
          md(S('rule_trg_gear_d'), 'compare', { sig: id, op: 'is', v: 'D' }));
        if (trigger && id === 'FRONT_DOOR') modes = [md(S('rule_event_door'), 'door'), md(S('rule_event_door_close'), 'door_close')];
        if (trigger && (sig.type !== 'number' || sig.changes)) modes.push(md(S(id === 'PROFILE' ? 'rule_trg_profile_changes' :
          sig.type === 'bool' ? 'rule_mode_both' : 'rule_mode_change'), 'changed', { sig: id }));
        if (id === 'PROJECTION') ['is', 'not'].forEach((op) => modes.push(md(S(trigger ? R_TRIGGER_LABELS.PROJECTION_PHONE[op] : op === 'is' ? 'rule_projection_with' : 'rule_projection_without'), 'compare', { sig: 'PROJECTION_PHONE', op, v: state.bt.devices[0]?.mac ?? '' })));
        subj('sig:' + id, sig.cat, label, modes);
      }
    }
    if (kind === 'trg') {
      subj('app_start', 'car', S('rule_event_app_start'), [md(S('rule_event_app_start'), 'app_start')]);
      subj('time', 'time', S('rule_trg_time'), [md(S('rule_trg_time'), 'time')]);
      subj('every', 'time', S('rule_trg_every'), [md(S('rule_trg_every'), 'every')]);
      subj('sun', 'time', S('rule_trg_sun'), [md(S('rule_sunrise'), 'sunrise'), md(S('rule_sunset'), 'sunset')]);
      subj('place', 'places', S('rule_trg_place'), [md(S('rule_place_inside'), 'place', { op: 'yes' }), md(S('rule_place_outside'), 'place', { op: 'no' })]);
      subj('manual', 'advanced', S('rule_trg_manual'), [md(S('rule_trg_manual'), 'manual')]);
    } else if (kind === 'cond') {
      subj('time_range', 'time', S('rule_cond_time'), [md(S('rule_cond_time'), 'time_range')]);
      subj('days', 'time', S('rule_cond_days'), [md(S('rule_cond_days'), 'days')]);
      subj('season', 'time', S('rule_cond_season'), [md(S('rule_cond_season'), 'season')]);
      subj('place', 'places', S('rule_cond_place'), [md(S('rule_place_inside'), 'place', { op: 'yes' }), md(S('rule_place_outside'), 'place', { op: 'no' })]);
      subj('variable', 'flow', S('rule_cond_variable'), [md(S('rule_cond_variable'), 'variable')]);
      subj('random', 'flow', S('rule_cond_random'), [md(S('rule_cond_random'), 'random')]);
      if (depth < 2 && !/\.until$/.test(path)) Object.entries(rGroups).forEach(([op, key]) => subj('group:' + op, 'flow', S(key), [md(S(key), 'group', { op })]));
    } else {
      const av = availableActions(), used = new Set(['NONE', 'APPLY_PROFILE', 'OPEN_APP', 'OPEN_CUSTOM_APP', 'CUSTOM', 'RUN_RULE', 'ANDROID_SETTINGS']);
      const sc = (a, label) => { if (!av.includes(a)) return null; used.add(a); return Object.assign(md(label || S(ACTION_KEY[a]), 'shortcut', { a }), { w: S(ACTION_KEY[a]) }); };
      const one = (a, cat) => { const m = sc(a); if (m) subj('sc:' + a, cat, m.label, [m]); };
      const tog = S('rule_act_mode_toggle'), cyc = S('rule_act_mode_cycle'), up = S('rule_act_mode_up'), dn = S('rule_act_mode_down'), setL = S('rule_act_mode_set');
      const reg = (key, cat, ...more) => subj('set:' + key, cat, rSetName(key), [SET_KEYS[key].ok(k) ? md(setL, 'set', { key }) : null, ...more]);
      const tile = (key, cat) => subj(key, cat, R_ACT[key].name(), [md(R_ACT[key].name(), key)]);
      used.add('WINDOWS_OPEN_ALL'); used.add('WINDOWS_CLOSE_ALL');
      subj('windows', 'car', S('rule_act_windows'), [md(S('shortcuts_action_windows_open'), 'windows', { close: false }), md(S('shortcuts_action_windows_close'), 'windows', { close: true }),
        sc('WINDOWS_PULSE_OPEN'), sc('WINDOWS_PULSE_CLOSE')]);
      subj('profile', 'car', S('rule_subject_profile'), state.profiles.map((p) => md(S('rule_act_profile_fmt', p.name), 'profile', { id: p.id })).concat([sc('PROFILE_CYCLE'), sc('PROFILE_PICKER')]));
      one('VEHICLE_POWER_OFF', 'car');
      reg('drive_mode', 'driving', sc('DRIVE_MODE_CYCLE', cyc));
      reg('regen', 'driving', sc('REGEN_CYCLE', cyc));
      reg('one_pedal', 'driving', sc('ONE_PEDAL', tog));
      reg('energy_saving', 'driving', sc('ENERGY_SAVING_TOGGLE', tog));
      reg('battery_heat', 'battery', sc('BATTERY_HEAT_TOGGLE', tog));
      reg('charge_limit', 'battery');
      reg('charge_current', 'battery'); reg('charge_control', 'battery'); reg('charge_port_lock', 'battery');
      one('CHARGE_POPUP', 'battery');
      reg('hvac', 'climate', sc('HVAC_TOGGLE', tog)); reg('ac', 'climate', sc('HVAC_AC_TOGGLE', tog));
      reg('hvac_auto', 'climate'); reg('hvac_eco', 'climate');
      reg('hvac_temp', 'climate', sc('HVAC_TEMP_UP', up), sc('HVAC_TEMP_DOWN', dn));
      reg('hvac_fan', 'climate', sc('HVAC_FAN_UP', up), sc('HVAC_FAN_DOWN', dn));
      reg('air_flow', 'climate'); reg('auto_volume', 'climate', sc('HVAC_AUTO_VOLUME_CYCLE', cyc));
      reg('recirc', 'climate', sc('HVAC_RECIRC_CYCLE', cyc));
      reg('defrost_front', 'climate', sc('DEFROST_FRONT_TOGGLE', tog)); reg('defrost_rear', 'climate', sc('DEFROST_REAR_TOGGLE', tog));
      ['HVAC_POPUP', 'PRE_CLIMATE'].forEach((a) => one(a, 'climate'));
      reg('seat_left', 'comfort', sc('SEAT_HEAT_LEFT_CYCLE', cyc)); reg('seat_right', 'comfort', sc('SEAT_HEAT_RIGHT_CYCLE', cyc));
      reg('steering', 'comfort', sc('STEERING_HEAT_TOGGLE', tog));
      reg('auto_high_beam', 'adas', sc('AUTO_HIGH_BEAM_TOGGLE', tog));
      reg('aeb', 'adas', sc('AEB_CYCLE', cyc)); reg('tsr', 'adas', sc('TSR_TOGGLE', tog));
      reg('esc', 'adas', sc('ESC_TOGGLE', tog)); reg('drowsiness', 'adas', sc('DROWSINESS_TOGGLE', tog));
      reg('overspeed_alarm', 'adas', sc('OVERSPEED_ALARM', tog)); reg('speed_limit_tone', 'adas', sc('SPEED_LIMIT_TONE', tog));
      ['DROWSINESS_SEN_CYCLE', 'SOUND_WARNING', 'ADAS_CYCLE'].forEach((a) => one(a, 'adas'));
      subj('playback', 'media', S('rule_subject_playback'), [md(S('rule_act_media_play'), 'media', { play: true }), md(S('rule_act_media_pause'), 'media', { play: false }), sc('MEDIA_PLAY_PAUSE', tog)]);
      ['MEDIA_NEXT', 'MEDIA_PREVIOUS', 'AUDIO_SOURCE_CYCLE'].forEach((a) => one(a, 'media'));
      tile('sound', 'media');
      reg('brightness', 'screen_sound', sc('BRIGHTNESS_UP', up), sc('BRIGHTNESS_DOWN', dn));
      reg('volume', 'screen_sound', md(rSetName('volume_step'), 'set', { key: 'volume_step' }), sc('VOLUME_UP', up), sc('VOLUME_DOWN', dn));
      one('QUICK_SETTINGS', 'screen_apps');
      one('THEME_TOGGLE', 'screen_apps');
      ['notify', 'open_app'].forEach((key) => tile(key, 'screen_apps'));
      Object.keys(R_ANDROID).forEach((w) => subj('android:' + w, 'screen_apps', S(R_ANDROID[w]), [md(S(R_ANDROID[w]), 'android', { w })]));
      ['wifi', 'bluetooth', 'hotspot'].forEach((key) => reg(key, 'connections'));
      one('PROJECTION', 'connections');
      tile('abrp', 'connections'); tile('navigate', 'screen_apps'); tile('custom', 'shortcuts');
      subj('rule', 'shortcuts', S('rule_act_rule'), [md(S('rule_rule_run'), 'run_rule'), md(S('rule_rule_stop'), 'stop_rule'),
        md(S('rule_rule_enable'), 'rule_enable', { on: true }), md(S('rule_rule_disable'), 'rule_enable', { on: false })]);
      av.filter((a) => !used.has(a)).forEach((a) => one(a, 'shortcuts'));
      ['variable', 'save_value', 'confirm', 'wait', 'wait_until', 'stop'].forEach((key) => tile(key, 'flow'));
      if (depth < 2) ['if', 'repeat'].forEach((key) => tile(key, 'flow'));
    }
    return out;
  }
  /** Durée lisible (« 45 s », « 2 min », « 2 min 30 s »), comme l'éditeur. */
  const rDur = (sec) => (sec < 60 ? S('rule_seconds_fmt', sec) : sec % 60 ? S('rule_minutes_fmt', Math.floor(sec / 60)) + ' ' + S('rule_seconds_fmt', sec % 60) : S('rule_minutes_fmt', sec / 60));
  const R_DEF = { trg: R_TRG, cond: R_COND, act: R_ACT };
  const rItem = (kind, it) => R_DEF[kind][it.k];
  const rTxt = (kind, it) => {
    const d = rItem(kind, it); if (!d) return S('rule_unknown');
    const t = d.txt(it);
    return kind === 'trg' && it.for > 0 ? S('rule_for_fmt', t, it.for) : t;
  };
  const rClone = (o) => JSON.parse(JSON.stringify(o));
  /** Liste de la section, d'une branche d'action ou d'un groupe de conditions. */
  function rList(rule, path) {
    const ps = path.split('.');
    let l = rule[ps[0]];
    for (let i = 1; i < ps.length; i += 2) l = l[+ps[i]][ps[i + 1]];
    return l;
  }
  function rFits(kind, item, path, ruleId) {
    const depth = (path.match(kind === 'cond' ? /\.children/g : /\.(then|else|none)/g) || []).length;
    if (kind === 'cond' && /\.until$/.test(path) && item.k === 'group') return false;
    if (kind === 'cond') {
      const fits = (c, at) => c.k !== 'group' || (at < 2 && c.children.every((child) => fits(child, at + 1)));
      return fits(item, depth);
    }
    if (kind !== 'act') return true;
    const fits = (a, at) => {
      if (['run_rule', 'stop_rule'].includes(a.k) && a.id === ruleId) return false;
      if (a.k !== 'if' && a.k !== 'repeat' && a.k !== 'confirm') return true;
      return at < 2 && [...(a.then || []), ...(a.else || []), ...(a.none || [])].every((child) => fits(child, at + 1));
    };
    return fits(item, depth);
  }
  /** Texte de résumé d'une action : un bloc Si / Sinon dit ce qu'il fait (« si X → A ; sinon → B »). */
  const unq = (t) => t.replace(/^"|"$/g, '');
  function rSumAct(a) {
    if (a.k !== 'if' && a.k !== 'repeat') return rTxt('act', a);
    const l = (x) => (x.length ? x.map(rSumAct).join(' · ') : '—');
    if (a.k === 'repeat') return rTxt('act', a) + ' · ' + l(a.then);
    return S('rule_sum_if_fmt', rConditionSummary(a), l(a.then)) + (a.else.length ? unq(S('rule_sum_else_fmt', l(a.else))) : '');
  }
  function rNormalizeActions(list) {
    for (const a of list) {
      if (a.k === 'if' && !a.conditions) { a.conditions = a.c ? [a.c] : []; delete a.c; }
      // Ancienne question (sans branche) : Oui continue, Non arrête, sans réponse selon son réglage (withConfirmBranches).
      if (a.k === 'confirm' && !a.then) { Object.assign(a, { then: [], else: [{ k: 'stop' }], none: a.timeoutAnswer ? [] : [{ k: 'stop' }] }); delete a.timeoutAnswer; }
      if (a.then) rNormalizeActions(a.then);
      if (a.else) rNormalizeActions(a.else);
      if (a.none) rNormalizeActions(a.none);
    }
  }
  function rSummary(r) {
    const join = (l, kind, sep) => (l.length ? l.map((x) => (kind === 'act' ? rSumAct(x) : rTxt(kind, x))).join(sep) : null);
    return S('rule_summary_fmt', join(r.trg, 'trg', S('rule_or')) || '—', rConditionText(r.cond, r.conditionOp), join(r.act, 'act', ' · ') || '—');
  }
  /** Modèles (CustomRuleTemplates) : de quoi démarrer, à adapter dans l'éditeur. */
  function rTemplates() {
    const p0 = state.profiles[0];
    return [
      { id: 'blank', name: S('rule_tpl_blank'), trg: [], cond: [], act: [] },
      { id: 'startup', name: S('rule_tpl_startup'), trg: [{ k: 'app_start' }], cond: [], act: [{ k: 'notify', msg: S('rule_tpl_startup_msg') }] },
      { id: 'morning', name: S('rule_tpl_morning'), trg: [{ k: 'time', h: 7, m: 30 }], cond: [{ k: 'days', d: [1, 2, 3, 4, 5] }, { k: 'temp_below', v: 5 }],
        act: [{ k: 'set', key: 'hvac', v: true }, { k: 'set', key: 'hvac_temp', v: 22 }].concat(caps().heatSeat ? [{ k: 'set', key: 'seat_left', v: caps().seatOnOff ? 3 : 2 }] : []).concat([{ k: 'notify', msg: S('rule_tpl_morning_msg') }]) },
      { id: 'hot', name: S('rule_tpl_hot'), trg: [{ k: 'temp_above', v: 28 }], cond: [{ k: 'ready', is: true }], act: [{ k: 'set', key: 'ac', v: true }, { k: 'notify', msg: S('rule_tpl_hot_msg') }] },
      { id: 'steering', name: S('rule_tpl_steering_timer'), trg: [{ k: 'steering_on', for: 900 }], cond: [], act: [{ k: 'set', key: 'steering', v: false }, { k: 'notify', msg: S('rule_tpl_steering_timer_msg') }], need: 'heatWheel' },
      { id: 'seat', name: S('rule_tpl_seat_timer'), trg: [{ k: 'seat_above', v: 0, for: 1200 }], cond: [], act: [{ k: 'set', key: 'seat_left', v: 0 }, { k: 'notify', msg: S('rule_tpl_seat_timer_msg') }], need: 'heatSeat' },
      { id: 'sun', name: S('rule_tpl_brightness_sun'), trg: [{ k: 'sunrise' }, { k: 'sunset' }, { k: 'ready' }], cond: [],
        act: [{ k: 'if', c: { k: 'sun_up', is: true }, then: [{ k: 'brightness', v: 80 }], else: [{ k: 'brightness', v: 25 }] }] },
      p0 ? { id: 'profile', name: S('rule_subject_profile') + ' · ' + p0.name, trg: [{ k: 'manual' }], cond: [], act: [{ k: 'profile', id: p0.id }] } : null
    ].filter((t) => t && !(t.need && !caps()[t.need]));
  }
  function rNew(tpl) {
    return { id: uid(), name: tpl.id === 'blank' ? S('rule_name_default_fmt', state.rules.list.length + 1) : tpl.name, on: true, trg: rClone(tpl.trg), cond: rClone(tpl.cond), act: rClone(tpl.act),
      opt: { ready: false, restart: false, cooldown: 0 }, last: null };
  }

  // Moteur : déclencheurs « évènement » appelés par la maquette, déclencheurs à valeur relevés
  // chaque seconde (« devient vrai » exige d'avoir vu faux), heures à la minute près.
  const rSeen = {};
  let rMinute = null;
  const rActive = new Map();
  const rLastRun = new Map();
  function rulesOn() { return state.rules.engine && !garage(); }
  function ruleEvent(ev) {
    if (!rulesOn()) return;
    // Avec une durée, l'évènement devient un état suivi chaque seconde (ruleTick).
    state.rules.list.forEach((r) => { if (r.on && r.trg.some((t) => t.k === ev && !(t.for > 0))) runRule(r, R_TRG[ev].txt({})); });
  }
  function ruleTick() {
    const c = car();
    c.ruleReadyAt = c.ready ? c.ruleReadyAt || Date.now() : null;
    if (!rulesOn()) return;
    const n = new Date(), mk = n.getHours() * 60 + n.getMinutes(), newMin = mk !== rMinute;
    const [rise, set] = sunTimes(n);
    state.rules.list.forEach((r) => {
      if (!r.on) return;
      r.trg.forEach((t, i) => {
        const d = R_TRG[t.k]; if (!d) return;
        const key = r.id + ':' + i;
        if (d.chg) {
          // « Change » : la nouvelle valeur doit tenir la durée ; revenir avant l'annule.
          const v = d.chg(t), s = rSeen[key];
          if (v == null) { delete rSeen[key]; return; }
          if (!s) { rSeen[key] = { v, pend: undefined, since: 0 }; return; }
          if (v === s.v) { s.pend = undefined; return; }
          if (s.pend !== v) { s.pend = v; s.since = Date.now(); }
          if (Date.now() - s.since >= (t.for || 0) * 1000) { s.v = v; s.pend = undefined; runRule(r, rTxt('trg', t)); }
        } else if (d.val || (t.for > 0 && d.st)) {
          // « Devient vrai » : il faut avoir vu faux, puis vrai pendant la durée choisie.
          const reading = d.val ? d.val(t) : d.st(t);
          if (reading == null) { delete rSeen[key]; return; }
          const v = Boolean(reading), s = rSeen[key] || (rSeen[key] = { v: null, since: 0, fired: false, armed: !!d.hold });
          if (v !== s.v) { s.since = Date.now(); s.fired = false; }
          s.v = v;
          if (!v) { s.armed = true; return; }
          if (s.fired || !s.armed) return;
          const hold = t.for > 0 ? t.for : d.hold ? d.hold(t) : 0;
          if (Date.now() - s.since >= hold * 1000) { s.fired = true; runRule(r, rTxt('trg', t)); }
        } else if (newMin && rMinute !== null) {
          if (t.k === 'time' && mk === t.h * 60 + t.m) runRule(r, d.txt(t));
          if (t.k === 'every' && mk % t.min === 0) runRule(r, d.txt(t));
          if (t.k === 'sunrise' || t.k === 'sunset') {
            const minute = Math.round((t.k === 'sunrise' ? rise : set) * 60) + (t.offset || 0);
            if (mk === (minute + 1440) % 1440) runRule(r, d.txt(t));
          }
        }
      });
    });
    rMinute = mk;
  }
  setInterval(ruleTick, 1000);
  function rPause(job, ms) {
    return new Promise((ok) => {
      const id = setTimeout(ok, ms);
      job.wake = () => { clearTimeout(id); ok(); };
    });
  }
  function rStop(id) {
    const job = rActive.get(id);
    if (!job) return;
    job.stopped = true;
    job.wake?.();
  }
  /** Une exécution : conditions (sauf Tester), puis les actions de haut en bas, dans le journal. */
  async function runRule(r, why, test) {
    const j = [], t0 = Date.now();
    let ok = 0, ko = 0, sent = 0, count = 0;
    j.push('▶ ' + (why || S('rule_test')));
    if (!test) {
      if (r.opt && r.opt.ready && !car().ready) { j.push('■ ' + S('rule_opt_ready')); return rDone(r, j, 0, 0, { short: S('rule_skip_short_not_ready'), long: S('rule_skip_not_ready'), by: why }); }
      const values = r.cond.map(rCondValue);
      r.cond.forEach((c, i) => j.push((values[i] === true ? '✓ ' : values[i] === false ? '✗ ' : '? ') + rTxt('cond', c)));
      if (rGroupValue(r.conditionOp || 'all', values) !== true) {
        return rDone(r, j, 0, 0, { short: S('rule_skip_short_conditions'), long: S('rule_skip_conditions_fmt', rConditionText(r.cond, r.conditionOp)), by: why });
      }
      const cooldown = (r.opt?.cooldown || 0) * 60000;
      if (cooldown && t0 - (rLastRun.get(r.id) || 0) < cooldown) {
        return rDone(r, j, 0, 0, { short: S('rule_skip_short_cooldown'), long: S('rule_skip_cooldown_fmt', r.opt.cooldown), by: why });
      }
    }
    if (rActive.has(r.id)) {
      if (!r.opt?.restart) return rDone(r, j, 0, 0, { short: S('rule_skip_short_busy'), long: S('rule_skip_busy'), by: why });
      rStop(r.id);
    }
    const job = { stopped: false, wake: null };
    rActive.set(r.id, job);
    if (!test) rLastRun.set(r.id, t0);
    const steps = async (list) => {
      for (const a of list) {
        job.wake = null;
        if (job.stopped || ++count > 200) return false;
        if (a.k === 'stop') { j.push('■ ' + S('rule_act_stop')); return false; }
        if (a.k === 'if') {
          const v = rEvalGroup(rConditions(a), a.conditionOp);
          j.push('? ' + rTxt('act', a) + ' → ' + (v == null ? '?' : S(v ? 'rule_on' : 'rule_off')));
          if (v != null && await steps(v ? a.then : a.else) === false) return false;
          continue;
        }
        if (a.k === 'repeat') {
          j.push('↻ ' + rTxt('act', a));
          for (let i = 0; i < a.count; i++) if (await steps(a.then) === false) return false;
          continue;
        }
        if (a.k === 'wait') { j.push('… ' + rTxt('act', a)); await rPause(job, a.s * 1000); continue; }
        if (a.k === 'wait_until') {
          const limit = Date.now() + a.s * 1000;
          let ready = rEvalGroup(rConditions(a));
          while (!job.stopped && ready !== true && Date.now() < limit) {
            await rPause(job, 1000);
            ready = rEvalGroup(rConditions(a));
          }
          j.push((ready === true ? '✓ ' : '… ') + rTxt('act', a)); continue;
        }
        if (a.k === 'confirm') {
          // Un bloc depuis #301 : une branche par réponse, puis la suite ; bandeau remplacé ou règle arrêtée, rien ne part.
          if (!a.then) rNormalizeActions([a]);
          const s = activeSim();
          const ans = s ? await new Promise((done) => {
            const result = s.ruleAsk(a.msg, a.s ?? 15, r.name);
            job.wake = () => { if (s.ui.dialog?.type === 'rAsk') { const d = s.ui.dialog; s.ui.dialog = null; s.render(); d.done('stop'); } done('stop'); };
            result.then(done);
          }) : 'stop';
          j.push((ans === 'yes' ? '✓ ' : ans === 'no' ? '✗ ' : ans === 'none' ? '… ' : '■ ') + rTxt('act', a));
          if (ans === 'stop') return false;
          if (await steps(ans === 'yes' ? a.then || [] : ans === 'no' ? a.else || [] : a.none || []) === false) return false;
          continue;
        }
        // Fait (✓), seulement envoyé (↗) ou refusé (✗), avec la raison (2026-11-14).
        const res = rResult(a);
        if (res.o === 'ok') ok++; else if (res.o === 'sent') sent++; else ko++;
        j.push((res.o === 'ok' ? '✓ ' : res.o === 'sent' ? '↗ ' : '✗ ') + rTxt('act', a) + (res.why ? ' — ' + res.why : ''));
      }
      return true;
    };
    try {
      await steps(r.act);
      if (!job.stopped) return rDone(r, j, ok, ko, false, t0, test, sent);
    } finally {
      if (rActive.get(r.id) === job) rActive.delete(r.id);
    }
  }
  function rDone(r, j, ok, ko, skipped, t0, test, sent) {
    // Un refus reste sur la carte jusqu'à la prochaine exécution (RuleHistory.skipIsNewer).
    if (!skipped) { r.last = { at: nowHM(), ok, ko, sent: sent || 0 }; r.skip = null; } else r.skip = { at: nowHM(), why: skipped.short };
    // Compteurs de la carte (2026-11-08) : « Tester » ne compte pas ; chaque refus compte.
    if (skipped) r.skips = (r.skips || 0) + 1; else if (!test) r.runs = (r.runs || 0) + 1;
    state.rules.hist.unshift({ id: r.id, name: r.name, at: nowHM(), ok, ko, skipped: skipped || false, journal: j });
    state.rules.hist.length = Math.min(state.rules.hist.length, 20);
    commit();
  }
  /** Résultat d'une action : relais = envoyé, « Lancer » = démarrée ou refusée et pourquoi. */
  function rResult(a) {
    if (a.k === 'shortcut') { runAction(a.a, null, true); return { o: 'sent', why: S('rule_res_sent') }; }
    if (a.k === 'custom') return rExec(a) ? { o: 'sent', why: S('rule_res_sent') } : { o: 'ko' };
    if (a.k === 'run_rule') {
      const r = state.rules.list.find((x) => x.id === a.id);
      if (!r || !r.on || !state.rules.engine) return { o: 'ko', why: S('rule_res_rule_off') };
      runRule(r, S('rule_trg_manual'));
      return { o: 'ok', why: S('rule_res_started') };
    }
    return rExec(a) ? { o: 'ok' } : { o: 'ko', why: a.k === 'set' ? S('rule_res_refused') : null };
  }
  function rExec(a) {
    const c = car();
    switch (a.k) {
      case 'set': {
        const d = SET_KEYS[a.key]; if (!d || !d.ok(caps())) return false;
        if ((['seat_left', 'seat_right'].includes(a.key) && !caps().heatSeat) || (a.key === 'steering' && !caps().heatWheel)) return false;
        const value = a.variable ? (Object.hasOwn(state.rules.variables, a.variable) ? state.rules.variables[a.variable] : null) : a.v;
        if (value == null) return false;
        let v = value;
        if (d.bool && [0, 1, '0', '1'].includes(v)) v = Boolean(+v);
        if (d.min != null || typeof d.opts?.[0] === 'number') {
          v = a.key === 'recirc' && typeof v === 'string' && ['INNER', 'OUTSIDE', 'AUTO'].includes(v) ?
            ['INNER', 'OUTSIDE', 'AUTO'].indexOf(v) : +v;
        }
        if (d.bool && typeof v !== 'boolean') return false;
        if (d.opts && !d.opts.includes(v)) return false;
        if (d.min != null && (!Number.isFinite(v) || v < d.min || v > (typeof d.max === 'function' ? d.max() : d.max))) return false;
        if (a.key === 'hvac_auto') { setClimAuto(v); return true; }
        if (d.run) return d.run(v);
        carPut(d.k, v); if (a.key === 'volume') volPill(v); return true;
      }
      case 'profile': { const p = state.profiles.find((x) => x.id === a.id); if (!p) return false; applyProfile(p, { manual: true }); return true; }
      case 'brightness': c.brightness = clamp(a.v, briMin(), 100); return true;
      case 'volume': c.volume = clamp(a.v, 0, c.volMax); volPill(c.volume); return true;
      case 'windows': allWindows(a.close ? -1 : 1); return true;
      case 'shortcut': runAction(a.a, null, true); return true;
      case 'run_rule': { const r = state.rules.list.find((x) => x.id === a.id); if (!r) return false; runRule(r, S('rule_trg_manual')); return true; }
      case 'notify': toastActive(a.msg || '…', 3000); return true;
      case 'media': c.media.playing = !!a.play; hud((a.play ? '▶ ' : '⏸ ') + S(a.play ? 'rule_act_media_play' : 'rule_act_media_pause')); return true;
      case 'android': hud(rTxt('act', a)); return true;
      case 'open_app': visitApp(a.app, false); hud(rTxt('act', a)); return true;
      case 'custom': return !!runAction('CUSTOM', { customId: a.id }, true);
      case 'navigate':
        if (!state.rules.places.some((p) => p.id === a.id)) return false;
        hud(rTxt('act', a)); return true;
      case 'variable': {
        const vars = state.rules.variables;
        const prev = Object.hasOwn(vars, a.name) ? vars[a.name] : undefined;
        vars[a.name] = a.op === 'number' ? a.v : a.op === 'add' ? (Number(prev) || 0) + a.v : a.op === 'true';
        return true;
      }
      case 'save_value': {
        const v = rRead(a.sig);
        if (v == null) return false;
        state.rules.variables[a.name] = Array.isArray(v) ? v.join(',') : v; return true;
      }
      case 'sound':
        if (!rSoundChoices().some(([id]) => id === (a.sound || 'beep'))) return false;
        hud('🔔 ' + rTxt('act', a)); return true;
      case 'stop_rule':
        if (!state.rules.list.some((x) => x.id === a.id)) return false;
        rStop(a.id); return true;
      case 'rule_enable': {
        const rule = state.rules.list.find((r) => r.id === a.id);
        if (!rule) return false;
        rule.on = a.on; return true;
      }
      case 'abrp': {
        const account = state.rules.accounts.find((r) => r.id === a.id);
        if (a.on && !account) return false;
        state.rules.abrp = a.on ? a.id : null;
        hud(a.on ? S('abrp_running_fmt', account.name) : S('abrp_rule_stop')); return true;
      }
      case 'speak': hud('🗣 « ' + (a.msg || '…') + ' »'); return true;
      default: return false;
    }
  }

  class Sim {
    constructor(el, opts) {
      this.el = el;
      this.id = el.id || ('sim' + instances.length);
      this.hl = null;
      this.ui = {
        screen: opts.screen || 'dashboard',
        tabs: { dash: +(opts.tab || 0), set: 0, sc: 'classic', edit: 0, st: 0, auto: 0 },
        edit: null, overlay: null, dialog: null, toast: null,
        adv: { rec: false, key: null, press: 'single', action: 'NONE', scope: '' },
        logoTaps: 0, updFb: null, apkFb: null,
        winOpen: !!opts.winOpen, regenDraft: null, profileDraft: null, statsOpen: null
      };
      if (opts.settingsTab != null) this.ui.tabs.set = +opts.settingsTab;
      if (opts.scTab != null) this.ui.tabs.sc = opts.scTab;
      if (opts.statsTab != null) this.ui.tabs.st = +opts.statsTab;
      el.classList.add('sim');
      el.innerHTML = '<div class="sim-viewport"><div class="sim-bezel"><div class="sim-stage"><div class="sim-screen"><div class="app" role="application"></div></div></div></div></div>';
      this.viewport = el.querySelector('.sim-viewport');
      this.bezel = el.querySelector('.sim-bezel');
      this.stage = el.querySelector('.sim-stage');
      this.screenEl = el.querySelector('.sim-screen');
      this.screenEl.style.setProperty('--screen-width', SCREEN_WIDTH + 'px');
      this.screenEl.style.setProperty('--screen-height', SCREEN_HEIGHT + 'px');
      this.app = el.querySelector('.app');
      this.app.setAttribute('aria-label', L('Maquette interactive de MG4Control', 'Interactive MG4Control mockup'));
      this.bind();
      this.fit();
      // Recalcul à l'image suivante : fit() change la hauteur de l'élément observé, ce qui relancerait
      // l'observateur dans le même cycle (avertissement « ResizeObserver loop » du navigateur).
      if ('ResizeObserver' in window) new ResizeObserver(() => requestAnimationFrame(() => this.fit())).observe(this.viewport);
      else window.addEventListener('resize', () => this.fit());
      if (opts.screen === 'profileEdit') this.startEdit(state.profiles[0]);
      instances.push(this);
      this.render();
    }

    fit() {
      // Largeur réelle arrondie vers le bas : un conteneur à fraction de pixel ferait apparaître
      // une barre de défilement pour un dépassement de moins d'un pixel.
      const avail = Math.floor(this.viewport.getBoundingClientRect().width) - 20;
      if (avail <= 0) return;
      const minWidth = window.innerWidth < 700 ? 640 : 384;
      const width = Math.max(avail, minWidth);
      const k = width / SCREEN_WIDTH;
      this.stage.style.width = width + 'px';
      this.stage.style.height = Math.floor(SCREEN_HEIGHT * k) + 'px';
      this.bezel.style.width = width + 20 + 'px';
      this.screenEl.style.setProperty('--k', k);
      this.el.classList.toggle('sim-scrolls', width > avail + 1);
    }

    // ── Navigation ─────────────────────────────────────────────────────────
    go(screen, tab) {
      if (screen !== 'closed') visitApp('MG4Control');
      if (screen === 'audio') { screen = 'automation'; state.door.open = true; }
      if (screen === 'shortcuts' && (tab != null || this.ui.screen !== screen)) this.resetShortcutDraft(tab ?? this.ui.tabs.sc);
      this.ui.screen = screen;
      if (tab != null) {
        const key = { dashboard: 'dash', settings: 'set', shortcuts: 'sc', profileEdit: 'edit', stats: 'st', automation: 'auto' }[screen];
        if (key) this.ui.tabs[key] = key === 'sc' || isNaN(+tab) ? String(tab) : +tab;
      }
      if (screen === 'profileEdit' && !this.ui.edit) this.startEdit(state.profiles[0]);
      this.render();
    }
    openFeature(target, demo) {
      if (!target && !demo) return;
      clearTimeout(this._quickDemoT);
      if (this.ui.dialog?.type === 'rAsk') this.act('rAskNo');
      else this.ui.dialog = null;
      if (this.ui.overlay?.type === 'confirm') this.act('cfNo');
      else if (this.ui.overlay) this.closeOverlay();
      if (target) {
        const [screen, tab] = target.split(':');
        this.go(screen, tab);
      }
      if (demo) this.demo(demo);
    }
    resetShortcutDraft(tab) {
      const key = { regen: 'regenDraft', drivemode: 'driveDraft', profiles: 'profileDraft', sources: 'audioDraft' }[tab];
      if (key) this.ui[key] = null;
    }
    toast(text, ms) {
      clearTimeout(this._toastT);
      this.ui.toast = text;
      this.render();
      this._toastT = setTimeout(() => { this.ui.toast = null; this.render(); }, ms || 2400);
    }
    /**
     * Pastille du volume (VolumeOverlay, #315) : en haut au centre, elle s'étire depuis un rond autour de l'icône et se
     * replie après la durée réglée. Gardée hors du rendu (reposée par render), sinon son animation repartirait.
     */
    volPill(level, max) {
      const W = 322, H = 56, still = matchMedia('(prefers-reduced-motion: reduce)').matches;
      let el = this.volEl;
      const fresh = !el;
      if (fresh) {
        el = this.volEl = document.createElement('div');
        el.className = 'a-volp';
        el.innerHTML = '<div class="a-volp-c"><div class="a-volp-in"><svg viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor"/></svg><span class="a-volp-b"><i></i></span><b></b></div></div>';
        this.app.appendChild(el);
      }
      const shell = el.firstChild, fade = [el.querySelector('.a-volp-b'), el.querySelector('b')];
      el.querySelector('path').setAttribute('d', level > 0 ? VOL_UP : VOL_OFF);
      el.querySelector('i').style.width = (max > 0 ? level / max * 100 : 0) + '%';
      el.querySelector('b').textContent = level;
      // Chaque animation part de ce qui est à l'écran : un appui pendant le repli la rouvre de là.
      const play = (n, from, to, duration, delay, easing) => {
        n.getAnimations().forEach((a) => a.cancel());
        return n.animate([from, to], { duration: still ? 1 : duration, delay: still ? 0 : delay, easing: easing || 'linear', fill: 'both' });
      };
      const now = (n) => ({ opacity: getComputedStyle(n).opacity });
      const wide = () => ({ width: shell.offsetWidth + 'px', opacity: getComputedStyle(shell).opacity });
      if (fresh || this._volClosing) {
        this._volClosing = false;
        const a = fresh ? { width: H + 'px', opacity: 0 } : wide(), f = fade.map((n) => (fresh ? { opacity: 0 } : now(n)));
        play(shell, a, { width: W + 'px', opacity: 1 }, 670, 0, 'cubic-bezier(.2,.8,.2,1)');
        fade.forEach((n, i) => play(n, f[i], { opacity: 1 }, 250, 367));
      }
      clearTimeout(this._volT);
      this._volT = setTimeout(() => {
        this._volClosing = true;
        fade.forEach((n) => play(n, now(n), { opacity: 0 }, 225, 0));
        play(shell, wide(), { width: H + 'px', opacity: 1 }, 450, 135, 'cubic-bezier(.4,0,.6,1)').finished
          .then(() => play(shell, wide(), { width: H + 'px', opacity: 0 }, 180, 0).finished)
          .then(() => { if (this._volClosing && this.volEl === el) { el.remove(); this.volEl = null; this._volClosing = false; } })
          .catch(() => { /* rouverte pendant le repli : l'animation a été annulée */ });
      }, state.settings.volShow * 1000);
    }
    highlight(key) { this.hl = key; this.applyHl(); }
    applyHl() {
      this.app.querySelectorAll('.hl-on').forEach((n) => n.classList.remove('hl-on'));
      if (!this.hl) return;
      const nodes = this.app.querySelectorAll('[data-hl~="' + this.hl + '"]');
      nodes.forEach((n) => n.classList.add('hl-on'));
      const first = nodes[0];
      // Zone qui défile : celle de l'écran, ou celle d'une fenêtre (éditeur de module, fiche d'un raccourci).
      let scroller = first && first.closest('.a-scroll');
      for (let p = first && first.parentElement; first && !scroller && p && p !== this.app; p = p.parentElement) {
        const oy = getComputedStyle(p).overflowY; if ((oy === 'auto' || oy === 'scroll') && p.scrollHeight > p.clientHeight) scroller = p;
      }
      if (first && scroller) {
        // Bloc entièrement visible s'il tient dans la zone (cadre compris), sinon aligné en haut.
        // Positions mesurées à l'écran puis ramenées à l'échelle de l'app (la maquette est réduite
        // par transform) : offsetTop dépendrait du premier parent positionné.
        const a = first.getBoundingClientRect(), b = scroller.getBoundingClientRect();
        const k = b.height / scroller.offsetHeight || 1;
        const view = scroller.clientHeight, st = scroller.scrollTop;
        const top = (a.top - b.top) / k - scroller.clientTop + st, h = a.height / k;
        let t = st;
        if (top - 10 < st) t = top - 10;
        else if (top + h + 10 > st + view) t = h + 20 <= view ? top + h + 10 - view : top - 10;
        if (t !== st) scroller.scrollTop = Math.max(0, t);
      }
    }

    // ── Rendu ──────────────────────────────────────────────────────────────
    viewKey() { const u = this.ui; return u.screen + ':' + (u.screen === 'dashboard' ? u.tabs.dash : u.screen === 'settings' ? u.tabs.set : u.screen === 'shortcuts' ? u.tabs.sc : u.screen === 'profileEdit' ? u.tabs.edit : u.screen === 'stats' ? u.tabs.st : u.screen === 'automation' ? u.tabs.auto : ''); }
    render() {
      if (this._drag) return;   // glisser-déposer en cours : le rendu attend le relâcher
      const sc = this.app.querySelector('.a-scroll');
      const st = sc ? sc.scrollTop : 0;
      const key = this.viewKey();
      const activeInput = document.activeElement;
      const focused = activeInput && this.app.contains(activeInput) ? activeInput.getAttribute('data-fid') : null;
      const selection = focused && typeof activeInput.selectionStart === 'number' ?
        [activeInput.selectionStart, activeInput.selectionEnd, activeInput.selectionDirection] : null;
      this.app.setAttribute('data-app-theme', appTheme());
      this.app.setAttribute('lang', appLang());
      this.app.setAttribute('data-ts', state.settings.textSize);
      // La maquette redessine TOUT à chaque changement d'état : un popup déjà à l'écran est donc
      // reconstruit, et son animation d'entrée (fondu depuis le transparent) rejouait à chaque
      // geste — il clignotait avant d'afficher la nouvelle valeur. On repère ce qui était déjà là
      // pour le marquer « still » : l'animation ne joue plus qu'à la vraie apparition.
      const flottants = '.a-scrim > *, .a-bannerbox > *, .a-toast';
      const signature = (n) => n.classList[0] + '|' + (n.getAttribute('data-hl') || '');
      const dejaLa = new Set(Array.from(this.app.querySelectorAll(flottants), signature));
      // Listes qui défilent dans une fenêtre (grille de choix, listes d'un raccourci, journal) :
      // reconstruites elles aussi à chaque geste, on leur rend leur position.
      const positions = {};
      this.app.querySelectorAll('[data-sk]').forEach((n) => { positions[n.getAttribute('data-sk')] = [n.scrollTop, n.scrollLeft]; });
      this.app.innerHTML = this.html();
      if (this.volEl) this.app.appendChild(this.volEl);
      this.app.querySelectorAll('[data-sk]').forEach((n) => {
        const id = n.getAttribute('data-sk'), deja = id in positions;
        if (deja) { n.scrollTop = positions[id][0]; n.scrollLeft = positions[id][1]; }
        // Rangée qui défile en largeur (sélecteur) : la carte du joystick reste en vue et sa
        // voisine se devine (OverlayNavigation) ; à l'ouverture, c'est le profil actif
        // (ProfilePicker.defilementInitialDp).
        if (n.scrollWidth > n.clientWidth) {
          const f = n.querySelector('.ov-foc') || (deja ? null : n.querySelector('.on'));
          if (f) {
            const a = f.getBoundingClientRect(), b = n.getBoundingClientRect(), z = b.width / n.offsetWidth || 1;
            const left = (a.left - b.left) / z + n.scrollLeft, right = left + a.width / z, voisine = a.width / z / 4;
            if (left < n.scrollLeft) n.scrollLeft = Math.max(0, left - voisine);
            else if (right > n.scrollLeft + n.clientWidth) n.scrollLeft = right - n.clientWidth + voisine;
          }
          return;
        }
        if (deja || id === 'clpanel') return;
        // À l'ouverture, le choix en cours est amené en vue, une ligne au-dessus restant visible.
        const on = n.querySelector('.on');
        if (!on) return;
        const a = on.getBoundingClientRect(), b = n.getBoundingClientRect(), z = b.height / n.offsetHeight || 1;
        n.scrollTop = Math.max(0, (a.top - b.top - a.height) / z);
      });
      this.app.querySelectorAll(flottants).forEach((n) => {
        if (!dejaLa.has(signature(n))) return;
        n.classList.add('still');
        if (n.parentElement.classList.contains('a-scrim')) n.parentElement.classList.add('still');
      });
      const sc2 = this.app.querySelector('.a-scroll');
      if (sc2 && key === this._lastKey) sc2.scrollTop = st;
      this._lastKey = key;
      if (focused) {
        const input = this.app.querySelector('[data-fid="' + focused + '"]');
        if (input) {
          input.focus({ preventScroll: true });
          if (selection) input.setSelectionRange(...selection);
        }
      }
      this.app.querySelectorAll('input[type=range]').forEach(paintRange);
      this.app.querySelectorAll('svg[data-clprev]').forEach(clPreviewSvg);
      if (this.app.querySelector('canvas.pcs-fx')) pcFxStart();
      if (this.hl) this.applyHl();
    }

    html() {
      const u = this.ui, k = caps();
      if (u.screen === 'closed') {
        return '<div class="a-closed"><div>' + esc(L('MG4Control a été fermée.', 'MG4Control was closed.')) + '</div><button class="b" data-a="reopen">' + esc(L('Relancer l\'application', 'Relaunch the app')) + '</button></div>';
      }
      // Côté du menu (NavSide) : Auto suit le volant de la voiture simulée, Gauche / Droite le forcent.
      const nativeLayout = ['dashboard', 'profiles', 'profileEdit', 'shortcuts', 'automation', 'ruleEdit', 'stats', 'settings', 'audio'].includes(u.screen);
      let out = '<div class="a-frame' + (nativeLayout ? ' a-frame-native' : '') + (navRight() ? ' right' : '') +
        '">' + this.topbar() + '<div class="a-main">' + this.screenHtml() + '</div></div>';
      if (!state.car.on) out += '<div class="a-off-badge">' + esc(L('Véhicule hors tension, écran actif', 'Vehicle powered off, screen on')) + '</div>';
      // Notification persistante du service en Mode Garage
      if (garage()) out += '<div class="a-garage-badge" data-hl="garage-notif">🔧 ' + esc(S('notif_garage_mode')) + '</div>';
      if (state.car.projection) out += this.projectionHtml();
      out += this.floatHtml();
      if (u.overlay) out += this.overlayHtml();
      let dlg = u.dialog;
      if (!dlg && k.g === 'UNKNOWN' && !state.fwDismissed) dlg = { type: 'fwUnknown' };
      if (dlg) out += this.dialogHtml(dlg);
      if (state.pc && !state.pc.hidden) out += this.pcScreenHtml();
      if (u.toast) out += '<div class="a-toast" role="status">' + esc(u.toast) + '</div>';
      return out;
    }

    /** Projection simulée : Android Auto ou CarPlay plein écran ; la zone clim du haut ouvre le pop-up HVAC. */
    projectionHtml() {
      const zone = state.settings.hvacZone && !garage();
      return '<div class="a-proj" data-hl="proj"><div class="a-proj-in"><b>' + esc(state.car.projection) + '</b><span>' + esc(L('Projection simulée · un second appui sur le raccourci ramène à l\'écran précédent', 'Simulated projection · a second press of the shortcut brings back the previous screen')) + '</span></div>' +
        (zone ? '<button class="a-proj-zone" data-a="projZone" data-hl="proj-zone">' + MW.fan + '<span>' + esc(L('Zone clim → pop-up HVAC', 'Climate area → HVAC pop-up')) + '</span></button>' : '') + '</div>';
    }

    // ── Boutons flottants (FloatingButtonsOverlay) ──────────────────────────
    /** Bulles à l'écran : celles du profil réglé tant que leur page est ouverte, sinon celles du profil suivi. */
    floatProfileId() {
      const u = this.ui;
      if (u.screen === 'shortcuts' && String(u.tabs.sc) === 'floating' && u.flEdit) return u.flEdit;
      return flFollowed();
    }
    floatHtml() {
      const id = this.floatProfileId(), u = this.ui;
      // Garde-voiture : plus de bulles du décompte à la fin du programme (PreClimate.actif).
      if (!id || garage() || u.screen === 'closed' || state.pc) return '';
      const set = flSet(id), app = frontApp();
      if (!set.on) return '';
      // Sur leur page de réglage, tout reste visible pour pouvoir le placer.
      const page = app === 'MG4Control' && u.screen === 'shortcuts' && String(u.tabs.sc) === 'floating';
      const l = set.list.filter((b) => page || flShown(b, app));
      // Changement d'application : ce qui n'a pas la même place s'efface, puis reparaît à la nouvelle (#328).
      if (this._flApp !== app) {
        const avant = this._flApp, t = Date.now(), at = (b, a) => { const p = flPlace(b, a); return p.x + ':' + p.y + ':' + !!p.bar; };
        this._flApp = app;
        this._flBack = avant ? l.filter((b) => !flShown(b, avant) || at(b, avant) !== at(b, app)).reduce((o, b) => ({ ...o, [b.id]: t }), {}) : {};
        if (Object.keys(this._flBack).length) setTimeout(() => this.render(), 750);
      }
      return l.length ? '<div class="a-floats">' + l.map((b) => (flIsBar(b) ? this.flBarHtml(b, app) : this.flBtnHtml(b, app))).join('') + '</div>' : '';
    }
    /** Retour en fondu ; le décalage garde l'animation où elle en est quand l'écran se redessine. */
    flBackStyle(id) { const d = Date.now() - ((this._flBack || {})[id] || 0); return d < 700 ? 'animation:flback .7s linear -' + d + 'ms both;' : ''; }
    flBtnHtml(b, app) {
      const look = flLook(b), p = flPlace(b, app), info = b.content === 'info' && b.info;
      const on = info ? flInfoBool(b.info) : flKind(b.action) === 'toggle' ? flState(b.action) : null;
      const flash = this._flFlash && this._flFlash.id === b.id ? this._flFlash.text : null;
      // Sur la barre noire, le bouton en prend la hauteur ; ailleurs, sa taille.
      const h = p.bar ? 30 : Math.round(flDp(b.size)), fs = p.bar ? Math.min(b.text, 22) : b.text;
      const pos = 'left:' + (p.x * 100).toFixed(2) + '%;' + (p.bar ? 'top:3px' : 'top:' + (p.y * 100).toFixed(2) + '%');
      // Bulle d'information : la valeur, avec son libellé (le titre tapé, sinon le nom) ou son icône.
      let text = flash || flTitle(b), inner = null;
      if (info && !flash) {
        const v = flInfoValue(b.info, b);
        const st = b.infoStyle || 'label', name = b.title || flInfoName(b.info);
        text = st === 'label' ? name + ' ' + v : v;
        // Libellé : au-dessus de la valeur, ou devant elle sur la barre noire. Icône : la sienne, ou le symbole choisi.
        if (st === 'label' && !p.bar) inner = '<span class="fl-lab"><small>' + esc(name) + '</small>' + esc(v) + '</span>';
        else if (st === 'icon') inner = flInfoIcon(b, Math.round(fs * 1.15)) + '<span>' + esc(v) + '</span>';
      } else if (b.content === 'icon' && !flash) {
        inner = flIconHtml(flIconRef(b), Math.round(h * (p.bar ? 0.7 : 0.55))) + (b.iconTitle ? '<span>' + esc(flTitle(b)) + '</span>' : '');
      }
      return '<button class="a-fl' + (p.bar ? ' bar' : '') + (on === true ? ' lit' : on === false ? ' off' : '') + (flash ? ' flash' : '') + (b.bold ? ' bold' : '') + (this._flHalo === b.id ? ' halo' : '') +
        (look.dim && this._flHalo !== b.id ? ' dimmed' : '') + '" data-fl="' + b.id + '" style="--fl:' + (look.color || COLOR_PALETTE[0]) + ';' + pos + ';' + this.flBackStyle(b.id) + 'height:' + h + 'px;font-size:' + fs + 'px;' + (b.width ? 'width:' + b.width + 'px;min-width:' + b.width + 'px;max-width:' + b.width + 'px;' : '') + flLookStyle(look, on === true) + (inner ? ';display:inline-flex;align-items:center;justify-content:center;gap:6px' : '') + '">' + (inner || esc(text)) + '</button>';
    }
    /** Barre flottante (#328) : une seule boîte, une icône par raccourci ; entre deux icônes, un toucher ne lance rien. */
    flBarHtml(b, app) {
      const look = flLook(b), p = flPlace(b, app), z = Math.round(flBarSize(b) * FL_K), across = Math.round(flBarAcross(b) * FL_K);
      const L2 = flBarLen(b) * FL_K / 2 + 6, T2 = (flBarAcross(b) + 28) * FL_K / 2 + 6, w = b.vertical ? T2 : L2, h = b.vertical ? L2 : T2;
      const cell = (x, i) => {
        const info = flIsInfo(x), on = info ? flInfoBool(x.info) : flKind(x.action) === 'toggle' ? flState(x.action) : null, name = info ? flInfoName(x.info) : flTitle(x);
        // Une information garde la largeur de sa plus longue valeur : la barre ne bouge pas.
        const st = info ? flBarStyle(b, x) : null, cw = info ? (b.vertical ? across : Math.round(flCell(b, x) * FL_K)) : z;
        const inner = !info ? flBarIcon(x, Math.round(z * 0.66)) : (st === 'value' ? '' : flInfoIcon(x, Math.round(z * (st === 'stack' ? 0.42 : 0.5)))) +
          '<span style="font-size:' + (z * (st === 'stack' ? 0.3 : 0.38)).toFixed(1) + 'px">' + esc(flInfoValue(x.info, x)) + '</span>';
        return '<button class="a-fli' + (info ? ' inf ' + st : '') + (on === true ? ' lit' : '') + (this._flHalo === b.id + ':' + i ? ' halo' : '') + '" data-fli="' + i + '" style="width:' + cw + 'px;height:' + z + 'px' +
          (info ? ';gap:' + (st === 'icon' ? (z * 0.1).toFixed(1) : 0) + 'px' : '') + '" title="' + esc(name) + '" aria-label="' + esc(name) + '">' + inner + '</button>';
      };
      return '<div class="a-flbar' + (b.vertical ? ' v' : '') + (look.dim ? ' dimmed' : '') + '" data-fl="' + b.id + '" data-hl="fl-bar" style="--fl:' + (look.color || COLOR_PALETTE[0]) +
        ';left:' + clamp(p.x * 1280, w, 1280 - w).toFixed(1) + 'px;top:' + clamp(p.y * 480, h, 480 - h).toFixed(1) + 'px;' + this.flBackStyle(b.id) + 'gap:' + Math.round(flBarGap(b) * FL_K) + 'px;' + flLookStyle(look, false) + '">' +
        b.items.map(cell).join('') + '</div>';
    }
    /** Appui court : le raccourci ; halo au relâchement, et la valeur un instant pour un réglage pas à pas. */
    floatPress(id, rang) {
      const b0 = flFind(id), barre = flIsBar(b0), b = barre ? b0.items[rang] : b0;
      if (!b) return;
      // Bulle d'information en « affichage seul » : un toucher ne lance rien.
      if (!flTapRuns(b)) return;
      const msg = runAction(b.action, b.customId ? { customId: b.customId } : null);
      this._flHalo = barre ? id + ':' + rang : id; clearTimeout(this._flHaloT);
      this._flHaloT = setTimeout(() => { this._flHalo = null; this.render(); }, 600);
      if (!barre && flKind(b.action) === 'value' && typeof msg === 'string' && msg.indexOf('→') > 0) {
        this._flFlash = { id, text: msg.split('→').pop().trim() }; clearTimeout(this._flFlashT);
        this._flFlashT = setTimeout(() => { this._flFlash = null; this.render(); }, 1200);
      }
      this.render();
    }

    // ── Garde-voiture : écran de suivi (PreClimateActivity), toujours sombre ──
    pcScreenHtml() {
      const pc = state.pc, r = pc.req, c = car();
      const dur = (m) => clDur(Math.max(0, Math.round(m)));
      const sum = (t, auto, fan) => S('preclim_summary', t + ' °C', auto ? S('clim_auto') : fan);
      const btns = '<div class="pcs-btns"><button class="mw-b" data-a="pcHide"><span>' + esc(S('preclim_hide')) + '</span></button><button class="mw-b d" data-a="pcStop"><span>' + esc(S('preclim_stop')) + '</span></button></div>';
      const warn = (key, red) => '<div class="pcp-warn' + (red ? ' red' : '') + '">' + MW.warning + '<span>' + esc(S(key)) + '</span></div>';
      if (pc.phase === 'ready') {
        // Camping (#194) : la voiture doit passer une fois en READY ; pas de limite d'attente, « Annuler » seulement.
        return '<div class="a-pcs" data-hl="preclim-screen"><div class="pcs-cd"><div class="pcs-sec ready"><b>READY</b><span>' + esc(S('preclim_cd_camp_ready_unit')) + '</span></div>' +
          '<div class="pcs-cdtxt"><div class="pcs-t">' + esc(S('preclim_cd_camp_ready_title')) + '</div><div class="pcs-p">' + esc(S('preclim_cd_camp_ready_text')) + '</div>' +
          '<div class="pcs-p acc">' + esc(S('preclim_cd_camp', sum(r.camp.temp, r.camp.auto, r.camp.fan))) + '</div></div></div>' +
          '<div class="pcs-btns"><button class="mw-b d" data-a="pcStop"><span>' + esc(S('preclim_cancel')) + '</span></button></div></div>';
      }
      if (pc.phase === 'cd' && r.camping) {
        const s = Math.max(0, Math.ceil(pc.left));
        return '<div class="a-pcs" data-hl="preclim-screen"><div class="pcs-cd"><div class="pcs-sec"><b>' + (s >= 60 ? Math.floor(s / 60) + ':' + String(s % 60).padStart(2, '0') : s) + '</b><span>' + esc(S('preclim_cd_unit_camp')) + '</span></div>' +
          '<div class="pcs-cdtxt"><div class="pcs-t">' + esc(S('preclim_cd_camp_title')) + '</div><div class="pcs-p">' + esc(S('preclim_cd_camp_text')) + '</div>' +
          '<div class="pcs-p acc">' + esc(S('preclim_cd_camp', sum(r.camp.temp, r.camp.auto, r.camp.fan))) + '</div></div></div>' +
          '<div class="pcs-btns"><button class="mw-b d" data-a="pcStop"><span>' + esc(S('preclim_cancel')) + '</span></button></div></div>';
      }
      if (pc.phase === 'cd') {
        const line = pcClimOff(r) ? S('preclim_cd_surv') : r.surv ? S('preclim_cd_now', tempC(r.temp)) : r.mode === 'at' ? S('preclim_cd_at', pcClock(pc.started + pc.plan[0][0]), sum(r.temp, false, r.fan)) : S('preclim_cd_now', sum(r.temp, false, r.fan));
        return '<div class="a-pcs" data-hl="preclim-screen"><div class="pcs-cd"><div class="pcs-sec"><b>' + Math.max(0, Math.ceil(pc.left)) + '</b><span>' + esc(S('preclim_cd_unit')) + '</span></div>' +
          '<div class="pcs-cdtxt"><div class="pcs-t">' + esc(S('preclim_cd_title')) + '</div><div class="pcs-p">' + esc(S('preclim_cd_text')) + '</div><div class="pcs-p acc">' + esc(line) + '</div>' +
          (r.dog ? warn('preclim_dog_warning') : r.surv ? warn('preclim_surv_warning', true) : '') + '</div></div>' +
          '<div class="pcs-btns"><button class="mw-b d" data-a="pcStop"><span>' + esc(S('preclim_cancel')) + '</span></button></div></div>';
      }
      return this.pcLiveHtml();
    }

    /**
     * L'écran pendant le programme (PreClimateActivity.peindreScene, refonte du 2026-11-29) : une photo par
     * mode, toujours sombre, les textes à gauche ; animations selon le mode (pcFxDraw).
     */
    pcLiveHtml() {
      const pc = state.pc, r = pc.req, c = car(), u = this.ui, m = pcMode(r), img = state.preclim.img[m];
      // Alerte dissuasive : écran rouge plein, « ENREGISTREMENT VIDÉO EN COURS », un toucher la ferme.
      if (pc.alert && Date.now() >= pc.alert.until) pc.alert = null;
      if (pc.alert) {
        const left = Math.max(1, Math.ceil((pc.alert.until - Date.now()) / 1000));
        return '<div class="a-pcs pcs-alert" data-a="pcAlertX" data-hl="preclim-alert"><div class="pcs-al-frame"></div>' + MW.warning + '<b>' + esc(S('keeper_alert_title')) + '</b><span>' + esc(S('keeper_alert_sub')) + '</span>' +
          '<em>' + esc(pcEvLabel(pc.alert.e, true)) + '</em><small>' + esc(S('keeper_alert_back', left)) + '</small></div>';
      }
      const dur = (x) => clDur(Math.max(0, Math.round(x))), two = (x) => String(x).padStart(2, '0');
      const plan = pc.plan, start = pcClock(Math.floor(pc.started));
      const cur = plan.find(([a, b]) => pc.min >= a && pc.min < b), next = plan.find(([a]) => a > pc.min);
      const at = r.mode === 'at' && !r.dog && !r.surv && !r.camping, idx = Math.max(0, plan.indexOf(cur || next));
      const k = r.camp, cam = !!(r.surv || (r.camping && k.msgCam)), ecall = !!(r.camping && k.msgEcall);
      // Le voile : jamais en mode chien ; en surveillance si le réglage le demande ; le camping suit son propre choix.
      const mode = r.dog ? 'normal' : r.camping ? { dim: 'dim', off: 'off', full: 'normal' }[k.screen] : r.screen;
      // Les boutons s'effacent au bout de 10 s ; un toucher les ramène et ne fait rien d'autre. Fenêtre
      // ouverte, ils restent, et les 10 s repartent à sa fermeture.
      const now = Date.now();
      if ([...instances].some((i) => i.ui.dialog && PC_DIALOGS.includes(i.ui.dialog.type))) pc.wake = now;
      const shown = now - pc.wake <= 10000;
      if (pc.btnShown !== shown) { pc.btnAt = pc.btnShown == null ? 0 : now; pc.btnShown = shown; }
      const age = now - pc.btnAt;
      const veil = pc.sleep ? ' black' : mode !== 'normal' && !u.dialog && Date.now() - pc.wake > 10000 ? (mode === 'off' ? ' black' : ' dim') : '';
      const trend = r.temp > c.outside + 0.5 ? 'heat' : r.temp < c.outside - 0.5 ? 'cool' : 'hold', temp = r.camping ? k.temp : r.temp;
      const campTrend = r.camping ? (k.temp > c.outside + 0.5 ? 'heat' : k.temp < c.outside - 0.5 ? 'cool' : 'hold') : trend;
      // Particules : clim en marche, jamais en surveillance ; en camping, seulement avec une image importée.
      const air = !!cur && !r.surv && (!r.camping || !!img);
      const gap = Math.abs(temp - c.outside), force = campTrend === 'hold' ? 0.15 : Math.min(1, 0.3 + gap / 14);
      const fx = veil ? '' : air ? 'air:' + campTrend + ':' + force.toFixed(2) : !img && r.surv ? 'watch' : !img && r.camping ? 'night' : '';
      const fan = S('preclim_fan') + ' ' + (r.camping ? (k.auto ? S('clim_auto').toUpperCase() : k.fan) : r.fan) + (r.camping && !k.ac ? '' : ' · A/C');
      const big = (t) => '<span class="big">' + esc(t) + '</span>';
      const msg = r.surv ? big(S('preclim_surv_screen_text')) + '\n' + esc(pcClimOff(r) ? S('preclim_surv_off_title') : S('preclim_cd_now', tempC(r.temp)))
        : cam ? big(S('preclim_surv_screen_text')) + (ecall ? '\n<b>' + esc(S('preclim_camp_msg_ecall')) + '</b>' : '')
        : r.dog ? big(S('preclim_dog_title')) + '\n' + esc(S('preclim_scene_dog_text'))
        : !cur ? esc(S('preclim_state_wait')) : esc(S('preclim_state_run') + ' · ' + fan);
      const left = cur ? cur[1] - pc.min : next ? next[0] - pc.min : 0, rest = S('preclim_remaining') + ' ' + dur(left);
      const status = (!cur ? [S('preclim_cycle', idx + 1, plan.length), S('preclim_wait_label') + ' ' + dur(left), S('preclim_at_time', pcClock(pc.started + (next ? next[0] : 0)))]
        : r.camping ? [S('preclim_unlimited_label') + ' ' + dur(pc.min), S('preclim_unlimited_line')]
        : at ? [S('preclim_cycle', idx + 1, plan.length), rest, S('preclim_until', pcClock(pc.started + cur[1]))]
        : r.dog ? [S('preclim_scene_dog_since', start), rest]
        : [S('preclim_started_at', start), rest, S('preclim_stop_at', pcClock(pc.started + cur[1]))]).join(' · ');
      const from = cur ? cur[0] : idx > 0 ? plan[idx - 1][1] : r.lock / 60, to = cur ? cur[1] : next ? next[0] : from + 1;
      const rs = Math.round(pc.min * 60);
      const btn = (label, a) => '<button class="pcs-b" data-a="' + a + '">' + esc(label) + '</button>';
      return pcScene({
        m, img, fx, veil, frame: r.surv, hl: true, wake: true,
        // L'écran est redessiné à chaque relevé : le fondu reprend où il en était.
        bs: (r.camping ? ' tight' : '') + (veil ? ' off' : '') + (!shown ? ' out' : age < 300 ? ' in' : ''), bsAge: Math.min(age, 5000),
        title: S(r.surv ? 'preclim_surv_screen_title' : cam ? 'preclim_camp_msg_cam' : ecall ? 'preclim_camp_msg_ecall' : r.camping ? 'preclim_scene_night' : r.dog ? 'preclim_scene_dog' : 'preclim_scene_warm'),
        red: cam || ecall, cam, size: r.surv ? 42 : ecall && !cam ? 55 : 38, msg,
        temp: r.surv ? null : temp, tempCls: (air ? campTrend === 'heat' ? ' heat' : ' cool' : '') + (r.dog ? ' dog' : cam && ecall ? ' sm' : ''),
        setpoint: S('preclim_scene_setpoint'), outside: r.dog ? '' : S('preclim_outside', c.outside + ' °C'),
        bar: !r.camping && !r.surv && !r.dog ? clamp((pc.min - from) / Math.max(1 / 60, to - from), 0, 1) : null,
        status: esc(status) + (r.dog ? '\n<small>' + esc(S('preclim_dog_outside', c.outside + ' °C')) + '</small>' : ''),
        rec: pc.rec ? S('preclim_surv_rec', two(Math.floor(rs / 3600)) + ':' + two(Math.floor(rs / 60) % 60) + ':' + two(rs % 60)) : '',
        low: S('preclim_lock_ok'), low2: S('preclim_scene_threshold', r.camping ? k.soc : r.soc), hint: S(r.surv || r.camping ? 'preclim_scene_unlock' : 'preclim_hint'),
        // Batterie à une décimale ; après une minute mesurée, la moyenne et l'énergie du programme suivent (variante A).
        tele: [S('preclim_battery', S('preclim_value_percent_one', pcNum(pcSoc(), 1))), pc.liveMin >= 1 ? pcPowerW() : S('preclim_power', pcPowerW()),
          pc.liveMin >= 1 ? S('preclim_power_avg', pcW(pc.wh / (pc.liveMin / 60))) : null, pc.liveMin >= 1 ? pcKwh(pc.wh) : null, pcClock(Math.floor(pc.started + pc.min))].filter(Boolean).join('  ·  '),
        // Événements de l'application caméra : le dernier en pastille, le nombre dessous (surveillance, camping).
        event: (r.surv || r.camping) && pc.events.length ? pc.events[pc.events.length - 1] : null, evCount: pc.events.length,
        flash: r.surv && pc.events.some((e) => e.type === 'impact' && Date.now() - e.t < 6000),
        btns: (at ? btn(S('preclim_runs'), 'pcRuns') : '') + (pcClimOff(r) ? '' : btn(S('preclim_temp'), 'pcSetTemp')) + (r.camping ? btn(S('preclim_scene_sleep'), 'pcSleep') : '') +
          btn(S('preclim_hide'), 'pcHide') + btn(S('preclim_stop'), 'pcStop'),
      });
    }

    /**
     * Menu principal 2.7.0 (activity_main.xml, refonte B) : une colonne, le logo (retour au
     * tableau de bord, 5 appuis = Diagnostic) puis cinq entrées à pictogramme, à poids égaux.
     * L'éditeur de profil garde Profils allumé, l'éditeur de règle garde Automatisation.
     */
    topbar() {
      const s = this.ui.screen === 'profileEdit' ? 'profiles' : this.ui.screen === 'ruleEdit' ? 'automation' : this.ui.screen;
      const nav = (id, key) =>
        '<button class="a-nav' + (s === id ? ' on' : '') + '" data-a="nav" data-v="' + id + '" data-hl="nav nav-' + id + '">' + ico('nav_' + id) + '<span>' + esc(S(key)) + '</span></button>';
      return '<div class="a-top" data-hl="topbar"><div class="a-logo' + (s === 'dashboard' ? ' on' : '') + '" data-a="logo" data-hl="logo"><span class="lg" role="img" aria-label="MG4Control"></span></div>' +
        nav('profiles', 'nav_profiles') + nav('shortcuts', 'nav_shortcuts') + nav('automation', 'nav_automation') +
        nav('stats', 'nav_stats') + nav('settings', 'nav_settings') + '</div>';
    }

    screenHtml() {
      switch (this.ui.screen) {
        case 'profiles': return this.profilesHtml();
        case 'profileEdit': return this.editHtml();
        case 'settings': return this.settingsHtml();
        case 'shortcuts': return this.shortcutsHtml();
        case 'automation': return this.automationHtml();
        case 'ruleEdit': return this.ruleEditHtml();
        case 'stats': return this.statsHtml();
        case 'audio': return this.automationHtml();   // ancien onglet Audio : sa carte vit dans Automatisation
        default: return this.dashHtml();
      }
    }

    /**
     * Sous-onglets 2.7.0 : une rangée de pastilles à pictogramme en haut (Widget.MG4.CategoryTab),
     * qui défile si elle déborde ; [after] se pose au bout de la rangée (interrupteur « Activer »
     * des Boutons physiques). Un onglet sans contenu visible est masqué.
     */
    railLayout(tabKey, tabs, extraCls, after) {
      const id = (t, i) => (t.id != null ? t.id : String(i));
      const usable = tabs.map((t, i) => (t.page && !t.hidden ? i : -1)).filter((i) => i >= 0);
      let cur = tabs.findIndex((t, i) => id(t, i) === String(this.ui.tabs[tabKey]));
      if (cur < 0 || !tabs[cur].page) cur = usable.length ? usable[0] : 0;
      const rail = tabs.map((t, i) => {
        if (!t.page || (t.hidden && i !== cur)) return '';
        return '<button class="a-tab' + (t.off ? ' off' : '') + (i === cur ? ' on' : '') + '" data-a="tab" data-v="' + tabKey + ':' + id(t, i) + '" data-hl="rail' + (t.hl ? ' ' + t.hl : '') + '">' + (t.icon ? ico(t.icon) : '') + '<span>' + esc(t.label) + '</span>' + (t.off ? '<small>' + esc(S('climate_off')) + '</small>' : '') + '</button>';
      }).join('');
      const page = tabs[cur]?.page;
      return '<div class="a-body ' + (extraCls || '') + '"><div class="a-pillrow"><div class="a-rail" data-hl="rail" data-sk="rail-' + tabKey + '">' + rail + '</div>' + (after || '') + '</div><div class="a-scroll"><div class="a-stack">' + (typeof page === 'function' ? page() : page || '') + '</div></div></div>';
    }

    // ── Dashboard ──────────────────────────────────────────────────────────
    dashHtml() {
      return '<div class="a-page dash-page">' + this.railLayout('dash', [
        { label: S('profile_cat_drive'), icon: 'steering', page: this.dashDrive() },
        { label: S('profile_cat_safety'), icon: 'shield', page: this.dashSafety() },
        { label: S('profile_cat_comfort'), icon: 'armchair', page: this.dashComfort() }
      ], 'dash-pages') + '</div>';
    }
    dashDrive() {
      const c = car(), k = caps();
      const snow = c.driveMode === 'SNOW';
      const dm = (m) => {
        const on = c.driveMode === m;
        const v = on ? (m === 'ECO' ? ' eco' : m === 'SPORT' ? ' warn' : '') : '';
        return '<button class="b mode' + (on ? ' on' : '') + v + '" data-a="drive" data-v="' + m + '">' + ico('mode_' + m.toLowerCase()) + '<span>' + esc(S('drive_' + m.toLowerCase())) + '</span></button>';
      };
      const regenOk = !snow && !c.energy;
      const rg = (l, key) => {
        const en = regenOk || (l === 'ONE_PEDAL' && !snow);
        return '<button class="b' + (c.regen === l ? ' on' : '') + (en ? '' : ' dis') + '" data-a="regen" data-v="' + l + '"' + (en ? '' : ' disabled') + '>' + esc(S(key)) + '</button>';
      };
      const energy = k.known ? '<button class="b full dash-energy' + (c.energy ? ' on' : '') + (snow ? ' dis' : '') + '" data-a="energy" data-hl="energy"' + (snow ? ' disabled' : '') + '>' + esc(S('drive_energy_saving')) + '</button>' : '';
      const custom = c.driveMode === 'CUSTOM' ? this.customCard(c.custom, 'custom', 'custom') : '';
      return '<div class="a-sec" data-hl="drive"><div class="a-h">' + esc(S('drive_section_mode')) + '</div>' +
        // 2.7.0 : les cinq modes en tuiles à pictogramme (ic_mode_*), sur une rangée.
        '<div class="a-grid g5 dash-modes">' + DRIVE.map(dm).join('') + '</div>' + energy + '</div>' + custom +
        '<div class="a-sec" data-hl="regen"><div class="a-h">' + esc(S('drive_section_regen')) + '</div><div class="a-grid g2 dash-stacked">' +
        rg('OFF', 'regen_off') + rg('LOW', 'regen_low') + rg('MEDIUM', 'regen_medium') + rg('HIGH', 'regen_high') + rg('ADAPTIVE', 'regen_adaptive_short') + rg('ONE_PEDAL', 'regen_one_pedal_short') +
        '</div></div>' + this.batHeatSection();
    }
    /** Chauffage intelligent de la batterie : ON / OFF, état, rappel de la coupure automatique. */
    batHeatSection() {
      const c = car(), bh = state.auto.bh;
      if (!caps().batHeat) return '';
      const b = (on, key) => '<button class="b' + (c.batHeat === on ? ' on' : '') + '" data-a="batHeat" data-v="' + (on ? 1 : 0) + '">' + esc(S(key)) + '</button>';
      const status = !c.batHeat ? S('batheat_status_off') : bh.on ? S('batheat_status_countdown', bh.minutes) : S('batheat_status_stays_on');
      return '<div class="a-sec" data-hl="batheat"><div class="a-h">' + esc(S('batheat_section')) + '</div><div class="a-grid g2">' + b(true, 'common_on') + b(false, 'common_off') + '</div>' +
        '<div class="a-desc dash-batheat-status">' + esc(status) + '</div><div class="a-desc">' + esc(S('batheat_hint')) + '</div></div>';
    }
    /** Carte « Mode personnalisé » : puissance, direction, pédale (index 0/1/2). */
    customCard(vals, act, hl) {
      const row = (field, labelKey, keys) => '<div class="a-row"><span class="a-sub" style="min-width:110px;margin:0">' + esc(S(labelKey)) + '</span><div class="a-grid g3" style="flex:1">' +
        keys.map((k, i) => '<button class="b' + (vals[field] === i ? ' on' : '') + '" data-a="' + act + '" data-v="' + field + ':' + i + '">' + esc(S(k)) + '</button>').join('') + '</div></div>';
      return '<div class="a-sec" data-hl="' + hl + '"><div class="a-h">' + esc(S('drive_section_custom')) + '</div>' +
        row('power', 'drive_custom_power', ['drive_eco', 'drive_normal', 'drive_sport']) +
        row('steer', 'drive_custom_steering', ['drive_custom_comfort', 'drive_normal', 'drive_sport']) +
        row('pedal', 'drive_custom_pedal', ['drive_custom_comfort', 'drive_normal', 'drive_sport']) + '</div>';
    }
    adasButtons(cur, act) {
      const k = caps();
      const b = (i, key) => '<button class="b' + (cur === i ? ' on' : '') + '" data-a="' + act + '" data-v="' + i + '">' + esc(S(key)) + '</button>';
      return '<div class="a-grid g3">' + b(0, 'adas_off') + b(1, 'adas_limiteur_short') + b(2, 'adas_auto') + '</div>' +
        '<div class="a-grid g3" style="margin-top:5px">' + b(3, 'adas_acc') + b(4, k.fifth) + '<span></span></div>';
    }
    /** Tableau de bord Android : grand titre, puis sous-cartes avec leurs propres contours. */
    dashCard(key, title, body, layout = '') {
      return '<div class="a-card dash-card" data-hl="' + key + '"><div class="a-h">' + esc(S(title)) +
        '</div><div class="dash-card-body' + (layout ? ' ' + layout : '') + '">' + body + '</div></div>';
    }
    dashPanel(title, body, hl = '') {
      return '<div class="dash-panel"' + (hl ? ' data-hl="' + hl + '"' : '') + '><div class="a-h">' +
        esc(S(title)) + '</div>' + body + '</div>';
    }
    dashSafety() {
      const c = car(), k = caps();
      let h = '<div class="a-sec" data-hl="adas"><div class="a-h">ADAS</div>' + this.adasButtons(c.adas, 'adas') + '</div>';
      // Carte Alertes
      const tsr = k.known ? '<div data-hl="tsr"><div class="a-row"><span class="lbl">' + esc(S('adas_tsr')) + '</span>' + sw(c.tsr, 'tsr') + '</div></div>' : '';
      let alerts;
      if (k.twoAlerts) {
        const en = !k.known || c.tsr;
        alerts = '<div class="' + (en ? '' : 'dim') + '">' +
          '<div class="a-row"><span class="lbl">' + esc(S('adas_overspeed_alarm')) + '</span>' + sw(c.overspeed, 'overspeed', !en) + '</div>' +
          '<div class="a-row"><span class="lbl">' + esc(S('adas_speed_limit_tone')) + '</span>' + sw(c.speedTone, 'speedTone', !en) + '</div></div>';
      } else {
        alerts = '<div class="a-row"><span class="lbl">' + esc(S('adas_sound_warning')) + '</span>' + sw(c.sound, 'sound') + '</div>';
      }
      h += this.dashCard('alerts', 'card_alerts',
        this.dashPanel('adas_section_sounds', '<div class="dash-alerts' + (tsr ? ' has-tsr' : '') + '">' +
          tsr + '<div data-hl="alerts-sound">' + alerts + '</div></div>'), 'dash-alert-card');
      if (k.known) {
        const md = (m, key) => '<button class="b' + (c.aebMode === m ? ' on' : '') + (c.aebOn ? '' : ' dis') + '" data-a="aebMode" data-v="' + m + '"' + (c.aebOn ? '' : ' disabled') + '>' + esc(S(key)) + '</button>';
        const sn = (s, key) => '<button class="b' + (c.aebSen === s ? ' on' : '') + '" data-a="aebSen" data-v="' + s + '">' + esc(S(key)) + '</button>';
        h += this.dashCard('aeb', 'aeb_card_title',
          this.dashPanel('elk_section_toggle', '<div class="dash-centered">' + sw(c.aebOn, 'aebOn') + '</div>') +
          this.dashPanel('elk_section_mode', '<div class="a-grid dash-stacked">' + md(1, 'adas_aeb_alarm') + md(2, 'adas_aeb_alarm_brake') + '</div>') +
          this.dashPanel('aeb_section_sensitivity', '<div class="a-grid dash-stacked">' + sn(1, 'aeb_sensitivity_low') + sn(2, 'aeb_sensitivity_standard') + sn(3, 'aeb_sensitivity_high') + '</div>'),
          'dash-aeb');
      }
      // ELK
      const elkOn = c.elkMode !== ELK.OFF;
      const em = (m, key) => '<button class="b' + (c.elkMode === m ? ' on' : '') + (elkOn ? '' : ' dis') + '" data-a="elkMode" data-v="' + m + '"' + (elkOn ? '' : ' disabled') + '>' + esc(S(key)) + '</button>';
      const es = (s, key) => '<button class="b' + (c.elkSen === s ? ' on' : '') + (elkOn ? '' : ' dis') + '" data-a="elkSen" data-v="' + s + '"' + (elkOn ? '' : ' disabled') + '>' + esc(S(key)) + '</button>';
      const act = k.s132
        ? '<div class="a-row"><span class="lbl">' + esc(S('elk_label_enable')) + '</span>' + sw(elkOn, 'elkOn') + '</div>' +
          '<div class="a-row"><span class="lbl">' + esc(S('elk_sound_warning')) + '</span>' + sw(c.elkSound, 'elkSound', !elkOn) + '</div>' +
          '<div class="a-row"><span class="lbl">' + esc(S('elk_vibration_reminder')) + '</span>' + sw(c.elkVib, 'elkVib', !elkOn) + '</div>'
        : '<div class="dash-centered">' + sw(elkOn, 'elkOn') + '</div>';
      h += this.dashCard('elk', 'elk_card_title',
        this.dashPanel('elk_section_toggle', act) +
        this.dashPanel('elk_section_mode', '<div class="a-grid dash-stacked">' + em(ELK.ALERT, 'elk_mode_alert') + em(ELK.ASSIST, 'elk_mode_assist') + (k.s132 ? '' : em(ELK.EMERGENCY, 'elk_mode_emergency')) + '</div>') +
        this.dashPanel('elk_section_sensitivity', '<div class="a-grid dash-stacked">' + es(1, 'elk_sensitivity_low') + es(2, 'elk_sensitivity_standard') + es(3, 'elk_sensitivity_high') + '</div>'),
        'dash-elk');
      // ESC + somnolence
      if (k.esc) {
        const pair = (act2, val) => '<div class="a-grid g2"><button class="b' + (val ? ' on' : '') + '" data-a="' + act2 + '" data-v="1">' + esc(S('common_on')) + '</button><button class="b' + (!val ? ' on' : '') + '" data-a="' + act2 + '" data-v="0">' + esc(S('common_off')) + '</button></div>';
        const sn = (s, key) => '<button class="b' + (c.dmsSen === s ? ' on' : '') + '" data-a="dmsSen" data-v="' + s + '">' + esc(S(key)) + '</button>';
        h += '<div class="a-sec dash-esc" data-hl="esc">' +
          '<div data-hl="esc-esc"><div class="a-h">' + esc(S('safety_esc')) + '</div>' + pair('esc', c.esc) + '</div>' +
          '<div data-hl="esc-dms"><div class="a-h">' + esc(S('safety_drowsiness')) + '</div>' + pair('dms', c.dms) + '</div>' +
          '<div data-hl="esc-dms"><div class="a-h">' + esc(S('safety_drowsiness_sensitivity')) + '</div><div class="a-grid g3">' +
          sn(1, 'sens_low') + sn(2, 'sens_medium') + sn(3, 'sens_high') + '</div></div></div>';
      }
      return h;
    }
    dashComfort() {
      const c = car(), k = caps();
      let h = '';
      if (k.heat) {
        const seat = (side, lvl) => {
          const b = (n, key) => '<button class="b' + (lvl === n ? ' on' : '') + '" data-a="seat' + side + '" data-v="' + n + '">' + esc(S(key)) + '</button>';
          return '<div class="a-grid g2 dash-stacked">' + (k.seatOnOff ? b(0, 'climate_off') + b(3, 'climate_on')
            : b(0, 'climate_off') + b(2, 'climate_level_2') + b(1, 'climate_level_1') + b(3, 'climate_level_3')) + '</div>';
        };
        h += this.dashCard('heat', 'card_climate',
          (k.heatWheel ? this.dashPanel('climate_steering_heat', '<div class="dash-centered">' + sw(c.steering, 'steer') + '</div>', 'heat-steer') : '') +
          (k.heatSeat ? this.dashPanel('climate_seat_left', seat('L', seatShown(c.seatL)), 'heat-seats') +
            this.dashPanel('climate_seat_right', seat('R', seatShown(c.seatR)), 'heat-seats') : ''),
          'dash-heating' + (k.heatWheel ? '' : ' no-wheel'));
      }
      if (k.beam) {
        const hb = (on, key) => '<button class="b' + (c.highBeam === on ? ' on' : '') + '" data-a="highBeam" data-v="' + (on ? 1 : 0) + '">' + esc(S(key)) + '</button>';
        h += this.dashCard('highbeam', 'card_lighting',
          this.dashPanel('lighting_auto_high_beam', '<div class="a-grid g2">' + hb(true, 'common_on') + hb(false, 'common_off') + '</div>'));
      }
      if (k.clim) {
        const cl = c.clim;
        h += this.dashCard('clim', 'clim_card_title',
          '<div class="dash-panel"><div class="a-row"><span class="lbl">' + esc(S('clim_temperature')) + '</span><span class="a-val" data-out="climTemp">' + tempTxt(cl.temp, cl, (t) => t + '°') + '</span></div>' +
          range('climTemp', cl.tMin, cl.tMax, cl.temp) + '</div>' +
          '<div class="dash-panel"><div class="a-row"><span class="lbl">' + esc(S('clim_fan')) + '</span><span class="a-val" data-out="climFan">' + (cl.auto ? esc(S('clim_auto').toUpperCase()) : cl.fan) + '</span></div>' +
          range('climFan', cl.fMin, cl.fMax, cl.fan) + '</div>', 'dash-climate');
        const tg = (a, on, key) => {
          const eco = a === 'climEco';
          return '<button class="b' + (on ? ' on' : '') + (eco ? ' dash-climate-eco eco' : '') +
            '" data-a="' + a + '"' + (eco ? ' data-hl="hvac-eco"' : '') + '>' +
            (eco ? ico('mode_eco') : '') + esc(S(key)) + '</button>';
        };
        const lp = (n, key) => '<button class="b' + (cl.loop === n ? ' on' : '') + '" data-a="climLoop" data-v="' + n + '">' + esc(S(key)) + '</button>';
        const av = (n) => '<button class="b' + (cl.autoVol === n ? ' on' : '') + '" data-a="climAutoVol" data-v="' + n + '">' + esc(S(AUTOVOL_KEY[n])) + '</button>';
        h += this.dashCard('climmodes', 'clim_modes_title',
          this.dashPanel('clim_section_switches', '<div class="a-grid g1 dash-stacked">' + tg('climPower', cl.power, 'clim_power') + tg('climAc', cl.ac, 'clim_ac') + tg('climAuto', cl.auto, 'clim_auto') + tg('climEco', cl.eco, 'clim_eco') + '</div>') +
          this.dashPanel('clim_section_loop', '<div class="a-grid g1 dash-stacked">' + lp(0, 'clim_loop_inner') + lp(1, 'clim_loop_outside') + lp(2, 'clim_loop_auto') + '</div>') +
          // Débit d'air en mode AUTO (issue #178) : réglage de la voiture, 0 = fort, 1 = moyen, 2 = faible.
          this.dashPanel('clim_section_autovol', '<div class="a-grid g1 dash-stacked">' + av(0) + av(1) + av(2) + '</div>', 'autovol'),
          'dash-climate-modes');
        // Sens de l'air : boutons cumulables ; la lunette arrière est le dégivrage arrière.
        const ab = (a, on, key, icon) => '<button class="b air' + (on ? ' on' : '') + '" data-a="' + a + '">' + AIR_ICON[icon] + '<span>' + esc(S(key)) + '</span></button>';
        h += this.dashCard('airflow', 'clim_section_airflow', '<div class="a-grid g4">' +
          ab('airFace', cl.air.face, 'clim_air_face', 'face') + ab('airFeet', cl.air.feet, 'clim_air_feet', 'feet') +
          ab('airWs', cl.air.ws, 'clim_air_windshield_front', 'ws') + ab('climDefR', cl.defR, 'clim_air_windshield_rear', 'rear') + '</div>', 'dash-air');
      }
      return h;
    }

    // ── Profils ────────────────────────────────────────────────────────────
    profileSummary(p) {
      const k = caps();
      let a = '';
      if (k.g === 'SWI133') a = ['ADAS Off', 'Lim.', 'Auto', 'ACC', 'ICA'][p.adas];
      else if (k.vsm) a = p.adas === 3 ? 'ACC' : p.adas === 4 ? 'TJA' : 'ADAS Off';
      const parts = [];
      if (catOn(p, 'drive')) parts.push(DRIVE_LABEL[p.driveMode], p.regenOn !== false ? regenName(p.regen) : S('regen_unchanged_short'));
      if (catOn(p, 'safety') && a) parts.push(a);
      // Rien à citer : le résumé nomme les catégories actives.
      if (!parts.length) ['drive', 'safety', 'comfort'].forEach((c) => { if (catOn(p, c)) parts.push(S('profile_cat_' + c)); });
      return ': ' + parts.join(' · ');
    }
    /** Profils 2.7.0 : grille de trois colonnes, profil appliqué marqué « Actif » (item_profile.xml). */
    profilesHtml() {
      const grip = '<svg class="p-grip" viewBox="0 0 24 24" aria-hidden="true"><path d="M11,18c0,1.1 -0.9,2 -2,2s-2,-0.9 -2,-2 0.9,-2 2,-2 2,0.9 2,2zM9,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2zM9,4c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2zM15,8c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2zM15,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2zM15,16c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2z" fill="currentColor"/></svg>';
      const items = state.profiles.map((p) => {
        const def = p.id === state.defaultId, act = p.id === state.activeProfileId;
        return '<div class="p-item' + (act ? ' act' : '') + '" data-hl="plist" data-pid="' + p.id + '"><div class="p-top">' + grip + '<span class="p-name">' + esc(p.name) + '</span>' +
          (act ? '<span class="p-badge act">' + esc(S('overlay_profile_active')) + '</span>' : '') +
          (def ? '<span class="p-badge" data-hl="pdefault">' + esc(S('profile_default_badge')) + '</span>' : '') +
          '<button class="p-more" data-a="pMenu" data-v="' + p.id + '" aria-label="' + esc(S('profile_menu')) + '">⋮</button></div>' +
          '<div class="p-sum">' + esc(this.profileSummary(p).replace(/^: /, '')) + '</div><div class="p-btns" data-hl="pbtns">' +
          '<button class="b solid full" data-a="pApply" data-v="' + p.id + '">' + esc(S('profile_apply_now')) + '</button>' +
          '<div class="p-row2"><button class="b" data-a="pEdit" data-v="' + p.id + '">' + esc(S('profile_edit')) + '</button>' +
          '<button class="b" data-a="pDefault" data-v="' + p.id + '">' + esc(S('profile_set_default')) + '</button></div></div></div>';
      }).join('');
      const empty = '<div class="a-desc" style="text-align:center;padding:40px 0">' + esc(L('Aucun profil. Créez-en un avec « Nouveau profil ».', 'No profile yet. Create one with “New profile”.')) + '</div>';
      return '<div class="a-page p-page"><div class="a-scroll">' + (items ? '<div class="p-grid">' + items + '</div>' : empty) + '</div>' +
        '<button class="b primary full up p-new" data-a="pNew" data-hl="pnew">' + esc(S('profile_add')) + '</button></div>';
    }

    /**
     * Ordre des profils (ProfileFragment, ItemTouchHelper dans les quatre directions) : après
     * l'appui long, la carte prend un anneau et suit le doigt dans la grille, la grille défile près
     * de ses bords, un bandeau dit la position ; l'ordre est enregistré au relâcher.
     */
    startProfileDrag(item) {
      const list = item.parentNode, scroller = list.parentNode, ids0 = state.profiles.map((p) => p.id);
      const name = (state.profiles.find((p) => p.id === item.getAttribute('data-pid')) || {}).name || '';
      this._drag = true; this._noClick = true;
      item.classList.add('p-lift');
      scroller.style.position = 'relative';
      const hint = document.createElement('div'); hint.className = 'p-drag-hint'; scroller.appendChild(hint);
      const maj = () => { hint.textContent = S('profile_drag_hint', name, Array.from(list.children).indexOf(item) + 1); };
      maj();
      const move = (ev) => {
        const r = scroller.getBoundingClientRect();
        if (ev.clientY < r.top + 30) scroller.scrollTop -= 10; else if (ev.clientY > r.bottom - 30) scroller.scrollTop += 10;
        const items = Array.from(list.children), cur = items.indexOf(item);
        for (let i = 0; i < items.length; i++) {
          if (i === cur) continue;
          const o = items[i].getBoundingClientRect();
          if (ev.clientX < o.left || ev.clientX > o.right || ev.clientY < o.top || ev.clientY > o.bottom) continue;
          list.insertBefore(item, i < cur ? items[i] : items[i].nextSibling);
          break;
        }
        maj();
      };
      const fin = () => {
        window.removeEventListener('pointermove', move); window.removeEventListener('pointerup', fin); window.removeEventListener('pointercancel', fin);
        const ids = Array.from(list.children).map((n) => n.getAttribute('data-pid'));
        this._drag = false;
        // Le clic qui suit le relâcher (sur un bouton de la carte) ne doit pas partir.
        setTimeout(() => { this._noClick = false; }, 0);
        if (ids.join() !== ids0.join()) state.profiles = ids.map((id) => state.profiles.find((p) => p.id === id));
        commit(); this.render();
      };
      window.addEventListener('pointermove', move); window.addEventListener('pointerup', fin); window.addEventListener('pointercancel', fin);
    }

    startEdit(p) {
      this.ui.edit = p ? Object.assign({}, p, { hvac: Object.assign({}, p.hvac), cat: Object.assign({ drive: true, safety: true, comfort: true }, p.cat), _new: false, _default: p.id === state.defaultId })
        : Object.assign(mkProfile({ name: '' }), { _new: true, _default: state.profiles.length === 0 });
      // A9 : des chauffages jamais vus dans l'éditeur s'ouvrent décochés (DrivingProfile.forHeatChoice).
      const k = caps(), e = this.ui.edit;
      if (k.a9 && k.heat && !e.heatChosen && !e._new) { e.steeringApply = false; e.seatApply = false; }
      this.ui.tabs.edit = 0;
    }
    editHtml() {
      const e = this.ui.edit; if (!e) return '';
      const name = esc(S('profile_name_hint'));
      const head = '<div class="pe-head"><span class="a-title">' + esc(e._new ? S('profile_add') : S('profile_edit')) + '</span>' +
        '<label class="pe-name" data-hl="ename"><input class="a-input" data-c="eName" data-fid="eName" maxlength="30" placeholder=" " value="' + esc(e.name) + '">' +
        '<span>' + name + '</span></label>' +
        '<div class="pe-def"><span class="lbl">' + esc(S('profile_set_as_default')) + '</span>' + sw(e._default, 'eDefault') + '</div></div>';
      // Une page sans aucun réglage sur ce firmware reste absente du rail, comme avant.
      const cat = (key, content, tail) => ({
        label: S('profile_cat_' + key), off: !catOn(e, key), icon: { drive: 'steering', safety: 'shield', comfort: 'armchair' }[key],
        page: content || tail ? this.catPage(e, key, content, tail) : ''
      });
      const body = this.railLayout('edit', [
        cat('drive', this.editDrive(e)),
        cat('safety', this.editSafety(e)),
        cat('comfort', this.editComfort(e), this.editBt(e))
      ]);
      const foot = '<div class="pe-foot"><button class="b up" data-a="eCancel">' + esc(S('profile_cancel')) + '</button><button class="b primary up" data-a="eSave" data-hl="esave">' + esc(S('profile_save')) + '</button></div>';
      return '<div class="a-page pe-page">' + head + body + foot + '</div>';
    }
    /**
     * Interrupteur général d'une catégorie : coupée, la page se replie sur une phrase et le
     * profil n'y écrit rien. [tail] reste affiché dans tous les cas (association Bluetooth).
     */
    catPage(e, key, content, tail) {
      const on = catOn(e, key);
      return '<div class="a-sec pe-category" data-hl="p-cat"><div class="a-row"><span class="lbl">' + esc(S('profile_cat_apply_' + key)) + '</span>' + sw(on, 'eCat', false, key) + '</div></div>' +
        (on ? content : '<div class="a-desc a-cat-off">' + esc(S('profile_cat_off_' + key)) + '</div>') + (tail || '');
    }
    editDrive(e) {
      const k = caps(), snow = e.driveMode === 'SNOW';
      const dm = (m) => { const on = e.driveMode === m; return '<button class="b' + (on ? ' on' : '') + (on && m === 'ECO' ? ' eco' : on && m === 'SPORT' ? ' warn' : '') + '" data-a="eDrive" data-v="' + m + '">' + esc(S('drive_' + m.toLowerCase())) + '</button>'; };
      const ok = !snow && !e.energy, regenOn = e.regenOn !== false;
      // Interrupteur de la section coupé (issue #140) : plus aucun niveau n'est accessible.
      const rg = (l, key) => { const en = regenOn && (ok || (l === 'ONE_PEDAL' && !snow)); return '<button class="b' + (e.regen === l ? ' on' : '') + (en ? '' : ' dis') + '" data-a="eRegen" data-v="' + l + '"' + (en ? '' : ' disabled') + '>' + esc(S(key)) + '</button>'; };
      const custom = e.driveMode === 'CUSTOM'
        ? this.customCard({ power: e.customPower, steer: e.customSteer, pedal: e.customPedal }, 'eCustom', 'p-custom') : '';
      return '<div class="a-sec pe-drive"><div class="a-h">' + esc(S('drive_section_mode')) + '</div><div class="a-grid g3">' + dm('ECO') + dm('NORMAL') + dm('SPORT') + '</div><div class="a-grid g2">' + dm('SNOW') + dm('CUSTOM') + '</div>' +
        (k.known ? '<button class="b full' + (e.energy ? ' on' : '') + (snow ? ' dis' : '') + '" data-a="eEnergy"' + (snow ? ' disabled' : '') + '>' + esc(S('drive_energy_saving')) + '</button>' : '') + '</div>' + custom +
        '<div class="a-sec pe-regen" data-hl="p-regen"><div class="a-row pe-section-title"><span class="lbl">' + esc(S('drive_section_regen')) + '</span>' + sw(regenOn, 'eRegenOn') + '</div><div class="a-grid g3">' +
        rg('OFF', 'regen_off') + rg('LOW', 'regen_low') + rg('MEDIUM', 'regen_medium') + '</div><div class="a-grid g3">' +
        rg('HIGH', 'regen_high') + rg('ADAPTIVE', 'regen_adaptive_short') + rg('ONE_PEDAL', 'regen_one_pedal_short') + '</div>' +
        (regenOn ? '' : '<div class="a-desc">' + esc(S('regen_unchanged_note')) + '</div>') + '</div>';
    }
    editSafety(e) {
      const k = caps();
      let h = '';
      if (k.known) h += '<div class="a-sec"><div class="a-h">' + esc(S('adas_tsr')) + '</div><div class="a-row"><span class="lbl">' + esc(S('adas_tsr')) + '</span>' + sw(e.tsr, 'eTsr') + '</div></div>';
      const alerts = k.twoAlerts
        ? '<div class="a-row"><span class="lbl">' + esc(S('adas_overspeed_alarm')) + '</span>' + sw(e.overspeed, 'eOverspeed') + '</div><div class="a-row"><span class="lbl">' + esc(S('adas_speed_limit_tone')) + '</span>' + sw(e.speedTone, 'eSpeedTone') + '</div>'
        : '<div class="a-row"><span class="lbl">' + esc(S('adas_sound_warning')) + '</span>' + sw(e.sound, 'eSound') + '</div>';
      h += '<div class="a-sec"><div class="a-h">ADAS</div>' + alerts + this.adasButtons(e.adas, 'eAdas') + '</div>';
      if (k.known) {
        const b = (a, v, cur, key, dis) => '<button class="b' + (cur === v ? ' on' : '') + (dis ? ' dis' : '') + '" data-a="' + a + '" data-v="' + v + '"' + (dis ? ' disabled' : '') + '>' + esc(S(key)) + '</button>';
        h += '<div class="a-sec" data-hl="p-aeb"><div class="a-h">' + esc(S('adas_section_aeb')) + '</div><div class="a-row"><span class="lbl">' + esc(S('adas_aeb_switch')) + '</span>' + sw(e.aebOn, 'eAebOn') + '</div>' +
          '<div class="a-grid g2">' + b('eAebMode', 1, e.aebMode, 'adas_aeb_alarm', !e.aebOn) + b('eAebMode', 2, e.aebMode, 'adas_aeb_alarm_brake', !e.aebOn) + '</div>' +
          '<div class="a-grid g3" style="margin-top:5px">' + b('eAebSen', 1, e.aebSen, 'aeb_sensitivity_low', !e.aebOn) + b('eAebSen', 2, e.aebSen, 'aeb_sensitivity_standard', !e.aebOn) + b('eAebSen', 3, e.aebSen, 'aeb_sensitivity_high', !e.aebOn) + '</div></div>';
        const dis = !e.elkOn;
        h += '<div class="a-sec"><div class="a-h">' + esc(S('elk_card_title')) + '</div><div class="a-row"><span class="lbl">' + esc(S('elk_profile_label')) + '</span>' + sw(e.elkOn, 'eElkOn') + '</div>' +
          (k.s132 ? '<div class="a-row"><span class="lbl">' + esc(S('elk_sound_warning')) + '</span>' + sw(e.elkSound, 'eElkSound', dis) + '</div><div class="a-row"><span class="lbl">' + esc(S('elk_vibration_reminder')) + '</span>' + sw(e.elkVib, 'eElkVib', dis) + '</div>' : '') +
          '<div class="a-grid ' + (k.s132 ? 'g2' : 'g3') + '">' + b('eElkMode', ELK.ALERT, e.elkMode, 'elk_mode_alert', dis) + b('eElkMode', ELK.ASSIST, e.elkMode, 'elk_mode_assist', dis) + (k.s132 ? '' : b('eElkMode', ELK.EMERGENCY, e.elkMode, 'elk_mode_emergency', dis)) + '</div>' +
          '<div class="a-grid g3" style="margin-top:5px">' + b('eElkSen', 1, e.elkSen, 'elk_sensitivity_low', dis) + b('eElkSen', 2, e.elkSen, 'elk_sensitivity_standard', dis) + b('eElkSen', 3, e.elkSen, 'elk_sensitivity_high', dis) + '</div></div>';
      }
      if (k.esc) {
        const b = (a, v, cur, key) => '<button class="b' + (cur === v ? ' on' : '') + '" data-a="' + a + '" data-v="' + v + '">' + esc(S(key)) + '</button>';
        h += '<div class="a-sec" data-hl="p-esc"><div class="a-h">' + esc(S('safety_esc')) + '</div><div class="a-grid g2">' + b('eEsc', 1, e.esc ? 1 : 0, 'common_on') + b('eEsc', 0, e.esc ? 1 : 0, 'common_off') + '</div>' +
          '<div class="a-sub" style="margin-top:8px">' + esc(S('safety_drowsiness')) + '</div><div class="a-grid g2">' + b('eDms', 1, e.dms ? 1 : 0, 'common_on') + b('eDms', 0, e.dms ? 1 : 0, 'common_off') + '</div>' +
          '<div class="a-sub" style="margin-top:8px">' + esc(S('safety_drowsiness_sensitivity')) + '</div><div class="a-grid g3">' + b('eDmsSen', 1, e.dmsSen, 'sens_low') + b('eDmsSen', 2, e.dmsSen, 'sens_medium') + b('eDmsSen', 3, e.dmsSen, 'sens_high') + '</div></div>';
      }
      return h;
    }
    editComfort(e) {
      const k = caps();
      let h = '';
      if (k.heat) {
        const b = (a, v, cur, key, dis) => '<button class="b' + (cur === v ? ' on' : '') + (dis ? ' dis' : '') + '" data-a="' + a + '" data-v="' + v + '"' + (dis ? ' disabled' : '') + '>' + esc(S(key)) + '</button>';
        if (k.heatWheel) h += '<div class="a-sec" data-hl="p-heat"><div class="a-row pe-section-title"><span class="lbl">' + esc(S('climate_steering_heat')) + '</span>' + sw(e.steeringApply, 'eSteerApply') + '</div>' +
          '<div class="a-grid g2">' + b('eSteer', 0, e.steeringOn ? 1 : 0, 'climate_off', !e.steeringApply) + b('eSteer', 1, e.steeringOn ? 1 : 0, 'climate_on', !e.steeringApply) + '</div></div>';
        const seat = (label, action, cur) => {
          const lv = (v, key) => b(action, v, seatShown(cur), key, !e.seatApply);
          return '<div><div class="a-h">' + esc(S(label)) + '</div><div class="a-grid g2">' +
            (k.seatOnOff ? lv(0, 'climate_off') + lv(3, 'climate_on')
              : lv(0, 'climate_off') + lv(1, 'climate_level_1') + lv(2, 'climate_level_2') + lv(3, 'climate_level_3')) + '</div></div>';
        };
        if (k.heatSeat) h += '<div class="a-sec" data-hl="p-heat"><div class="a-row pe-section-title"><span class="lbl">' + esc(S('climate_seat_heat')) + '</span>' + sw(e.seatApply, 'eSeatApply') + '</div>' +
          '<div class="pe-seats">' + seat('climate_seat_left', 'eSeatL', e.seatL) + seat('climate_seat_right', 'eSeatR', e.seatR) + '</div></div>';
      }
      if (k.beam) {
        const on = e.beam != null, cur = e.beam !== false;
        const hb = (v, key) => '<button class="b' + (cur === v ? ' on' : '') + (on ? '' : ' dis') + '" data-a="eBeam" data-v="' + (v ? 1 : 0) + '"' + (on ? '' : ' disabled') + '>' + esc(S(key)) + '</button>';
        h += '<div class="a-sec" data-hl="p-beam"><div class="a-row pe-section-title"><span class="lbl">' + esc(S('lighting_auto_high_beam')) + '</span>' + sw(on, 'eBeamOn') + '</div>' +
          '<div class="a-grid g2">' + hb(false, 'climate_off') + hb(true, 'climate_on') + '</div></div>';
      }
      if (k.clim) h += this.editHvac(e.hvac);
      return h;
    }
    /** Association Bluetooth : hors de la zone repliable, elle déclenche le profil sans être un réglage de confort. */
    editBt(e) {
      const opts = '<option value="">' + esc(S('profile_bt_none')) + '</option>' + state.bt.devices.map((d) => '<option value="' + esc(d.mac) + '"' + (e.bt === d.mac ? ' selected' : '') + '>' + esc(d.name) + ' (' + esc(d.mac) + ')</option>').join('');
      return '<label class="a-sec pe-bt" data-hl="p-bt"><span class="a-h">' + esc(S('profile_bt_device_label')) +
        '</span><select class="a-select" data-c="eBt">' + opts + '</select></label>';
    }

    /** Bloc climatisation du profil, décoché par défaut. */
    editHvac(hv) {
      const on = hv.enabled, dimOff = on && hv.power ? '' : ' dim';
      const b = (a, active, label, v, dis) => '<button class="b sm' + (active ? ' on' : '') + (dis ? ' dis' : '') + '" data-a="' + a + '"' + (v != null ? ' data-v="' + v + '"' : '') + (dis ? ' disabled' : '') + '>' + label + '</button>';
      let h = '<div class="a-sec" data-hl="p-hvac"><div class="a-row pe-section-title"><span class="lbl">' + esc(S('profile_hvac_title')) + '</span>' + sw(on, 'hvOn') + '</div>';
      {
        const off = !on || !hv.power;
        const air = hv.air;
        const has = (bit) => air != null && (air & bit) !== 0;
        // Comme fragment_profile_edit.xml : icône de 28 dp au-dessus d'un texte de 12 sp.
        // En Auto, la voiture règle le sens de l'air (#314) : seuls le dégivrage arrière et « Inchangé » restent réglables.
        const ba = (active, icon, key, v, no = off || (hv.auto && v !== 'none' && v !== AIR.REAR)) => '<button class="b air sm' + (active ? ' on' : '') + (no ? ' dis' : '') + '" data-a="hvAir" data-v="' + v + '"' + (no ? ' disabled' : '') + '>' +
          (icon ? AIR_ICON[icon] : '') + '<span>' + esc(S(key)) + '</span></button>';
        h += '<div class="a-row"><span class="a-sub" style="min-width:80px;margin:0">' + esc(S('profile_hvac_row_clim')) + '</span><div class="a-grid g3" style="flex:1">' +
          b('hvPower', hv.power, esc(S('profile_hvac_on'))) + b('hvAc', hv.ac, esc(S('clim_ac')), null, off) + b('hvAuto', hv.auto, esc(S('clim_auto')), null, off) + '</div></div>' +
          '<div class="a-row"><span class="a-sub" style="min-width:80px;margin:0">' + esc(S('profile_hvac_row_eco')) + '</span><div class="a-grid g3" style="flex:1">' +
          b('hvEco', hv.eco === true, esc(S('profile_hvac_eco_on')), 1, off) + b('hvEco', hv.eco === false, esc(S('profile_hvac_eco_off')), 0, off) + b('hvEco', hv.eco == null, esc(S('profile_hvac_unchanged')), 'none', off) + '</div></div>' +
          '<div class="a-row"><span class="a-sub" style="min-width:80px;margin:0">' + esc(S('profile_hvac_row_autovol')) + '</span><div class="a-grid g4" style="flex:1">' +
          [2, 1, 0].map((n) => b('hvVol', hv.autoVol === n, esc(S(AUTOVOL_KEY[n])), n, off)).join('') + b('hvVol', hv.autoVol == null, esc(S('profile_hvac_unchanged')), 'none', off) + '</div></div>' +
          '<div class="' + dimOff.trim() + '"><div class="a-row"><span class="a-sub" style="min-width:80px;margin:0">' + esc(S('clim_temperature')) + '</span><div style="flex:1">' + range('hvTemp', 15, 33, hv.temp, off) + '</div><span class="a-val" data-out="hvTemp">' + esc(S('profile_hvac_temp_value', hv.temp)) + '</span></div>' +
          '<div class="a-row"><span class="a-sub" style="min-width:80px;margin:0">' + esc(S('clim_fan')) + '</span><div style="flex:1">' + range('hvFan', 1, 11, hv.fan, off || hv.auto) + '</div><span class="a-val" data-out="hvFan">' + (hv.auto ? esc(S('clim_auto')) : hv.fan) + '</span></div>' +
          '<div class="a-row"><span class="a-sub" style="min-width:80px;margin:0">' + esc(S('profile_hvac_row_loop')) + '</span><div class="a-grid g4" style="flex:1">' +
          b('hvLoop', hv.loop === 0, esc(S('clim_loop_inner')), 0, off) + b('hvLoop', hv.loop === 1, esc(S('clim_loop_outside')), 1, off) + b('hvLoop', hv.loop === 2, esc(S('clim_loop_auto')), 2, off) + b('hvLoop', hv.loop == null, esc(S('profile_hvac_unchanged')), 'none', off) + '</div></div>' +
          '<div class="a-row"><span class="a-sub" style="min-width:80px;margin:0">' + esc(S('profile_hvac_row_air')) + '</span><div class="a-grid g5" style="flex:1">' +
          ba(has(AIR.FACE), 'face', 'clim_air_face', AIR.FACE) + ba(has(AIR.FEET), 'feet', 'clim_air_feet', AIR.FEET) +
          ba(has(AIR.WS), 'ws', 'clim_air_windshield_front', AIR.WS) + ba(has(AIR.REAR), 'rear', 'clim_air_windshield_rear', AIR.REAR) +
          ba(air == null, null, 'profile_hvac_unchanged', 'none') + '</div></div>' +
          (!off && hv.auto ? '<div class="a-desc" style="padding:0 0 4px 92px">' + esc(S('clim_auto_air_hint')) + '</div>' : '') + '</div>';
      }
      return h + '</div>';
    }

    // ── Réglages ───────────────────────────────────────────────────────────
    settingsHtml() {
      // 2.7.0 : plus de titre « Réglages » ni de bouton Fermer (le logo ramène au tableau de bord).
      const body = this.railLayout('set', [
        { label: S('settings_cat_lang'), icon: 'language', page: () => this.setLang() },
        { label: S('settings_cat_ui'), icon: 'palette', page: () => this.setUi() },
        { label: S('settings_cat_advanced'), icon: 'adjustments', page: () => this.setAdv() },
        { label: S('settings_cat_info'), icon: 'info', page: () => this.setInfo() }
      ], 'set-pages');
      return '<div class="a-page set-page">' + body + '</div>';
    }
    setLang() {
      const cur = appLang();
      const b = (code) => '<button class="b nc' + (cur === code ? ' on' : '') + '" data-a="lang" data-v="' + code + '">' + esc(S('settings_language_' + code)) + '</button>';
      return '<div class="a-sec" data-hl="s-lang"><div class="a-h">' + esc(S('settings_language')) + '</div><div class="a-grid g6">' +
        ['fr', 'en', 'de', 'es', 'pt', 'it', 'tr', 'pl', 'nb', 'cs', 'ru', 'uk'].map(b).join('') + '</div></div>';
    }
    setUi() {
      const s = state.settings, k = caps();
      const ds = (v, key) => '<button class="b' + (s.defaultScreen === v ? ' on' : '') + '" data-a="defScreen" data-v="' + v + '">' + esc(S(key)) + '</button>';
      const th = (v, key) => '<button class="b' + (s.theme === v ? ' on' : '') + '" data-a="theme" data-v="' + v + '">' + esc(S(key)) + '</button>';
      const desc = (key) => '<div class="a-desc">' + esc(S(key)) + '</div>';
      const cl = k.cluster ? this.setCluster() : '';
      return '<div class="set-2col">' +
        '<div class="a-sec" data-hl="s-default"><div class="a-h">' + esc(S('settings_default_screen')) + '</div><div class="a-grid g3">' + ds('dashboard', 'settings_default_screen_dashboard') + ds('profiles', 'nav_profiles') + ds('shortcuts', 'nav_shortcuts') + '</div></div>' +
        '<div class="a-sec" data-hl="s-theme"><div class="a-h">' + esc(S('settings_theme')) + '</div><div class="a-grid g3">' + th('auto', 'settings_theme_auto') + th('dark', 'settings_theme_dark') + th('light', 'settings_theme_light') + '</div></div>' +
        '<div class="a-sec" data-hl="s-textsize"><div class="a-h">' + esc(S('settings_text_size')) + '</div><div class="a-grid g3">' +
          ['standard', 'large', 'xlarge'].map((v) => '<button class="b' + (s.textSize === v ? ' on' : '') + '" data-a="textSize" data-v="' + v + '">' + esc(S('settings_text_size_' + v)) + '</button>').join('') + '</div></div>' +
        '<div class="a-sec" data-hl="s-fullscreen"><div class="a-h">' + esc(S('settings_fullscreen')) + '</div>' +
          '<div class="a-row"><span class="lbl">' + esc(S('settings_fullscreen_switch')) + '</span>' + sw(s.fullscreen, 'fullscreen') + '</div>' + desc('settings_fullscreen_desc') + '</div>' +
        '<div class="a-sec" data-hl="s-hvaczone"><div class="a-h">' + esc(S('floating_hvac_zone')) + '</div>' +
          '<div class="a-row"><span class="lbl">' + esc(S('floating_hvac_zone_desc')) + '</span>' + sw(s.hvacZone, 'hvacZone') + '</div></div>' +
        '<div class="a-sec" data-hl="s-popupdelay"><div class="a-h">' + esc(S('settings_popup_delay')) + '</div>' +
          '<div class="a-row set-level">' + range('popupDelay', 1, 60, popupDelay()) + '<span class="a-val" data-out="popupDelay">' + popupDelay() + ' s</span></div>' + desc('settings_popup_delay_desc') + '</div>' +
        // Pop-up de charge (ChargePopupSettings) : tous les firmwares.
        '<div class="a-sec" data-hl="s-chargepopup"><div class="a-h">' + esc(S('settings_charge_popup')) + '</div>' +
          '<div class="a-row"><span class="lbl">' + esc(S('settings_charge_popup_switch')) + '</span>' + sw(s.chargePopup, 'chargePopup') + '</div>' + desc('settings_charge_popup_desc') + '</div>' +
        // Côté du menu (NavSide) : Auto suit le volant lu sur la voiture.
        '<div class="a-sec" data-hl="s-navside"><div class="a-h">' + esc(S('settings_nav_side')) + '</div><div class="a-grid g3">' +
          ['auto', 'left', 'right'].map((v) => '<button class="b' + ((s.navSide || 'auto') === v ? ' on' : '') + '" data-a="navSide" data-v="' + v + '">' + esc(S('settings_nav_side_' + v)) + '</button>').join('') + '</div>' +
          '<div class="a-desc">' + esc(S('settings_nav_side_desc', S(car().rhd ? 'settings_nav_side_detected_right' : 'settings_nav_side_detected_left'))) + '</div></div>' +
        // Unité de distance (DistanceSetting) : statistiques, écran conducteur, bulles ; Auto suit la voiture.
        '<div class="a-sec" data-hl="s-distance"><div class="a-h">' + esc(S('settings_distance_unit')) + '</div><div class="a-grid g3">' +
          [['auto', S('cluster_distance_auto_value', S(car().distUnit === 'mi' ? 'cluster_distance_miles' : 'cluster_distance_km'))], ['km', S('cluster_distance_km')], ['mi', S('cluster_distance_miles')]]
            .map(([v, lab]) => '<button class="b' + ((s.distUnit || 'auto') === v ? ' on' : '') + '" data-a="distUnit" data-v="' + v + '">' + esc(lab) + '</button>').join('') + '</div>' + desc('settings_distance_unit_desc') + '</div>' +
        // Unité de pression (2026-11-21) : sa propre carte, hors de l'écran conducteur où elle restait
        // cachée tant que le module n'était pas activé (firmware non compatible).
        '<div class="a-sec" data-hl="s-tyre-unit"><div class="a-h">' + esc(S('cluster_layout_tyre_unit')) + '</div><div class="a-grid g3">' +
          Object.entries(TYRE_UNITS).map(([v, lab]) => '<button class="b' + (tyreUnit() === v ? ' on' : '') + '" style="text-transform:none" data-a="tyUnit" data-v="' + v + '">' + esc(lab) + '</button>').join('') + '</div>' +
          desc('settings_tyre_unit_desc') + '</div>' +
        // Décalage de l'heure affichée (#311) : − / + par minute, 0 = désactivé.
        '<div class="a-sec" data-hl="s-clockoffset"><div class="a-h">' + esc(S('settings_clock_offset')) + '</div><div class="a-row set-clock"><span class="lbl">' + esc(S('settings_clock_offset_desc')) + '</span>' +
          '<button class="mw-step big" data-a="clockOffset" data-v="-1" data-rep aria-label="' + esc(S('settings_clock_offset_minus')) + '">' + MW.minus + '</button><b' + (s.clockOffset ? '' : ' class="off"') + '>' +
          esc(s.clockOffset ? S('settings_clock_offset_value', (s.clockOffset > 0 ? '+' : '\u2212') + Math.abs(s.clockOffset)) : S('settings_clock_offset_off')) + '</b>' +
          '<button class="mw-step big" data-a="clockOffset" data-v="1" data-rep aria-label="' + esc(S('settings_clock_offset_plus')) + '">' + MW.plus + '</button></div></div>' +
        // Affichage du volume (#315) : la pastille de MG4Control, ou rien (défaut) ; la durée seulement avec la pastille.
        '<div class="a-sec" data-hl="s-volume"><div class="a-h">' + esc(S('settings_volume_display')) + '</div><div class="a-grid g2">' +
          ['mg4', 'none'].map((v) => '<button class="b' + (s.volDisplay === v ? ' on' : '') + '" style="text-transform:none" data-a="volDisplay" data-v="' + v + '">' + esc(S('settings_volume_display_' + v)) + '</button>').join('') + '</div>' +
          (s.volDisplay === 'mg4' ? '<div class="a-row set-level"><span class="lbl" style="flex:none">' + esc(S('settings_volume_display_duration')) + '</span>' + range('volShow', 1, 10, s.volShow, false, '', 0.5) +
            '<span class="a-val" data-out="volShow">' + esc(outText('volShow', s.volShow)) + '</span></div>' : '') + desc('settings_volume_display_desc') + '</div>' +
        '</div>' + cl;
    }
    /**
     * Carte « Écran conducteur » : disponible sur les firmwares équipés.
     * (ClusterModuleSettings.SUPPORTED). Refonte du 2026-10-17 : l'aperçu à gauche — la vraie jauge
     * sur un trajet simulé, qui suit chaque réglage —, les réglages groupés à droite (Modules,
     * Apparence, Unités) et « Avancé » replié.
     */
    setCluster() {
      const u = this.ui;
      // « Réglage de : » — un ou plusieurs profils ; la carte montre le premier choisi, un
      // changement vaut pour tous (ClusterProfiles). Sans profil, les réglages communs.
      const ps = state.profiles;
      u.clSel = (u.clSel || []).filter((id) => ps.some((p) => p.id === id));
      const followed = flFollowed();
      if (!u.clSel.length && ps.length) u.clSel = [followed];
      const cfg = this.clEditCfg();
      const selected = u.clSel.length ? ps.filter((p) => u.clSel.includes(p.id)).map((p) => clCfg(p.id)) : [cfg];
      const mixed = (key) => selected.some((c) => c[key] !== cfg[key]);
      const active = selected.some((c) => c.cluster);
      const ref = Math.round(cfg.clusterRefresh / 100), anim = Math.round(cfg.clusterAnim / 100);
      clPrevCfg = cfg;
      clPrevProfile = ps.find((p) => u.clSel.includes(p.id));
      const mi = clMiles(), power = cfg.clusterPowerMax || 'auto';
      const seg = (a, cur, opts, x) => '<div class="a-grid g' + opts.length + '">' + opts.map(([v, key, raw]) => '<button class="b nc' + (cur !== undefined && String(cur) === String(v) ? ' on' : '') + '" data-a="' + a + '" data-v="' + v + '"' +
        (x ? ' data-x="' + x + '"' : '') + '>' + esc(raw != null ? raw : S(key)) + '</button>').join('') + '</div>';
      const line = (label, inner, hl, key) => '<div class="cls-row"' + (hl ? ' data-hl="' + hl + '"' : '') + '><span class="cls-lbl">' + esc(label) +
        (key && mixed(key) ? '<small class="cls-mixed">' + esc(S('settings_cluster_mixed')) + '</small>' : '') + '</span>' + inner + '</div>';
      const common = (key, value = cfg[key]) => mixed(key) ? undefined : value;
      const timing = (key) => mixed(key) ? S('settings_cluster_mixed_short') : fmtS(cfg[key]) + ' s';
      const mods = [['none', 'settings_cluster_none'], ['consumption', 'settings_cluster_consumption'], ['power', 'settings_cluster_power']];
      const selection = u.clSel.length > 1 ? S('settings_cluster_profiles_many', u.clSel.length) :
        S('settings_cluster_profiles_one', profName(u.clSel[0]));
      const chips = ps.length ? '<div class="cls-profs" data-hl="s-cluster-profiles"><div class="cls-profs-head"><span>' +
        esc(S('settings_cluster_profiles_title')) + '</span><span class="a-desc">' + esc(selection) + '</span>' +
        '<button class="cls-select" data-a="clSelAll">' + esc(S('settings_cluster_profiles_all')) + '</button><button class="cls-select" data-a="clSelCurrent">' +
        esc(S('settings_cluster_profiles_current_only')) + '</button></div><div class="a-grid g5">' +
        ps.map((p) => {
          const chosen = u.clSel.includes(p.id);
          return '<button class="cl-chip' + (chosen ? ' on' : '') + '" data-a="clSel" data-v="' + p.id + '" aria-pressed="' + chosen + '">' +
            '<b>' + esc(p.name) + '</b>' + (p.id === followed ? '<small>' + esc(S('settings_cluster_profile_current')) + '</small>' : '') + '</button>';
        }).join('') + '</div></div>' : '';
      const h = '<div class="a-sec" data-hl="s-cluster"><div class="a-h">' + esc(S('settings_cluster')) + '</div>' + chips +
        '<div class="a-row"><span class="lbl">' + esc(S('settings_cluster_module')) + '</span>' + sw(selected.every((c) => c.cluster), 'cluster') + '</div>' +
        '<div class="a-desc">' + esc(S('settings_cluster_module_desc')) + '</div>' +
        (mixed('cluster') ? '<div class="a-desc cls-mixed">' + esc(S('settings_cluster_mixed')) + '</div>' : '');
      // Refonte 2.7.1 : les modules de chaque onglet (ordre = rotation du raccourci « Module
      // suivant »), la bibliothèque commune à tous les profils, puis les réglages communs.
      if (!active) return h + '</div>';
      const tabRow = (tab, key) => {
        const lists = selected.map((c) => JSON.stringify(clList(c, tab))), ids = clList(cfg, tab), mix = lists.some((x) => x !== lists[0]);
        const chips = ids.map((id, i) => '<span class="clt-chip' + (i === 0 ? ' first' : '') + (id === CL_NATIVE ? ' native' : '') + '"><i>' + (i + 1) + '</i>' +
          (id === CL_NATIVE ? '<em aria-hidden="true">' + (tab === 'media' ? '♫' : '⌖') + '</em>' : '') + '<b>' + esc(id === CL_NATIVE ? clNativeName(tab) : clDef(id).name) + '</b>' +
          (i > 0 ? '<button data-a="clTabMove" data-x="' + tab + '" data-v="' + i + '" data-dir="-1" aria-label="' + esc(S('cluster_tab_move_up')) + '">‹</button>' : '') +
          (i < ids.length - 1 ? '<button data-a="clTabMove" data-x="' + tab + '" data-v="' + i + '" data-dir="1" aria-label="' + esc(S('cluster_tab_move_down')) + '">›</button>' : '') +
          '<button data-a="clTabDel" data-x="' + tab + '" data-v="' + i + '" aria-label="' + esc(S('cluster_tab_remove')) + '">✕</button></span>').join('');
        // Pendant MG4Link (2026-12-20) : la page de l'onglet, ajoutée d'office en dernier, en pointillés grisés, sans
        // commande — seulement si l'utilisateur ne l'a pas déjà placée lui-même.
        const auto = mlInstalled() && state.settings.mg4linkPage !== false && !ids.includes(CL_NATIVE);
        const autoChip = auto ? '<span class="clt-chip native auto" data-hl="cl-mg4link-chip"><i>' + (ids.length + 1) + '</i><em aria-hidden="true">' + (tab === 'media' ? '♫' : '⌖') + '</em><b>' + esc(clNativeName(tab)) + '</b></span>' : '';
        return '<div class="clt-row"><span class="cls-lbl">' + esc(S(key)) + (mix ? '<small class="cls-mixed">' + esc(S('settings_cluster_mixed')) + '</small>' : '') + '</span>' +
          '<div class="clt-main"><div class="clt-chips">' + chips + autoChip + '<button class="b sm clt-add" data-a="clTabAdd" data-v="' + tab + '">' + esc(S('cluster_tab_add')) + '</button></div>' +
          '<div class="a-desc">' + esc(S(ids.length > 1 ? 'cluster_tab_note_many' : ids.length ? 'cluster_tab_note_one' : 'cluster_tab_note_none')) + '</div>' +
          (auto ? '<div class="a-desc">' + esc(S(tab === 'media' ? 'cluster_tab_mg4link_media' : 'cluster_tab_mg4link_nav')) + '</div>' : '') + '</div></div>';
      };
      const usedIn = (id) => {
        const out = [];
        ps.forEach((p) => { const c = clCfg(p.id); [['nav', 'settings_cluster_row_nav'], ['media', 'settings_cluster_row_media']].forEach(([t, key]) => { if (clList(c, t).includes(id)) out.push(p.name + ' · ' + S(key)); }); });
        return out;
      };
      const lib = '<div class="a-sub">' + esc(S('cluster_library_title')) + '</div><div class="cll-lib" data-hl="s-cluster-library">' + state.clLib.map((d) => {
        const slots = clSlots(d.layout || clDefaultLayout(d)).filter(Boolean).length, where = usedIn(d.id);
        const meta = [clTypeName(d.type), d.type === 'graph' ? clgName(d.gInfo) + ' · ' + (d.gKm || 50) + ' km' : d.type === 'tyres' || d.type === 'infos' ? '' :
          S(d.style === 'discreet' ? 'settings_cluster_style_discreet' : 'settings_cluster_style_dynamic'), slots ? S('cluster_library_slots', slots) : ''].filter(Boolean).join(' · ');
        return '<button class="cll-card" data-a="clModOpen" data-v="' + d.id + '"><b>' + esc(d.name) + '</b><small>' + esc(meta) + '</small><span>' +
          (where.length ? where.map(esc).join('<br>') : esc(S('cluster_library_unused'))) + '</span></button>';
      }).join('') + '<button class="cll-card new" data-a="clModNew">' + esc(S('cluster_library_new')) + '</button></div>';
      const commonBox = '<button class="cls-adv" data-a="clAdv" data-hl="s-cluster-refresh" aria-expanded="' + !!u.clAdv + '"><span>' +
        esc(S('cluster_common_summary', fmtS(cfg.clusterRefresh) + ' s', fmtS(cfg.clusterAnim) + ' s')) + '</span><i aria-hidden="true">' + (u.clAdv ? '▴' : '▾') + '</i></button>' +
        (u.clAdv ? '<div class="cls-advbox">' +
          // Puissance maxi (issue #165) : Auto apprend les pointes ; sinon une fin d'échelle fixe.
          line(S('settings_cluster_row_power'), seg('clusterPowerMax', power, [['auto', 'settings_cluster_power_auto'], ['125', null, '125'], ['150', null, '150'], ['180', null, '180'], ['320', null, '320']]), 's-cluster-power') +
          '<div class="a-desc">' + esc(S('settings_cluster_power_desc', state.clLearned)) + '</div>' +
          '<div class="a-sub">' + esc(S('settings_cluster_refresh')) + '</div>' +
          '<div class="a-row set-level">' + range('clusterRefresh', 1, 10, ref) + '<span class="a-val" data-out="clusterRefresh">' + esc(fmtS(cfg.clusterRefresh) + ' s') + '</span></div>' +
          '<div class="a-desc">' + esc(S('settings_cluster_refresh_desc')) + '</div>' +
          '<div class="a-sub">' + esc(S('settings_cluster_animation')) + '</div>' +
          '<div class="a-row set-level">' + range('clusterAnim', 2, 20, anim) + '<span class="a-val" data-out="clusterAnim">' + esc(fmtS(cfg.clusterAnim) + ' s') + '</span></div>' +
          '<div class="a-desc">' + esc(S('settings_cluster_animation_desc')) + '</div>' +
          '<div class="a-row" data-hl="s-cluster-presshint"><span class="lbl">' + esc(S('settings_cluster_press_hint')) + '<small>' + esc(S('settings_cluster_press_hint_desc')) + '</small></span>' + sw(!!state.settings.clusterPressHint, 'clPressHint') + '</div>' +
          this.ccBox() +
          // Page de l'onglet pendant MG4Link (2026-12-20) : activé par défaut, montré seulement si MG4Link est installé.
          (mlInstalled() ? '<div class="a-row" data-hl="s-cluster-mg4link"><span class="lbl">' + esc(S('cluster_mg4link_page')) + '<small>' + esc(S('cluster_mg4link_page_desc')) + '</small></span>' + sw(state.settings.mg4linkPage !== false, 'mlPage') + '</div>' : '') +
          '</div>' : '');
      return h + '<div class="cls-set cls-lib"><div class="a-sub">' + esc(S('cluster_tabs_title')) + '</div><div class="cls-group" data-hl="s-cluster-tabs">' +
        tabRow('nav', 'settings_cluster_row_nav') + tabRow('media', 'settings_cluster_row_media') + '</div>' + lib + commonBox + '</div></div>';
    }
    /**
     * Couleurs de la consommation en direct (2026-12-20) : interrupteur, Automatique / Manuel, la barre à deux
     * poignées (déplaçables en Manuel), les trois couleurs (le sélecteur du navigateur) et la note.
     */
    ccBox() {
      const c = ccCfg(), auto = c.auto && ccAuto(), sl = ccSeuils(), u = (clMiles() ? 'kWh/100 mi' : 'kWh/100 km'), pc = (wh) => (wh / 400 * 100).toFixed(2) + '%';
      let h = '<div class="cc-box" data-hl="s-conso-colors"><div class="a-row"><span class="lbl">' + esc(S('cluster_conso_colors')) + '<small>' + esc(S('cluster_conso_colors_desc')) + '</small></span>' + sw(c.on, 'ccOn') + '</div>';
      if (!c.on) return h + '</div>';
      const manual = !c.auto;
      h += '<div class="a-row cc-mode"><span class="lbl">' + esc(S('cluster_conso_tiers')) + '</span><div class="ov-seg mw-seg">' +
        [['auto', 'cluster_conso_auto'], ['manual', 'cluster_conso_manual']].map(([v, k]) => '<button' + ((v === 'auto') === !!c.auto ? ' class="on"' : '') + ' data-a="ccMode" data-v="' + v + '">' + esc(S(k)) + '</button>').join('') + '</div></div>' +
        '<div class="cc-bar' + (manual ? ' edit' : '') + '" style="--l:' + pc(sl.low) + ';--h:' + pc(sl.high) + ';--c0:' + c.colors[0] + ';--c1:' + c.colors[1] + ';--c2:' + c.colors[2] + '">' +
        '<div class="cc-track"></div><b class="cc-v" data-cc="l">' + esc(ccTxt(sl.low)) + '</b><b class="cc-v" data-cc="h">' + esc(ccTxt(sl.high)) + '</b>' +
        (manual ? '<input type="range" class="cc-h" min="0" max="400" step="5" value="' + sl.low + '" data-c="ccLow" aria-label="' + esc(S('cluster_conso_mid')) + '">' +
          '<input type="range" class="cc-h" min="0" max="400" step="5" value="' + sl.high + '" data-c="ccHigh" aria-label="' + esc(S('cluster_conso_high')) + '">'
          : '<i class="cc-k" data-cc="kl"></i><i class="cc-k" data-cc="kh"></i>') +
        '<span class="cc-min">0</span><span class="cc-max">' + esc((clMiles() ? '64' : '40') + ' ' + u) + '</span></div>' +
        '<div class="cc-sw">' + ['cluster_conso_low', 'cluster_conso_mid', 'cluster_conso_high'].map((k, i) =>
          '<label class="cc-c"><span class="cc-dot" style="background:' + c.colors[i] + '"><input type="color" data-c="ccColor" data-x="' + i + '" value="' + c.colors[i] + '" aria-label="' + esc(S(k)) + '"></span>' + esc(S(k)) + '</label>').join('') + '</div>' +
        '<div class="a-desc">' + esc(manual ? S('cluster_conso_note_manual') : auto ? S('cluster_conso_note_auto', ccTxt(sl.low), ccTxt(sl.high), u) : S('cluster_conso_note_wait')) + '</div>';
      return h + '</div>';
    }
    /** Clic central du joystick (#295) : appui court et long, et les blocs que vise la remise à zéro. */
    clPressPanel(c) {
      const d = { ...c, layout: c.L }, el = clPressEligible(d), slots = clSlots(c.L);
      const row = (long) => {
        const p = clPressOf(d, long), kinds = ['none'].concat(c.type === 'graph' ? ['view'] : [], ['reset']);
        const seg = '<div class="ov-seg mw-seg">' + kinds.map((k) => '<button' + (p.kind === k ? ' class="on"' : '') + ' data-a="clPressKind" data-x="' + (long ? 'l' : 's') + '" data-v="' + k + '">' + esc(S('cluster_press_' + k)) + '</button>').join('') + '</div>';
        let extra = '';
        if (p.kind === 'reset') {
          const chosen = clPressTargets(d, p), all = (c.type === 'infos' ? [] : ['g']).concat(slots.map((b, i) => (b ? String(i) : null)).filter(Boolean));
          extra = '<div class="cl-chips clp-targets">' + all.map((t) => {
            const ok = el.includes(t), on = chosen.includes(t), nm = t === 'g' ? clTypeName(c.type) : (+t + 1) + ' · ' + clInfoName(slots[+t].info);
            return '<button class="cl-chip' + (on ? ' on' : '') + (ok ? '' : ' dis') + '" data-a="clPressTarget" data-x="' + (long ? 'l' : 's') + '" data-v="' + t + '"' + (ok ? '' : ' disabled') + '>' + (on ? '✓ ' : '') + esc(nm) + '</button>';
          }).join('') + '</div>' + (chosen.length ? '' : '<div class="mw-hint">' + esc(S('cluster_press_targets_none')) + '</div>') + '<div class="mw-hint">' + esc(S('cluster_press_reset_note')) + '</div>';
        } else if (p.kind === 'view') extra = '<div class="mw-hint">' + esc(S('cluster_press_view_graph')) + '</div>';
        return '<div class="mw-cap">' + esc(S(long ? 'cluster_press_long' : 'cluster_press_short')) + '</div>' + seg + extra;
      };
      return '<div class="clp" data-hl="cl-press"><div class="mw-t">' + esc(S('cluster_press_section')) + '</div><div class="mw-hint">' + esc(S('cluster_press_note')) + '</div>' + row(false) + row(true) + '</div>';
    }
    /** Réglages montrés par la carte : ceux du premier profil choisi. */
    clEditCfg() { const p = state.profiles.find((p) => (this.ui.clSel || []).includes(p.id)); return p ? clCfg(p.id) : state.settings; }
    /** Liste d'un onglet, écrite pour chaque profil choisi (ClusterModuleSettings.withIds). */
    clEditList(tab, fn) {
      const list = fn(clList(this.clEditCfg(), tab)), field = clField(tab);
      const sel = this.ui.clSel && this.ui.clSel.length ? this.ui.clSel : [flFollowed()].filter(Boolean);
      sel.forEach((id) => { clCfg(id)[field] = list.slice(); state.clRot[id + tab] = 0; });
      if (!sel.length || sel.includes(flFollowed())) state.settings[field] = list.slice();
      clMirror(); commit();
    }
    /** Puissance maxi, actualisation, animation : communes à tous les profils depuis la 2.7.1. */
    clCommon(key, v) { state.settings[key] = v; Object.values(state.clCfg).forEach((c) => { c[key] = v; }); commit(); }
    /** Un changement vaut pour chaque profil choisi ; à l'écran tout de suite si le profil actif en est. */
    clEditSet(key, v) {
      const sel = this.ui.clSel && this.ui.clSel.length ? this.ui.clSel : null;
      if (!sel) { state.settings[key] = v; return commit(); }
      sel.forEach((id) => { clCfg(id)[key] = v; });
      if (sel.includes(flFollowed())) state.settings[key] = v;
      commit();
    }
    /** API Profils (#288) : les applications qui ont demandé l'accès, et « Retirer » qui oublie la réponse. */
    profileApiRow() {
      const a = state.profileApi;
      return '<div class="set-row papi" data-hl="s-profileapi"><div class="a-row"><span class="lbl">' + esc(S('profile_api_title')) + '</span></div><div class="a-desc">' + esc(S('profile_api_desc')) + '</div>' +
        (a ? '<div class="papi-app"><div><b>' + esc(a.name) + '</b><small class="' + (a.ok ? 'ok' : '') + '">' + esc(S(a.ok ? 'profile_api_allowed' : 'profile_api_denied') + ' · ' + a.pkg) + '</small></div>' +
          '<button class="b" data-a="papiRemove">' + esc(S('profile_api_remove')) + '</button></div>' : '<div class="a-desc">' + esc(S('profile_api_empty')) + '</div>') +
        (a ? '' : '<div class="cam-demo"><span>' + esc(L('Démo :', 'Demo:')) + '</span><button class="b sm" data-a="papiAsk">' + esc(L('Un launcher demande l\'accès', 'A launcher asks for access')) + '</button></div>') + '</div>';
    }
    setAdv() {
      const s = state.settings, k = caps();
      const row = (hl, label, desc, control, fullDesc = false) =>
        '<div class="set-row" data-hl="' + hl + '"><div class="a-row"><span class="lbl">' + esc(label) +
        (desc && !fullDesc ? '<small>' + esc(desc) + '</small>' : '') + '</span>' + control + '</div>' +
        (desc && fullDesc ? '<div class="a-desc">' + esc(desc) + '</div>' : '') + '</div>';
      let h = '<div class="a-sec set-advanced"><div class="a-h">' + esc(S('settings_auto_apply')) + '</div>' +
        row('s-garage s-autoapply', S('settings_garage_mode'), S('settings_garage_mode_desc'), sw(s.garage, 'garage'), true) +
        row('s-rescue s-garage', S('settings_rescue_shortcut'), S('settings_rescue_shortcut_desc'), sw(s.rescue, 'rescue'), true) +
        (!k.known ? '' : '<div class="set-row" data-hl="s-profmoment"><div class="a-row"><span class="lbl">' + esc(S('settings_profile_moment')) + '</span></div>' +
          '<div class="a-grid g3">' + ['both', 'start', 'ready'].map((v) => '<button class="b' + (s.profMoment === v ? ' on' : '') + '" data-a="profMoment" data-v="' + v + '">' + esc(S('settings_profile_moment_' + v)) + '</button>').join('') + '</div>' +
          '<div class="a-desc">' + esc(S('settings_profile_moment_' + s.profMoment + '_desc')) + '</div></div>') +
        (profMoment() === 'start'
          ? '<div class="set-dim">' + row('s-readydefault', S('settings_ready_default'), S('settings_ready_default_off'), sw(s.readyDefault, 'readyDefault', true), true) + '</div>'
          : row('s-readydefault', S('settings_ready_default'), S('settings_ready_default_desc'), sw(s.readyDefault, 'readyDefault'), true)) +
        row('s-api', S('settings_external_api'), S('settings_external_api_warn'), sw(s.api, 'api'), true) + this.profileApiRow() +
        row('s-update', S('settings_auto_update_desc'), '', sw(s.autoUpdate, 'autoUpdate')) +
        row('s-updoverlay', S('settings_update_overlay'), S('settings_update_overlay_desc'), sw(s.updOverlay && s.autoUpdate, 'updOverlay', !s.autoUpdate), true) +
        row('s-beta', S('settings_beta_channel'), S('settings_beta_channel_desc'), sw(s.beta, 'beta'), true);
      if (k.power) h += row('s-power', S('settings_vehicle_power_desc'), '',
        '<button class="b primary up" data-a="powerOff">' + esc(S('settings_vehicle_power_btn')) + '</button>');
      h += row('s-gate', S('settings_speed_gate_desc'), '', sw(s.gate, 'gate')) +
        '<label class="a-row set-speed"><span class="lbl' + (s.gate ? '' : ' dim') + '">' + esc(S('settings_speed_gate_max_label')) +
        '</span><input class="a-input num" type="number" min="0" max="250" data-c="gateMax" data-fid="gateMax" value="' + s.gateMax + '"' +
        (s.gate ? '' : ' disabled') + ' placeholder="' + esc(S('settings_speed_gate_max_hint')) + '"></label></div>';
      let top = '';
      // Ce que règle AUTO (issue #160) : la recirculation au choix (ventilation et sens de l'air toujours : lignes retirées, #314).
      if (k.clim) {
        top += '<div class="a-sec" data-hl="s-autoscope"><div class="a-h">' + esc(S('settings_auto_scope_title')) + '</div><div class="a-desc">' + esc(S('settings_auto_scope_desc')) + '</div>' +
          row('s-autoscope', S('settings_auto_scope_loop'), S(s.scopeLoop ? 'settings_auto_scope_loop_car' : 'settings_auto_scope_loop_kept'), sw(s.scopeLoop, 'scopeLoop')) +
          '<div class="a-desc">' + esc(S('settings_auto_scope_note')) + '</div></div>';
      }
      // Garder l'A/C coupé (#208) : désactivé par défaut.
      if (k.clim) top += '<div class="a-sec" data-hl="s-keepac"><div class="a-h">' + esc(S('settings_keep_ac_title')) + '</div>' +
        row('s-keepac', S('settings_keep_ac'), S('settings_keep_ac_desc'), sw(s.keepAcOff, 'keepAc')) +
        (k.replaceHvac ? row('s-hide-hvac-startup', S('settings_hide_hvac_startup'), S('settings_hide_hvac_startup_desc'), sw(s.hideHvacStartup, 'hideHvacStartup')) +
          (s.hideHvacStartup ? row('s-replace-hvac', S('settings_replace_hvac_panel'), S('settings_replace_hvac_panel_desc'), sw(s.replaceHvac, 'replaceHvac')) : '') : '') + '</div>';
      // Décalage de la consigne (2026-12-18) : −10 à +10 °C, 0 = désactivé ; la température voulue reste affichée partout.
      top += '<div class="a-sec" data-hl="s-setpoffset"><div class="a-h">' + esc(S('settings_setpoint_offset')) + '</div><div class="a-row set-clock"><span class="lbl">' + esc(S('settings_setpoint_offset_desc')) + '</span>' +
        '<button class="mw-step big" data-a="setpOffset" data-v="-1" data-rep aria-label="' + esc(S('settings_setpoint_offset_minus')) + '">' + MW.minus + '</button><b' + (s.setpOffset ? '' : ' class="off"') + '>' +
        esc(s.setpOffset ? S('settings_setpoint_offset_value', (s.setpOffset > 0 ? '+' : '\u2212') + Math.abs(s.setpOffset)) : S('settings_setpoint_offset_off')) + '</b>' +
        '<button class="mw-step big" data-a="setpOffset" data-v="1" data-rep aria-label="' + esc(S('settings_setpoint_offset_plus')) + '">' + MW.plus + '</button></div></div>';
      // Relancer la détection du téléphone branché (#251) : démarrage et réveil, désactivé par défaut.
      top += '<div class="a-sec" data-hl="s-projkick"><div class="a-h">' + esc(S('settings_projection_title')) + '</div>' + row('s-projkick', S('settings_projection_kick'), S('settings_projection_kick_desc'), sw(s.projKick, 'projKick')) + '</div>';
      // Applications en plein écran (#248) : juste sous la carte Android Auto · CarPlay.
      top += this.setImmersive();
      return top + h;
    }
    /**
     * Applications en plein écran (#248, ImmersiveApps) : interrupteur, rappel du glissement quand il est
     * actif (bord du côté du volant), résumé « Nom (Mode) » et bouton « Choisir (n) ».
     */
    setImmersive() {
      const s = state.settings, apps = s.immersiveApps;
      const noms = Object.entries(apps).map(([nom, mode]) => nom + ' (' + S(IMMERSIVE_MODES[mode]) + ')').join(', ') || S('immersive_apps_none');
      return '<div class="a-sec" data-hl="s-immersive"><div class="a-h">' + esc(S('immersive_title')) + '</div>' +
        '<div class="a-row"><span class="lbl">' + esc(S('immersive_switch')) + '<small>' + esc(S('immersive_switch_desc')) + '</small></span>' + sw(s.immersive, 'immersive') + '</div>' +
        (car().mg4Dash === 'outdated' ? '<div class="a-desc a-imm-warning">' + esc(S('immersive_mg4dash_outdated')) + '</div>' : '') +
        '<div class="a-row a-imm-selection"><span class="lbl">' + esc(S('immersive_apps')) + '<small>' + esc(noms) + '</small></span>' +
        '<button class="b" data-a="immChoose">' + esc(S('immersive_choose', Object.keys(apps).length)) + '</button></div></div>';
    }
    setInfo() {
      const u = this.ui;
      const upd = u.updFb === 'ok' ? '<button class="b green" data-a="checkUpd">' + esc(S('update_up_to_date')) + '</button>' : '<button class="b" data-a="checkUpd" data-hl="s-checkupd">' + esc(S('btn_check_update')) + '</button>';
      const apk = u.apkFb ? '<button class="b green" data-a="cleanApk">' + esc(u.apkFb) + '</button>' : '<button class="b" data-a="cleanApk">' + esc(S('btn_clean_apk')) + '</button>';
      const unknownMode = state.fw === 'UNKNOWN';
      const chips = FIRMWARES.filter((f) => f !== 'UNKNOWN' && (f !== 'SWI173' || !unknownMode)).map((g) =>
        '<button class="fw-chip' + ((state.forced || state.fw) === g ? ' on' : '') + (unknownMode ? ' tap' : '') + '" ' + (unknownMode ? 'data-a="force" data-v="' + g + '"' : 'tabindex="-1"') + '>' + g + '</button>').join('');
      const du = [['data_usage_today', '38 Mo'], ['data_usage_week', '212 Mo'], ['data_usage_month', '0,9 Go'], ['data_usage_30d', '1,2 Go']]
        .map(([key, v]) => '<div class="du-row"><span>' + esc(S(key)) + '</span><b>' + (appLang() === 'fr' ? v : v.replace(',', '.').replace('Mo', 'MB').replace('Go', 'GB')) + '</b></div>').join('');
      return '<div class="a-sec set-info" data-hl="s-maint"><div class="a-h">' + esc(S('settings_maintenance')) + '</div><div class="a-grid g2 up2">' + upd + apk + '</div>' +
        '<button class="b full up" data-a="about" data-hl="s-about">' + esc(S('btn_infos')) + '</button>' +
        '<button class="b full up" data-a="androidSet" data-hl="s-androidset">' + esc(S('btn_android_settings')) + '</button>' +
        (state.diagUnlocked ? '<button class="b full warn on" data-a="diag" data-hl="s-diag">' + esc(S('btn_diagnostic')) + '</button>' : '') +
        '<div class="fw-box" data-hl="s-fw"><span>' + esc(S('settings_firmware_version')) + '</span><div class="fw-chips">' + chips + '</div></div>' +
        (unknownMode ? '<div class="a-desc">' + esc(L('Firmware non reconnu : touchez une pastille pour forcer un mode de compatibilité.', 'Unrecognised firmware: tap a chip to force a compatibility mode.')) + '</div>' : '') + '</div>' +
        // Sauvegarde des réglages (#269) : export dans un fichier, import qui remplace tout puis redémarre.
        '<div class="a-sec set-backup" data-hl="s-backup"><div class="a-h">' + esc(S('backup_title')) + '</div><div class="a-desc">' + esc(S('backup_desc')) + '</div>' +
          '<div class="a-grid g2 up2"><button class="b" data-a="bkExport">' + esc(S('backup_export')) + '</button><button class="b" data-a="bkImport">' + esc(S('backup_import')) + '</button></div>' +
          (state.backupAt ? '<div class="a-desc">' + esc(S('backup_last_export', state.backupAt)) + '</div>' : '') + '</div>' +
        '<div class="a-sec set-data" data-hl="s-data"><div class="a-h">' + esc(S('data_usage_title')) + '</div><div class="du">' + du + '</div></div>';
    }

    // ── Raccourcis ─────────────────────────────────────────────────────────
    actionLabel(action, extra) {
      if (action === 'OPEN_CUSTOM_APP' && extra && extra.app) return S('shortcuts_open_custom_prefix') + ' ' + extra.app;
      if (action === 'APPLY_PROFILE' && extra && extra.profileId) {
        const p = state.profiles.find((x) => x.id === extra.profileId);
        return S('shortcuts_profile_prefix') + ' ' + (p ? p.name : '?');
      }
      if (action === 'CUSTOM' && extra && extra.customId) return S('shortcuts_custom_prefix') + ' ' + customName(extra.customId);
      if (action === 'RUN_RULE' && extra && extra.ruleId) return S('rule_run_fmt', ruleName(extra.ruleId));
      return S(ACTION_KEY[action] || 'shortcuts_action_none');
    }
    actionSelect(cur, dataC, attrs, extra) {
      // Boutons physiques (2026-11-26) : fenêtre compacte avec pictogrammes et recherche, plus de liste déroulante.
      if (dataC === 'wkSel' || dataC === 'scSlot') {
        return '<button type="button" class="b act-pick" style="flex:1" data-a="actPick" data-c2="' + dataC + '" ' + (attrs || '') + ' data-cur="' + esc(cur || 'NONE') + '">' +
          scIcoSvg(cur || 'NONE') + '<span>' + esc(cur && cur !== 'NONE' ? this.actionLabel(cur, extra) : S('pick_action_none')) + '</span><i aria-hidden="true">▾</i></button>';
      }
      const list = wheelActions();
      if (cur && !list.includes(cur)) list.push(cur);
      return '<select class="a-select" style="flex:1" data-c="' + dataC + '" ' + (attrs || '') + '>' + list.map((a) =>
        '<option value="' + a + '"' + (a === cur ? ' selected' : '') + '>' + esc(a === cur ? this.actionLabel(a, extra) : S(ACTION_KEY[a])) + '</option>').join('') + '</select>';
    }
    /** Raccourci One Pedal, second appui (issue #226) : « Comme avant » (défaut) ou un niveau fixe. */
    scOnePedal() {
      const sc = state.sc, cur = ['LOW', 'MEDIUM', 'HIGH', 'ADAPTIVE'].includes(sc.fallback) ? sc.fallback : 'PREV';
      const f = (l, key) => '<button class="b' + (cur === l ? ' on' : '') + '" data-a="scFallback" data-v="' + l + '">' + esc(S(key)) + '</button>';
      const desc = cur === 'PREV' ? S('shortcuts_onepedal_desc_prev') : S('shortcuts_onepedal_desc_fixed', regenName(cur));
      return '<div class="a-sec" data-hl="sc-onepedal"><div class="a-h">' + esc(S('shortcuts_cfg_one_pedal')) + '</div>' +
        '<div class="a-grid sc-cycle-options sc-onepedal-options">' + f('PREV', 'shortcuts_onepedal_prev') + f('LOW', 'regen_low') + f('MEDIUM', 'regen_medium') + f('HIGH', 'regen_high') + f('ADAPTIVE', 'regen_adaptive') + '</div>' +
        '<div class="a-desc sc-cycle-desc">' + esc(desc) + '</div></div>';
    }
    scAdasCfg() {
      const sc = state.sc;
      const m = (act, cur) => [0, 1, 2, 3, 4].map((i) => '<button class="b sm' + (cur === i ? ' on' : '') + '" data-a="' + act + '" data-v="' + i + '">' + esc(adasLabel(i)) + '</button>').join('');
      return '<div class="a-sec" data-hl="sc-adas"><div class="a-h">' + esc(S('shortcuts_cfg_adas')) + '</div>' +
        '<div class="a-row sc-adas-row"><span class="a-sub">' + esc(S('shortcuts_cfg_mode1')) + '</span><div class="a-grid g5">' + m('scAdasA', sc.adasA) + '</div></div>' +
        '<div class="a-row sc-adas-row"><span class="a-sub">' + esc(S('shortcuts_cfg_mode2')) + '</span><div class="a-grid g5">' + m('scAdasB', sc.adasB) + '</div></div></div>';
    }
    scCycleFooter(labels, minKey, clear, save) {
      const ok = labels.length >= 2;
      return '<div class="sc-cycle-summary' + (ok ? '' : ' warn') + '">' +
        esc(ok ? S('shortcuts_cfg_regen_summary', labels.join(' → ')) : S(minKey)) + '</div>' +
        '<div class="a-grid g2 sc-cycle-footer"><button class="b" data-a="' + clear + '">' + esc(S('shortcuts_cfg_regen_clear')) +
        '</button><button class="b green' + (ok ? '' : ' dis') + '" data-a="' + save + '"' + (ok ? '' : ' disabled') + '>' +
        esc(S('shortcuts_cfg_regen_save')) + '</button></div>';
    }
    scCycleOption(action, value, label, index) {
      return '<button class="b sc-order-option' + (index >= 0 ? ' on' : '') +
        '" data-a="' + action + '" data-v="' + esc(value) + '" aria-pressed="' + (index >= 0) + '">' +
        '<span>' + esc(label) + '</span><span>' + (index >= 0 ? index + 1 : '&nbsp;') + '</span></button>';
    }
    /** Cycle de régénération : l'ordre des appuis est l'ordre du cycle, rien n'est gardé avant « Sauvegarder ». */
    scRegen() {
      const u = this.ui;
      if (!u.regenDraft) u.regenDraft = regenOrder().slice();
      const d = u.regenDraft;
      const keys = { LOW: 'regen_low', MEDIUM: 'regen_medium', HIGH: 'regen_high', ADAPTIVE: 'regen_adaptive_short', ONE_PEDAL: 'regen_one_pedal_short' };
      const btn = (l) => this.scCycleOption('rcToggle', l, S(keys[l]), d.indexOf(l));
      return '<div class="a-sec" data-hl="sc-regen"><div class="a-h">' + esc(S('shortcuts_cfg_regen_cycle')) + '</div>' +
        '<div class="a-desc">' + esc(S('shortcuts_cfg_regen_hint')) + '</div>' +
        '<div class="a-grid g5 sc-cycle-options">' + REGEN_SELECTABLE.map(btn).join('') + '</div>' +
        this.scCycleFooter(d.map((l) => S(keys[l])), 'shortcuts_cfg_regen_min', 'rcClear', 'rcSave') + '</div>';
    }
    /** Cycle de profils : même écran que le cycle de régénération, avec les profils pour boutons. */
    scProfiles() {
      const u = this.ui, ps = state.profiles.slice(0, MAX_PROFILES);
      if (!u.profileDraft) u.profileDraft = profileOrder().slice();
      // Un profil supprimé entre-temps sort aussi de la composition en cours.
      const d = u.profileDraft = u.profileDraft.filter((id) => ps.some((p) => p.id === id));
      const name = (id) => (ps.find((p) => p.id === id) || {}).name || '?';
      // Nom raccourci sur le bouton (ProfileCycle.label) ; le résumé garde les noms entiers.
      const short = (n) => (n.length > 16 ? n.slice(0, 15).trimEnd() + '…' : n);
      const btn = (p) => this.scCycleOption('pcToggle', p.id, short(p.name), d.indexOf(p.id));
      const head = '<div class="a-h">' + esc(S('shortcuts_action_profile_cycle')) + '</div><div class="a-desc">' + esc(S('shortcuts_cfg_profile_hint')) + '</div>';
      if (!ps.length) return '<div class="a-sec" data-hl="sc-profiles">' + head + '<div class="sc-cycle-summary">' + esc(S('shortcuts_no_profiles')) + '</div></div>';
      const row = (items) => '<div class="sc-cycle-options sc-profile-row">' + items.map(btn).join('') + '</div>';
      return '<div class="a-sec" data-hl="sc-profiles">' + head +
        row(ps.slice(0, 5)) + (ps.length > 5 ? row(ps.slice(5)) : '') +
        this.scCycleFooter(d.map(name), 'shortcuts_cfg_profile_min', 'pcClear', 'pcSave') + '</div>';
    }
    /** Cycle de sources : tuiles (pictogramme, nom, rang en pastille) — maquette B de l'app. */
    scSources() {
      const u = this.ui, offered = audioOffered();
      if (!u.audioDraft) u.audioDraft = audioOrder().slice();
      const d = u.audioDraft = u.audioDraft.filter((x) => offered.includes(x));
      const tile = (x) => { const i = d.indexOf(x); return '<button class="b src' + (i >= 0 ? ' on' : '') + '" data-a="acToggle" data-v="' + x + '">' +
        (i >= 0 ? '<span class="src-n">' + (i + 1) + '</span>' : '') + SRC_ICON[x] + '<span>' + esc(S(AUDIO_LABEL[x])) + '</span></button>'; };
      return '<div class="a-sec" data-hl="sc-sources"><div class="a-h">' + esc(S('shortcuts_action_audio_cycle')) + '</div>' +
        '<div class="a-desc">' + esc(S('shortcuts_cfg_audio_hint')) + '</div>' +
        '<div class="a-grid g' + offered.length + ' sc-cycle-options">' + offered.map(tile).join('') + '</div>' +
        this.scCycleFooter(d.map((x) => S(AUDIO_LABEL[x])), 'shortcuts_cfg_audio_min', 'acClear', 'acSave') + '</div>';
    }
    /** Page « Garde-voiture » : apparaît quand l'action est attribuée (PreClimateSettings). */
    scPreclim() {
      const p = state.preclim, k = caps();
      return '<div class="a-sec" data-hl="sc-preclim"><div class="a-h">' + esc(S('shortcuts_cat_preclim')) + '</div><div class="a-desc">' + esc(S('preclim_cfg_hint')) + '</div>' +
        (k.cluster ? '<div class="a-row"><span class="lbl">' + esc(S('preclim_cfg_cluster')) + '<small>' + esc(S('preclim_cfg_cluster_desc')) + '</small></span>' + sw(p.cluster, 'pcCluster') + '</div>' : '') +
        '<div class="a-row"><span class="lbl">' + esc(S('preclim_cfg_unlock')) + '<small>' + esc(S('preclim_cfg_unlock_desc')) + '</small></span>' + sw(p.unlock, 'pcUnlockSw') + '</div>' +
        '<div class="a-desc" style="margin-top:8px;color:var(--dash-warn)">⚠ ' + esc(S('preclim_cfg_warning')) + '</div></div>' + this.camCard() + this.imgCard();
    }
    /** Carte « Images des écrans » (KeeperImagesCard) : une image par mode, d'origine ou importée. */
    imgCard() {
      const b = (t, a, v) => '<button class="b" data-a="' + a + '" data-v="' + v + '">' + esc(t) + '</button>';
      return '<div class="a-sec" data-hl="sc-preclim-img"><div class="a-h">' + esc(S('keeper_img_title')) + '</div><div class="a-desc">' + esc(S('keeper_img_desc')) + '</div><div class="ki-grid">' +
        PC_MODES.map((m) => {
          const i = state.preclim.img[m];
          return '<div class="ki"><div class="ki-th">' + (i ? '<div class="pcs-photo own" style="' + pcFrameStyle(i, 400, 200) + '"></div>' : '<div class="ki-o ' + m + '"></div>') + '</div><b>' + esc(S(PC_NAME[m])) + '</b>' +
            '<span>' + esc(i ? pcFileName(i.f) : S('keeper_img_default')) + '</span>' + b(S(i ? 'keeper_img_change' : 'keeper_img_import'), 'kiImport', m) +
            (i ? b(S('keeper_img_frame'), 'kiFrame', m) + b(S('keeper_img_reset'), 'kiReset', m) : '') + '</div>';
        }).join('') + '</div></div>';
    }
    /** Application caméra qui filme : la choisie quand deux se pilotent, sinon MG4-360-Camera-App (2026-11-28). */
    camNames() { return ['MG4 360 Camera', L('Autre application caméra', 'Other camera app')]; }
    camName() { const p = state.preclim; return this.camNames()[p.cam === 'ok' && p.cam2 ? p.camSel : 0]; }
    /** Carte « Caméra de surveillance » (2026-11-08) : application détectée, enregistrement auto, emplacement, test de la clé. */
    /** Résultat du test de la clé : la durée estimée seulement pour MG4-360-Camera-App, dont le débit est connu. */
    camUsb() {
      const p = state.preclim, fr = appLang() === 'fr', free = fr ? '41,2 Go' : '41.2 GB', all = fr ? '64 Go' : '64 GB';
      return p.cam2 && p.camSel ? S('preclim_cam_usb_ok_nodur', free, all) : S('preclim_cam_usb_ok', free, all, '9 h 09');
    }
    camCard() {
      const p = state.preclim, ok = p.cam === 'ok', two = ok && p.cam2;
      const st = two ? ['ok', P('preclim_cam_several', 2), S('preclim_cam_several_desc')] : { ok: ['ok', S('preclim_cam_found', 'MG4 360 Camera'), S('preclim_cam_found_desc', 'com.drivehub.kamera')],
        old: ['warn', S('preclim_cam_old', 'MG4 360 Camera'), S('preclim_cam_old_desc')],
        incompat: ['warn', S('preclim_cam_incompat', 'MG4 Dashcam'), S('preclim_cam_incompat_desc')],
        none: ['lo', S('preclim_cam_none'), S('preclim_cam_none_desc')] }[p.cam];
      const demo = '<div class="cam-demo"><span>' + esc(L('Démo — application installée :', 'Demo — installed app:')) + '</span>' +
        [['ok', L('Pilotable', 'Controllable')], ['two', L('Deux pilotables', 'Two controllable')], ['old', L('Trop ancienne', 'Too old')], ['incompat', L('Non compatible', 'Incompatible')], ['none', L('Aucune', 'None')]].map(([v, t]) =>
          '<button class="b sm' + ((two ? 'two' : p.cam) === v ? ' on' : '') + '" data-a="pcCam" data-v="' + v + '">' + esc(t) + '</button>').join('') + '</div>';
      const usb = p.usb === 'testing' ? S('preclim_cam_usb_testing') : p.usb === 'ok' ? this.camUsb() : S('preclim_cam_usb_untested');
      return '<div class="a-sec" data-hl="sc-preclim-cam"><div class="a-h">' + esc(S('preclim_cam_title')) + '</div>' +
        '<div class="cam-st ' + st[0] + '">' + MW.cam + '<div><b>' + esc(st[1]) + '</b><span>' + esc(st[2]) + '</span></div></div>' +
        // Deux applications pilotables : un bouton chacune, celle choisie filme (2026-11-28).
        (two ? '<div class="cam-pick" data-hl="sc-cam-choice">' + this.camNames().map((n, i) => '<button class="b' + (p.camSel === i ? ' on' : '') + '" data-a="pcCamSel" data-v="' + i + '" aria-pressed="' + (p.camSel === i) + '">' + esc(n) + '</button>').join('') + '</div>' : '') +
        // Sans application dashcam : surveillance permise après un avertissement « aucune vidéo » (2026-11-13).
        (p.cam === 'none' ? '<div class="a-row" data-hl="sc-preclim-nocam"><span class="lbl">' + esc(S('preclim_cam_nocam')) + '<small>' + esc(S('preclim_cam_nocam_desc')) + '</small></span>' + sw(p.nocam, 'pcNoCam') + '</div>' : '') +
        '<div class="cam-opts' + (ok ? '' : ' dis') + '">' +
        '<div class="a-row"><span class="lbl">' + esc(S('preclim_cam_place')) + '<small>' + esc(S('preclim_cam_place_desc')) + '</small></span></div>' +
        '<div class="a-row"><span class="lbl">' + esc(S('preclim_cam_usb')) + '<small' + (p.usb === 'ok' ? ' style="color:var(--dash-eco)"' : '') + '>' + esc(usb) + '</small></span>' +
        '<button class="b" style="flex:0 0 auto;padding:0 18px" data-a="pcUsbTest"' + (ok ? '' : ' disabled') + '>' + esc(S('preclim_cam_usb_test')) + '</button></div></div>' + demo + '</div>';
    }
    /** Nom : le titre d'un bouton ; pour une barre, son premier élément et le nombre des autres. */
    flName(b) {
      const base = (x) => (flIsInfo(x) ? flInfoName(x.info) : flActionName(x));
      return flIsBar(b) ? base(b.items[0]) + ' + ' + (b.items.length - 1) : b.title || base(b);
    }
    /** Page « Boutons flottants », à deux colonnes : la liste à gauche, les réglages de ce qui est choisi à droite. */
    scFloating() {
      const u = this.ui, ps = state.profiles;
      if (!u.flEdit || !ps.some((p) => p.id === u.flEdit)) u.flEdit = flFollowed();
      const pid = u.flEdit;
      if (!pid) return '<div class="a-sec" data-hl="sc-floating"><div class="a-desc">' + esc(S('shortcuts_no_profiles')) + '</div></div>';
      const set = flSet(pid), list = set.list;
      if (!['#style', '#options'].includes(u.flEditing) && !list.some((b) => b.id === u.flEditing)) u.flEditing = list.length ? list[0].id : null;
      const chips = '<div class="fl-ptiles">' + ps.map((p) => '<button class="fl-ptile' + (p.id === pid ? ' on' : '') + '" data-a="flProf" data-v="' + p.id + '"><b>' + esc(p.name) + '</b>' +
        '<small>' + (p.id === state.activeProfileId ? esc(S('settings_cluster_profile_current')) + ' · ' : '') + esc(S('floating_items_count', flSet(p.id).list.length)) + '</small></button>').join('') + '</div>';
      const nav = (id, key, hl) => '<button class="b' + (u.flEditing === id ? ' on' : '') + '" data-a="flSel" data-v="' + id + '" data-hl="' + hl + '">' + esc(S(key)) + '</button>';
      return '<div class="a-sec fl-page" data-hl="sc-floating"><div class="fl-top">' + chips + '<span class="lbl">' + esc(S('floating_shown')) + '</span>' + sw(set.on, 'flOn') + '</div>' +
        (set.on ? '' : '<div class="a-desc">' + esc(S('floating_state_off')) + '</div>') +
        '<div class="fl-cols"><div class="fl-list" data-hl="fl-list">' + list.map((b) => '<button class="fl-case' + (u.flEditing === b.id ? ' on' : '') + '" data-a="flSel" data-v="' + b.id + '" aria-label="' + esc(this.flName(b)) + '">' + this.flPreview(b) + '</button>').join('') +
        '<button class="b" data-a="flAdd" data-hl="fl-add">' + esc(S('floating_add')) + '</button>' +
        '<hr>' + nav('#style', 'floating_style_common', 'fl-stylebtn') + nav('#options', 'floating_options', 'fl-optbtn') + '</div>' +
        '<div class="fl-panel" data-hl="fl-edit">' + this.flPanel(list.find((b) => b.id === u.flEditing), set, pid) + '</div></div></div>';
    }
    /** L'élément en petit, avec son vrai style ; une valeur ou une icône seule est nommée à côté. */
    flPreview(b) {
      const look = flLook(b), st = '--fl:' + (look.color || COLOR_PALETTE[0]) + ';' + flLookStyle(look, false);
      if (flIsBar(b)) return '<span class="fl-dot bars" style="' + st + '">' + b.items.slice(0, 5).map((x) => flBarIcon(x, 26)).join('') + (b.items.length > 5 ? '<small>+' + (b.items.length - 5) + '</small>' : '') + '</span>';
      const info = flIsInfo(b), icon = b.content === 'icon', mute = info ? (b.infoStyle || 'label') !== 'label' : icon && !b.iconTitle;
      return '<span class="fl-dot' + (b.bold ? ' bold' : '') + '" style="' + st + '">' + (icon ? flIconHtml(flIconRef(b), 24) + (b.iconTitle ? esc(flTitle(b)) : '')
        : info ? (b.infoStyle === 'icon' ? flInfoIcon(b, 22) : '') + (mute ? '—' : '<span class="fl-lab"><small>' + esc(this.flName(b)) + '</small>—</span>') : esc(flTitle(b))) + '</span>' + (mute ? '<span class="fl-mute">' + esc(this.flName(b)) + '</span>' : '');
    }
    flRow(key, inner) { return '<div class="fl-r"><span class="lbl">' + esc(S(key)) + '</span>' + inner + '</div>'; }
    flSeg(a, cur, list) {
      return '<div class="a-grid g' + list.length + '" style="flex:1">' + list.map(([v, lab]) => '<button class="b' + (String(cur) === String(v) ? ' on' : '') + '" data-a="' + a + '" data-v="' + v + '">' + esc(lab) + '</button>').join('') + '</div>';
    }
    flSlide(id, min, max, val, step) { return '<div style="flex:1">' + range(id, min, max, val, false, '', step) + '</div><span class="a-val" data-out="' + id + '">' + esc(outText(id, val)) + '</span>'; }
    flPick(id, cur, list) { return '<select class="a-select" style="flex:1" data-c="' + id + '">' + list.map(([v, lab]) => '<option value="' + esc(v) + '"' + (String(v) === String(cur) ? ' selected' : '') + '>' + esc(lab) + '</option>').join('') + '</select>'; }
    flPanel(b, set, pid) {
      const u = this.ui, title = (t) => '<div class="a-title">' + esc(t) + '</div>', note = (t) => '<div class="a-desc">' + esc(t) + '</div>';
      if (u.flEditing === '#style') return title(S('floating_style_common')) + note(S('floating_style_common_note', set.list.filter((x) => !x.own).length, set.list.length)) + this.flStyleRows(state.floating.style);
      if (u.flEditing === '#options') return this.flOptions(pid);
      if (!b) return title(S('floating_empty_title')) + note(S('floating_empty'));
      const tab = u.flTab || 0, bar = flIsBar(b);
      return '<div class="fl-head">' + title(this.flName(b)) + '<button class="b" data-a="flShow" data-hl="fl-showin">' + esc(S('floating_show_in', flShowText(b))) + '&nbsp; ▾</button>' +
        '<button class="b" data-a="flDup">' + esc(S('floating_duplicate')) + '</button><button class="b" data-a="flDel">' + esc(S('floating_delete')) + '</button></div>' +
        '<div class="a-grid g3 fl-tabs">' + ['floating_field_content', 'floating_tab_size', 'floating_tab_style'].map((k, i) => '<button class="b' + (tab === i ? ' on' : '') + '" data-a="flTab" data-v="' + i + '">' + esc(S(k)) + '</button>').join('') + '</div>' +
        (tab === 2 ? this.flRow('floating_tab_style', this.flSeg('flOwn', b.own ? 1 : 0, [[0, S('floating_style_follow')], [1, S('floating_style_own')]])) +
            (b.own ? this.flStyleRows(flLook(b)) : note(S('floating_style_follows')) + '<button class="b" style="margin-top:8px" data-a="flSel" data-v="#style">' + esc(S('floating_style_edit')) + '</button>')
          : bar ? (tab ? this.flBarSizes(b) : this.flBarContent(b)) : tab ? this.flBtnSizes(b) : this.flBtnContent(b));
    }
    /** Couleur, fond, opacité, bordure et atténuation : du style commun, ou d'un élément. */
    flStyleRows(s) {
      const col = s.color || COLOR_PALETTE[0], opt = (a, on, key) => '<button class="b' + (on ? ' on' : '') + '" data-a="' + a + '">' + esc(S(key)) + '</button>';
      return this.flRow('floating_field_color', '<div class="fl-swatches" data-hl="fl-color">' + COLOR_PALETTE.map((c) => '<button class="fl-sw' + (col.toUpperCase() === c ? ' on' : '') + '" style="background:' + c + '" data-a="flColor" data-v="' + c + '" aria-label="' + c + '"></button>').join('') +
          '<label class="fl-sw wheel"><input type="color" data-c="flColorCode" value="' + esc(col) + '" aria-label="' + esc(S('color_custom')) + '"></label></div>') +
        this.flRow('floating_field_fill', this.flSeg('flFill', s.fill || 'dark', ['dark', 'tint', 'light', 'black'].map((f) => [f, S('floating_fill_' + f)]))) +
        this.flRow('floating_field_opacity', this.flSlide('flOpacity', 0, 100, s.opacity == null ? 90 : s.opacity, 5)) +
        this.flRow('floating_options', '<div class="a-grid g2" style="flex:1">' + opt('flBorder', !s.noBorder, 'floating_field_border') + opt('flDim', !!s.dim, 'floating_field_dim') + '</div>') +
        (s.dim ? '<div class="a-desc">' + esc(S('floating_dim_hint')) + '</div>' : '');
    }
    /** Les éléments, puis ⊕ : le même départ pour un bouton et pour une barre. */
    flItems(items, sel) {
      return this.flRow('floating_bar_icons', '<div class="fl-tiles">' + items.map((y, k) => {
        const info = flIsInfo(y), on = k === sel;
        return '<button class="fl-tile' + (info ? ' inf' : '') + (on ? ' on' : '') + '" data-a="flIcSel" data-v="' + k + '" aria-label="' + esc(info ? flInfoName(y.info) : flTitle(y)) + '">' +
          (info ? flInfoIcon(y, 30) + '<span>' + esc(flInfoValue(y.info, y)) + '</span>' : flBarIcon(y, 36)) + '</button>';
      }).join('') + '<button class="fl-tile" data-a="flAddItem" data-hl="fl-addicon" aria-label="' + esc(S('floating_bar_icon_add')) + '">' + FL_ADD + '</button></div>');
    }
    /** Période, unité, énergie brute ou nette, secondes (#329) : sur la ligne « Au toucher ». */
    flDetails(b) {
      const units = b.info === 'LIVE_CONSUMPTION' || tripPeriodOk(b.info) ? clBlockUnits(b.info, clMiles()) : [];
      return (tripPeriodOk(b.info) ? this.flPick('flTripPeriod', b.period || 'ready', TRIP_PERIODS.map((x) => [x, S('trip_period_' + x)])) : '') +
        (units.length ? this.flPick('flTripUnit', b.unit || units[0][0], units) : '') +
        (b.info === 'TRIP_ENERGY' || b.info === 'TRIP_COST' ? this.flPick('flTripNet', tripNet(b) ? 1 : 0, [[0, S('cluster_layout_energy_gross')], [1, S('cluster_layout_energy_net')]]) : '') +
        (b.info === 'DRIVE_MINUTES' ? '<button class="b' + (b.seconds !== false ? ' on' : '') + '" style="flex:1" data-a="flSeconds" data-hl="fl-seconds">' + esc(S('cluster_layout_seconds')) + '</button>' : '');
    }
    flMenu(label, act, v, flex) { return '<button class="b fl-menu" style="flex:' + flex + ' 1 0" data-a="' + act + '"' + (v ? ' data-v="' + v + '"' : '') + '><span>' + esc(label) + '</span>&nbsp; ▾</button>'; }
    flTapRow(b) { return this.flRow('floating_field_tap', this.flMenu(flTapRuns(b) ? flActionName(b) : S('floating_tap_none'), 'flPickAct', 'tap', 1.3) + (flIsInfo(b) ? this.flDetails(b) : '')); }
    flIconTile(b) { return '<button class="fl-tile" data-a="flIconPick" aria-label="' + esc(S('floating_icon_pick_title')) + '">' + (flIsInfo(b) ? flInfoIcon(b, 34) : flIconHtml(flIconRef(b), 34)) + '</button>'; }
    flBtnContent(b) {
      const c = b.content || 'title', st = b.infoStyle || 'label';
      const field = (hint) => '<input class="a-input" style="flex:1" type="text" maxlength="24" data-c="flTitle" data-fid="flTitle" value="' + esc(b.title || '') + '" placeholder="' + esc(hint) + '">';
      const base = this.flName({ ...b, title: null });
      let h = this.flItems([b], 0) + this.flRow('floating_shows', this.flSeg('flContent', c, [['title', S('floating_content_title')], ['info', S('floating_content_info')], ['icon', S('floating_content_icon')]]));
      if (c === 'info') {
        h += this.flRow('floating_field_info', this.flMenu(flInfoName(b.info), 'flInfoPick', '', 1.4) +
          this.flPick('flInfoStyle', st, ['value', 'label', 'icon'].map((x) => [x, S('floating_info_style_' + x)])) + (st === 'icon' ? this.flIconTile(b) : st === 'label' ? field(S('floating_field_title') + ' : ' + base) : ''));
        if (b.info === 'TRIP_COST') h += '<div class="a-desc">' + esc(S('cluster_cost_price_note')) + '</div>';
      } else if (c === 'icon') {
        h += this.flRow('floating_field_icon', this.flIconTile(b) + this.flMenu(S('floating_icon_pick_title'), 'flIconPick', '', 1) +
          (b.icon ? '<button class="b" data-a="flIconDef">' + esc(S('color_default')) + '</button>' : '') +
          '<button class="b' + (b.iconTitle ? ' on' : '') + '" style="flex:1" data-a="flIconTitle">' + esc(S('floating_icon_with_title')) + '</button>');
      }
      if (c === 'title' || (c === 'icon' && b.iconTitle)) h += this.flRow('floating_field_title', field(base));
      return h + this.flTapRow(b);
    }
    flBtnSizes(b) {
      const top = b.bar || Object.values(b.places || {}).some((p) => p.bar);
      return this.flRow('floating_size_button', this.flSlide('flSize', 0, 100, b.size)) + (top ? '<div class="a-desc">' + esc(S('floating_size_bar')) + '</div>' : '') +
        this.flRow('floating_size_text', this.flSlide('flText', 10, 40, b.text)) +
        this.flRow('floating_field_bold', this.flSeg('flBold', b.bold ? 1 : 0, [[0, S('segment_no')], [1, S('segment_yes')]])) +
        this.flRow('floating_field_width', this.flSeg('flWidth', b.width ? 'fixed' : 'auto', [['auto', S('floating_width_auto')], ['fixed', S('floating_width_fixed')]]) + (b.width ? this.flSlide('flWidthV', 60, 240, b.width, 10) : ''));
    }
    flBarContent(b) {
      const i = clamp(this.ui.flIcon || 0, 0, b.items.length - 1), x = b.items[i], places = Object.keys(b.places || {});
      const arrow = (d, key, ok) => '<button class="b sq" data-a="flIcMove" data-v="' + d + '"' + (ok ? '' : ' disabled') + ' aria-label="' + esc(S(key)) + '">' + (d < 0 ? '←' : '→') + '</button>';
      const order = arrow(-1, 'floating_bar_icon_before', i > 0) + arrow(1, 'floating_bar_icon_after', i < b.items.length - 1) + '<button class="b sq" data-a="flIcDel" aria-label="' + esc(S('floating_bar_icon_remove')) + '">' + FL_TRASH + '</button>';
      return this.flItems(b.items, i) + (flIsInfo(x)
        ? this.flRow('floating_field_info', this.flMenu(flInfoName(x.info), 'flInfoPick', '', 1.3) +
            this.flPick('flInfoStyle', flBarStyle(b, x), (b.vertical ? ['stack', 'value'] : ['icon', 'stack', 'value']).map((k) => [k, S('floating_info_style_' + k)])) + (flChosen(x) === 'value' ? '' : this.flIconTile(x)) + order) + this.flTapRow(x)
        : this.flRow('floating_field_tap', this.flMenu(flTapRuns(x) ? flActionName(x) : S('floating_tap_none'), 'flPickAct', 'icon', 1) + this.flMenu(S('floating_icon_pick_title'), 'flIconPick', '', 0.7) + order)) +
        this.flRow('floating_bar_direction', this.flSeg('flVert', b.vertical ? 1 : 0, [[0, S('floating_bar_horizontal')], [1, S('floating_bar_vertical')]])) +
        '<div class="a-desc">' + esc(places.length ? S('floating_bar_places', places.map(flAppName).join(', ')) : S('floating_bar_places_none')) + '</div>';
    }
    flBarSizes(b) {
      return this.flRow('floating_bar_size', this.flSlide('flBarSize', 44, 96, flBarSize(b))) + this.flRow('floating_bar_gap', this.flSlide('flBarGap', 12, 64, flBarGap(b))) +
        '<div class="a-desc">' + esc(S(b.vertical ? 'floating_bar_fit_v' : 'floating_bar_fit_h', b.items.length, flBarMax(b))) + '</div>';
    }
    flOptions(pid) {
      const u = this.ui, prof = state.profiles.find((p) => p.id === pid), others = state.profiles.filter((p) => p.id !== pid), d = (k) => '<div class="a-desc" style="margin-top:10px">' + esc(S(k)) + '</div>';
      return '<div class="a-title">' + esc(S('floating_options')) + '</div>' +
        '<div class="fl-r"><span class="lbl wide">' + esc(S('floating_hide_reverse')) + '</span>' + sw(state.floating.hideReverse, 'flReverse') + '</div>' +
        '<div class="fl-r"><span class="lbl wide">' + esc(S('floating_reset')) + '</span><button class="b" data-a="flReset">' + esc(S('floating_reset_btn')) + '</button></div>' + d('floating_places_note') +
        (!others.length ? '' : !u.flCopy ? '<button class="b" style="margin-top:12px" data-a="flCopy" data-hl="fl-copy">' + esc(S('floating_copy')) + '</button>'
          : '<div class="a-desc" style="margin-top:12px">' + esc(S('floating_copy_info', prof ? prof.name : '')) + '</div><div class="cl-chips">' +
            others.map((p) => '<button class="cl-chip' + (u.flCopy.includes(p.id) ? ' on' : '') + '" data-a="flCopyTo" data-v="' + p.id + '">' + esc(p.name) + '</button>').join('') + '</div>' +
            '<div class="fl-r"><button class="b primary" data-a="flCopyGo">' + esc(S('floating_copy_go')) + '</button><button class="b" data-a="flCopy">' + esc(S('profile_cancel')) + '</button><span class="lbl wide">' + esc(S('floating_copy_note')) + '</span></div>') +
        d('floating_state_on') + d('floating_profiles_info');
    }
    /** Le style réglé : le style commun, ou celui de l'élément choisi. */
    flStyled() { return this.ui.flEditing === '#style' ? state.floating.style : flFind(this.ui.flEditing); }
    /** Ce que règle « Choisir une icône » : le bouton choisi, ou l'icône choisie de la barre. */
    flTarget() { const b = flFind(this.ui.flEditing); return flIsBar(b) ? b.items[clamp(this.ui.flIcon || 0, 0, b.items.length - 1)] : b; }
    /** Page « Raccourcis perso » : la liste, Tester / Modifier / Supprimer, et la création. */
    scCustom() {
      const list = state.sc.custom;
      return '<div class="a-sec" data-hl="sc-custom"><div class="a-h">' + esc(S('shortcuts_cat_custom')) + '</div><div class="a-desc">' + esc(S('custom_page_desc')) + '</div>' +
        (list.length ? list.map((cs) => '<div class="fl-row"><span class="sc-custom-kind">' + esc(S(CS_KIND_KEY[cs.kind])) + '</span><span class="lbl">' +
            esc(cs.name) + '<small>' + esc(cs.kind === 'WEBHOOK' ? 'https://…' : customTarget(cs)) + '</small></span>' +
            '<button class="b sm" data-a="csTest" data-v="' + cs.id + '">' + esc(S('custom_test')) + '</button><button class="b sm" data-a="csEdit" data-v="' + cs.id + '">' + esc(S('floating_edit')) + '</button>' +
            '<button class="b sm danger" data-a="csDel" data-v="' + cs.id + '">' + esc(S('custom_delete')) + '</button></div>').join('')
          : '<div class="a-desc" style="padding:14px 0;text-align:center">' + esc(S('custom_page_empty')) + '</div>') +
        '<button class="b primary full" style="margin-top:8px" data-a="csNew">' + esc(S('custom_add')) + '</button></div>';
    }
    scClassic() {
      const sc = state.sc;
      const slot = (btn, press) => {
        const key = btn + '_' + press;
        return '<div class="a-row"><span class="a-sub" style="min-width:70px;margin:0">' + esc(S('shortcuts_press_' + press)) + '</span>' + this.actionSelect(sc.map[key] || 'NONE', 'scSlot', 'data-slot="' + key + '"', sc.extra[key]) + '</div>';
      };
      const dis = sc.enabled ? '' : ' dim';
      return '<div class="a-sec' + dis + '" data-hl="sc-btn1"><div class="a-h">' + esc(S('shortcuts_btn1_label')) + '</div>' + slot('btn1', 'single') + slot('btn1', 'long') + '</div>' +
        '<div class="a-sec' + dis + '" data-hl="sc-btn2"><div class="a-h">' + esc(S('shortcuts_btn2_label')) + '</div>' + slot('btn2', 'single') + slot('btn2', 'long') + '</div>';
    }
    scAdvanced() {
      const sc = state.sc, a = this.ui.adv;
      const keyTxt = a.key != null ? keyName(a.key) + ' (' + a.key + ')' : S('adv_sc_none');
      const pb = (v, key) => '<button class="b' + (a.press === v ? ' on' : '') + '" data-a="advPress" data-v="' + v + '">' + esc(S(key)) + '</button>';
      return '<div class="a-sec" data-hl="adv-card"><div class="a-row"><span class="lbl" style="font-weight:700;font-size:18px">' + esc(S('adv_sc_title')) + '</span>' + sw(sc.advOn, 'advOn') + '</div>' +
        '<div class="a-desc">' + esc(S('adv_sc_desc')) + '</div>' +
        '<div class="a-row" data-hl="adv-service"><span class="a-sub" style="margin:0">' + esc(S('adv_sc_status_label')) + '</span><span class="chip-rec"><span class="dot' + (sc.advService ? ' ok' : '') + '"></span>' + esc(S(sc.advService ? 'adv_sc_status_on' : 'adv_sc_status_off')) + '</span><span style="flex:1"></span>' +
        (sc.advService ? '' : '<button class="b primary sm" style="padding:0 16px" data-a="advGrant">' + esc(S('adv_sc_open_accessibility')) + '</button>') + '</div></div>' +
        '<div class="a-sec" data-hl="adv-new"><div class="a-h">' + esc(S('adv_sc_new')) + '</div>' +
        '<div class="a-row" data-hl="adv-key"><span class="a-sub" style="min-width:130px;margin:0">' + esc(S('adv_sc_step_key')) + '</span><span class="chip-rec" style="flex:1">' + (a.rec ? '<span class="dot rec"></span>' : '') + '<b style="color:var(--text-primary)">' + esc(keyTxt) + '</b></span>' +
        // Pendant l'enregistrement, le bouton lui-même invite à appuyer ; un second appui annule.
        '<button class="b sm' + (a.rec ? ' danger' : ' primary') + (sc.advService ? '' : ' dis') + '" style="padding:0 16px" data-a="advRec"' + (sc.advService ? '' : ' disabled') + '>' + esc(S(a.rec ? 'adv_sc_recording' : 'adv_sc_record')) + '</button></div>' +
        '<div class="a-row" data-hl="adv-press"><span class="a-sub" style="min-width:130px;margin:0">' + esc(S('adv_sc_step_press')) + '</span><div class="a-grid g3" style="flex:1">' + pb('single', 'adv_sc_press_short') + pb('long', 'adv_sc_press_long_lbl') + pb('double', 'adv_sc_press_double') + '</div></div>' +
        '<div class="a-row"><span class="a-sub" style="min-width:130px;margin:0">' + esc(S('adv_sc_step_action')) + '</span>' + this.actionSelect(a.action, 'advAction', '', null) + '</div>' +
        '<div class="a-row" data-hl="adv-scope"><span class="a-sub" style="min-width:130px;margin:0">' + esc(S('adv_sc_step_profile')) + '</span>' + this.scopeSelect(a.scope, 'advScope') + '</div>' +
        '<button class="b green full" style="margin-top:6px" data-a="advCreate">' + esc(S('adv_sc_create')) + '</button>' +
        '<div class="a-desc" style="margin-top:6px;color:var(--dash-warn)">⚠ ' + esc(S('adv_sc_claimed_warning')) + '</div></div>';
    }
    scopeSelect(cur, dataC) {
      return '<select class="a-select" style="flex:1" data-c="' + dataC + '"><option value="">' + esc(S('adv_sc_all_profiles')) + '</option>' +
        state.profiles.map((p) => '<option value="' + p.id + '"' + (cur === p.id ? ' selected' : '') + '>' + esc(p.name) + '</option>').join('') + '</select>';
    }
    scopeName(scope) {
      if (!scope) return S('adv_sc_all_profiles');
      const p = state.profiles.find((x) => x.id === scope);
      return p ? p.name : S('adv_sc_profile_missing');
    }
    scList() {
      const list = state.sc.adv;
      if (!list.length) return '<div class="a-sec" data-hl="adv-list"><div class="a-h">' + esc(S('adv_sc_list_title')) + '</div><div class="a-desc" style="padding:20px 0;text-align:center">' + esc(S('adv_sc_empty')) + '</div></div>';
      const pl = { single: 'adv_sc_press_short', long: 'adv_sc_press_long_lbl', double: 'adv_sc_press_double' };
      // Groupée par touche + type d'appui, « Tous les profils » en tête (ordre de résolution).
      const groups = [];
      list.forEach((x, i) => {
        let g = groups.find((y) => y.key === x.key && y.press === x.press);
        if (!g) { g = { key: x.key, press: x.press, rows: [] }; groups.push(g); }
        g.rows.push({ x, i });
      });
      return '<div class="a-sec" data-hl="adv-list"><div class="a-h">' + esc(S('adv_sc_list_title')) + '</div>' + groups.map((g) => {
        g.rows.sort((a, b) => (a.x.scope ? 1 : 0) - (b.x.scope ? 1 : 0));
        const noFallback = g.rows.every((r) => r.x.scope);
        return '<div class="sc-group"><div class="sc-group-h">' + esc(S('adv_sc_group_title', keyName(g.key) + ' (' + g.key + ')', S(pl[g.press]))) + '</div>' +
          (noFallback ? '<div class="a-desc sc-nofb">' + esc(S('adv_sc_no_fallback')) + '</div>' : '') +
          g.rows.map(({ x, i }) => '<div class="sc-row sc-row2"><span class="sc-scope' + (x.scope ? '' : ' all') + '">' + esc(this.scopeName(x.scope)) + '</span><span>' + esc(this.actionLabel(x.action, x)) + '</span>' +
            '<button class="b" data-a="advEdit" data-v="' + i + '">' + esc(S('adv_sc_edit')) + '</button><button class="b danger" data-a="advDel" data-v="' + i + '">' + esc(S('adv_sc_delete')) + '</button></div>').join('') + '</div>';
      }).join('') + '</div>';
    }

    // ── Automatisation ─────────────────────────────────────────────────────
    automationHead(title, open, action) {
      return '<button type="button" class="fold-head auto-fold" data-a="' + action + '" aria-expanded="' + open +
        '"><span class="a-title">' + esc(S(title)) + '</span><span class="chev' + (open ? ' open' : '') +
        '" aria-hidden="true">' + ICON_CHEV + '</span></button>';
    }
    automationHtml() {
      const a = state.auto, k = caps();
      // Patron commun : titre + chevron, puis description et interrupteur toujours visibles ;
      // les réglages n'apparaissent que carte dépliée (activer déplie, couper replie).
      const card = (hl, titleKey, desc, on, swAct, open, foldAct, body) =>
        '<div class="a-card auto-card" data-hl="' + hl + '">' + this.automationHead(titleKey, open, foldAct) +
        '<div class="a-row"><span class="lbl">' + desc + '</span>' + sw(on, swAct) + '</div>' +
        (open ? '<div class="auto-config">' + body + '</div>' : '') + '</div>';
      const profSel = (cur, dataC) => '<select class="a-select" style="width:100%" data-c="' + dataC + '"><option value="">' + esc(S('automation_no_profile')) + '</option>' +
        state.profiles.map((p) => '<option value="' + p.id + '"' + (cur === p.id ? ' selected' : '') + '>' + esc(p.name) + '</option>').join('') + '</select>';
      const check = (dataC, on, label, attrs) => '<label class="a-check"><input type="checkbox" data-c="' + dataC + '"' + (on ? ' checked' : '') + (attrs || '') + '> ' + label + '</label>';
      const note = (key) => '<div class="a-desc" style="margin-top:8px">ℹ ' + esc(S(key)) + '</div>';
      const slider = (id, label, min, max, val, out, step) => '<div class="auto-level"><div class="a-row"><span class="lbl">' +
        esc(label) + '</span><span class="a-val" data-out="' + id + '">' + esc(out) + '</span></div>' +
        range(id, min, max, val, false, '', step) + '</div>';
      const plain = (s) => String(s).replace(/<[^>]+>/g, '');

      // 1. Profil selon la température
      const dir = (v, key) => '<button class="b' + (a.p.dir === v ? ' on' : '') + '" data-a="autoDir" data-v="' + v + '">' + esc(S(key)) + '</button>';
      const profileField = (profileId, change) => '<label class="auto-profile-select"><span>' + esc(S('automation_profile_label')) +
        '</span>' + profSel(profileId, change) + '</label>';
      const body1 = '<div class="a-sub">' + esc(S('automation_direction_label')) + '</div><div class="a-grid g2">' + dir('BELOW', 'automation_dir_below') + dir('ABOVE', 'automation_dir_above') + '</div>' +
        '<label class="a-row auto-threshold"><span class="lbl">' + esc(S('automation_threshold_label')) +
        '</span><input class="a-input" type="number" min="0" max="60" data-c="autoThr" data-fid="autoThr" value="' + a.p.thr +
        '" placeholder="' + esc(S('automation_threshold_hint')) + '"></label>' + profileField(a.p.profileId, 'autoProfile') +
        '<div class="a-row">' + check('autoExec', a.p.autoExec, esc(S('automation_auto_execute'))) + '</div>';
      const card1 = card('auto-profile', 'automation_profile_title', esc(S('automation_desc')), a.p.on, 'autoP', a.p.open, 'foldP', body1);

      // 2. Profil selon la batterie
      const body2 = slider('batThr', S('battery_auto_threshold_label'), 5, 60, a.b.thr, a.b.thr + ' %') +
        profileField(a.b.profileId, 'batProfile') +
        '<div class="a-row">' + check('batExec', a.b.autoExec, esc(S('automation_auto_execute'))) + '</div>' + note('battery_auto_note');
      const card2 = card('auto-battery', 'battery_auto_title', esc(S('battery_auto_desc')), a.b.on, 'autoB', a.b.open, 'foldB', body2);

      // 3. Luminosité automatique (au moins une source : la dernière cochée est verrouillée)
      const b = a.bri;
      const body3 = '<div class="a-sec auto-bri-sources"><div class="a-sub">' + esc(plain(S('autobri_sources'))) + '</div>' +
        '<div class="a-row">' + check('briLights', b.lights, esc(S('autobri_lights')), b.lights && !b.forecast ? ' disabled' : '') + '</div>' +
        '<div class="a-row">' + check('briForecast', b.forecast, esc(S('autobri_forecast')) + ' <small>' + esc(S('autobri_forecast_warning')) + '</small>', b.forecast && !b.lights ? ' disabled' : '') + '</div>' +
        '<div class="a-row">' + check('briFollow', b.follow, esc(S('autobri_follow'))) + '</div></div><div class="a-sec auto-bri-levels">' +
        slider('briDay', S('autobri_level_lights_off'), briMin(), 100, b.day, b.day + ' %', 5) + slider('briNight', S('autobri_level_lights_on'), briMin(), 100, b.night, b.night + ' %', 5) +
        '</div><button class="b full auto-test" data-a="briTest">' + esc(S('autobri_test')) + '</button>' +
        '<div class="a-desc">' + esc(b.last || S('autobri_status_none')) + '</div>';
      const card3 = k.bri ? card('auto-bri', 'autobri_title', esc(S('autobri_desc')), b.on, 'autoBri', b.open, 'foldBri', body3) : '';

      // 4. Coupure du chauffage de la batterie
      const bh = a.bh;
      const body4 = slider('bhMin', S('batheat_auto_minutes_label'), 5, 120, bh.minutes, S('batheat_auto_minutes_value', bh.minutes), 5) + note('batheat_auto_note');
      const card4 = k.batHeat ? card('auto-batheat', 'batheat_auto_title', esc(S('batheat_auto_desc')), bh.on, 'autoBh', bh.open, 'foldBh', body4) : '';

      // 5. Climatisation selon la température : deux règles côte à côte, curseurs et boutons
      //    (ClimateRuleEditor côté application). Consigne et ventilation aux bornes de la voiture.
      const climB = car().clim;
      const rule = (id, titleKey) => {
        const r = a.c[id], hot = id === 'hot', sfx = hot ? 'Hot' : 'Cold';
        const rs = (label, c, min, max, v, dis) => '<div class="rr' + (dis ? ' dim' : '') + '"><span class="rl">' + esc(label) + '</span>' +
          '<input type="range" class="a-slider" min="' + min + '" max="' + max + '" step="1" value="' + v + '" data-c="' + c + sfx + '" style="--p:' + (max > min ? ((v - min) / (max - min)) * 100 : 0) + '%"' + (dis ? ' disabled' : '') + '>' +
          '<span class="a-val" data-out="' + c + sfx + '">' + esc(dis ? S('clim_auto') : outText(c + sfx, v)) + '</span></div>';
        const bt = (label, act, v, on) => '<button class="b sm' + (on ? ' on' : '') + '" data-a="' + act + '" data-v="' + id + ':' + v + '">' + esc(label) + '</button>';
        const rb = (label, btns, cls = '') => '<div class="rr top ' + cls + '"><span class="rl">' + esc(label) + '</span><div class="rg">' + btns + '</div></div>';
        const rc = r.recircForce ? r.recirc : -1;   // -1 = « Inchangé » : la recirculation n'est pas pilotée
        return '<div class="rule" data-hl="rule-' + id + '"><div class="rule-h ' + id + '"><span style="flex:1">' + esc(S(titleKey)) + '</span>' + sw(r.on, 'ruleOn', false, id) + '</div>' +
          (r.on
            ? rs(S(hot ? 'ac_auto_threshold_hot_label' : 'ac_auto_threshold_cold_label'), 'rtThr', -20, 60, r.thr) +
              rs(S('ac_auto_target_label'), 'rtTgt', climB.tMin, climB.tMax, clamp(r.target, climB.tMin, climB.tMax)) +
              rb(S('ac_auto_fan_label'), bt(S('clim_auto'), 'ruleFanMode', 1, r.auto) + bt(S('ac_auto_fan_manual'), 'ruleFanMode', 0, !r.auto)) +
              rs(S('ac_auto_fan_level'), 'rtFan', climB.fMin, climB.fMax, clamp(r.fan, climB.fMin, climB.fMax), r.auto) +
              // Ligne Air (issue #177) : boutons cumulables ; « Inchangé » = la règle n'y touche pas.
              rb(S('profile_hvac_row_air'), bt(S('profile_hvac_unchanged'), 'ruleAir', 'none', r.air == null) +
                // En Auto, le sens de l'air est à la voiture (#314) : il reste le dégivrage arrière.
                AIR_ROW.map(([bit, key]) => { const h = bt(S(key), 'ruleAir', bit, r.air != null && (r.air & bit) !== 0); return r.auto && bit !== AIR.REAR ? h.replace('<button class="b sm', '<button disabled class="b sm dis') : h; }).join(''), 'auto-air') +
              '<div class="a-desc" style="margin:0 0 6px">' + esc(r.auto ? S('clim_auto_air_hint') : r.air != null ? S('ac_auto_air_hint', AIR_ROW.filter(([bit]) => r.air & bit).map(([, key]) => S(key)).join(' + ')) : S('ac_auto_air_unchanged_hint')) + '</div>' +
              rb(S('clim_section_loop'), bt(S('profile_hvac_unchanged'), 'ruleRecirc', -1, rc === -1) + bt(S('recirc_inner'), 'ruleRecirc', 0, rc === 0) +
                bt(S('recirc_outside'), 'ruleRecirc', 1, rc === 1) + bt(S('recirc_auto'), 'ruleRecirc', 2, rc === 2))
            : '<div class="a-desc" style="margin-top:6px">' + esc(S('ac_auto_rule_off')) + '</div>') + '</div>';
      };
      // Déclenchement : trois boutons et UNE ligne d'aide, celle du mode choisi.
      const body5 = '<div class="rules">' + rule('hot', 'ac_auto_hot') + rule('cold', 'ac_auto_cold') + '</div>' +
        '<div class="rule" style="margin-top:10px" data-hl="ac-once"><div class="rr"><span class="rl">' + esc(S('ac_auto_trigger_label')) + '</span><div class="rg">' +
        ['start', 'once', 'ready'].map((v) => '<button class="b sm' + (a.c.trigger === v ? ' on' : '') + '" data-a="acTrig" data-v="' + v + '">' + esc(S('ac_auto_trigger_' + v)) + '</button>').join('') + '</div></div>' +
        '<div class="a-desc" style="margin-top:6px">' + esc(S('ac_auto_trigger_' + a.c.trigger + '_hint')) + '</div></div>' + note('ac_auto_note');
      const desc5 = esc(S('ac_auto_desc')) + (k.clim ? '' : '<small>' + esc(L('Climatisation non exposée par ce firmware.', 'Climate not exposed by this firmware.')) + '</small>');
      const card5 = card('auto-clim', 'ac_auto_title', desc5, a.c.on, 'autoC', a.c.open, 'foldC', body5);

      // 6. Sons (issue #161) : là où le volume de la voiture se pilote.
      const sd = state.sound;
      const card6 = k.door ? card('auto-sound', 'sound_title', esc(S('sound_desc')), sd.on, 'sndOn', sd.open, 'foldSnd', this.soundBody()) : '';
      return '<div class="a-page auto-page">' + this.automationTabs({ p1: card1, p2: card2, c3: card3, c4: card4, c5: card5, c6: card6 }) + '</div>';
    }

    /** Carte « Sons » : un son par emplacement, ses moments, son volume ; au plus un son par moment. */
    soundBody() {
      const sd = state.sound, k = caps();
      const evs = SOUND_EVENTS.filter((ev) => ev !== 'door' || k.doorSensor), max = evs.length;
      const slot = (sl, i) => {
        const chips = evs.map((ev) => {
          const owner = sd.slots.findIndex((x) => x.events.includes(ev)), mine = owner === i, taken = owner >= 0 && !mine;
          return '<button class="cl-chip' + (mine ? ' on' : '') + (taken ? ' dis' : '') + '" data-a="sndEv" data-v="' + i + ':' + ev + '"' + (taken ? ' disabled' : '') + '>' +
            esc(taken ? S('sound_event_taken', S('sound_event_' + ev), owner + 1) : S('sound_event_' + ev)) + '</button>';
        }).join('');
        return '<div class="snd-slot" data-hl="snd-slot"><div class="a-row"><b class="snd-n">' + esc(S('sound_slot', i + 1)) + '</b><span class="lbl">' + esc(sl.file || S('sound_no_file')) +
          (sl.file ? '<small>' + esc(S('sound_duration', S('sound_seconds', fmtS(sl.dur * 1000)))) + '</small>' : '') + '</span>' +
          '<button class="b sm" data-a="sndImport" data-v="' + i + '">' + esc(S(sl.file ? 'sound_change' : 'sound_import')) + '</button>' +
          (sl.file ? '<button class="b sm" data-a="sndPlay" data-v="' + i + '">' + esc(S('sound_play')) + '</button>' : '') +
          (sd.slots.length > 1 || sl.file ? '<button class="b sm danger" data-a="sndDel" data-v="' + i + '">' + esc(S('sound_remove')) + '</button>' : '') + '</div>' +
          '<div class="a-row"><span class="lbl" style="flex:0 0 300px">' + esc(S(sd.channel === 'media' ? 'sound_volume' : 'sound_volume_nav')) + '</span><div style="flex:1">' + range('sndVol' + i, 1, car().volMax, sl.vol) + '</div><span class="a-val" data-out="sndVol' + i + '">' + esc(S('sound_row_volume', sl.vol)) + '</span></div>' +
          '<div class="a-sub">' + esc(S('sound_when')) + '</div><div class="cl-chips">' + chips + '</div></div>';
      };
      const full = sd.slots.length >= max;
      // Canal des sons (2026-11-24) : Navigation par défaut (la musique baisse, la source ne change pas), Média en repli.
      const ch = sd.channel === 'media' ? 'media' : 'nav';
      const chRow = '<div class="a-row" data-hl="snd-channel"><span class="lbl" style="flex:0 0 300px">' + esc(S('sound_channel')) + '</span><div class="a-grid g2" style="flex:0 1 440px">' +
        [['media', 'sound_channel_media'], ['nav', 'sound_channel_nav']].map(([v, key]) => '<button class="b sm' + (ch === v ? ' on' : '') + '" data-a="sndChannel" data-v="' + v + '">' + esc(S(key)) + '</button>').join('') + '</div></div>' +
        '<div class="a-desc" style="margin-bottom:8px">' + esc(S(ch === 'nav' ? 'sound_channel_nav_desc' : 'sound_channel_media_desc')) + '</div>';
      return chRow + sd.slots.map(slot).join('') +
        '<div class="a-row"><button class="b primary sm' + (full ? ' dis' : '') + '" style="padding:0 18px" data-a="sndAdd"' + (full ? ' disabled' : '') + '>' + esc(S('sound_add')) + '</button>' +
        '<span class="lbl" style="color:var(--text-secondary)">' + esc(full ? S('sound_add_full', max) : S('sound_add_count', sd.slots.length, max)) + '</span></div>' +
        '<div class="a-sub" style="margin-top:8px">' + esc(S('sound_profiles')) + '</div><div class="cl-chips"><button class="cl-chip' + (!sd.profiles ? ' on' : '') + '" data-a="sndProf" data-v="">' + esc(S('sound_profiles_all')) + '</button>' +
        state.profiles.map((p) => '<button class="cl-chip' + (sd.profiles && sd.profiles.includes(p.id) ? ' on' : '') + '" data-a="sndProf" data-v="' + p.id + '">' + esc(p.name) + '</button>').join('') + '</div>' +
        '<div class="a-desc" style="margin-top:8px">ℹ ' + esc(S('sound_guard')) + '</div>';
    }

    /**
     * Carte « Fermeture automatique des vitres électriques ». Même ordre que
     * automation_card_windows.xml : interrupteur au niveau de la carte, conditions d'armement,
     * durée de course, puis l'option avancée « Calibrage par vitre ». Les boutons Tout fermer /
     * Tout ouvrir ont quitté l'écran : ils restent disponibles en raccourcis et dans l'API.
     */
    windowsCard() {
      const u = this.ui, a = state.winAuto;
      let h = '<div class="a-card auto-card" data-hl="windows">' + this.automationHead('win_automation_title', u.winOpen, 'foldW') +
        '<div class="a-row" data-hl="win-auto"><span class="lbl">' + esc(S('win_auto_label')) + '</span>' + sw(a.on, 'winAutoOn') + '</div>';
      if (!u.winOpen) return h + '</div>';
      h += '<div class="a-desc">' + esc(S('win_auto_desc')) + '</div><div class="a-desc" style="color:var(--dash-danger)">⚠ ' + esc(S('win_auto_warning')) + '</div>';
      if (a.on) {
        h += '<div class="a-sub" style="margin-top:8px">' + esc(S('win_auto_arming_title')) + '</div>' +
          '<div class="a-row">' + sw(a.speedOn, 'waSpeedOn') + '<span class="lbl" style="flex:0 0 190px">' + esc(S('win_auto_speed_label')) + '</span><div style="flex:1">' + range('waSpeed', 5, 50, a.speed, !a.speedOn, '', 5) + '</div><span class="a-val" data-out="waSpeed">' + a.speed + ' km/h</span></div>' +
          '<div class="a-row">' + sw(a.timeOn, 'waTimeOn') + '<span class="lbl" style="flex:0 0 190px">' + esc(S('win_auto_time_label')) + '</span><div style="flex:1">' + range('waTime', 1, 15, a.time, !a.timeOn) + '</div><span class="a-val" data-out="waTime">' + a.time + ' min</span></div>' +
          (a.speedOn && a.timeOn ? '<div class="a-grid g2"><button class="b sm' + (!a.both ? ' on' : '') + '" data-a="waBoth" data-v="0">' + esc(S('win_auto_combine_any')) + '</button><button class="b sm' + (a.both ? ' on' : '') + '" data-a="waBoth" data-v="1">' + esc(S('win_auto_combine_all')) + '</button></div>' : '') +
          '<div class="a-row"><span class="lbl" style="flex:0 0 236px">' + esc(S('win_auto_delay_label')) + '</span><div style="flex:1">' + range('waDelay', 0, 30, a.delay) + '</div><span class="a-val" data-out="waDelay">' + a.delay + ' s</span></div>' +
          '<div class="a-row"><span class="lbl">' + esc(S('win_auto_beep_label')) + '<small>' + esc(S('win_auto_beep_desc')) + '</small></span>' + sw(a.beep, 'waBeep') + '</div>' +
          (a.beep ? '<div class="a-row"><span class="lbl" style="flex:0 0 236px">' + esc(S('win_auto_beep_volume_label')) + '</span><div style="flex:1">' + range('waBeepVol', 0, 100, a.beepVol) + '</div><span class="a-val" data-out="waBeepVol">' + a.beepVol + ' %</span></div>' : '');
      }
      // Durée de course (secondes côté curseur, millisecondes dans l'état)
      h += '<div class="a-sec" style="margin-top:10px" data-hl="win-course"><div class="a-h">' + esc(S('win_course_title')) + '</div>' +
        '<div class="a-row"><span class="lbl" style="flex:0 0 190px">' + esc(S('win_course_label')) + '</span><div style="flex:1">' + range('winCourse', 2, 10, state.winCourse / 1000, false, '', 0.5) + '</div><span class="a-val" data-out="winCourse">' + esc(S('win_cal_seconds', fmtS(state.winCourse))) + '</span></div>' +
        '<div class="a-desc">' + esc(S('win_course_hint')) + '</div></div>';
      // Impulsion (#282) : durée, essai sur les 4 vitres, rappel de l'absence d'anti-pincement.
      h += '<div class="a-sec" style="margin-top:10px" data-hl="win-pulse"><div class="a-h">' + esc(S('win_pulse_title')) + '</div>' +
        '<div class="a-row"><span class="lbl" style="flex:0 0 190px">' + esc(S('win_pulse_label')) + '</span><div style="flex:1">' + range('winPulse', 0.2, 2, state.winPulse / 1000, false, '', 0.1) + '</div><span class="a-val" data-out="winPulse">' + esc(S('win_cal_seconds', fmtS(state.winPulse))) + '</span></div>' +
        '<div class="a-row"><span class="lbl">' + esc(S('win_pulse_try')) + '</span><div class="a-grid g2" style="flex:1"><button class="b sm" data-a="winPulseTry" data-v="WINDOWS_PULSE_OPEN">' + esc(S('win_pulse_open')) + '</button><button class="b sm" data-a="winPulseTry" data-v="WINDOWS_PULSE_CLOSE">' + esc(S('win_pulse_close')) + '</button></div></div>' +
        '<div class="a-desc">' + esc(S('win_pulse_hint')) + '</div><div class="a-desc" style="color:var(--dash-danger)">⚠ ' + esc(S('win_pulse_warning')) + '</div></div>';
      // Avancé : calibrage par vitre. Éteint, les mesures restent enregistrées mais ne servent plus.
      const calRow = (w) => {
        const cal = state.winCal[w];
        const st = cal === 'sensor' ? S('win_cal_sensor') : cal ? S('win_cal_done', fmtS(cal.down), fmtS(cal.up)) : S('win_cal_general');
        return '<div class="a-row"><span class="lbl">' + esc(S(WIN_KEY[w])) + '<small>' + esc(st) + '</small></span>' +
          (cal === 'sensor' ? '' : '<button class="b sm' + (cal ? '' : ' primary') + '" style="padding:0 16px" data-a="calStart" data-v="' + w + '">' + esc(S(cal ? 'win_cal_redo_row' : 'win_cal_start')) + '</button>') + '</div>';
      };
      h += '<div class="a-sec" style="margin-top:10px" data-hl="win-cal"><div class="a-h">' + esc(S('win_cal_advanced_title')) + '</div>' +
        '<div class="a-row"><span class="lbl">' + esc(S('win_cal_advanced_label')) + '<small>' + esc(S('win_cal_advanced_desc')) + '</small></span>' + sw(state.winCalAdv, 'winCalAdv') + '</div>' +
        (state.winCalAdv ? '<div class="a-desc">' + esc(S('win_cal_hint')) + '</div><div class="a-desc" style="font-size:12px">' + esc(S('win_cal_limits')) + '</div>' + WINDOWS.map(calRow).join('') : '') +
        '</div>';
      return h + '</div>';
    }

    /** Carte « Baisse du volume en quittant la voiture » : l'ancien onglet Audio, dernière carte. */
    doorCard() {
      const d = state.door, dis = !d.on, k = caps();
      if (!k.door) return '';
      // Sans porte lisible (hors SWI132/133), le signal est la sortie de READY. Deux modes : baisser
      // le volume, ou mettre le média en pause (puis reprendre la lecture).
      const ready = !k.doorSensor, pause = d.mode === 'pause';
      const desc = pause ? (ready ? 'door_media_pause_desc_ready' : 'door_media_pause_desc') : (ready ? 'door_volume_desc_ready' : 'door_volume_desc');
      const restore = pause ? (ready ? 'door_media_resume_ready_title' : 'door_media_resume_title') : (ready ? 'door_volume_restore_ready_title' : 'door_volume_restore_title');
      let h = '<div class="a-card auto-card" data-hl="door">' + this.automationHead('door_volume_title', d.open, 'foldD') +
        '<div class="a-row"><span class="lbl">' + esc(S(desc)) + '</span>' + sw(d.on, 'doorOn') + '</div>';
      if (!d.open) return h + '</div>';
      const md = (v, key) => '<button class="b' + (d.mode === v ? ' on' : '') + (dis ? ' dis' : '') + '" data-a="doorMode" data-v="' + v + '"' + (dis ? ' disabled' : '') + '>' + esc(S(key)) + '</button>';
      h += '<div class="' + (dis ? 'dim' : '') + '"><div class="a-grid g2" data-hl="door-mode" style="margin:4px 0 6px">' + md('volume', 'door_media_mode_volume') + md('pause', 'door_media_mode_pause') + '</div>' +
        (pause ? '' : '<div class="a-row"><span class="a-sub" style="margin:0;flex:1">' + esc(S('door_volume_level_label')) + '</span><span class="a-val" data-out="doorLevel">' + d.level + '</span></div>' +
        range('doorLevel', 0, state.car.volMax, d.level, dis)) +
        '<div class="a-row"><span class="lbl">' + esc(S(restore)) + '</span>' + sw(d.restore, 'doorRestore', dis) + '</div>' +
        (ready ? '' : '<div class="a-sub" style="margin-top:6px">' + esc(S('door_volume_doors_label')) + '</div><div class="a-row" style="gap:24px">' +
        '<label class="a-check"><input type="checkbox" data-c="doorL"' + (d.L ? ' checked' : '') + (dis ? ' disabled' : '') + '> ' + esc(S('door_left')) + '</label>' +
        '<label class="a-check"><input type="checkbox" data-c="doorR"' + (d.R ? ' checked' : '') + (dis ? ' disabled' : '') + '> ' + esc(S('door_right')) + '</label></div>') + '</div>';
      return h + '</div>';
    }

    // ── Statistiques ───────────────────────────────────────────────
    statsHtml() {
      const body = this.railLayout('st', [
        { label: S('stats_cat_general'), icon: 'chart', page: () => this.statsGeneral() },
        { label: S('stats_cat_trips'), icon: 'route', page: () => this.statsTrips() },
        { label: S('stats_cat_charges'), icon: 'bolt', page: () => this.statsCharges() }
      ], 'st-pages');
      return '<div class="a-page st-page">' + body + '</div>';
    }
    statsSummary() {
      const st = state.stats;
      const since = st.period ? Date.now() - st.period * 86400000 : 0;
      const trips = st.enabled ? st.trips.filter((t) => t.start >= since) : [];
      const charges = st.enabled ? st.charges.filter((c) => c.start >= since) : [];
      const price = (c) => (c.fixedPrice != null ? c.fixedPrice : c.type === 'DC' ? st.priceDc : st.priceAc);
      const sum = (arr, f) => arr.reduce((a, x) => a + f(x), 0);
      const km = sum(trips, (t) => t.km), kwh = sum(trips, (t) => t.kwh), regen = sum(trips, (t) => t.regen);
      const hours = sum(trips, (t) => (t.end - t.start) / 3600000);
      const charged = sum(charges, (c) => c.kwh), chargeCost = sum(charges, (c) => c.kwh * price(c));
      // Le prix d'un trajet suit le prix moyen de l'énergie réellement rechargée sur la période.
      const avgPrice = charged > 0 ? chargeCost / charged : st.priceAc;
      const driving = kwh * avgPrice;
      return {
        trips, charges, price,
        km, kwh, regen, charged, chargeCost, avgPrice: charged > 0 ? avgPrice : null, driving,
        cons: km > 0 ? kwh / km * 100 : null,     // sur les totaux, pas la moyenne des moyennes
        speed: hours > 0 ? km / hours : null,
        per100: km > 0 ? driving / km * 100 : null,
        longest: trips.reduce((m, t) => Math.max(m, t.km), 0),
        ac: charges.filter((c) => c.type === 'AC').length, dc: charges.filter((c) => c.type === 'DC').length
      };
    }
    num(v, d) { return v == null ? '—' : v.toLocaleString(appLang() === 'en' ? 'en-GB' : appLang(), { minimumFractionDigits: d, maximumFractionDigits: d }); }
    statsUnit() { return clMiles() ? 'mi' : 'km'; }
    statsDistance(km) {
      const distance = km / (clMiles() ? MI_KM : 1);
      return this.num(distance, distance < 100 ? 1 : 0) + ' ' + this.statsUnit();
    }
    statsSpeed(kmh) { return Math.trunc(kmh / (clMiles() ? MI_KM : 1)) + (clMiles() ? ' mph' : ' km/h'); }
    statsPerDistance(value) { return value * (clMiles() ? MI_KM : 1); }
    statsConsumption(value, approximate) {
      return (approximate ? '≈ ' : '') + this.num(this.statsPerDistance(value), approximate ? 0 : 1) + ' kWh/100 ' + this.statsUnit();
    }
    statsPager(kind, shown, total) {
      if (shown >= total) return '';
      return '<div class="a-row st-pager"><span class="lbl">' + esc(S('stats_shown_' + kind, shown, total)) + '</span>' +
        '<button class="st-chip" data-a="stMore" data-v="' + kind + '">' + esc(S('stats_show_more_fmt', Math.min(ST_PAGE_SIZE, total - shown))) + '</button>' +
        '<button class="st-chip" data-a="stAll" data-v="' + kind + '">' + esc(S('stats_show_all')) + '</button></div>';
    }
    money(v) { return v == null ? '—' : this.num(v, 2) + ' ' + state.stats.currency; }
    tiles(list) {
      return '<div class="st-tiles">' + list.map(([k, v]) => '<div class="st-tile"><small>' + esc(k) + '</small><b>' + esc(v) + '</b></div>').join('') + '</div>';
    }
    periodRow() {
      const p = state.stats.period;
      return '<div class="st-chips"><button class="st-chip' + (p ? ' on' : '') + '" data-a="stPeriod" data-v="30">' + esc(S('stats_period_short', 30)) + '</button>' +
        '<button class="st-chip' + (!p ? ' on' : '') + '" data-a="stPeriod" data-v="0">' + esc(S('stats_period_all')) + '</button></div>';
    }
    statsGeneral() {
      const st = state.stats, s = this.statsSummary();
      let h = '<div class="a-card" data-hl="st-enable"><div class="a-row"><span class="lbl"><span class="st-title">' + esc(S('stats_enable_label')) + '</span><small>' + esc(S('stats_enable_desc')) + '</small></span>' + sw(st.enabled, 'stEnable') + '</div>' +
        (st.enabled ? '' : '<div class="a-desc">' + esc(S('stats_disabled_note')) + '</div>') + '</div>';
      if (!st.enabled) return h;
      const kwh = (v) => this.num(v, 1) + ' kWh';
      h += '<div class="a-card" data-hl="st-summary"><div class="st-title">' + esc(S('stats_summary_title')) + '</div>' + this.periodRow() + this.tiles([
        [S('stats_tile_distance'), this.statsDistance(s.km)],
        [S('stats_tile_consumption'), s.cons != null ? this.statsConsumption(s.cons) : '—'],
        [S('stats_tile_speed'), s.speed != null ? this.statsSpeed(s.speed) : '—'],
        [S('stats_tile_energy'), kwh(s.kwh)], [S('stats_tile_regen'), kwh(s.regen)], [S('stats_tile_charged'), kwh(s.charged)],
        [S('stats_tile_cost'), this.money(s.driving)], [S('stats_tile_cost_per100', this.statsUnit()), this.money(s.per100 == null ? null : this.statsPerDistance(s.per100))]
      ]) + '</div>';
      // Batterie : menu des trois MG4. En changer recalcule les recharges enregistrées.
      h += '<div class="a-card" data-hl="st-battery"><div class="st-title">' + esc(S('stats_battery_title')) + '</div><label class="a-row"><span class="lbl">' + esc(S('stats_battery_label')) + '</span>' +
        '<select class="a-select" data-c="stBattery">' + Object.keys(BATTERIES).map((n) =>
          '<option value="' + n + '"' + (+n === st.battery ? ' selected' : '') + '>' + esc(S('stats_battery_option', +n, this.num(BATTERIES[n], 1), +n === 51 ? 'LFP' : 'NMC')) + '</option>').join('') + '</select></label>' +
        // État de santé : − et + par 0,5 %, maintenus pour aller vite (StatsFragment.bindStateOfHealth).
        '<div class="a-row" data-hl="st-soh"><span class="lbl">' + esc(S('stats_soh_label')) + '</span>' +
          '<button class="mw-step" data-a="stSoh" data-v="-1" data-rep aria-label="' + esc(S('stats_soh_less')) + '">' + MW.minus + '</button>' +
          '<b class="st-soh">' + esc(S('stats_soh_value', this.num(st.soh, 1))) + '</b>' +
          '<button class="mw-step" data-a="stSoh" data-v="1" data-rep aria-label="' + esc(S('stats_soh_more')) + '">' + MW.plus + '</button></div>' +
        '<div class="a-desc st-soh-eff">' + esc(S('stats_soh_effective', this.num(capacityKwh(st.battery, st.soh), 1), this.num(BATTERIES[st.battery], 1), this.num(st.soh, 1))) + '</div>' +
        '<div class="a-desc">' + esc(S('stats_battery_note')) + '</div></div>';
      const field = (label, id, value, attrs, disabled = false) =>
        '<label class="a-row st-field' + (disabled ? ' dim' : '') + '"><span class="lbl">' + esc(label) + '</span><input class="a-input num" ' +
        attrs + ' data-c="' + id + '" data-fid="' + id + '" value="' + esc(value) + '"' + (disabled ? ' disabled' : '') + '></label>';
      const priceAttrs = 'type="number" step="0.001" min="0"';
      h += '<div class="a-card" data-hl="st-price"><div class="st-title">' + esc(S('stats_price_title')) + '</div>' +
        field(S('stats_currency'), 'stCurrency', st.currency, 'type="text" maxlength="3"') +
        field(S('stats_price_ac'), 'stPriceAc', st.priceAc, priceAttrs) + field(S('stats_price_dc'), 'stPriceDc', st.priceDc, priceAttrs) +
        '<div class="a-desc">' + esc(S('stats_price_note')) + '</div></div>';
      // Petits trajets : la distance minimale est grisée tant que le filtre est coupé.
      h += '<div class="a-card" data-hl="st-skip"><div class="st-title">' + esc(S('stats_cat_trips')) + '</div><div class="a-row"><span class="lbl">' + esc(S('stats_skip_short_label')) + '</span>' + sw(st.skipShort, 'stSkipShort') + '</div>' +
        field(S('stats_min_trip_label', this.statsUnit()), 'stMinTrip', +(st.minTrip / (clMiles() ? MI_KM : 1)).toFixed(2), 'type="number" step="0.1"', !st.skipShort) +
        '<div class="a-desc">' + esc(S('stats_skip_short_note')) + '</div></div>';
      const ret = [[30, 'stats_retention_30d'], [90, 'stats_retention_3m'], [182, 'stats_retention_6m'], [365, 'stats_retention_1y']];
      h += '<div class="a-card" data-hl="st-retention"><div class="st-title">' + esc(S('stats_retention_title')) + '</div><div class="st-chips">' +
        ret.map(([d, k]) => '<button class="st-chip' + (st.retention === d ? ' on' : '') + '" data-a="stRetention" data-v="' + d + '">' + esc(S(k)) + '</button>').join('') + '</div>' +
        '<div class="a-desc">' + esc(S('stats_retention_note')) + '</div>' +
        '<div class="a-row"><span class="lbl">' + esc(S('stats_history_size', st.trips.length, st.charges.length, Math.max(1, Math.round((st.trips.length * 380 + st.charges.length * 300) / 1024)))) + '</span>' +
        '<button class="b primary" data-a="stExport" data-hl="st-export">' + esc(S('stats_export')) + '</button>' +
        '<button class="b danger" data-a="stClear">' + esc(S('stats_clear')) + '</button></div></div>';
      return h;
    }
    dateLine(a, b) {
      const loc = appLang() === 'en' ? 'en-GB' : appLang();
      const d = new Intl.DateTimeFormat(loc, { weekday: 'short', day: '2-digit', month: '2-digit' }).format(a);
      const t = (x) => new Intl.DateTimeFormat(loc, { hour: '2-digit', minute: '2-digit' }).format(x);
      return d + ' · ' + t(a) + ' → ' + t(b);
    }
    // Comme StatsFragment.duration() : minutes tronquées, « 6 h 40 » dès une heure, sinon « 36 min ».
    dur(ms) { const m = Math.floor(ms / 60000); return m >= 60 ? Math.floor(m / 60) + ' h ' + String(m % 60).padStart(2, '0') : m + ' min'; }
    statsRow(kind, index, open, date, meta, value, secondary, badge = '') {
      const id = kind[0] + index;
      return '<button type="button" class="st-row" data-a="stOpen" data-v="' + id + '" data-fid="st-' + id +
        '" data-hl="st-' + kind + '-row" aria-expanded="' + open + '"><span class="st-l"><span class="st-date">' +
        '<span>' + esc(date) + '</span>' + badge + '</span><small>' + esc(meta) + '</small></span>' +
        '<span class="st-r"><b>' + esc(value) + '</b><small>' + esc(secondary) + '</small></span></button>';
    }
    statsSplit(t, color) {
      const profiles = new Map();
      const segment = (g) => {
        profiles.set(g.pid, (profiles.get(g.pid) || 0) + g.km);
        return '<span style="flex:' + g.km + ';background:' + color(g.pid) + '"></span>';
      };
      const bar = t.segs.map(segment).join('');
      const rows = Array.from(profiles, ([id, km]) =>
        '<div class="st-splitrow"><span class="st-dot" style="--pc:' + color(id) + '"></span><span>' + esc(profName(id)) +
        '</span><b>' + esc(this.statsDistance(km)) + '</b></div>').join('');
      const order = t.segs.map((g) => profName(g.pid) + ' ' + this.statsDistance(g.km)).join(' → ');
      return '<div class="st-split" data-hl="st-split"><div>' + esc(S('stats_split_title')) + '</div>' +
        '<div class="st-track" aria-hidden="true">' + bar + '</div>' + rows +
        '<div class="st-split-order">' + esc(S('stats_split_order', order)) + '</div></div>';
    }
    /**
     * Trajets 2.7.0 : rangée « Profil » (#206, la part de chaque trajet), pastille du profil ou
     * « Mixte », répartition et graphique de consommation dans le détail déplié.
     */
    statsTrips() {
      const s = this.statsSummary(), u = this.ui, st = state.stats;
      const pid = u.stProf && state.profiles.some((p) => p.id === u.stProf) ? u.stProf : null;
      const part = (t) => { if (!pid) return t.km; const x = (t.segs || []).filter((g) => g.pid === pid).reduce((a, g) => a + g.km, 0); return x; };
      const list = s.trips.map((t, i) => ({ t, i, km: part(t) })).filter((x) => x.km > 0);
      const km = list.reduce((a, x) => a + x.km, 0), kmAll = s.trips.reduce((a, t) => a + t.km, 0) || 1;
      const color = (id) => { const i = state.profiles.findIndex((p) => p.id === id); return ['#A6C8FF', '#7FD4A8', '#F7C873', '#E9A0D8', '#9FD6E8', '#F29E8E'][i % 6] || '#A6C8FF'; };
      const seen = new Set(); s.trips.forEach((t) => (t.segs || []).forEach((g) => { if (g.pid) seen.add(g.pid); }));
      const used = state.profiles.filter((p) => seen.has(p.id));
      const chips = used.length ? '<div class="st-chips st-prof" data-sk="st-profile" data-hl="st-profile"><span class="st-cap">' + esc(S('stats_filter_profile')) + '</span>' +
        [{ id: '', name: S('stats_filter_all') }].concat(used).map((p) => '<button class="st-chip' + ((pid || '') === p.id ? ' on' : '') + '" data-a="stProf" data-v="' + p.id + '">' + esc(p.name) + '</button>').join('') + '</div>' : '';
      let h = '<div class="a-card" data-hl="st-trips"><div class="st-title">' + esc(S('stats_cat_trips')) + '</div>' + this.periodRow() + chips + this.tiles([
        [S('stats_tile_trips'), String(list.length)], [S('stats_tile_distance'), this.statsDistance(km)],
        [S('stats_tile_longest'), this.statsDistance(list.reduce((a, x) => Math.max(a, x.km), 0))], [S('stats_tile_cost'), this.money(s.driving * km / kmAll)]
      ]) + '</div><div class="a-card st-list">';
      if (!list.length) return h + '<div class="st-empty">' + esc(S('stats_no_trip')) + '</div></div>';
      const shown = u.stTripsShown ?? ST_PAGE_SIZE;
      list.slice(0, shown).forEach(({ t, i, km: kp }) => {
        const cons = this.statsConsumption(t.kwh / t.km * 100, t.short);
        const open = u.statsOpen === 't' + i;
        const ids = Array.from(new Set((t.segs || []).map((g) => g.pid)));
        const pill = ids.length > 1 ? '<span class="st-pill mixed">' + esc(S('stats_trip_mixed')) + '</span>'
          : ids.length ? '<span class="st-pill" style="--pc:' + color(ids[0]) + '">' + esc(profName(ids[0])) + '</span>' : '';
        const dist = pid && kp < t.km ? S('stats_portion', this.statsDistance(kp), this.statsDistance(t.km)) : this.statsDistance(t.km);
        h += this.statsRow('trip', i, open, this.dateLine(t.start, t.end), this.dur(t.end - t.start) + ' · ' + dist,
          cons, this.statsSpeed(t.speed) + ' · ' + this.num(t.kwh, 1) + ' kWh', pill);
        if (open) {
          // Sans compteurs d'énergie (hors SWI132/133), l'énergie est calculée d'après la tension et
          // le courant de la batterie, et la répartition vient du compteur d'origine, au kWh entier.
          const whole = (x) => (x < 1 ? '< 1 kWh' : '≈ ' + Math.round(x) + ' kWh');
          const aux = Math.floor(t.climate + t.acc);
          const energy = caps().counters
            ? [[S('stats_detail_motor'), this.num(t.motor, 1) + ' kWh'], [S('stats_detail_climate'), this.num(t.climate, 1) + ' kWh'], [S('stats_detail_accessories'), this.num(t.acc, 1) + ' kWh']]
            : [[S('stats_detail_origin'), S('stats_detail_origin_integrated')], [S('stats_detail_motor'), whole(Math.floor(t.kwh - aux))], [S('stats_detail_auxiliary'), whole(aux)]];
          if (ids.length > 1) h += this.statsSplit(t, color);
          h += this.tripCurve(t);
          h += this.detailBox(energy.concat([
            [S('stats_detail_regen'), '− ' + this.num(t.regen, 1) + ' kWh'],
            [S('stats_detail_consumption'), t.short ? S('stats_detail_consumption_short') : cons],
            [S('stats_detail_battery'), t.soc[0] + ' % → ' + t.soc[1] + ' %'], [S('stats_detail_temp'), this.num(t.temp, 1) + ' °C']
          ]));
        }
      });
      return h + this.statsPager('trips', shown, list.length) + '</div>';
    }
    /**
     * Graphique d'un trajet (TripCurveView) : une barre par tronçon, largeur choisie à l'affichage
     * (120 barres au plus, jamais moins de 200 m), couleur selon la consommation, récupération sous
     * zéro ; Vitesse et Dénivelé ajoutent chacun une bande dessous. Trajet d'exemple tiré au hasard
     * à partir de sa graine.
     */
    tripCurve(t) {
      let seed = t.seed || 1;
      const rnd = () => { seed = (seed * 16807) % 2147483647; return seed / 2147483647; };
      const n = Math.max(3, Math.min(120, Math.floor(t.km / 0.2))), avg = t.kwh / t.km * 100;
      const bars = [], speed = [], alt = [];
      const nominalSpeed = t.speed || 30;
      let a = 80 + rnd() * 60, v = nominalSpeed;
      for (let i = 0; i < n; i++) {
        v = clamp(v + (rnd() - 0.5) * 12, 15, 130); a = clamp(a + (rnd() - 0.48) * 4, 20, 400);
        const slope = i ? alt[i - 1] - a : 0;
        bars.push(rnd() < 0.07 ? -Math.round((2 + rnd() * 6) * 10) / 10 : Math.round((avg * (0.6 + v / nominalSpeed * 0.4) - slope * 1.2 + (rnd() - 0.5) * 4) * 10) / 10);
        speed.push(v); alt.push(a);
      }
      const bands = state.stats.bands || {};
      // 1920 − menu (184) − deux marges de page et de liste (14 + 14) − marges du graphique (12).
      const width = 1656, left = 66, right = width - 6, top = 7, mainHeight = 120;
      const bandHeight = 40, bandGap = 12, axisHeight = 18;
      const bw = (right - left) / n;
      const miles = clMiles(), unit = this.statsUnit();
      const speedFactor = miles ? 1 / MI_KM : 1;
      const speedValues = speed.map((v) => v * speedFactor);
      const speedMax = Math.ceil(Math.max(...speedValues));
      const altMin = Math.floor(Math.min(...alt)), altMax = Math.ceil(Math.max(...alt));
      const altFloor = Math.min(altMin, Math.floor((altMin + altMax - 10) / 2));
      const altCeiling = Math.max(altMax, altFloor + 10);
      const colors = { eco: 'var(--dash-eco)', normal: 'var(--dash-accent)', high: 'var(--dash-warn)',
        regen: 'color-mix(in srgb, var(--dash-eco) 65%, black)', speed: 'var(--text-secondary)', elev: '#9B7FD4' };
      const shown = [];
      if (bands.speed) shown.push([speedValues, 0, Math.max(miles ? 20 : 30, speedMax), speedMax, colors.speed, miles ? 'mph' : 'km/h']);
      if (bands.elev) shown.push([alt, altFloor, altCeiling, altMax, colors.elev, 'm']);
      const height = top + mainHeight + shown.length * (bandHeight + bandGap) + axisHeight;
      const quantities = bars.map((v) => this.statsPerDistance(v));
      const max = Math.min(this.statsPerDistance(80), Math.max(this.statsPerDistance(35), Math.ceil(Math.max(...quantities) / 5) * 5));
      const min = Math.max(this.statsPerDistance(-60), Math.min(this.statsPerDistance(-20), Math.floor(Math.min(...quantities) / 5) * 5));
      const y = (v) => top + mainHeight * (max - clamp(v, min, max)) / (max - min);
      const axisLabel = (x, y, value, anchor = 'end') => '<text x="' + x + '" y="' + y + '" text-anchor="' + anchor + '">' + esc(value) + '</text>';
      const line = (y, paint, style = '') => '<line x1="' + left + '" x2="' + right + '" y1="' + y + '" y2="' + y + '" stroke="' + paint + '"' + style + '/>';
      const levels = new Set([min, 0, ...(miles ? [15, 30, 45] : [10, 20, 30]), max]);
      let svg = '<svg viewBox="0 0 ' + width + ' ' + height + '" height="' + height + '" preserveAspectRatio="none" class="st-curve" aria-hidden="true">';
      for (const level of levels) {
        if (level < min || level > max) continue;
        const yy = y(level);
        svg += line(yy, 'var(--dash-border)', level ? ' opacity=".55"' : '') + axisLabel(left - 6, yy + 4, Math.round(level));
      }
      const zero = y(0);
      bars.forEach((v, i) => {
        const yy = y(quantities[i]);
        const fill = v < 0 ? colors.regen : v < 14 ? colors.eco : v <= 22 ? colors.normal : colors.high;
        svg += '<rect x="' + (left + i * bw + 0.75).toFixed(2) + '" y="' + Math.min(yy, zero).toFixed(2) +
          '" width="' + (bw - 1.5).toFixed(2) + '" height="' + Math.max(1, Math.abs(yy - zero)).toFixed(2) + '" rx="1.5" fill="' + fill + '"/>';
      });
      let bottom = top + mainHeight;
      for (const [values, low, high, peak, color, suffix] of shown) {
        const start = bottom + bandGap;
        bottom = start + bandHeight;
        const bandY = (v) => bottom - bandHeight * (v - low) / (high - low);
        const points = values.map((v, i) => (left + (i + 0.5) * bw).toFixed(2) + ',' + bandY(v).toFixed(2)).join(' ');
        svg += line(bandY(peak), color, ' stroke-dasharray="4 4" opacity=".55"') +
          '<polygon points="' + (left + bw / 2) + ',' + bottom + ' ' + points + ' ' + (right - bw / 2) + ',' + bottom + '" fill="' + color + '" opacity=".14"/>' +
          '<polyline points="' + points + '" fill="none" stroke="' + color + '" stroke-width="1.5"/>' +
          axisLabel(left - 6, start + 4, high + ' ' + suffix) + axisLabel(left - 6, bottom, low);
      }
      const total = t.km * speedFactor;
      const graduation = [1, 2, 5, 10, 20, 50, 100, 200].find((step) => total / step <= 6) || 500;
      for (let distance = 0; distance <= total + 0.01; distance += graduation) {
        const x = left + (right - left) * distance / total;
        svg += axisLabel(clamp(x, left + 22, right - 22), height - 4, distance + ' ' + unit, 'middle');
      }
      svg += '</svg>';
      let up = 0, down = 0; for (let i = 1; i < alt.length; i++) { const d = alt[i] - alt[i - 1]; if (d > 0) up += d; else down -= d; }
      const btn = (b, key) => '<button class="st-chip' + (bands[b] ? ' on' : '') + '" data-a="stBand" data-v="' + b + '" aria-pressed="' + !!bands[b] + '">' + esc(S(key)) + '</button>';
      const ecoLimit = Math.round(this.statsPerDistance(14)), normalLimit = Math.round(this.statsPerDistance(22));
      const legend = [['< ' + ecoLimit, colors.eco], [ecoLimit + '–' + normalLimit, colors.normal],
        ['> ' + normalLimit + ' kWh/100 ' + unit, colors.high], [S('stats_curve_legend_regen'), colors.regen]];
      if (bands.speed) legend.push([S('stats_curve_legend_speed'), colors.speed]);
      if (bands.elev) legend.push([S('stats_curve_legend_altitude'), colors.elev]);
      const summary = S('stats_curve_summary', this.num(this.statsPerDistance(avg), 1), this.num(Math.max(...quantities), 0)) + ' ' + unit;
      return '<div class="st-graph" data-hl="st-curve"><div class="st-graph-head"><div><div>' + esc(S('stats_curve_title')) + '</div><small>' +
        esc(summary) + '</small></div>' + btn('speed', 'stats_curve_speed') + btn('elev', 'stats_curve_elevation') + '</div>' + svg +
        '<div class="st-legend">' + legend.map(([label, color]) => '<span><i style="--pc:' + color + '"></i>' + esc(label) + '</span>').join('') + '</div>' +
        (bands.elev ? '<div class="st-elevation">' + esc(S('stats_curve_elevation_value', S('stats_curve_elevation'), Math.round(up), Math.round(down))) + '</div>' : '') + '</div>';
    }
    /** Export (ExportDialog) : la maquette annonce les fichiers écrits, sans rien télécharger. */
    exportGo() {
      const d = this.ui.dialog; if (!d) return;
      const where = d.dest === 'usb' ? L('Clé USB', 'USB drive') + '/MG4Control' : d.dest === 'other' ? L('dossier choisi', 'chosen folder') : 'Download/MG4Control';
      const stamp = new Date().toISOString().slice(0, 10).replace(/-/g, '');
      // Automatisations : une seule (Partager, ou une seule cochée) → fichier à son nom (CustomRulesPage.nomFichier).
      const rl = state.rules.list, chosen = d.what !== 'rules' ? [] : d.share ? rl.filter((r) => r.id === d.share) : d.all === false ? rl.filter((r) => d.picked.includes(r.id)) : rl;
      if (d.what === 'rules' && !chosen.length) return this.toast(S('rule_export_none_selected'));
      const slug = (n) => 'mg4control-automatisation-' + (n.normalize('NFD').replace(/\p{M}+/gu, '').toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 40).replace(/-+$/, '') || '1') + '.json';
      const files = d.what === 'rules' ? [chosen.length === 1 ? slug(chosen[0].name) : 'mg4control-automatisations.json'] : d.what === 'backup' ? ['mg4control-reglages.json'] : ['trips', 'charges', 'trip_segments'].map((n) => 'mg4control_' + n + '_' + stamp + '.csv');
      this.ui.dialog = null;
      if (d.what === 'backup') {
        state.backupAt = new Intl.DateTimeFormat(clLoc(), { dateStyle: 'short', timeStyle: 'short' }).format(new Date());
        state.backupStats = !!d.stats;
        commit();
        return this.toast(S('backup_export_done') + ' · ' + where + ' : ' + files[0], 4200);
      }
      this.toast(d.what === 'rules' ? (chosen.length === 1 ? S('rule_share_done_title') + ' · ' + where : S('rule_export_done', chosen.length, where)) + ' : ' + files[0] : S('stats_export_done') + ' · ' + where + ' : ' + files.join(', '), 4200);
    }
    statsCharges() {
      const s = this.statsSummary(), u = this.ui, st = state.stats;
      // Tant que la batterie n'a été ni choisie ni confirmée, l'onglet rappelle de la vérifier.
      const banner = !st.enabled || st.batteryConfirmed ? '' : '<div class="st-banner" data-hl="st-banner"><div class="a-row"><span class="lbl">' + esc(S('stats_battery_banner', st.battery + ' kWh')) + '</span>' +
        '<button class="b" data-a="stBatOk">' + esc(S('stats_battery_banner_ok')) + '</button>' +
        '<button class="b on warn" data-a="stBatChange">' + esc(S('stats_battery_banner_change')) + '</button></div></div>';
      let h = banner + '<div class="a-card" data-hl="st-charges"><div class="st-title">' + esc(S('stats_cat_charges')) + '</div>' + this.periodRow() + this.tiles([
        [S('stats_tile_charged'), this.num(s.charged, 1) + ' kWh'], [S('stats_tile_cost_total'), this.money(s.chargeCost)],
        [S('stats_tile_avg_price'), s.avgPrice != null ? this.num(s.avgPrice, 3) + ' ' + st.currency : '—'],
        [S('stats_tile_sessions'), s.charges.length + ' · ' + s.ac + ' AC / ' + s.dc + ' DC']
      ]) + '</div><div class="a-card st-list">';
      if (!s.charges.length) return h + '<div class="st-empty">' + esc(S('stats_no_charge')) + '</div></div>';
      const shown = u.stChargesShown ?? ST_PAGE_SIZE;
      s.charges.slice(0, shown).forEach((c) => {
        const i = st.charges.indexOf(c);
        const open = u.statsOpen === 'c' + i;
        const type = S(c.type === 'DC' ? 'stats_charge_dc' : c.type === 'AC' ? 'stats_charge_ac' : 'stats_charge_unknown');
        const date = this.dateLine(c.start, c.end) + (c.fixedPrice != null ? ' · ' + S('stats_tariff_fixed') : '');
        const duration = c.reconstructed && !c.timesKnown ? S('stats_charge_reconstructed') : this.dur(c.end - c.start);
        const power = c.powerMeasured || c.powerComputed;
        const soc = c.soc[0] + ' % → ' + c.soc[1] + ' %';
        const meta = [power ? this.num(power, 1) + ' kW' : '', soc, this.money(c.kwh * s.price(c))].filter(Boolean).join(' · ');
        h += this.statsRow('charge', i, open, date, type + ' · ' + duration, '+ ' + this.num(c.kwh, 1) + ' kWh', meta);
        if (open) {
          const pr = s.price(c);
          const tariff = this.num(pr, 3) + ' ' + st.currency + '/kWh · ' + (c.fixedPrice != null ? S('stats_tariff_instead', this.num(c.type === 'DC' ? st.priceDc : st.priceAc, 3)) : S('stats_tariff_default'));
          const lines = [], src = c.source || 'PERCENT';
          // D'où vient l'énergie (issue #156) ; pour une charge reconstituée au pourcentage, la
          // ligne « Origine » le dit déjà — et elle seule.
          if (!(c.reconstructed && src === 'PERCENT')) lines.push([S('stats_detail_energy_source'),
            S({ MEASURED: 'stats_energy_measured', MIXED: 'stats_energy_mixed', LEARNED: 'stats_energy_learned', PERCENT: 'stats_energy_percent' }[src]), 'st-energy-src']);
          else lines.push([S('stats_detail_origin'), S(c.timesKnown ? 'stats_detail_origin_completed' : 'stats_detail_origin_estimated')]);
          if (c.powerMeasured) lines.push([S('stats_detail_power_measured'), this.num(c.powerMeasured, 1) + ' kW']);
          else if (c.powerComputed) lines.push([S('stats_detail_power_computed'), this.num(c.powerComputed, 1) + ' kW']);
          lines.push([S('stats_detail_battery'), soc], [S('stats_detail_temp'), this.num(c.temp, 1) + ' °C'], [S('stats_detail_tariff'), tariff]);
          h += this.detailBox(lines, '<div class="st-charge-actions">' +
            (c.reconstructed ? '<button class="b primary" data-a="stComplete" data-v="' + i + '">' + esc(S('stats_complete_session')) + '</button>' : '') +
            '<button class="b" data-a="stFix" data-v="' + i + '">' + esc(S('stats_fix_tariff')) + '</button></div>');
        }
      });
      return h + this.statsPager('charges', shown, s.charges.length) + '</div>';
    }
    detailBox(lines, extra) {
      return '<div class="st-detail">' + lines.map(([k, v, hl]) => '<div class="st-detail-line"' + (hl ? ' data-hl="' + hl + '"' : '') +
        '><span>' + esc(k) + '</span><b>' + esc(v) + '</b></div>').join('') + (extra || '') + '</div>';
    }

    // ── Overlays ───────────────────────────────────────────────────────────
    // Présentation de la 2.6.8 : deux pop-ups plein cadre (sélecteur de profils, HVAC) et trois
    // bandeaux en bas de l'écran (confirmation, mise à jour, extinction). Dimensions reprises de
    // overlay_*.xml : la carte de base (1108 × 392 dp) occupe ici la même part d'écran que sur la
    // voiture, où l'application l'agrandit d'un bloc (OverlayKit).
    /**
     * Sélecteur de profils. Sans argument : tous les profils (raccourci volant, API).
     * Avec `subset` (conflit Bluetooth) : seuls les profils des téléphones connectés, et
     * `onAuto` (application du 1er) si personne ne choisit avant la fin du décompte.
     */
    openPicker(subset, onAuto) {
      this.closeOverlay();
      this.ui.overlay = { type: 'picker', left: popupDelay(), subset: subset || null, onAuto: onAuto || null, focus: { r: 0, c: 0 } };
      // Ouverture sur le profil actif (ProfilePicker.carteDeDepart), sauf en conflit Bluetooth :
      // le délai y applique la première carte.
      if (!subset) this.ui.overlay.focus.c = Math.max(0, this.pickerList().findIndex((p) => p.id === state.activeProfileId));
      this.startCountdown(() => { const o = this.ui.overlay; this.closeOverlay(); if (o && o.onAuto) o.onAuto(); });
      this.render();
    }
    pickerList() { const o = this.ui.overlay; return o.subset ? state.profiles.filter((p) => o.subset.includes(p.id)) : state.profiles; }
    /** Lignes du joystick, comme dans l'application : les cartes, puis préréglages et actions, puis le curseur. */
    pickerRows() {
      const k = caps(), rows = [];
      const ids = this.pickerList().map((p) => 'p:' + p.id);
      if (ids.length) rows.push(ids);
      rows.push((k.bri ? ['bri:15', 'bri:50', 'bri:100'] : []).concat(['open'], k.known ? ['keeper'] : [], k.power ? ['power'] : []));
      if (k.bri) rows.push(['slider']);
      return rows;
    }
    /** Joystick droit dans le sélecteur : sans rebouclage ; en changeant de ligne, la cellule la plus proche à l'écran. */
    navigate(dir) {
      const o = this.ui.overlay; if (!o || o.type !== 'picker') return;
      const rows = this.pickerRows();
      let r = clamp(o.focus.r, 0, rows.length - 1), c = clamp(o.focus.c, 0, rows[r].length - 1);
      const cell = rows[r][c];
      if (dir === 'ok') {
        if (cell !== 'slider') { const el = this.app.querySelector('[data-cell="' + cell + '"]'); if (el) el.click(); }
        return;
      }
      if (cell === 'slider' && (dir === 'left' || dir === 'right')) {
        car().brightness = clamp(car().brightness + (dir === 'left' ? -5 : 5), 5, 100);
      } else if (dir === 'left' || dir === 'right') {
        c = clamp(c + (dir === 'left' ? -1 : 1), 0, rows[r].length - 1);
      } else {
        const nr = clamp(r + (dir === 'up' ? -1 : 1), 0, rows.length - 1);
        if (nr !== r) {
          const mid = (id) => { const el = this.app.querySelector('[data-cell="' + id + '"]'); if (!el) return 0; const b = el.getBoundingClientRect(); return b.left + b.width / 2; };
          const x = mid(cell);
          let best = 0, bd = Infinity;
          rows[nr].forEach((id, i) => { const d = Math.abs(mid(id) - x); if (d < bd) { bd = d; best = i; } });
          r = nr; c = best;
        }
      }
      o.focus = { r, c }; o.left = popupDelay();
      commit();
    }
    /**
     * Pop-up HVAC (HvacPopupOverlay) : le joystick n'y déplace aucun focus, chaque direction agit
     * et le clic central bascule la ventilation AUTO. Tout le reste est tactile. Ouvert et refermé
     * par le même raccourci ; se referme seul, sans action, après le délai réglé (Réglages › Interface).
     */
    openHvacPopup() {
      if (!caps().clim) return hud(L('Pop-up HVAC indisponible sur ce firmware', 'HVAC pop-up unavailable on this firmware'));
      this.closeOverlay();
      this.ui.overlay = { type: 'hvac', left: popupDelay(), total: popupDelay(), flash: null, vol: null };
      this.startCountdown(() => this.closeOverlay());
      this.render();
    }
    toggleHvacPopup() {
      const o = this.ui.overlay;
      if (o && o.type === 'hvac') return this.closeOverlay();
      this.openHvacPopup();
    }
    /** Pop-up de charge : pas de décompte, il reste jusqu'à la croix, au READY ou au débranchement. */
    openChargePopup() {
      clearInterval(this._cd);
      this.ui.overlay = { type: 'charge', editor: null, hint: null, hintPct: null };
      this.render();
    }
    /** Le raccourci le rouvre ou le referme ; option coupée, il dit où l'activer. */
    toggleChargePopup() {
      const o = this.ui.overlay;
      if (o && o.type === 'charge') return this.closeOverlay();
      if (!state.settings.chargePopup) return this.toast(S('charge_popup_disabled'), 3400);
      // Ouvrable sans charge depuis la 2.7.1 : niveau, autonomie, verrou de la prise, courant AC.
      this.openChargePopup();
    }
    /** Pop-up Pression des pneus (raccourci id 55) : sans minuterie, l'utilisateur le referme. */
    toggleTyrePopup() {
      const o = this.ui.overlay;
      if (o && o.type === 'tyre') return this.closeOverlay();
      this.closeOverlay(); this.ui.overlay = { type: 'tyre' }; this.render();
    }
    tyrePopupHtml() {
      const c = car(), u = tyreUnit();
      const units = '<div class="ov-seg typ-units">' + Object.entries(TYRE_UNITS).map(([k, lab]) => '<button' + (k === u ? ' class="on"' : '') + ' data-a="tyUnit" data-v="' + k + '">' + lab + '</button>').join('') + '</div>';
      const card = (w, pos) => {
        const [p, t, st] = c.tyres[w], a = tyreAlert(w);
        const label = a === 'none' ? S('tyre_state_none') : a === 'ok' ? S('tyre_state_normal') : a === 'alert' ? S('tyre_state_alert', st) : S('tyre_state_code', st);
        const ico = a === 'ok' ? '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M3,12 a9,9 0 1,0 18,0 a9,9 0 1,0 -18,0 M8,12.2 L11,15 L16.2,9.6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>' :
          a === 'alert' ? MW.warning : a === 'six' ? MW.info : MW.question;
        return '<div class="typ-card ' + pos + (a === 'alert' ? ' al' : '') + '"><small>' + esc(S(WIN_KEY[w])) + '</small><div class="typ-row"><span class="typ-v"><b>' + esc(tyreFmt(p, u)) + '</b><span>' +
          esc(TYRE_UNITS[u]) + '</span></span><em>' + (t == null ? '–' : t) + ' °C</em></div><div class="typ-st ' + a + '">' + ico + '<span>' + esc(label) + '</span></div></div>';
      };
      // La voiture de TyreCarView, dans sa boîte 200 × 400 : les roues ont la couleur de leur état.
      const pal = TYRE_PAL_POPUP, wheel = (w) => ({ alert: 'var(--dash-warn)', ok: 'var(--dash-eco)' }[tyreAlert(w)] || 'var(--dash-text-lo)');
      const svg = '<svg class="typ-car" viewBox="0 0 200 400" aria-hidden="true">' +
        [['FL', 14, 62], ['FR', 156, 62], ['RL', 14, 266], ['RR', 156, 266]].map(([w, x, y]) => '<rect x="' + x + '" y="' + y + '" width="30" height="72" rx="10" style="fill:' + wheel(w) + '"/>').join('') +
        '<rect x="32" y="14" width="136" height="372" rx="58" fill="' + pal.body + '" stroke="' + pal.line + '" stroke-width="4"/>' +
        '<path d="M50 118 Q100 92 150 118 L142 168 Q100 156 58 168 Z" fill="' + pal.win + '"/><rect x="58" y="176" width="84" height="120" rx="14" fill="' + pal.roof + '"/>' +
        '<path d="M60 304 Q100 312 140 304 L148 340 Q100 356 52 340 Z" fill="' + pal.win + '"/></svg>';
      return '<div class="a-scrim" data-a="tyBg"><div class="ov-card typ" data-hl="tyre-popup"><div class="ov-head">' + MW.target + '<div class="ov-title">' + esc(S('tyre_popup_title')) + '</div>' + units +
        '<button class="ov-x" data-a="tyClose" aria-label="' + esc(S('nav_close')) + '">' + MW.close + '</button></div>' +
        '<div class="typ-body">' + card('FL', 'fl') + svg + card('FR', 'fr') + card('RL', 'rl') + card('RR', 'rr') + '</div>' +
        this.tyreNoteHtml() + '</div></div>';
    }
    /**
     * Le bas de la fenêtre (TyrePopupOverlay.peindrePied) : une seule phrase, la plus importante — un pneu
     * en alerte, un essieu, un code 6 seul, un pneu sans valeur —, avec les pneus concernés ; sinon le
     * rappel sur la pression à chaud.
     */
    tyreNoteHtml() {
      const why = (w) => { const a = tyreAlert(w); return a === 'alert' && car().tyres[w][2] === 6 ? 'axle' : a; };
      const k = ['alert', 'axle', 'six', 'none'].find((x) => TYRES.some((w) => why(w) === x));
      if (!k) return '<div class="typ-hint">' + esc(S('tyre_popup_hint')) + '</div>';
      const al = k === 'alert' || k === 'axle';
      return '<div class="typ-hint msg' + (al ? ' al' : '') + '">' + (al ? MW.warning : k === 'six' ? MW.info : MW.question) + '<span>' +
        esc(TYRES.filter((w) => why(w) === k).map((w) => S(WIN_KEY[w])).join(', ') + ' · ' + S({ alert: 'tyre_why_alert', axle: 'tyre_why_axle', six: 'tyre_why_lone_six', none: 'tyre_why_none' }[k])) + '</span></div>';
    }
    /** En-tête du pop-up de charge : verrou de la prise, puis marche / arrêt (variante A). */
    cgButtons(ch) {
      const c = car();
      let h = '<button class="cgp-btn" data-a="cgLock" data-hl="cg-lock">' + esc(S(c.portLock === 1 ? 'charge_port_unlock' : 'charge_port_lock')) + '</button>';
      if (ch) h += '<button class="cgp-btn p" data-a="cgCtl" data-hl="cg-control">' + esc(S(ch.stopped || ch.done ? 'charge_control_start' : 'charge_control_stop')) + '</button>';
      return h;
    }
    /** Courant de charge AC (#215, variante A) : quatre crans sous la limite ; en DC, grisés. */
    cgCurrent(ch) {
      const c = car(), ac = !ch || ch.type === 'AC';
      return '<div class="cgp-cur" data-hl="cg-current"><small>' + esc(S(ac ? 'charge_popup_current' : 'charge_popup_current_ac_only')) + '</small><div class="ov-seg">' +
        [[1, '6 A'], [2, '8 A'], [3, '16 A'], [4, S('charge_current_max')]].map(([v, t]) => '<button' + (c.acCurrent === v ? ' class="on"' : '') + (ac ? '' : ' disabled') +
          ' data-a="cgCurrent" data-v="' + v + '">' + esc(t) + '</button>').join('') + '</div></div>';
    }
    /** Sans charge suivie : niveau, autonomie, prise débranchée, un message à la place de la courbe. */
    chargeIdleHtml() {
      const c = car(), st = state.stats;
      const head = '<div class="ov-head">' + MW.bolt + '<div class="ov-title">' + esc(S('charge_popup_none')) + '</div>' + this.cgButtons(null) +
        '<span class="cgp-pill idle">' + esc(S('charge_popup_unplugged')) + '</span><button class="ov-x" data-a="cgClose" aria-label="' + esc(S('nav_close')) + '">' + MW.close + '</button></div>';
      const left = '<div class="ov-pan cgp-left"><div class="cgp-lrow"><small>' + esc(S('charge_popup_battery')) + '</small><b class="cgp-soc">' + esc(this.num(c.soc, 1)) + ' %</b></div>' + this.cgCurrent(null) + '<i></i>' +
        '<div class="cgp-end"><div class="cgp-lrow"><small>' + esc(S('charge_popup_range_now')) + '</small><b>' + rangeKm(c.soc) + ' km</b></div></div></div>';
      const mid = '<div class="ov-pan cgp-mid cgp-idle"><b>' + esc(S('charge_popup_idle')) + '</b><span>' + esc(S('charge_popup_idle_hint')) + '</span></div>';
      const row = (k, un) => '<div class="cgp-row"><div><b>' + esc(S(k)) + '</b></div><span class="v">–</span>' + (un ? '<span class="u">' + esc(un) + '</span>' : '') + '</div>';
      const right = '<div class="ov-pan cgp-right">' + row('charge_popup_power', 'kW') + row('charge_popup_energy', 'kWh') + row('charge_popup_range', 'km') +
        row('charge_popup_cost', st.currency) + row('charge_popup_duration') + '</div>';
      return '<div class="a-scrim" data-a="cgBg"><div class="ov-card cgp" data-hl="charge-popup">' + head + '<div class="cgp-body">' + left + mid + right + '</div></div></div>';
    }
    /**
     * Le raccourci du sélecteur le referme s'il est déjà ouvert (issue #137), comme la fin du
     * délai : un conflit Bluetooth applique alors le premier des profils proposés.
     */
    togglePicker() {
      const o = this.ui.overlay;
      if (o && o.type === 'picker') { this.closeOverlay(); if (o.onAuto) o.onAuto(); return; }
      this.openPicker();
    }
    /** Haut/bas : température ; gauche/droite : ventilation ; centre : ventilation AUTO. Au doigt comme au joystick. */
    /**
     * AUTO tenu 1 s (au doigt ou au joystick) : le débit avance d'un cran, faible → moyen → fort →
     * faible (HvacPopup.debitSuivant), que AUTO soit allumé ou non ; AUTO ne bascule qu'à l'appui court.
     */
    hvacVolStep() {
      const o = this.ui.overlay; if (!o || o.type !== 'hvac') return;
      const cl = car().clim, DEBITS = [2, 1, 0];
      cl.autoVol = DEBITS[(DEBITS.indexOf(cl.autoVol) + 1) % 3];
      o.left = o.total; o.flash = 'ok';
      clearTimeout(this._hvFlash);
      this._hvFlash = setTimeout(() => { const cur = this.ui.overlay; if (cur && cur.type === 'hvac') { cur.flash = null; this.render(); } }, 200);
      commit();
    }
    hvacKey(dir) {
      const o = this.ui.overlay; if (!o || o.type !== 'hvac') return;
      const cl = car().clim;
      // On clampe, on ne boucle pas : comme dans l'application.
      if (dir === 'ok') setClimAuto(!cl.auto);
      else if (dir === 'up' || dir === 'down') acAfterTemp(cl.ac), cl.temp = clamp(cl.temp + (dir === 'up' ? 1 : -1), cl.tMin, cl.tMax);
      // Régler la ventilation fait sortir d'AUTO, comme sur l'écran d'origine : on repart du
      // dernier niveau réglé à la main (celui que la maquette garde dans clim.fan).
      // Issue #147 : au cran 1, gauche ÉTEINT la clim ; éteinte, gauche ne la rallume pas et
      // droite la RALLUME : la voiture reprend son cran ou AUTO d'avant l'arrêt (HvacPopup.Action.Allumer).
      else if (!cl.power) { if (dir === 'right') cl.power = true; }
      else if (dir === 'left' && !cl.auto && cl.fan <= cl.fMin) cl.power = false;
      else { setClimAuto(false); cl.fan = clamp(cl.fan + (dir === 'right' ? 1 : -1), cl.fMin, cl.fMax); }
      o.left = o.total; o.flash = dir;
      clearTimeout(this._hvFlash);
      this._hvFlash = setTimeout(() => { const cur = this.ui.overlay; if (cur && cur.type === 'hvac') { cur.flash = null; this.render(); } }, 200);
      commit();
    }
    /** Bandeau « une mise à jour est disponible » (UpdateOverlay) : sans réponse dans le délai, c'est « plus tard ». */
    showUpdateOverlay() {
      this.closeOverlay();
      this.ui.overlay = { type: 'update', left: popupDelay() };
      this.startCountdown(() => this.closeOverlay());
      this.render();
    }
    /** Bandeau OUI / NON des automatisations (ProfileConfirmOverlay) : le focus du joystick part de OUI, à droite. */
    showConfirm(p, onNo, battery) {
      this.closeOverlay();
      const a = state.auto.p;
      this.ui.overlay = { type: 'confirm', profileId: p.id, left: popupDelay(), onNo, dir: a.dir, thr: a.thr, temp: state.car.outside, battery: battery || null, focus: 1 };
      this.startCountdown(() => { const o = this.ui.overlay; this.closeOverlay(); if (o && o.onNo) o.onNo(); });
      this.render();
    }
    /** Joystick droit sur le bandeau : gauche = NON, droite = OUI, clic central pour valider. Chaque déplacement relance le délai. */
    confirmKey(dir) {
      const o = this.ui.overlay; if (!o || o.type !== 'confirm') return;
      if (dir === 'ok') return this.act(o.focus === 0 ? 'cfNo' : 'cfYes');
      if (dir === 'left' || dir === 'right') { o.focus = dir === 'right' ? 1 : 0; o.left = popupDelay(); this.render(); }
    }
    /**
     * Extinction du véhicule. Depuis un raccourci ou le sélecteur de profils : bandeau en bas de
     * l'écran (VehiclePowerOffOverlay), qui dit aussi pourquoi c'est impossible hors de P. Depuis
     * les Réglages (`settings`) : fenêtre de l'application, et un simple message hors de P.
     */
    askPowerOff(settings) {
      if (!car().on) return;
      const park = car().speed === 0;
      if (settings) {
        if (!park) return this.toast(S('vehicle_power_need_park'), 3000);
        this.ui.dialog = { type: 'powerOff' }; return this.render();
      }
      this.closeOverlay();
      this.ui.overlay = { type: 'power', left: popupDelay(), park };
      this.startCountdown(() => this.closeOverlay());
      this.render();
    }
    /** Décompte : écrit en toutes lettres dans un pop-up, réduit à « 10 s » sur le bouton d'un bandeau. */
    cdText(o) { if (o.type === 'quick') return S('quick_closes_in', o.left); return o.type === 'picker' || o.type === 'hvac' ? S('overlay_countdown', o.left) : S('win_auto_delay_value', o.left); }
    startCountdown(onEnd) {
      clearInterval(this._cd);
      this._cd = setInterval(() => {
        const o = this.ui.overlay; if (!o) { clearInterval(this._cd); return; }
        o.left -= 1;
        if (o.left <= 0) { clearInterval(this._cd); onEnd(); return; }
        const el = this.app.querySelector('[data-cd]');
        if (el) el.textContent = this.cdText(o); else this.render();
      }, 1000);
    }
    closeOverlay() { clearInterval(this._cd); this.ui.overlay = null; this.render(); }

    /** Repère du joystick dans l'en-tête d'un pop-up ; sans service d'accessibilité, il dit pourquoi le joystick ne répond pas. */
    joyChip(nav, gestures) {
      if (!nav) return '<div class="ov-chip off"><span>' + MW.target + esc(S('hvac_popup_joystick_off_title') + ' · ' + S('hvac_popup_joystick_off_text')) + '</span></div>';
      return '<div class="ov-chip"><span>' + MW.target + esc(S('hvac_popup_joystick_title')) + '</span>' + gestures.map(([ico, t]) => '<span>' + ico + esc(t) + '</span>').join('') + '</div>';
    }
    /** En-tête d'un pop-up : pictogramme, titre, décompte, croix, et le repère du joystick posé par-dessus. */
    ovHead(icon, title, o, closeAct, chip, chipPlace) {
      return '<div class="ov-head">' + icon + '<div class="ov-title">' + esc(title) + '</div><span class="ov-cd" data-cd>' + esc(this.cdText(o)) + '</span>' +
        '<button class="ov-x" data-a="' + closeAct + '" aria-label="' + esc(S('nav_close')) + '">' + MW.close + '</button>' +
        '<div class="ov-chipbox" style="' + chipPlace + '">' + chip + '</div></div>';
    }
    overlayHtml() {
      const o = this.ui.overlay, k = caps(), c = car();
      if (o.type === 'quick') return this.quickHtml(o);
      // Sans service d'accessibilité, le joystick ne parvient pas à l'application.
      const nav = state.sc.advService && !garage();
      if (o.type === 'picker') {
        const rows = this.pickerRows();
        const row = rows[clamp(o.focus.r, 0, rows.length - 1)];
        const focusCell = nav ? row[clamp(o.focus.c, 0, row.length - 1)] : null;
        const at = (cell) => ' data-cell="' + cell + '"';
        const kf = (cell) => (cell === focusCell ? ' ov-foc' : '');
        const list = this.pickerList(), n = list.length;
        // Largeur d'une carte (ProfilePicker.largeurCarteDp) : la rangée est partagée, 340 dp au plus.
        const w = n > 5 ? 196 : n ? Math.min(340, (1076 - (n - 1) * 10) / n) : 0;
        const cards = n ? list.map((p) => {
          const on = p.id === state.activeProfileId;
          // Rien sur un réglage que le profil n'écrira pas : sans la catégorie Conduite, ni mode ni
          // régénération, et le résumé nomme les catégories qu'il applique.
          const sum = catOn(p, 'drive') ? S('drive_section_regen') + ' ' + (p.regenOn !== false ? regenName(p.regen) : S('regen_unchanged'))
            : ['safety', 'comfort'].filter((x) => catOn(p, x)).map((x) => S('profile_cat_' + x)).join(' · ');
          return '<button class="pkp-card' + (on ? ' on' : '') + kf('p:' + p.id) + '" style="width:' + w + 'px" data-a="pkProfile" data-v="' + p.id + '"' + at('p:' + p.id) + '>' +
            '<span class="pkp-top">' + modePill(p) + '<i></i>' + (on ? '<span class="mw-pill line">' + esc(S('overlay_profile_active')) + '</span>' : '') +
            // L'étoile désigne le profil par défaut sans l'appliquer (#313) ; au toucher seulement, jamais au joystick.
            '<span class="pkp-star' + (p.id === state.defaultId ? ' on' : '') + '" role="button" data-a="pkStar" data-hl="pk-star" data-v="' + p.id + '" title="' + esc(S('profile_set_default')) + '" aria-label="' + esc(S('profile_set_default')) + '"><svg viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" d="' + (p.id === state.defaultId ? STAR : STAR_O) + '"/></svg></span></span>' +
            '<b>' + esc(p.name) + '</b>' + (p.id === state.defaultId ? '<span class="pkp-def">' + esc(S('profile_default_badge')) + '</span>' : '') + '<small>' + esc(sum) + '</small><i></i><em>' + esc(S(on ? 'overlay_profile_current' : 'overlay_profile_apply')) + '</em></button>';
        }).join('') : '<div class="pkp-empty">' + esc(S('shortcuts_no_profiles')) + '</div>';
        // Un préréglage est allumé quand la luminosité lui est égale ; le curseur a sa propre ligne,
        // gauche et droite du joystick le règlent.
        const presets = [[15, 'overlay_brightness_night'], [50, 'overlay_brightness_mid'], [100, 'overlay_brightness_day']];
        const bri = k.bri ? '<div class="ov-pan pkp-bri" data-hl="pk-bri"><div class="pkp-brirow">' + MW.brightness + '<div class="ov-seg">' +
          presets.map(([v, key]) => '<button class="' + (c.brightness === v ? 'on' : '') + kf('bri:' + v) + '" data-a="pkBri" data-v="' + v + '"' + at('bri:' + v) + '>' + esc(S(key)) + '</button>').join('') +
          '</div><span class="pkp-val" data-out="pkBri">' + c.brightness + '%</span></div>' +
          '<div class="pkp-slider' + kf('slider') + '"' + at('slider') + '>' + range('pkBri', briMin(), 100, c.brightness, false, 'big') + '</div></div>' : '';
        const tile = (cell, a, label, ico, tone) => '<button class="pkp-act' + (tone ? ' ' + tone : '') + kf(cell) + '" data-a="' + a + '"' + at(cell) + '>' + ico + '<span>' + esc(label) + '</span></button>';
        // Trois actions au plus : 600 dp, 430 à deux, 230 seule ; sans luminosité, tout le bandeau.
        const nAct = 1 + (k.known ? 1 : 0) + (k.power ? 1 : 0);
        const actions = '<div class="ov-pan pkp-acts' + (!k.bri ? ' wide' : ['', ' one', ' two', ' three'][nAct]) + '" data-hl="pk-foot">' + tile('open', 'pkOpen', S('overlay_open_app'), MW.open) +
          (k.known ? tile('keeper', 'pkKeeper', S('shortcuts_action_preclim'), MW.keeper, 'warn') : '') +
          (k.power ? tile('power', 'pkPower', S('shortcuts_action_vehicle_power_off'), MW.power, 'danger') : '') + '</div>';
        const chip = this.joyChip(nav, [[MW.stickMove, S('overlay_joy_navigate')], [MW.stickClick, S('overlay_joy_validate')]]);
        return '<div class="a-scrim" data-a="pkBg"><div class="ov-card pkp" data-hl="picker">' +
          this.ovHead(MW.profiles, S('overlay_profile_title'), o, 'pkClose', chip, 'left:0;right:0') +
          '<div class="pkp-cards' + (n > 5 ? ' scroll' : '') + '" data-hl="pk-grid" data-sk="pkp">' + cards + '</div><div class="pkp-strip">' + bri + actions + '</div></div></div>';
      }
      if (o.type === 'hvac') {
        const cl = c.clim, heatOn = k.heat;
        const hit = (d) => (o.flash === d ? ' hit' : '');
        // Une couleur par niveau de siège, pour le lire d'un coup d'œil : éteint en gris, puis vert,
        // orange, rouge. Le niveau se choisit d'un toucher.
        const LV = ['', '--dash-eco', '--dash-warn', '--dash-danger'], ON = ['', '--hvac-on-eco', '--hvac-on-heat', '--text-active'];
        const seat = (side, v, key) => '<div class="hvp-seat"><b>' + esc(S(key)) + '</b><span' + (v ? ' style="color:var(' + LV[v] + ')"' : '') + '>' + esc(seatTile(v)) + '</span></div>' +
          '<div class="ov-seg">' + seatOpts().map((lv) => '<button' + (lv === v ? ' class="on"' + (lv ? ' style="background:var(' + LV[lv] + ');color:var(' + ON[lv] + ')"' : '') : '') +
            ' data-a="hpSeat" data-v="' + side + ':' + lv + '">' + (lv ? MW['heat' + lv] : esc(S('climate_off'))) + '</button>').join('') + '</div>';
        // Sièges et volant chauffants : colonne de gauche, sur les voitures équipées seulement.
        const heat = heatOn ? '<div class="ov-pan hvp-heat"><div class="ov-cap">' + esc(S('hvac_popup_heating')) + '</div>' + (k.heatSeat ? seat('L', seatShown(c.seatL), 'climate_seat_left') + seat('R', seatShown(c.seatR), 'climate_seat_right') : '') +
          '<i></i>' + (!k.heatWheel ? '' : '<button class="ov-tile hvp-wheel' + (c.steering ? ' lit' : '') + '" data-a="hpWheel">' + HEAT_WHEEL + '<span>' + esc(S('climate_steering_heat')) + '</span><em></em></button>') + '</div>' : '';
        // Jauge de température (ArcGaugeView) : un arc de 270°, ouvert vers le bas.
        const gw = 196, gh = 186, r = Math.min(gw / 2 - 10, (gh - 38) / 1.7071), cx = gw / 2, cy = 10 + r, e = r * 0.7071;
        const part = clamp((cl.temp - cl.tMin) / (cl.tMax - cl.tMin), 0, 1), ang = (135 + 270 * part) * Math.PI / 180;
        const gx = (cx + r * Math.cos(ang)).toFixed(1), gy = (cy + r * Math.sin(ang)).toFixed(1);
        const from = 'M' + (cx - e).toFixed(1) + ',' + (cy + e).toFixed(1) + ' A' + r.toFixed(1) + ',' + r.toFixed(1) + ' 0 ';
        const gauge = '<div class="hvp-gauge"><svg width="' + gw + '" height="' + gh + '" aria-hidden="true"><path class="g-track" d="' + from + '1 1 ' + (cx + e).toFixed(1) + ',' + (cy + e).toFixed(1) + '"/>' +
          (part > 0 ? '<path class="g-val" d="' + from + (part > 2 / 3 ? 1 : 0) + ' 1 ' + gx + ',' + gy + '"/>' : '') +
          '<circle class="g-knob" cx="' + gx + '" cy="' + gy + '" r="9"/><circle class="g-ring" cx="' + gx + '" cy="' + gy + '" r="7.5"/></svg>' +
          '<div class="hvp-temp"><small>' + esc(S('clim_temperature')) + '</small><div><b>' + tempTxt(cl.temp, cl, String) + '</b>' + (cl.temp > cl.tMin && cl.temp < cl.tMax ? '<span>°C</span>' : '') + '</div></div>' +
          '<small class="hvp-lim" style="left:' + Math.round(cx - e - 22) + 'px">LOW</small><small class="hvp-lim" style="left:' + Math.round(cx + e - 22) + 'px">HIGH</small></div>';
        const round = (dir, cls, ico) => '<button class="hvp-round ' + cls + hit(dir) + '" data-a="hpKey" data-v="' + dir + '">' + ico + '</button>';
        // En AUTO la voiture n'annonce pas de cran de ventilation : on écrit « AUTO », aucun segment allumé.
        // Clim éteinte (issue #147) : « OFF », aucun segment non plus.
        const bar = '<div class="hvp-bar">' + Array.from({ length: cl.fMax }, (_, i) => '<i' + (cl.power && !cl.auto && i < cl.fan ? ' class="on"' : '') + '></i>').join('') + '</div>';
        const air = (f, on, key) => '<button class="ov-tile hvp-air' + (on ? ' on' : '') + '" data-a="hpAir" data-v="' + f + '">' + AIR_ICON[f] + '<span>' + esc(S(key)) + '</span></button>';
        const loop = (nb, key, ico) => '<button class="ov-tile hvp-loop' + (cl.loop === nb ? ' on' : '') + '" data-a="hpLoop" data-v="' + nb + '">' + ico + '<span>' + esc(S(key)) + '</span></button>';
        const zone = '<div class="hvp-zone"><div class="hvp-row">' + round('down', 'cold', MW.minus) + gauge + round('up', 'hot', MW.plus) +
          '<div class="hvp-fan"><small>' + esc(S('clim_fan')) + '</small><div class="hvp-fanv">' + MW.fan + '<b>' + (!cl.power ? esc(S('climate_off').toUpperCase()) : cl.auto ? esc(S('clim_auto').toUpperCase()) : cl.fan) + '</b></div>' + bar +
          '<div class="hvp-fanrow"><button class="ov-tile' + hit('left') + '" data-a="hpKey" data-v="left">' + MW.minus + '</button>' +
            // Crans sous AUTO (HvacPopup.crans) : 1 faible, 2 moyen, 3 fort, que AUTO soit allumé ou non.
            '<button class="ov-tile auto' + (cl.auto ? ' on' : '') + hit('ok') + '" data-a="hpKey" data-v="ok" data-hold-auto title="' + esc(S(AUTOVOL_KEY[cl.autoVol])) + '">' + esc(S('clim_auto')) +
              '<span class="hvp-crans">' + [0, 1, 2].map((i) => '<i' + (i < [2, 1, 0].indexOf(cl.autoVol) + 1 ? ' class="on"' : '') + '></i>').join('') + '</span></button>' +
            '<button class="ov-tile' + hit('right') + '" data-a="hpKey" data-v="right">' + MW.plus + '</button></div></div></div>' +
          '<div class="hvp-airs">' + air('face', cl.air.face, 'clim_air_face') + air('feet', cl.air.feet, 'clim_air_feet') +
          air('ws', cl.air.ws, 'clim_air_windshield_front') + air('rear', cl.defR, 'clim_air_windshield_rear') + '</div></div>';
        // A/C et ECO côte à côte (maquette A) ; ECO au toucher seulement.
        const side = '<div class="ov-pan hvp-side"><div class="hvp-acrow"><button class="hvp-ac' + (cl.ac ? ' on' : '') + '" data-a="hpAc">' + MW.ac + '<b>' + esc(S('clim_ac')) + '</b><span>' + esc(S(cl.ac ? 'climate_on' : 'climate_off')) + '</span></button>' +
          '<button class="hvp-ac eco' + (cl.eco ? ' on' : '') + '" data-a="hpEco" data-hl="hvac-eco">' + MW.eco + '<b>' + esc(S('clim_eco')) + '</b><span>' + esc(S(cl.eco ? 'climate_on' : 'climate_off')) + '</span></button></div>' +
          '<div class="ov-cap">' + esc(S('clim_section_loop')) + '</div>' + loop(0, 'clim_loop_inner', MW.loopInner) + loop(1, 'clim_loop_outside', MW.loopOutside) + loop(2, 'clim_loop_auto', MW.loopAuto) + '</div>';
        const chip = this.joyChip(nav, [[MW.stickV, S('clim_temperature')], [MW.stickH, S('clim_fan')], [MW.stickClick, S('clim_auto').toUpperCase()]]);
        // Le repère est calé au-dessus du cadre bleu ; sans colonne des chauffages le cadre est tout à
        // gauche, sous le titre, qui s'efface alors devant le repère.
        return '<div class="a-scrim" data-a="hpBg"><div class="ov-card hvp' + (heatOn ? ' heat' : '') + '" data-hl="hvac-popup">' +
          this.ovHead(MW.fan, S('clim_card_title'), o, 'hpClose', chip, 'left:' + (heatOn ? 244 : 0) + 'px;width:600px') +
          '<div class="hvp-body">' + heat + zone + side + '</div></div></div>';
      }
      if (o.type === 'charge') return this.chargePopupHtml(o);
      if (o.type === 'tyre') return this.tyrePopupHtml();
      if (o.type === 'preclim') return this.preclimPopupHtml();
      return this.bannerHtml(o, nav);
    }
    /** Le raccourci ouvre la fenêtre ; pendant un programme, il ramène son écran de suivi. */
    togglePreclim() {
      const o = this.ui.overlay;
      if (o && o.type === 'preclim') return this.closeOverlay();
      if (state.pc) { Object.assign(state.pc, { hidden: false, wake: Date.now(), btnShown: null }); return commit(); }
      if (!caps().clim) return this.toast(S('preclim_clim_unreachable'));
      this.closeOverlay();
      // Toujours sur « Maintenant » ; l'heure du premier cycle est recalculée à l'ouverture.
      state.preclim.mode = 'now';
      state.preclim.at.first = pcFirst({}, pcMinute());
      this.ui.overlay = { type: 'preclim' };
      this.render();
    }
    /**
     * Fenêtre du Garde-voiture (PreClimatePopupOverlay) : « Maintenant » (durée, mode chien,
     * surveillance) ou « À une heure » (cycles, en pré-climatisation seulement) à gauche ; la clim à droite.
     * Surveillance en « Avancés » (2026-12-14) : ses réglages et la caméra à gauche, la clim au choix à droite.
     * Application caméra : celle choisie dans la carte « Caméra de surveillance » (démonstration) ; sans application, Démarrer est grisé.
     */
    /** « Démarrer » validé : la fenêtre se ferme, le décompte part. */
    pcLaunch() {
      const p = state.preclim, now = p.mode === 'now';
      if (state.pc) return;
      if (!pcCanStart()) return this.toast(S('preclim_need_park'), 3000);
      if (!caps().clim) return this.toast(S('preclim_clim_unreachable'), 3000);
      if (now && p.surv && p.cam === 'none' && !p.nocam) return this.toast(S('preclim_surv_need_app'), 3000);
      clearInterval(this._cd); this.ui.overlay = null;
      p.temp ??= car().clim.temp;
      p.fan ??= car().clim.fan;
      p.at.first = pcFirst(p.at, pcMinute());
      // Le choix du camping n'est jamais retenu ; ses réglages, si.
      const camping = now && p.camping && !p.dog && !p.surv, surv = now && p.surv, dog = now && p.dog && !surv;
      const g = p.cfg[surv ? 'watch' : dog ? 'dog' : 'warm'];
      // MG4Control demande la vidéo : surveillance selon son réglage, chien et pré-climatisation (2026-12-18) en Avancés (KeeperModeConfig.records).
      const record = surv ? g.record : g.adv && g.record;
      const survClim = surv && g.adv && g.on;
      pcStart({ ...p, camping, surv, dog, lock: g.lock, soc: g.soc, screen: dog ? 'normal' : g.screen, record, deter: g.deter, survClim, adv: g.adv && (!surv || survClim), clim: JSON.parse(JSON.stringify(g.clim)) });
      p.camping = false;
    }
    preclimPopupHtml() {
      const p = state.preclim, cl = car().clim, now = p.mode === 'now', minute = pcMinute();
      const surv = now && p.surv, dog = now && p.dog && !surv, camp = now && p.camping && !dog && !surv, k = p.camp;
      const pm = pcPopMode(), g = p.cfg[pm] || p.cfg.warm, adv = camp ? p.campAdv : g.adv;
      const durNow = p.dur;
      const step = (label, val, act, min = false, max = false) => '<div class="pcp-step"><span>' + esc(label) + '</span><button class="mw-step" data-a="' + act + '" data-v="-1" data-rep' + (min ? ' disabled' : '') + '>' + MW.minus + '</button><b>' + esc(val) + '</b><button class="mw-step" data-a="' + act + '" data-v="1" data-rep' + (max ? ' disabled' : '') + '>' + MW.plus + '</button></div>';
      const tabs = '<div class="ov-seg pcp-tabs">' + [['now', 'preclim_mode_now'], ['at', 'preclim_mode_at']].map(([v, key]) => '<button' + (p.mode === v ? ' class="on"' : '') + ' data-a="pcMode" data-v="' + v + '">' + esc(S(key)) + '</button>').join('') + '</div>';
      const seg = (label, opts, cur, act) => '<div class="pcp-row"><span>' + esc(label) + '</span><div class="ov-seg">' +
        opts.map(([v, t]) => '<button' + (cur === v ? ' class="on"' : '') + ' data-a="' + act + '" data-v="' + v + '">' + esc(t) + '</button>').join('') + '</div></div>';
      let left;
      if (camp) {
        // Mode camping : ses réglages à la place des onglets et des durées (retenus pour la nuit suivante).
        const di = CAMP_DELAYS.indexOf(k.delay);
        left = '<div class="pcp-camp" data-hl="preclim-camping">' + step(S('preclim_camp_delay'), campDelay(k.delay), 'pcCampDelay', di <= 0, di === CAMP_DELAYS.length - 1) +
          step(S('preclim_camp_soc'), k.soc + ' %', 'pcCampSoc', k.soc <= 10, k.soc >= 60) +
          (p.cam === 'ok' ? seg(S('preclim_camp_record'), [['0', S('segment_no')], ['1', S('segment_yes')]], k.record ? '1' : '0', 'pcCampRec') : '') +
          seg(S('preclim_camp_screen'), [['dim', S('preclim_camp_screen_dim')], ['full', S('preclim_camp_screen_full')], ['off', S('preclim_camp_screen_off')]], k.screen, 'pcCampScreen') +
          // Le message passe sous « Avancés » (2026-12-09).
          (adv ? '<div class="pcp-row"><span>' + esc(S('preclim_camp_message')) + '</span><div class="pcp-chips">' +
          [['cam', 'preclim_camp_msg_cam', k.msgCam], ['ecall', 'preclim_camp_msg_ecall', k.msgEcall]].map(([v, t, on]) => '<button class="pcp-chip' + (on ? ' on' : '') + '" data-a="pcCampMsg" data-v="' + v + '">' + esc(S(t)) + '</button>').join('') +
          '</div></div>' : '') + '<div class="pcp-text pcp-kept">' + esc(S('preclim_camp_kept')) + '</div></div>';
      } else if (now) {
        left = '<div class="ov-cap">' + esc(S(surv ? 'preclim_surv_caption' : 'preclim_now_caption')) + '</div><div class="ov-seg pcp-durs">' +
          [15, 30, 60, 120].map((m) => { const off = dog && m !== 120, on = dog ? m === 120 : durNow === m; return '<button class="' + (on ? 'on' : '') + (off ? ' dis' : '') + '" data-a="pcDur" data-v="' + m + '"' + (off ? ' disabled' : '') + '>' + esc(clDur(m)) + '</button>'; }).join('') + '</div>' +
          (surv ? '<div class="pcp-text">' + esc(S('preclim_surv_stops', p.cfg.watch.soc)) + '</div>' : '');
      } else {
        const a = p.at;
        left = step(S('preclim_first'), pcClock(pcFirst(a, minute)), 'pcAtTime') + step(S('preclim_run'), clDur(a.run), 'pcAtRun', a.run === 5, a.run === 60) +
          step(S('preclim_runs'), String(a.runs), 'pcAtRuns', a.runs === 1, a.runs === 5) +
          (a.runs > 1 ? step(S('preclim_pause'), clDur(a.pause), 'pcAtPause', a.pause === 10, a.pause === 120) : '');
      }
      // Avancés, colonne de gauche : délai, batterie minimum, puis l'écran (pré-climatisation, surveillance)
      // ou la vidéo (chien, si l'application caméra se pilote). Surveillance : l'alerte dissuasive, la vidéo
      // et l'état de la caméra s'y ajoutent (2026-12-14), plus bas.
      if (adv && !camp) left += '<div class="pcp-adv" data-hl="preclim-adv">' + step(S('preclim_cfg_lock'), S('preclim_value_seconds', g.lock), 'pcCfgLock', g.lock <= 10, g.lock >= 60) +
        step(S('preclim_camp_soc'), S('preclim_value_percent', g.soc), 'pcCfgSoc', g.soc <= 10, g.soc >= 40) +
        (pm !== 'dog' ? seg(S('preclim_cfg_screen'), [['normal', S('preclim_screen_normal')], ['dim', S('preclim_screen_dim')], ['off', S('preclim_screen_off')]], g.screen, 'pcCfgScreen') : '') +
        (pm !== 'watch' && p.cam === 'ok' ? seg(S('preclim_camp_record'), [['0', S('segment_no')], ['1', S('segment_yes')]], g.record ? '1' : '0', 'pcCfgRec') : '') + '</div>';
      const warn = (key, red) => '<div class="pcp-warn' + (red ? ' red' : '') + '">' + MW.warning + '<span>' + esc(S(key)) + '</span></div>';
      const cam = p.cam, filmera = surv && cam === 'ok' && p.cfg.watch.record, camName = this.camName();
      const camLine = filmera ? '<div class="pcp-cam"><i></i>' + esc(S('preclim_surv_cam_on', camName)) + ' · ' + esc(S('preclim_surv_cam_usb_ok', appLang() === 'fr' ? '41 Go' : '41 GB')) + '</div>' : '';
      const ban = !surv || filmera ? null : cam === 'ok' ? [S('preclim_surv_ban_off_title'), S('preclim_surv_ban_off_text', camName), false]
        : cam === 'old' ? [S('preclim_surv_ban_old_title', camName), S('preclim_surv_ban_old_text'), false]
        : cam === 'incompat' ? [S('preclim_surv_ban_incompat_title', 'MG4 Dashcam'), S('preclim_surv_ban_incompat_text'), false]
        : p.nocam ? [S('preclim_cam_nocam_warn_title'), S('preclim_surv_ban_novideo_text'), false]
        : [S('preclim_surv_ban_none_title'), S('preclim_surv_ban_none_text'), true];
      const banner = ban ? '<div class="pcp-ban' + (ban[2] ? ' red' : '') + '" data-hl="preclim-cam-ban">' + (ban[2] ? MW.cam : MW.warning) + '<div><b>' + esc(ban[0]) + '</b><span>' + esc(ban[1]) + '</span></div></div>' : '';
      const ouiNon = (key, on, act) => seg(S(key), [['0', S('segment_no')], ['1', S('segment_yes')]], on ? '1' : '0', act);
      if (surv && adv) left += '<div class="pcp-adv"><div data-hl="preclim-deter">' + ouiNon('preclim_cfg_alert', g.deter, 'pcCfgDeter') + '</div>' +
        (cam === 'ok' ? ouiNon('preclim_camp_record', g.record, 'pcCfgRec') : '') + banner + camLine + '</div>';
      const blocked = surv && cam === 'none' && !p.nocam, survClim = surv && adv && g.on;
      const fan = p.fan ?? cl.fan;
      const fanBar = '<div class="pcp-fan-bar" aria-hidden="true">' +
        Array.from({ length: cl.fMax - cl.fMin + 1 }, (_, i) => '<i' + (i + cl.fMin <= fan ? ' class="on"' : '') + '></i>').join('') + '</div>';
      const right = camp
        // Clim du camping : température, AUTO ou manuel (ventilation), A/C, recirculation.
        ? step(S('preclim_temp'), tempC(k.temp), 'pcCampTemp', k.temp <= cl.tMin, k.temp >= cl.tMax) +
          seg(S('preclim_camp_hvac_mode'), [['1', S('clim_auto')], ['0', S('preclim_camp_manual')]], k.auto ? '1' : '0', 'pcCampAuto') +
          (k.auto ? '' : step(S('preclim_fan'), String(k.fan), 'pcCampFan', k.fan <= cl.fMin, k.fan >= cl.fMax)) +
          // Sens de l'air, options et recirculation : sous « Avancés » (2026-12-09).
          (adv ? this.pcAirRow(k.air, k.auto) + this.pcOptRow(k) + seg(S('clim_section_loop'), [['0', S('recirc_inner')], ['1', S('recirc_outside')], ['2', S('recirc_auto')]], String(k.loop), 'pcCampLoop') : '')
        : surv && !adv
        // L'avertissement caméra prend la place du texte « 0,2 kW » (proposition 1, 2026-11-08).
        ? '<div class="ov-cap">' + esc(S('preclim_surv_off_title')) + '</div>' + (banner || '<div class="pcp-text">' + esc(S('preclim_surv_off_text')) + '</div>') + camLine + warn('preclim_surv_warning', true)
        : '<div class="ov-cap">' + esc(S('preclim_clim_caption')) + '</div>' +
          // Surveillance en « Avancés » : clim coupée (par défaut) ou allumée, avec les réglages du mode chien.
          (surv ? '<div data-hl="preclim-surv-clim">' + seg(S('clim_card_title'), [['0', S('preclim_surv_clim_off')], ['1', S('preclim_surv_clim_on')]], g.on ? '1' : '0', 'pcCfgOn') + '</div>' : '') +
          (surv && !survClim ? '<div class="pcp-text pcp-off">' + esc(S('preclim_surv_off_text')) + '</div>' + warn('preclim_surv_warning', true) : step(S('preclim_temp'), tempC(p.temp ?? cl.temp), 'pcTemp') + step(S('preclim_fan'), String(fan), 'pcFan') + fanBar +
          // Avancés : la clim du camping pour la pré-climatisation et le mode chien.
          (adv ? '<div class="pcp-adv" data-hl="preclim-adv-clim">' + seg(S('preclim_camp_hvac_mode'), [['1', S('clim_auto')], ['0', S('preclim_camp_manual')]], g.clim.auto ? '1' : '0', 'pcClAuto') +
            (g.clim.auto ? seg(S('clim_section_autovol'), [['2', S('rule_level_low')], ['1', S('rule_level_medium')], ['0', S('rule_level_high')]], String(g.clim.vol), 'pcClVol') : '') +
            this.pcAirRow(g.clim.air, g.clim.auto) + this.pcOptRow(g.clim) + seg(S('clim_section_loop'), [['0', S('recirc_inner')], ['1', S('recirc_outside')], ['2', S('recirc_auto')]], String(g.clim.loop), 'pcClLoop') + '</div>' : '') +
          (surv ? warn('preclim_surv_warning', true) : (dog ? warn('preclim_dog_warning') : '') +
            '<div class="pcp-text pcp-current">' + esc(S('preclim_current', S('preclim_summary', tempC(cl.temp), cl.auto ? S('clim_auto') : cl.fan))) + '</div>'));
      const plan = pcPlan({ ...p, dur: durNow, dog, surv, camping: false }, minute), off = pcClock(minute + plan[plan.length - 1][1]);
      const times = plan.map(([start]) => pcClock(minute + start)).join(' · ');
      const starts = pcFirst(p.at, minute) - minute < 1 ? S('preclim_tomorrow', times) : times;
      const planTxt = survClim ? S('preclim_plan_surv_on', tempC(p.temp ?? cl.temp), off) : surv ? S('preclim_plan_surv', off) : dog ? S('preclim_plan_dog', off) : camp ? S('preclim_plan_camp', campDelay(k.delay), k.soc) : now ? S('preclim_plan_now', off) : S('preclim_plan_at', starts, off);
      const modes = now ? '<button class="ov-tile pcp-mode' + (dog ? ' on' : '') + '" data-a="pcDog" aria-pressed="' + dog + '">' + MW.paw + '<span>' + esc(S('preclim_dog')) + '</span></button>' +
        '<button class="ov-tile pcp-mode surv' + (surv ? ' on' : '') + '" data-a="pcSurv" data-hl="preclim-surv" aria-pressed="' + surv + '">' + MW.cam + '<span>' + esc(S('preclim_surv')) + '</span></button>' +
        // Tuile « Camping » (#194) : toujours proposée en « Maintenant », READY ou non.
        '<button class="ov-tile pcp-mode' + (camp ? ' on' : '') + '" data-a="pcCamp" data-hl="preclim-camp-tile" aria-pressed="' + camp + '">' + MW.tent + '<span>' + esc(S('preclim_camp_short')) + '</span></button>' : '';
      const icon = surv ? MW.cam : camp ? MW.tent : dog ? MW.paw : MW.fan;
      return '<div class="a-scrim" data-a="pcBg"><div class="ov-card pcp' + (surv ? ' surv' : '') + '" data-hl="preclim-popup">' +
        '<div class="ov-head">' + icon + '<div class="ov-title">' + esc(S(surv ? 'preclim_surv' : camp ? 'preclim_camp' : dog ? 'preclim_dog' : 'preclim_title')) + '</div>' +
        '<button class="pcp-advb' + (adv ? ' on' : '') + '" data-a="pcAdv" data-hl="preclim-adv-chip" aria-pressed="' + adv + '">' + MW.tune + '<span>' + esc(S('preclim_advanced')) + '</span></button>' +
        '<button class="pcp-gear" data-a="pcGear" data-hl="preclim-gear" aria-label="' + esc(S('preclim_settings_open')) + '" title="' + esc(S('preclim_settings_open')) + '">' + MW.gear + '</button><button class="ov-x" data-a="pcClose" aria-label="' + esc(S('nav_close')) + '">' + MW.close + '</button></div>' +
        '<div class="pcp-body' + (adv ? ' adv' : '') + '"><div class="ov-pan pcp-left">' + (camp || surv || dog ? '' : tabs) + left + '</div><div class="ov-pan pcp-right">' + right + '</div></div>' +
        '<div class="pcp-foot"><span>' + esc(planTxt) + '</span>' + modes + '<button class="mw-b sm" data-a="pcClose"><span>' + esc(S('preclim_cancel')) + '</span></button>' +
        '<button class="mw-b sm ' + (blocked ? 'off' : 'p') + '" data-a="pcGo"' + (blocked ? ' disabled' : '') + '><span>' + esc(S('preclim_start')) + '</span></button></div></div></div>';
    }
    /** Sens de l'air de la clim avancée : visage, pieds, pare-brise ; grisé en AUTO, où la voiture le choisit (#314). */
    pcAirRow(mask, auto) {
      const b = (bit, ic, key) => '<button class="pcp-air' + (mask & bit ? ' on' : '') + '" data-a="pcClAir" data-v="' + bit + '"' + (auto ? ' disabled' : '') + ' aria-label="' + esc(S(key)) + '" aria-pressed="' + !!(mask & bit) + '">' + AIR_ICON[ic] + '</button>';
      return '<div class="pcp-row' + (auto ? ' dis' : '') + '"><span>' + esc(S('clim_section_airflow')) + '</span><div class="pcp-airs">' + b(AIR.FACE, 'face', 'clim_air_face') + b(AIR.FEET, 'feet', 'clim_air_feet') + b(AIR.WS, 'ws', 'clim_air_windshield_front') + '</div></div>';
    }
    /** Options cumulables : A/C, ECO et dégivrage arrière (les deux derniers si la voiture les expose). */
    pcOptRow(k) {
      const c = (v, key, on) => '<button class="pcp-chip' + (on ? ' on' : '') + '" data-a="pcClOpt" data-v="' + v + '" aria-pressed="' + !!on + '">' + esc(S(key)) + '</button>';
      return '<div class="pcp-row"><span>' + esc(S('rule_sec_options')) + '</span><div class="pcp-chips end">' + c('ac', 'clim_ac', k.ac) +
        (caps().ecoHvac !== false ? c('eco', 'clim_eco', k.eco) : '') + c('rear', 'clim_air_windshield_rear', k.air & AIR.REAR) + '</div></div>';
    }
    /**
     * Pop-up de charge (overlay_charge_popup.xml, 1140 × 400 dp) : à gauche le niveau, la barre qui
     * sert de curseur à la limite et l'heure de fin ; au milieu la courbe depuis le début de la
     * charge ; à droite puissance, énergie, autonomie gagnée, coût (crayon : prix de cette charge)
     * et durée.
     */
    chargePopupHtml(o) {
      const c = car(), ch = c.charge, st = state.stats;
      if (!ch) return this.chargeIdleHtml();
      const adj = chargeLimitAdjustable(), target = chargeTarget(), done = ch.done;
      const hm = (ms) => new Intl.DateTimeFormat(appLang() === 'en' ? 'en-GB' : appLang(), { hour: '2-digit', minute: '2-digit' }).format(ms);
      const dur = (ms) => { const m = Math.max(0, Math.round(ms / 60000)); return m >= 60 ? S('cluster_duration_hm', Math.floor(m / 60), m % 60) : S('cluster_duration_min', m); };
      const now = Date.now(), t0 = now - ch.simMs, rem = chargeRemainingMs(ch);
      const priceDef = ch.type === 'DC' ? st.priceDc : st.priceAc, price = ch.price != null ? ch.price : priceDef;
      const head = '<div class="ov-head">' + MW.bolt + '<div class="ov-title">' + esc(S(ch.stopped ? 'charge_popup_title_stopped' : done ? 'charge_popup_title_done' : 'charge_popup_title')) + '</div>' + this.cgButtons(ch) +
        '<span class="cgp-pill' + (done ? ' done' : '') + '">' + esc(S(ch.type === 'DC' ? 'charge_popup_type_dc' : 'charge_popup_type_ac')) + '</span>' +
        '<button class="ov-x" data-a="cgClose" aria-label="' + esc(S('nav_close')) + '">' + MW.close + '</button></div>';
      // La barre de batterie : un curseur de 40 à 100 % là où la limite se règle (le cran choisi
      // en gras, la poignée dessus), le niveau seul ailleurs ; un reflet court jusqu'au niveau visé.
      const W = 258, m = 16, X = (p) => m + (W - 2 * m) * clamp(p, 0, 100) / 100, col = done ? 'var(--dash-eco)' : 'var(--dash-accent)';
      const cid = 'cgp' + instances.indexOf(this);
      let bar = '<rect x="' + m + '" y="8" width="' + (W - 2 * m) + '" height="12" rx="6" style="fill:var(--dash-border)"/>' +
        '<rect x="' + m + '" y="8" width="' + (X(ch.soc) - m).toFixed(1) + '" height="12" rx="6" style="fill:' + col + '"/>';
      if (!done) bar += '<clipPath id="' + cid + '"><rect x="' + m + '" y="8" width="' + (X(target) - m).toFixed(1) + '" height="12" rx="6"/></clipPath>' +
        '<g clip-path="url(#' + cid + ')"><rect class="cgp-shine" x="' + (m - 26) + '" y="8" width="26" height="12" rx="6" style="--run:' + Math.round(X(target) - m + 26) + 'px;animation-delay:-' + (now % 1800) + 'ms"/></g>';
      if (adj) {
        const step = (W - 2 * m) / 10;
        [40, 50, 60, 70, 80, 90, 100].forEach((p) => {
          const xc = X(p), on = p === target;
          bar += '<line x1="' + xc.toFixed(1) + '" y1="26" x2="' + xc.toFixed(1) + '" y2="31" style="stroke:var(--text-secondary)" stroke-width="1.5"/>' +
            '<text x="' + xc.toFixed(1) + '" y="48" text-anchor="middle" font-size="13"' + (on ? ' font-weight="700" style="fill:var(--text-primary)"' : ' style="fill:var(--text-secondary)"') + '>' + p + '</text>';
        });
        bar += '<circle cx="' + X(target).toFixed(1) + '" cy="14" r="12" fill="#fff"/><circle cx="' + X(target).toFixed(1) + '" cy="14" r="10" fill="none" stroke-width="4" style="stroke:' + col + '"/>';
        // Zones de toucher, une par cran : la maquette se règle d'un toucher plutôt qu'en glissant.
        [40, 50, 60, 70, 80, 90, 100].forEach((p) => {
          const a = p === 40 ? 0 : X(p) - step / 2, b = p === 100 ? W : X(p) + step / 2;
          bar += '<rect class="cgp-hit" x="' + a.toFixed(1) + '" y="0" width="' + (b - a).toFixed(1) + '" height="54" fill="transparent" data-a="cgLimit" data-v="' + p + '"/>';
        });
      } else {
        bar += '<text x="' + m + '" y="48" font-size="13" style="fill:var(--text-secondary)">0</text>' +
          '<text x="' + (W - m) + '" y="48" text-anchor="end" font-size="13" font-weight="700" style="fill:var(--text-primary)">100</text>';
      }
      const hint = adj
        ? '<div class="cgp-hint">' + esc(o.hint === 'below' ? S('charge_popup_hint_below', o.hintPct) : o.hint === 'sending' ? S('charge_popup_hint_sending', o.hintPct) : S('charge_popup_hint')) + '</div>'
        : '<div class="cgp-note">' + MW.lock + '<span>' + esc(S('charge_popup_lfp_info')) + '</span></div>';
      const end = '<div class="cgp-end"><div class="cgp-lrow"><small>' + esc(S(done ? 'charge_popup_title_done' : 'charge_popup_end_label')) + '</small>' +
        '<b>' + esc(done ? hm(ch.doneAt || now) : rem != null ? hm(now + rem) : '–') + '</b></div>' +
        '<span>' + esc(done || rem == null ? S('charge_popup_until_unknown', target) : S('charge_popup_end_left', dur(rem), target)) + '</span></div>';
      const left = '<div class="ov-pan cgp-left" data-hl="cg-slider"><div class="cgp-lrow"><small>' + esc(S('charge_popup_battery')) + '</small><b class="cgp-soc">' + esc(this.num(ch.soc, 1)) + ' %</b></div>' +
        '<svg class="cgp-bar" width="' + W + '" height="54" aria-hidden="true">' + bar + '</svg>' + hint + this.cgCurrent(ch) + '<i></i>' + end + '</div>';
      const legend = '<div class="cgp-legend"><span><i style="background:var(--dash-accent)"></i>' + esc(S('charge_popup_legend_power')) + '</span>' +
        '<span><i style="background:var(--dash-eco)"></i>' + esc(S('charge_popup_legend_battery')) + '</span><em>' + esc(S('charge_popup_since', hm(t0))) + '</em></div>';
      const mid = '<div class="ov-pan cgp-mid" data-hl="cg-curve">' + legend + this.chargeCurve(ch, rem, target, adj, hm, t0) + '</div>';
      const row = (label, value, unit, sub, edit, hl) => '<div class="cgp-row"' + (hl ? ' data-hl="' + hl + '"' : '') + '><div><b>' + esc(label) + '</b>' + (sub ? '<small>' + esc(sub) + '</small>' : '') + '</div>' +
        '<span class="v">' + esc(value) + '</span>' + (unit ? '<span class="u">' + esc(unit) + '</span>' : '') +
        (edit ? '<button class="cgp-edit" data-a="cgPrice" aria-label="' + esc(S('charge_popup_price_title')) + '">' + MW.edit + '</button>' : '') + '</div>';
      const ed = o.editor;
      const right = ed
        ? '<div class="ov-pan cgp-right ed" data-hl="cg-cost"><div class="cgp-edhead"><b>' + esc(S('charge_popup_price_title')) + '</b><span>' + ch.type + '</span>' +
          '<button class="cgp-x" data-a="cgPriceCancel" aria-label="' + esc(S('nav_close')) + '">' + MW.close + '</button></div>' +
          '<div class="mw-price cgp-price"><button class="mw-step" data-a="cgPriceStep" data-v="-1" data-rep>' + MW.minus + '</button><div><b>' + esc(this.price(ed.val)) + '</b><span>' + esc(st.currency) + '/kWh</span></div>' +
          '<button class="mw-step" data-a="cgPriceStep" data-v="1" data-rep>' + MW.plus + '</button></div>' +
          '<div class="ov-seg cgp-steps">' + ed.steps.map((x, i) => '<button' + (i === ed.stepI ? ' class="on"' : '') + ' data-a="cgPricePas" data-v="' + i + '">±' + esc(this.price(x)) + '</button>').join('') + '</div>' +
          '<div class="cgp-cost"><span>' + esc(S('charge_popup_cost')) + '</span><b>' + esc(this.num(ch.kwh * ed.val, 2) + ' ' + st.currency) + '</b>' +
          (Math.abs(ed.val - price) > 1e-9 ? '<s>' + esc(this.num(ch.kwh * price, 2)) + '</s>' : '') + '</div>' +
          '<small class="cgp-note2">' + esc(S('charge_popup_price_note')) + '</small><i></i>' +
          '<div class="cgp-edacts"><button class="mw-b" data-a="cgPriceDef"><span>' + esc(S('stats_tariff_default')) + '</span></button><button class="mw-b p" data-a="cgPriceOk"><span>' + esc(S('charge_popup_price_ok')) + '</span></button></div></div>'
        : '<div class="ov-pan cgp-right">' +
          row(S('charge_popup_power'), done ? '–' : this.num(ch.kw, 1), 'kW', S('charge_popup_power_max', this.num(ch.kwMax, 1))) +
          row(S('charge_popup_energy'), '+' + this.num(ch.kwh, 1), 'kWh') +
          row(S('charge_popup_range'), '+' + Math.max(0, rangeKm(ch.soc) - ch.range0), 'km') +
          row(S('charge_popup_cost'), this.num(ch.kwh * price, 2), st.currency,
            ch.price != null ? S('charge_popup_tariff_fixed', this.price(price), st.currency) : S('charge_popup_tariff_default', this.price(price), st.currency, ch.type), true, 'cg-cost') +
          row(S('charge_popup_duration'), dur(ch.simMs), '', S('charge_popup_since_time', hm(t0))) + '</div>';
      return '<div class="a-scrim" data-a="cgBg"><div class="ov-card cgp" data-hl="charge-popup">' + head + '<div class="cgp-body">' + left + mid + right + '</div></div></div>';
    }
    /**
     * Courbe (ChargeCurveView) : la puissance (aire bleue, axe de gauche, son haut = la puissance
     * max atteinte) et le niveau (ligne verte, axe de droite) depuis le début de la charge, la
     * limite en pointillé gris, et le pointillé vert du niveau actuel jusqu'à la limite à l'heure
     * de fin estimée.
     */
    chargeCurve(ch, rem, target, adj, hm, t0) {
      const W = 515, H = 262, gl = 34, gr = W - 30, gt = 8, gb = H - 22, l = gr - gl, h = gb - gt;
      const el = ch.simMs, total = Math.max(60000, el + (rem || 0));
      const top = Math.max(ch.kwMax, ...ch.pts.map((p) => p.kw)) || 10;
      const X = (t) => gl + l * clamp(t / total, 0, 1), Yk = (k) => gb - h * clamp(k / top, 0, 1), Ys = (v) => gb - h * clamp(v / 100, 0, 1);
      const f = (v) => v.toFixed(1);
      const lab = (k) => (k === 0 ? '0' : top < 10 ? this.num(k, 1) : String(Math.round(k)));
      const tx = (x, y, t, anchor, style) => '<text x="' + f(x) + '" y="' + f(y) + '" text-anchor="' + anchor + '" style="fill:var(--text-secondary)' + (style || '') + '">' + esc(t) + '</text>';
      let g = '';
      if (!ch.done && rem != null) g += '<rect x="' + f(X(el)) + '" y="' + gt + '" width="' + f(gr - X(el)) + '" height="' + h + '" style="fill:var(--text-primary);fill-opacity:.03"/>';
      for (let i = 0; i <= 4; i++) g += '<line x1="' + gl + '" y1="' + f(gt + h * i / 4) + '" x2="' + gr + '" y2="' + f(gt + h * i / 4) + '" style="stroke:var(--dash-border)"/>';
      [0, top / 2, top].forEach((k) => { g += tx(gl - 6, Yk(k) + 4, lab(k), 'end'); });
      [0, 50, 100].forEach((v) => { g += tx(gr + 6, Ys(v) + 4, String(v), 'start'); });
      g += tx(gl, H - 4, hm(t0), 'start') + tx(gl + l / 2, H - 4, hm(t0 + total / 2), 'middle') + tx(gr, H - 4, hm(t0 + total), 'end');
      if (adj) g += '<line x1="' + gl + '" y1="' + f(Ys(target)) + '" x2="' + gr + '" y2="' + f(Ys(target)) + '" stroke-width="1.5" stroke-dasharray="6 5" style="stroke:var(--text-secondary)"/>' +
        tx(gr - 4, Ys(target) - 6, S('charge_popup_target', target), 'end');
      const pts = ch.pts;
      if (pts.length) {
        const kwLine = pts.map((p, i) => (i ? 'L' : 'M') + f(X(p.t)) + ' ' + f(Yk(p.kw))).join('');
        g += '<path d="M' + f(X(pts[0].t)) + ' ' + gb + kwLine.replace(/^M/, 'L') + 'L' + f(X(pts[pts.length - 1].t)) + ' ' + gb + 'Z" style="fill:var(--dash-accent);fill-opacity:.2"/>' +
          '<path d="' + kwLine + '" fill="none" stroke-width="2.5" stroke-linejoin="round" style="stroke:var(--dash-accent)"/>' +
          '<path d="' + pts.map((p, i) => (i ? 'L' : 'M') + f(X(p.t)) + ' ' + f(Ys(p.soc))).join('') + '" fill="none" stroke-width="2.5" stroke-linejoin="round" style="stroke:var(--dash-eco)"/>';
      }
      if (!ch.done && rem != null && target > ch.soc) g += '<line x1="' + f(X(el)) + '" y1="' + f(Ys(ch.soc)) + '" x2="' + gr + '" y2="' + f(Ys(target)) + '" stroke-width="2" stroke-dasharray="2 5" style="stroke:var(--dash-eco);stroke-opacity:.55"/>';
      if (!ch.done) {
        const last = pts[pts.length - 1];
        g += '<line x1="' + f(X(el)) + '" y1="' + gt + '" x2="' + f(X(el)) + '" y2="' + gb + '" stroke-dasharray="2 4" style="stroke:var(--text-secondary)"/>' +
          (last ? '<circle cx="' + f(X(el)) + '" cy="' + f(Yk(last.kw)) + '" r="4" style="fill:var(--text-primary)"/>' : '') +
          '<circle cx="' + f(X(el)) + '" cy="' + f(Ys(ch.soc)) + '" r="4" style="fill:var(--dash-eco)"/>';
      }
      return '<svg class="cgp-curve" width="' + W + '" height="' + H + '" font-size="12" aria-hidden="true">' + g + '</svg>';
    }
    /**
     * Bandeaux : une question posée en bas de l'écran, sans le cacher. Ce qui est touché ailleurs va
     * à l'application du dessous — le bandeau n'assombrit ni ne bloque rien. Le décompte est écrit
     * sur le bouton qui vaut « non » : c'est lui que le délai déclenche.
     */
    bannerHtml(o, nav) {
      const cd = '<span data-cd>' + esc(this.cdText(o)) + '</span>';
      const box = (hl, inner) => '<div class="a-bannerbox"><div class="a-banner" data-hl="' + hl + '">' + inner + '</div></div>';
      if (o.type === 'confirm') {
        const p = state.profiles.find((x) => x.id === o.profileId), bat = o.battery;
        const unit = bat ? '%' : '°C', value = bat ? bat.soc : o.temp, thr = (bat ? bat.thr : o.thr) + ' ' + unit;
        const kf = (i) => (nav && o.focus === i ? ' ov-foc' : '');
        return box('confirm', (bat ? MW.battery : MW.temperature) +
          '<div class="bn-meas"><div><b>' + esc(this.num(+value, 1)) + '</b><span>' + unit + '</span></div><small>' + esc(S(!bat && o.dir === 'ABOVE' ? 'automation_confirm_above' : 'automation_confirm_below', thr)) + '</small></div><i class="bn-sep"></i>' +
          '<div class="bn-main"><small>' + esc(S('automation_confirm_question')) + '</small><div class="bn-line"><b>' + esc(p ? p.name : '?') + '</b>' + (p ? modePill(p) : '') + '</div></div>' +
          '<button class="bn-b' + kf(0) + '" style="width:170px" data-a="cfNo"><b>' + esc(S('automation_confirm_no')) + '</b>' + cd + '</button>' +
          '<button class="bn-b p' + kf(1) + '" style="width:170px" data-a="cfYes"><b>' + esc(S('automation_confirm_yes')) + '</b></button>');
      }
      if (o.type === 'update') {
        return box('upd-overlay', MW.update + '<div class="bn-main"><small>' + esc(S('update_overlay_title')) + '</small><div class="bn-line"><span class="mw-pillv">' + esc(APP_VERSION) + '</span>' + MW.arrow + '<span class="mw-pillv acc">2.x.x</span>' +
          '<button class="bn-link" data-a="upDisable">' + esc(S('update_overlay_disable')) + '</button></div></div>' +
          '<button class="bn-b" style="width:150px" data-a="upLater"><b>' + esc(S('update_later_btn')) + '</b>' + cd + '</button>' +
          '<button class="bn-b" style="width:200px" data-a="upSkip"><b>' + esc(S('update_overlay_skip')) + '</b></button>' +
          '<button class="bn-b p" style="width:200px" data-a="upInstall">' + MW.update + '<b>' + esc(S('update_overlay_install')) + '</b></button>');
      }
      if (o.type === 'power') {
        const park = o.park;
        return box('power-banner', '<span class="bn-ico ' + (park ? 'danger' : 'warn') + '">' + (park ? MW.power : MW.park) + '</span>' +
          '<div class="bn-main"><b class="bn-title">' + esc(S(park ? 'vehicle_power_banner_title' : 'vehicle_power_banner_impossible')) + '</b><small>' + esc(S(park ? 'vehicle_power_banner_msg' : 'vehicle_power_need_park')) + '</small></div>' +
          '<button class="bn-b" style="width:190px" data-a="pwCancel"><b>' + esc(S(park ? 'vehicle_power_dialog_cancel' : 'nav_close')) + '</b>' + cd + '</button>' +
          (park ? '<button class="bn-b d" style="width:190px" data-a="powerOk">' + MW.power + '<b>' + esc(S('vehicle_power_dialog_confirm')) + '</b></button>' : ''));
      }
      return '';
    }

    // ── Fenêtres de l'application ──────────────────────────────────────────
    // Présentation de la 2.6.8 (AppDialog et dialog_*.xml) : une carte arrondie sans décor, dessinée
    // aux dimensions de l'application puis réduite d'un bloc (.mw, zoom) pour tenir dans la maquette.
    price(v) { return Math.abs(v) < 10 ? this.num(v, 3) : v.toLocaleString(appLang() === 'en' ? 'en-GB' : appLang(), { maximumFractionDigits: 2, useGrouping: false }); }
    // ══ 2.7.0 : Raccourcis ═══════════════════════════════════════════════════
    /**
     * Onglet Raccourcis 2.7.0 : « Boutons physiques » d'abord, puis les pages de réglage des
     * fonctions attribuées ; l'interrupteur « Activer » (touches du volant) au bout des pastilles.
     */
    shortcutsHtml() {
      const sc = state.sc;
      const tabs = [
        { id: 'classic', label: S('shortcuts_cat_classic'), icon: 'steering', page: this.wheelPage(), hl: 'sc-wheel' },
        { id: 'onepedal', label: S('shortcuts_cat_onepedal'), icon: 'pedal', page: this.assigned('ONE_PEDAL') ? this.scOnePedal() : '', hl: 'sc-sub-onepedal' },
        { id: 'adas', label: S('shortcuts_cat_adas'), icon: 'shield', page: this.assigned('ADAS_CYCLE') && caps().known ? this.scAdasCfg() : '', hl: 'sc-sub-adas' },
        { id: 'regen', label: S('shortcuts_cat_regen_cycle'), icon: 'repeat', page: this.assigned('REGEN_CYCLE') ? this.scRegen() : '', hl: 'sc-sub-regen' },
        { id: 'drivemode', label: S('shortcuts_cat_drive_cycle'), icon: 'steering', page: this.assigned('DRIVE_MODE_CYCLE') ? this.scDriveCycle() : '', hl: 'sc-sub-drivemode' },
        { id: 'profiles', label: S('shortcuts_cat_profile_cycle'), icon: 'users', page: this.assigned('PROFILE_CYCLE') ? this.scProfiles() : '', hl: 'sc-sub-profiles' },
        { id: 'sources', label: S('shortcuts_cat_audio_cycle'), icon: 'music', page: this.assigned('AUDIO_SOURCE_CYCLE') ? this.scSources() : '', hl: 'sc-sub-sources' },
        // Garde-voiture : page toujours là (réglages joignables avant d'attribuer l'action).
        { id: 'preclim', label: S('shortcuts_cat_preclim'), icon: 'preclim', page: caps().known && caps().clim ? this.scPreclim() : '', hl: 'sc-sub-preclim' },
        { id: 'quick', label: S('shortcuts_cat_quick'), icon: 'cat_adjust', page: this.assigned('QUICK_SETTINGS') || this.ui.qsPage ? this.scQuick() : '', hl: 'sc-sub-quick' },
        { id: 'floating', label: S('shortcuts_cat_floating'), icon: 'circle_dot', page: this.scFloating(), hl: 'sc-floating' },
        { id: 'custom', label: S('shortcuts_cat_custom'), icon: 'wand', page: this.scCustom(), hl: 'sc-custom' }
      ];
      const cur = tabs.find((t) => t.id === this.ui.tabs.sc && t.page)?.id || 'classic';
      this.ui.tabs.sc = cur;
      const master = cur === 'classic' ? '<div class="a-master" data-hl="sc-master"><span>' + esc(S('shortcuts_enabled_short')) + '</span>' + sw(sc.enabled, 'scOn') + '</div>' : '';
      const cfg = ['onepedal', 'adas', 'regen', 'drivemode', 'profiles', 'sources', 'preclim'].includes(cur);
      return '<div class="a-page sc-page">' + this.railLayout('sc', tabs, cfg ? 'sc-pages sc-cfg' : 'sc-pages', master) + '</div>';
    }
    /** Fonction attribuée à une touche, une bulle ou (Réglages rapides) une automatisation. */
    assigned(action) {
      const sc = state.sc;
      if (Object.values(sc.map).includes(action) || sc.adv.some((x) => x.action === action)) return true;
      if (Object.values(state.floating.sets).some((set) => flAll(set).some((b) => b.action === action))) return true;
      return state.rules.list.some((r) => JSON.stringify(r.act).indexOf('"a":"' + action + '"') >= 0);
    }
    /** Touches des cartes : les deux ★, celles qui portent un raccourci avancé, celles ajoutées par capture. */
    wheelKeys() {
      const ks = [17, 286];
      state.sc.adv.forEach((x) => { const c = x.key === 18 ? 286 : x.key; if (!ks.includes(c)) ks.push(c); });
      (state.sc.keys || []).forEach((c) => { if (!ks.includes(c)) ks.push(c); });
      return ks;
    }
    /** Une ★ passe en capture avancée dès qu'elle a un double appui ou un réglage par profil (WheelButtonsPage.migrer). */
    starAdv(code) { return state.sc.adv.some((x) => x.key === code || (code === 286 && x.key === 18)); }
    /** Ce que fait (touche, appui) pour la portée réglée : { action, extra, inherited, locked }. */
    wheelSlot(code, press, scope) {
      const sc = state.sc, capture = sc.advOn && sc.advService;
      if (isStar(code) && !this.starAdv(code)) {
        if (press === 'double' || scope) return { locked: !capture, action: 'NONE' };
        const slot = starSlot(code) + '_' + press;
        return { action: sc.map[slot] || 'NONE', extra: sc.extra[slot] };
      }
      if (!capture) return { locked: true, action: 'NONE' };
      const list = sc.adv.filter((x) => (x.key === code || (code === 286 && x.key === 18)) && x.press === press);
      const own = list.find((x) => (x.scope || '') === (scope || ''));
      if (own) return { action: own.action, extra: own };
      const all = scope ? list.find((x) => !x.scope) : null;
      return { action: 'NONE', inherited: all || null };
    }
    /** Écrit (touche, appui, portée) ; une ★ réglée au-delà du simple / long recopie d'abord ses deux appuis. */
    setWheel(code, press, scope, action, extra) {
      const sc = state.sc;
      if (isStar(code) && !this.starAdv(code)) {
        if (press !== 'double' && !scope) {
          const slot = starSlot(code) + '_' + press;
          sc.map[slot] = action; if (extra) sc.extra[slot] = extra; else delete sc.extra[slot];
          return commit();
        }
        ['single', 'long'].forEach((p) => {
          const slot = starSlot(code) + '_' + p, a = sc.map[slot];
          if (a && a !== 'NONE') sc.adv.push(Object.assign({ key: code, press: p, action: a, scope: null }, sc.extra[slot] || {}));
          sc.map[slot] = 'NONE'; delete sc.extra[slot];
        });
      }
      sc.adv = sc.adv.filter((x) => !((x.key === code || (code === 286 && x.key === 18)) && x.press === press && (x.scope || '') === (scope || '')));
      if (action !== 'NONE') sc.adv.push(Object.assign({ key: code, press, action, scope: scope || null }, extra || {}));
      commit();
    }
    wheelName(code) { return (state.sc.keyNames || {})[code] || keyName(code); }
    /** Page « Boutons physiques » (WheelButtonsPage) : état de la capture, portée, une carte par touche. */
    wheelPage() {
      const sc = state.sc, u = this.ui, capture = sc.advOn && sc.advService;
      if (!capture) u.wkScope = '';
      const scope = u.wkScope || '';
      const status = !sc.advService ? ['wheel_status_service_off', 'advGrant', 'wheel_open_settings', 'warn']
        : sc.advOn ? ['wheel_status_on', 'advOn', 'wheel_disable', 'ok'] : ['wheel_status_off', 'advOn', 'wheel_enable', ''];
      let h = '<div class="wk-status ' + (status[3] || 'warn') + '" data-hl="adv-service"><span class="lbl">' + esc(S(status[0])) + '</span>' +
        '<button class="b sm' + (status[3] === 'ok' ? '' : ' primary') + '" data-a="' + status[1] + '">' + esc(S(status[2])) + '</button></div>';
      if (capture && state.profiles.length) {
        h += '<div class="wk-scope" data-hl="adv-scope" data-sk="wk-scope"><span class="a-sub">' + esc(S('wheel_scope_label')) + '</span><div class="cl-chips">' +
          [{ id: '', name: S('adv_sc_all_profiles') }].concat(state.profiles).map((p) => '<button class="cl-chip' + (scope === p.id ? ' on' : '') + '" data-a="wkScope" data-v="' + p.id + '">' + esc(p.name) +
            (p.id && p.id === state.activeProfileId ? ' ●' : '') + '</button>').join('') + '</div></div>';
      }
      const presses = [['single', 'shortcuts_press_single'], ['long', 'shortcuts_press_long'], ['double', 'wheel_press_double']];
      h += '<div class="wk-grid">' + this.wheelKeys().map((code) => {
        const rows = presses.map(([p, key]) => {
          const sl = this.wheelSlot(code, p, scope);
          const sel = sl.locked ? '<span class="wk-locked">🔒 ' + esc(S('wheel_locked')) + '</span>'
            : this.actionSelect(sl.action, 'wkSel', 'data-key="' + code + '" data-press="' + p + '"', sl.extra) + (sl.inherited ? '<span class="wk-inh">' + esc(S('wheel_inherited_fmt', this.actionLabel(sl.inherited.action, sl.inherited))) + '</span>' : '');
          return '<div class="wk-row' + (sl.locked ? ' locked' : '') + '"><span class="wk-p">' + esc(S(key)) + '</span><div class="wk-v' + (sl.action !== 'NONE' ? ' assigned' : '') + '">' + sel + '</div></div>';
        }).join('');
        return '<div class="a-card wk-card" data-hl="' + (code === 17 ? 'sc-btn1' : code === 286 ? 'sc-btn2' : 'wk-key') + '"><div class="wk-head"><span class="wk-t">' + esc(this.wheelName(code)) + '</span>' +
          '<button class="wk-menu" data-a="wkMenu" data-v="' + code + '" aria-label="' + esc(S('rule_menu_title')) + '">⋮</button></div>' + rows + '</div>';
      }).join('') +
        '<button class="a-card wk-add' + (u.adv.rec ? ' rec' : '') + (sc.advService ? '' : ' dis') + '" data-a="wkAdd" data-hl="adv-key"' + (sc.advService ? '' : ' disabled') + '><b>' + esc(u.adv.rec ? S('wheel_capture_title') : '+ ' + S('wheel_add_key')) + '</b><small>' + esc(u.adv.rec ? S('wheel_capture_msg') : S('wheel_add_key_hint')) + '</small></button></div>';
      if (capture) h += '<div class="a-desc" style="color:var(--dash-warn)">⚠ ' + esc(S('adv_sc_claimed_warning')) + '</div>';
      return h;
    }
    /** Page « Cycle des modes » (#207) : même patron que le cycle de régénération. */
    scDriveCycle() {
      const u = this.ui;
      if (!u.driveDraft) u.driveDraft = driveOrder().slice();
      const d = u.driveDraft;
      const btn = (m) => this.scCycleOption('dcToggle', m, driveName(m), d.indexOf(m));
      return '<div class="a-sec" data-hl="sc-drivemode"><div class="a-h">' + esc(S('shortcuts_action_drive_cycle')) + '</div>' +
        '<div class="a-desc">' + esc(S('shortcuts_cfg_drive_hint')) + '</div>' +
        '<div class="a-grid g5 sc-cycle-options">' + DRIVE.map(btn).join('') + '</div>' +
        this.scCycleFooter(d.map(driveName), 'shortcuts_cfg_drive_min', 'dcClear', 'dcSave') + '</div>';
    }
    /** QuickSettingsPage : tuiles dans l'ordre, catalogue par catégorie et aperçu en quatre colonnes. */
    scQuick() {
      const mine = qtTiles(), k = caps();
      const groups = QT_GROUPS.map(([label, icon, tiles]) => [label, icon, tiles.filter((t) => QT[t].ok(k))])
        .filter(([, , tiles]) => tiles.length)
        // Raccourcis perso (#326) : toujours proposée ; vide, elle renvoie vers leur page.
        .concat([['shortcuts_cat_custom', 'bolt', state.sc.custom.map((x) => 'CUSTOM:' + x.id)]]);
      const current = groups.find(([label]) => label === this.ui.qsCat) || groups[0];
      const head = (key, extra = '') => '<div class="a-h sc-quick-head"><span>' + esc(S(key)) + '</span>' + extra + '</div>';
      const row = (t, i) => {
        const perso = !!qtCustom(t), all = perso ? [] : QT[t].opts(), kept = perso ? [] : qtOptions(t).map(([v]) => v);
        const values = all.length > 2 ? '<div class="qs-values"><div class="qs-values-head"><span>' +
          esc(S('quick_values_label')) + '</span>' + (kept.length === 2 ? '<span>' + esc(S('quick_values_toggle')) + '</span>' : '') +
          '</div><div class="cl-chips">' + all.map(([v, label]) => '<button class="cl-chip' + (kept.includes(v) ? ' on' : '') +
            '" data-a="qsOption" data-x="' + t + '" data-v="' + esc(JSON.stringify(v)) + '" aria-pressed="' + kept.includes(v) +
            '">' + esc(label) + '</button>').join('') + '</div></div>' : '';
        return '<div class="qs-entry"><div class="qs-row"><span class="qs-rank">' + (i + 1) + '</span><span class="lbl">' +
          esc(qtName(t)) + '</span>' + (QT[t]?.stop ? '<span class="qs-stop">' + esc(S('quick_stopped_only')) + '</span>' : '') +
          '<button class="b sm" data-a="qsUp" data-v="' + i + '"' + (i ? '' : ' disabled') + '>↑</button>' +
          '<button class="b sm" data-a="qsDown" data-v="' + i + '"' + (i < mine.length - 1 ? '' : ' disabled') + '>↓</button>' +
          '<button class="b sm" data-a="qsDel" data-v="' + t + '">−</button></div>' + values + '</div>';
      };
      const tile = (t) => {
        const added = mine.includes(t);
        return '<button class="b qs-catalog-tile" data-a="qsAdd" data-v="' + t + '"' +
          (added || mine.length >= QT_MAX ? ' disabled' : '') + '><span>' + esc(qtName(t)) + '</span>' +
          (QT[t]?.stop ? '<small>' + esc(S('quick_stopped_only')) + '</small>' : '') + '<b>' + (added ? '✓' : '+') + '</b></button>';
      };
      const cats = groups.map(([label, icon]) => '<button class="cl-chip' + (current?.[0] === label ? ' on' : '') +
        '" data-a="qsCat" data-v="' + label + '">' + (icon === 'battery' ? MW.battery : ico(icon)) + esc(S(label)) + '</button>').join('');
      const preview = mine.map((t) => '<div class="qs-tile"><span>' + esc(qtName(t)) + '</span><b>' + esc(qtCustom(t) ? S('quick_action_run') : qtValue(t)) + '</b></div>').join('') +
        (mine.length < QT_MAX ? '<div class="qs-tile qs-add">+ ' + esc(S('quick_choose_tiles')) + '</div>' : '');
      return '<div class="sc-quick-columns"><div class="a-sec" data-hl="qs-mine">' +
        head('quick_card_mine', '<span>' + mine.length + ' / ' + QT_MAX + '</span>') +
        '<div class="a-desc">' + esc(S('quick_hint_mine')) + '</div><div class="qs-order">' + mine.map(row).join('') + '</div></div>' +
        '<div class="a-sec" data-hl="qs-add">' + head('quick_card_add', '<span>' + esc(S('quick_by_firmware')) + '</span>') +
        '<div class="qs-cats cl-chips" data-sk="qs-cats">' + cats + '</div><div class="a-grid g3 qs-catalog">' +
        (current ? current[2].map(tile).join('') : '') + '</div>' +
        (current && current[0] === 'shortcuts_cat_custom' && !current[2].length ? '<div class="a-desc">' + esc(S('quick_custom_empty')) +
          '</div><div class="qs-actions"><button class="b" data-a="qsGoCustom">' + esc(S('shortcuts_cat_custom')) + '</button></div>' : '') +
        '<div class="qs-actions"><button class="b" data-a="qsDefaults">' +
        esc(S('quick_defaults')) + '</button></div></div></div>' +
        '<div class="a-sec" data-hl="qs-preview">' + head('quick_card_preview') + '<div class="qs-grid">' + preview +
        '</div><div class="qs-actions"><button class="b primary" data-a="qsOpen">' + esc(S('quick_title')) + '</button></div></div>';
    }

    // ── Pop-up Réglages rapides (QuickSettingsOverlay) ───────────────────────
    openQuick() {
      this.closeOverlay();
      this.ui.overlay = { type: 'quick', left: popupDelay(), total: popupDelay(), sel: null };
      this.startCountdown(() => this.closeOverlay());
      this.render();
    }
    toggleQuick() { const o = this.ui.overlay; if (o && o.type === 'quick') return this.closeOverlay(); this.openQuick(); }
    quickHtml(o) {
      const tiles = qtTiles(), moving = car().speed > 3;
      const grid = tiles.map((t, i) => {
        // Raccourci perso (#326) : « Lancer », puis « Lancé » un instant ; la fenêtre reste ouverte.
        if (qtCustom(t)) return '<div class="qs-cell"><button class="qs-tile' + (o.ran === t ? ' lit' : '') + '" data-a="qsRun" data-v="' + esc(t) + '"><span>' +
          esc(qtName(t)) + '</span><b>' + esc(S(o.ran === t ? 'quick_action_done' : 'quick_action_run')) + '</b></button></div>';
        const off = moving && QT[t].stop, opts = qtOptions(t), two = opts.length === 2, yn = two && opts.some(([v]) => v === true);
        const lit = yn && QT[t].get() === true;
        // Bulle des valeurs, accrochée à la tuile (au-dessus ; en dessous pour la première rangée).
        const cur = QT[t].get();
        const bub = o.sel === t ? '<div class="qs-bub' + (i < 4 ? ' below' : '') + '">' + opts.map(([v, lab]) => '<button class="' + (v === cur ? 'on' : '') + '" data-a="qsSet" data-v="' + esc(JSON.stringify(v)) + '">' + esc(lab) + '</button>').join('') + '</div>' : '';
        return '<div class="qs-cell"><button class="qs-tile' + (o.sel === t ? ' on' : '') + (two ? ' two' : '') + (lit ? ' lit' : '') + (off ? ' dis' : '') + '" data-a="qsTile" data-v="' + t + '"' + (off ? ' disabled' : '') + '><span>' + esc(S(QT[t].key)) + (two ? ' <i class="qs-tg">⇄</i>' : '') + '</span><b>' + esc(qtValue(t)) + '</b>' +
          (off ? '<small>' + esc(S('quick_stopped_only')) + '</small>' : '') + '</button>' + bub + '</div>';
      }).join('') + (tiles.length < QT_MAX ? '<div class="qs-cell"><button class="qs-tile qs-add" data-a="qsConfigure">+ ' + esc(S('quick_choose_tiles')) + '</button></div>' : '');
      return '<div class="a-scrim" data-a="qsBg"><div class="ov-card qs-card" data-a="qsCard" data-hl="quick-popup"><div class="ov-head">' + ico('cat_adjust') + '<div class="ov-title">' + esc(S('quick_title')) + '</div>' +
        '<span class="ov-cd" data-cd>' + esc(S('quick_closes_in', o.left)) + '</span><button class="ov-x" data-a="qsClose" aria-label="' + esc(S('nav_close')) + '">' + MW.close + '</button></div>' +
        '<div class="qs-grid">' + grid + '</div></div></div>';
    }

    // ══ 2.7.0 : Automatisation (6 pastilles) et Mes automatisations ═══════════
    automationTabs(cards) {
      const k = caps();
      return this.railLayout('auto', [
        { label: S('nav_profiles'), icon: 'users', page: cards.p1 + cards.p2 },
        { label: S('clim_card_title'), icon: 'temperature', page: cards.c5 + cards.c4 },
        { label: S('automation_cat_screen'), icon: 'sun', page: cards.c3 },
        { label: S('automation_cat_leave'), icon: 'door_exit', page: this.windowsCard() + this.doorCard() },
        { label: S('sound_title'), icon: 'music', page: k.door ? cards.c6 : '' },
        { id: 'rules', label: S('rule_page_title'), icon: 'branch', page: this.rulesPage(), hl: 'auto-rules' }
      ], 'auto-pages');
    }
    /** Page « Mes automatisations » (CustomRulesPage) : interrupteur général, liste, outils. */
    rulesPage() {
      const R = state.rules, u = this.ui;
      const tool = (key, a) => '<button class="rl-tool" data-a="' + a + '">' + esc(S(key)) + '</button>';
      const head = '<div class="rl-head" data-hl="rules-head"><div class="a-row"><span class="a-title">' + esc(S('rule_page_title')) +
        '</span><span class="rl-count">' + esc(S('rule_count_fmt', R.list.length, RULES_MAX)) + '</span>' +
        '<button class="b solid rl-new" data-a="rNew" data-hl="rules-new">' + esc(S('rule_new')) + '</button></div>' +
        '<div class="a-row rl-tools-row" data-hl="rules-tools"><span class="lbl" style="flex:0 0 auto">' + esc(S('rule_engine_switch')) + '</span>' + sw(R.engine, 'rEngine') + '<span style="flex:1"></span>' +
        tool('rule_tool_history', 'rHist') + tool('rule_tool_variables', 'rVars') + tool('rule_tool_places', 'rPlaces') + tool('abrp_tool', 'rAbrp') +
        tool('rule_tool_export', 'rExport') + tool('rule_tool_import', 'rImport') + '</div></div>';
      const list = R.list.length ? R.list.map((r) => {
        const off = !r.on || !R.engine;
        // Compteurs en pastilles (lancées, ignorées en orange), cachés à zéro.
        const pills = (r.runs ? '<span class="rl-pill">' + esc(P('rule_runs_count', r.runs)) + '</span>' : '') + (r.skips ? '<span class="rl-pill warn">' + esc(P('rule_skips_count', r.skips)) + '</span>' : '');
        return '<div class="a-card rl-card' + (off ? ' off' : '') + '" data-hl="rule-card"><div class="a-row"><span class="a-title rl-name" data-a="rEdit" data-v="' + r.id + '">' + esc(r.name) + '</span>' + pills + sw(r.on, 'rOn', false, r.id) + '</div>' +
          '<div class="rl-sum">' + esc(rSummary(r)) + '</div><div class="rl-foot"><span class="a-desc">' + esc(r.last ? S('rule_last_run_actions_fmt', r.last.at, P('rule_actions_ok', r.last.ok) + (r.last.sent ? ', ' + P('rule_actions_sent', r.last.sent) : ''), r.last.ko) : S('rule_never_run')) +
          (r.missing ? '<span class="rl-skip" data-hl="rule-links">' + esc(P('rule_links_missing', r.missing)) + '</span>' : '') +
          (r.skip ? '<span class="rl-skip">' + esc(S('rule_last_skip_fmt', r.skip.at, r.skip.why)) + '</span>' : '') + '</span>' +
          '<button class="b sm primary" data-a="rEdit" data-v="' + r.id + '">' + esc(S('rule_menu_edit')) + '</button><button class="b sm" data-a="rTest" data-v="' + r.id + '">' + esc(S('rule_test')) + '</button>' +
          '<button class="b sm" data-a="rShare" data-v="' + r.id + '" data-hl="rule-share">' + esc(S('rule_share')) + '</button>' +
          '<button class="b sm danger" data-a="rDel" data-v="' + r.id + '">' + esc(S('rule_delete')) + '</button></div></div>';
      }).join('') : '<div class="a-desc" style="text-align:center;padding:20px">' + esc(S('rule_empty')) + '</div>';
      return head + list;
    }
    /** Éditeur (CustomRuleEditFragment) : une colonne Quand / Et si / Alors / Options, rien d'écrit avant Enregistrer. */
    ruleEditHtml() {
      const e = this.ui.rEdit; if (!e) return '';
      const r = e.rule;
      rNormalizeActions(r.act);
      const conditionModes = (path, current) => '<div class="rl-condition-mode"><span>' + esc(S('rule_group_prefix')) +
        '</span><div class="ov-seg rv-seg">' + Object.keys(rGroups).map((op) => '<button class="' + (op === (current || 'all') ? 'on' : '') +
          '" data-a="rCondOp" data-v="' + path + '|' + op + '">' + esc(S('rule_group_' + op)) + '</button>').join('') + '</div></div>';
      const line = (kind, path, i, it, depth) => {
        const pv = kind + '|' + path + '|' + i;
        // Un seul ⋮ par ligne, comme l'éditeur : Modifier, Monter, Descendre, Dupliquer, Copier, Couper, Supprimer.
        const tools = '<button class="rl-more" data-a="rLineMenu" data-v="' + pv + '" aria-label="⋮">⋮</button>';
        let h = '<div class="rl-line"' + (kind === 'act' && it.k === 'confirm' ? ' data-hl="rule-confirm"' : '') + ' style="margin-left:' + depth * 26 + 'px"><button class="rl-txt" data-a="rEditLine" data-v="' + kind + '|' + path + '|' + i + '">' + esc(rTxt(kind, it)) + '</button>' + tools + '</div>';
        // « Bouton, bulle ou automatisation » : ce qui la lance (RuleLaunchers), ou comment la lancer.
        if (kind === 'trg' && it.k === 'manual') {
          const by = this.ruleLaunchers(r.id);
          h += '<div class="a-desc rl-by" style="margin-left:' + (depth * 26 + 12) + 'px">' + esc(by.length ? S('rule_manual_by_fmt', by.join(', ')) : S('rule_manual_none')) + '</div>';
        }
        if (kind === 'cond' && it.k === 'group') h += branch('cond', 'children', null, it.children);
        if (kind === 'act' && it.k === 'if') h += branch('cond', 'conditions', 'rule_if_condition', it.conditions);
        if (kind === 'act' && it.k === 'wait_until') h += branch('cond', 'until', 'rule_if_condition', it.until);
        if (kind === 'act' && (it.k === 'if' || it.k === 'repeat')) h += branch('act', 'then', it.k === 'if' ? 'rule_sec_then' : null, it.then);
        if (kind === 'act' && it.k === 'if') h += branch('act', 'else', 'rule_if_else', it.else);
        // Question (#301) : Si Oui, Si Non, Sans réponse, puis la suite.
        if (kind === 'act' && it.k === 'confirm') h += branch('act', 'then', 'rule_confirm_if_yes', it.then || []) + branch('act', 'else', 'rule_confirm_if_no', it.else || []) + branch('act', 'none', 'rule_confirm_no_answer', it.none || []);
        return h;

        function branch(type, field, label, children) {
          const p = path + '.' + i + '.' + field;
          const indent = (depth + 1) * 26;
          const add = type === 'act' ? 'rule_add_action' : 'rule_add_condition';
          return (label ? '<div class="rl-branch" style="margin-left:' + indent + 'px">' + esc(S(label)) + '</div>' : '') +
            (field === 'conditions' && (children.length >= 2 || it.conditionOp === 'not') ?
              '<div style="margin-left:' + indent + 'px">' + conditionModes(path + '|' + i, it.conditionOp) + '</div>' : '') +
            children.map((x, j) => line(type, p, j, x, depth + 1)).join('') +
            (it.k === 'wait_until' && children.length ? '' :
              '<button class="rl-add" style="margin-left:' + indent + 'px" data-a="rAdd" data-v="' + type + '|' + p + '">+ ' +
              esc(S(add)) + '</button>' + paste(type, p, depth + 1));
        }
      };
      // « Coller » n'apparaît que là où l'élément copié a sa place (même section).
      const clip = this.ui.rClip;
      function paste(kind, path, depth) {
        return clip && clip.kind === kind && rFits(kind, clip.item, path, r.id) ?
          '<button class="rl-add paste" style="margin-left:' + (depth || 0) * 26 + 'px" data-a="rPaste" data-v="' + kind + '|' + path + '">📋 ' +
          esc(S('rule_paste')) + ' · ' + esc(rTxt(kind, clip.item)) + '</button>' : '';
      }
      const sec = (kind, titleKey, hintKey, emptyKey, addKey) => '<div class="a-card rl-sec" data-hl="rule-' + kind + '"><div class="rl-sh">' + esc(S(titleKey)) + '</div><div class="a-desc">' + esc(S(hintKey)) + '</div>' +
        (kind === 'cond' && (r.cond.length >= 2 || r.conditionOp === 'not') ? conditionModes('', r.conditionOp) : '') +
        (r[kind].length ? r[kind].map((it, i) => line(kind, kind, i, it, 0)).join('') : '<div class="a-desc rl-empty">' + esc(S(emptyKey)) + '</div>') +
        '<button class="rl-add" data-a="rAdd" data-v="' + kind + '|' + kind + '">+ ' + esc(S(addKey)) + '</button>' + paste(kind, kind, 0) + '</div>';
      const o = r.opt;
      const opts = '<div class="a-card rl-sec" data-hl="rule-opt"><div class="rl-sh">' + esc(S('rule_sec_options')) + '</div>' +
        '<div class="a-row"><span class="lbl">' + esc(S('rule_opt_if_running')) + '</span><div class="a-grid g2" style="flex:0 0 360px"><button class="b sm' + (o.restart ? '' : ' on') + '" data-a="rOptRestart" data-v="0">' + esc(S('rule_opt_ignore')) + '</button>' +
        '<button class="b sm' + (o.restart ? ' on' : '') + '" data-a="rOptRestart" data-v="1">' + esc(S('rule_opt_restart')) + '</button></div></div>' +
        '<label class="a-row"><span class="lbl">' + esc(S('rule_opt_cooldown')) + '<small>' + esc(S('rule_opt_cooldown_hint')) +
        '</small></span><input class="a-input num" type="number" min="0" max="240" step="1" data-c="rCooldown" data-fid="rCooldown" value="' +
        (o.cooldown || 0) + '"><span data-out="rCooldown">' + esc(o.cooldown ? S('rule_minutes_fmt', o.cooldown) : S('rule_opt_cooldown_none')) + '</span></label>' +
        '<div class="a-row"><span class="lbl">' + esc(S('rule_opt_ready')) + '</span>' + sw(o.ready, 'rOptReady') + '</div></div>';
      const head = '<div class="rl-ehead"><label class="pe-name"><input class="a-input" data-c="rName" data-fid="rName" maxlength="40" placeholder=" " value="' +
        esc(r.name) + '"><span>' + esc(S('rule_name_hint')) + '</span></label>' +
        '<span class="lbl">' + esc(S('rule_enabled')) + '</span>' + sw(r.on, 'rEditOn') + '</div>';
      const foot = '<div class="rl-efoot"><div><button class="b" data-a="rHist" data-v="' + esc(r.id || '') + '">' +
        esc(S('rule_journal')) + '</button><button class="b" data-a="rTestDraft">' + esc(S('rule_test')) + '</button></div>' +
        '<div><button class="b" data-a="rCancel">' + esc(S('profile_cancel')) + '</button><button class="b green" data-a="rSave" data-hl="rule-save">' +
        esc(S('rule_save')) + '</button></div></div>';
      return '<div class="a-page rl-editor">' + head + '<div class="a-scroll"><div class="a-stack">' + sec('trg', 'rule_sec_when', 'rule_sec_when_hint', 'rule_none_triggers', 'rule_add_trigger') +
        sec('cond', 'rule_sec_if', 'rule_sec_if_hint', 'rule_none_conditions', 'rule_add_condition') + sec('act', 'rule_sec_then', 'rule_sec_then_hint', 'rule_none_actions', 'rule_add_action') + opts + '</div></div>' + foot + '</div>';
    }
    /** Ce qui lance l'automatisation [id] : touches du volant, bulles, autres automatisations. */
    ruleLaunchers(id) {
      const sc = state.sc, out = [], press = (p) => S(p === 'long' ? 'shortcuts_press_long' : p === 'double' ? 'wheel_press_double' : 'shortcuts_press_single').toLowerCase();
      Object.keys(sc.map || {}).forEach((slot) => {
        if (sc.map[slot] !== 'RUN_RULE' || ((sc.extra || {})[slot] || {}).ruleId !== id) return;
        const [btn, p] = slot.split('_');
        out.push(S('rule_manual_wheel_fmt', this.wheelName(btn === 'btn1' ? 17 : 286), press(p)));
      });
      (sc.adv || []).forEach((m) => { if (m.action === 'RUN_RULE' && m.ruleId === id) out.push(S('rule_manual_wheel_fmt', this.wheelName(m.key), press(m.press))); });
      Object.keys(state.floating.sets).forEach((pid) => flAll(state.floating.sets[pid]).forEach((b) => {
        if (b.action === 'RUN_RULE' && (b.ruleId || (b.extra || {}).ruleId) === id) out.push(S('rule_manual_bubble_fmt', b.title || S(ACTION_KEY.RUN_RULE)));
      }));
      const lance = (l) => l.some((a) => (a.k === 'run_rule' && a.id === id) ||
        (a.then && lance(a.then)) || (a.else && lance(a.else)) || (a.none && lance(a.none)));
      state.rules.list.forEach((x) => { if (x.id !== id && lance(x.act)) out.push(S('rule_manual_rule_fmt', x.name)); });
      return Array.from(new Set(out));
    }
    /** Question Oui / Non d'une automatisation : « yes », « no », « none » sans réponse, « stop » si un autre bandeau la remplace. */
    ruleAsk(msg, seconds = popupDelay(), rule = '') {
      return new Promise((ok) => {
        if (this.ui.dialog?.type === 'rAsk') { const d = this.ui.dialog; clearTimeout(this._askT); d.done('stop'); }
        this.ui.dialog = { type: 'rAsk', msg, rule, done: ok };
        clearTimeout(this._askT);
        this._askT = setTimeout(() => { const d = this.ui.dialog; if (d && d.type === 'rAsk') { this.ui.dialog = null; this.render(); d.done('none'); } }, seconds * 1000);
        this.render();
      });
    }

    // ── Fenêtres 2.7.0 (grande fenêtre de choix, valeurs sans clavier, historique…) ──
    extDialog(d, h) {
      const { B, win, head, confirm } = h;
      switch (d.type) {
        case 'rTpl':
          return win(1000, head(MW.list, S('rule_templates_title'), S('rule_templates_subtitle')) + '<div class="mw-grid" data-sk="tpl">' +
            rTemplates().map((t) => '<button class="mw-choice" data-a="rTplPick" data-v="' + t.id + '"><b>' + esc(t.name) + '</b><small>' + esc(t.trg.length ? rTxt('trg', t.trg[0]) : '—') + '</small></button>').join('') + '</div>' +
            '<div class="mw-acts">' + B(S('profile_cancel'), 'dlgClose') + '</div>', '', 'rule-tpl');
        case 'rPick': {
          // Grande fenêtre (Assistant.afficherGrand) : catégories à gauche, recherche, grille à droite.
          // Une tuile par option ; la recherche la trouve aussi par les mots de ses modes (2026-11-12).
          const norm = (t) => t.toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '');
          const subs = rSubjects(d.kind, d.path), q = norm((d.q || '').trim());
          const words = (x) => norm(x.name + ' ' + x.modes.map((m) => m.label + ' ' + (m.w || '')).join(' '));
          const hit = subs.filter((x) => !q || q.split(/\s+/).every((w) => words(x).includes(w)));
          const cats = R_CATS.filter((c) => subs.some((x) => x.cat === c));
          const cat = d.cat && hit.some((x) => x.cat === d.cat) ? d.cat : null;
          const shown = hit.filter((x) => !cat || x.cat === cat);
          const title = S({ trg: 'rule_choose_trigger', cond: 'rule_choose_condition', act: 'rule_choose_action' }[d.kind]);
          return win(1180, '<div class="rp-top"><span class="mw-t">' + esc(title) + '</span><input class="a-input rp-q" data-c="rQ" data-fid="rQ" placeholder="🔍" value="' + esc(d.q || '') + '">' + B(S('profile_cancel'), 'dlgClose') + '</div>' +
            '<div class="rp-body"><div class="rp-cats"><button class="rp-cat' + (cat ? '' : ' on') + '" data-a="rCat" data-v="">' + esc(L('Tout', 'All')) + ' <small>' + hit.length + '</small></button>' +
            cats.map((c) => { const n = hit.filter((x) => x.cat === c).length; return '<button class="rp-cat' + (cat === c ? ' on' : '') + (n ? '' : ' dis') + '" data-a="rCat" data-v="' + c + '">' + esc(S('rule_cat_' + c)) + ' <small>' + n + '</small></button>'; }).join('') + '</div>' +
            '<div class="rp-grid" data-sk="rp">' + shown.map((x) => '<button class="mw-choice" data-a="rPickOk" data-v="' + esc(x.id) + '"><b>' + esc(x.name) + '</b>' +
              (x.modes.length > 1 ? '<small>' + esc(S('rule_act_modes_fmt', x.modes.length)) + '</small>' : '') + '</button>').join('') + '</div></div>', 'rp', 'rule-pick');
        }
        case 'clLayout': {
          // Aperçu animé à gauche (toucher une case ou la jauge pour la régler), réglages à droite.
          const c = this.ui.clLay; if (!c) return null;
          clLayDraft = c; const L = c.L;
          const opt = (a, cur, list) => '<div class="ov-seg mw-seg">' + list.map(([v, lab]) => '<button' + (String(cur) === String(v) ? ' class="on"' : '') + ' data-a="' + a + '" data-v="' + v + '">' + esc(lab) + '</button>').join('') + '</div>';
          const cap = (key) => '<div class="mw-cap">' + esc(S(key)) + '</div>';
          const swRow = (key, on, a) => '<div class="a-row"><span class="lbl">' + esc(S(key)) + '</span>' + sw(on, a) + '</div>';
          const hpOpt = (a, cur) => opt(a, cur === 'hp' ? 'hp' : 'kw', [['kw', 'kW'], ['hp', S('cluster_unit_hp')]]);
          // [slot] : la couleur de la valeur de la case choisie (champ « color » de la case, data-x « slot »).
          const color = (key, field, fallback, slot) => {
            const o = slot ? L.slots[c.sel] : L, x = slot ? 'slot' : field, cur = o[field] || fallback, label = esc(S(key));
            return cap(key) + '<div class="fl-swatches">' +
              COLOR_PALETTE.map((v) => '<button class="fl-sw' + (o[field] === v ? ' on' : '') + '" style="background:' + v + '" data-a="clLayColor" data-x="' + x + '" data-v="' + v + '" aria-label="' + label + ' ' + v + '"></button>').join('') +
              '<label class="fl-sw wheel"><input type="color" data-c="clLayColor" data-x="' + x + '" value="' + esc(cur) + '" aria-label="' + label + '"></label></div>' +
              '<div class="a-row fl-code"><span>' + esc(S('color_code')) + '</span><input class="a-input" size="8" maxlength="7" data-c="clLayColor" data-x="' + x + '" value="' + esc(cur) + '" aria-label="' + label + '"> ' +
              '<button class="b sm' + (!o[field] ? ' on' : '') + '" data-a="clLayColor" data-x="' + x + '">' + esc(S('color_default')) + '</button></div>';
          };
          let panel;
          if (c.sel === 'g') {
            // Zone du milieu (2026-11-20) : le module (nom, centre de l'écran, style, unité), puis ce que
            // règle son centre — jauge, schéma des pneus ou graphique. Une case : ses seuls réglages.
            const gi = c.gInfo || 'consumption';
            const top = '<div class="mw-t">' + esc(S('cluster_module_section')) + '</div>' + cap('cluster_module_name') +
              '<input class="a-input cll-name" maxlength="28" data-c="clModName" data-fid="clModName" value="' + esc(c.name) + '" aria-label="' + esc(S('cluster_module_name')) + '">' +
              cap('cluster_module_center') + opt('clModType', c.type, CL_TYPES.map((t) => [t, t === 'infos' ? S('cluster_center_none') : clTypeName(t)])) +
              // Sans jauge (2026-12-12) : ni style, ni unité, ni place — chaque case a les siens.
              (c.type === 'infos' ? '<div class="mw-hint">' + esc(S('cluster_center_none_note')) + '</div>' : '') +
              (c.type === 'consumption' || c.type === 'power' ? cap('settings_cluster_row_style') +
                opt('clLayStyle', c.style, [['dynamic', S('settings_cluster_style_dynamic')], ['discreet', S('settings_cluster_style_discreet')]]) : '') +
              (c.type === 'consumption' || (c.type === 'graph' && gi === 'consumption') ? cap('cluster_module_unit') +
                opt('clModUnit', c.unit || 'wh', [['wh', clMiles() ? 'Wh/mi' : 'Wh/km'], ['kwh', clMiles() ? 'kWh/100 mi' : 'kWh/100 km']]) : '') + this.clPressPanel(c);
            const pos = cap('cluster_layout_position') + opt('clLayPos', L.gauge || 'middle', [['top', S('cluster_layout_position_top')], ['middle', S('cluster_layout_position_middle')], ['bottom', S('cluster_layout_position_bottom')]]);
            if (c.type === 'infos') {
              panel = top;
            } else if (c.type === 'tyres') {
              panel = top + '<div class="mw-t">' + esc(clTypeName('tyres')) + '</div>' + pos;
            } else if (c.type === 'graph') {
              panel = top + '<div class="mw-t">' + esc(S('settings_cluster_graph')) + '</div>' + pos + cap('cluster_graph_info') +
                opt('clgInfo', gi, CLG_INFOS.map((i) => [i, clgName(i)])) + cap('cluster_graph_distance') + opt('clgKm', c.gKm || 50, [20, 50, 100].map((k) => [k, k + ' km'])) +
                cap('cluster_graph_points') + opt('clgPoints', CLG_POINTS.includes(c.gPoints) ? c.gPoints : 50, CLG_POINTS.map((n) => [n, String(n)])) +
                '<div class="mw-hint">' + esc(S('cluster_graph_points_note')) + '</div>' +
                cap('cluster_graph_form') + opt('clgLine', c.gLine ? 1 : 0, [[0, S('cluster_graph_bars')], [1, S('cluster_graph_line')]]) +
                swRow('cluster_graph_average', c.gAvg !== false, 'clgAvg') + swRow('cluster_graph_minmax', c.gMinMax !== false, 'clgMinMax') +
                (gi === 'consumption' ? color('cluster_layout_color_consumption', 'consumptionColor', CL.warn) + color('cluster_layout_color_regen', 'regenColor', CL.accent)
                  : gi === 'regen' ? color('cluster_layout_color_regen', 'regenColor', CL.accent) : color('cluster_graph_color', 'gColor', CL.clair)) +
                '<div class="mw-hint">' + esc(S('cluster_graph_note')) + '</div>';
            } else {
              panel = top + '<div class="mw-t">' + esc(S('cluster_layout_gauge')) + '</div>' + pos +
                cap('cluster_layout_thickness') + opt('clLayThickness', L.thickness || 'normal', ['thin', 'normal', 'thick'].map((x) => [x, S('cluster_layout_thickness_' + x)])) +
                (c.type === 'consumption' && ccCfg().on ? cap('cluster_layout_color_consumption') + '<div class="mw-hint" data-hl="cl-conso-note">' + esc(S('cluster_layout_color_by_consumption')) + '</div>'
                  : color('cluster_layout_color_consumption', 'consumptionColor', CL.warn)) + color('cluster_layout_color_regen', 'regenColor', CL.accent) +
                (c.type === 'consumption' ? swRow('cluster_layout_average_cursor', L.averageCursor ?? (c.style === 'discreet'), 'clLayAverage') +
                  swRow('cluster_layout_consumption_kw', !!L.consKw, 'clLayConsKw') + (L.consKw ? cap('cluster_layout_power_unit') + hpOpt('clLayHp', L.powerUnit) : '')
                  : cap('cluster_layout_power_unit') + hpOpt('clLayHp', L.powerUnit) + swRow('cluster_layout_power_consumption', L.powerCons !== false, 'clLayPowerCons'));
            }
          } else {
            const b = L.slots[c.sel];
            const units = b ? clBlockUnits(b.info, clBlockMiles(b, clMiles())) : [];
            const dist = b && CL_DIST_INFOS.includes(b.info);
            panel = '<div class="mw-t">' + esc(S('cluster_layout_slot_fmt', c.sel + 1)) + '</div>' + cap('cluster_layout_info') +
              '<button class="b full cll-info" data-a="clLayPick">' + esc(b ? clInfoName(b.info) : S('cluster_layout_info_none')) + '</button>' +
              (b ? cap('cluster_layout_display') + opt('clLayBStyle', clStyleOf(b), clInfoStyles(b.info).map((x) => [x, S(x === 'pill' ? 'cluster_layout_style_pill' : x === 'value' ? 'floating_info_style_value' : x === 'icon' ? 'floating_info_style_icon' : 'floating_info_style_label')])) +
                (clStyleOf(b) === 'icon' ? cap('floating_field_icon') + '<div class="cll-icrow" data-hl="cl-icon"><span class="cll-ictile">' + clIcoSvg(clIcoOf(b.info, b.icon), '') + '</span>' +
                  '<button class="b" data-a="clLayIconPick">' + esc(S('custom_choose')) + '</button>' +
                  '<button class="b' + (b.icon ? '' : ' hid') + '" data-a="clLayIconDef">' + esc(S('color_default')) + '</button></div>' : '') +
                cap('cluster_layout_size') + opt('clLayBSize', b.size || 'M', ['S', 'M', 'L'].map((v) => [v, v])) +
                // Couleur de la valeur (2026-11-22) : pas pour une pastille, qui a la couleur de son mode.
                // Couleurs par tranches actives (2026-12-20) : une note à la place de la couleur fixe d'une case Consommation en direct.
                (clStyleOf(b) === 'pill' ? '' : b.info === 'LIVE_CONSUMPTION' && ccCfg().on ? cap('cluster_layout_value_color') + '<div class="mw-hint" data-hl="cl-conso-note">' + esc(S('cluster_layout_color_by_consumption')) + '</div>'
                  : color('cluster_layout_value_color', 'color', b.info === 'TRIP_REGEN' ? L.regenColor || CL.accent : CL.text, true) +
                  '<div class="mw-hint">' + esc(S('cluster_layout_value_color_note')) + '</div>') +
                (units.length ? cap('cluster_layout_unit') + opt('clLayBUnit', b.unit || units[0][0], units) : '') +
                (b.info === 'TRIP_ENERGY' || b.info === 'TRIP_COST' ? cap('cluster_layout_energy_calc') + opt('clLayBNet', tripNet(b) ? 1 : 0, [[0, S('cluster_layout_energy_gross')], [1, S('cluster_layout_energy_net')]]) +
                  '<div class="mw-hint">' + esc(S('cluster_layout_energy_note')) + '</div>' +
                  (b.info === 'TRIP_COST' ? '<div class="mw-hint">' + esc(S('cluster_cost_price_note')) + '</div>' : '') : '') +
                (b.info === 'TRIP_SPEED' ? '<div class="mw-hint">' + esc(S('cluster_avg_speed_note')) + '</div>' : '') +
                (b.info === 'DRIVE_MINUTES' ? cap('cluster_layout_seconds') + opt('clLayBSec', b.seconds === false ? 0 : 1, [[1, S('segment_yes')], [0, S('segment_no')]]) + '<div class="mw-hint">' + esc(S('cluster_layout_seconds_note')) + '</div>' : '') +
                (tripPeriodOk(b.info) ? cap('trip_period') + opt('clLayBPeriod', b.period || 'ready', TRIP_PERIODS.map((x) => [x, S('trip_period_' + x)])) +
                  '<div class="mw-hint">' + esc(S('trip_period_note')) + '</div>' : '') +
                (dist ? cap('settings_distance_unit') + opt('clLayBDist', b.distance || 'auto', [['auto', S('cluster_layout_distance_auto')], ['km', S('cluster_distance_km')], ['mi', S('cluster_distance_miles')]]) : '') +
                (c.sel % 2 === 0 ? (L.slots[c.sel + 1] ? '<div class="mw-hint">' + esc(S('cluster_layout_wide_busy', c.sel + 2)) + '</div>' : swRow('cluster_layout_wide', !!b.wide, 'clLayBWide')) : '') +
                B(S('cluster_layout_clear'), 'clLayInfo', 'sm') : '<div class="mw-hint">' + esc(S(L.noGauge ? 'cluster_layout_empty_note_infos' : 'cluster_layout_empty_note')) + '</div>');
          }
          return win(1440, '<div class="cll-head"><div class="mw-t">' + esc(S('cluster_layout_title')) + '</div>' +
            '<div class="mw-s">' + esc(S('cluster_module_subtitle', c.name || clTypeName(c.type))) + '</div></div>' +
            '<div class="cll-body"><div class="cll-left"><svg class="cll-sq" viewBox="0 0 260 260" data-clprev="' + c.type + '" data-cllay role="img"></svg>' +
            '<div class="cll-instruction">' + esc(S('cluster_layout_hint')) + '</div></div><div class="cll-panel" data-sk="clpanel">' + panel + '</div></div>' +
            '<div class="mw-acts cll-acts">' + (c.nouveau ? '' : B(S('cluster_module_duplicate'), 'clModDup') + B(S('cluster_module_delete'), 'clModDel')) +
            // Sans jauge à toucher, les réglages du module (nom, centre, joystick) ont leur bouton.
            (c.type === 'infos' ? '<button class="mw-b cll-modset' + (c.sel === 'g' ? ' on' : '') + '" data-a="clLaySel" data-v="g"><span>' + esc(S('cluster_module_settings')) + '</span></button>' : '') +
            B(S('cluster_layout_reset'), 'clLayReset') + B(S('profile_cancel'), 'dlgClose') + B(S('rule_save'), 'clLaySave', 'p') + '</div>', 'set-dialog cll-modal', 'cl-layout');
        }
        case 'clModDel': {
          const c = this.ui.clLay;
          return confirm({ tone: 'danger', title: S('cluster_module_delete_title'), yes: S('cluster_module_delete'), no: S('profile_cancel'), yesAct: 'clModDelOk', noAct: 'clModDelNo',
            cls: 'set-dialog', msg: S('cluster_module_delete_msg', c ? c.name : '') });
        }
        case 'clTabPick': {
          const have = clList(this.clEditCfg(), d.tab);
          // La page d'origine d'abord, une seule fois par onglet, puis les modules pas encore là.
          const items = (have.includes(CL_NATIVE) ? '' : '<button class="mw-choice" data-a="clTabPicked" data-v="' + CL_NATIVE + '" data-hl="cl-native"><b>' + esc(clNativeName(d.tab)) + '</b><small>' + esc(S('cluster_native_page_desc')) + '</small></button>') +
            state.clLib.filter((m) => !have.includes(m.id)).map((m) => '<button class="mw-choice" data-a="clTabPicked" data-v="' + m.id + '"><b>' + esc(m.name) +
            '</b><small>' + esc(clTypeName(m.type)) + '</small></button>').join('');
          return win(1040, head(MW.list, S('cluster_tab_pick_title')) + '<div class="mw-grid long">' + items + '</div><div class="mw-acts">' + B(S('profile_cancel'), 'dlgClose') + '</div>', 'set-dialog', 'cl-tab-pick');
        }
        case 'flShow': {
          // « Afficher dans » (ShowAppsDialog) : une case par application, recherche, tout cocher / décocher.
          const b = flFind(d.id); if (!b) return '';
          const all = flShowApps(), q = d.q.trim().toLowerCase(), l = all.filter((n) => flAppName(n).toLowerCase().includes(q)), search = esc(S('dialog_search'));
          return win(1100, head(MW.list, S('floating_show_title', this.flName(b)), S('floating_show_ticked', d.on.length, all.length)) +
            '<div class="fls-top"><input class="a-input mw-imsearch" data-c="flShowQ" data-fid="flShowQ" aria-label="' + search + '" placeholder="' + search + '" value="' + esc(d.q) + '">' +
            B(S('floating_show_all'), 'flShowAll', '', 1) + B(S('floating_show_none'), 'flShowAll', '', 0) + '</div>' +
            '<div class="fls-list" data-sk="flshow">' + (l.map((n) => { const on = d.on.includes(n);
              return '<button class="fls-app' + (on ? ' on' : '') + '" role="checkbox" aria-checked="' + on + '" data-a="flShowTick" data-v="' + esc(n) + '"><i aria-hidden="true"></i>' + appIcon(n) + '<b>' + esc(flAppName(n)) + '</b></button>'; }).join('') ||
              '<div class="mw-imempty">' + esc(S('immersive_empty')) + '</div>') + '</div>' +
            '<div class="mw-acts">' + B(S('profile_cancel'), 'dlgClose') + B(S('profile_save'), 'flShowSave', 'p') + '</div>', 'set-dialog', 'fl-show');
        }
        case 'clLayoutPick': {
          const c = this.ui.clLay, cur = c.L.slots[c.sel]?.info ?? null;
          const search = esc(S('dialog_search')), query = d.query.trim().toLocaleLowerCase(appLang());
          const choices = [null, ...clInfoChoices()].map((info) => [info, info ? clInfoName(info) : S('cluster_layout_info_none')]);
          const items = choices.filter(([, label]) => label.toLocaleLowerCase(appLang()).includes(query)).map(([info, label]) => {
            return '<button class="mw-choice' + (cur === info ? ' on' : '') + '" data-a="clLayInfo" data-v="' + (info || '') + '">' +
              (info ? clIcoSvg(clIcoOf(info)) : '') + '<b>' + esc(label) + '</b></button>';
          }).join('');
          const field = choices.length > 9 ? '<input class="a-input mw-imsearch" data-c="clPickQuery" data-fid="clPickQuery" aria-label="' +
            search + '" placeholder="' + search + '" value="' + esc(d.query) + '">' : '';
          return win(1040, head(MW.list, S('floating_info_pick_title')) + field +
            '<div class="mw-grid long" data-sk="clinfo">' + (items || '<div class="mw-imempty">' + esc(S('dialog_search_none')) + '</div>') + '</div>' +
            '<div class="mw-acts">' + B(S('profile_cancel'), 'clLayPickClose') + '</div>', 'set-dialog', 'cl-layout-pick');
        }
        case 'rLineMenu': {
          // Menu ⋮ d'une ligne (CustomRuleEditFragment.menu) : seuls les gestes possibles à cette place.
          const e = this.ui.rEdit; if (!e) return null;
          const l = rList(e.rule, d.path), it = l[d.i]; if (!it) return null;
          const g = [['edit', 'rule_menu_edit']].concat(d.i > 0 ? [['up', 'rule_menu_up']] : [], d.i < l.length - 1 ? [['down', 'rule_menu_down']] : [],
            [['dup', 'rule_menu_duplicate'], ['copy', 'rule_menu_copy'], ['cut', 'rule_menu_cut'], ['del', 'rule_delete']]);
          return win(760, head(MW.edit, rTxt(d.kind, it), null) + '<div class="mw-grid" data-sk="rlmenu">' +
            g.map(([v, key]) => '<button class="mw-choice' + (v === 'del' ? ' danger' : '') + '" data-a="rLineDo" data-v="' + v + '"><b>' + esc(S(key)) + '</b></button>').join('') + '</div>' +
            '<div class="mw-acts">' + B(S('profile_cancel'), 'dlgClose') + '</div>', '', 'rule-menu');
        }
        case 'rMode': {
          // Le mode, après le toucher : « Régler sur… », « Bascule », un sens, un seuil…
          const x = rSubjects(d.kind, d.path).find((y) => y.id === d.sid); if (!x) return null;
          return win(900, head(MW.list, x.name, null) + '<div class="mw-grid" data-sk="rmode">' + x.modes.map((m, i) => '<button class="mw-choice" data-a="rModeOk" data-v="' + i + '"><b>' + esc(m.label) + '</b></button>').join('') + '</div>' +
            '<div class="mw-acts">' + B('←', 'rvBack') + B(S('profile_cancel'), 'dlgClose') + '</div>', '', 'rule-mode');
        }
        case 'rVal': return this.ruleValueDialog(d, h);
        case 'rHist': {
          // Toutes / Exécutées / Ignorées (2026-11-08) ; une entrée ignorée dit pourquoi.
          const all = d.ruleId ? state.rules.hist.filter((x) => x.id === d.ruleId) : state.rules.hist;
          const f = d.f || 'all';
          const H = all.filter((x) => f === 'all' || (f === 'skip' ? !!x.skipped : !x.skipped));
          const seg = '<div class="ov-seg mw-seg mt12">' + [['all', 'rule_hist_filter_all'], ['runs', 'rule_hist_filter_runs'], ['skip', 'rule_hist_filter_skipped']]
            .map(([v, k]) => '<button' + (f === v ? ' class="on"' : '') + ' data-a="rHistF" data-v="' + v + '">' + esc(S(k)) + '</button>').join('') + '</div>';
          const row = (x) => '<div class="rl-hrow' + (x.skipped ? ' skip' : '') + '"><b>' + esc(x.at + ' · ' + x.name) + '</b>' +
            (x.skipped ? (x.skipped.by ? '<div>' + esc(S('rule_hist_by_fmt', x.skipped.by)) + '</div>' : '') + '<div class="rl-skip">' + esc(S('rule_hist_skipped_fmt', x.skipped.long || S('rule_skip_short_conditions'))) + '</div>'
              : x.journal.map((l) => '<div>' + esc(l) + '</div>').join('')) + '</div>';
          return win(1000, head(MW.list, d.ruleId ? S('rule_journal_title_fmt', this.ui.rEdit?.rule.name || '') : S('rule_tool_history'),
            S('rule_hist_count_fmt', all.length, 20)) + seg + '<div class="mw-scroll rl-hist mt12" data-sk="hist">' +
            (H.length ? H.map(row).join('') : '<div class="a-desc">' + esc(all.length ? S('rule_hist_empty_filter') : S('rule_never_run')) + '</div>') + '</div>' +
            '<div class="mw-acts">' + B(S('nav_close'), 'dlgClose') + '</div>');
        }
        case 'rImport': {
          // Fin d'import (RuleImportReport) : reliés automatiquement, puis à réassocier avec le choix sur place.
          const I = this.ui.rImp || { n: 0, rows: [] };
          const tag = (row) => '<span class="ri-tag' + (row.ok ? ' ok' : '') + '">' + esc(S(row.kind)) + '</span>';
          const line = (row, i) => '<div class="ri-row">' + tag(row) + '<div class="ri-txt"><b>' + esc(row.ok ? row.text : S('rule_import_missing_fmt', row.name)) + '</b>' +
            ((row.ok ? row.sub : S('rule_import_in_fmt', row.rname)) ? '<span>' + esc(row.ok ? row.sub : S('rule_import_in_fmt', row.rname)) + '</span>' : '') + '</div>' +
            (row.ok ? '' : B(S(row.pick), 'rImpChoose', 'sm', i)) + '</div>';
          const auto = I.rows.map((row, i) => [row, i]).filter(([row]) => row.ok && !row.pick);
          const todo = I.rows.map((row, i) => [row, i]).filter(([row]) => row.pick);
          const left = todo.filter(([row]) => !row.ok).length;
          return win(900, head(MW.list, S('rule_import_done', I.n).replace(/\.$/, ''), I.n ? S('rule_import_report_sub') : '') +
            '<div class="mw-scroll ri-list mt12">' +
            (I.skipped ? '<div class="mw-warn">' + esc(P('rule_import_skipped', I.skipped, RULES_MAX)) + '</div>' : '') +
            (auto.length ? '<div class="ri-sec">' + esc(S('rule_import_auto')) + '</div>' + auto.map(([row, i]) => line(row, i)).join('') : '') +
            (todo.length ? '<div class="ri-sec">' + esc(S('rule_import_todo_fmt', left)) + '</div>' + todo.map(([row, i]) => line(row, i)).join('') : '') + '</div>' +
            '<div class="mw-acts">' + B(S(left ? 'rule_import_later' : 'rule_import_finished'), 'dlgClose', 'p') + '</div>', '', 'rule-import');
        }
        case 'rImpPick': {
          const row = this.ui.rImp.rows[d.row];
          return win(760, head(MW.list, S(row.pick)) + '<div class="mw-grid">' +
            row.items.map((it, i) => '<button class="mw-choice" data-a="rImpPick" data-v="' + i + '"><b>' + esc(it) + '</b></button>').join('') + '</div>' +
            '<div class="mw-acts">' + B(S('profile_cancel'), 'rImpBack') + '</div>', '', 'mw-pick');
        }
        case 'rResources': {
          const R = state.rules, places = d.resource === 'places', vars = !places;
          const items = places ? R.places : Object.entries(R.variables).map(([name, value]) => ({ id: name, name, value }));
          const title = S(places ? 'rule_tool_places' : 'rule_tool_variables');
          const field = (id, label, value, attrs = '') => '<label class="rv-field"><span>' + esc(label) +
            '</span><input class="a-input" data-c="rResourceField" data-x="' + id + '" data-fid="r-resource-' + id +
            '" maxlength="32" ' + attrs + ' value="' + esc(value) + '"></label>';
          const rows = items.map((item) => '<div class="a-row"><span class="lbl"><b>' + esc(item.name) + '</b> · ' +
            esc(vars ? typeof item.value === 'boolean' ? S(item.value ? 'rule_var_true' : 'rule_var_false') : item.value :
              S(item.inside ? 'rule_place_inside' : 'rule_place_outside') + ' · ' + item.radius + ' m') + '</span>' +
            B(S(vars ? 'rule_var_edit_value' : item.inside ? 'rule_place_outside' : 'rule_place_move_here'), vars ? 'rResourceEdit' : 'rPlaceToggle', '', item.id) +
            B(S('rule_delete'), 'rResourceDel', 'd', item.id) + '</div>').join('');
          const fields = field('name', S(vars ? 'rule_var_name' : 'rule_place_name'), d.name || '') +
            field('value', S(vars ? 'rule_var_number' : 'rule_place_radius'), d.value ?? (vars ? 0 : 200), 'type="number"') +
            (vars ? '<div class="mw-acts">' + B(S('rule_var_true'), 'rResourceSave', '', 'true') + B(S('rule_var_false'), 'rResourceSave', '', 'false') +
              B(S('rule_save'), 'rResourceSave', 'p', 'number') + '</div>' : '<div class="mw-acts">' + B(S('rule_place_here'), 'rResourceSave', 'p') + '</div>');
          return win(900, head(MW.list, title, null) + '<div class="rv-body">' + (rows ||
            '<div class="mw-cm">' + esc(S(vars ? 'rule_vars_empty' : 'rule_places_empty')) + '</div>') + '<div class="mw-pan">' + fields +
            '</div></div><div class="mw-acts">' + B(S('nav_close'), 'dlgClose') + '</div>');
        }
        case 'rAbrp': {
          const accounts = state.rules.accounts;
          const rows = accounts.map((a) => '<div class="a-row"><span class="lbl"><b>' + esc(a.name) + '</b></span>' +
            B(S('abrp_edit'), 'rAbrpEdit', '', a.id) + B(S('rule_delete'), 'rAbrpRemove', 'd', a.id) + '</div>').join('');
          const fields = '<label class="rv-field"><span>' + esc(S('abrp_field_name')) +
            '</span><input class="a-input" data-c="rResourceField" data-x="name" data-fid="r-abrp-name" maxlength="32" value="' +
            esc(d.name || '') + '"></label><div class="mw-acts">' + B(S('rule_save'), 'rAbrpSave', 'p') + '</div>';
          return win(900, head(MW.list, S('abrp_title'), S('abrp_subtitle_fmt', accounts.length, 5)) +
            '<div class="rv-body"><div class="mw-pan">' + rows +
            '<div class="a-desc">' + esc(L('Comptes de démonstration. Saisissez un nom pour tester le choix du compte dans une règle.', 'Demo accounts. Enter a name to test selecting an account in a rule.')) +
            '</div>' + fields + '</div></div>' +
            '<div class="mw-acts">' + B(S('nav_close'), 'dlgClose', 'p') + '</div>');
        }
        case 'rAsk':
          // Le nom de l'automatisation en titre, la question au milieu, sur deux lignes au plus (#301).
          return confirm({ title: d.rule || S('rule_act_confirm'), html: '<span class="rask-q">' + esc(d.msg || '?') + '</span>', yes: S('rule_on'), no: S('rule_off'), yesAct: 'rAskYes', noAct: 'rAskNo' });
        case 'rDelete':
          return confirm({ tone: 'danger', title: S('rule_delete_confirm_fmt', ruleName(d.id)), yes: S('rule_delete'), no: S('profile_cancel'), yesAct: 'rDelOk' });
        case 'wkMenu': {
          const star = isStar(d.code);
          return win(560, head(MW.list, this.wheelName(d.code), String(d.code)) + '<div class="mw-col">' + B(S('wheel_rename'), 'wkRename', '', d.code) +
            B(S('wheel_name_reset'), 'wkNameReset', '', d.code) + (star ? '' : B(S('wheel_remove_key'), 'wkRemove', 'd', d.code)) + B(S('profile_cancel'), 'dlgClose') + '</div>');
        }
        case 'wkRename':
          return win(620, head(MW.list, S('wheel_name_title'), String(d.code)) + '<input class="a-input" style="width:100%" data-c="wkName" data-fid="wkName" maxlength="24" value="' + esc(d.name) + '">' +
            '<div class="mw-acts">' + B(S('profile_cancel'), 'dlgClose') + B(S('rule_save'), 'wkNameOk', 'p') + '</div>');
        case 'pickRule': {
          const items = state.rules.list;
          return win(1000, head(MW.list, S('rule_choose_rule'), null) + (items.length ? '<div class="mw-grid" data-sk="pick">' + items.map((r) => '<button class="mw-choice" data-a="pickRuleOk" data-v="' + r.id + '"><b>' + esc(r.name) + '</b></button>').join('') + '</div>'
            : '<div class="mw-cm">' + esc(S('rule_none_to_pick')) + '</div>') + '<div class="mw-acts">' + B(S('profile_cancel'), 'pickCancel') + '</div>');
        }
        case 'export': {
          // Fenêtre d'export (ExportDialog) : Téléchargements, clé USB, autre dossier.
          const tile = (v, t, s) => '<button class="mw-choice' + (d.dest === v ? ' on' : '') + '" data-a="expDest" data-v="' + v + '"><b>' + esc(t) + '</b><small>' + esc(s) + '</small></button>';
          const rl = state.rules.list, pick = d.what === 'rules' && !d.share && rl.length > 1
            ? '<div class="ov-seg" data-hl="rule-export-pick">' + [['1', S('rule_export_all', rl.length)], ['0', S('rule_export_pick')]].map(([v, t]) => '<button' + ((v === '1') === d.all ? ' class="on"' : '') + ' data-a="expAll" data-v="' + v + '">' + esc(t) + '</button>').join('') + '</div>' +
              (d.all ? '' : '<div class="mw-ckl">' + rl.map((r) => '<button class="mw-ck' + (d.picked.includes(r.id) ? ' on' : '') + '" data-a="expPick" data-v="' + r.id + '"><i></i>' + esc(r.name) + '</button>').join('') + '</div>') : '';
          return win(900, head(MW.download, d.title, d.sub) + pick + '<div class="mw-grid three">' + tile('dl', S('stats_export_downloads'), 'Download/MG4Control') +
            tile('usb', L('Clé USB', 'USB drive'), 'MG4Control') + tile('other', L('Autre dossier…', 'Other folder…'), L('Parcourir', 'Browse')) + '</div>' +
            (d.what === 'backup' ? '<div class="a-row mw-bkstats"><span class="lbl">' + esc(S('backup_include_stats')) + '</span>' + sw(!!d.stats, 'bkStats') + '</div>' : '') +
            '<div class="mw-acts">' + B(S('profile_cancel'), 'dlgClose') + B(d.go, 'expGo', 'p') + '</div>',
            d.what === 'stats' ? 'st-dialog' : '');
        }
        default: return null;
      }
    }
    /** Valeur d'une ligne (RuleValueDialogs) : boutons − / + maintenus, segments, texte ; rien au clavier sauf un message. */
    ruleValueDialog(d, h) {
      const { B, win, head } = h, it = d.item;
      const stepper = (field, label, unit, min, max, step = 1, display) => '<div class="rv-row"><span class="mw-cap">' + esc(label) +
        '</span><button class="mw-b" data-rep data-a="rvStep" data-v="' + [field, -1, min, max, step].join(':') + '">−</button>' +
        '<b class="rv-v">' + esc(display ?? (String(it[field] ?? 0) + (unit || ''))) +
        '</b><button class="mw-b" data-rep data-a="rvStep" data-v="' + [field, 1, min, max, step].join(':') + '">+</button></div>';
      const seg = (field, opts) => '<div class="ov-seg rv-seg">' + opts.map(([v, lab]) => '<button class="' + (JSON.stringify(it[field]) === JSON.stringify(v) ? 'on' : '') + '" data-a="rvSet" data-v="' + esc(field + '=' + JSON.stringify(v)) + '">' + esc(lab) + '</button>').join('') + '</div>';
      const choose = (field, label, opts) => '<label class="rv-field"><span>' + esc(label) +
        '</span><select class="a-select" data-c="rvChoice" data-x="' + field + '">' + opts.map(([value, name]) =>
        '<option value="' + esc(JSON.stringify(value)) + '"' + (it[field] === value ? ' selected' : '') + '>' + esc(name) + '</option>').join('') + '</select></label>';
      const input = (field, label) => '<label class="rv-field"><span>' + esc(label) + '</span><input class="a-input" data-c="rvField" data-x="' +
        field + '" data-fid="rv-' + field + '" maxlength="80" value="' + esc(it[field] ?? '') + '"></label>';
      const variable = (field) => {
        const names = Object.keys(state.rules.variables).sort();
        return (names.length ? choose(field, S('rule_choose_variable'), [['', S('rule_var_new')], ...names.map((n) => [n, n])]) : '') +
          input(field, S('rule_var_name'));
      };
      const place = () => {
        const places = state.rules.places;
        const current = places.length ? choose('id', S('rule_choose_place'), [['', '—'], ...places.map((p) => [p.id, p.name])]) : '';
        return current + '<button class="mw-b" data-a="rvNewPlace">' + esc(S('rule_place_here')) + '</button>' +
            (d.newPlace || !it.id ? input('placeName', S('rule_place_name')) + stepper('radius', S('rule_place_radius'), ' m', 50, 5000, 50) : '');
      };
      const month = (i, label) => '<div><div class="mw-cap">' + esc(label) + '</div>' +
        stepper('m' + i, S('rule_cond_season'), '', 1, 12, 1, rMonthDay(it['m' + i], it['d' + i])) +
        stepper('d' + i, S('rule_days_title'), '', 1, new Date(2024, it['m' + i], 0).getDate()) + '</div>';
      let body = '';
      switch (it.k) {
        case 'compare': {
          const s = R_SIGNALS[it.sig];
          if (!s) break;
          const label = rSignalName(it.sig);
          if (s.type === 'number') body = seg('op', ['above', 'below'].map((op) => [op, S(rOps[op])])) +
            stepper('v', label, s.number[4], s.number[0], s.number[1], s.number[3], it.sig.startsWith('TYRE_PRESSURE_') ? tyreFmt(it.v, tyreUnit()) + ' ' + TYRE_UNITS[tyreUnit()] : null);
          else if (s.type === 'bool') body = seg('op', ['yes', 'no'].map((op) => [op, S(rOps[op])]));
          else body = seg('op', ['is', 'not'].map((op) => [op, S(rOps[op])])) +
            (s.choices ? choose('v', label, s.choices()) : input('v', label));
          break;
        }
        case 'changed': body = choose('sig', S('rule_choose_signal'), rSignals().filter(([, s]) => s.type !== 'number' || s.changes)
          .map(([id]) => [id, rSignalName(id)])); break;
        case 'group': body = seg('op', Object.entries(rGroups).map(([op, key]) => [op, S(key)])); break;
        case 'season': body = '<div class="rv-pair">' + month(0, S('rule_range_from')) + month(1, S('rule_range_to')) + '</div>'; break;
        case 'place': body = place() + seg('op', [['yes', S('rule_place_inside')], ['no', S('rule_place_outside')]]); break;
        case 'navigate': body = place(); break;
        case 'variable':
          body = variable('name');
          if (d.kind === 'cond') {
            body += choose('op', S('rule_cond_variable'), [['yes', S('rule_var_true')], ['no', S('rule_var_false')],
              ...['above', 'below', 'is', 'not'].map((op) => [op, S(rOps[op])])]);
            if (!['yes', 'no'].includes(it.op)) body += stepper('v', S('rule_var_number'), '', -9999, 9999);
          } else {
            body += seg('op', ['true', 'false', 'number', 'add'].map((op) => [op, S('rule_var_' + op)]));
            if (it.op === 'number' || it.op === 'add') {
              const bound = it.op === 'add' ? 1000 : 9999;
              body += stepper('v', S('rule_var_number'), '', -bound, bound);
            }
          }
          break;
        case 'save_value': body = choose('sig', S('rule_choose_signal'), rSignals().map(([id]) => [id, rSignalName(id)])) + variable('name'); break;
        case 'soc_below': case 'soc_above': body = stepper('v', S('rule_sig_soc'), ' %', 0, 100); break;
        case 'seat_above': case 'seat_below': body = stepper('v', S('rule_key_seat_left'), '', 0, 3); break;
        case 'temp_below': case 'temp_above': body = stepper('v', S('rule_sig_outside_temp'), ' °C', -30, 50); break;
        case 'alt_below': case 'alt_above': body = stepper('v', S('rule_sig_altitude'), ' m', 0, 4000, 50); break;
        case 'steering_for': case 'seat_for': body = stepper('min', S('rule_for_title'), ' min', 1, 60); break;
        case 'every': body = stepper('min', S('rule_every_title'), ' min', 1, 1440) + '<div class="mw-hint">' + esc(S('rule_every_hint')) + '</div>'; break;
        case 'sunrise': case 'sunset': body = stepper('offset', S('rule_sun_offset'), ' min', -180, 180, 5) +
          '<div class="mw-hint">' + esc(S('rule_sun_offset_hint')) + '</div>'; break;
        case 'time': body = '<div class="mw-cap">' + esc(S('rule_time_title')) + '</div>' + stepper('h', 'h', '', 0, 23) + stepper('m', 'min', '', 0, 59); break;
        case 'time_range': body = '<div class="mw-cap">' + esc(S('rule_range_from')) + '</div>' + stepper('a0', 'h', '', 0, 23) + stepper('a1', 'min', '', 0, 59) +
          '<div class="mw-cap">' + esc(S('rule_range_to')) + '</div>' + stepper('b0', 'h', '', 0, 23) + stepper('b1', 'min', '', 0, 59) + '<div class="mw-hint">' + esc(S('rule_range_hint')) + '</div>'; break;
        case 'days': body = '<div class="mw-cap">' + esc(S('rule_days_title')) + '</div><div class="ov-seg rv-seg">' + DAY_KEYS.map((x) => '<button class="' + (it.d.includes(x) ? 'on' : '') + '" data-a="rvDay" data-v="' + x + '">' + esc(dayName(x)) + '</button>').join('') + '</div>'; break;
        case 'sun_up': case 'ready': body = seg('is', [[true, S('rule_on')], [false, S('rule_off')]]); break;
        case 'random': body = stepper('p', S('rule_cond_random'), ' %', 1, 99) + '<div class="mw-hint">' + esc(S('rule_random_hint')) + '</div>'; break;
        case 'drive_mode': body = seg('m', DRIVE.map((m) => [m, driveName(m)])); break;
        case 'set': {
          const sk = SET_KEYS[it.key], names = Object.keys(state.rules.variables).sort();
          if (!sk) break;
          // Sens de l'air (#275) : visage, pieds, pare-brise, cumulables ; le dernier allumé ne s'éteint pas.
          const fixed = it.key === 'air_flow' ? '<div class="a-grid g3 rv-air">' + [[AIR.FACE, 'face', 'clim_air_face'], [AIR.FEET, 'feet', 'clim_air_feet'], [AIR.WS, 'ws', 'clim_air_windshield_front']]
            .map(([f, ic, k]) => '<button class="b air' + ((AIR_MASKS[it.v] ?? 0) & f ? ' on' : '') + '" data-a="rvAir" data-v="' + f + '">' + AIR_ICON[ic] + '<span>' + esc(S(k)) + '</span></button>').join('') + '</div>' :
            sk.bool ? seg('v', [[true, S('segment_yes')], [false, S('segment_no')]]) :
            sk.opts ? seg('v', sk.opts.map((n) => [n, valTxt(it.key, n)])) :
              stepper('v', rSetName(it.key), sk.unit, sk.min, typeof sk.max === 'function' ? sk.max() : sk.max, sk.step, valTxt(it.key, it.v));
          body = (names.length ? choose('variable', rSetName(it.key), [['', S('rule_value_fixed')], ...names.map((n) => [n, S('rule_value_from_var') + ' · ' + n])]) : '') +
            (it.variable ? '' : fixed);
          break;
        }
        case 'brightness': body = stepper('v', S('rule_sig_brightness'), ' %', 0, 100, 5); break;
        case 'volume': body = stepper('v', S('rule_sig_volume'), '', 0, car().volMax); break;
        case 'wait': body = stepper('s', S('rule_wait_title'), ' s', 1, 3600); break;
        case 'wait_until': body = stepper('s', S('rule_wait_until_title'), ' s', 1, 3600) + '<div class="mw-hint">' + esc(S('rule_wait_until_hint')) + '</div>'; break;
        case 'repeat': body = stepper('count', S('rule_repeat_title'), '', 2, 20); break;
        case 'windows': body = seg('close', [[true, S('shortcuts_action_windows_close')], [false, S('shortcuts_action_windows_open')]]); break;
        case 'media': body = seg('play', [[true, S('rule_act_media_play')], [false, S('rule_act_media_pause')]]); break;
        case 'abrp': body = seg('on', [[true, S('abrp_rule_action')], [false, S('abrp_rule_stop')]]) +
          (it.on ? (state.rules.accounts.length ? choose('id', S('abrp_tool'), state.rules.accounts.map((a) => [a.id, S('abrp_rule_start_fmt', a.name)])) :
            '<div class="mw-hint">' + esc(S('abrp_no_accounts')) + '</div>') : ''); break;
        case 'android':
          if (it.w === 'settings') body = choose('target', S('rule_settings_page_title'), R_ANDROID_PAGES.map((p) => [p, S('rule_settings_page_' + p)]));
          else if (it.w === 'close') body = choose('target', S('rule_close_app_title'), rClosableApps().map((p) => [p, p]));
          break;
        case 'open_app': body = choose('target', S('shortcuts_pick_app_title'), APPS.map((p) => [p, p])); break;
        case 'custom': body = choose('id', S('rule_act_custom'), state.sc.custom.map((c) => [c.id, c.name])); break;
        case 'sound': {
          body = choose('sound', S('rule_choose_sound'), rSoundChoices()) + '<button class="mw-b" data-a="rvSoundPicker">' + esc(S('rule_sound_import')) + '</button>';
          if (state.rules.sounds.length) body += '<button class="mw-b" data-a="rvSoundDelete">' + esc(S('rule_sound_delete')) + '</button>';
          if (d.soundPicker) body += '<div class="mw-grid">' + USB_SOUNDS.map(([file]) => B(file, 'rvSoundImport', '', file)).join('') + '</div>';
          if (d.soundDelete) body += '<div class="mw-grid">' + state.rules.sounds.map((s) => B(s.name, 'rvSoundRemove', 'd', s.id)).join('') + '</div>';
          if (it.sound === 'beep') body += stepper('volume', S('rule_sound_beep_volume'), ' %', 10, 100, 10);
          else if (!it.sound?.startsWith('page:')) body += stepper('volume', S('rule_sound_volume'), '', 0, car().volMax, 1, it.volume || S('rule_sound_volume_unchanged'));
          break;
        }
        case 'profile': body = '<div class="mw-grid" data-sk="rvp">' + state.profiles.map((p) => '<button class="mw-choice' + (it.id === p.id ? ' on' : '') + '" data-a="rvSet" data-v="' + esc('id=' + JSON.stringify(p.id)) + '">' + modePill(p) + '<b>' + esc(p.name) + '</b></button>').join('') + '</div>'; break;
        case 'stop_rule': case 'run_rule': case 'rule_enable':
          body = choose('id', S('rule_act_rule'), state.rules.list.filter((r) => it.k === 'rule_enable' || r.id !== this.ui.rEdit?.rule.id).map((r) => [r.id, r.name]));
          if (it.k === 'rule_enable') body += seg('on', [[true, S('rule_rule_enable')], [false, S('rule_rule_disable')]]);
          break;
        case 'shortcut': body = '<div class="mw-grid long" data-sk="rvs">' + availableActions().filter((a) => !['NONE', 'APPLY_PROFILE', 'OPEN_CUSTOM_APP', 'CUSTOM', 'RUN_RULE'].includes(a)).map((a) =>
          '<button class="mw-choice' + (it.a === a ? ' on' : '') + '" data-a="rvSet" data-v="' + esc('a=' + JSON.stringify(a)) + '"><b>' + esc(S(ACTION_KEY[a])) + '</b></button>').join('') + '</div>'; break;
        case 'notify': case 'speak': case 'confirm':
          body = input('msg', S(it.k === 'notify' ? 'rule_notify_title' : it.k === 'speak' ? 'rule_speak_title' : 'rule_confirm_title'));
          if (it.k === 'confirm') body += stepper('s', S('rule_confirm_delay'), ' s', 5, 120);
          break;
        case 'if': body = '<div class="mw-hint">' + esc(rConditionSummary(it)) + '</div>'; break;
        default: body = '<div class="mw-cm">' + esc(rTxt(d.kind, it)) + '</div>';
      }
      // « Pendant combien de temps ? » pour chaque déclencheur qui suit un état (2026-11-12).
      if (d.kind === 'trg' && !R_MOMENTS.includes(it.k)) {
        const f = it.for || 0;
        body += stepper('for', S('rule_for_title'), '', 0, 3600, 1, f ? rDur(f) : S('rule_for_now')) +
          '<div class="mw-hint">' + esc(S('rule_for_hint')) + '</div>';
      }
      return win(900, head(MW.list, d.title || rItem(d.kind, it).name(), rTxt(d.kind, it)) + '<div class="rv-body">' + body + '</div>' +
        '<div class="mw-acts">' + (d.back ? B(S('rule_keep_editing').replace(/.*/, '←'), 'rvBack') : '') + B(S('profile_cancel'), 'dlgClose') + B('OK', 'rvOk', 'p') + '</div>', '', 'rule-val');
    }
    /** Une ligne neuve à régler avant d'entrer dans la règle ; sans réglage à faire, elle entre tout de suite. */
    rulePicked(kind, path, k, pre, title) {
      const d = R_DEF[kind][k], it = Object.assign({ k }, rClone(d.def || {}), rClone(pre || {}));
      if (kind === 'act') {
        const rules = state.rules.list.filter((r) => k === 'rule_enable' || r.id !== this.ui.rEdit.rule.id);
        if (['run_rule', 'stop_rule', 'rule_enable'].includes(k) && !rules.length) return this.toast(S('rule_none_to_pick'));
        if (['run_rule', 'stop_rule', 'rule_enable'].includes(k)) it.id = rules[0].id;
        if (k === 'if') Object.assign(it, { conditions: [], then: [], else: [] });
        if (k === 'set') it.v = rSetDefault(it.key);
        if (k === 'abrp') it.id = state.rules.accounts[0]?.id || '';
        if (k === 'android' && it.w === 'close') it.target = rClosableApps()[0];
        if (k === 'android' && it.w === 'settings') it.target = R_ANDROID_PAGES[0];
        if (k === 'open_app') it.target = APPS[0];
        if (k === 'custom' && !state.sc.custom.length) return this.toast(S('custom_page_empty'));
        if (k === 'custom') it.id = state.sc.custom[0].id;
      }
      if (k === 'place' || k === 'navigate') {
        it.id = state.rules.places[0]?.id || '';
        it.radius = 200;
      }
      if (k === 'compare' && R_SIGNALS[it.sig]?.choices && !R_SIGNALS[it.sig].choices().length) {
        return this.toast(S(['BT_DEVICE', 'PROJECTION_PHONE'].includes(it.sig) ? 'rule_no_phones' : 'rule_no_profiles'));
      }
      if (kind === 'cond' && k === 'time_range') { it.a0 = 22; it.a1 = 0; it.b0 = 6; it.b1 = 0; }
      if (kind === 'trg' && !R_MOMENTS.includes(k)) it.for = 0;
      const simple = kind === 'trg' ? ['app_start', 'manual'].includes(k)
        : kind === 'cond' ? k === 'group' || (k === 'compare' && R_SIGNALS[it.sig].type === 'bool')
        : ['shortcut', 'media', 'profile', 'stop', 'windows', 'if'].includes(k) || (k === 'android' && ['home', 'back'].includes(it.w));
      if (simple) { rList(this.ui.rEdit.rule, path).push(it); this.ui.dialog = null; return this.render(); }
      this.ui.dialog = { type: 'rVal', kind, path, idx: null, item: it, back: { kind, path }, title };
      this.render();
    }
    /** Ce qu'une ligne range vraiment (time_range garde ses heures en a/b). */
    ruleFix(it) {
      if (it.k === 'time_range' && it.a0 != null) { it.a = [it.a0, it.a1]; it.b = [it.b0, it.b1]; delete it.a0; delete it.a1; delete it.b0; delete it.b1; }
      if (Object.hasOwn(it, 'name')) it.name = rVariableName(it.name);
      delete it.placeName;
      delete it.radius;
      return it;
    }

    extAct(a, v, el) {
      const u = this.ui, sc = state.sc, R = state.rules, e = u.rEdit;
      const pathIdx = () => { const [p, i] = v.split('|'); return [p, +i]; };
      switch (a) {
        // Réglages 2.7.0
        case 'navSide': state.settings.navSide = v; commit(); return true;
        case 'keepAc': state.settings.keepAcOff = !state.settings.keepAcOff; commit(); return true;
        case 'flColor': { const o = this.flStyled(); if (o) o.color = v; commit(); return true; }
        case 'stProf': u.stProf = v || null; u.statsOpen = null; u.stTripsShown = u.stChargesShown = ST_PAGE_SIZE; this.render(); return true;
        case 'stBand': {
          const bands = state.stats.bands ??= {};
          bands[v] = !bands[v]; commit(); return true;
        }
        case 'stExport':
          if (!state.stats.trips.length && !state.stats.charges.length) { this.toast(S('stats_export_empty')); return true; }
          u.dialog = { type: 'export', what: 'stats', dest: 'dl', title: S('stats_export_title'), sub: S('stats_export_subtitle', state.stats.trips.length, state.stats.charges.length), go: S('stats_export') };
          this.render(); return true;
        // Boutons physiques
        case 'wkScope': u.wkScope = v; this.render(); return true;
        case 'wkAdd':
          if (u.adv.rec) { u.adv.rec = false; u.wkCapture = false; clearTimeout(this._recT); this.render(); return true; }
          u.adv.rec = true; u.wkCapture = true; clearTimeout(this._recT);
          this._recT = setTimeout(() => { if (u.adv.rec) { u.adv.rec = false; u.wkCapture = false; this.render(); } }, 15000);
          this.render(); emit('recording', { on: true }); return true;
        case 'wkMenu': u.dialog = { type: 'wkMenu', code: +v }; this.render(); return true;
        case 'wkRename': u.dialog = { type: 'wkRename', code: +v, name: (sc.keyNames || {})[v] || keyName(+v) }; this.render(); return true;
        case 'wkNameOk': { const d = u.dialog; sc.keyNames = sc.keyNames || {}; const n = (d.name || '').trim(); if (n) sc.keyNames[d.code] = n; u.dialog = null; commit(); return true; }
        case 'wkNameReset': if (sc.keyNames) delete sc.keyNames[v]; u.dialog = null; commit(); return true;
        case 'wkRemove': { const c = +v; sc.adv = sc.adv.filter((x) => x.key !== c); sc.keys = (sc.keys || []).filter((x) => x !== c); if (sc.keyNames) delete sc.keyNames[c]; u.dialog = null; commit(); return true; }
        case 'pickRuleOk': { const t = u.dialog && u.dialog.then; u.dialog = null; if (t) this.setWheel(t.code, t.press, t.scope, 'RUN_RULE', { ruleId: v }); else this.render(); return true; }
        // Cycle des modes
        case 'dcToggle': { const d = u.driveDraft || (u.driveDraft = driveOrder().slice()); const i = d.indexOf(v); if (i >= 0) d.splice(i, 1); else d.push(v); this.render(); return true; }
        case 'dcClear': u.driveDraft = []; this.render(); return true;
        case 'dcSave': if (u.driveDraft && u.driveDraft.length >= 2) { sc.driveCycle = u.driveDraft.slice(); commit(); this.toast(S('shortcuts_cfg_regen_saved')); } return true;
        // Réglages rapides
        case 'qsCat': u.qsCat = v; this.render(); return true;
        case 'qsOption': {
          const t = el.getAttribute('data-x'), all = QT[t].opts(), val = JSON.parse(v);
          const kept = qtOptions(t).map(([x]) => x), has = kept.includes(val);
          if (has && kept.length <= 2) return true;
          state.quick.values[t] = all.map(([x]) => x).filter((x) => x === val ? !has : kept.includes(x));
          commit(); return true;
        }
        case 'qsAdd': { const t = qtTiles(); if (t.length < QT_MAX && !t.includes(v)) { state.quick.tiles = t.concat([v]); commit(); } return true; }
        case 'qsDel': state.quick.tiles = qtTiles().filter((x) => x !== v); commit(); return true;
        case 'qsUp': case 'qsDown': { const t = qtTiles(), i = +v, j = a === 'qsUp' ? i - 1 : i + 1; if (j >= 0 && j < t.length) { [t[i], t[j]] = [t[j], t[i]]; state.quick.tiles = t; commit(); } return true; }
        case 'qsDefaults': state.quick.tiles = null; commit(); return true;
        case 'qsOpen': this.openQuick(); return true;
        case 'qsClose': case 'qsBg': this.closeOverlay(); return true;
        case 'qsCard':
          if (u.overlay?.type === 'quick') { u.overlay.left = popupDelay(); u.overlay.sel = null; this.render(); }
          return true;
        case 'qsGoCustom': this.go('shortcuts', 'custom'); return true;
        case 'qsRun': {
          const o = u.overlay; if (!o) return true;
          o.left = popupDelay(); o.sel = null; o.ran = v;
          runCustom({ customId: qtCustom(v) });
          commit();
          setTimeout(() => { if (u.overlay === o && o.ran === v) { o.ran = null; this.render(); } }, 1200);
          return true;
        }
        case 'qsConfigure':
          this.closeOverlay(); u.qsPage = true; this.go('shortcuts', 'quick'); return true;
        case 'qsTile': {
          const o = u.overlay; if (!o) return true;
          o.left = popupDelay();
          const opts = qtOptions(v);
          // Deux valeurs proposées : un toucher bascule, sans bulle.
          if (opts.length === 2) { o.sel = null; const cur = QT[v].get(), nx = opts.find(([x]) => x !== cur) || opts[0]; if (QT[v].set(nx[0]) === false) this.toast(S('quick_write_failed')); commit(); return true; }
          o.sel = o.sel === v ? null : v; this.render(); return true;
        }
        case 'qsSet': {
          const o = u.overlay; if (!o || !o.sel) return true;
          const val = JSON.parse(v), ok = QT[o.sel].set(val);
          o.left = popupDelay(); o.sel = null;   // la valeur choisie part, la bulle se referme
          if (ok === false) this.toast(S('quick_write_failed')); commit(); return true;
        }
        // Mes automatisations : liste
        case 'rEngine': R.engine = !R.engine; commit(); return true;
        case 'rOn': { const r = R.list.find((x) => x.id === (el && el.getAttribute('data-x'))); if (r) { r.on = !r.on; commit(); } return true; }
        case 'rNew': if (R.list.length >= RULES_MAX) { this.toast(S('rule_max_reached', RULES_MAX)); return true; } u.dialog = { type: 'rTpl' }; this.render(); return true;
        case 'rTplPick': { const t = rTemplates().find((x) => x.id === v); u.dialog = null; u.rEdit = { rule: rNew(t), isNew: true }; u.screen = 'ruleEdit'; this.render(); return true; }
        case 'rEdit': { const r = R.list.find((x) => x.id === v); if (r) { u.rEdit = { rule: rClone(r), isNew: false }; u.screen = 'ruleEdit'; this.render(); } return true; }
        case 'rTest': { const r = R.list.find((x) => x.id === v); if (r) { runRule(r, S('rule_test'), true); this.toast(S('rule_test_started', r.name)); } return true; }
        case 'rDel': u.dialog = { type: 'rDelete', id: v }; this.render(); return true;
        case 'rDelOk': {
          const id = u.dialog.id;
          rStop(id);
          rLastRun.delete(id);
          Object.keys(rSeen).filter((key) => key.startsWith(id + ':')).forEach((key) => delete rSeen[key]);
          R.list = R.list.filter((r) => r.id !== id);
          u.dialog = null; commit(); return true;
        }
        case 'rHist': u.dialog = { type: 'rHist', f: 'all', ruleId: v }; this.render(); return true;
        case 'rHistF': if (u.dialog) u.dialog.f = v; this.render(); return true;
        case 'rVars': case 'rPlaces': u.dialog = { type: 'rResources', resource: a === 'rVars' ? 'variables' : 'places' }; this.render(); return true;
        case 'rResourceEdit': u.dialog.name = v; u.dialog.value = R.variables[v]; this.render(); return true;
        case 'rResourceDel':
          if (u.dialog.resource === 'places') R.places = R.places.filter((p) => p.id !== v);
          else delete R.variables[v];
          this.render(); return true;
        case 'rPlaceToggle': {
          const place = R.places.find((p) => p.id === v);
          if (place) place.inside = !place.inside;
          this.render(); return true;
        }
        case 'rResourceSave': {
          const d = u.dialog, name = (d.name || '').trim();
          if (d.resource === 'places') {
            if (!name) return this.toast(S('rule_place_name'));
            R.places.push({ id: uid(), name, radius: clamp(+d.value || 200, 50, 5000), inside: true });
          } else {
            if (!rVariableName(name)) return this.toast(S('rule_var_name'));
            R.variables[rVariableName(name)] = v === 'number' ? clamp(+d.value || 0, -9999, 9999) : v === 'true';
          }
          d.name = ''; d.value = null; this.render(); return true;
        }
        case 'rAbrp': u.dialog = { type: 'rAbrp' }; this.render(); return true;
        case 'rAbrpEdit': {
          const account = R.accounts.find((a) => a.id === v);
          if (account) Object.assign(u.dialog, { id: account.id, name: account.name });
          this.render(); return true;
        }
        case 'rAbrpRemove':
          R.accounts = R.accounts.filter((a) => a.id !== v);
          if (R.abrp === v) R.abrp = null;
          if (u.dialog.id === v) { u.dialog.id = null; u.dialog.name = ''; }
          this.render(); return true;
        case 'rAbrpSave': {
          const d = u.dialog, name = (d.name || '').trim(), account = R.accounts.find((a) => a.id === d.id);
          if (!name) return this.toast(S('abrp_field_name'));
          if (account) account.name = name;
          else if (R.accounts.length < 5) R.accounts.push({ id: uid(), name });
          else return this.toast(S('abrp_subtitle_fmt', R.accounts.length, 5));
          d.id = null; d.name = ''; this.render(); return true;
        }
        case 'rExport': u.dialog = { type: 'export', what: 'rules', dest: 'dl', title: S('rule_export_title'), sub: S('rule_export_subtitle', R.list.length), go: S('rule_tool_export'), all: true, picked: [] }; this.render(); return true;
        case 'rShare': { const r0 = R.list.find((x) => x.id === v); if (!r0) return true;
          u.dialog = { type: 'export', what: 'rules', dest: 'dl', title: S('rule_share_title', r0.name), sub: S('rule_share_subtitle'), go: S('rule_tool_export'), share: r0.id }; this.render(); return true; }
        case 'expAll': if (u.dialog) { u.dialog.all = v === '1'; u.dialog.sub = u.dialog.all ? S('rule_export_subtitle', R.list.length) : S('rule_export_subtitle_some', u.dialog.picked.length, R.list.length); } this.render(); return true;
        case 'expPick': if (u.dialog) { const pk = u.dialog.picked, i = pk.indexOf(v); if (i < 0) pk.push(v); else pk.splice(i, 1); u.dialog.sub = S('rule_export_subtitle_some', pk.length, R.list.length); } this.render(); return true;
        case 'rImport': {
          // Démonstration (2026-11-14) : un fichier venu d'une autre voiture, deux automatisations coupées ;
          // les liens vers le fichier et « Maison » sont refaits, « Travail » et le son restent à réassocier.
          const a = { id: 'ri' + Date.now(), name: L('Arrivée au travail', 'Arriving at work'), on: false, trg: [{ k: 'app_start' }], cond: [],
            act: [{ k: 'notify', msg: L('Bonne journée', 'Have a good day') }], opt: { ready: false, restart: false }, last: null, missing: 1 };
          const b = { id: 'ri' + (Date.now() + 1), name: L('Rappel câble', 'Cable reminder'), on: false, trg: [{ k: 'app_start' }], cond: [],
            act: [{ k: 'sound' }], opt: { ready: false, restart: false }, last: null, missing: 1 };
          const imported = [a, b].slice(0, Math.max(0, RULES_MAX - R.list.length));
          R.list.push(...imported);
          const rows = imported.length ? [
            { kind: 'rule_ref_place', ok: true, text: S('rule_import_by_name_fmt', L('Maison', 'Home')), sub: S('rule_import_in_fmt', a.name) },
            { kind: 'rule_ref_place', ok: false, name: L('Travail', 'Work'), rule: a.id, rname: a.name, pick: 'rule_import_choose_place',
              items: [L('Bureau', 'Office'), L('Salle de sport', 'Gym'), L('Maison', 'Home')] },
          ] : [];
          if (imported.length === 2) {
            rows.unshift({ kind: 'rule_ref_rule', ok: true, text: P('rule_import_from_file', 2) });
            rows.push({ kind: 'rule_ref_sound', ok: false, name: 'carillon.mp3', rule: b.id, rname: b.name, pick: 'rule_import_choose_sound', items: USB_SOUNDS.map((x) => x[0]) });
          }
          u.rImp = { n: imported.length, skipped: 2 - imported.length, rows };
          u.dialog = { type: 'rImport' }; commit(); return true;
        }
        case 'rImpChoose': { const row = u.rImp && u.rImp.rows[+v]; if (row) { u.dialog = { type: 'rImpPick', row: +v }; this.render(); } return true; }
        case 'rImpPick': {
          const d = u.dialog, row = u.rImp && u.rImp.rows[d.row];
          if (row) {
            const nom = row.items[+v]; row.ok = true; row.text = S('rule_import_linked_fmt', nom); row.sub = S('rule_import_in_fmt', row.rname);
            const r = R.list.find((x) => x.id === row.rule); if (r) r.missing = Math.max(0, (r.missing || 0) - 1);
            commit();
          }
          u.dialog = { type: 'rImport' }; this.render(); return true;
        }
        case 'rImpBack': u.dialog = { type: 'rImport' }; this.render(); return true;
        case 'rAskYes': case 'rAskNo': { const d = u.dialog; clearTimeout(this._askT); u.dialog = null; this.render(); if (d && d.done) d.done(a === 'rAskYes' ? 'yes' : 'no'); return true; }
        // Éditeur
        case 'rEditOn': if (e) { e.rule.on = !e.rule.on; this.render(); } return true;
        case 'rOptReady': if (e) { e.rule.opt.ready = !e.rule.opt.ready; this.render(); } return true;
        case 'rOptRestart': if (e) { e.rule.opt.restart = v === '1'; this.render(); } return true;
        case 'rCondOp': {
          const bits = v.split('|');
          const target = bits[0] ? rList(e.rule, bits[0])[+bits[1]] : e.rule;
          target.conditionOp = bits.at(-1); this.render(); return true;
        }
        case 'rCancel': u.rEdit = null; u.screen = 'automation'; u.tabs.auto = 'rules'; this.render(); return true;
        case 'rTestDraft': if (e) { runRule(e.rule, S('rule_test'), true); this.toast(S('rule_test_started', e.rule.name)); } return true;
        case 'rSave': {
          if (!e) return true;
          if (!e.rule.trg.length) { this.toast(S('rule_need_trigger'), 3200); return true; }
          if (!e.rule.act.length) { this.toast(S('rule_need_action')); return true; }
          const i = R.list.findIndex((x) => x.id === e.rule.id);
          if (i >= 0) R.list[i] = e.rule; else R.list.push(e.rule);
          Object.keys(rSeen).filter((key) => key.startsWith(e.rule.id + ':')).forEach((key) => delete rSeen[key]);
          u.rEdit = null; u.screen = 'automation'; u.tabs.auto = 'rules'; commit(); return true;
        }
        case 'rAdd': { const [kind, path] = v.split('|'); u.dialog = { type: 'rPick', kind, path, q: '', cat: null }; this.render(); return true; }
        case 'rCat': if (u.dialog) { u.dialog.cat = v || null; this.render(); } return true;
        case 'rPickOk': {
          const d = u.dialog, x = rSubjects(d.kind, d.path).find((y) => y.id === v); if (!x) return true;
          if (x.modes.length === 1) { this.rulePicked(d.kind, d.path, x.modes[0].k, x.modes[0].pre, x.name); return true; }
          u.dialog = { type: 'rMode', kind: d.kind, path: d.path, sid: v, back: { kind: d.kind, path: d.path } }; this.render(); return true;
        }
        case 'rModeOk': {
          const d = u.dialog, x = rSubjects(d.kind, d.path).find((y) => y.id === d.sid), m = x && x.modes[+v];
          if (m) this.rulePicked(d.kind, d.path, m.k, m.pre, x.name); return true;
        }
        case 'rEditLine': {
          const [kind, path, i] = v.split('|'), it = rList(e.rule, path)[+i];
          const copy = rClone(it); if (copy.k === 'time_range') { copy.a0 = copy.a[0]; copy.a1 = copy.a[1]; copy.b0 = copy.b[0]; copy.b1 = copy.b[1]; }
          if (copy.k === 'place' || copy.k === 'navigate') copy.radius = 200;
          if (copy.k === 'confirm') { copy.s ??= 15; rNormalizeActions([copy]); }
          if (copy.k === 'sound') { copy.sound ??= 'beep'; copy.volume ??= 70; }
          if (copy.k === 'variable' && kind === 'cond' && !copy.op) copy.op = 'yes';
          u.dialog = { type: 'rVal', kind, path, idx: +i, item: copy }; this.render(); return true;
        }
        case 'rDelLine': { const [p, i] = pathIdx(); rList(e.rule, p).splice(i, 1); this.render(); return true; }
        case 'rLineMenu': { const [kind, path, i] = v.split('|'); u.dialog = { type: 'rLineMenu', kind, path, i: +i }; this.render(); return true; }
        case 'rLineDo': {
          const d = u.dialog; if (!d || !e) return true;
          const pv = d.kind + '|' + d.path + '|' + d.i, pi = d.path + '|' + d.i;
          u.dialog = null;
          switch (v) {
            case 'edit': return this.extAct('rEditLine', pv);
            case 'up': return this.extAct('rUp', pi);
            case 'down': return this.extAct('rDown', pi);
            case 'dup': { const l = rList(e.rule, d.path); l.splice(d.i + 1, 0, rClone(l[d.i])); this.render(); return true; }
            case 'copy': return this.extAct('rCopy', pv);
            case 'cut': return this.extAct('rCut', pv);
            default: return this.extAct('rDelLine', pi);
          }
        }
        case 'rCopy': case 'rCut': {
          const [kind, p, i] = v.split('|'), l = rList(e.rule, p), it = l[+i];
          u.rClip = { kind, item: rClone(it) };
          if (a === 'rCut') l.splice(+i, 1);
          this.toast(S('rule_copied', rTxt(kind, it))); this.render(); return true;
        }
        case 'rPaste': {
          const [kind, p] = v.split('|'), c = u.rClip; if (!c || c.kind !== kind) return true;
          if (!rFits(kind, c.item, p, e.rule.id)) return true;
          rList(e.rule, p).push(rClone(c.item)); this.render(); return true;
        }
        case 'rUp': case 'rDown': { const [p, i] = pathIdx(), l = rList(e.rule, p), j = a === 'rUp' ? i - 1 : i + 1; if (j >= 0 && j < l.length) [l[i], l[j]] = [l[j], l[i]]; this.render(); return true; }
        // Fenêtre de valeur
        case 'rvStep': {
          const [f, dir, min, max, fixed] = v.split(':'), it = u.dialog.item;
          const cur = +it[f] || 0, previous = cur - (+dir < 0 ? 1 : 0);
          let step = +fixed || 1;
          if (f === 'for' || (f === 's' && (it.k === 'wait' || it.k === 'wait_until'))) step = previous < 60 ? 1 : previous < 600 ? 15 : 60;
          if (f === 'min' && it.k === 'every') step = previous < 15 ? 1 : previous < 120 ? 5 : 30;
          if (f === 'radius') step = previous < 500 ? 50 : 250;
          it[f] = clamp(cur + (+dir) * step, +min, +max);
          if (it.k === 'season' && (f === 'm0' || f === 'm1')) {
            const day = 'd' + f[1];
            it[day] = Math.min(it[day], new Date(2024, it[f], 0).getDate());
          }
          this.render(); return true;
        }
        case 'rvSet': { const i = v.indexOf('='), it = u.dialog.item; it[v.slice(0, i)] = JSON.parse(v.slice(i + 1)); this.render(); return true; }
        case 'rvAir': { const it = u.dialog.item, n = (AIR_MASKS[it.v] ?? AIR.FACE) ^ +v, i = AIR_MASKS.indexOf(n); if (n && i >= 0) it.v = i; this.render(); return true; }
        case 'rvDay': { const it = u.dialog.item, x = +v, i = it.d.indexOf(x); if (i >= 0) { if (it.d.length > 1) it.d.splice(i, 1); } else { it.d.push(x); it.d.sort(); } this.render(); return true; }
        case 'rvNewPlace': u.dialog.newPlace = !u.dialog.newPlace; this.render(); return true;
        case 'rvSoundPicker': u.dialog.soundPicker = !u.dialog.soundPicker; this.render(); return true;
        case 'rvSoundDelete': u.dialog.soundDelete = !u.dialog.soundDelete; this.render(); return true;
        case 'rvSoundImport': {
          let sound = R.sounds.find((s) => s.name === v);
          if (!sound) {
            if (R.sounds.length >= 12) return this.toast(S('rule_sound_full', 12));
            sound = { id: uid(), name: v }; R.sounds.push(sound);
          }
          u.dialog.item.sound = sound.id; u.dialog.item.volume = 0; u.dialog.soundPicker = false; this.render(); return true;
        }
        case 'rvSoundRemove':
          R.sounds = R.sounds.filter((s) => s.id !== v);
          if (u.dialog.item.sound === v) { u.dialog.item.sound = 'beep'; u.dialog.item.volume = 70; }
          u.dialog.soundDelete = false; this.render(); return true;
        case 'rvBack': { const b = u.dialog.back; u.dialog = { type: 'rPick', kind: b.kind, path: b.path, q: '', cat: null }; this.render(); return true; }
        case 'rvOk': {
          const d = u.dialog, item = d.item;
          if (item.k === 'place' || item.k === 'navigate') {
            const name = (item.placeName || '').trim();
            if (d.newPlace || !item.id) {
              if (!name) return this.toast(S('rule_place_name'));
              const place = { id: uid(), name, radius: item.radius || 200, inside: true };
              R.places.push(place); item.id = place.id;
            }
          }
          if (Object.hasOwn(item, 'name') && !rVariableName(item.name)) return this.toast(S('rule_var_name'));
          if (item.k === 'abrp' && item.on && !item.id) return this.toast(S('abrp_no_accounts'));
          if (item.k === 'compare' && R_SIGNALS[item.sig]?.type === 'text' && !String(item.v || '').trim()) return this.toast(rSignalName(item.sig));
          const it = this.ruleFix(item), l = rList(e.rule, d.path);
          if (d.idx == null) l.push(it); else l[d.idx] = it;
          u.dialog = null; this.render(); return true;
        }
        // Export (statistiques, automatisations)
        case 'expDest': u.dialog.dest = v; this.render(); return true;
        case 'expGo': return this.exportGo(), true;
        // Sauvegarde des réglages (#269)
        case 'bkStats': u.dialog.stats = !u.dialog.stats; this.render(); return true;
        case 'bkImportOk':
          u.dialog = null; u.screen = 'dashboard'; commit();
          this.toast(L('Réglages importés : MG4Control redémarre (simulation).', 'Settings imported: MG4Control restarts (simulation).'), 3600); return true;
        default: return false;
      }
    }
    extChange(id, t) {
      const u = this.ui;
      switch (id) {
        case 'wkSel': {
          const code = +t.getAttribute('data-key'), press = t.getAttribute('data-press'), scope = u.wkScope || '', val = t.value;
          const then = { kind: 'wheel', code, press, scope, action: val };
          if (val === 'RUN_RULE') { u.dialog = { type: 'pickRule', then }; this.render(); return true; }
          if (val === 'OPEN_CUSTOM_APP' || val === 'APPLY_PROFILE') {
            if (val === 'APPLY_PROFILE' && !state.profiles.length) { u.dialog = { type: 'noProfiles' }; this.render(); return true; }
            u.dialog = { type: val === 'OPEN_CUSTOM_APP' ? 'pickApp' : 'pickProfile', then }; this.render(); return true;
          }
          if (val === 'CUSTOM') { u.dialog = state.sc.custom.length ? { type: 'pickCustom', then } : { type: 'custom', cs: { id: null, name: '', kind: 'APP' }, then }; this.render(); return true; }
          this.setWheel(code, press, scope, val); return true;
        }
        case 'wkName': case 'pName': if (u.dialog) u.dialog.name = t.value; return true;
        case 'rName': if (u.rEdit) u.rEdit.rule.name = t.value; return true;
        case 'rCooldown': {
          if (!u.rEdit) return true;
          const value = clamp(Math.floor(+t.value || 0), 0, 240);
          u.rEdit.rule.opt.cooldown = value;
          t.value = String(value);
          const out = this.app.querySelector('[data-out="rCooldown"]');
          if (out) out.textContent = value ? S('rule_minutes_fmt', value) : S('rule_opt_cooldown_none');
          return true;
        }
        case 'rQ': if (u.dialog) { u.dialog.q = t.value; this.render(); } return true;
        case 'rvField': if (u.dialog?.item) u.dialog.item[t.dataset.x] = t.value; return true;
        case 'rvChoice': {
          if (!u.dialog?.item || !t.value) return true;
          const it = u.dialog.item, key = t.dataset.x;
          it[key] = JSON.parse(t.value);
          if (key === 'sound') it.volume = it.sound === 'beep' ? 70 : 0;
          this.render(); return true;
        }
        default: return false;
      }
    }

    dialogHtml(d) {
      const B = (label, a, cls, v, ico) => '<button class="mw-b ' + (cls || '') + '" data-a="' + a + '"' + (v != null ? ' data-v="' + esc(v) + '"' : '') + '>' + (ico || '') + '<span>' + esc(label) + '</span></button>';
      const win = (w, inner, cls, hl) => '<div class="a-scrim"><div class="mw ' + (cls || '') + '"' + (hl ? ' data-hl="' + hl + '"' : '') + ' style="width:' + w + 'px" role="dialog">' + inner + '</div></div>';
      const head = (ico, title, sub, end, tone) => '<div class="mw-head"><span class="mw-badge ' + (tone || '') + '">' + ico + '</span><div class="mw-ht"><div class="mw-t">' + esc(title) + '</div>' +
        (sub ? '<div class="mw-s">' + esc(sub) + '</div>' : '') + '</div>' + (end || '') + '</div>';
      // Confirmation simple (AppDialog.confirmer) : tout centré, et la couleur dit la nature de
      // l'action — bleu : ordinaire ; orange : à lire avant d'accepter ; rouge : efface ou éteint.
      // Un texte à plusieurs paragraphes est aligné au bord, il se lit mal centré.
      const confirm = (o) => {
        const tone = o.tone || '';
        const body = o.html ? '<div class="mw-cm left">' + o.html + '</div>' : o.msg ? '<div class="mw-cm' + (o.msg.indexOf('\n\n') >= 0 ? ' left' : '') + '">' + esc(o.msg) + '</div>' : '';
        return win(640, '<span class="mw-badge big ' + tone + '">' + (o.ico || (tone ? MW.warning : MW.question)) + '</span><div class="mw-ct">' + esc(o.title) + '</div>' + body +
          '<div class="mw-acts tall">' + (o.no ? B(o.no, o.noAct || 'dlgClose') : '') + B(o.yes, o.yesAct || 'dlgClose', tone === 'danger' ? 'd' : tone === 'warn' ? 'w' : 'p') + '</div>',
          o.cls ? 'c ' + o.cls : 'c');
      };
      const ext = this.extDialog(d, { B, win, head, confirm });
      if (ext) return ext;
      const press = { single: 'adv_sc_press_short', long: 'adv_sc_press_long_lbl', double: 'adv_sc_press_double' };
      switch (d.type) {
        case 'fwUnknown':
          // « Continuer » mène à Réglages › Infos, là où le firmware se choisit : la consigne le dit.
          return win(700, '<span class="mw-badge big warn">' + MW.warning + '</span><div class="mw-ct">' + esc(S('fw_unknown_title').replace(/^⚠\s*/, '')) + '</div>' +
            '<div class="mw-fw"><span>' + esc(S('settings_firmware_version')) + '</span><b>SWI???-00000</b></div><div class="mw-cm">' + esc(S('fw_unknown_body')) + '</div>' +
            '<div class="mw-hint">' + esc(S('fw_unknown_hint_settings', S('nav_settings'), S('settings_cat_info'))) + '</div>' +
            '<div class="mw-acts tall">' + B(S('fw_unknown_btn_close'), 'fwClose') + B(S('fw_unknown_btn_continue'), 'fwContinue', 'w') + '</div>', 'c set-dialog');
        case 'lang': {
          // Chaque langue s'écrit dans SA langue ; la question est redite en anglais sous le titre.
          const tile = (code) => '<button class="mw-lang" data-a="pickLang" data-v="' + code + '"><b>' + esc(S('settings_language_' + code)) + '</b><span>' + code.toUpperCase() + '</span></button>';
          const title = S('settings_language_pick_title'), en = 'Choose your language';
          return win(1080, '<span class="mw-badge mid">' + MW.language + '</span><div class="mw-ct">' + esc(title) + '</div>' + (title !== en ? '<div class="mw-s center">' + en + '</div>' : '') +
            [['fr', 'en', 'de', 'es', 'pt', 'it'], ['tr', 'pl', 'nb', 'cs', 'ru', 'uk']].map((r) => '<div class="mw-langs">' + r.map(tile).join('') + '</div>').join(''), 'c set-dialog', 'language-dialog');
        }
        case 'update': {
          // Trois états sous le même en-tête (UpdateDialogManager) : les nouveautés et les actions,
          // le téléchargement, l'installation à la main. Hors Wi-Fi, une confirmation passe devant.
          if (d.step === 'data') return confirm({ tone: 'warn', title: S('update_data_warn_title'), msg: S('update_data_warn_message', ' ' + S('update_data_warn_size', (8.7).toLocaleString(clLoc()))),
            yes: S('update_continue'), no: S('update_cancel'), yesAct: 'updDownload', noAct: 'updBack', cls: 'set-dialog' });
          const top = head(MW.download, S('update_available_title'), null, '<span class="mw-vers"><span class="mw-pillv">v' + esc(APP_VERSION) + '</span>' + MW.arrow + '<span class="mw-pillv acc">v2.x.x</span></span>');
          if (d.step === 'progress') return win(1100, top + '<div class="mw-pan mt16"><div class="mw-status">' + esc(S('update_downloading_pct', d.pct || 0)) + '</div><div class="mw-prog"><i style="width:' + (d.pct || 0) + '%"></i></div></div>' +
            '<div class="mw-acts">' + B(S('update_cancel'), 'dlgClose') + '</div>', 'set-dialog', 'update-dialog');
          if (d.step === 'manual' || d.step === 'done') return win(1100, top + '<div class="mw-cols mt16"><div class="mw-pan grow"><div class="mw-cap">' + esc(S('update_manual_title')) + '</div>' +
            '<div class="mw-text">' + esc(S(d.step === 'done' ? 'update_downloaded_instructions' : 'update_manual_instructions')) + '</div></div>' +
            '<div class="mw-pan" style="width:240px">' + qrBox('releases', S('update_gh_releases_link'), 'https://github.com/SliDeeN/MG4Control/releases/latest', 160) + '</div></div><div class="mw-acts">' + B(S('update_close'), 'dlgClose') + '</div>', 'set-dialog', 'update-dialog');
          const notes = L('(exemple : le texte des notes de version de GitHub s\'affiche ici)\n\n• Pop-up HVAC : nouvelle présentation\n• Sélecteur de profils en cartes\n• Bandeaux de confirmation en bas de l\'écran\n• Délai de fermeture des pop-ups réglable\n• Interrupteur par catégorie dans les profils\n• Automatisation selon le niveau de batterie\n• Luminosité automatique\n• Chauffage intelligent de la batterie\n• Feux de route automatiques\n• Cycle de profils au volant',
            '(example: the GitHub release notes are shown here)\n\n• HVAC pop-up: new look\n• Profile picker as cards\n• Confirmation banners at the bottom of the screen\n• Adjustable pop-up closing delay\n• Per-category switch in profiles\n• Automation based on battery level\n• Automatic brightness\n• Smart battery heating\n• Automatic high beams\n• Profile cycle on the steering wheel');
          return win(1100, top + '<div class="mw-cols mt16" style="height:320px"><div class="mw-col grow"><div class="mw-pan grow"><div class="mw-cap">' + esc(S('update_release_notes_label')) + '</div>' +
            '<div class="mw-scroll mw-text" data-sk="notes">' + esc(notes) + '</div></div><div class="mw-warn">' + esc(S('update_data_warning')) + '</div></div>' +
            '<div class="mw-col" style="width:330px">' + B(S('update_auto_btn'), 'updAuto', 'p xl') + B(S('update_manual_btn'), 'updManual') + B(S('update_later_btn'), 'dlgClose') +
            '<button class="mw-link" data-a="dlgClose">' + esc(S('update_skip_btn')) + '</button></div></div>', 'set-dialog', 'update-dialog');
        }
        case 'restore': {
          // La carte liste les profils retrouvés (RestoreProfilesDialog) ; sans profil dans la maquette, trois exemples.
          const found = state.profiles.length ? state.profiles : [{ name: L('Quotidien', 'Daily'), driveMode: 'NORMAL' }, { name: L('Autoroute', 'Motorway'), driveMode: 'ECO' }, { name: L('Hiver', 'Winter'), driveMode: 'NORMAL' }];
          return win(760, head(MW.restore, S('profile_restore_title'), S('profile_restore_msg', found.length)) +
            '<div class="mw-profs">' + found.map((p) => '<div class="mw-prof">' + modePill(p) + '<b>' + esc(p.name) + '</b></div>').join('') + '</div>' +
            '<div class="mw-acts tall">' + B(S('profile_restore_cancel'), 'dlgClose') + B(S('profile_restore_confirm'), 'restoreYes', 'p', null, MW.restore) + '</div>');
        }
        case 'apiConfirm':
          return confirm({ tone: 'danger', title: S('external_api_confirm_title'), yes: S('external_api_confirm_ok'), no: S('profile_cancel'), yesAct: 'apiOk', cls: 'set-dialog',
            html: '<b class="red">' + esc(S('external_api_confirm_warn')) + '</b>\n\n' + esc(S('external_api_confirm_msg')) + '\n\n<span class="red">' + esc(S('external_api_confirm_risk')) + '</span>' });
        case 'advWarn':
          return confirm({ tone: 'warn', title: S('adv_sc_enable_warn_title'), msg: S('adv_sc_enable_warn_msg'), yes: S('adv_sc_enable_warn_ok'), no: S('profile_cancel'), yesAct: 'advWarnOk' });
        case 'noProfiles':
          return confirm({ tone: 'warn', title: S('shortcuts_no_profiles'), yes: S('nav_close') });
        case 'pcNoCam':
          return confirm({ tone: 'warn', title: S('preclim_cam_nocam_warn_title'), msg: S('preclim_cam_nocam_warn_text'), yes: S('preclim_cam_nocam_confirm'), no: S('preclim_cancel'), yesAct: 'pcNoCamOk' });
        case 'bkImport': {
          // Le fichier lu, en clair (SettingsFragment.confirmerImport) ; la maquette lit sa propre sauvegarde.
          const fw = state.forced || state.fw, def = state.profiles.find((x) => x.id === state.defaultId);
          const lines = [S('backup_import_from', state.backupAt || new Intl.DateTimeFormat(clLoc(), { dateStyle: 'short' }).format(new Date()), '2.7.1', fw),
            '• ' + S('backup_import_profiles', state.profiles.length) + (def ? ' — ' + S('backup_import_default', def.name) : ''),
            '• ' + S('backup_import_rules', state.rules.list.length), '• ' + S('backup_import_custom', state.sc.custom.length),
            '• ' + S('backup_import_settings', 412)].concat(state.backupStats ? ['• ' + S('backup_import_stats')] : [], ['', S('backup_import_warning')]);
          return confirm({ tone: 'warn', title: S('backup_import_title'), html: lines.map((x) => x ? esc(x) : '').join('<br>'), yes: S('backup_import_ok'), no: S('profile_cancel'), yesAct: 'bkImportOk', cls: 'set-dialog' });
        }
        case 'actPick': {
          // AppDialog.choisir(compact) : tuiles avec pictogramme, recherche, « Aucune action » à côté d'Annuler.
          const q = (d.q || '').trim().toLocaleLowerCase(appLang());
          const list = wheelActions().filter((a) => a !== 'NONE');
          const shown = list.filter((a) => !q || S(ACTION_KEY[a]).toLocaleLowerCase(appLang()).includes(q));
          const search = esc(S('dialog_search'));
          return win(1040, head(MW.list, S('wheel_pick_action')) +
            '<input class="a-input mw-imsearch" data-c="actPickQ" data-fid="actPickQ" aria-label="' + search + '" placeholder="' + search + '" value="' + esc(d.q || '') + '">' +
            '<div class="mw-grid compact" data-sk="actpick">' + (shown.length ? shown.map((a) => '<button class="mw-choice cp' + (a === d.cur ? ' on' : '') + '" data-a="actPickSet" data-v="' + a + '">' +
              scIcoSvg(a) + '<b>' + esc(S(ACTION_KEY[a])) + '</b></button>').join('') : '<div class="mw-imempty">' + esc(S('dialog_search_none')) + '</div>') + '</div>' +
            '<div class="mw-acts">' + B(S('profile_cancel'), 'dlgClose') + B(S('pick_action_none'), 'actPickNone') + '</div>', '', 'act-pick');
        }
        case 'papi':
          return confirm({ title: S('profile_api_request_title', 'Launcher'), msg: S('profile_api_request_msg'), yes: S('profile_api_allow'), yesAct: 'papiYes', no: S('profile_api_deny'), noAct: 'papiNo' });
        case 'pcSetTemp':
          return '<div class="pcs-dlg">' + win(640, '<div class="mw-ct">' + esc(S('preclim_scene_setpoint')) + '</div><div class="pcs-step">' + B('−', 'pcSetTempStep', '', -1) +
            '<b>' + esc(tempC(d.v)) + '</b>' + B('+', 'pcSetTempStep', '', 1) + '</div><div class="mw-acts tall">' + B(S('preclim_cancel'), 'dlgClose') + B(S('preclim_unlock_ok'), 'pcSetTempOk', 'p') + '</div>', 'c', 'keeper-temp') + '</div>';
        case 'pcSum': {
          // Bilan de fin (KeeperEventsPopup) : les événements s'il y en a, puis la consommation.
          const ev = d.events || [], camp = d.m === 'camp';
          const endKey = { back: 'unlocked', stopped: 'stopped', done: 'done', battery: 'battery', driving: 'driving' }[d.kind] || 'done';
          const endTxt = ev.length ? S('keeper_events_end_' + endKey) : (endKey === 'unlocked' || endKey === 'stopped' ? S('keeper_summary_end_' + endKey) : S('keeper_events_end_' + endKey));
          const title = ev.length ? S(camp ? 'keeper_events_title_night' : 'keeper_events_title_away') : S('keeper_summary_title_' + { warm: 'preclim', dog: 'dog', watch: 'surv', camp: 'camp' }[d.m]);
          const sub = ev.length ? S('keeper_events_subtitle', S(PC_NAME[d.m]), d.from, d.to, endTxt) : S('keeper_summary_subtitle', d.from, d.to, endTxt);
          const nb = (t) => ev.filter((e) => t.includes(e.type)).length;
          const chips = [['impact', 'keeper_events_chip_impact', ['impact']], ['person', 'keeper_events_chip_person', ['person']], ['motion', 'keeper_events_chip_motion', ['vehicle', 'movement']]]
            .map(([c, k, t]) => nb(t) ? '<span class="ks-chip ' + pcEvColor(t[0]) + '">' + esc(P(k, nb(t))) + '</span>' : '').join('');
          const list = ev.slice().reverse().map((e) => '<div class="ks-ev"><i class="pcs-evcar s-' + (e.side || 'all') + ' ' + pcEvColor(e.type) + '"></i><div><b><i class="ks-dot ' + pcEvColor(e.type) + '"></i>' + esc(pcEvLabel(e, false)) + '</b>' +
            '<small>' + esc(S('keeper_events_full_rate', 30)) + '</small></div><span>' + esc(pcClock(e.at)) + '</span></div>').join('');
          const h = Math.floor(d.min / 60), mn = Math.round(d.min % 60), dur = h ? S('cluster_duration_hm', h, mn) : S('cluster_duration_min', mn);
          const s0 = Math.round(d.soc0 * 10) / 10, s1 = Math.round(d.soc1 * 10) / 10, dl = Math.round((s1 - s0) * 10) / 10;
          const tile = (k, v, sm) => '<div class="ks-tile"><small>' + esc(S(k)) + '</small><b>' + esc(v) + '</b>' + (sm ? '<em>' + esc(sm) + '</em>' : '') + '</div>';
          const conso = '<div class="ks-h">' + esc(S('keeper_summary_energy_head')) + '</div><div class="ks-tiles">' + tile('keeper_summary_energy', pcKwh(d.wh)) + tile('keeper_summary_average', pcW(d.wh / (d.min / 60))) +
            tile('keeper_summary_battery', S('keeper_summary_soc_delta', (dl < 0 ? '−' : dl > 0 ? '+' : '') + pcNum(Math.abs(dl), 1)), S('keeper_summary_soc', pcNum(s0, 1), pcNum(s1, 1))) + tile('keeper_summary_duration', dur) + '</div>';
          const body = ev.length ? '<div class="ks-cols"><div class="ks-evs"><div class="ks-h">' + esc(S('keeper_summary_events')) + '</div><div class="ks-chips">' + chips + '</div><div class="ks-list">' + list + '</div>' +
            '<div class="mw-hint">' + esc(S('keeper_events_note')) + '</div></div><div class="ks-con">' + conso + '</div></div>' : conso;
          return win(ev.length ? 950 : 590, head(ev.length ? MW.cam : MW.bolt, title, sub, '', ev.length ? 'danger' : '') + body +
            '<div class="mw-acts">' + (ev.length ? B(S('keeper_events_open', 'Rivela 360'), 'pcSumOpen') : '') + B('OK', 'dlgClose', 'p') + '</div>', 'keeper-sum', 'preclim-summary');
        }
        case 'pcStopQ':
          return '<div class="pcs-dlg">' + confirm({ tone: 'danger', title: S('preclim_scene_exit'), yes: S('preclim_stop'), no: S('preclim_cancel'), yesAct: 'pcStopYes' }) + '</div>';
        case 'pcRuns': {
          const pc = state.pc, at = pc.plan.findIndex(([a, b]) => pc.min >= a && pc.min < b), next = pc.plan.findIndex(([a]) => a > pc.min), cur = at >= 0 ? at : next < 0 ? pc.plan.length : next;
          return '<div class="pcs-dlg">' + confirm({ ico: MW.list, title: S('preclim_runs'), yes: S('preclim_unlock_ok'), html: pc.plan.map(([a, b], i) =>
            esc((i < cur ? '✓  ' : i === at ? '●  ' : '○  ') + S('preclim_run_line', i + 1, pcClock(pc.started + a), pcClock(pc.started + b)) + ' · ' + S(i < cur ? 'preclim_scene_run_done' : i === at ? 'preclim_scene_run_now' : 'preclim_scene_run_next'))).join('\n\n') }) + '</div>';
        }
        case 'kiImport': {
          // Choix de l'image (KeeperImportDialog) : dimensions et formats, puis la clé USB ou Téléchargements.
          const list = d.src === 'usb' ? PC_FILES : PC_FILES.slice(1, 2);
          return win(1300, '<div class="mw-ct">' + esc(S('keeper_img_for', S(PC_NAME[d.m]))) + '</div><div class="ki-info">' + esc(S('keeper_img_info', 1440, 720, 960, 480, 20)) + '</div>' +
            (d.m === 'watch' || d.m === 'camp' ? '<div class="ki-info w">' + esc(S(d.m === 'watch' ? 'keeper_img_note_watch' : 'keeper_img_note_camp')) + '</div>' : '') +
            '<div class="mw-acts ki-src">' + B(S('stats_export_usb'), 'kiSrc', d.src === 'usb' ? 'on' : '', 'usb') + B(S('stats_export_downloads'), 'kiSrc', d.src === 'dl' ? 'on' : '', 'dl') + B(S('rule_import_other'), 'kiOther') + '</div>' +
            '<div class="ki-files">' + list.map((f) => '<button class="ki-file' + (f.small ? ' off' : '') + '" data-a="kiPick" data-v="' + f.f + '"><span class="ki-th"><span class="pcs-photo own" style="' + pcFrameStyle({ f: f.f, zoom: 100, x: 50, y: 50, dim: 0 }, 400, 200) + '"></span></span><b>' +
              esc(pcFileName(f.f)) + '</b><small>' + f.w + ' × ' + f.h + (f.small ? ' · ' + esc(S('keeper_img_small')) : '') + '</small></button>').join('') + '</div>' +
            '<div class="mw-acts tall">' + B(S('profile_cancel'), 'dlgClose') + '</div>', 'c', 'keeper-import');
        }
        case 'kiFrame': {
          // Cadrage (KeeperFramingDialog) : l'écran du mode en réduction ; l'image se glisse, se zoome et s'assombrit.
          const surv = d.m === 'watch', dog = d.m === 'dog', b = (t) => '<span class="pcs-b">' + esc(S(t)) + '</span>';
          const scene = pcScene({ m: d.m, img: d, fx: surv ? '' : 'air:heat:1', veil: '', frame: surv,
            title: S({ warm: 'preclim_scene_warm', dog: 'preclim_scene_dog', watch: 'preclim_surv_screen_title', camp: 'preclim_scene_night' }[d.m]), red: surv, cam: surv, size: surv ? 42 : 38,
            msg: esc(surv ? S('preclim_surv_screen_text') : dog ? S('preclim_dog_title') : S('preclim_state_run') + ' · ' + S('preclim_fan') + ' 4 · A/C'),
            temp: surv ? null : 22, tempCls: ' heat' + (dog ? ' dog' : ''), setpoint: S('preclim_scene_setpoint'), outside: dog ? '' : S('preclim_outside', '12 °C'), bar: null,
            status: esc(S('preclim_started_at', '14:00')), rec: '', low: S('preclim_lock_ok'), low2: S('preclim_scene_threshold', 30), hint: S('preclim_scene_unlock'),
            tele: S('preclim_battery', '78 %') + '  ·  14:30', btns: (surv ? '' : b(d.m === 'camp' ? 'preclim_scene_sleep' : 'preclim_temp')) + b('preclim_hide') + b('preclim_stop') });
          return win(1040, '<div class="mw-ct">' + esc(S('keeper_img_frame_title', S(PC_NAME[d.m]))) + '</div><div class="ki-hint">' + esc(S('keeper_img_frame_hint')) + '</div>' +
            '<div class="ki-prev"><div class="ki-scene">' + scene + '</div><div class="ki-touch" data-kidrag="1"></div></div>' +
            '<div class="ki-sl"><label>' + esc(S('keeper_img_zoom')) + range('kiZoom', 100, 250, d.zoom) + '</label><label>' + esc(S('keeper_img_dim')) + range('kiDim', 0, 70, d.dim) + '</label></div>' +
            '<div class="mw-acts tall">' + B(S('keeper_img_center'), 'kiCenter') + B(S('profile_cancel'), 'dlgClose') + B(S('profile_save'), 'kiSave', 'p') + '</div>', 'c', 'keeper-frame');
        }
        case 'kiReset':
          return confirm({ tone: 'warn', title: S('keeper_img_reset_title'), msg: S('keeper_img_reset_text'), yes: S('keeper_img_reset'), no: S('profile_cancel'), yesAct: 'kiResetOk' });
        case 'kiRefuse':
          return confirm({ tone: 'warn', title: S('keeper_img_err_title'), msg: S('keeper_img_err_small', 960, 480), yes: S('preclim_unlock_ok'), yesAct: 'kiBack' });
        case 'pcCamp': {
          // Avertissement montré à chaque choix de la tuile « Camping » (PreClimatePopupOverlay.montrerAvertCamping).
          const row = (ico, t) => '<div class="mw-unl"><span class="mw-badge warn">' + ico + '</span><div><span>' + esc(t) + '</span></div></div>';
          return win(820, '<span class="mw-badge big warn">' + MW.tent + '</span><div class="mw-ct">' + esc(S('preclim_camp')) + '</div><div class="mw-unls">' +
            row(MW.tent, S('preclim_camp_warn_ready')) + row(MW.key, S('preclim_camp_warn_unlock')) + row(MW.battery, S('preclim_camp_warn_battery', state.preclim.camp.soc)) +
            row(MW.warning, S('preclim_camp_warn_lights')) + '</div>' +
            '<div class="mw-acts tall">' + B(S('profile_cancel'), 'pcCampNo') + B(S('preclim_unlimited_ok'), 'pcCampOk', 'w') + '</div>', 'c', 'preclim-camp-warn');
        }
        case 'pcUnlock': {
          const row = (ico, t, dsc) => '<div class="mw-unl"><span class="mw-badge warn">' + ico + '</span><div><b>' + esc(S(t)) + '</b><span>' + esc(S(dsc)) + '</span></div></div>';
          return win(780, '<span class="mw-badge big warn">' + MW.key + '</span><div class="mw-ct">' + esc(S('preclim_unlock_title')) + '</div>' +
            '<div class="mw-cm">' + esc(S('preclim_unlock_intro')) + '</div><div class="mw-unls">' +
            row(MW.handle, 'preclim_unlock_handle', 'preclim_unlock_handle_desc') + row(MW.key, 'preclim_unlock_key', 'preclim_unlock_key_desc') +
            row(MW.phone, 'preclim_unlock_app', 'preclim_unlock_app_desc') + '</div>' +
            '<div class="mw-acts tall">' + B(S('preclim_unlock_never'), 'pcUnlockNever') + B(S('preclim_unlock_ok'), 'pcUnlockOk', 'w') + '</div>', 'c', 'pc-unlock');
        }
        case 'immWarn': {
          // Avertissement (conflits possibles) ; l'astuce du glissement depuis le bord est retirée (2026-11-20).
          return confirm({ tone: 'warn', title: S('immersive_title'), yes: S('immersive_confirm_ok'), no: S('profile_cancel'), yesAct: 'immOk', cls: 'set-dialog',
            msg: S('immersive_confirm_msg') });
        }
        case 'immApps': {
          const query = d.query.trim().toLowerCase();
          const apps = APPS.filter((name) => name !== 'MG Launcher');
          const visible = apps.filter((name) => name.toLowerCase().includes(query) || IMMERSIVE_PACKAGES[name]?.includes(query));
          const ligne = (name) => '<div class="mw-imrow">' + appIcon(name) + '<div class="mw-imname"><span>' + esc(name) + '</span>' +
            (car().mg4Dash === 'compatible' && name === 'Waze' ? '<small class="a-imm-warning">' + esc(S('immersive_by_mg4dash')) + '</small>' : '') +
            '</div><div class="ov-seg mw-seg" role="group" aria-label="' + esc(name) + '">' +
            Object.entries(IMMERSIVE_MODES).map(([mode, key]) => {
              const selected = (d.draft[name] || 'NORMAL') === mode;
              return '<button' + (selected ? ' class="on"' : '') + ' aria-pressed="' + selected + '" data-a="immMode" data-v="' + esc(name + '|' + mode) + '">' + esc(S(key)) + '</button>';
            }).join('') + '</div></div>';
          const search = esc(S('dialog_search'));
          return win(1040, head(ico('cat_adjust'), S('immersive_title'), S('immersive_dialog_count', Object.keys(d.draft).length)) +
            (apps.length > 6 ? '<input class="a-input mw-imsearch" data-c="immQuery" data-fid="immQuery" aria-label="' + search + '" placeholder="' + search + '" value="' + esc(d.query) + '">' : '') +
            '<div class="mw-imhint">' + esc(S('immersive_hint')) + '</div>' +
            '<div class="mw-imlist" data-sk="imm">' + (visible.length ? visible.map(ligne).join('') : '<div class="mw-imempty">' + esc(S('immersive_empty')) + '</div>') + '</div>' +
            '<div class="mw-acts">' + B(S('profile_cancel'), 'dlgClose') + B(S('profile_save'), 'immSave', 'p') + '</div>', 'set-dialog mw-immersive', 'imm-apps');
        }
        case 'flIcon': {
          // Choix de l'icône (BubbleIcons.choisir) : catégories à gauche, recherche, grille.
          // Case de l'écran conducteur (2026-11-26) : symboles seuls, « Récentes » = les autres cases, le défaut marqué.
          const cl = !!d.cl, b = cl ? null : this.flTarget(); if (!cl && !b) return '';
          const app = !cl && !flIsInfo(b) && (b.content === 'icon' || flIsBar(flFind(this.ui.flEditing))), cur = cl ? d.cur : app ? b.icon || (flApps(b)[0] ? 'app:' + flApps(b)[0] : null) : flIconRef(b), q = d.q.trim().toLowerCase();
          const recents = cl ? d.recents : flAll(flSet(this.floatProfileId() || '')).filter((o) => o.id !== b.id && o.icon && (o.icon.startsWith('sym:') || (app && o.icon.startsWith('app:')))).map((o) => o.icon);
          const cats = [];
          if (app && flApps(b).length) cats.push(['app', S('floating_icon_cat_app'), flApps(b).map((a) => 'app:' + a)]);
          if (recents.length) cats.push(['recent', S('rule_cat_recent'), [...new Set(recents)]]);
          FL_SYM_CATS.forEach(([k, key, ns]) => cats.push([k, S(key), ns.map((n) => 'sym:' + n)]));
          const words = (ref) => (ref.slice(4).replace(/_/g, ' ') + ' ' + cats.filter((c) => c[2].includes(ref)).map((c) => c[1]).join(' ')).toLowerCase();
          const refs = q ? [...new Set(cats.flatMap((c) => c[2]))].filter((ref) => q.split(' ').every((w) => words(ref).includes(w))) : (cats.find((c) => c[0] === d.cat) || cats[0])[2];
          const search = esc(S('dialog_search'));
          return win(1180, head(MW.list, S('floating_icon_pick_title'), null,
              '<input class="a-input mw-imsearch" style="flex:0 0 340px;margin:0" data-c="flIconQ" data-fid="flIconQ" aria-label="' + search + '" placeholder="' + search + '" value="' + esc(d.q) + '">') +
            '<div class="mw-icwrap"><div class="mw-iccats">' + cats.map(([k, label, list]) => '<button class="mw-iccat' + (!q && k === d.cat ? ' on' : '') + '" data-a="flIconCat" data-v="' + k + '"><span>' + esc(label) + '</span><small>' + list.length + '</small></button>').join('') + '</div>' +
            '<div class="mw-icgrid">' + (refs.length ? refs.map((ref) => '<button class="mw-ic' + (ref === cur ? ' on' : '') + '" data-a="flIconSet" data-v="' + esc(ref) + '" aria-label="' + esc(ref.slice(4).replace(/_/g, ' ')) + '">' + flIconHtml(ref, ref.startsWith('app:') ? 40 : 30) + '</button>').join('')
              : '<div class="mw-imempty">' + esc(S('dialog_search_none')) + '</div>') + '</div></div>' +
            '<div class="mw-acts">' + B(S('profile_cancel'), cl ? 'clIconBack' : 'dlgClose') + '</div>', 'mw-iconpick', cl ? 'cl-icon' : 'fl-icon');
        }
        case 'powerOff':
          return confirm({ tone: 'danger', ico: MW.power, title: S('vehicle_power_dialog_title'), msg: S('vehicle_power_dialog_msg'),
            yes: S('vehicle_power_dialog_confirm'), no: S('vehicle_power_dialog_cancel'), yesAct: 'powerOk', cls: 'set-dialog' });
        case 'pickApp': case 'pickProfile': {
          // Grille de tuiles qui défile (AppDialog.choisir) : trois lignes et demie visibles, la tuile
          // coupée montre qu'il y a une suite ; le choix en cours est marqué.
          const app = d.type === 'pickApp';
          const items = app ? APPS.map((nm) => ({ v: nm, label: nm, mark: appIcon(nm) })) : state.profiles.map((p) => ({ v: p.id, label: p.name, mark: modePill(p) }));
          return win(1040, head(MW.list, S(app ? 'shortcuts_pick_app_title' : 'shortcuts_pick_profile_title'), S(app ? 'choice_count_apps' : 'choice_count_profiles', items.length)) +
            '<div class="mw-grid' + (items.length > 12 ? ' long' : '') + '" data-sk="pick">' + items.map((it) => '<button class="mw-choice' + (it.v === d.cur ? ' on' : '') + '" data-a="' + d.type + '" data-v="' + esc(it.v) + '">' + it.mark + '<b>' + esc(it.label) + '</b></button>').join('') + '</div>' +
            '<div class="mw-acts">' + B(S('profile_cancel'), 'pickCancel') + '</div>', '', 'mw-pick');
        }
        case 'flNew':
          // Nouveau bouton ou élément de plus : « Raccourci » ou « Information », puis la liste (choisirNouveau).
          return win(1040, head(MW.list, S(d.for === 'item' ? 'floating_bar_icon_add' : 'floating_new_button')) + '<div class="mw-grid two">' +
            [['pickFloat', FL_SYM.touch_app[0], 'floating_new_shortcut', 'floating_new_shortcut_hint'], ['flInfo', FL_INFO_ICO, 'floating_content_info', 'floating_new_info_hint']].map(([t, ico, k, hint]) =>
              '<button class="mw-choice" data-a="flNewGo" data-v="' + t + '">' + clIcoSvg([24, ico]) + '<b>' + esc(S(k)) + '</b><small>' + esc(S(hint)) + '</small></button>').join('') + '</div>' +
            '<div class="mw-acts">' + B(S('profile_cancel'), 'pickCancel') + '</div>', '', 'fl-new');
        case 'pickFloat': case 'flInfo': {
          // À la création : grande fenêtre avec « Retour ». Sinon la fenêtre compacte, trois tuiles par rangée (AppDialog.choisir).
          const info = d.type === 'flInfo', q = (d.q || '').trim().toLocaleLowerCase(appLang()), search = esc(S('dialog_search'));
          const all = info ? FL_INFOS.map((i) => [i, flInfoName(i), clIcoSvg(clIcoOf(i))])
            : flActions().map((a) => [a, S(ACTION_KEY[a]), scIcoSvg(a)]).concat(state.sc.custom.map((cs) => ['CUSTOM:' + cs.id, S('shortcuts_custom_prefix') + ' ' + cs.name, scIcoSvg('CUSTOM')]));
          const title = S(info ? 'floating_info_pick_title' : 'floating_choose_action'), big = d.for === 'button' || d.for === 'item';
          const tiles = all.filter((x) => x[1].toLocaleLowerCase(appLang()).includes(q)).map(([v, label, ico]) => '<button class="mw-choice' + (big ? '' : ' cp') + (v === d.cur ? ' on' : '') + '" data-a="' + d.type + 'Ok" data-v="' + esc(v) + '">' + ico + '<b>' + esc(label) + '</b></button>').join('') ||
            '<div class="mw-imempty">' + esc(S('dialog_search_none')) + '</div>';
          const field = '<input class="a-input ' + (big ? 'rp-q' : 'mw-imsearch') + '" data-c="flPickQ" data-fid="flPickQ" aria-label="' + search + '" placeholder="' + search + '" value="' + esc(d.q || '') + '">';
          if (big) return win(1180, '<div class="rp-top">' + B('‹ ' + S('dialog_back'), 'flNewBack') + '<span class="mw-t">' + esc(title) + '</span>' + field + B(S('profile_cancel'), 'pickCancel') + '</div>' +
            '<div class="rp-body"><div class="rp-grid four" data-sk="flpick">' + tiles + '</div></div>', 'rp', 'mw-pick');
          return win(1040, head(MW.list, title) + field + '<div class="mw-grid compact" data-sk="flpick">' + tiles + '</div>' +
            '<div class="mw-acts">' + B(S('profile_cancel'), 'pickCancel') + (d.for === 'tap' ? B(S('floating_tap_none'), 'flTapNone') : '') + '</div>', '', 'mw-pick');
        }
        case 'pickCustom': case 'sndImport': {
          // Même grille que le choix d'une application.
          const items = d.type === 'pickCustom' ? state.sc.custom.map((cs) => ({ v: cs.id, label: cs.name, mark: '<span class="fl-dot">★</span>' }))
            : USB_SOUNDS.map(([f, sec]) => ({ v: f, label: f + ' · ' + S('sound_seconds', fmtS(sec * 1000)), mark: MW.music }));
          const title = d.type === 'pickCustom' ? S('custom_pick_title') : S('sound_import_title', d.index + 1);
          const sub = d.type === 'sndImport' ? S('sound_import_subtitle') : null;
          return win(1040, head(d.type === 'sndImport' ? MW.music : MW.list, title, sub) +
            '<div class="mw-grid' + (items.length > 12 ? ' long' : '') + '" data-sk="pick">' + items.map((it) => '<button class="mw-choice" data-a="' + d.type + 'Ok" data-v="' + esc(it.v) + '">' + it.mark + '<b>' + esc(it.label) + '</b></button>').join('') + '</div>' +
            '<div class="mw-acts">' + (d.type === 'pickCustom' ? B(S('custom_create'), 'csNew') : '') + B(S('profile_cancel'), 'pickCancel') + '</div>', '', 'mw-pick');
        }
        case 'custom': {
          // Raccourci perso (dialog_custom_shortcut.xml) : nom, type en segments, champs du type.
          const cs = d.cs;
          const field = (label, inner, note) => '<div class="cs-f"><span class="mw-cap">' + esc(label) + '</span>' + inner + (note ? '<div class="cs-note">' + esc(note) + '</div>' : '') + '</div>';
          const input = (c, val, ph) => '<input class="a-input" type="text" data-c="' + c + '" data-fid="' + c + '" value="' + esc(val || '') + '" placeholder="' + esc(ph || '') + '">';
          const select = (c, cur, opts) => '<select class="a-select" data-c="' + c + '"><option value="">' + esc(S('custom_choose')) + '</option>' + opts.map(([v, lab]) => '<option value="' + esc(v) + '"' + (v === cur ? ' selected' : '') + '>' + esc(lab) + '</option>').join('') + '</select>';
          let fields = '';
          if (cs.kind === 'APP') fields = field(S('custom_field_app'), select('csApp', cs.app, APPS.map((a) => [a, a])));
          else if (cs.kind === 'FUNCTION') fields = field(S('custom_field_function'), select('csFn', cs.fn, CS_FUNCS.map(([f, tag]) => [f, f + ' · ' + S(tag)])), S('custom_function_note'));
          else if (cs.kind === 'BROADCAST') fields = field(S('custom_field_action'), input('csAction', cs.action, S('custom_hint_action'))) +
            field(S('custom_field_target'), select('csTarget', cs.target, ['MG4 Dashcam', 'Tasker', 'KeyMapper'].map((a) => [a, a]))) + field(S('custom_field_extras'), input('csExtras', cs.extras, S('custom_hint_extras')));
          else if (cs.kind === 'LINK') fields = field(S('custom_field_link'), input('csLink', cs.link, S('custom_hint_link')));
          else fields = field(S('custom_field_url'), input('csUrl', cs.url, S('custom_hint_url'))) +
            field(S('custom_field_method'), '<div class="ov-seg mw-seg sm">' + ['GET', 'POST'].map((m) => '<button' + ((cs.method || 'POST') === m ? ' class="on"' : '') + ' data-a="csMethod" data-v="' + m + '">' + m + '</button>').join('') + '</div>') +
            field(S('custom_field_body'), input('csBody', cs.body, S('custom_hint_body'))) +
            field(S('custom_field_token'), '<input class="a-input" type="password" data-c="csToken" data-fid="csToken" value="' + esc(cs.token || '') + '" placeholder="' + esc(S('custom_hint_token')) + '">') +
            '<div data-hl="cs-ask">' + field(S('custom_field_ask'), '<div class="ov-seg mw-seg sm">' + ['none', 'time', 'number', 'text'].map((m) => '<button' + ((cs.ask || 'none') === m ? ' class="on"' : '') + ' data-a="csAsk" data-v="' + m + '">' + esc(S('custom_ask_' + m)) + '</button>').join('') + '</div>') +
            ((cs.ask || 'none') !== 'none' ? field(S('custom_field_question'), input('csQuestion', cs.question, S('custom_hint_question')), S('custom_ask_note')) : '') + '</div>' +
            '<div class="cs-note">' + esc(S('custom_webhook_note')) + '</div>';
          return win(1040, head(MW.edit, S('custom_title'), S('custom_subtitle')) + '<div class="mw-pan mt14 cs-scroll" data-sk="cs">' + field(S('custom_field_name'), input('csName', cs.name)) +
            '<div class="ov-seg mw-seg" style="margin:10px 0">' + CS_KINDS.map((x) => '<button' + (cs.kind === x ? ' class="on"' : '') + ' data-a="csKind" data-v="' + x + '">' + esc(S(CS_KIND_KEY[x])) + '</button>').join('') + '</div>' +
            fields + (d.problem ? '<div class="mw-warn" style="margin-top:8px">' + esc(d.problem) + '</div>' : '') + '</div>' +
            '<div class="mw-acts">' + B(S('custom_test'), 'csDlgTest') + B(S('profile_cancel'), 'dlgClose') + B(S('custom_save'), 'csSave', 'p') + '</div>');
        }
        case 'garageRescue':
          return confirm({ tone: 'warn', ico: MW.warning, title: S('garage_rescue_title'), msg: S('garage_rescue_msg'), yes: S('garage_rescue_disable'), no: S('garage_rescue_keep'), yesAct: 'garageRescueOff' });
        case 'csAsk': {
          // Valeur demandée à l'envoi (WebhookAskDialog) : le nom en titre, la question dessous.
          const cs = state.sc.custom.find((x) => x.id === d.id) || {}, [hh, mm] = String(d.v).split(':');
          const st = (x, val) => '<button class="mw-step big" data-a="csAskStep" data-x="' + x + '" data-v="-1" data-rep>' + MW.minus + '</button><b>' + esc(val) + '</b><button class="mw-step big" data-a="csAskStep" data-x="' + x + '" data-v="1" data-rep>' + MW.plus + '</button>';
          const body = cs.ask === 'time' ? '<div class="cs-time">' + st('h', hh) + '<span>:</span>' + st('m', mm) + '</div>'
            : '<input class="a-input cs-askin" type="' + (cs.ask === 'number' ? 'text" inputmode="decimal' : 'text') + '" data-c="csAskVal" data-fid="csAskVal" value="' + esc(d.v) + '" placeholder="' + esc(cs.ask === 'number' ? S('custom_ask_number_hint') : '') + '">';
          return win(760, '<div class="mw-ct">' + esc(cs.name || '') + '</div><div class="mw-s center">' + esc(cs.question || cs.name || '') + '</div>' + body +
            '<div class="mw-acts">' + B(S('profile_cancel'), 'dlgClose') + B(S('custom_ask_send'), 'csAskSend', 'p') + '</div>', 'c set-dialog', 'cs-ask-dialog');
        }
        case 'replace':
          return confirm({ ico: MW.swap, title: S('adv_sc_replace_title'), yes: S('adv_sc_replace_ok'), no: S('profile_cancel'), yesAct: 'replaceOk',
            msg: S('adv_sc_replace_msg', keyName(d.item.key), S(press[d.item.press]) + ' · ' + this.scopeName(d.item.scope), this.actionLabel(d.old.action, d.old)) });
        case 'editAdv': {
          // Deux listes côte à côte (dialog_edit_shortcut.xml) : la fonction et le profil se
          // choisissent sans rien ouvrir, chaque liste défile de son côté.
          const it = state.sc.adv[d.index] || {};
          const acts = wheelActions().filter((a) => a !== 'NONE');
          if (d.action && !acts.includes(d.action)) acts.push(d.action);
          const opt = (a, v, label, on) => '<button class="mw-opt' + (on ? ' on' : '') + '" data-a="' + a + '" data-v="' + esc(v) + '">' + esc(label) + '</button>';
          const col = (cap, sk, items) => '<div class="mw-pan grow mw-listcol"><div class="mw-cap">' + esc(cap) + '</div><div class="mw-scroll" data-sk="' + sk + '">' + items + '</div></div>';
          // Les libellés du formulaire portent leur numéro d'étape (« 3 · Fonction ») : ici, le mot seul.
          const word = (key) => S(key).replace(/^.*·\s*/, '');
          return win(1040, head(MW.edit, S('adv_sc_edit_title'), keyName(it.key) + ' · ' + S(press[it.press])) + '<div class="mw-cols mt14" style="height:340px">' +
            col(word('adv_sc_step_action'), 'ed-action', acts.map((a) => opt('edAction', a, a === it.action ? this.actionLabel(a, it) : S(ACTION_KEY[a]), a === d.action)).join('')) +
            col(word('adv_sc_step_profile'), 'ed-scope', opt('edScope', '', S('adv_sc_all_profiles'), !d.scope) + state.profiles.map((p) => opt('edScope', p.id, p.name, d.scope === p.id)).join('')) + '</div>' +
            '<div class="mw-acts">' + B(S('profile_cancel'), 'dlgClose') + B(S('profile_save'), 'edSave', 'p') + '</div>');
        }
        case 'cal': {
          const w = d.w, pos = car().windows[w], moving = !!winMotion[w];
          const btn = (label, a, cls, v) => '<button class="b ' + (cls || '') + '" data-a="' + a + '"' + (v != null ? ' data-v="' + esc(v) + '"' : '') + '>' + esc(label) + '</button>';
          let body = '', acts = btn(S('win_cal_cancel'), 'calCancel');
          if (d.step === 1) {
            body = '<p>' + esc(S('win_cal_close_instruction')) + '</p>';
            acts += btn(S('win_cal_close_action'), 'calClose') + (pos <= 0 && !moving ? btn(S('win_cal_closed_action'), 'calNext', 'primary') : '');
          } else if (d.step === 2 || d.step === 3) {
            const down = d.step === 2;
            body = '<p>' + esc(S(down ? 'win_cal_down_instruction' : 'win_cal_up_instruction')) + '</p><div class="cal-hold"><button class="b primary cal-btn" data-hold="' + (down ? 'calDown' : 'calUp') + '">' + esc(S(down ? 'win_cal_down_action' : 'win_cal_up_action')) + '</button>' +
              '<span class="a-val" data-cal-timer>' + (d.holding ? fmtS(performance.now() - d.holding) + ' s' : '') + '</span></div>';
          } else {
            body = '<p>' + esc(S('win_cal_result', fmtS(d.down), fmtS(d.up))) + '</p>';
            acts += btn(S('win_cal_redo'), 'calRedo') + btn(S('win_cal_save'), 'calSave', 'primary');
          }
          return '<div class="a-scrim"><div class="a-dialog wide" role="dialog"><h3>' + esc(S('win_cal_wizard_title', S(WIN_KEY[w]))) + '</h3><div class="a-sub">' + esc(S('win_cal_step', d.step)) + '</div>' +
            (d.msg ? '<p style="color:var(--dash-warn)">' + esc(d.msg) + '</p>' : '') + body +
            '<div class="win-bar wide"><i style="width:' + pos + '%"></i></div><p style="font-size:13px;color:var(--dash-danger)">⚠ ' + esc(S('win_cal_warning')) + '</p>' +
            '<div class="actions">' + acts + '</div></div></div>';
        }
        case 'stClear':
          return confirm({ tone: 'danger', ico: MW.trash, title: S('stats_clear'), msg: S('stats_clear_confirm', state.stats.trips.length, state.stats.charges.length), yes: S('stats_clear'), no: S('nav_close'), yesAct: 'stClearOk', cls: 'st-dialog' });
        case 'stFix':
          // Sans clavier (StatsDialogs.tarif) : le prix entre un − et un +, et dessous le pas de ces
          // boutons. Un appui maintenu répète le pas.
          return win(680, head(MW.plug, S('stats_fix_tariff'), S('stats_fix_tariff_note')) +
            '<div class="mw-pan mt14"><div class="mw-price"><button class="mw-step big" data-a="stFixStep" data-v="-1" data-rep>' + MW.minus + '</button><div><b>' + esc(this.price(d.val)) + '</b><span>' + esc(state.stats.currency) + '/kWh</span></div>' +
            '<button class="mw-step big" data-a="stFixStep" data-v="1" data-rep>' + MW.plus + '</button></div>' +
            '<div class="ov-seg mw-seg sm">' + d.steps.map((st, i) => '<button' + (i === d.stepI ? ' class="on"' : '') + ' data-a="stFixPas" data-v="' + i + '">± ' + esc(this.price(st)) + '</button>').join('') + '</div></div>' +
            '<div class="mw-acts">' + B(S('nav_close'), 'dlgClose') + B(S('stats_tariff_default'), 'stFixDef') + B(S('stats_save'), 'stFixOk', 'p') + '</div>', 'st-dialog');
        case 'stComplete': {
          // Sans clavier (StatsDialogs.completer). Une heure reste « non renseignée » tant qu'on n'y
          // touche pas : enregistrer le seul type de prise ne doit pas inventer des horaires. Le
          // premier appui montre l'heure du relevé, la croix l'efface.
          const two = (x) => String(x).padStart(2, '0');
          const types = [['AC', 'stats_charge_ac'], ['DC', 'stats_charge_dc'], ['', 'stats_charge_unknown']];
          const step = (which, part, dir) => '<button class="mw-step" data-a="stStep" data-v="' + which + ':' + part + ':' + dir + '" data-rep>' + (dir > 0 ? MW.plus : MW.minus) + '</button>';
          const time = (which, key) => {
            const t = d[which];
            return '<div class="mw-pan grow"><div class="mw-timecap"><span class="mw-cap">' + esc(S(key).replace(/\s*\(.*$/, '')) + '</span>' + (t ? '<button class="mw-clear" data-a="stClearT" data-v="' + which + '" aria-label="' + esc(S('stats_charge_unknown')) + '">' + MW.close + '</button>' : '') + '</div>' +
              '<div class="mw-timerow' + (t ? '' : ' unset') + '">' + step(which, 'h', -1) + '<b>' + (t ? two(t[0]) : '– –') + '</b>' + step(which, 'h', 1) + '<em>:</em>' + step(which, 'm', -1) + '<b>' + (t ? two(t[1]) : '– –') + '</b>' + step(which, 'm', 1) + '</div></div>';
          };
          return win(820, head(MW.plug, S('stats_complete_session'), S('stats_complete_note')) + '<div class="mw-cap mt14 mb6">' + esc(S('stats_complete_type')) + '</div>' +
            '<div class="ov-seg mw-seg">' + types.map(([v, key]) => '<button' + ((d.typeSel || '') === v ? ' class="on"' : '') + ' data-a="stType" data-v="' + v + '">' + esc(S(key)) + '</button>').join('') + '</div>' +
            '<div class="mw-cols mt12">' + time('start', 'stats_complete_start') + time('end', 'stats_complete_end') + '</div>' +
            '<div class="mw-acts">' + B(S('nav_close'), 'dlgClose') + B(S('stats_save'), 'stCompleteOk', 'p') + '</div>', 'st-dialog');
        }
        case 'pMenu': {
          // AppDialog.choisir : le nom du profil en titre, les trois gestes en tuiles.
          const p = state.profiles.find((x) => x.id === d.id);
          return win(760, head(MW.list, p ? p.name : '', null) + '<div class="mw-grid three">' +
            [['profile_duplicate', 'pDup'], ['profile_rename', 'pRename'], ['profile_delete', 'pDel']].map(([k, a]) => '<button class="mw-choice" data-a="' + a + '" data-v="' + d.id + '"><b>' + esc(S(k)) + '</b></button>').join('') +
            '</div><div class="mw-acts">' + B(S('profile_cancel'), 'dlgClose') + '</div>');
        }
        case 'pRename':
          return win(620, head(MW.list, S('profile_rename_title'), null) + '<input class="a-input" style="width:100%" data-c="pName" data-fid="pName" maxlength="30" value="' + esc(d.name) + '">' +
            '<div class="mw-acts">' + B(S('profile_cancel'), 'dlgClose') + B(S('rule_save'), 'pRenameOk', 'p') + '</div>');
        case 'delProfile': {
          const p = state.profiles.find((x) => x.id === d.id);
          return confirm({ tone: 'danger', ico: MW.trash, title: S('profile_delete_title', p ? p.name : ''), yes: S('profile_delete'), no: S('profile_cancel'), yesAct: 'delOk' });
        }
        case 'about': {
          // Deux colonnes (dialog_app_info.xml) : l'application et ses crédits, puis les QR codes des dépôts.
          const pill = (key, v) => '<span class="mw-pillv"><i>' + esc(S(key)) + '</i>' + esc(v) + '</span>';
          return win(1000, '<div class="mw-cols"><div class="mw-col grow">' + head(MW.info, S('app_name'), S('info_based_on')) +
            '<div class="mw-pills">' + pill('info_version_label', APP_VERSION) + pill('info_firmware_label', state.fw === 'UNKNOWN' ? 'SWI???-00000' : state.fw + '-xxxxx') + '</div>' +
            '<div class="mw-credit">' + esc(S('info_made_with_love')) + '</div><div class="mw-thanks">' + esc(S('info_special_thanks')) + '</div></div>' +
            '<div class="mw-pan mw-qrs">' + qrBox('github', 'GitHub', 'https://github.com/SliDeeN/MG4Control', 150) +
            qrBox('gitlab', 'GitLab', 'https://gitlab.com/SliDeeN/mg4control', 150) + '</div></div><div class="mw-acts">' + B(S('nav_close'), 'dlgClose') + '</div>', 'set-dialog');
        }
        case 'diag':
          // Le journal plein cadre (dialog_diagnostic.xml) : les actions restent en haut, le reste défile.
          return win(1320, head(MW.bug, S('diag_title'), null, '<div class="mw-tools">' + B(S(d.copied ? 'diag_copied' : 'diag_copy'), 'diagCopy', 'sm') + B(S('diag_save'), 'diagDl', 'sm') +
            '<button class="mw-round" data-a="dlgClose" aria-label="' + esc(S('nav_close')) + '">' + MW.close + '</button></div>') +
            '<div class="mw-pan mw-log" data-sk="diag"><pre>' + esc(diagSample()) + '</pre></div>', 'set-dialog');
        default: return '';
      }
    }

    // ── Événements ─────────────────────────────────────────────────────────
    bindClusterDrag() {
      this.app.addEventListener('pointerdown', (e) => {
        const hit = e.target.closest('.cll-hit'), draft = this.ui.clLay;
        if (!hit || !draft || e.button !== 0 || !e.isPrimary) return;
        const svg = hit.ownerSVGElement, start = hit.dataset.v === 'g' ? 'g' : +hit.dataset.v;
        const bounds = svg.getBoundingClientRect(), side = Math.min(bounds.width, bounds.height);
        const left = bounds.left + (bounds.width - side) / 2, top = bounds.top + (bounds.height - side) / 2;
        let dragging = false, moved = false;
        svg.setPointerCapture(e.pointerId);
        const update = (ev) => {
          const x = (ev.clientX - left) / side * 260, y = (ev.clientY - top) / side * 260;
          const cell = clGeo(draft.L, true).cells.find((c) => x >= c.x && x <= c.x + c.w && y >= c.y && y < c.y + c.h);
          const inside = x >= 0 && x <= 260 && y >= 0 && y <= 260;
          const pos = y < 260 / 3 ? 'top' : y > 520 / 3 ? 'bottom' : 'middle';
          draft.drop = inside ? start === 'g' ? pos : cell?.slot : null;
          clPreviewSvg(svg);
        };
        const hold = setTimeout(() => {
          if (start !== 'g' && !draft.L.slots[start]) return;
          dragging = true; this._drag = true;
          update(e);
        }, 400);
        const move = (ev) => {
          if (dragging) update(ev);
          else if (Math.hypot(ev.clientX - e.clientX, ev.clientY - e.clientY) > 9) { moved = true; clearTimeout(hold); }
        };
        const finish = (ev) => {
          clearTimeout(hold);
          svg.removeEventListener('pointermove', move);
          svg.removeEventListener('pointerup', finish);
          svg.removeEventListener('pointercancel', finish);
          this._drag = false;
          if (ev.type === 'pointerup' && this.ui.clLay === draft && this.ui.dialog?.type === 'clLayout') {
            if (dragging) {
              update(ev);
              if (start === 'g' && draft.drop) { draft.L.gauge = draft.drop; draft.sel = 'g'; }
              else if (Number.isInteger(draft.drop) && draft.drop !== start) {
                const slots = draft.L.slots, target = draft.drop;
                [slots[start], slots[target]] = [slots[target], slots[start]];
                clTidySlots(slots); draft.sel = target;
              }
            } else if (!moved) draft.sel = start;
          }
          draft.drop = null;
          this.render();
        };
        svg.addEventListener('pointermove', move);
        svg.addEventListener('pointerup', finish);
        svg.addEventListener('pointercancel', finish);
      });
    }
    /** Cadrage d'une image : elle suit le doigt, jusqu'à son bord. */
    bindImageDrag() {
      this.app.addEventListener('pointerdown', (e) => {
        const z = e.target.closest('[data-kidrag]'), d = this.ui.dialog;
        if (!z || d?.type !== 'kiFrame' || e.button !== 0) return;
        e.preventDefault();
        const scale = z.getBoundingClientRect().width / 1280;
        let px = e.clientX, py = e.clientY;
        const move = (ev) => {
          const p = pcPlace(d, PC_PHOTO.w, PC_PHOTO.h), ox = p.w - PC_PHOTO.w, oy = p.h - PC_PHOTO.h;
          if (ox > 1) d.x = clamp(d.x - (ev.clientX - px) / scale / ox * 100, 0, 100);
          if (oy > 1) d.y = clamp(d.y - (ev.clientY - py) / scale / oy * 100, 0, 100);
          px = ev.clientX; py = ev.clientY;
          pcFramePaint(this.app, d);
        };
        const end = () => { window.removeEventListener('pointermove', move); window.removeEventListener('pointerup', end); window.removeEventListener('pointercancel', end); };
        window.addEventListener('pointermove', move); window.addEventListener('pointerup', end); window.addEventListener('pointercancel', end);
      });
    }
    bind() {
      this.bindClusterDrag();
      this.bindImageDrag();
      this.app.addEventListener('click', (e) => {
        const t = e.target.closest('[data-a]');
        if (!t || !this.app.contains(t)) return;
        if (t.disabled || t.classList.contains('dis')) return;
        const segment = e.target.closest('[data-segment]');
        if (segment && t.getAttribute('role') === 'switch' && t.getAttribute('aria-checked') === segment.dataset.segment) return;
        if (['pkBg', 'hpBg', 'cgBg', 'pcBg'].includes(t.getAttribute('data-a')) && e.target !== t) return; // clic dans la carte
        this.act(t.getAttribute('data-a'), t.getAttribute('data-v'), t);
      });
      this.app.addEventListener('input', (e) => {
        const t = e.target;
        if (t.type === 'range') {
          paintRange(t);
          const out = this.app.querySelector('[data-out="' + t.getAttribute('data-c') + '"]');
          const id = t.getAttribute('data-c');
          if (out) out.textContent = outText(id, t.value);
          if ((id === 'kiZoom' || id === 'kiDim') && this.ui.dialog?.type === 'kiFrame') {
            this.ui.dialog[id === 'kiZoom' ? 'zoom' : 'dim'] = +t.value; pcFramePaint(this.app, this.ui.dialog);
          }
          if (id === 'pkBri' && this.ui.overlay) this.ui.overlay.left = popupDelay();
          if (id === 'ccLow' || id === 'ccHigh') ccBarLive(t);
        } else if (t.getAttribute('data-c') === 'eName' && this.ui.edit) {
          this.ui.edit.name = t.value;
        } else if (t.getAttribute('data-c') === 'rName' && this.ui.rEdit) {
          this.ui.rEdit.rule.name = t.value;
        } else if (t.getAttribute('data-c') === 'rvField' && this.ui.dialog?.item) {
          this.ui.dialog.item[t.dataset.x] = t.value;
        } else if (t.getAttribute('data-c') === 'rResourceField' && this.ui.dialog) {
          this.ui.dialog[t.dataset.x] = t.value;
        } else if (t.getAttribute('data-c') === 'rQ' && this.ui.dialog) {
          this.ui.dialog.q = t.value; this.render();   // recherche de la grande fenêtre, à chaque lettre
        } else if ((t.getAttribute('data-c') === 'actPickQ' && this.ui.dialog?.type === 'actPick') || (t.getAttribute('data-c') === 'flPickQ' && this.ui.dialog)) {
          this.ui.dialog.q = t.value;
          this.render();
        } else if ((t.getAttribute('data-c') === 'flIconQ' && this.ui.dialog?.type === 'flIcon') || (t.getAttribute('data-c') === 'flShowQ' && this.ui.dialog?.type === 'flShow')) {
          this.ui.dialog.q = t.value;
          this.render();
        } else if (t.getAttribute('data-c') === 'immQuery' && this.ui.dialog?.type === 'immApps') {
          this.ui.dialog.query = t.value;
          this.app.querySelector('.mw-imlist').scrollTop = 0;
          this.render();
        } else if (t.getAttribute('data-c') === 'clModName' && this.ui.clLay) {
          this.ui.clLay.name = t.value;   // sans redessiner : le curseur reste dans le champ
        } else if (t.getAttribute('data-c') === 'clPickQuery' && this.ui.dialog?.type === 'clLayoutPick') {
          this.ui.dialog.query = t.value;
          this.app.querySelector('[data-sk="clinfo"]').scrollTop = 0;
          this.render();
        }
      });
      this.app.addEventListener('change', (e) => {
        const t = e.target.closest('[data-c]');
        if (t) this.change(t.getAttribute('data-c'), t);
      });
      this.app.addEventListener('keydown', (e) => {
        if (e.key === 'Enter' && e.target.matches('input.a-input')) e.target.blur();
      });
      // Bulles : appui court = le raccourci ; appui long (0,5 s) = la déplacer, place gardée en proportion de l'écran.
      this.app.addEventListener('pointerdown', (e) => {
        const b = e.target.closest('[data-fl]');
        if (!b) return;
        e.preventDefault();
        const id = b.getAttribute('data-fl'), x0 = e.clientX, y0 = e.clientY, rect = this.app.getBoundingClientRect(), r0 = b.getBoundingClientRect();
        const it = flFind(id), barre = flIsBar(it), icone = e.target.closest('[data-fli]'), rang = icone ? +icone.getAttribute('data-fli') : null;
        const cx = r0.left + r0.width / 2 - x0, cy = r0.top + r0.height / 2 - y0, hw = r0.width / rect.width / 2, hh = r0.height / rect.height / 2;
        let drag = false, moved = false, pos = null, haut = b.classList.contains('bar');
        const timer = setTimeout(() => { drag = true; this._drag = true; b.classList.add('moving'); }, LONG_MS);
        const move = (ev) => {
          if (!drag) { if (Math.hypot(ev.clientX - x0, ev.clientY - y0) > 10) { moved = true; clearTimeout(timer); } return; }
          const x = (ev.clientX + cx - rect.left) / rect.width, y = (ev.clientY + cy - rect.top) / rect.height;
          if (barre) {
            // Une barre passe par-dessus la barre noire du haut, sans changer de taille.
            pos = { x: clamp(x, hw, 1 - hw), y: clamp(y, hh, 1 - hh) };
            b.style.left = pos.x * 1280 + 'px'; b.style.top = pos.y * 480 + 'px';
            return;
          }
          // Lâché sur la barre noire, un bouton en prend la hauteur ; il la rend en sortant.
          haut = y < (haut ? 0.11 : 0.07);
          pos = { x: clamp(x, 0.04, 0.96), y: haut ? 0.06 : clamp(y, 0.12, 0.94) };
          if (haut) pos.bar = true;
          b.classList.toggle('bar', haut);
          b.style.height = (haut ? 30 : Math.round(44 + 52 * it.size / 100)) + 'px';
          b.style.left = (pos.x * 100) + '%'; b.style.top = haut ? '3px' : (pos.y * 100) + '%';
        };
        const up = () => {
          clearTimeout(timer);
          window.removeEventListener('pointermove', move); window.removeEventListener('pointerup', up); window.removeEventListener('pointercancel', up);
          if (drag) {
            this._drag = false;
            // Place retenue pour l'application à l'écran ; ailleurs, la dernière utilisée.
            if (it && pos) { Object.assign(it, { x: pos.x, y: pos.y, bar: !!pos.bar }); it.places = { ...it.places, [frontApp()]: pos }; }
            return commit();
          }
          if (!moved) this.floatPress(id, rang);
        };
        window.addEventListener('pointermove', move); window.addEventListener('pointerup', up); window.addEventListener('pointercancel', up);
      });
      // Pop-up HVAC : AUTO tenu 1 s fait avancer le débit ; le clic qui suit le relâchement est ignoré.
      this.app.addEventListener('pointerdown', (e) => {
        if (!e.target.closest('[data-hold-auto]')) return;
        clearTimeout(this._autoT);
        this._autoT = setTimeout(() => { this._autoHeld = true; this.hvacVolStep(); }, 1000);
        const stop = () => { clearTimeout(this._autoT); window.removeEventListener('pointerup', stop); window.removeEventListener('pointercancel', stop); };
        window.addEventListener('pointerup', stop); window.addEventListener('pointercancel', stop);
      });
      // Ordre des profils : appui long sur une carte de la liste, puis glisser (startProfileDrag).
      this.app.addEventListener('click', (e) => { if (this._noClick) { e.stopImmediatePropagation(); e.preventDefault(); } }, true);
      this.app.addEventListener('pointerdown', (e) => {
        const item = e.target.closest('.p-item');
        if (!item || this.ui.screen !== 'profiles' || this.ui.dialog || this.ui.overlay) return;
        const y0 = e.clientY, x0 = e.clientX;
        const annuler = () => {
          clearTimeout(minuterie);
          window.removeEventListener('pointermove', bouge); window.removeEventListener('pointerup', annuler); window.removeEventListener('pointercancel', annuler);
        };
        const bouge = (ev) => { if (Math.hypot(ev.clientX - x0, ev.clientY - y0) > 10) annuler(); };
        const minuterie = setTimeout(() => { annuler(); this.startProfileDrag(item); }, LONG_MS);
        window.addEventListener('pointermove', bouge); window.addEventListener('pointerup', annuler); window.addEventListener('pointercancel', annuler);
      });
      // Boutons − et + des saisies sans clavier : un appui fait un pas, un appui maintenu le répète.
      // La maquette redessine tout à chaque pas : le bouton relâché n'est plus celui qui a été
      // enfoncé, il n'y a donc pas de clic en plus à la fin.
      const stopRepeat = () => { clearTimeout(this._repT); clearInterval(this._repI); };
      this.app.addEventListener('pointerdown', (e) => {
        const t = e.target.closest('[data-rep]');
        if (!t) return;
        const a = t.getAttribute('data-a'), v = t.getAttribute('data-v');
        stopRepeat();
        this._repT = setTimeout(() => { this._repI = setInterval(() => this.act(a, v, null), 110); }, 450);
      });
      window.addEventListener('pointerup', stopRepeat);
      window.addEventListener('pointercancel', stopRepeat);
      // Assistant de calibration : la vitre bouge tant que le bouton reste enfoncé, et l'appui est chronométré.
      this.app.addEventListener('pointerdown', (e) => {
        const h = e.target.closest('[data-hold]');
        const d = this.ui.dialog;
        if (h && d && d.type === 'cal') {
          e.preventDefault();
          d.holding = performance.now();
          moveWindow(d.w, h.getAttribute('data-hold') === 'calDown' ? 1 : -1);
        }
      });
      const release = () => {
        const d = this.ui.dialog;
        if (d && d.type === 'cal' && d.holding) {
          const ms = Math.round(performance.now() - d.holding);
          d.holding = null;
          moveWindow(d.w, 0);
          if (ms < 800 || ms > 15000) {
            d.msg = S(ms < 800 ? 'win_cal_too_short' : 'win_cal_too_long', fmtS(ms));
            d.step = 1;
          } else if (d.step === 2) { d.down = ms; d.step = 3; d.msg = null; }
          else { d.up = ms; d.step = 4; d.msg = null; }
          this.render();
        }
      };
      this.app.addEventListener('pointerup', release);
      this.app.addEventListener('pointercancel', release);
      window.addEventListener('pointerup', () => { if (this.ui.dialog && this.ui.dialog.holding) release(); });
    }

    act(a, v, el) {
      const c = car(), s = state.settings, u = this.ui, e = u.edit, sc = state.sc;
      const n = v != null ? +v : null;
      const r = () => { commit(); };
      if (this.extAct(a, v, el)) return;
      switch (a) {
        // Navigation
        case 'nav': this.ui.rEdit = null; return this.go(u.screen === v ? 'dashboard' : v);
        case 'close': this.ui.screen = 'dashboard'; return this.render();
        case 'tab': {
          const [key, i] = v.split(':');
          if (key === 'sc') this.resetShortcutDraft(i);
          u.tabs[key] = key === 'sc' || isNaN(+i) ? i : +i;
          const sc2 = this.app.querySelector('.a-scroll');
          if (sc2) sc2.scrollTop = 0;
          this._lastKey = null; return this.render();
        }
        case 'logo':
          // Comme MainActivity : le logo ramène au tableau de bord ; cinq appuis ouvrent le diagnostic.
          if (!state.diagUnlocked && ++u.logoTaps >= 5) { u.logoTaps = 0; state.diagUnlocked = true; commit(); this.toast(S('diagnostic_unlocked')); }
          if (u.screen !== 'dashboard') { u.screen = 'dashboard'; u.rEdit = null; this.render(); }
          return;
        case 'reopen':
          setTimeout(() => ruleEvent('app_start'), 600);
          // Relancer l'app sans avoir forcé de mode : le firmware est toujours inconnu, l'avertissement revient.
          if (state.fw === 'UNKNOWN' && !state.forced) state.fwDismissed = false;
          soundFire('app_start');
          u.screen = state.settings.defaultScreen; return commit();
        // Conduite
        case 'drive': if (W.drive(v)) r(); return;
        case 'energy': if (W.energy(!c.energy)) r(); return;
        case 'regen': if (W.regen(v)) r(); return;
        // Sécurité
        case 'adas': if (W.adas(n)) r(); return;
        case 'tsr': if (W.tsr(!c.tsr)) r(); return;
        case 'overspeed': if (W.bool('overspeed', !c.overspeed)) r(); return;
        case 'speedTone': if (W.bool('speedTone', !c.speedTone)) r(); return;
        case 'sound': if (W.bool('sound', !c.sound)) r(); return;
        case 'aebOn': if (W.bool('aebOn', !c.aebOn)) r(); return;
        case 'aebMode': if (W.aebMode(n)) r(); return;
        case 'aebSen': if (W.aebSen(n)) r(); return;
        case 'elkOn': if (W.elkOn(c.elkMode === ELK.OFF)) r(); return;
        case 'elkMode': if (W.elkMode(n)) r(); return;
        case 'elkSen': if (W.elkSen(n)) r(); return;
        case 'elkSound': if (W.bool('elkSound', !c.elkSound)) r(); return;
        case 'elkVib': if (W.bool('elkVib', !c.elkVib)) r(); return;
        case 'esc': if (W.esc(n === 1)) r(); return;
        case 'dms': if (W.bool('dms', n === 1)) r(); return;
        case 'dmsSen': if (W.dmsSen(n)) r(); return;
        // Confort (jamais bloqué par le verrou de vitesse)
        case 'steer': c.steering = !c.steering; return r();
        case 'seatL': c.seatL = n; return r();
        case 'seatR': c.seatR = n; return r();
        case 'climPower': c.clim.power = !c.clim.power; return r();
        case 'climAc': c.clim.ac = !c.clim.ac; return r();
        case 'climAuto': setClimAuto(!c.clim.auto); return r();
        case 'climEco': c.clim.eco = !c.clim.eco; return r();
        case 'climAutoVol': c.clim.autoVol = n; return r();
        case 'climLoop': autoTouched('loop'); c.clim.loop = n; return r();
        case 'climDefR': c.clim.defR = !c.clim.defR; return r();
        // Profils
        case 'pApply': { const p = state.profiles.find((x) => x.id === v); if (p) applyProfile(p, { manual: true, toast: true }); return; }
        case 'pEdit': { const p = state.profiles.find((x) => x.id === v); this.startEdit(p); u.screen = 'profileEdit'; return this.render(); }
        case 'pDefault': {
          // Toast écrit en dur en français dans l'app (ProfileFragment), quelle que soit la langue.
          const p = state.profiles.find((x) => x.id === v);
          state.defaultId = v; clSync(); r(); return this.toast('Profil par défaut : ' + (p ? p.name : ''));
        }
        case 'pDel': u.dialog = { type: 'delProfile', id: v }; return this.render();
        // Menu ⋮ de la carte (ProfileFragment.menuProfil) : Dupliquer, Renommer, Supprimer.
        case 'pMenu': u.dialog = { type: 'pMenu', id: v }; return this.render();
        case 'pDup': {
          u.dialog = null;
          const p = state.profiles.find((x) => x.id === v);
          if (!p) return this.render();
          if (state.profiles.length >= MAX_PROFILES) { this.render(); return this.toast(S('profile_max_reached', MAX_PROFILES)); }
          // ProfileCopy.name : « <nom> Copie », puis « Copie 2 »… ; le tout tient en 30 caractères.
          const taken = state.profiles.map((x) => x.name.toLowerCase()), word = S('profile_copy_word');
          let name = '';
          for (let n = 1; ; n++) {
            const suf = ' ' + word + (n > 1 ? ' ' + n : '');
            name = p.name.trim().slice(0, Math.max(1, 30 - suf.length)).trimEnd() + suf;
            if (!taken.includes(name.toLowerCase())) break;
          }
          const copy = Object.assign(JSON.parse(JSON.stringify(p)), { id: uid(), name, bt: null });   // sans téléphone (ProfileCopy.duplicate)
          state.clCfg[copy.id] = rClone(clCfg(p.id));
          state.profiles.splice(state.profiles.indexOf(p) + 1, 0, copy);
          r(); return this.toast(S('profile_duplicated_fmt', name));
        }
        case 'pRename': { const p = state.profiles.find((x) => x.id === v); u.dialog = p ? { type: 'pRename', id: v, name: p.name } : null; return this.render(); }
        case 'pRenameOk': {
          const d = u.dialog, p = d && state.profiles.find((x) => x.id === d.id), n = ((d && d.name) || '').trim().slice(0, 30);
          u.dialog = null; if (p && n) p.name = n; return r();
        }
        case 'delOk': {
          const id = u.dialog.id;
          state.profiles = state.profiles.filter((x) => x.id !== id);
          delete state.clCfg[id];
          if (state.defaultId === id) state.defaultId = null;
          clSync(); u.dialog = null; return r();
        }
        case 'pNew':
          if (state.profiles.length >= MAX_PROFILES) return this.toast(S('profile_max_reached', MAX_PROFILES));
          this.startEdit(null); u.screen = 'profileEdit'; return this.render();
        // Éditeur
        case 'eDrive': e.driveMode = v; return this.render();
        case 'eEnergy': e.energy = !e.energy; return this.render();
        case 'eRegen': e.regen = v; return this.render();
        case 'eRegenOn': e.regenOn = e.regenOn === false; return this.render();
        case 'eTsr': e.tsr = !e.tsr; return this.render();
        case 'eAdas': e.adas = n; return this.render();
        case 'eOverspeed': e.overspeed = !e.overspeed; return this.render();
        case 'eSpeedTone': e.speedTone = !e.speedTone; return this.render();
        case 'eSound': e.sound = !e.sound; return this.render();
        case 'eAebOn': e.aebOn = !e.aebOn; return this.render();
        case 'eAebMode': e.aebMode = n; return this.render();
        case 'eAebSen': e.aebSen = n; return this.render();
        case 'eElkOn': e.elkOn = !e.elkOn; return this.render();
        case 'eElkMode': e.elkMode = n; return this.render();
        case 'eElkSen': e.elkSen = n; return this.render();
        case 'eElkSound': e.elkSound = !e.elkSound; return this.render();
        case 'eElkVib': e.elkVib = !e.elkVib; return this.render();
        case 'eEsc': e.esc = n === 1; return this.render();
        case 'eDms': e.dms = n === 1; return this.render();
        case 'eDmsSen': e.dmsSen = n; return this.render();
        case 'eSteerApply': e.steeringApply = !e.steeringApply; return this.render();
        case 'eBeamOn': e.beam = e.beam == null ? true : null; return this.render();
        case 'eBeam': e.beam = v === '1'; return this.render();
        case 'eSteer': e.steeringOn = n === 1; return this.render();
        case 'eSeatApply': e.seatApply = !e.seatApply; return this.render();
        case 'eSeatL': e.seatL = n; return this.render();
        case 'eSeatR': e.seatR = n; return this.render();
        case 'eDefault': e._default = !e._default; return this.render();
        case 'eCat': { const key = el.getAttribute('data-x'); e.cat[key] = !catOn(e, key); return this.render(); }
        case 'eCancel': u.edit = null; u.screen = 'profiles'; return this.render();
        case 'eSave': {
          const name = (e.name || '').trim();
          if (!name) return this.toast(S('profile_name_required'));
          if (!['drive', 'safety', 'comfort'].some((c2) => catOn(e, c2))) return this.toast(S('profile_cat_none_enabled'));
          const p = Object.assign({}, e, { name });
          if (caps().a9 && caps().heat) p.heatChosen = true;
          const isDef = p._default; delete p._new; delete p._default;
          const i = state.profiles.findIndex((x) => x.id === p.id);
          if (i >= 0) state.profiles[i] = p;
          else { state.profiles.push(p); flSet(p.id); }
          if (isDef) state.defaultId = p.id; else if (state.defaultId === p.id) state.defaultId = null;
          clSync();
          u.edit = null; u.screen = 'profiles'; return r();
        }
        // Réglages
        case 'lang': state.appLang = v; return r();
        case 'defScreen': s.defaultScreen = v; return r();
        case 'theme': s.theme = v; return r();
        case 'api': if (s.api) { s.api = false; return r(); } u.dialog = { type: 'apiConfirm' }; return this.render();
        // API Profils (#288) : il faut répondre, toucher à côté ne ferme pas la fenêtre.
        case 'papiAsk': u.dialog = { type: 'papi' }; return this.render();
        case 'papiYes': case 'papiNo': state.profileApi = { name: 'Launcher', pkg: 'com.example.launcher', ok: a === 'papiYes' }; u.dialog = null; return r();
        case 'papiRemove': state.profileApi = null; return r();
        case 'apiOk': s.api = true; u.dialog = null; return r();
        case 'autoUpdate': s.autoUpdate = !s.autoUpdate; return r();
        case 'beta': s.beta = !s.beta; return r();
        case 'gate': s.gate = !s.gate; return r();
        case 'powerOff': return this.askPowerOff(true);
        case 'powerOk':
          // Confirmé depuis la fenêtre des Réglages ou depuis le bandeau : le levier est revérifié à l'envoi.
          u.dialog = null;
          if (u.overlay && u.overlay.type === 'power') { clearInterval(this._cd); u.overlay = null; }
          if (car().speed === 0) { c.on = false; commit(); this.toast(L('Véhicule mis hors tension, l\'écran reste actif.', 'Vehicle powered off, the screen stays on.')); } else this.render();
          return;
        case 'bkExport':
          u.dialog = { type: 'export', what: 'backup', dest: 'dl', title: S('backup_export_title'), sub: S('backup_export_subtitle'), go: S('backup_export'), stats: false }; return this.render();
        case 'bkImport': u.dialog = { type: 'bkImport' }; return this.render();
        case 'checkUpd': u.updFb = 'ok'; this.render(); clearTimeout(this._updT); this._updT = setTimeout(() => { u.updFb = null; this.render(); }, 3000); return;
        case 'cleanApk': u.apkFb = S('clean_apk_none'); this.render(); clearTimeout(this._apkT); this._apkT = setTimeout(() => { u.apkFb = null; this.render(); }, 3000); return;
        case 'about': u.dialog = { type: 'about' }; return this.render();
        case 'diag': u.dialog = { type: 'diag' }; return this.render();
        case 'diagCopy': if (u.dialog) u.dialog.copied = true; return this.render();   // le bouton dit « Copié ! », la fenêtre reste
        case 'diagDl': return this.toast(S('diag_saved'));
        case 'force': state.forced = v; state.fwDismissed = true; return r();
        // Raccourcis
        case 'scOn': sc.enabled = !sc.enabled; return r();
        case 'scFallback': sc.fallback = v; return r();
        case 'scAdasA': sc.adasA = n; return r();
        case 'scAdasB': sc.adasB = n; return r();
        case 'advOn': if (sc.advOn) { sc.advOn = false; return r(); } u.dialog = { type: 'advWarn' }; return this.render();
        case 'advWarnOk': sc.advOn = true; u.dialog = null; return r();
        case 'advGrant': sc.advService = true; r(); return this.toast(L('Simulation : service d\'accessibilité activé dans Android', 'Simulation: accessibility service enabled in Android'), 2800);
        case 'advRec':
          if (u.adv.rec) { u.adv.rec = false; clearTimeout(this._recT); this.render(); return this.toast(S('adv_sc_record_cancelled')); }
          u.adv.rec = true; clearTimeout(this._recT);
          this._recT = setTimeout(() => { if (u.adv.rec) { u.adv.rec = false; this.render(); } }, 15000);
          this.render(); emit('recording', { on: true }); return;
        case 'advPress': u.adv.press = v; return this.render();
        case 'advCreate': return this.advCreate();
        case 'advEdit': { const it = sc.adv[n]; u.dialog = { type: 'editAdv', index: n, action: it.action, scope: it.scope || '' }; return this.render(); }
        case 'advDel': sc.adv.splice(n, 1); return r();
        case 'replaceOk': { const d = u.dialog; sc.adv = sc.adv.filter((x) => x !== d.old); sc.adv.push(d.item); u.dialog = null; r(); return this.toast(S('adv_sc_saved')); }
        case 'pickApp': case 'pickProfile': return this.finishPick(a, v);
        case 'pickCustomOk': return this.finishPick('pickCustom', v);
        case 'pickCancel': u.dialog = null; return this.render();
        // Automatisation
        case 'foldP': state.auto.p.open = !state.auto.p.open; return r();
        case 'foldC': state.auto.c.open = !state.auto.c.open; return r();
        case 'foldB': state.auto.b.open = !state.auto.b.open; return r();
        case 'foldBri': state.auto.bri.open = !state.auto.bri.open; return r();
        case 'foldBh': state.auto.bh.open = !state.auto.bh.open; return r();
        case 'foldD': state.door.open = !state.door.open; return r();
        // Activer une automatisation déplie sa carte, la couper la replie.
        case 'autoB': state.auto.b.on = !state.auto.b.on; state.auto.b.open = state.auto.b.on; state.auto.b.fired = false; return r();
        case 'autoBri': state.auto.bri.on = !state.auto.bri.on; state.auto.bri.open = state.auto.bri.on; return r();
        case 'autoBh': state.auto.bh.on = !state.auto.bh.on; state.auto.bh.open = state.auto.bh.on; return r();
        case 'briTest': autoBrightness(); return r();
        case 'batHeat': c.batHeat = v === '1'; return r();
        case 'highBeam': c.highBeam = v === '1'; return r();
        case 'stSkipShort': state.stats.skipShort = !state.stats.skipShort; return r();
        case 'stBatOk': state.stats.batteryConfirmed = true; return r();
        case 'stSoh': setSoh(n); return r();
        case 'stBatChange': u.screen = 'stats'; u.tabs.st = 0; commit(); this.highlight('st-battery'); return;
        case 'autoP': state.auto.p.on = !state.auto.p.on; state.auto.p.open = state.auto.p.on; return r();
        case 'autoDir': state.auto.p.dir = v; return r();
        case 'autoC': state.auto.c.on = !state.auto.c.on; state.auto.c.open = state.auto.c.on; return r();
        case 'ruleOn': { const rule = state.auto.c[el.getAttribute('data-x')]; rule.on = !rule.on; return r(); }
        case 'ruleFanMode': { const [id, val] = v.split(':'); state.auto.c[id].auto = val === '1'; return r(); }
        case 'ruleAir': { const [id, val] = v.split(':'); const rule = state.auto.c[id]; rule.air = val === 'none' ? null : ((rule.air || 0) ^ +val) || null; return r(); }
        // « Inchangé » (-1) ne pilote plus la recirculation et garde le dernier mode choisi.
        case 'ruleRecirc': { const [id, val] = v.split(':'); const rule = state.auto.c[id]; rule.recircForce = +val >= 0; if (+val >= 0) rule.recirc = +val; return r(); }
        case 'acTrig': state.auto.c.trigger = v; return r();
        // Audio
        case 'doorOn': state.door.on = !state.door.on; state.door.open = state.door.on; return r();
        case 'doorRestore': state.door.restore = !state.door.restore; return r();
        // Overlays
        case 'pkBg': case 'pkClose': return this.closeOverlay();
        case 'hpBg': case 'hpClose': return this.closeOverlay();
        case 'cgBg': case 'cgClose': return this.closeOverlay();
        case 'cgLimit': {
          // Un cran de la limite : envoyé à la voiture ; sous le niveau actuel, la charge s'arrête.
          const ch = c.charge, o = u.overlay;
          if (!ch || !chargeLimitAdjustable() || !o) return;
          c.chargeLimit = n; o.hintPct = n; o.hint = n < ch.soc ? 'below' : 'sending';
          if (n > ch.soc) resumeCharge();
          clearTimeout(this._cgHint);
          this._cgHint = setTimeout(() => { const cur = this.ui.overlay; if (cur && cur.type === 'charge') { cur.hint = null; this.render(); } }, 1600);
          return r();
        }
        case 'cgPrice': {
          const ch = c.charge; if (!ch || !u.overlay) return;
          const def = ch.type === 'DC' ? state.stats.priceDc : state.stats.priceAc, val = ch.price != null ? ch.price : def;
          u.overlay.editor = { val, steps: priceSteps(Math.max(val, def)), stepI: 1 };
          return this.render();
        }
        case 'cgPriceStep': { const ed = u.overlay && u.overlay.editor; if (ed) ed.val = priceMove(ed.val, ed.steps[ed.stepI], n); return this.render(); }
        case 'cgPricePas': { const ed = u.overlay && u.overlay.editor; if (ed) ed.stepI = n; return this.render(); }
        case 'cgPriceCancel': if (u.overlay) u.overlay.editor = null; return this.render();
        case 'cgPriceDef': if (c.charge) c.charge.price = null; if (u.overlay) u.overlay.editor = null; return r();
        case 'cgPriceOk': if (c.charge && u.overlay && u.overlay.editor) c.charge.price = u.overlay.editor.val; if (u.overlay) u.overlay.editor = null; return r();
        case 'hpKey': if (v === 'ok' && this._autoHeld) { this._autoHeld = false; return; } return this.hvacKey(v);
        case 'hpEco': if (u.overlay) u.overlay.left = u.overlay.total; c.clim.eco = !c.clim.eco; return r();
        case 'projZone': return this.toggleHvacPopup();
        // Garde-voiture : fenêtre
        case 'pcBg': case 'pcClose': return this.closeOverlay();
        case 'pcMode': state.preclim.mode = v; return r();
        case 'pcDur': state.preclim.dur = n; return r();
        case 'pcDog': state.preclim.dog = !state.preclim.dog; if (state.preclim.dog) { state.preclim.surv = false; state.preclim.camping = false; } return r();
        case 'pcSurv': state.preclim.surv = !state.preclim.surv; if (state.preclim.surv) { state.preclim.dog = false; state.preclim.camping = false; } return r();
        // Mode camping : la tuile (avertissement à chaque choix), ses réglages
        case 'pcCamp': {
          const p = state.preclim;
          if (p.camping) { p.camping = false; return r(); }
          p.camping = true; p.dog = false; p.surv = false; u.dialog = { type: 'pcCamp' }; return r();
        }
        case 'pcCampNo': state.preclim.camping = false; u.dialog = null; return r();
        case 'pcCampOk': u.dialog = null; return r();
        case 'pcCampDelay': { const k = state.preclim.camp, i = CAMP_DELAYS.indexOf(k.delay); k.delay = CAMP_DELAYS[clamp((i < 0 ? 4 : i) + n, 0, CAMP_DELAYS.length - 1)]; return r(); }
        case 'pcCampSoc': state.preclim.camp.soc = clamp(state.preclim.camp.soc + n * 5, 10, 60); return r();
        case 'pcCampTemp': state.preclim.camp.temp = clamp(state.preclim.camp.temp + n, c.clim.tMin, c.clim.tMax); return r();
        case 'pcCampFan': state.preclim.camp.fan = clamp(state.preclim.camp.fan + n, c.clim.fMin, c.clim.fMax); return r();
        case 'pcCampRec': state.preclim.camp.record = v === '1'; return r();
        case 'pcCampScreen': state.preclim.camp.screen = v; return r();
        case 'pcCampAuto': state.preclim.camp.auto = v === '1'; return r();
        case 'pcCampAc': state.preclim.camp.ac = v === '1'; return r();
        case 'pcCampLoop': state.preclim.camp.loop = +v; return r();
        case 'pcCampMsg': { const k = state.preclim.camp; if (v === 'cam') k.msgCam = !k.msgCam; else k.msgEcall = !k.msgEcall; return r(); }
        case 'pcTemp': { const cl = c.clim; state.preclim.temp = clamp((state.preclim.temp ?? cl.temp) + n, cl.tMin, cl.tMax); return r(); }
        case 'pcFan': { const cl = c.clim; state.preclim.fan = clamp((state.preclim.fan ?? cl.fan) + n, cl.fMin, cl.fMax); return r(); }
        case 'pcAtTime': { const a = state.preclim.at; a.first = (pcFirst(a, pcMinute()) + n * 5 + PC_DAY) % PC_DAY; return r(); }
        case 'pcAtRun': state.preclim.at.run = clamp(state.preclim.at.run + n * 5, 5, 60); return r();
        case 'pcAtRuns': state.preclim.at.runs = clamp(state.preclim.at.runs + n, 1, 5); return r();
        case 'pcAtPause': state.preclim.at.pause = clamp(state.preclim.at.pause + n * 10, 10, 120); return r();
        case 'pcGo': {
          if (!pcCanStart()) return this.toast(S('preclim_need_park'), 3000);
          // Surveillance sans aucune application dashcam : refusée, sauf « Surveillance sans caméra » permis.
          if (state.preclim.mode === 'now' && state.preclim.surv && state.preclim.cam === 'none' && !state.preclim.nocam) return this.toast(S('preclim_surv_need_app'), 3000);
          // Rappel avant le départ : la clé, et les trois façons de déverrouiller.
          if (state.preclim.unlock) { u.dialog = { type: 'pcUnlock' }; return r(); }
          return this.pcLaunch();
        }
        case 'pcUnlockNever': state.preclim.unlock = false; u.dialog = null; return this.pcLaunch();
        case 'pcUnlockOk': u.dialog = null; return this.pcLaunch();
        case 'pcUnlockSw': state.preclim.unlock = !state.preclim.unlock; return r();
        case 'pcCam': state.preclim.cam = v === 'two' ? 'ok' : v; state.preclim.cam2 = v === 'two'; state.preclim.usb = null; return r();
        case 'pcCamSel': if (state.preclim.camSel !== +v) { state.preclim.camSel = +v; state.preclim.usb = null; } return r();
        case 'pcUsbTest': state.preclim.usb = 'testing'; r(); setTimeout(() => { if (state.preclim.usb === 'testing') { state.preclim.usb = 'ok'; commit(); } }, 1200); return;
        // Garde-voiture : écran de suivi
        case 'pcHide': if (state.pc) state.pc.hidden = true; return r();
        case 'pcAlertX': if (state.pc) { state.pc.alert = null; state.pc.wake = Date.now(); } return r();
        case 'pcSumOpen': u.dialog = null; return this.toast(L('Simulation · ouverture de Rivela 360', 'Simulation · opening Rivela 360'));
        case 'pcStop': {
          const pc = state.pc;
          if (!pc) return;
          // Pendant le programme, « Arrêter » demande confirmation ; pendant le décompte, « Annuler » suffit.
          if (pc.phase !== 'cd' && pc.phase !== 'ready') { u.dialog = { type: 'pcStopQ' }; return r(); }
          pcEnd('cancelled');
          return this.toast(S(pc.req.camping ? 'preclim_camp_cancelled' : pc.req.surv ? 'preclim_surv_cancelled' : 'preclim_cancelled'));
        }
        case 'pcStopYes': u.dialog = null; if (state.pc) pcEnd('stopped'); return r();
        case 'pcSleep': if (state.pc) state.pc.sleep = true; return r();
        case 'pcRuns': u.dialog = { type: 'pcRuns' }; return r();
        case 'pcSetTemp': if (state.pc) u.dialog = { type: 'pcSetTemp', v: state.pc.req.camping ? state.pc.req.camp.temp : state.pc.req.temp }; return r();
        case 'pcSetTempStep': u.dialog.v = clamp(u.dialog.v + n, c.clim.tMin, c.clim.tMax); return r();
        // Pendant une pause entre deux cycles, la consigne attend le cycle suivant.
        case 'pcSetTempOk': {
          const pc = state.pc, t = u.dialog.v; u.dialog = null;
          // Camping : la nuit en cours seulement, la température réglée avant le départ reste.
          if (pc) { if (pc.req.camping) pc.req.camp.temp = t; else pc.req.temp = t; pc.wake = Date.now(); if (pc.plan.some(([a, b]) => pc.min >= a && pc.min < b)) c.clim.temp = t; }
          return commit();
        }
        case 'kiImport': u.dialog = { type: 'kiImport', m: v, src: 'usb' }; return r();
        case 'kiSrc': u.dialog.src = v; return r();
        case 'kiOther': return this.toast(L('Ici s\'ouvre le sélecteur de fichiers d\'Android.', 'The Android file picker opens here.'), 2600);
        case 'kiPick': {
          const d = u.dialog, f = PC_FILES.find((x) => x.f === v);
          u.dialog = f.small ? { type: 'kiRefuse', m: d.m, src: d.src } : { type: 'kiFrame', m: d.m, f: v, zoom: 100, x: 50, y: 50, dim: 15 };
          return r();
        }
        case 'kiBack': u.dialog = { type: 'kiImport', m: u.dialog.m, src: u.dialog.src }; return r();
        case 'kiFrame': u.dialog = { ...state.preclim.img[v], type: 'kiFrame', m: v }; return r();
        case 'kiCenter': Object.assign(u.dialog, { zoom: 100, x: 50, y: 50 }); return r();
        case 'kiSave': { const { m, f, zoom, x, y, dim } = u.dialog; state.preclim.img[m] = { f, zoom, x, y, dim }; u.dialog = null; return commit(); }
        case 'kiReset': u.dialog = { type: 'kiReset', m: v }; return r();
        case 'kiResetOk': state.preclim.img[u.dialog.m] = null; u.dialog = null; return commit();
        case 'pcWake': if (state.pc) { state.pc.wake = Date.now(); state.pc.sleep = false; } return r();
        case 'pcNoCam': if (state.preclim.nocam) { state.preclim.nocam = false; return r(); } u.dialog = { type: 'pcNoCam' }; return r();
        case 'pcNoCamOk': state.preclim.nocam = true; u.dialog = null; return r();
        // Fenêtre du Garde-voiture : « Avancés » et réglages du mode montré (2026-12-09).
        case 'pcAdv': { const p = state.preclim, m = pcPopMode(); if (m === 'camp') p.campAdv = !p.campAdv; else p.cfg[m].adv = !p.cfg[m].adv; return r(); }
        case 'pcGear': this.closeOverlay(); u.screen = 'shortcuts'; u.tabs.sc = 'preclim'; return r();
        case 'pcCfgLock': { const g = state.preclim.cfg[pcPopMode()]; g.lock = clamp(g.lock + n * 5, 10, 60); return r(); }
        case 'pcCfgSoc': { const g = state.preclim.cfg[pcPopMode()]; g.soc = clamp(g.soc + n * 5, 10, 40); return r(); }
        case 'pcCfgScreen': state.preclim.cfg[pcPopMode()].screen = v; return r();
        case 'pcCfgRec': state.preclim.cfg[pcPopMode()].record = v === '1'; return r();
        case 'pcCfgOn': state.preclim.cfg.watch.on = v === '1'; return r();
        case 'pcCfgDeter': state.preclim.cfg.watch.deter = v === '1'; return r();
        case 'pcClAuto': state.preclim.cfg[pcPopMode()].clim.auto = v === '1'; return r();
        case 'pcClVol': state.preclim.cfg[pcPopMode()].clim.vol = +v; return r();
        case 'pcClLoop': state.preclim.cfg[pcPopMode()].clim.loop = +v; return r();
        case 'pcClOpt': { const k = pcPopMode() === 'camp' ? state.preclim.camp : state.preclim.cfg[pcPopMode()].clim; if (v === 'rear') k.air ^= AIR.REAR; else k[v] = !k[v]; return r(); }
        // Sens de l'air : le dernier allumé reste allumé (KeeperClimate.toggleAir).
        case 'pcClAir': { const k = pcPopMode() === 'camp' ? state.preclim.camp : state.preclim.cfg[pcPopMode()].clim, m = k.air ^ +v; if (m & (AIR.FACE | AIR.FEET | AIR.WS)) k.air = m; return r(); }
        case 'pcCluster': state.preclim.cluster = !state.preclim.cluster; return r();
        case 'hpAc': if (u.overlay) u.overlay.left = u.overlay.total; c.clim.ac = !c.clim.ac; return r();
        // Chauffages : le niveau d'un siège se choisit d'un toucher — l'application y amène la voiture
        // cran par cran, elle qui ne sait que descendre (Off → 3 → 2 → 1 → Off) ; bascule pour le volant.
        case 'hpSeat': { const [side, lv] = v.split(':'); if (u.overlay) u.overlay.left = u.overlay.total; if (side === 'L') c.seatL = +lv; else c.seatR = +lv; return r(); }
        case 'hpWheel': if (u.overlay) u.overlay.left = u.overlay.total; c.steering = !c.steering; return r();
        case 'hpLoop': if (u.overlay) u.overlay.left = u.overlay.total; autoTouched('loop'); c.clim.loop = n; return r();
        case 'hpAir': {
          // Mêmes boutons cumulables que la page Clim ; la lunette arrière est le dégivrage arrière.
          if (u.overlay) u.overlay.left = u.overlay.total;
          if (v === 'rear') { c.clim.defR = !c.clim.defR; return r(); }
          const next = Object.assign({}, c.clim.air, { [v]: !c.clim.air[v] });
          if (!next.face && !next.feet && !next.ws) return;
          setAir(next); return r();
        }
        case 'pkBri': c.brightness = n; if (u.overlay) u.overlay.left = popupDelay(); return r();
        case 'pkStar': { const p = state.profiles.find((x) => x.id === v); if (!p) return; state.defaultId = v; clSync(); if (u.overlay) u.overlay.left = popupDelay(); r(); return this.toast(S('profile_default_set', p.name)); }
        case 'pkProfile': { const p = state.profiles.find((x) => x.id === v); this.closeOverlay(); if (p) applyProfile(p, { manual: true }); return; }
        case 'pkPower': this.closeOverlay(); return this.askPowerOff();
        // Garde-voiture : comme le raccourci — la fenêtre, ou l'écran de suivi pendant un programme.
        case 'pkKeeper': this.closeOverlay(); return this.togglePreclim();
        case 'pkOpen': this.closeOverlay(); u.screen = state.settings.defaultScreen; return this.render();
        case 'cfYes': { const o = u.overlay; const p = state.profiles.find((x) => x.id === o.profileId); this.closeOverlay(); if (p) applyProfile(p, { via: o.battery ? L('batterie', 'battery') : L('température', 'temperature') }); return; }
        case 'cfNo': { const o = u.overlay; this.closeOverlay(); if (o && o.onNo) o.onNo(); return; }
        case 'pwCancel': return this.closeOverlay();
        // Dialogues
        case 'dlgClose': u.dialog = null; return this.render();
        case 'fwClose': state.fwDismissed = true; u.screen = 'closed'; commit(); return;
        // « Continuer » mène là où le firmware se choisit : Réglages › Infos, sur ses pastilles.
        case 'fwContinue': state.fwDismissed = true; u.screen = 'settings'; u.tabs.set = 3; commit(); this.highlight('s-fw'); return;
        case 'updBack': u.dialog = { type: 'update', step: 'info' }; return this.render();
        case 'edAction': if (u.dialog) u.dialog.action = v; return this.render();
        case 'edScope': if (u.dialog) u.dialog.scope = v; return this.render();
        case 'pickLang': state.appLang = v; u.dialog = null; return r();
        case 'updAuto': u.dialog = { type: 'update', step: 'data' }; return this.render();
        case 'updManual': u.dialog = { type: 'update', step: 'manual' }; return this.render();
        case 'updDownload': {
          u.dialog = { type: 'update', step: 'progress', pct: 0 }; this.render();
          const tick = () => { if (!u.dialog || u.dialog.step !== 'progress') return; u.dialog.pct += 12; if (u.dialog.pct >= 100) {
            u.dialog = null; this.toast(S('update_installing'), 2400);
            setTimeout(() => { this.toast(S('update_installed', 'v2.x.x'), 3000); }, 2600);
            return;
          } this.render(); setTimeout(tick, 220); };
          setTimeout(tick, 220); return;
        }
        case 'restoreYes': u.dialog = null; this.render(); return this.toast(S('profile_restore_done', state.profiles.length || 3));

        // ── Mode personnalisé, clim du profil, cycle regen, vitres, statistiques, MAJ ──
        case 'custom': { const [f, i] = v.split(':'); if (W.custom(f, +i)) r(); return; }
        case 'eCustom': { const [f, i] = v.split(':'); const key = { power: 'customPower', steer: 'customSteer', pedal: 'customPedal' }[f]; e[key] = +i; return this.render(); }
        case 'airFace': case 'airFeet': case 'airWs': {
          // Boutons cumulables ; l'air doit bien sortir quelque part : le dernier allumé ne s'éteint pas.
          const f = { airFace: 'face', airFeet: 'feet', airWs: 'ws' }[a];
          const next = Object.assign({}, c.clim.air, { [f]: !c.clim.air[f] });
          if (!next.face && !next.feet && !next.ws) return;
          setAir(next); return r();
        }
        case 'hvOn': e.hvac.enabled = !e.hvac.enabled; return this.render();
        case 'hvPower': e.hvac.power = !e.hvac.power; return this.render();
        case 'hvAc': e.hvac.ac = !e.hvac.ac; return this.render();
        case 'hvAuto': e.hvac.auto = !e.hvac.auto; return this.render();
        case 'hvLoop': e.hvac.loop = v === 'none' ? null : +v; return this.render();
        case 'hvEco': e.hvac.eco = v === 'none' ? null : v === '1'; return this.render();
        case 'hvVol': e.hvac.autoVol = v === 'none' ? null : +v; return this.render();
        case 'hvAir': {
          if (v === 'none') e.hvac.air = null;
          else { const m = (e.hvac.air || 0) ^ +v; e.hvac.air = m || null; }
          return this.render();
        }
        case 'garage': s.garage = !s.garage; return r();
        case 'garageRescueOff': s.garage = false; u.dialog = null; this.toast(S('settings_garage_mode') + ' · ' + S('rule_off')); return r();
        case 'profMoment': s.profMoment = v; return r();
        case 'readyDefault': s.readyDefault = !s.readyDefault; return r();
        case 'cluster': return this.clEditSet('cluster', !(u.clSel?.length ? u.clSel.every((id) => clCfg(id).cluster) : s.cluster));
        case 'clusterUnit': return this.clEditSet('clusterUnit', v);
        case 'clusterStyle': return this.clEditSet('clusterStyle', v);
        case 'clusterPill': return this.clEditSet('clusterPill', v);
        case 'clusterAvg': return this.clEditSet('clusterAvg', v);
        case 'clusterDist': return this.clEditSet('clusterDist', v);
        case 'clusterPowerMax': return this.clCommon('clusterPowerMax', v);
        case 'actPick': {
          const attrs = {}; [...el.attributes].forEach((x) => { attrs[x.name] = x.value; });
          u.dialog = { type: 'actPick', c: el.getAttribute('data-c2'), attrs, cur: el.getAttribute('data-cur'), q: '' }; return this.render();
        }
        case 'actPickSet': case 'actPickNone': {
          // Comme un choix dans l'ancienne liste : le même traitement (cibles, profils, applis…).
          const d0 = u.dialog; if (!d0) return true; u.dialog = null;
          const fake = { value: a === 'actPickNone' ? 'NONE' : v, getAttribute: (k) => (k in d0.attrs ? d0.attrs[k] : null) };
          this.change(d0.c, fake); return this.render();
        }
        case 'clSel': {
          const sel = u.clSel || [], i = sel.indexOf(v);
          if (i >= 0) { if (sel.length > 1) sel.splice(i, 1); } else sel.push(v);
          u.clSel = sel; return this.render();
        }
        case 'clSelAll': u.clSel = state.profiles.map((p) => p.id); return this.render();
        case 'clSelCurrent': u.clSel = [flFollowed()]; return this.render();
        case 'distUnit': s.distUnit = v; return r();
        // Personnalisation avancée (ClusterLayoutEditor) : rien d'écrit avant « Enregistrer ».
        // Ancienne entrée (démonstrations) : le module affiché sur l'onglet Navigation.
        case 'clLayOpen': return this.act('clModOpen', state.settings.clusterShown || (state.clLib[0] || {}).id);
        case 'clModOpen': case 'clModNew': {
          if (!u.clSel?.length && flFollowed()) u.clSel = [flFollowed()];
          const d = a === 'clModNew' ? { id: 'm' + uid(), name: S('cluster_new_module_name', state.clLib.length + 1), type: 'consumption', style: 'dynamic', unit: 'wh', layout: null } : clDef(v);
          if (!d) return;
          u.clLay = { ...rClone(d), nouveau: a === 'clModNew', L: rClone(d.layout || clDefaultLayout(d)), sel: 'g' };
          u.dialog = { type: 'clLayout' }; return this.render();
        }
        case 'clModType': {
          const c = u.clLay; if (c.type === v) return;
          clWithType(c, v);
          c.sel = 'g'; return this.render();
        }
        case 'clModUnit': u.clLay.unit = v; return this.render();
        case 'clgInfo': u.clLay.gInfo = v; return this.render();
        case 'clgKm': u.clLay.gKm = +v; return this.render();
        case 'clgPoints': u.clLay.gPoints = +v === 50 ? null : +v; return this.render();
        case 'clgLine': u.clLay.gLine = v === '1' || null; return this.render();
        case 'clgAvg': u.clLay.gAvg = u.clLay.gAvg === false ? null : false; return this.render();
        case 'clgMinMax': u.clLay.gMinMax = u.clLay.gMinMax === false ? null : false; return this.render();
        case 'clModDup': {
          const src = clDef(u.clLay.id); if (!src) return;
          const copy = { ...rClone(src), id: 'm' + uid(), name: S('cluster_module_copy', src.name).slice(0, 28) };
          state.clLib.splice(state.clLib.indexOf(src) + 1, 0, copy);
          u.clLay = { ...rClone(copy), nouveau: false, L: rClone(copy.layout || clDefaultLayout(copy)), sel: 'g' };
          commit(); return this.toast(copy.name);
        }
        case 'clModDel': u.dialog = { type: 'clModDel' }; return this.render();
        case 'clModDelNo': u.dialog = { type: 'clLayout' }; return this.render();
        case 'clModDelOk': {
          const id = u.clLay?.id;
          state.clLib = state.clLib.filter((d) => d.id !== id);
          Object.values(state.clCfg).forEach((c) => { c.navMods = (c.navMods || []).filter((x) => x !== id); c.mediaMods = (c.mediaMods || []).filter((x) => x !== id); });
          u.clLay = null; u.dialog = null; clSync(); return commit();
        }
        case 'clTabAdd': {
          const have = clList(this.clEditCfg(), v);
          if (!state.clLib.some((m) => !have.includes(m.id))) return this.toast(S('cluster_tab_pick_empty'), 3600);
          u.dialog = { type: 'clTabPick', tab: v }; return this.render();
        }
        case 'clTabPicked': { const tab = u.dialog?.tab; u.dialog = null; return this.clEditList(tab, (l) => l.concat(v)); }
        case 'clTabMove': {
          const i = +v, j = i + (+el.dataset.dir);
          return this.clEditList(el.dataset.x, (l) => { const m = l.slice(); [m[i], m[j]] = [m[j], m[i]]; return m; });
        }
        case 'clTabDel': return this.clEditList(el.dataset.x, (l) => l.filter((_, j) => j !== +v));
        case 'tyUnit': s.tyreUnit = v; return commit();
        case 'clockOffset': s.clockOffset = clamp((s.clockOffset || 0) + +v, -60, 60); return commit();
        case 'setpOffset': s.setpOffset = clamp((s.setpOffset || 0) + +v, -10, 10); return commit();
        case 'ccOn': { const c = ccCfg(); c.on = !c.on; return commit(); }
        case 'ccMode': ccCfg().auto = v === 'auto'; return commit();
        case 'mlPage': s.mg4linkPage = s.mg4linkPage === false; clMirror(); return commit();
        case 'volDisplay': s.volDisplay = v; return commit();
        case 'tyBg': case 'tyClose': return this.closeOverlay();
        case 'cgCtl': {
          const ch = car().charge; if (!ch) return;
          setChargeControl(ch.stopped || ch.done ? 'START' : 'STOP');
          return commit();
        }
        case 'cgLock': {
          const c = car(), interrupted = c.portLock === 1 && c.charge && !c.charge.done && !c.charge.stopped;
          setChargePortLock(c.portLock === 1 ? 'UNLOCK' : 'LOCK');
          if (interrupted) {
            this.toast(L('Prise déverrouillée : la voiture interrompt la charge, comme avec le launcher MG.', 'Port unlocked: the car stops charging, as with the MG launcher.'), 3600);
          }
          return commit();
        }
        case 'cgCurrent': setChargeCurrent(CHARGE_CURRENTS[+v - 1]); return commit();
        case 'clLaySel': if (u.clLay) u.clLay.sel = v === 'g' ? 'g' : +v; return this.render();
        // La jauge choisie est retenue : la fenêtre s'y rouvre (2026-11-12).
        case 'clLayMod': u.clLay.mod = v; s.clLayMod = v; return this.render();
        case 'clLayStyle': u.clLay.style = v; return this.render();
        case 'clLayPos': u.clLay.L.gauge = v; return this.render();
        case 'clLayThickness': u.clLay.L.thickness = v === 'normal' ? null : v; return this.render();
        case 'clLayColor': { const x = el.dataset.x; if (x === 'slot') u.clLay.L.slots[u.clLay.sel].color = v || null; else u.clLay.L[x] = v || null; return this.render(); }
        case 'clLayAverage': {
          const { L, style } = u.clLay;
          L.averageCursor = !(L.averageCursor ?? (style === 'discreet')); return this.render();
        }
        case 'clLayConsKw': u.clLay.L.consKw = !u.clLay.L.consKw || null; return this.render();
        case 'clLayPowerCons': u.clLay.L.powerCons = u.clLay.L.powerCons === false ? null : false; return this.render();
        case 'clLayHp': u.clLay.L.powerUnit = v === 'hp' ? 'hp' : null; return this.render();
        case 'clLayPick': u.dialog = { type: 'clLayoutPick', query: '' }; return this.render();
        case 'clLayPickClose': u.dialog = { type: 'clLayout' }; return this.render();
        case 'clLayInfo': {
          const { L, sel } = u.clLay, before = L.slots[sel];
          if (before?.info !== v) {
            L.slots[sel] = v ? { info: v, style: clPillOk(v) ? 'pill' : 'label', wide: before?.wide } : null;
            clTidySlots(L.slots);
          }
          u.dialog = { type: 'clLayout' }; return this.render();
        }
        case 'clLayBStyle': u.clLay.L.slots[u.clLay.sel].style = v; return this.render();
        case 'clLayBSize': u.clLay.L.slots[u.clLay.sel].size = v; return this.render();
        case 'clLayBUnit': u.clLay.L.slots[u.clLay.sel].unit = v; return this.render();
        case 'clLayBDist': u.clLay.L.slots[u.clLay.sel].distance = v === 'auto' ? null : v; return this.render();
        case 'clLayBNet': { const b = u.clLay.L.slots[u.clLay.sel]; b.net = tripNetVal(b.info, v === '1'); return this.render(); }
        case 'clLayBSec': u.clLay.L.slots[u.clLay.sel].seconds = v === '0' ? false : null; return this.render();
        case 'clLayBPeriod': u.clLay.L.slots[u.clLay.sel].period = v === 'ready' ? null : v; return this.render();
        case 'clLayBWide': {
          const b = u.clLay.L.slots[u.clLay.sel];
          b.wide = !b.wide; return this.render();
        }
        case 'clLayReset': u.clLay.L = clDefaultLayout(u.clLay); u.clLay.sel = 'g'; return this.render();
        case 'clPressHint': this.clCommon('clusterPressHint', !state.settings.clusterPressHint); return;
        case 'clPressKind': { const c = u.clLay, f = el.dataset.x === 'l' ? 'pressLong' : 'pressShort'; c[f] = v === 'none' ? null : { kind: v }; return this.render(); }
        case 'clPressTarget': {
          const c = u.clLay, f = el.dataset.x === 'l' ? 'pressLong' : 'pressShort', d = { ...c, layout: c.L }, p = clPressOf(d, f === 'pressLong'), cur = clPressTargets(d, p);
          c[f] = { kind: 'reset', targets: clPressEligible(d).filter((t) => (t === v ? !cur.includes(t) : cur.includes(t))) }; return this.render();
        }
        case 'clLaySave': {
          const c = u.clLay; u.dialog = null; u.clLay = null;
          const def = { id: c.id, name: (c.name || '').trim() || clTypeName(c.type), type: c.type, style: c.style || 'dynamic', unit: c.unit || 'wh', layout: rClone(c.L),
            pressShort: c.pressShort || null, pressLong: c.pressLong || null, gInfo: c.gInfo, gKm: c.gKm, gPoints: c.gPoints, gLine: c.gLine, gAvg: c.gAvg, gMinMax: c.gMinMax };
          const i = state.clLib.findIndex((d) => d.id === c.id);
          if (i >= 0) state.clLib[i] = def; else state.clLib.push(def);
          clMirror(); return commit();
        }
        case 'fullscreen':
          s.fullscreen = !s.fullscreen; r();
          if (s.fullscreen) this.toast(L('Simulation : sur la voiture, la barre d\'état et la barre de navigation disparaissent.', 'Simulation: in the car, the status and navigation bars disappear.'), 3200);
          return;
        case 'hvacZone': s.hvacZone = !s.hvacZone; return r();
        case 'hideHvacStartup': s.hideHvacStartup = !s.hideHvacStartup; return r();
        case 'replaceHvac': s.replaceHvac = !s.replaceHvac; return r();
        case 'projKick': s.projKick = !s.projKick; return r();
        // Applications en plein écran : avertissement à CHAQUE activation ; Annuler laisse l'option coupée.
        case 'immersive': if (s.immersive) { s.immersive = false; return r(); } u.dialog = { type: 'immWarn' }; return this.render();
        case 'immOk': s.immersive = true; u.dialog = null; return r();
        case 'immChoose': u.dialog = { type: 'immApps', draft: { ...s.immersiveApps }, query: '' }; return this.render();
        case 'immMode': {
          const d = u.dialog, i = v.lastIndexOf('|'), app = v.slice(0, i), m = v.slice(i + 1);
          if (m === 'NORMAL') delete d.draft[app]; else d.draft[app] = m;
          return this.render();
        }
        case 'immSave': s.immersiveApps = u.dialog.draft; u.dialog = null; return r();
        case 'androidSet': return this.toast(L('Simulation : sur la voiture, l\'écran des paramètres Android s\'ouvre (le launcher de la voiture n\'y donne pas accès).',
          'Simulation: in the car, the Android settings screen opens (the car\'s launcher offers no way there).'), 3600);
        case 'rescue': s.rescue = !s.rescue; return r();
        case 'scopeLoop': s.scopeLoop = !s.scopeLoop; return r();
        case 'noop': return;
        // Boutons flottants
        case 'flProf': u.flEdit = v; if (!['#style', '#options'].includes(u.flEditing)) u.flEditing = null; u.flCopy = null; return this.render();
        case 'flOn': { const st2 = flSet(u.flEdit); st2.on = !st2.on; return r(); }
        case 'flSel': u.flEditing = v; u.flIcon = 0; u.flCopy = null; return this.render();
        case 'flTab': u.flTab = n; return this.render();
        case 'flAdd': u.dialog = { type: 'flNew', for: 'button' }; return this.render();
        // ⊕ : la place d'un raccourci se vérifie avant d'ouvrir la liste ; une information, plus large, est revue après.
        case 'flAddItem': {
          const b = flFind(u.flEditing), bar = flIsBar(b) ? b : flToBar({ ...b }, flNew(''));
          if (flIsBar(b) ? b.items.length >= flBarMax(b) : !flBarFits(bar)) return this.toast(S('floating_bar_no_room'));
          u.dialog = { type: 'flNew', for: 'item' }; return this.render();
        }
        case 'flNewGo': u.dialog = { type: v, for: u.dialog.for, q: '' }; return this.render();
        case 'flNewBack': u.dialog = { type: 'flNew', for: u.dialog.for }; return this.render();
        case 'flPickAct': { const t2 = this.flTarget(); u.dialog = { type: 'pickFloat', for: v, q: '', cur: !flTapRuns(t2) ? null : t2.action === 'CUSTOM' ? 'CUSTOM:' + t2.customId : t2.action }; return this.render(); }
        case 'flInfoPick': u.dialog = { type: 'flInfo', for: 'info', q: '', cur: this.flTarget().info }; return this.render();
        case 'pickFloatOk': case 'flInfoOk': {
          const list = flSet(u.flEdit).list, b = flFind(u.flEditing), to = u.dialog.for, info = a === 'flInfoOk'; u.dialog = null;
          if (to === 'button') {
            const x = info ? flNewInfo(v, 'label') : flNew(v);
            Object.assign(x, flSpot(list.filter((o) => !flIsBar(o)).length)); list.push(x); u.flEditing = x.id; u.flTab = 0; return r();
          }
          if (to === 'item') {
            const x = info ? flNewInfo(v) : flNewIcon(v);
            const next = flIsBar(b) ? { ...b, items: [...b.items, x] } : flToBar({ ...b }, x);
            if (!flBarFits(next)) { r(); return this.toast(S('floating_bar_no_room')); }
            if (flIsBar(b)) b.items.push(x); else flToBar(b, x);
            u.flIcon = b.items.length - 1; return r();
          }
          const t2 = this.flTarget(), old = { ...t2 };
          if (info) {
            // Un symbole choisi pour l'information d'avant est gardé ; une icône d'application, non.
            Object.assign(t2, { content: 'info', info: v, unit: null, net: null, period: null, seconds: null, icon: old.content === 'info' && (old.icon || '').startsWith('sym:') ? old.icon : null });
            if (old.info !== v && flIsBar(b)) t2.title = null;
          } else {
            const x = flNew(v);
            if (to === 'icon') { t2.title = null; if (t2.action !== x.action) t2.icon = null; }
            // L'icône qu'un titre ne montre pas ne resterait que dans une barre.
            else if (!t2.content) t2.icon = null;
            Object.assign(t2, { action: x.action, customId: x.customId, tap: null });
          }
          if (flIsBar(b) && !flBarFits(b)) { Object.assign(t2, old); r(); return this.toast(S('floating_bar_no_room')); }
          return r();
        }
        case 'flTapNone': { const b = this.flTarget(); if (b) b.tap = 'none'; u.dialog = null; return r(); }
        case 'flDup': {
          const list = flSet(u.flEdit).list, i = list.findIndex((x) => x.id === u.flEditing); if (i < 0) return true;
          const c = JSON.parse(JSON.stringify(list[i])); c.id = uid(); c.places = null; c.bar = false;
          if (c.items) c.items.forEach((x) => { x.id = uid(); });
          // À la première place libre, sous l'original puis à côté.
          const step = c.items ? [0.3, 0.18] : [0.13, 0.13], libre = (x, y) => !list.some((o) => Math.abs(o.x - x) < step[0] / 2 && Math.abs(o.y - y) < step[1] / 2);
          for (let k = 1; k < 48; k++) { const x = clamp(((list[i].x - step[0] * Math.floor(k / 6)) % 0.86 + 0.86) % 0.86 + 0.07, 0.07, 0.93), y = 0.14 + (list[i].y - 0.14 + step[1] * (k % 6)) % 0.78; const px = k < 6 ? list[i].x : x; if (libre(px, y)) { c.x = px; c.y = y; break; } }
          list.splice(i + 1, 0, c); u.flEditing = c.id; return r();
        }
        case 'flDel': { const st2 = flSet(u.flEdit); st2.list = st2.list.filter((x) => x.id !== u.flEditing); u.flEditing = null; return r(); }
        case 'flBold': { const b = flFind(u.flEditing); if (b) b.bold = v === '1'; return r(); }
        case 'flSeconds': { const b = this.flTarget(); if (b) b.seconds = b.seconds === false ? null : false; return r(); }
        // Barre flottante : ses icônes et son sens ; refusée si elle ne tient plus à l'écran.
        case 'flIcSel': u.flIcon = n; return this.render();
        case 'flIcMove': { const l = flFind(u.flEditing).items, i = clamp(u.flIcon || 0, 0, l.length - 1), k = i + n; if (k >= 0 && k < l.length) { [l[i], l[k]] = [l[k], l[i]]; u.flIcon = k; } return r(); }
        case 'flIcDel': { const b = flFind(u.flEditing), l = b.items; l.splice(clamp(u.flIcon || 0, 0, l.length - 1), 1); u.flIcon = Math.min(u.flIcon || 0, l.length - 1); if (l.length === 1) flToButton(b); return r(); }
        case 'flVert': { const b = flFind(u.flEditing); if (!flBarFits({ ...b, vertical: v === '1' })) return this.toast(S('floating_bar_no_room')); b.vertical = v === '1' || null; return r(); }
        // « Afficher dans » : la liste des applications, enregistrée à la fin.
        case 'flShow': { const b = flFind(u.flEditing); u.dialog = { type: 'flShow', id: b.id, q: '', on: flShowApps().filter((x) => flShown(b, x)), only: !!(b.showIn && b.showIn.only) }; return this.render(); }
        case 'flShowTick': { const l = u.dialog.on, i = l.indexOf(v); if (i >= 0) l.splice(i, 1); else l.push(v); return this.render(); }
        case 'flShowAll': u.dialog.on = v === '1' ? flShowApps() : []; u.dialog.only = v !== '1'; return this.render();
        case 'flShowSave': { const b = flFind(u.dialog.id); if (b) b.showIn = flShowRule(u.dialog.on, u.dialog.only); u.dialog = null; return r(); }
        // Style : commun, ou le sien, qui part du style commun du moment.
        case 'flOwn': {
          const b = flFind(u.flEditing), c = state.floating.style; if (!b) return true;
          if (v === '1' && !b.own) Object.assign(b, { own: true, color: c.color || COLOR_PALETTE[0], opacity: c.opacity, fill: c.fill, noBorder: c.noBorder, dim: c.dim });
          else if (v === '0') { b.own = false; FL_LOOK.forEach((k) => { b[k] = null; }); }
          return r();
        }
        case 'flContent': {
          const b = flFind(u.flEditing);
          if (!b || (b.content || 'title') === v) return true;
          // L'information se choisit tout de suite ; sans choix, le bouton reste ce qu'il est.
          if (v === 'info') return this.act('flInfoPick');
          // Créé pour une information, sans raccourci : il en garde le nom et l'icône, et ne fait toujours rien au toucher.
          const own = !b.action && b.info ? { from: b.info, icon: b.icon || 'info:' + b.info } : { icon: b.action ? null : b.icon };
          Object.assign(b, { content: v === 'icon' ? v : null, info: null, infoStyle: null, iconTitle: v === 'icon' ? b.iconTitle : null }, own);
          return r();
        }
        case 'flIconTitle': { const b = flFind(u.flEditing); if (b) b.iconTitle = !b.iconTitle; return r(); }
        case 'flIconDef': { const b = flFind(u.flEditing); if (b) b.icon = null; return r(); }
        case 'flIconPick': {
          const b = this.flTarget(); if (!b) return true;
          const cur = b.icon || flIconRef(b);
          const cat = !flIsInfo(b) && (b.content === 'icon' || flIsBar(flFind(u.flEditing))) && flApps(b).length ? 'app' : (FL_SYM_CATS.find((c) => cur && c[2].includes(cur.slice(4))) || FL_SYM_CATS[0])[0];
          u.dialog = { type: 'flIcon', cat, q: '' }; return this.render();
        }
        case 'flIconCat': if (u.dialog) { u.dialog.cat = v; u.dialog.q = ''; } return this.render();
        case 'flIconSet': {
          if (u.dialog?.cl) { const s0 = u.clLay.L.slots[u.clLay.sel]; if (s0) s0.icon = v === u.dialog.def ? null : v; u.dialog = { type: 'clLayout' }; return this.render(); }
          const b = this.flTarget(); if (b) b.icon = v; u.dialog = null; return r();
        }
        case 'clIconBack': u.dialog = { type: 'clLayout' }; return this.render();
        case 'clLayIconDef': { const s0 = u.clLay.L.slots[u.clLay.sel]; if (s0) s0.icon = null; return this.render(); }
        case 'clLayIconPick': {
          const { L, sel } = u.clLay, s0 = L.slots[sel]; if (!s0) return true;
          // Le symbole du catalogue qui dessine le pictogramme de l'information, s'il y est.
          const dp = clIcoOf(s0.info)[1], defName = Object.keys(FL_SYM).find((n) => FL_SYM[n].join(' ') === dp), def = defName ? 'sym:' + defName : null;
          const cur = s0.icon || def, recents = [...new Set(L.slots.filter((x, i) => i !== sel && x && x.icon).map((x) => x.icon))];
          const cat = (FL_SYM_CATS.find((c) => cur && c[2].includes(cur.slice(4))) || FL_SYM_CATS[0])[0];
          u.dialog = { type: 'flIcon', cl: true, cur, def, recents, cat, q: '' }; return this.render();
        }
        case 'flFill': { const o = this.flStyled(); if (o) o.fill = v === 'dark' ? null : v; return r(); }
        // Largeur (#222) : Automatique = celle du texte ; Fixe = 60 à 240 dp par pas de 10, 110 au départ.
        case 'flWidth': { const b = flFind(u.flEditing); if (b) b.width = v === 'fixed' ? (b.width || 110) : null; return r(); }
        case 'flBorder': { const o = this.flStyled(); if (o) o.noBorder = !o.noBorder || null; return r(); }
        case 'flDim': { const o = this.flStyled(); if (o) o.dim = !o.dim || null; return r(); }
        case 'flReverse': state.floating.hideReverse = !state.floating.hideReverse; return r();
        case 'flReset': [false, true].forEach((q) => flSet(u.flEdit).list.filter((b) => flIsBar(b) === q).forEach((b, i) => Object.assign(b, q ? { x: 0.5, y: 0.3 + 0.18 * (i % 4) } : flSpot(i), { bar: false, places: null }))); r(); return this.toast(S('floating_reset_done'));
        case 'flCopy': u.flCopy = u.flCopy ? null : []; return this.render();
        case 'flCopyTo': { const i = u.flCopy.indexOf(v); if (i >= 0) u.flCopy.splice(i, 1); else u.flCopy.push(v); return this.render(); }
        case 'flCopyGo': {
          const src = flSet(u.flEdit).list;
          if (!src.length) return this.toast(S('floating_copy_empty'));
          if (!u.flCopy || !u.flCopy.length) return this.toast(S('floating_copy_choose'));
          // Identifiants neufs : chaque profil garde des bulles à lui.
          u.flCopy.forEach((id) => { flSet(id).list = src.map((b) => Object.assign(JSON.parse(JSON.stringify(b)), { id: uid() })); });
          const names = u.flCopy.map((id) => (state.profiles.find((p) => p.id === id) || {}).name).join(', ');
          u.flCopy = null; r(); return this.toast(S('floating_copy_done', names));
        }
        // Raccourcis perso
        case 'csNew': {
          if (sc.custom.length >= 20) return this.toast(S('custom_full'));
          const then = u.dialog && u.dialog.then;
          u.dialog = { type: 'custom', cs: { id: null, name: '', kind: 'APP' }, then }; return this.render();
        }
        case 'csEdit': { const cs = sc.custom.find((x) => x.id === v); if (cs) u.dialog = { type: 'custom', cs: Object.assign({}, cs) }; return this.render(); }
        case 'csDel': sc.custom = sc.custom.filter((x) => x.id !== v); return r();
        case 'csTest': runCustom({ customId: v }); return;
        case 'csKind': u.dialog.cs.kind = v; u.dialog.problem = null; return this.render();
        case 'csMethod': u.dialog.cs.method = v; return this.render();
        case 'csAsk': u.dialog.cs.ask = v; return this.render();
        // Fenêtre de la valeur demandée : heure (pas de 5 min), nombre ou texte, puis Envoyer.
        case 'csAskStep': { const d = u.dialog; let [h, m] = d.v.split(':').map(Number); if (el.dataset.x === 'h') h = (h + n + 24) % 24; else m = (m + n * 5 + 60) % 60; d.v = String(h).padStart(2, '0') + ':' + String(m).padStart(2, '0'); return this.render(); }
        case 'csAskSend': {
          const d = u.dialog, cs = sc.custom.find((x) => x.id === d.id); u.dialog = null;
          if (!cs) return this.render();
          cs.last = d.v; this.render();
          hud((cs.method || 'POST') + ' ' + csFill(cs.url, d.v) + (cs.method === 'GET' ? '' : ' · ' + csFill(cs.body, d.v)) + (cs.token ? ' · Authorization: Bearer ••••' : ''));
          return this.toast(S('custom_webhook_result', cs.name, 200));
        }
        case 'csDlgTest': case 'csSave': {
          const d = u.dialog, pb = customProblem(d.cs);
          if (pb) { d.problem = pb; return this.render(); }
          if (a === 'csDlgTest') { d.problem = null; this.render(); return d.cs.kind === 'WEBHOOK' ? this.toast(S('custom_webhook_result', d.cs.name, 200)) : hud(S('shortcuts_custom_prefix') + ' ' + d.cs.name + ' → ' + customTarget(d.cs)); }
          const cs = d.cs;
          if (!cs.id) { cs.id = uid(); sc.custom.push(cs); } else { const i = sc.custom.findIndex((x) => x.id === cs.id); sc.custom[i] = cs; }
          u.dialog = null;
          if (d.then) return this.finishPick('pickCustom', cs.id, d.then);
          return r();
        }
        // Sons
        case 'sndOn': state.sound.on = !state.sound.on; state.sound.open = state.sound.on; return r();
        case 'foldSnd': state.sound.open = !state.sound.open; return r();
        case 'sndAdd': state.sound.slots.push({ file: null, dur: 0, vol: Math.round(c.volMax / 2), events: [] }); return r();
        case 'sndDel': { const sl = state.sound.slots; if (sl.length > 1) sl.splice(n, 1); else Object.assign(sl[0], { file: null, dur: 0, events: [] }); return r(); }
        case 'sndImport': u.dialog = { type: 'sndImport', index: n }; return this.render();
        case 'sndImportOk': { const f = USB_SOUNDS.find(([x]) => x === v), sl = state.sound.slots[u.dialog.index]; if (f && sl) { sl.file = f[0]; sl.dur = f[1]; } u.dialog = null; return r(); }
        case 'sndPlay': { const sl = state.sound.slots[n]; return hud('▶ ' + sl.file + ' · ' + S('sound_row_volume', sl.vol)); }
        case 'sndEv': {
          const [i, ev] = v.split(':'), sl = state.sound.slots[+i];
          if (state.sound.slots.some((x, j) => j !== +i && x.events.includes(ev))) return;
          const k2 = sl.events.indexOf(ev); if (k2 >= 0) sl.events.splice(k2, 1); else sl.events.push(ev);
          return r();
        }
        case 'sndChannel': state.sound.channel = v === 'media' ? 'media' : 'nav'; return r();
        case 'sndProf': {
          const sd = state.sound;
          if (!v) { sd.profiles = null; return r(); }
          const list = sd.profiles || [], i = list.indexOf(v);
          if (i >= 0) list.splice(i, 1); else list.push(v);
          sd.profiles = list.length ? list : null; return r();
        }
        case 'doorMode': state.door.mode = v; return r();
        case 'clPrevTab': u.clPrevTab = v; return this.render();
        case 'clAdv': u.clAdv = !u.clAdv; return this.render();
        case 'chargePopup':
          // Couper l'option referme le pop-up ouvert.
          s.chargePopup = !s.chargePopup;
          if (!s.chargePopup) instances.forEach((i) => { const o = i.ui.overlay; if (o && o.type === 'charge') i.ui.overlay = null; });
          return r();
        case 'clusterMod':
          u.clPrevTab = el?.getAttribute('data-x') === 'media' ? 'media' : 'nav';
          return this.clEditSet(u.clPrevTab === 'media' ? 'clusterMedia' : 'clusterNav', v);
        case 'updOverlay': s.updOverlay = !s.updOverlay; return r();
        case 'textSize': s.textSize = v; return r();
        case 'rcToggle': {
          const d = u.regenDraft || regenOrder().slice();
          const i = d.indexOf(v);
          if (i >= 0) d.splice(i, 1); else d.push(v);
          u.regenDraft = d; return this.render();
        }
        case 'rcClear': u.regenDraft = []; return this.render();
        case 'rcSave':
          if (!u.regenDraft || u.regenDraft.length < 2) return this.toast(S('shortcuts_cfg_regen_min'));
          sc.regenCycle = u.regenDraft.slice(); r(); return this.toast(S('shortcuts_cfg_regen_saved'));
        case 'pcToggle': {
          const d = u.profileDraft || profileOrder().slice();
          const i = d.indexOf(v);
          if (i >= 0) d.splice(i, 1); else d.push(v);
          u.profileDraft = d; return this.render();
        }
        case 'pcClear': u.profileDraft = []; return this.render();
        case 'acToggle': {
          const d = u.audioDraft || audioOrder().slice();
          const i = d.indexOf(v);
          if (i >= 0) d.splice(i, 1); else d.push(v);
          u.audioDraft = d; return this.render();
        }
        case 'acClear': u.audioDraft = []; return this.render();
        case 'acSave':
          if (!u.audioDraft || u.audioDraft.length < 2) return this.toast(S('shortcuts_cfg_audio_min'));
          sc.audioCycle = u.audioDraft.slice(); r(); return this.toast(S('shortcuts_cfg_regen_saved'));
        case 'pcSave':
          if (!u.profileDraft || u.profileDraft.length < 2) return this.toast(S('shortcuts_cfg_profile_min'));
          sc.profileCycle = u.profileDraft.slice(); r(); return this.toast(S('shortcuts_cfg_regen_saved'));
        case 'edSave': {
          const d = u.dialog, it = sc.adv[d.index];
          const clash = sc.adv.some((x, i) => i !== d.index && x.key === it.key && x.press === it.press && (x.scope || '') === (d.scope || ''));
          if (clash) return this.toast(S('adv_sc_edit_conflict'));
          if (d.action === 'CUSTOM' && d.action !== it.action) { u.dialog = { type: 'pickCustom', then: { kind: 'advEdit', index: d.index, action: d.action, scope: d.scope } }; return this.render(); }
          if ((d.action === 'OPEN_CUSTOM_APP' || d.action === 'APPLY_PROFILE') && d.action !== it.action) {
            u.dialog = { type: d.action === 'OPEN_CUSTOM_APP' ? 'pickApp' : 'pickProfile', cur: d.action === 'OPEN_CUSTOM_APP' ? it.app : it.profileId,
                         then: { kind: 'advEdit', index: d.index, action: d.action, scope: d.scope } };
            return this.render();
          }
          it.action = d.action; it.scope = d.scope || null; u.dialog = null; r(); return this.toast(S('adv_sc_updated'));
        }
        case 'foldW': u.winOpen = !u.winOpen; return this.render();
        case 'winPulseTry': { const m = runAction(v); return this.toast(typeof m === 'string' ? m : S(ACTION_KEY[v])); }
        case 'winAll': allWindows(+v); hud(winAllNote(+v)); return;
        case 'winAutoOn': state.winAuto.on = !state.winAuto.on; u.winOpen = state.winAuto.on; return r();
        case 'winCalAdv': state.winCalAdv = !state.winCalAdv; return r();
        case 'waSpeedOn': case 'waTimeOn': {
          const wa = state.winAuto, f = a === 'waSpeedOn' ? 'speedOn' : 'timeOn';
          const other = f === 'speedOn' ? 'timeOn' : 'speedOn';
          if (wa[f] && !wa[other]) return this.toast(S('win_auto_need_one'));
          wa[f] = !wa[f]; return r();
        }
        case 'waBoth': state.winAuto.both = v === '1'; return r();
        case 'waBeep': state.winAuto.beep = !state.winAuto.beep; return r();
        case 'calStart': u.dialog = { type: 'cal', w: v, step: 1 }; return this.render();
        case 'calClose': moveWindow(u.dialog.w, -1); return;
        case 'calNext': u.dialog.step = 2; u.dialog.msg = null; return this.render();
        case 'calCancel': moveWindow(u.dialog.w, 0); u.dialog = null; return this.render();
        case 'calRedo': u.dialog = { type: 'cal', w: u.dialog.w, step: 1 }; return this.render();
        case 'calSave': state.winCal[u.dialog.w] = { down: u.dialog.down, up: u.dialog.up }; u.dialog = null; r(); return this.toast(S('win_cal_saved'));
        case 'stEnable': state.stats.enabled = !state.stats.enabled; return r();
        case 'stPeriod': state.stats.period = +v; u.statsOpen = null; u.stTripsShown = u.stChargesShown = ST_PAGE_SIZE; return r();
        case 'stMore': case 'stAll': {
          const key = v === 'trips' ? 'stTripsShown' : 'stChargesShown';
          u[key] = a === 'stAll' ? Infinity : (u[key] ?? ST_PAGE_SIZE) + ST_PAGE_SIZE;
          return this.render();
        }
        case 'stRetention': state.stats.retention = +v; return r();
        case 'stOpen': u.statsOpen = u.statsOpen === v ? null : v; return this.render();
        case 'stClear': u.dialog = { type: 'stClear' }; return this.render();
        case 'stClearOk': state.stats.trips = []; state.stats.charges = []; u.dialog = null; return r();
        case 'stFix': {
          const ch = state.stats.charges[n], def = ch.type === 'DC' ? state.stats.priceDc : state.stats.priceAc, val = ch.fixedPrice != null ? ch.fixedPrice : def;
          // Le plus grand des deux : un tarif par défaut à zéro (charge gratuite) ne doit pas réduire les pas à ceux d'un prix nul.
          u.dialog = { type: 'stFix', index: n, val, steps: priceSteps(Math.max(val, def)), stepI: 1 };
          return this.render();
        }
        case 'stFixStep': if (u.dialog) u.dialog.val = priceMove(u.dialog.val, u.dialog.steps[u.dialog.stepI], n); return this.render();
        case 'stFixPas': if (u.dialog) u.dialog.stepI = n; return this.render();
        case 'stFixDef': state.stats.charges[u.dialog.index].fixedPrice = null; u.dialog = null; return r();
        case 'stFixOk': state.stats.charges[u.dialog.index].fixedPrice = u.dialog.val; u.dialog = null; return r();
        case 'stComplete': {
          const ch = state.stats.charges[n], hm = (ms) => { const t = new Date(ms); return [t.getHours(), t.getMinutes()]; };
          // Des horaires déjà saisis sont repris ; sinon ils restent « non renseignés », et le relevé
          // de l'application ne sert que de point de départ au premier appui.
          u.dialog = { type: 'stComplete', index: n, typeSel: ch.type || '', start: ch.timesKnown ? hm(ch.start) : null, end: ch.timesKnown ? hm(ch.end) : null, prop: { start: hm(ch.start), end: hm(ch.end) } };
          return this.render();
        }
        case 'stType': u.dialog.typeSel = v; return this.render();
        case 'stStep': { const d = u.dialog; if (!d) return; const [which, part, dir] = v.split(':'); d[which] = d[which] ? timeStep(d[which], part, +dir) : d.prop[which]; return this.render(); }
        case 'stClearT': u.dialog[v] = null; return this.render();
        case 'stCompleteOk': {
          const d = u.dialog, c2 = state.stats.charges[d.index];
          const at = (hm, base) => { const t = new Date(base); t.setHours(hm[0], hm[1], 0, 0); return t.getTime(); };
          c2.type = d.typeSel || null;
          // Les deux horaires renseignés : la fin est calée sur son relevé, le début sur la fin (une
          // charge de nuit enjambe minuit), et la puissance moyenne redevient calculable.
          if (d.start && d.end) {
            c2.end = at(d.end, c2.end);
            let s2 = at(d.start, c2.end);
            if (s2 >= c2.end) s2 -= 86400000;
            c2.start = s2; c2.timesKnown = true;
            c2.powerComputed = c2.kwh / ((c2.end - c2.start) / 3600000);
          }
          u.dialog = null; return r();
        }
        case 'upLater': return this.closeOverlay();
        case 'upInstall': this.closeOverlay(); u.screen = 'settings'; u.dialog = { type: 'update', step: 'info' }; return this.render();
        case 'upSkip': this.closeOverlay(); return;
        case 'upDisable': s.updOverlay = false; this.closeOverlay(); r(); return this.toast(S('update_overlay_disabled_toast'), 3200);
        default: return;
      }
    }

    change(id, t) {
      if (this.extChange(id, t)) return;
      const c = car(), u = this.ui, sc = state.sc;
      const num = (min, max, def) => { const x = parseInt(t.value, 10); return isNaN(x) ? def : clamp(x, min, max); };
      if (id.startsWith('sndVol')) { const sl = state.sound.slots[+id.slice(6)]; if (sl) sl.vol = +t.value; return commit(); }
      const d = u.dialog, fb = flFind(u.flEditing), ft = fb && this.flTarget();
      switch (id) {
        case 'climTemp': acAfterTemp(c.clim.ac); c.clim.temp = +t.value; return commit();
        case 'climFan': setClimAuto(false); c.clim.fan = +t.value; return commit();
        case 'flColorCode': { const o = this.flStyled(); if (o) o.color = parseColor(t.value) ?? o.color; return commit(); }
        case 'flInfoStyle': case 'flTripUnit': case 'flTripNet': case 'flTripPeriod': {
          if (!ft) return;
          const [k, val] = { flInfoStyle: ['infoStyle', t.value], flTripUnit: ['unit', t.value], flTripNet: ['net', tripNetVal(ft.info, t.value === '1')], flTripPeriod: ['period', t.value === 'ready' ? null : t.value] }[id], old = ft[k];
          ft[k] = val;
          if (flIsBar(fb) && !flBarFits(fb)) { ft[k] = old; this.toast(S('floating_bar_no_room')); }
          return commit();
        }
        // Barre : ramenée à la plus grande valeur qui tient à l'écran.
        case 'flBarSize': case 'flBarGap': {
          if (!fb) return;
          const k = id === 'flBarSize' ? 'sizeDp' : 'gapDp', min = id === 'flBarSize' ? 44 : 12; let x = +t.value;
          while (x > min && !flBarFits({ ...fb, [k]: x })) x--;
          fb[k] = x; if (x !== +t.value) this.toast(S('floating_bar_no_room')); return commit();
        }
        case 'ccColor': { const col = parseColor(t.value); if (col) ccCfg().colors[+t.dataset.x] = col; return commit(); }
        case 'ccLow': case 'ccHigh': {
          const c = ccCfg(), x = +t.value;
          Object.assign(c, id === 'ccLow' ? ccClamp(Math.min(x, c.high - 5), c.high) : ccClamp(c.low, Math.max(x, c.low + 5)));
          return commit();
        }
        case 'clLayColor': {
          const color = parseColor(t.value);
          if (u.clLay && color) { if (t.dataset.x === 'slot') u.clLay.L.slots[u.clLay.sel].color = color; else u.clLay.L[t.dataset.x] = color; }
          return this.render();
        }
        case 'flTitle': if (fb) { const v = t.value.trim().slice(0, 24); fb.title = !v || v === flActionName(fb) ? null : v; } return commit();
        case 'flOpacity': { const o = this.flStyled(); if (o) o.opacity = clamp(Math.round(+t.value / 5) * 5, 0, 100); return commit(); }
        case 'flWidthV': if (fb) fb.width = clamp(Math.round(+t.value / 10) * 10, 60, 240); return commit();
        // Taille de la bulle : aimantée à ±3 % autour de Petit, Moyen et Grand.
        case 'flSize': if (fb) { let v = +t.value; [0, 50, 100].forEach((m) => { if (Math.abs(v - m) <= 3) v = m; }); fb.size = v; } return commit();
        case 'flText': if (fb) fb.text = +t.value; return commit();
        case 'csName': case 'csApp': case 'csFn': case 'csAction': case 'csTarget': case 'csExtras': case 'csLink': case 'csUrl': case 'csBody': case 'csToken': case 'csQuestion':
          if (d && d.cs) { d.cs[{ csName: 'name', csApp: 'app', csFn: 'fn', csAction: 'action', csTarget: 'target', csExtras: 'extras', csLink: 'link', csUrl: 'url', csBody: 'body', csToken: 'token', csQuestion: 'question' }[id]] = t.value; d.problem = null; }
          return this.render();
        case 'csAskVal': if (d && d.type === 'csAsk') d.v = t.value; return;
        case 'pkBri': c.brightness = +t.value; if (u.overlay) u.overlay.left = popupDelay(); return commit();
        case 'doorLevel': state.door.level = +t.value; return commit();
        case 'eName': if (u.edit) u.edit.name = t.value; return;
        case 'eBt': if (u.edit) u.edit.bt = t.value || null; return this.render();
        case 'gateMax': state.settings.gateMax = num(0, 250, 0); return commit();
        case 'scSlot': {
          const slot = t.getAttribute('data-slot'), val = t.value;
          if (val === 'OPEN_CUSTOM_APP' || val === 'APPLY_PROFILE') {
            if (val === 'APPLY_PROFILE' && !state.profiles.length) { u.dialog = { type: 'noProfiles' }; return this.render(); }
            const ex = sc.extra[slot] || {};
            u.dialog = { type: val === 'OPEN_CUSTOM_APP' ? 'pickApp' : 'pickProfile', cur: val === 'OPEN_CUSTOM_APP' ? ex.app : ex.profileId, then: { kind: 'slot', slot, action: val } };
            return this.render();
          }
          if (val === 'CUSTOM') {
            const then = { kind: 'slot', slot, action: val };
            u.dialog = sc.custom.length ? { type: 'pickCustom', then } : { type: 'custom', cs: { id: null, name: '', kind: 'APP' }, then };
            return this.render();
          }
          sc.map[slot] = val; delete sc.extra[slot]; delete sc.toggles[val]; return commit();
        }
        case 'advAction': u.adv.action = t.value; this.render(); return;   // révèle la page de réglage de la fonction
        case 'advScope': u.adv.scope = t.value; return;
        case 'hvTemp': if (u.edit) u.edit.hvac.temp = +t.value; return this.render();
        case 'hvFan': if (u.edit) u.edit.hvac.fan = +t.value; return this.render();
        case 'waSpeed': state.winAuto.speed = +t.value; return commit();
        case 'waTime': state.winAuto.time = +t.value; return commit();
        case 'waDelay': state.winAuto.delay = +t.value; return commit();
        case 'popupDelay': state.settings.popupDelay = clamp(+t.value, 1, 60); return commit();
        case 'volShow': state.settings.volShow = clamp(+t.value, 1, 10); return commit();
        case 'clusterRefresh': return this.clCommon('clusterRefresh', clamp(Math.round(+t.value), 1, 10) * 100);
        case 'clusterAnim': return this.clCommon('clusterAnim', clamp(Math.round(+t.value), 2, 20) * 100);
        case 'waBeepVol': state.winAuto.beepVol = +t.value; return commit();
        case 'winCourse': state.winCourse = Math.round(+t.value * 1000); return commit();
        case 'winPulse': state.winPulse = Math.round(+t.value * 10) * 100; return commit();
        case 'stCurrency': state.stats.currency = (t.value || '').slice(0, 3) || '€'; return commit();
        case 'stPriceAc': case 'stPriceDc': {
          const x = parseFloat(t.value);
          if (!isNaN(x)) state.stats[id === 'stPriceAc' ? 'priceAc' : 'priceDc'] = clamp(x, 0, 100000);
          return commit();
        }
        case 'stBattery': setBattery(+t.value); return commit();
        case 'stMinTrip': { const x = parseFloat(String(t.value).replace(',', '.')); if (!isNaN(x)) state.stats.minTrip = clamp(x * (clMiles() ? MI_KM : 1), 0.1, 50); return commit(); }
        case 'batThr': state.auto.b.thr = +t.value; return commit();
        case 'batProfile': state.auto.b.profileId = t.value; return commit();
        case 'batExec': state.auto.b.autoExec = t.checked; return commit();
        case 'briLights': state.auto.bri.lights = t.checked; return commit();
        case 'briForecast': state.auto.bri.forecast = t.checked; return commit();
        case 'briFollow': state.auto.bri.follow = t.checked; return commit();
        case 'briDay': state.auto.bri.day = +t.value; return commit();
        case 'briNight': state.auto.bri.night = +t.value; return commit();
        case 'bhMin': state.auto.bh.minutes = +t.value; return commit();
        case 'autoThr': state.auto.p.thr = num(0, 60, 25); return commit();
        case 'autoProfile': state.auto.p.profileId = t.value; return commit();
        case 'autoExec': state.auto.p.autoExec = t.checked; return commit();
        case 'rtThrHot': case 'rtThrCold': case 'rtTgtHot': case 'rtTgtCold': case 'rtFanHot': case 'rtFanCold': {
          const hot = id.endsWith('Hot'), rule = state.auto.c[hot ? 'hot' : 'cold'], other = state.auto.c[hot ? 'cold' : 'hot'];
          // Le seuil froid reste sous le seuil chaud : un curseur poussé trop loin revient à la limite.
          if (id.startsWith('rtThr')) rule.thr = clamp(hot ? Math.max(+t.value, other.thr + 1) : Math.min(+t.value, other.thr - 1), -20, 60);
          else if (id.startsWith('rtTgt')) rule.target = +t.value;
          else rule.fan = +t.value;
          return commit();
        }
        case 'doorL': state.door.L = t.checked; return commit();
        case 'doorR': state.door.R = t.checked; return commit();
        default: return;
      }
    }

    finishPick(a, v, thenArg) {
      const u = this.ui, sc = state.sc, then = thenArg || (u.dialog && u.dialog.then);
      u.dialog = null;
      const extra = a === 'pickApp' ? { app: v } : a === 'pickCustom' ? { customId: v } : { profileId: v };
      if (!then) return this.render();
      if (then.kind === 'wheel') return this.setWheel(then.code, then.press, then.scope, then.action, extra);
      if (then.kind === 'slot') { sc.map[then.slot] = then.action; sc.extra[then.slot] = extra; return commit(); }
      if (then.kind === 'advNew') return this.saveAdv(Object.assign({ key: then.key, press: then.press, action: then.action, scope: then.scope || null }, extra));
      if (then.kind === 'advEdit') {
        const it = sc.adv[then.index]; it.action = then.action; delete it.app; delete it.profileId; delete it.customId; Object.assign(it, extra);
        if (then.scope !== undefined) it.scope = then.scope || null;
        commit(); return this.toast(S('adv_sc_updated'));
      }
    }
    advCreate() {
      const a = this.ui.adv;
      if (a.key == null) return this.toast(S('adv_sc_need_key'));
      if (!a.action || a.action === 'NONE') return this.toast(S('adv_sc_need_action'));
      const scope = a.scope || null;
      if (a.action === 'OPEN_CUSTOM_APP' || a.action === 'APPLY_PROFILE') {
        this.ui.dialog = { type: a.action === 'OPEN_CUSTOM_APP' ? 'pickApp' : 'pickProfile', then: { kind: 'advNew', key: a.key, press: a.press, action: a.action, scope } };
        return this.render();
      }
      if (a.action === 'CUSTOM') {
        const then = { kind: 'advNew', key: a.key, press: a.press, action: a.action, scope };
        this.ui.dialog = state.sc.custom.length ? { type: 'pickCustom', then } : { type: 'custom', cs: { id: null, name: '', kind: 'APP' }, then };
        return this.render();
      }
      this.saveAdv({ key: a.key, press: a.press, action: a.action, scope });
    }
    saveAdv(item) {
      // Un couple (touche, type d'appui) est unique par profil.
      const old = state.sc.adv.find((x) => x.key === item.key && x.press === item.press && (x.scope || null) === (item.scope || null));
      if (old) { this.ui.dialog = { type: 'replace', item, old }; return this.render(); }
      state.sc.adv.push(item); commit(); this.toast(S('adv_sc_saved'));
    }
    captureKey(code) {
      // « Ajouter un bouton » (Boutons physiques) : la touche reçue rejoint les cartes.
      if (this.ui.wkCapture) {
        this.ui.wkCapture = false;
        const c = code === 18 ? 286 : code, sc = state.sc;
        if (!this.wheelKeys().includes(c)) sc.keys = (sc.keys || []).concat([c]);
        commit(); this.toast(S('wheel_capture_added', this.wheelName(c)));
      }
      this.ui.adv.rec = false; this.ui.adv.key = code; clearTimeout(this._recT);
      emit('recording', { on: false }); this.render();
    }
    startEditById(id) { const p = state.profiles.find((x) => x.id === id) || state.profiles[0]; this.startEdit(p); }

    /** Démonstrations déclenchées depuis le texte de la page. */
    /** Démonstrations 2.7.0 appelées depuis le texte du site. */
    extDemo(name) {
      const u = this.ui, sc = state.sc;
      const give = (action, slot, extra) => { if (!this.assigned(action)) { sc.map[slot] = action; if (extra) sc.extra[slot] = extra; else delete sc.extra[slot]; } };
      const stats = (tab) => { state.stats.enabled = true; u.screen = 'stats'; u.tabs.st = tab; };
      switch (name) {
        case 'newLook': u.screen = 'dashboard'; u.tabs.dash = 0; commit(); this.highlight('topbar'); return true;
        case 'navSide': u.screen = 'settings'; u.tabs.set = 1; commit(); this.highlight('s-navside'); return true;
        case 'wheel': u.screen = 'shortcuts'; u.tabs.sc = 'classic'; commit(); this.highlight('adv-service'); return true;
        case 'wheelScopes':
          sc.advService = sc.advOn = true;
          this.go('shortcuts', 'classic');
          return true;
        case 'quick':
          give('QUICK_SETTINGS', 'btn2_long');
          u.screen = 'shortcuts'; u.tabs.sc = 'quick'; commit();
          clearTimeout(this._quickDemoT);
          this._quickDemoT = setTimeout(() => {
            if (u.screen === 'shortcuts' && u.tabs.sc === 'quick' && !u.dialog) this.openQuick();
          }, 350);
          return true;
        // 2.7.2 : thème de MG4Control, raccourci perso dans les Réglages rapides (#326), LOW / HIGH (#325).
        case 'themeToggle': give('THEME_TOGGLE', 'btn1_single'); u.screen = 'shortcuts'; u.tabs.sc = 'classic'; commit(); this.highlight('sc-btn1'); return true;
        case 'quickCustom': {
          if (!state.sc.custom.length) state.sc.custom.push({ id: 'cs-garage', name: L('Porte de garage', 'Garage door'), kind: 'WEBHOOK', url: 'https://maison.example/api/garage', method: 'POST' });
          const t = 'CUSTOM:' + state.sc.custom[0].id, tiles = qtTiles();
          if (!tiles.includes(t)) state.quick.tiles = (tiles.length >= QT_MAX ? tiles.slice(0, QT_MAX - 1) : tiles).concat([t]);
          give('QUICK_SETTINGS', 'btn2_long');
          u.screen = 'shortcuts'; u.tabs.sc = 'quick'; u.qsCat = 'shortcuts_cat_custom'; commit();
          clearTimeout(this._quickDemoT);
          this._quickDemoT = setTimeout(() => { if (u.screen === 'shortcuts' && u.tabs.sc === 'quick' && !u.dialog) this.openQuick(); }, 350);
          return true;
        }
        case 'lowHigh':
          if (caps().clim && !this.assigned('HVAC_POPUP')) { state.sc.map.btn2_single = 'HVAC_POPUP'; delete state.sc.extra.btn2_single; }
          car().clim.temp = car().clim.tMax; car().clim.power = true; commit();
          this.openHvacPopup(); return true;
        case 'driveCycle': give('DRIVE_MODE_CYCLE', 'btn2_single'); u.screen = 'shortcuts'; u.tabs.sc = 'drivemode'; commit(); this.highlight('sc-drivemode'); return true;
        case 'runRule':
          give('RUN_RULE', 'btn1_long', { ruleId: (state.rules.list[0] || {}).id });
          u.screen = 'shortcuts'; u.tabs.sc = 'classic'; commit(); this.highlight('sc-btn1'); return true;
        case 'rules': u.screen = 'automation'; u.tabs.auto = 'rules'; commit(); this.highlight('rules-head'); return true;
        case 'ruleTpl': u.screen = 'automation'; u.tabs.auto = 'rules'; u.dialog = { type: 'rTpl' }; commit(); return true;
        case 'ruleImport': u.screen = 'automation'; u.tabs.auto = 'rules'; commit(); return this.extAct('rImport', null, null);
        case 'ruleEdit': {
          const r = state.rules.list.find((x) => x.id === 'r3') || state.rules.list[0];
          u.screen = 'automation'; u.tabs.auto = 'rules'; commit();
          if (r) this.extAct('rEdit', r.id);
          return true;
        }
        case 'bubbleColor': case 'commonStyle': this.demo('floating'); u.flEditing = '#style'; commit(); this.highlight(name === 'bubbleColor' ? 'fl-color' : 'fl-edit'); return true;
        // Bulle d'information (#236) et apparence (#230) : une bulle d'exemple, ouverte en édition.
        case 'infoBubble': case 'bubbleLook': case 'altitude': case 'iconBubble': case 'avgSpeed': {
          this.demo('floating');
          const set = flSet(flFollowed() || ''), b = set.list.find((x) => !flIsBar(x)); if (!b) return true;
          u.flTab = name === 'bubbleLook' ? 2 : 0;
          if (name === 'infoBubble') { b.content = 'info'; b.info = 'SOC'; b.infoStyle = 'icon'; b.tap = 'none'; }
          else if (name === 'avgSpeed') Object.assign(b, { content: 'info', info: 'TRIP_SPEED', infoStyle: 'label', tap: 'none', period: 'charge', title: null });
          else if (name === 'altitude') { b.content = 'info'; b.info = 'ALTITUDE'; b.infoStyle = 'icon'; b.tap = 'none'; }
          else if (name === 'iconBubble') {
            // Bulle-icône (2026-11-17) : YouTube, lancée par un raccourci perso, avec son icône.
            let cs = state.sc.custom.find((c) => c.kind === 'APP' && c.app === 'YouTube');
            if (!cs) { cs = { id: 'cs_yt', name: 'YouTube', kind: 'APP', app: 'YouTube' }; state.sc.custom.push(cs); }
            Object.assign(b, { action: 'CUSTOM', customId: cs.id, content: 'icon', icon: null, iconTitle: false, title: '' });
          }
          else Object.assign(b, { own: true, color: '#F97316', fill: 'tint', opacity: 55, dim: true });
          u.flEditing = b.id; commit(); this.highlight('fl-edit'); return true;
        }
        case 'keepAc': u.screen = 'settings'; u.tabs.set = 2; commit(); this.highlight('s-keepac'); return true;
        case 'projKick': u.screen = 'settings'; u.tabs.set = 2; commit(); this.highlight('s-projkick'); return true;
        case 'immersive': u.screen = 'settings'; u.tabs.set = 2; commit(); this.highlight('s-immersive'); return true;
        case 'bri0': car().brightness = briMin(); commit(); this.openPicker(); return true;
        case 'statsProfile': {
          stats(1); const p = state.profiles[1] || state.profiles[0]; u.stProf = p ? p.id : null; commit(); this.highlight('st-profile'); return true;
        }
        case 'tripGraph': {
          stats(1); u.stProf = null;
          const i = state.stats.trips.findIndex((t) => t.segs && new Set(t.segs.map((g) => g.pid)).size > 1);
          u.statsOpen = 't' + Math.max(0, i); commit(); this.highlight('st-curve'); return true;
        }
        case 'statsExport': stats(0); commit(); this.extAct('stExport'); return true;
        default: return undefined;
      }
    }
    demo(name) {
      const u = this.ui;
      if (this.extDemo(name) !== undefined) return;
      const auto = (tab) => { u.screen = 'automation'; u.tabs.auto = tab; return commit(); };
      switch (name) {
        case 'picker': return this.openPicker();
        case 'hvacPopup':
          if (caps().clim && !this.assigned('HVAC_POPUP')) { state.sc.map.btn2_single = 'HVAC_POPUP'; delete state.sc.extra.btn2_single; }
          return this.openHvacPopup();
        case 'confirm': { const p = state.profiles.find((x) => x.id === state.auto.p.profileId) || state.profiles[0]; if (p) this.showConfirm(p, () => {}); return; }
        case 'fwUnknown': state.fwDismissed = false; if (state.fw !== 'UNKNOWN') { u.dialog = { type: 'fwUnknown' }; return this.render(); } return commit();
        case 'lang': case 'restore': case 'about': case 'advWarn': case 'apiConfirm':
          u.dialog = { type: name }; return this.render();
        case 'update': u.dialog = { type: 'update', step: 'info' }; return this.render();
        case 'diag': state.diagUnlocked = true; u.dialog = { type: 'diag' }; return commit();
        case 'powerOff': u.screen = 'settings'; u.tabs.set = 2; return this.askPowerOff(true);
        case 'powerBanner': return this.askPowerOff();
        case 'pickApp': u.screen = 'shortcuts'; u.dialog = { type: 'pickApp', cur: 'Waze' }; return this.render();
        case 'statsComplete': case 'statsTariff': {
          // La session que l'application n'a pas vue : c'est elle qui se complète.
          const i = Math.max(0, state.stats.charges.findIndex((x) => x.reconstructed));
          state.stats.enabled = true; u.screen = 'stats'; u.tabs.st = 2; u.statsOpen = 'c' + i; commit();
          return this.act(name === 'statsComplete' ? 'stComplete' : 'stFix', String(i));
        }
        case 'newProfile': this.startEdit(null); u.screen = 'profileEdit'; return this.render();
        case 'updOverlay': return this.showUpdateOverlay();
        case 'btConflict': {
          state.bt.connected = state.bt.devices.map((d) => d.mac);
          const ps = state.profiles.filter((p) => p.bt && state.bt.connected.includes(p.bt));
          if (ps.length > 1) this.openPicker(ps.map((p) => p.id), () => applyProfile(ps[0], { via: 'Bluetooth' }));
          else this.toast(L('Associez au moins deux profils à deux téléphones pour voir le conflit.', 'Tie at least two profiles to two phones to see the conflict.'), 3200);
          return commit();
        }
        case 'editHvac': { const p = state.profiles.find((x) => x.hvac && x.hvac.enabled) || state.profiles[0]; this.startEdit(p); u.tabs.edit = 2; u.screen = 'profileEdit'; return this.render(); }
        case 'editCustom': {
          const p = state.profiles[0]; this.startEdit(p); u.edit.driveMode = 'CUSTOM';
          u.edit.customPower = u.edit.customPower == null ? 2 : u.edit.customPower; u.tabs.edit = 0; u.screen = 'profileEdit'; return this.render();
        }
        case 'customMode': if (W.drive('CUSTOM')) { u.screen = 'dashboard'; u.tabs.dash = 0; commit(); } return;
        case 'windows': u.winOpen = true; return auto(3);
        case 'doorVolume': state.door.open = true; return auto(3);
        case 'autoBattery': state.auto.b.open = true; return auto(0);
        case 'autoBri': state.auto.bri.open = true; return auto(2);
        case 'autoBatHeat': state.auto.bh.open = true; return auto(1);
        case 'acOnce': state.auto.c.open = true; return auto(1);
        case 'statsBattery': state.stats.enabled = true; u.screen = 'stats'; u.tabs.st = 0; return commit();
        case 'cluster':
          // La carte est absente sur les firmwares sans module.
          u.screen = 'settings'; u.tabs.set = 1;
          if (caps().cluster) clSet('cluster', true);
          else this.toast(clusterUnavailable(), 3600);
          return commit();
        case 'statsCharges': state.stats.enabled = true; u.screen = 'stats'; u.tabs.st = 2; return commit();
        case 'statsEnergy': {
          // Le détail de la charge rapide mesurée : sa ligne « Énergie ».
          const i = Math.max(0, state.stats.charges.findIndex((x) => x.source === 'MEASURED'));
          state.stats.enabled = true; u.screen = 'stats'; u.tabs.st = 2; u.statsOpen = 'c' + i; return commit();
        }
        case 'clusterDiscreet':
          u.screen = 'settings'; u.tabs.set = 1;
          if (caps().cluster) { clSet('cluster', true); const d = clDef(state.settings.clusterShown) || clDef('mc'); if (d) d.style = 'discreet'; clMirror(); }
          else this.toast(clusterUnavailable(), 3600);
          return commit();
        case 'chargeCluster':
          // Le module de charge se voit dans l'aperçu sous les cartes : une borne rapide est branchée.
          if (caps().cluster) clSet('cluster', true);
          u.screen = 'settings'; u.tabs.set = 1;
          if (!car().charge) startCharge('DC');
          return commit();
        case 'chargePopup': case 'chargeAc': case 'chargePrice': {
          // Une charge en cours (rapide, ou AC pour « Brancher en AC »), et son pop-up ouvert.
          state.settings.chargePopup = true;
          const type = name === 'chargeAc' ? 'AC' : 'DC', ch = car().charge;
          if (!ch || (name === 'chargeAc' && ch.type !== 'AC')) startCharge(type);
          else this.openChargePopup();
          if (name === 'chargePrice') this.act('cgPrice');
          return;
        }
        case 'regenCycle':
          // Révèle la page « Cycle regen » : la fonction doit être attribuée quelque part.
          if (!this.assigned('REGEN_CYCLE')) { state.sc.map.btn2_single = 'REGEN_CYCLE'; delete state.sc.extra.btn2_single; }
          u.screen = 'shortcuts'; u.tabs.sc = 'regen'; return commit();
        case 'audioCycle':
          // Révèle la page « Cycle sources » et met le raccourci sur la ★ droite du véhicule virtuel.
          if (!this.assigned('AUDIO_SOURCE_CYCLE')) { state.sc.map.btn2_single = 'AUDIO_SOURCE_CYCLE'; delete state.sc.extra.btn2_single; }
          u.audioDraft = null;
          u.screen = 'shortcuts'; u.tabs.sc = 'sources'; return commit();
        case 'profileCycle':
          // Révèle la page « Cycle profils » et met le raccourci sur la ★ droite du véhicule virtuel.
          if (!this.assigned('PROFILE_CYCLE')) { state.sc.map.btn2_single = 'PROFILE_CYCLE'; delete state.sc.extra.btn2_single; }
          u.profileDraft = null;
          u.screen = 'shortcuts'; u.tabs.sc = 'profiles'; return commit();
        // L'assistant vit dans l'option avancée « Calibrage par vitre » : on l'allume d'abord.
        case 'calibrate': state.winCalAdv = true; u.winOpen = true; u.dialog = { type: 'cal', w: 'FR', step: 1 }; return auto(3);
        case 'statsOn': state.stats.enabled = true; u.screen = 'stats'; u.tabs.st = 0; return commit();
        case 'garageOn': state.settings.garage = true; u.screen = 'settings'; u.tabs.set = 2; return commit();
        // ── Nouveautés de la 2.6.10 ──
        case 'preclim': case 'dogMode': case 'surveillance': case 'preclimRun': case 'preclimCfg': {
          if (!caps().clim) return this.toast(L('Garde-voiture : climatisation non exposée par ce firmware. Changez de firmware au-dessus de la maquette.', 'Car keeper: climate not exposed by this firmware. Switch firmware above the mockup.'), 3600);
          if (!this.assigned('PRE_CLIMATE')) { state.sc.map.btn2_single = 'PRE_CLIMATE'; delete state.sc.extra.btn2_single; }
          if (name === 'preclimCfg') { u.screen = 'shortcuts'; u.tabs.sc = 'preclim'; return commit(); }
          pcQuiet();
          const c = car(); c.speed = 0; c.inPark = true; c.locked = false; if (!c.on) { c.on = true; c.ready = true; }
          state.preclim.dog = name === 'dogMode'; state.preclim.surv = name === 'surveillance'; state.preclim.camping = false;
          this.closeOverlay();
          if (name === 'preclimRun') { state.preclim.mode = 'now'; pcStart({ ...state.preclim, lock: 8, soc: state.preclim.cfg.warm.soc, screen: state.preclim.cfg.warm.screen, record: false, adv: false, dur: 15, temp: state.preclim.temp ?? c.clim.temp, fan: state.preclim.fan ?? c.clim.fan }); return; }
          state.preclim.mode = 'now'; u.overlay = { type: 'preclim' }; return commit();
        }
        case 'floating': case 'floatingBars': case 'barInfo': case 'showIn': {
          const id = flFollowed(), icons = (l) => l.map(flNewIcon);
          pcQuiet(); state.car.projection = null; visitApp('MG4Control');
          if (id) {
            const set = flSet(id); set.on = true;
            if (!set.list.length) set.list.push(
              { ...flNew('HVAC_AC_TOGGLE'), size: 20, x: 0.74, y: 0.9 }, { ...flNew('HVAC_TEMP_UP'), size: 20, bold: true, x: 0.9, y: 0.9 },
              { ...flNew('HVAC_POPUP'), title: L('Clim', 'Climate'), size: 0, bar: true, x: 0.92, y: 0.06 });
            let b = set.list.find(flIsBar);
            if (!b) set.list.push(b = { id: uid(), items: icons(['PROJECTION', 'OPEN_APP', 'HVAC_AC_TOGGLE', 'HVAC_POPUP']), x: 0.42, y: 0.9 });
            // Des informations à côté des raccourcis ; la première est ouverte en réglage.
            if (name === 'barInfo' && !b.items.some(flIsInfo)) b.items.splice(3, 9, flNewInfo('OUTSIDE_TEMP'), flNewInfo('VOLUME'), flNewInfo('SOC'));
            u.flEdit = id; u.flTab = 0; u.flIcon = 0;
            u.flEditing = name === 'floating' ? set.list.find((x) => !flIsBar(x)).id : b.id;
            if (name === 'barInfo') u.flIcon = b.items.findIndex(flIsInfo);
            if (name === 'showIn') { b.showIn = { only: true, apps: ['Android Auto'] }; u.dialog = null; }
          }
          u.screen = 'shortcuts'; u.tabs.sc = 'floating'; commit();
          if (name === 'showIn') { this.act('flShow'); return this.highlight('fl-show'); }
          return name === 'floatingBars' || name === 'barInfo' ? this.highlight('fl-bar') : undefined;
        }
        case 'customSc': u.screen = 'shortcuts'; u.tabs.sc = 'custom'; return this.render();
        case 'projection': case 'hvacZone': {
          if (!state.bt.connected.length) state.bt.connected.push(state.bt.devices[0].mac);
          if (!this.assigned('PROJECTION')) { state.sc.map.btn2_single = 'PROJECTION'; delete state.sc.extra.btn2_single; }
          state.settings.hvacZone = true;
          car().projection = null; projectionToggle(); return;
        }
        case 'sounds': state.sound.open = true; return auto(4);
        case 'acAir': state.auto.c.open = true; return auto(1);
        case 'hvacEco': u.screen = 'dashboard'; u.tabs.dash = 2; return this.render();
        case 'autoVolPopup':
          if (caps().clim && !this.assigned('HVAC_POPUP')) { state.sc.map.btn2_single = 'HVAC_POPUP'; delete state.sc.extra.btn2_single; }
          this.openHvacPopup();
          this.toast(L('Appui court sur AUTO : AUTO allumé ou coupé. Tenu 1 s : le débit avance d\'un cran (les crans sous AUTO le montrent).',
            'Tap AUTO: AUTO on or off. Hold it 1 s: the airflow steps up one notch (the notches under AUTO show it).'), 4200);
          return;
        case 'autoScope': case 'rescue': u.screen = 'settings'; u.tabs.set = 2; return this.render();
        case 'doorPause': state.door.open = true; state.door.mode = 'pause'; return auto(3);
        case 'distance': u.screen = 'settings'; u.tabs.set = 1; state.settings.distUnit = 'mi'; return commit();
        case 'clusterProfile': case 'clusterMiles': case 'clusterPower': case 'clusterLayout':
          u.screen = 'settings'; u.tabs.set = 1; u.clSel = null;
          if (!caps().cluster) { this.toast(clusterUnavailable(), 3600); return commit(); }
          clSet('cluster', true);
          if (name === 'clusterMiles') state.settings.distUnit = 'mi';
          if (name === 'clusterPower') {
            const id = flFollowed(); if (id) clCfg(id).navMods = ['mp', 'mc'];
            state.settings.navMods = ['mp', 'mc']; state.clRot[(id || '') + 'nav'] = 0; state.clTab = 'nav'; this.clCommon('clusterPowerMax', 'auto'); clMirror();
          }
          commit();
          if (name === 'clusterLayout') return this.act('clLayOpen');
          return;
        // ── Nouveautés de la 2.7.1 (suite, 2026-11-26) ──
        // ── Nouveautés de la 2.7.1 (suite, 2026-11-29) ──
        case 'keeperScene': {
          // Un mode lancé, sur l'écran « Plein » : l'animation reste visible.
          this.demo('preclimRun'); if (!state.pc) return true;
          const pc = state.pc; pc.req.screen = 'normal'; pc.phase = 'live'; pc.left = 0; pc.min = 2; pc.wake = Date.now(); car().locked = true; commit();
          return this.highlight('preclim-screen');
        }
        case 'heatCheck': {
          // Voiture A9 non équipée au départ : on la montre équipée, comme une SWI69 Luxury.
          if (caps().known && !caps().heat) {
            car().heatEq[caps().a9 ? 'a9' : 'old'] = caps().a9 ? 'onoff' : 'full';
            this.toast(L('Voiture équipée simulée. À changer dans le véhicule virtuel : « Sièges et volant chauffants ».', 'Equipped car simulated. Change it in the virtual vehicle: “Heated seats and wheel”.'), 3600);
          }
          u.screen = 'dashboard'; u.tabs.dash = 2; commit();
          return this.highlight('heat');
        }
        case 'keeperImages': {
          this.demo('preclimCfg'); if (u.screen !== 'shortcuts' || u.tabs.sc !== 'preclim') return true;
          if (!state.preclim.img.dog) state.preclim.img.dog = { f: 'cat', zoom: 100, x: 50, y: 50, dim: 15 };
          commit();
          return this.highlight('sc-preclim-img');
        }
        case 'camChoice': {
          this.demo('preclimCfg'); if (u.screen !== 'shortcuts' || u.tabs.sc !== 'preclim') return true;
          state.preclim.cam = 'ok'; state.preclim.cam2 = true; state.preclim.usb = null; commit();
          return this.highlight('sc-cam-choice');
        }
        case 'profileApi':
          u.screen = 'settings'; u.tabs.set = 2; state.profileApi = null; u.dialog = { type: 'papi' }; commit();
          return this.highlight('s-profileapi');
        case 'winPulse': u.winOpen = true; auto(3); return this.highlight('win-pulse');
        case 'ruleShare': auto('rules'); return this.highlight('rule-share');
        case 'actionPicker': {
          u.screen = 'shortcuts'; u.tabs.sc = 'classic'; this.render();
          const b = this.app.querySelector('[data-a="actPick"]'); if (b) this.act('actPick', null, b);
          return this.highlight('act-pick');
        }
        case 'clusterIcon': {
          this.demo('clusterLayout'); const c = u.clLay; if (!c) return true;
          let i = c.L.slots.findIndex((b) => b && b.style !== 'pill'); if (i < 0) i = 2;
          c.sel = i; const b = c.L.slots[i]; if (b) { b.style = 'icon'; b.icon = b.icon || 'sym:wb_sunny'; }
          this.render(); return this.highlight('cl-icon');
        }
        // ── Nouveautés de la 2.7.1 ──
        case 'tyres': case 'tyreAlert': {
          if (name === 'tyreAlert') car().tyres.RL = [196, 17, 3];
          if (!this.assigned('TYRE_POPUP')) { state.sc.map.btn2_single = 'TYRE_POPUP'; delete state.sc.extra.btn2_single; }
          this.closeOverlay(); u.overlay = { type: 'tyre' }; return commit();
        }
        case 'clusterLibrary': case 'clusterNext': case 'clusterTyres': case 'clusterGraph': {
          u.screen = 'settings'; u.tabs.set = 1; u.clSel = null;
          if (!caps().cluster) { this.toast(clusterUnavailable(), 3600); return commit(); }
          clSet('cluster', true);
          if (name === 'clusterNext') { state.joyCluster = true; if (state.clTab === 'media' && clList(state.settings, 'media').length < 2) state.clTab = 'nav'; if (clList(state.settings, state.clTab).length < 2) state.settings.navMods = ['mc', 'mp']; }
          clMirror(); commit();
          if (name === 'clusterTyres') return this.act('clModOpen', clDef('mt') ? 'mt' : state.clLib[0]?.id);
          if (name === 'clusterGraph') return this.act('clModOpen', clDef('mg') ? 'mg' : state.clLib[0]?.id);
          if (name === 'clusterNext') this.toast(L('Joystick droit sur l’écran conducteur (véhicule virtuel) : Bas = module suivant, Haut = précédent, dans l’aperçu sous les cartes.', 'Right joystick on the driver display (virtual vehicle): Down = next module, Up = previous, in the preview below the cards.'), 4200);
          return this.highlight(name === 'clusterNext' ? 's-cluster-tabs' : 's-cluster-library');
        }
        // Cases de l'écran conducteur : période, couleur de la valeur, odomètre (2026-11-22).
        case 'tripPeriod': case 'slotColor': case 'odometer': {
          this.demo('clusterLayout');
          const c = u.clLay; if (!c) return true;
          let i = c.L.slots.findIndex((b) => b && (name === 'odometer' ? b.info === 'ODOMETER' : name === 'tripPeriod' ? tripPeriodOk(b.info) && b.style !== 'pill' : b.style !== 'pill'));
          if (name === 'odometer' && i < 0) { i = c.L.slots.findIndex((b) => !b); if (i < 0) i = 1; c.L.slots[i] = { info: 'ODOMETER', style: 'label' }; clTidySlots(c.L.slots); }
          if (i < 0) i = 2;
          c.sel = i;
          const b = c.L.slots[i];
          if (b && name === 'tripPeriod' && tripPeriodOk(b.info)) b.period = 'boot';
          if (b && name === 'slotColor') b.color = '#22C55E';
          return this.render();
        }
        // 2.7.2 (suite) : coût du trajet, heure décalée, pastille de volume, son en cours, étoile, module sans jauge.
        case 'tripCost': {
          pcQuiet(); this.demo('clusterLayout'); const c = u.clLay; if (!c) return true;
          let i = clSlots(c.L).findIndex((b) => b && b.info === 'TRIP_COST');
          if (i < 0) { i = 3; c.L.slots[i] = { info: 'TRIP_COST', style: 'label' }; clTidySlots(c.L.slots); }
          c.sel = i; this.render(); return this.highlight('cl-layout');
        }
        case 'liveInfos': {
          pcQuiet(); this.demo('clusterLayout'); const c = u.clLay; if (!c) return true;
          let i = clSlots(c.L).findIndex((b) => b && b.info === 'LIVE_CONSUMPTION');
          if (i < 0) { i = 3; c.L.slots[2] = { info: 'POWER', style: 'label' }; c.L.slots[i] = { info: 'LIVE_CONSUMPTION', style: 'label' }; clTidySlots(c.L.slots); }
          c.sel = i; this.render(); return this.highlight('cl-layout');
        }
        case 'clusterInfos': {
          pcQuiet(); this.demo('clusterLibrary'); if (!caps().cluster) return true;
          if (!clDef('mi')) { const d = { id: 'mi', name: S('cluster_type_infos'), type: 'infos', style: 'dynamic', unit: 'wh', layout: null }; d.layout = clDefaultLayout(d); state.clLib.push(d); }
          return this.act('clModOpen', 'mi');
        }
        case 'clockOffset': u.screen = 'settings'; u.tabs.set = 1; if (!state.settings.clockOffset) state.settings.clockOffset = 5; return commit();
        case 'setpointOffset': u.screen = 'settings'; u.tabs.set = 2; if (!state.settings.setpOffset) state.settings.setpOffset = 5; commit(); this.highlight('s-setpoffset'); return true;
        case 'volumePill': u.screen = 'settings'; u.tabs.set = 1; state.settings.volDisplay = 'mg4'; commit(); runAction('VOLUME_UP'); return true;
        case 'volumeSound':
          u.screen = 'settings'; u.tabs.set = 1; state.settings.volDisplay = 'mg4'; car().navPrompt = true; commit(); runAction('VOLUME_DOWN');
          this.toast(L('Annonce GPS en cours : Volume − baisse la voix, pas la musique. Arrêtez l’annonce dans le véhicule virtuel pour retrouver le média.', 'GPS prompt playing: Volume − lowers the voice, not the music. Stop the prompt in the virtual vehicle to get the media back.'), 5200); return true;
        case 'pickerStar': this.openPicker(); return this.highlight('pk-star');
        case 'backup': u.screen = 'settings'; u.tabs.set = 3; commit(); this.highlight('s-backup'); return true;
        // 2.7.2 : Garde-voiture « Avancés », événements caméra, alerte dissuasive, bilan de fin.
        // (Une démonstration arrête d'abord un programme en cours, sans bilan : son écran couvrirait tout.)
        case 'keeperAdvanced': {
          this.demo('preclim'); if (u.overlay?.type !== 'preclim') return true;
          state.preclim.cfg.warm.adv = true; commit(); this.highlight('preclim-adv-chip'); return true;
        }
        // La clim pendant la surveillance : la fenêtre, « Avancés » coché et la clim allumée.
        case 'survClimate': {
          this.demo('surveillance'); if (u.overlay?.type !== 'preclim') return true;
          if (state.preclim.cam === 'none' && !state.preclim.nocam) state.preclim.cam = 'ok';
          state.preclim.cfg.watch.adv = true; state.preclim.cfg.watch.on = true; commit(); this.highlight('preclim-surv-clim'); return true;
        }
        case 'keeperEvents': case 'deterrent': {
          this.demo('surveillance'); if (u.overlay?.type !== 'preclim') return true;
          if (state.preclim.cam === 'none' && !state.preclim.nocam) state.preclim.cam = 'ok';
          state.preclim.cfg.watch.deter = true; this.pcLaunch(); if (!state.pc) return true;
          state.pc.left = 0; state.pc.phase = 'live'; car().locked = true; state.pc.wake = Date.now();
          pcEvent('vehicle'); if (name === 'deterrent') pcEvent('person');
          this.toast(L('Véhicule virtuel › Caméra 360 (Rivela) : Choc, Personne, Véhicule.', 'Virtual vehicle › 360 camera (Rivela): Impact, Person, Vehicle.'), 4200);
          return true;
        }
        case 'keeperSummary': {
          pcQuiet();
          const t = pcMinute();
          u.overlay = null; u.dialog = { type: 'pcSum', kind: 'back', m: 'watch', wh: 128, min: 92, soc0: 84.3, soc1: 83.9, from: pcClock(Math.floor(t - 92)), to: pcClock(Math.floor(t)),
            events: [{ type: 'movement', side: 'front', at: Math.floor(t - 70) }, { type: 'vehicle', side: 'rear', dist: 5, at: Math.floor(t - 43) }, { type: 'person', side: 'left', dist: 2, at: Math.floor(t - 16) }, { type: 'impact', level: 'high', at: Math.floor(t - 12) }] };
          this.render(); return true;
        }
        // Écran conducteur : clic central du joystick, page d'origine.
        case 'clusterPress': {
          pcQuiet();
          this.demo('clusterLibrary'); if (!caps().cluster) return true;
          const d = clDef('mc') || state.clLib[0]; if (!d) return true;
          if (!d.pressLong) d.pressLong = { kind: 'reset' };
          state.joyCluster = true; this.act('clModOpen', d.id); this.highlight('cl-press'); return true;
        }
        case 'clusterNative': {
          pcQuiet();
          this.demo('clusterLibrary'); if (!caps().cluster) return true;
          this.act('clTabAdd', 'nav'); this.highlight('cl-native'); return true;
        }
        // MG4Link (#327) : installé dans une version qui sait s'effacer ; la page de l'onglet s'ajoute d'office.
        case 'mg4link': {
          pcQuiet();
          car().mg4Link = 'compatible'; state.settings.mg4linkPage = true;
          this.demo('clusterLibrary'); if (!caps().cluster) return true;
          ['navMods', 'mediaMods'].forEach((f) => { const cfg = this.clEditCfg(); if (cfg[f]) cfg[f] = cfg[f].filter((id) => id !== CL_NATIVE); });
          clMirror(); commit(); return this.highlight('cl-mg4link-chip');
        }
        // Couleurs de la consommation en direct : l'option ouverte dans les réglages communs, en Automatique.
        case 'consoColors': {
          pcQuiet();
          this.demo('clusterLibrary'); if (!caps().cluster) return true;
          const c = ccCfg(); c.on = true; c.auto = true; u.clAdv = true;
          commit(); return this.highlight('s-conso-colors');
        }
        // Mes automatisations : puissance batterie, question à trois branches.
        case 'batteryPower': {
          pcQuiet();
          u.rEdit = { rule: rNew({ id: 'blank', trg: [], cond: [], act: [] }), isNew: true }; u.screen = 'ruleEdit';
          u.dialog = { type: 'rPick', kind: 'trg', path: 'trg', q: S('rule_sig_battery_power'), cat: null }; this.render(); return true;
        }
        // Android Auto avec un téléphone précis (#320) : les quatre choix de la condition.
        case 'projPhone': {
          pcQuiet();
          u.rEdit = { rule: rNew({ id: 'blank', trg: [], cond: [], act: [] }), isNew: true }; u.screen = 'ruleEdit';
          u.dialog = { type: 'rPick', kind: 'cond', path: 'cond', q: '', cat: null }; this.extAct('rPickOk', 'sig:PROJECTION'); return true;
        }
        case 'confirmBlock': {
          pcQuiet();
          const rule = rNew({ id: 'blank', trg: [{ k: 'manual' }], cond: [], act: [{ k: 'confirm', msg: L('Préchauffer la voiture ?', 'Preheat the car?'), s: 15, then: [{ k: 'notify', msg: L('Préchauffage lancé', 'Preheating started') }], else: [{ k: 'stop' }], none: [{ k: 'notify', msg: L('Pas de réponse', 'No answer') }] }] });
          rule.name = L('Préchauffage', 'Preheating'); u.rEdit = { rule, isNew: true }; u.screen = 'ruleEdit'; this.render(); this.highlight('rule-confirm'); return true;
        }
        case 'webhookAsk': {
          pcQuiet();
          u.screen = 'shortcuts'; u.tabs.sc = 'custom';
          u.dialog = { type: 'custom', cs: { id: null, name: L('Chauffage demain', 'Heating tomorrow'), kind: 'WEBHOOK', url: 'https://maison.example/api/departure', method: 'POST',
            body: '{"date":"{tomorrow}","time":"{value}"}', token: 'secret', ask: 'time', question: L('Heure de chauffage demain', 'Heating time tomorrow') } };
          this.render(); this.highlight('cs-ask'); return true;
        }
        case 'garageRescue': pcQuiet(); state.settings.garage = true; u.screen = 'settings'; u.tabs.set = 2; u.dialog = { type: 'garageRescue' }; commit(); return true;
        case 'preclimUnlimited': case 'camping': {
          this.demo('preclim'); if (!state.preclim || u.overlay?.type !== 'preclim') return true;
          state.preclim.dog = false; state.preclim.surv = false; state.preclim.camping = true;
          u.dialog = { type: 'pcCamp' }; return commit();
        }
        case 'soundChannel': state.sound.open = true; auto(4); this.highlight('snd-channel'); return true;
        case 'chargeCurrent': case 'chargeControl': case 'portLock': {
          state.settings.chargePopup = true;
          if (name === 'portLock') { if (car().charge) stopCharge(); this.closeOverlay(); this.openChargePopup(); return this.highlight('cg-lock'); }
          if (!car().charge || car().charge.type !== 'AC') startCharge('AC'); else this.openChargePopup();
          return this.highlight(name === 'chargeCurrent' ? 'cg-current' : 'cg-control');
        }
        case 'trackMode':
          if (!caps().track) return this.toast(L('Track mode : seulement sur SWI133 et SWI68 (XPower). Changez de firmware au-dessus de la maquette.', 'Track mode: only on SWI133 and SWI68 (XPower). Switch firmware above the mockup.'), 3600);
          if (!this.assigned('TRACK_MODE')) { state.sc.map.btn2_single = 'TRACK_MODE'; delete state.sc.extra.btn2_single; }
          u.screen = 'shortcuts'; u.tabs.sc = 'classic'; return commit();
        case 'turnSignal':
          this.demo('ruleEdit');
          return this.toast(L('Déclencheur ou condition : catégorie Voiture › Clignotant. Le clignotant se manœuvre dans le véhicule virtuel.', 'Trigger or condition: Car category › Turn signal. Operate the turn signal in the virtual vehicle.'), 4600);
        case 'replaceHvac': u.screen = 'settings'; u.tabs.set = 2; state.settings.hideHvacStartup = true; commit(); return this.highlight('s-hide-hvac-startup');
        case 'fullscreen': u.screen = 'settings'; u.tabs.set = 1; return this.render();
        case 'androidSettings': u.screen = 'settings'; u.tabs.set = 3; return this.render();
        default: return;
      }
    }
  }

  // ── Boutons flottants : actions, état, valeur (FloatingButtonStyle) ───────
  /** Actions des bulles : toutes, sauf « Lancer un profil » et « Lancer une application » (réglage à part). */
  const flActions = () => availableActions().filter((a) => !['NONE', 'APPLY_PROFILE', 'OPEN_CUSTOM_APP', 'CUSTOM'].includes(a));
  const FL_TOGGLE = ['ONE_PEDAL', 'ENERGY_SAVING_TOGGLE', 'TSR_TOGGLE', 'ESC_TOGGLE', 'DROWSINESS_TOGGLE', 'STEERING_HEAT_TOGGLE', 'HVAC_TOGGLE', 'HVAC_AC_TOGGLE',
    'DEFROST_FRONT_TOGGLE', 'DEFROST_REAR_TOGGLE', 'AUTO_HIGH_BEAM_TOGGLE', 'BATTERY_HEAT_TOGGLE', 'OVERSPEED_ALARM', 'SPEED_LIMIT_TONE', 'SOUND_WARNING'];
  const FL_VALUE = ['REGEN_CYCLE', 'DROWSINESS_SEN_CYCLE', 'SEAT_HEAT_LEFT_CYCLE', 'SEAT_HEAT_RIGHT_CYCLE', 'HVAC_TEMP_UP', 'HVAC_TEMP_DOWN', 'HVAC_FAN_UP', 'HVAC_FAN_DOWN',
    'HVAC_RECIRC_CYCLE', 'BRIGHTNESS_UP', 'BRIGHTNESS_DOWN', 'VOLUME_UP', 'VOLUME_DOWN', 'HVAC_AUTO_VOLUME_CYCLE', 'AEB_CYCLE', 'ADAS_CYCLE', 'THEME_TOGGLE'];
  /** Bascule : fond plein quand elle est activée ; réglage pas à pas : sa valeur un instant après l'appui. */
  const flKind = (a) => (FL_TOGGLE.includes(a) ? 'toggle' : FL_VALUE.includes(a) ? 'value' : 'none');
  function flState(a) {
    const c = car();
    return ({ ONE_PEDAL: c.regen === 'ONE_PEDAL', ENERGY_SAVING_TOGGLE: c.energy, TSR_TOGGLE: c.tsr, ESC_TOGGLE: c.esc, DROWSINESS_TOGGLE: c.dms, STEERING_HEAT_TOGGLE: c.steering,
      HVAC_TOGGLE: c.clim.power, HVAC_AC_TOGGLE: c.clim.ac, DEFROST_FRONT_TOGGLE: c.clim.defF, DEFROST_REAR_TOGGLE: c.clim.defR, AUTO_HIGH_BEAM_TOGGLE: c.highBeam,
      BATTERY_HEAT_TOGGLE: c.batHeat, OVERSPEED_ALARM: c.overspeed, SPEED_LIMIT_TONE: c.speedTone, SOUND_WARNING: c.sound })[a];
  }
  /** Nom du raccourci de la bulle (titre par défaut : il suit l'action tant qu'il n'a pas été modifié). */
  const flActionName = (b) => (!b.action && b.from ? flInfoName(b.from) : b.action === 'CUSTOM' ? customName(b.customId) : S(ACTION_KEY[b.action] || 'floating_unknown_action'));
  const flTitle = (b) => b.title || flActionName(b);
  /** Symboles des bulles (2026-11-17) : un extrait des 190 de l'appli (Material Icons outlined, Apache 2.0), tracés recopiés. */
  const FL_SYM = {"one_pedal":["M8,2h8a2,2 0,0 1,2 2v12a2,2 0,0 1,-2 2h-8a2,2 0,0 1,-2 -2v-12a2,2 0,0 1,2 -2zM9,5.5v1.8h6v-1.8zM9,9.1v1.8h6v-1.8zM9,12.7v1.8h6v-1.8zM10,19h4v3h-4z"],"car_door":["M19,14H16V16H19V14M22,21H3V11L11,3H21A1,1 0,0 1,22 4V21M11.83,5L5.83,11H20V5H11.83Z"],"fan_auto":["M12.5,2C8.93,2 8.14,5.96 10.13,9.65C9.72,9.97 9.4,10.39 9.21,10.87C8.28,10.68 7.23,10.25 6.73,9.26C5.56,6.89 2,7 2,11.5C2,15.07 5.95,15.85 9.64,13.87C9.96,14.27 10.39,14.59 10.88,14.79C10.68,15.71 10.24,16.75 9.26,17.24C6.9,18.42 7,22 11.5,22C12.31,22 13,21.78 13.5,21.41C13.19,20.67 13,19.86 13,19C13,17.59 13.5,16.3 14.3,15.28C14.17,14.97 14.03,14.65 13.86,14.34C14.26,14 14.57,13.59 14.77,13.11C15.26,13.21 15.78,13.39 16.25,13.67C17.07,13.25 18,13 19,13C20.05,13 21.03,13.27 21.89,13.74C21.95,13.37 22,12.96 22,12.5C22,8.92 18.03,8.13 14.33,10.13C14,9.73 13.59,9.42 13.11,9.22C13.3,8.29 13.74,7.24 14.73,6.75C17.09,5.57 17,2 12.5,2M12,11C12.54,11 13,11.45 13,12C13,12.55 12.54,13 12,13C11.43,13 11,12.55 11,12C11,11.45 11.43,11 12,11M18,15C16.89,15 16,15.9 16,17V23H18V21H20V23H22V17C22,15.9 21.1,15 20,15M18,17H20V19H18Z"],"directions_car":["M18.92,6.01C18.72,5.42 18.16,5 17.5,5h-11c-0.66,0 -1.21,0.42 -1.42,1.01L3,12v8c0,0.55 0.45,1 1,1h1c0.55,0 1,-0.45 1,-1v-1h12v1c0,0.55 0.45,1 1,1h1c0.55,0 1,-0.45 1,-1v-8l-2.08,-5.99zM6.85,7h10.29l1.08,3.11H5.77L6.85,7zM19,17H5v-5h14v5z","M7.5,14.5m-1.5,0a1.5,1.5 0,1 1,3 0a1.5,1.5 0,1 1,-3 0","M16.5,14.5m-1.5,0a1.5,1.5 0,1 1,3 0a1.5,1.5 0,1 1,-3 0"],"electric_car":["M18.92,2.01C18.72,1.42 18.16,1 17.5,1h-11C5.84,1 5.29,1.42 5.08,2.01L3,8v8c0,0.55 0.45,1 1,1h1c0.55,0 1,-0.45 1,-1v-1h12v1c0,0.55 0.45,1 1,1h1c0.55,0 1,-0.45 1,-1V8L18.92,2.01zM6.85,3h10.29l1.08,3.11H5.77L6.85,3zM19,13H5V8h14V13z","M7.5,10.5m-1.5,0a1.5,1.5 0,1 1,3 0a1.5,1.5 0,1 1,-3 0","M16.5,10.5m-1.5,0a1.5,1.5 0,1 1,3 0a1.5,1.5 0,1 1,-3 0","M7,20l4,0l0,-2l6,3l-4,0l0,2z"],"speed":["M20.38,8.57l-1.23,1.85a8,8 0,0 1,-0.22 7.58H5.07A8,8 0,0 1,15.58 6.85l1.85,-1.23A10,10 0,0 0,3.35 19a2,2 0,0 0,1.72 1h13.85a2,2 0,0 0,1.74 -1,10 10,0 0,0 -0.27,-10.44z","M10.59,15.41a2,2 0,0 0,2.83 0l5.66,-8.49 -8.49,5.66a2,2 0,0 0,0 2.83z"],"garage":["M20,2H4C2.9,2 2,2.9 2,4v16c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V4C22,2.9 21.1,2 20,2zM20,20H4V4h16V20z","M9,13m-1,0a1,1 0,1 1,2 0a1,1 0,1 1,-2 0","M15,13m-1,0a1,1 0,1 1,2 0a1,1 0,1 1,-2 0","M5.78,18.5h0.44C6.65,18.5 7,18.14 7,17.69V16.5h10v1.19c0,0.45 0.34,0.81 0.78,0.81h0.44c0.43,0 0.78,-0.36 0.78,-0.81v-6.5c-0.82,-2.46 -1.34,-4.03 -1.56,-4.69c-0.05,-0.16 -0.12,-0.29 -0.19,-0.4c-0.02,-0.02 -0.03,-0.04 -0.05,-0.07c-0.38,-0.52 -0.92,-0.53 -0.92,-0.53H7.72c0,0 -0.54,0.01 -0.92,0.54C6.78,6.06 6.77,6.08 6.75,6.1C6.68,6.21 6.61,6.34 6.56,6.5C6.34,7.16 5.82,8.72 5,11.19v6.5C5,18.14 5.35,18.5 5.78,18.5zM8.33,7.5h7.34l0.23,0.69l0.43,1.31H7.67L8.33,7.5zM7,11.51V11.5h10v0.01v2.99H7V11.51z"],"local_parking":["M13,3L6,3v18h4v-6h3c3.31,0 6,-2.69 6,-6s-2.69,-6 -6,-6zM13.2,11L10,11L10,7h3.2c1.1,0 2,0.9 2,2s-0.9,2 -2,2z"],"key":["M21,10h-8.35C11.83,7.67 9.61,6 7,6c-3.31,0 -6,2.69 -6,6s2.69,6 6,6c2.61,0 4.83,-1.67 5.65,-4H13l2,2l2,-2l2,2l4,-4.04L21,10zM7,15c-1.65,0 -3,-1.35 -3,-3c0,-1.65 1.35,-3 3,-3s3,1.35 3,3C10,13.65 8.65,15 7,15z"],"lock":["M18,8h-1L17,6c0,-2.76 -2.24,-5 -5,-5S7,3.24 7,6v2L6,8c-1.1,0 -2,0.9 -2,2v10c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2L20,10c0,-1.1 -0.9,-2 -2,-2zM9,6c0,-1.66 1.34,-3 3,-3s3,1.34 3,3v2L9,8L9,6zM18,20L6,20L6,10h12v10zM12,17c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2z"],"warning":["M1,21h22L12,2 1,21zM13,18h-2v-2h2v2zM13,14h-2v-4h2v4z"],"highlight":["M6,14l3,3v5h6v-5l3,-3L18,9L6,9v5zM8,11h8v2.17l-3,3L13,20h-2v-3.83l-3,-3L8,11zM11,2h2v3h-2zM3.502,5.874L4.916,4.46l2.122,2.12 -1.414,1.415zM16.96,6.582l2.123,-2.12 1.413,1.416 -2.123,2.12z"],"videocam":["M15,8v8H5V8h10m1,-2H4c-0.55,0 -1,0.45 -1,1v10c0,0.55 0.45,1 1,1h12c0.55,0 1,-0.45 1,-1v-3.5l4,4v-11l-4,4V7c0,-0.55 -0.45,-1 -1,-1z"],"ac_unit":["M22,11h-4.17l3.24,-3.24 -1.41,-1.42L15,11h-2V9l4.66,-4.66 -1.42,-1.41L13,6.17V2h-2v4.17L7.76,2.93 6.34,4.34 11,9v2H9L4.34,6.34 2.93,7.76 6.17,11H2v2h4.17l-3.24,3.24 1.41,1.42L9,13h2v2l-4.66,4.66 1.42,1.41L11,17.83V22h2v-4.17l3.24,3.24 1.42,-1.41L13,15v-2h2l4.66,4.66 1.41,-1.42L17.83,13H22v-2z"],"air":["M14.5,17c0,1.65 -1.35,3 -3,3s-3,-1.35 -3,-3h2c0,0.55 0.45,1 1,1s1,-0.45 1,-1s-0.45,-1 -1,-1H2v-2h9.5C13.15,14 14.5,15.35 14.5,17zM19,6.5C19,4.57 17.43,3 15.5,3S12,4.57 12,6.5h2C14,5.67 14.67,5 15.5,5S17,5.67 17,6.5S16.33,8 15.5,8H2v2h13.5C17.43,10 19,8.43 19,6.5zM18.5,11H2v2h16.5c0.83,0 1.5,0.67 1.5,1.5S19.33,16 18.5,16v2c1.93,0 3.5,-1.57 3.5,-3.5S20.43,11 18.5,11z"],"thermostat":["M15,13L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v8c-1.21,0.91 -2,2.37 -2,4 0,2.76 2.24,5 5,5s5,-2.24 5,-5c0,-1.63 -0.79,-3.09 -2,-4zM11,5c0,-0.55 0.45,-1 1,-1s1,0.45 1,1h-1v1h1v2h-1v1h1v2h-2L11,5z"],"whatshot":["M11.57,13.16c-1.36,0.28 -2.17,1.16 -2.17,2.41 0,1.34 1.11,2.42 2.49,2.42 2.05,0 3.71,-1.66 3.71,-3.71 0,-1.07 -0.15,-2.12 -0.46,-3.12 -0.79,1.07 -2.2,1.72 -3.57,2zM13.5,0.67s0.74,2.65 0.74,4.8c0,2.06 -1.35,3.73 -3.41,3.73 -2.07,0 -3.63,-1.67 -3.63,-3.73l0.03,-0.36C5.21,7.51 4,10.62 4,14c0,4.42 3.58,8 8,8s8,-3.58 8,-8C20,8.61 17.41,3.8 13.5,0.67zM12,20c-3.31,0 -6,-2.69 -6,-6 0,-1.53 0.3,-3.04 0.86,-4.43 1.01,1.01 2.41,1.63 3.97,1.63 2.66,0 4.75,-1.83 5.28,-4.43C17.34,8.97 18,11.44 18,14c0,3.31 -2.69,6 -6,6z"],"water_drop":["M12,2c-5.33,4.55 -8,8.48 -8,11.8c0,4.98 3.8,8.2 8,8.2s8,-3.22 8,-8.2C20,10.48 17.33,6.55 12,2zM12,20c-3.35,0 -6,-2.57 -6,-6.2c0,-2.34 1.95,-5.44 6,-9.14c4.05,3.7 6,6.79 6,9.14C18,17.43 15.35,20 12,20zM7.83,14c0.37,0 0.67,0.26 0.74,0.62c0.41,2.22 2.28,2.98 3.64,2.87c0.43,-0.02 0.79,0.32 0.79,0.75c0,0.4 -0.32,0.73 -0.72,0.75c-2.13,0.13 -4.62,-1.09 -5.19,-4.12C7.01,14.42 7.37,14 7.83,14z"],"severe_cold":["M12,10.41l4,-4l-1.41,-1.41l-2.59,2.59l0,-3.59l-2,0l0,3.59l-2.59,-2.59l-1.41,1.41l4,4l0,1.59l-1.59,0l-4,-4l-1.41,1.41l2.59,2.59l-3.59,0l0,2l3.59,0l-2.59,2.59l1.41,1.41l4,-4l1.59,0l0,1.59l-4,4l1.41,1.41l2.59,-2.59l0,3.59l2,0l0,-3.59l2.59,2.59l1.41,-1.41l-4,-4l0,-1.59l1.59,0l4,4l1.41,-1.41l-2.59,-2.59l3.59,0l0,-2l-8,0z","M19,2h2v5h-2z","M19,8h2v2h-2z"],"wb_sunny":["M6.76,4.84l-1.8,-1.79 -1.41,1.41 1.79,1.79zM1,10.5h3v2L1,12.5zM11,0.55h2L13,3.5h-2zM19.04,3.045l1.408,1.407 -1.79,1.79 -1.407,-1.408zM17.24,18.16l1.79,1.8 1.41,-1.41 -1.8,-1.79zM20,10.5h3v2h-3zM12,5.5c-3.31,0 -6,2.69 -6,6s2.69,6 6,6 6,-2.69 6,-6 -2.69,-6 -6,-6zM12,15.5c-2.21,0 -4,-1.79 -4,-4s1.79,-4 4,-4 4,1.79 4,4 -1.79,4 -4,4zM11,19.5h2v2.95h-2zM3.55,18.54l1.41,1.41 1.79,-1.8 -1.41,-1.41z"],"hvac":["M19,3H5C3.9,3 3,3.9 3,5v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V5C21,3.9 20.1,3 19,3zM19,19H5V5h14V19z","M12,18c3.31,0 6,-2.69 6,-6s-2.69,-6 -6,-6s-6,2.69 -6,6S8.69,18 12,18zM15.44,10c0.26,0.45 0.44,0.96 0.51,1.5h-7.9c0.07,-0.54 0.24,-1.05 0.51,-1.5H15.44zM15.95,12.5c-0.07,0.54 -0.24,1.05 -0.51,1.5H8.56c-0.26,-0.45 -0.44,-0.96 -0.51,-1.5H15.95zM9.38,15h5.24c-0.7,0.61 -1.61,1 -2.62,1S10.09,15.61 9.38,15zM14.62,9H9.38c0.7,-0.61 1.61,-1 2.62,-1S13.91,8.39 14.62,9z"],"battery_full":["M15.67,4H14V2h-4v2H8.33C7.6,4 7,4.6 7,5.33v15.33C7,21.4 7.6,22 8.33,22h7.33c0.74,0 1.34,-0.6 1.34,-1.33V5.33C17,4.6 16.4,4 15.67,4z"],"battery_charging_full":["M15.67,4H14V2h-4v2H8.33C7.6,4 7,4.6 7,5.33v15.33C7,21.4 7.6,22 8.33,22h7.33c0.74,0 1.34,-0.6 1.34,-1.33V5.33C17,4.6 16.4,4 15.67,4zM11,20v-5.5H9L13,7v5.5h2L11,20z"],"bolt":["M11,21h-1l1,-7H7.5c-0.88,0 -0.33,-0.75 -0.31,-0.78C8.48,10.94 10.42,7.54 13.01,3h1l-1,7h3.51c0.4,0 0.62,0.19 0.4,0.66C12.97,17.55 11,21 11,21z"],"ev_station":["M19.77,7.23l0.01,-0.01 -3.72,-3.72L15,4.56l2.11,2.11c-0.94,0.36 -1.61,1.26 -1.61,2.33 0,1.38 1.12,2.5 2.5,2.5 0.36,0 0.69,-0.08 1,-0.21v7.21c0,0.55 -0.45,1 -1,1s-1,-0.45 -1,-1L17,14c0,-1.1 -0.9,-2 -2,-2h-1L14,5c0,-1.1 -0.9,-2 -2,-2L6,3c-1.1,0 -2,0.9 -2,2v16h10v-7.5h1.5v5c0,1.38 1.12,2.5 2.5,2.5s2.5,-1.12 2.5,-2.5L20.5,9c0,-0.69 -0.28,-1.32 -0.73,-1.77zM12,11v8L6,19L6,5h6v6zM18,10c-0.55,0 -1,-0.45 -1,-1s0.45,-1 1,-1 1,0.45 1,1 -0.45,1 -1,1zM10,6l-4,7.5h2L8,18l4,-7h-2z"],"power":["M16,9v4.66l-3.5,3.51V19h-1v-1.83L8,13.65V9h8m0,-6h-2v4h-4V3H8v4h-0.01C6.9,6.99 6,7.89 6,8.98v5.52L9.5,18v3h5v-3l3.5,-3.51V9c0,-1.1 -0.9,-2 -2,-2V3z"],"power_settings_new":["M13,3h-2v10h2L13,3zM17.83,5.17l-1.42,1.42C17.99,7.86 19,9.81 19,12c0,3.87 -3.13,7 -7,7s-7,-3.13 -7,-7c0,-2.19 1.01,-4.14 2.58,-5.42L6.17,5.17C4.23,6.82 3,9.26 3,12c0,4.97 4.03,9 9,9s9,-4.03 9,-9c0,-2.74 -1.23,-5.18 -3.17,-6.83z"],"play_arrow":["M10,8.64L15.27,12 10,15.36V8.64M8,5v14l11,-7L8,5z"],"pause":["M6,19h4L10,5L6,5v14zM14,5v14h4L18,5h-4z"],"skip_next":["M6,18l8.5,-6L6,6v12zM8,9.86L11.03,12 8,14.14L8,9.86zM16,6h2v12h-2z"],"music_note":["M12,3l0.01,10.55c-0.59,-0.34 -1.27,-0.55 -2,-0.55C7.79,13 6,14.79 6,17s1.79,4 4.01,4S14,19.21 14,17L14,7h4L18,3h-6zM10.01,19c-1.1,0 -2,-0.9 -2,-2s0.9,-2 2,-2 2,0.9 2,2 -0.9,2 -2,2z"],"headphones":["M12,3c-4.97,0 -9,4.03 -9,9v7c0,1.1 0.9,2 2,2h4v-8H5v-1c0,-3.87 3.13,-7 7,-7s7,3.13 7,7v1h-4v8h4c1.1,0 2,-0.9 2,-2v-7C21,7.03 16.97,3 12,3zM7,15v4H5v-4H7zM19,19h-2v-4h2V19z"],"radio":["M20,6L8.3,6l8.26,-3.34L15.88,1 3.24,6.15C2.51,6.43 2,7.17 2,8v12c0,1.1 0.89,2 2,2h16c1.11,0 2,-0.9 2,-2L22,8c0,-1.11 -0.89,-2 -2,-2zM20,8v3h-2L18,9h-2v2L4,11L4,8h16zM4,20v-7h16v7L4,20z","M8,16.48m-2.5,0a2.5,2.5 0,1 1,5 0a2.5,2.5 0,1 1,-5 0"],"podcasts":["M14,12c0,0.74 -0.4,1.38 -1,1.72V22h-2v-8.28c-0.6,-0.35 -1,-0.98 -1,-1.72c0,-1.1 0.9,-2 2,-2S14,10.9 14,12zM12,6c-3.31,0 -6,2.69 -6,6c0,1.74 0.75,3.31 1.94,4.4l1.42,-1.42C8.53,14.25 8,13.19 8,12c0,-2.21 1.79,-4 4,-4s4,1.79 4,4c0,1.19 -0.53,2.25 -1.36,2.98l1.42,1.42C17.25,15.31 18,13.74 18,12C18,8.69 15.31,6 12,6zM12,2C6.48,2 2,6.48 2,12c0,2.85 1.2,5.41 3.11,7.24l1.42,-1.42C4.98,16.36 4,14.29 4,12c0,-4.41 3.59,-8 8,-8s8,3.59 8,8c0,2.29 -0.98,4.36 -2.53,5.82l1.42,1.42C20.8,17.41 22,14.85 22,12C22,6.48 17.52,2 12,2z"],"volume_up":["M3,9v6h4l5,5L12,4L7,9L3,9zM10,8.83v6.34L7.83,13L5,13v-2h2.83L10,8.83zM16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02zM14,3.23v2.06c2.89,0.86 5,3.54 5,6.71s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77 0,-4.28 -2.99,-7.86 -7,-8.77z"],"mic":["M12,14c1.66,0 3,-1.34 3,-3V5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6C9,12.66 10.34,14 12,14z","M17,11c0,2.76 -2.24,5 -5,5s-5,-2.24 -5,-5H5c0,3.53 2.61,6.43 6,6.92V21h2v-3.08c3.39,-0.49 6,-3.39 6,-6.92H17z"],"smart_display":["M9.5,7.5l0,9l7,-4.5z","M20,4H4C2.9,4 2,4.9 2,6v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6C22,4.9 21.1,4 20,4zM20,18.01H4V5.99h16V18.01z"],"map":["M20.5,3l-0.16,0.03L15,5.1 9,3 3.36,4.9c-0.21,0.07 -0.36,0.25 -0.36,0.48L3,20.5c0,0.28 0.22,0.5 0.5,0.5l0.16,-0.03L9,18.9l6,2.1 5.64,-1.9c0.21,-0.07 0.36,-0.25 0.36,-0.48L21,3.5c0,-0.28 -0.22,-0.5 -0.5,-0.5zM10,5.47l4,1.4v11.66l-4,-1.4L10,5.47zM5,6.46l3,-1.01v11.7l-3,1.16L5,6.46zM19,17.54l-3,1.01L16,6.86l3,-1.16v11.84z"],"navigation":["M12,7.27l4.28,10.43 -3.47,-1.53 -0.81,-0.36 -0.81,0.36 -3.47,1.53L12,7.27M12,2L4.5,20.29l0.71,0.71L12,18l6.79,3 0.71,-0.71L12,2z"],"home":["M12,5.69l5,4.5V18h-2v-6H9v6H7v-7.81l5,-4.5M12,3L2,12h3v8h6v-6h2v6h6v-8h3L12,3z"],"work":["M20,6h-4L16,4c0,-1.11 -0.89,-2 -2,-2h-4c-1.11,0 -2,0.89 -2,2v2L4,6c-1.11,0 -1.99,0.89 -1.99,2L2,19c0,1.11 0.89,2 2,2h16c1.11,0 2,-0.89 2,-2L22,8c0,-1.11 -0.89,-2 -2,-2zM14,6h-4L10,4h4v2z"],"restaurant":["M16,6v8h3v8h2L21,2c-2.76,0 -5,2.24 -5,4zM11,9L9,9L9,2L7,2v7L5,9L5,2L3,2v7c0,2.21 1.79,4 4,4v9h2v-9c2.21,0 4,-1.79 4,-4L13,2h-2v7z"],"local_cafe":["M16,5v8c0,1.1 -0.9,2 -2,2L8,15c-1.1,0 -2,-0.9 -2,-2L6,5h10m4,-2L4,3v10c0,2.21 1.79,4 4,4h6c2.21,0 4,-1.79 4,-4v-3h2c1.11,0 2,-0.89 2,-2L22,5c0,-1.11 -0.89,-2 -2,-2zM18,8L18,5h2v3h-2zM20,19L2,19v2h18v-2z"],"flag":["M12.36,6l0.4,2H18v6h-3.36l-0.4,-2H7V6h5.36M14,4H5v17h2v-7h5.6l0.4,2h7V6h-5.6L14,4z"],"terrain":["M14,6l-4.22,5.63 1.25,1.67L14,9.33 19,16h-8.46l-4.01,-5.37L1,18h22L14,6zM5,16l1.52,-2.03L8.04,16H5z"],"phone":["M6.54,5c0.06,0.89 0.21,1.76 0.45,2.59l-1.2,1.2c-0.41,-1.2 -0.67,-2.47 -0.76,-3.79h1.51m9.86,12.02c0.85,0.24 1.72,0.39 2.6,0.45v1.49c-1.32,-0.09 -2.59,-0.35 -3.8,-0.75l1.2,-1.19M7.5,3H4c-0.55,0 -1,0.45 -1,1 0,9.39 7.61,17 17,17 0.55,0 1,-0.45 1,-1v-3.49c0,-0.55 -0.45,-1 -1,-1 -1.24,0 -2.45,-0.2 -3.57,-0.57 -0.1,-0.04 -0.21,-0.05 -0.31,-0.05 -0.26,0 -0.51,0.1 -0.71,0.29l-2.2,2.2c-2.83,-1.45 -5.15,-3.76 -6.59,-6.59l2.2,-2.2c0.28,-0.28 0.36,-0.67 0.25,-1.02C8.7,6.45 8.5,5.25 8.5,4c0,-0.55 -0.45,-1 -1,-1z"],"bluetooth":["M17.71,7.71L12,2h-1v7.59L6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 11,14.41L11,22h1l5.71,-5.71 -4.3,-4.29 4.3,-4.29zM13,5.83l1.88,1.88L13,9.59L13,5.83zM14.88,16.29L13,18.17v-3.76l1.88,1.88z"],"wifi":["M1,9l2,2c4.97,-4.97 13.03,-4.97 18,0l2,-2C16.93,2.93 7.08,2.93 1,9zM9,17l3,3 3,-3c-1.65,-1.66 -4.34,-1.66 -6,0zM5,13l2,2c2.76,-2.76 7.24,-2.76 10,0l2,-2C15.14,9.14 8.87,9.14 5,13z"],"apps":["M4,8h4L8,4L4,4v4zM10,20h4v-4h-4v4zM4,20h4v-4L4,16v4zM4,14h4v-4L4,10v4zM10,14h4v-4h-4v4zM16,4v4h4L20,4h-4zM10,8h4L14,4h-4v4zM16,14h4v-4h-4v4zM16,20h4v-4h-4v4z"],"star":["M12,17.27L18.18,21l-1.64,-7.03L22,9.24l-7.19,-0.61L12,2L9.19,8.63L2,9.24l5.46,4.73L5.82,21L12,17.27z"],"favorite":["M12,21.35l-1.45,-1.32C5.4,15.36 2,12.28 2,8.5 2,5.42 4.42,3 7.5,3c1.74,0 3.41,0.81 4.5,2.09C13.09,3.81 14.76,3 16.5,3 19.58,3 22,5.42 22,8.5c0,3.78 -3.4,6.86 -8.55,11.54L12,21.35z"],"settings":["M19.43,12.98c0.04,-0.32 0.07,-0.64 0.07,-0.98 0,-0.34 -0.03,-0.66 -0.07,-0.98l2.11,-1.65c0.19,-0.15 0.24,-0.42 0.12,-0.64l-2,-3.46c-0.09,-0.16 -0.26,-0.25 -0.44,-0.25 -0.06,0 -0.12,0.01 -0.17,0.03l-2.49,1c-0.52,-0.4 -1.08,-0.73 -1.69,-0.98l-0.38,-2.65C14.46,2.18 14.25,2 14,2h-4c-0.25,0 -0.46,0.18 -0.49,0.42l-0.38,2.65c-0.61,0.25 -1.17,0.59 -1.69,0.98l-2.49,-1c-0.06,-0.02 -0.12,-0.03 -0.18,-0.03 -0.17,0 -0.34,0.09 -0.43,0.25l-2,3.46c-0.13,0.22 -0.07,0.49 0.12,0.64l2.11,1.65c-0.04,0.32 -0.07,0.65 -0.07,0.98 0,0.33 0.03,0.66 0.07,0.98l-2.11,1.65c-0.19,0.15 -0.24,0.42 -0.12,0.64l2,3.46c0.09,0.16 0.26,0.25 0.44,0.25 0.06,0 0.12,-0.01 0.17,-0.03l2.49,-1c0.52,0.4 1.08,0.73 1.69,0.98l0.38,2.65c0.03,0.24 0.24,0.42 0.49,0.42h4c0.25,0 0.46,-0.18 0.49,-0.42l0.38,-2.65c0.61,-0.25 1.17,-0.59 1.69,-0.98l2.49,1c0.06,0.02 0.12,0.03 0.18,0.03 0.17,0 0.34,-0.09 0.43,-0.25l2,-3.46c0.12,-0.22 0.07,-0.49 -0.12,-0.64l-2.11,-1.65zM17.45,11.27c0.04,0.31 0.05,0.52 0.05,0.73 0,0.21 -0.02,0.43 -0.05,0.73l-0.14,1.13 0.89,0.7 1.08,0.84 -0.7,1.21 -1.27,-0.51 -1.04,-0.42 -0.9,0.68c-0.43,0.32 -0.84,0.56 -1.25,0.73l-1.06,0.43 -0.16,1.13 -0.2,1.35h-1.4l-0.19,-1.35 -0.16,-1.13 -1.06,-0.43c-0.43,-0.18 -0.83,-0.41 -1.23,-0.71l-0.91,-0.7 -1.06,0.43 -1.27,0.51 -0.7,-1.21 1.08,-0.84 0.89,-0.7 -0.14,-1.13c-0.03,-0.31 -0.05,-0.54 -0.05,-0.74s0.02,-0.43 0.05,-0.73l0.14,-1.13 -0.89,-0.7 -1.08,-0.84 0.7,-1.21 1.27,0.51 1.04,0.42 0.9,-0.68c0.43,-0.32 0.84,-0.56 1.25,-0.73l1.06,-0.43 0.16,-1.13 0.2,-1.35h1.39l0.19,1.35 0.16,1.13 1.06,0.43c0.43,0.18 0.83,0.41 1.23,0.71l0.91,0.7 1.06,-0.43 1.27,-0.51 0.7,1.21 -1.07,0.85 -0.89,0.7 0.14,1.13zM12,8c-2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4 -1.79,-4 -4,-4zM12,14c-1.1,0 -2,-0.9 -2,-2s0.9,-2 2,-2 2,0.9 2,2 -0.9,2 -2,2z"],"schedule":["M11.99,2C6.47,2 2,6.48 2,12s4.47,10 9.99,10C17.52,22 22,17.52 22,12S17.52,2 11.99,2zM12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8zM12.5,7L11,7v6l5.25,3.15 0.75,-1.23 -4.5,-2.67z"],"dark_mode":["M9.37,5.51C9.19,6.15 9.1,6.82 9.1,7.5c0,4.08 3.32,7.4 7.4,7.4c0.68,0 1.35,-0.09 1.99,-0.27C17.45,17.19 14.93,19 12,19c-3.86,0 -7,-3.14 -7,-7C5,9.07 6.81,6.55 9.37,5.51zM12,3c-4.97,0 -9,4.03 -9,9s4.03,9 9,9s9,-4.03 9,-9c0,-0.46 -0.04,-0.92 -0.1,-1.36c-0.98,1.37 -2.58,2.26 -4.4,2.26c-2.98,0 -5.4,-2.42 -5.4,-5.4c0,-1.81 0.89,-3.42 2.26,-4.4C12.92,3.04 12.46,3 12,3L12,3z"],"light_mode":["M12,9c1.65,0 3,1.35 3,3s-1.35,3 -3,3s-3,-1.35 -3,-3S10.35,9 12,9M12,7c-2.76,0 -5,2.24 -5,5s2.24,5 5,5s5,-2.24 5,-5S14.76,7 12,7L12,7zM2,13l2,0c0.55,0 1,-0.45 1,-1s-0.45,-1 -1,-1l-2,0c-0.55,0 -1,0.45 -1,1S1.45,13 2,13zM20,13l2,0c0.55,0 1,-0.45 1,-1s-0.45,-1 -1,-1l-2,0c-0.55,0 -1,0.45 -1,1S19.45,13 20,13zM11,2v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1V2c0,-0.55 -0.45,-1 -1,-1S11,1.45 11,2zM11,20v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1v-2c0,-0.55 -0.45,-1 -1,-1C11.45,19 11,19.45 11,20zM5.99,4.58c-0.39,-0.39 -1.03,-0.39 -1.41,0c-0.39,0.39 -0.39,1.03 0,1.41l1.06,1.06c0.39,0.39 1.03,0.39 1.41,0s0.39,-1.03 0,-1.41L5.99,4.58zM18.36,16.95c-0.39,-0.39 -1.03,-0.39 -1.41,0c-0.39,0.39 -0.39,1.03 0,1.41l1.06,1.06c0.39,0.39 1.03,0.39 1.41,0c0.39,-0.39 0.39,-1.03 0,-1.41L18.36,16.95zM19.42,5.99c0.39,-0.39 0.39,-1.03 0,-1.41c-0.39,-0.39 -1.03,-0.39 -1.41,0l-1.06,1.06c-0.39,0.39 -0.39,1.03 0,1.41s1.03,0.39 1.41,0L19.42,5.99zM7.05,18.36c0.39,-0.39 0.39,-1.03 0,-1.41c-0.39,-0.39 -1.03,-0.39 -1.41,0l-1.06,1.06c-0.39,0.39 -0.39,1.03 0,1.41s1.03,0.39 1.41,0L7.05,18.36z"],"pets":["M4.5,9.5m-2.5,0a2.5,2.5 0,1 1,5 0a2.5,2.5 0,1 1,-5 0","M9,5.5m-2.5,0a2.5,2.5 0,1 1,5 0a2.5,2.5 0,1 1,-5 0","M15,5.5m-2.5,0a2.5,2.5 0,1 1,5 0a2.5,2.5 0,1 1,-5 0","M19.5,9.5m-2.5,0a2.5,2.5 0,1 1,5 0a2.5,2.5 0,1 1,-5 0","M17.34,14.86c-0.87,-1.02 -1.6,-1.89 -2.48,-2.91 -0.46,-0.54 -1.05,-1.08 -1.75,-1.32 -0.11,-0.04 -0.22,-0.07 -0.33,-0.09 -0.25,-0.04 -0.52,-0.04 -0.78,-0.04s-0.53,0 -0.79,0.05c-0.11,0.02 -0.22,0.05 -0.33,0.09 -0.7,0.24 -1.28,0.78 -1.75,1.32 -0.87,1.02 -1.6,1.89 -2.48,2.91 -1.31,1.31 -2.92,2.76 -2.62,4.79 0.29,1.02 1.02,2.03 2.33,2.32 0.73,0.15 3.06,-0.44 5.54,-0.44h0.18c2.48,0 4.81,0.58 5.54,0.44 1.31,-0.29 2.04,-1.31 2.33,-2.32 0.31,-2.04 -1.3,-3.49 -2.61,-4.8z"],"person":["M12,6c1.1,0 2,0.9 2,2s-0.9,2 -2,2 -2,-0.9 -2,-2 0.9,-2 2,-2m0,10c2.7,0 5.8,1.29 6,2L6,18c0.23,-0.72 3.31,-2 6,-2m0,-12C9.79,4 8,5.79 8,8s1.79,4 4,4 4,-1.79 4,-4 -1.79,-4 -4,-4zM12,14c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z"],"shopping_cart":["M15.55,13c0.75,0 1.41,-0.41 1.75,-1.03l3.58,-6.49c0.37,-0.66 -0.11,-1.48 -0.87,-1.48L5.21,4l-0.94,-2L1,2v2h2l3.6,7.59 -1.35,2.44C4.52,15.37 5.48,17 7,17h12v-2L7,15l1.1,-2h7.45zM6.16,6h12.15l-2.76,5L8.53,11L6.16,6zM7,18c-1.1,0 -1.99,0.9 -1.99,2S5.9,22 7,22s2,-0.9 2,-2 -0.9,-2 -2,-2zM17,18c-1.1,0 -1.99,0.9 -1.99,2s0.89,2 1.99,2 2,-0.9 2,-2 -0.9,-2 -2,-2z"],"lightbulb":["M9,21c0,0.55 0.45,1 1,1h4c0.55,0 1,-0.45 1,-1v-1L9,20v1zM12,2C8.14,2 5,5.14 5,9c0,2.38 1.19,4.47 3,5.74L8,17c0,0.55 0.45,1 1,1h6c0.55,0 1,-0.45 1,-1v-2.26c1.81,-1.27 3,-3.36 3,-5.74 0,-3.86 -3.14,-7 -7,-7zM14.85,13.1l-0.85,0.6L14,16h-4v-2.3l-0.85,-0.6C7.8,12.16 7,10.63 7,9c0,-2.76 2.24,-5 5,-5s5,2.24 5,5c0,1.63 -0.8,3.16 -2.15,4.1z"],"touch_app":["M18.19,12.44l-3.24,-1.62c1.29,-1 2.12,-2.56 2.12,-4.32c0,-3.03 -2.47,-5.5 -5.5,-5.5s-5.5,2.47 -5.5,5.5c0,2.13 1.22,3.98 3,4.89v3.26c-2.15,-0.46 -2.02,-0.44 -2.26,-0.44c-0.53,0 -1.03,0.21 -1.41,0.59L4,16.22l5.09,5.09C9.52,21.75 10.12,22 10.74,22h6.3c0.98,0 1.81,-0.7 1.97,-1.67l0.8,-4.71C20.03,14.32 19.38,13.04 18.19,12.44zM17.84,15.29L17.04,20h-6.3c-0.09,0 -0.17,-0.04 -0.24,-0.1l-3.68,-3.68l4.25,0.89V6.5c0,-0.28 0.22,-0.5 0.5,-0.5c0.28,0 0.5,0.22 0.5,0.5v6h1.76l3.46,1.73C17.69,14.43 17.91,14.86 17.84,15.29zM8.07,6.5c0,-1.93 1.57,-3.5 3.5,-3.5s3.5,1.57 3.5,3.5c0,0.95 -0.38,1.81 -1,2.44V6.5c0,-1.38 -1.12,-2.5 -2.5,-2.5c-1.38,0 -2.5,1.12 -2.5,2.5v2.44C8.45,8.31 8.07,7.45 8.07,6.5z"],"rocket_launch":["M6,15c-0.83,0 -1.58,0.34 -2.12,0.88C2.7,17.06 2,22 2,22s4.94,-0.7 6.12,-1.88C8.66,19.58 9,18.83 9,18C9,16.34 7.66,15 6,15zM6.71,18.71c-0.28,0.28 -2.17,0.76 -2.17,0.76s0.47,-1.88 0.76,-2.17C5.47,17.11 5.72,17 6,17c0.55,0 1,0.45 1,1C7,18.28 6.89,18.53 6.71,18.71zM17.42,13.65L17.42,13.65c6.36,-6.36 4.24,-11.31 4.24,-11.31s-4.95,-2.12 -11.31,4.24l-2.49,-0.5C7.21,5.95 6.53,6.16 6.05,6.63L2,10.69l5,2.14L11.17,17l2.14,5l4.05,-4.05c0.47,-0.47 0.68,-1.15 0.55,-1.81L17.42,13.65zM7.41,10.83L5.5,10.01l1.97,-1.97l1.44,0.29C8.34,9.16 7.83,10.03 7.41,10.83zM13.99,18.5l-0.82,-1.91c0.8,-0.42 1.67,-0.93 2.49,-1.5l0.29,1.44L13.99,18.5zM16,12.24c-1.32,1.32 -3.38,2.4 -4.04,2.73l-2.93,-2.93c0.32,-0.65 1.4,-2.71 2.73,-4.04c4.68,-4.68 8.23,-3.99 8.23,-3.99S20.68,7.56 16,12.24zM15,11c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2s-2,0.9 -2,2S13.9,11 15,11z"]};
  const FL_SYM_CATS = [["car","rule_cat_car",["directions_car","electric_car","speed","garage","local_parking","key","lock","warning","highlight","videocam","one_pedal","car_door"]],["climate","rule_cat_climate",["ac_unit","air","thermostat","whatshot","water_drop","severe_cold","wb_sunny","hvac","fan_auto"]],["battery","rule_cat_battery",["battery_full","battery_charging_full","bolt","ev_station","power","power_settings_new"]],["media","rule_cat_media",["play_arrow","pause","skip_next","music_note","headphones","radio","podcasts","volume_up","mic","smart_display"]],["places","rule_cat_places",["map","navigation","home","work","restaurant","local_cafe","flag","terrain","phone","bluetooth","wifi","apps"]],["misc","floating_icon_cat_misc",["star","favorite","settings","schedule","dark_mode","light_mode","pets","person","shopping_cart","lightbulb","touch_app","rocket_launch"]]];
  /** Bulles d'information (#236) : des valeurs lues par les automatisations, et l'heure. */
  const FL_INFOS = ['SOC', 'RANGE', 'OUTSIDE_TEMP', 'TIME', 'SPEED', 'HVAC_TEMP', 'DRIVE_MODE', 'REGEN', 'PROFILE', 'VOLUME', 'BATTERY_POWER', 'LIVE_CONSUMPTION', 'AC_ON', 'TRIP_AVERAGE', 'TRIP_DISTANCE', 'TRIP_SPEED', 'TRIP_ENERGY', 'TRIP_REGEN', 'TRIP_COST', 'ALTITUDE', 'ODOMETER', 'DRIVE_MINUTES', 'CHARGE_CURRENT', 'TYRE_PRESSURE_MIN', 'TYRE_PRESSURE_FL', 'TYRE_PRESSURE_FR', 'TYRE_PRESSURE_RL', 'TYRE_PRESSURE_RR', 'TYRE_TEMP_MAX', 'TYRE_TEMP_FL', 'TYRE_TEMP_FR', 'TYRE_TEMP_RL', 'TYRE_TEMP_RR', 'TYRE_ALERT'];
  /** Pneus (2026-11-20) : nom, et valeur dans l'unité de pression choisie (température en °C). */
  const TYRE_SIG = {
    TYRE_PRESSURE_MIN: ['rule_sig_tyre_min', () => tyreMin(), true], TYRE_PRESSURE_FL: ['rule_sig_tyre_fl', () => car().tyres.FL[0], true],
    TYRE_PRESSURE_FR: ['rule_sig_tyre_fr', () => car().tyres.FR[0], true], TYRE_PRESSURE_RL: ['rule_sig_tyre_rl', () => car().tyres.RL[0], true],
    TYRE_PRESSURE_RR: ['rule_sig_tyre_rr', () => car().tyres.RR[0], true], TYRE_TEMP_MAX: ['rule_sig_tyre_temp_max', () => tyreHot()],
    TYRE_TEMP_FL: ['rule_sig_tyre_temp_fl', () => car().tyres.FL[1]], TYRE_TEMP_FR: ['rule_sig_tyre_temp_fr', () => car().tyres.FR[1]],
    TYRE_TEMP_RL: ['rule_sig_tyre_temp_rl', () => car().tyres.RL[1]], TYRE_TEMP_RR: ['rule_sig_tyre_temp_rr', () => car().tyres.RR[1]],
  };
  const tyreValue = (i) => { const d = TYRE_SIG[i]; return d[2] ? [tyreFmt(d[1](), tyreUnit()), TYRE_UNITS[tyreUnit()]] : [String(d[1]()), '°C']; };
  const flInfoName = (i) => S({ SOC: 'rule_sig_soc', RANGE: 'rule_sig_range', OUTSIDE_TEMP: 'rule_sig_outside_temp', SPEED: 'rule_sig_speed', HVAC_TEMP: 'rule_key_hvac_temp',
    DRIVE_MODE: 'rule_sig_drive_mode', REGEN: 'rule_key_regen', PROFILE: 'rule_sig_profile', VOLUME: 'rule_sig_volume', AC_ON: 'rule_key_ac', TIME: 'floating_info_time', ALTITUDE: 'rule_sig_altitude',
    DRIVE_MINUTES: 'rule_sig_drive_minutes', TYRE_ALERT: 'rule_sig_tyre_alert', CHARGE_CURRENT: 'charge_popup_current', ODOMETER: 'rule_sig_odometer',
    TRIP_AVERAGE: 'cluster_info_trip_average', TRIP_DISTANCE: 'cluster_info_trip_distance', TRIP_SPEED: 'cluster_graph_info_speed', TRIP_ENERGY: 'cluster_info_trip_energy', TRIP_REGEN: 'cluster_info_trip_regen', TRIP_COST: 'cluster_info_trip_cost', BATTERY_POWER: 'rule_sig_battery_power', LIVE_CONSUMPTION: 'cluster_info_live_consumption' }[i] || TYRE_SIG[i]?.[0]);
  /** Largeur, en dp, de la case d'une information (BarCells.widths) : ses plus longues valeurs, écrites comme les vraies. */
  const FL_MAX = { SOC: '100', RANGE: '288', OUTSIDE_TEMP: '-28,8', SPEED: '188', HVAC_TEMP: '28', VOLUME: '28', ALTITUDE: '2 888', ODOMETER: '188 888', BATTERY_POWER: '-188,0', TIME: '22:58',
    TRIP_AVERAGE: '28,8', TRIP_DISTANCE: '888,8', TRIP_SPEED: '188', TRIP_ENERGY: '88,88', TRIP_REGEN: '28,88', TRIP_COST: '88,88' };
  function flWidest(x) {
    const i = x.info, now = flInfoValue(i, x);
    if (i === 'DRIVE_MODE') return DRIVE.map(driveName);
    if (i === 'REGEN') return ['OFF', ...REGEN_SELECTABLE].map(regenName);
    if (i === 'PROFILE') return state.profiles.map((p) => p.name).concat('—');
    if (i === 'AC_ON') return ['ON', 'OFF'];
    if (i === 'TYRE_ALERT') return [S('rule_on'), S('rule_off')];
    if (i === 'CHARGE_CURRENT') return CHARGE_CURRENTS.map(chargeCurrentText);
    if (i === 'DRIVE_MINUTES') return x.seconds === false ? ['58 min', '9:58 h'] : ['9:58:48'];
    if (i === 'LIVE_CONSUMPTION') return ['-188,8 kW', '-188 ' + (clBlockUnits(i, clMiles()).find(([k]) => k === x.unit) || clBlockUnits(i, clMiles())[0])[1]];
    // Le nombre le plus long, avec l'unité de la vraie valeur.
    return [now, (FL_MAX[i] || '288') + now.replace(/^[-−]?[\d\s.,:]+/, (m) => (/\s$/.test(m) ? ' ' : ''))];
  }
  let flPen = null;
  const flText = (t) => { flPen ??= document.createElement('canvas').getContext('2d'); flPen.font = '500 100px ' + (getComputedStyle(document.querySelector('.sim-screen') || document.body).fontFamily || 'sans-serif'); return flPen.measureText(t).width / 100; };
  function flInfoWidth(b, x) {
    const side = flBarSize(b), st = flBarStyle(b, x), txt = Math.max(...flWidest(x).map(flText)) * side * (st === 'stack' ? 0.3 : 0.38);
    return Math.ceil(Math.min(txt + (st === 'icon' ? side * 0.6 : 0) + 0.12 * side, side * 5)) + 2;
  }
  /** Pictogrammes de la page : information, ⊕ et corbeille (ic_sym_info, ic_sym_add_circle, ic_sym_delete). */
  const FL_INFO_ICO = 'M11,7h2v2h-2zM11,11h2v6h-2zM12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM12,20c-4.41,0 -8,-3.59 -8,-8s3.59,-8 8,-8 8,3.59 8,8 -3.59,8 -8,8z';
  const FL_ADD = '<svg class="ico" viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" d="M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM17,13h-4v4h-2v-4L7,13v-2h4L11,7h2v4h4v2z"/></svg>';
  const FL_TRASH = '<svg class="ico" viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" d="M16,9v10H8V9h8m-1.5,-6h-5l-1,1H5v2h14V4h-3.5l-1,-1zM18,7H6v12c0,1.1 0.9,2 2,2h8c1.1,0 2,-0.9 2,-2V7z"/></svg>';
  function flInfoValue(i, b) {
    const c = car(), mi = clMiles();
    // Compteurs de trajet, temps depuis READY et odomètre : comme une case de l'écran conducteur (unité, brut / net, période).
    if (tripPeriodOk(i) || i === 'ODOMETER') {
      const v = clBlocks({ slots: [{ info: i, style: 'value', unit: b && b.unit, net: b && b.net, period: b && b.period, seconds: b && b.seconds }] }, { avgWh: 168, regenWh: 180, km: 12.4, kwh: 2.1, mi })[0].value;
      return v[0] + (v[1] ? ' ' + v[1] : '');
    }
    // Consommation en direct (2026-12-14) : le calcul de la case de l'écran conducteur.
    if (i === 'LIVE_CONSUMPTION') {
      const v = clBlocks({ slots: [{ info: i, style: 'value', unit: b && b.unit }] }, { kw: batPowerKw(), kmh: c.speed, mi })[0].value;
      return v[1] ? v[0] + ' ' + v[1] : '—';
    }
    switch (i) {
      case 'SOC': return Math.round(c.soc) + ' %';
      case 'RANGE': return Math.round(rangeKm(c.soc) / (mi ? MI_KM : 1)) + (mi ? ' mi' : ' km');
      case 'OUTSIDE_TEMP': return c.outside.toLocaleString(clLoc(), { minimumFractionDigits: 1, maximumFractionDigits: 1 }) + ' °C';
      case 'SPEED': return Math.round(c.speed / (mi ? MI_KM : 1)) + (mi ? ' mph' : ' km/h');
      case 'HVAC_TEMP': return c.clim.temp + ' °C';
      case 'DRIVE_MODE': return driveName(c.driveMode);
      case 'REGEN': return regenName(c.regen);
      case 'PROFILE': { const p = activeProfile(); return p ? p.name : '—'; }
      case 'VOLUME': return String(c.volume);
      case 'AC_ON': return c.clim.ac ? 'ON' : 'OFF';
      case 'TIME': return shownHM();
      case 'ALTITUDE': return altTxt(mi).join(' ');
      case 'BATTERY_POWER': return batPowerKw().toLocaleString(appLang() === 'en' ? 'en-GB' : appLang(), { minimumFractionDigits: 1, maximumFractionDigits: 1 }) + ' kW';
      case 'DRIVE_MINUTES': return clChrono();
      case 'CHARGE_CURRENT': return chargeCurrentText(CHARGE_CURRENTS[c.acCurrent - 1]);
      case 'TYRE_ALERT': return S(tyreAny() ? 'rule_on' : 'rule_off');
      default: return TYRE_SIG[i] ? tyreValue(i).join(' ') : '—';
    }
  }
  /** Bulle-icône (2026-11-17) : un symbole en SVG, ou l'icône (simulée) d'une application, à [px]. */
  const flSymSvg = (n, px) => (FL_SYM[n] ? '<svg class="fl-sym" viewBox="0 0 24 24" width="' + px + '" height="' + px + '" aria-hidden="true">' +
    FL_SYM[n].map((d) => '<path fill="currentColor" d="' + d + '"/>').join('') + '</svg>' : '');
  const flAppIco = (name, px) => appIcon(name).replace('class="mw-appico" style="', 'class="mw-appico" style="width:' + px + 'px;height:' + px + 'px;font-size:' +
    Math.round(px * 0.5) + 'px;border-radius:' + Math.round(px * 0.25) + 'px;flex:none;');
  const flSized = (svg, px) => svg.replace('<svg ', '<svg width="' + px + '" height="' + px + '" ');
  const flIconHtml = (ref, px) => (ref && ref.startsWith('app:') ? flAppIco(ref.slice(4), px) : ref && ref.startsWith('sym:') ? flSymSvg(ref.slice(4), px) : ref && ref.startsWith('act:') ? flSized(scIcoSvg(ref.slice(4)), px) : ref && ref.startsWith('info:') ? flSized(clIcoSvg(clIcoOf(ref.slice(5))), px) : '');
  /** L'icône d'une information : le symbole choisi, sinon la sienne. */
  const flInfoIcon = (b, px) => flSized(clIcoSvg(clIcoOf(b.info, b.icon)), px);
  /** Les applis que lance une bulle (BubbleIcon.apps) : raccourci perso Application, projection, MG4Control. */
  function flApps(b) {
    if (b.action === 'CUSTOM') { const cs = state.sc.custom.find((c) => c.id === b.customId); return cs && cs.kind === 'APP' && cs.app ? [cs.app] : []; }
    if (b.action === 'PROJECTION') return ['Android Auto', 'CarPlay'];
    if (b.action === 'OPEN_APP') return ['MG4Control'];
    return [];
  }
  /** L'icône montrée (BubbleIcon.resolve) ; `null` pour une information sans icône choisie (la sienne). */
  const flIconRef = (b) => (b.content === 'icon' ? (b.icon === 'act' ? 'act:' + b.action : b.icon) || (flApps(b)[0] ? 'app:' + flApps(b)[0] : 'sym:touch_app') : b.content === 'info' && b.icon ? b.icon : null);
  /** Icône d'une barre (BubbleIcons.forBar) : celle choisie, sinon celle de l'application lancée, sinon le pictogramme du raccourci. */
  const flBarIcon = (x, px) => (flIsInfo(x) ? flInfoIcon(x, px) : x.icon && x.icon !== 'act' ? flIconHtml(x.icon, px) : flApps(x)[0] ? flAppIco(flApps(x)[0], px) : x.action ? flSized(scIcoSvg(x.action), px) : flSymSvg('touch_app', px));
  /** Une valeur oui / non colore la bulle comme une bascule. */
  const flInfoBool = (i) => (i === 'AC_ON' ? !!car().clim.ac : null);
  /** Apparence d'une bulle (#230) : fond (opacité, sombre / teinté / clair / noir #222), bordure ; rien de réglé = l'allure d'avant. */
  function flLookStyle(b, lit) {
    if (b.opacity == null && !b.fill && !b.noBorder) return '';
    const a = (b.opacity == null ? 90 : lit ? Math.max(60, b.opacity) : b.opacity) / 100, fill = b.fill || 'dark';
    let st = '';
    if (!lit) st += 'background:' + (fill === 'light' ? 'rgba(238,242,248,' + a + ');color:#0B1220' : fill === 'black' ? 'rgba(0,0,0,' + a + ')' : fill === 'tint' ? 'color-mix(in srgb, var(--fl, #A6C8FF) ' + Math.round(40 * a) + '%, rgba(28,28,32,' + a + '))' : 'rgba(28,28,32,' + a + ')') + ';';
    if (b.noBorder) st += 'border-color:transparent;';
    // Sous 35 %, le texte prend un contour pour rester lisible.
    if (a < 0.35 && fill !== 'light') st += 'text-shadow:0 0 3px #000,0 0 2px #000;';
    return st;
  }
  /** Ligne Air des règles de climatisation : mêmes boutons que la page Clim et les profils. */
  const AIR_ROW = [[AIR.FACE, 'clim_air_face'], [AIR.FEET, 'clim_air_feet'], [AIR.WS, 'clim_air_windshield_front'], [AIR.REAR, 'clim_air_windshield_rear']];
  // ── Garde-voiture : la photo, les images importées et les animations ─────
  const PC_MODES = ['warm', 'dog', 'watch', 'camp'];
  const PC_NAME = { warm: 'preclim_title', dog: 'preclim_dog', watch: 'preclim_surv', camp: 'preclim_camp' };
  const pcMode = (r) => r.camping ? 'camp' : r.surv ? 'watch' : r.dog ? 'dog' : 'warm';
  /** Le mode que montre la fenêtre de lancement (« À une heure » = pré-climatisation). */
  const pcPopMode = () => { const p = state.preclim; return p.mode !== 'now' ? 'warm' : p.surv ? 'watch' : p.dog ? 'dog' : p.camping ? 'camp' : 'warm'; };
  /** Place de la photo dans l'écran de la maquette (1280 × 480) : la gauche est pour les textes. */
  const PC_PHOTO = { x: 333, w: 947, h: 480 };
  /** Décalage de la photo d'origine : dégager le grand titre (surveillance) ou la tente (camping). */
  const PC_SHIFT = { warm: 0, dog: 0, watch: 76, camp: 49 };
  /** Photo du camping : haut coupé juste assez pour garder la lune (KeeperNightView.HAUT). */
  const PC_CAMP_TOP = 42;
  /** Images d'essai, dessinées pour la maquette. */
  const PC_FILES = [
    { f: 'beach', w: 4032, h: 3024, svg: '<rect width="400" height="300" fill="#6FB7DE"/><circle cx="300" cy="70" r="30" fill="#FFE59A"/><rect y="150" width="400" height="60" fill="#2F7FA8"/><rect y="205" width="400" height="95" fill="#E3C58E"/><path d="M235 215l42-78 42 78z" fill="#C8553D"/><path d="M60 170q40-14 80 0l-10 10h-60z" fill="#F4F4F5"/>' },
    { f: 'alps', w: 1920, h: 960, svg: '<rect width="400" height="200" fill="#8FA3C4"/><path d="M60 200l120-150 90 100 60-70 70 120z" fill="#4A5A74"/><path d="M180 50l-28 36 28-8 24 10z M330 80l-18 22 18-5 16 7z" fill="#EDF2F8"/><path d="M0 200q100-40 200-14t200-6v20z" fill="#2E3B30"/>' },
    { f: 'cat', w: 1280, h: 640, svg: '<rect width="400" height="200" fill="#54434F"/><ellipse cx="265" cy="165" rx="95" ry="62" fill="#D9A066"/><circle cx="265" cy="90" r="47" fill="#D9A066"/><path d="M228 63l-6-38 36 24zM302 63l6-38-36 24z" fill="#D9A066"/><circle cx="249" cy="88" r="6" fill="#20303A"/><circle cx="283" cy="88" r="6" fill="#20303A"/><path d="M259 106q6 5 12 0" fill="none" stroke="#7A4B26" stroke-width="3"/>' },
    { f: 'icon', w: 128, h: 128, small: true, svg: '<rect width="100" height="100" fill="#24446B"/><circle cx="50" cy="50" r="28" fill="#A6C8FF"/>' },
  ];
  const pcFile = (f) => PC_FILES.find((x) => x.f === f) || PC_FILES[0];
  const pcFileName = (f) => ({ beach: L('vacances.jpg', 'holiday.jpg'), alps: L('alpes.png', 'alps.png'), cat: L('mimi.webp', 'kitty.webp'), icon: L('icone.png', 'icon.png') })[f];
  /** Taille et place de l'image dans [vw] × [vh] : elle la remplit toujours (KeeperImages.place). */
  function pcPlace(i, vw, vh) {
    const f = pcFile(i.f), k = Math.max(vw / f.w, vh / f.h) * i.zoom / 100, w = f.w * k, h = f.h * k;
    return { w, h, x: -(w - vw) * i.x / 100, y: -(h - vh) * i.y / 100 };
  }
  /** En % de la place : le même style sert à la vignette, à l'aperçu et à l'écran. */
  function pcFrameStyle(i, vw, vh) {
    const f = pcFile(i.f), p = pcPlace(i, vw, vh), vb = f.small ? '100 100' : '400 ' + Math.round(400 * f.h / f.w);
    const svg = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' + vb + '" preserveAspectRatio="none">' + f.svg + '</svg>';
    const pos = (o, free) => (Math.abs(free) < 0.5 ? 0 : o / free * -100).toFixed(2) + '%';
    return 'background-image:url(&quot;data:image/svg+xml,' + encodeURIComponent(svg) + '&quot;);background-size:' + (p.w / vw * 100).toFixed(2) + '% ' + (p.h / vh * 100).toFixed(2) + '%;background-position:' +
      pos(p.x, p.w - vw) + ' ' + pos(p.y, p.h - vh) + ';filter:brightness(' + (1 - i.dim / 100).toFixed(2) + ')';
  }
  function pcFramePaint(app, d) {
    const el = app.querySelector('.ki-prev .pcs-photo');
    if (!el) return;
    const p = pcPlace(d, PC_PHOTO.w, PC_PHOTO.h), pos = (o, free) => Math.abs(free) < 0.5 ? '0%' : o / free * -100 + '%';
    el.style.backgroundSize = p.w / PC_PHOTO.w * 100 + '% ' + p.h / PC_PHOTO.h * 100 + '%';
    el.style.backgroundPosition = pos(p.x, p.w - PC_PHOTO.w) + ' ' + pos(p.y, p.h - PC_PHOTO.h);
    el.style.filter = 'brightness(' + (1 - d.dim / 100) + ')';
  }
  /** L'écran du Garde-voiture, pendant le programme et dans l'aperçu du cadrage. */
  function pcScene(o) {
    const dx = o.img ? 0 : PC_SHIFT[o.m];
    return '<div class="a-pcs scene' + (o.veil || '') + '"' + (o.wake ? ' data-a="pcWake"' : '') + (o.hl ? ' data-hl="preclim-screen"' : '') + ' style="--dx:' + dx + 'px">' +
      (o.img ? '<div class="pcs-photo own" style="' + pcFrameStyle(o.img, PC_PHOTO.w, PC_PHOTO.h) + '"></div>' : '<div class="pcs-photo ' + o.m + '"></div>') +
      '<div class="pcs-shade"></div><div class="pcs-edge"></div>' + (o.fx ? '<canvas class="pcs-fx" width="1280" height="480" data-fx="' + o.fx + '" aria-hidden="true"></canvas>' : '') +
      '<div class="pcs-top"><span class="pcs-logo"></span><span>' + esc(S(PC_NAME[o.m])) + '</span><span class="pcs-tele">' + esc(o.tele) + '</span></div>' +
      '<div class="pcs-main"><div class="pcs-title' + (o.red ? ' red' : '') + '" style="font-size:' + o.size + 'px">' + (o.cam ? MW.cam : '') + '<span>' + esc(o.title) + '</span></div><div class="pcs-msg">' + o.msg + '</div>' +
      (o.temp == null ? '' : '<div class="pcs-th"><b class="pcs-deg' + o.tempCls + '">' + esc(tempC(o.temp)) + '</b><span><i>' + esc(o.setpoint) + '</i>' + (o.outside ? '<i>' + esc(o.outside) + '</i>' : '') + '</span></div>') +
      (o.bar == null ? '' : '<div class="pcs-bar"><i style="width:' + (o.bar * 100).toFixed(1) + '%"></i></div>') +
      (o.event ? '<div class="pcs-ev ' + pcEvColor(o.event.type) + '" data-hl="preclim-event"><i class="pcs-evcar s-' + (o.event.side || 'all') + '"></i><span>' + esc(pcEvLabel(o.event, true)) + '</span></div>' : '') +
      '<div class="pcs-stat">' + o.status + '</div>' + (o.event ? '<div class="pcs-evn">' + esc(P('keeper_event_count', o.evCount)) + '</div>' : '') + '</div>' +
      '<div class="pcs-low"><div class="pcs-ll"><div>' + (o.rec ? '<span class="pcs-rec" data-hl="preclim-rec"><i></i>' + esc(o.rec) + '</span>' : '') + '<span>' + esc(o.low) + '</span><span>' + esc(o.low2) + '</span></div><div>' + esc(o.hint) + '</div></div>' +
      '<div class="pcs-bs' + (o.bs || '') + '"' + (o.bsAge != null ? ' style="animation-delay:-' + o.bsAge + 'ms"' : '') + '>' + o.btns + '</div></div>' + (o.frame ? '<div class="pcs-frame' + (o.flash ? ' flash' : '') + '"></div>' : '') + '</div>';
  }
  // Les animations sont des fonctions du temps : la maquette redessine tout à chaque relevé, elles
  // reprennent donc où elles en étaient. 25 images par seconde, seulement tant qu'un écran en a une.
  const pcRnd = (seed) => () => { seed = (seed * 9301 + 49297) % 233280; return seed / 233280; };
  let pcAir = null, pcStars = null, pcHalos = null, pcFxOn = false, pcFxLast = 0;
  const PC_STARS = [587, 67, 828, 79, 672, 80, 727, 69, 456, 71, 772, 88, 539, 110, 574, 59, 735, 91, 659, 55, 599, 93, 484, 94, 553, 84, 838, 58, 680, 47, 413, 94, 844, 89, 513, 83, 568, 95, 553, 52, 499, 86, 405, 61,
    619, 83, 537, 77, 641, 57, 550, 66, 429, 84, 798, 65, 526, 103, 651, 92, 439, 55, 461, 89, 720, 47, 706, 68, 578, 84, 806, 101, 527, 89, 734, 50, 522, 53, 682, 69, 412, 79, 815, 87, 646, 106, 558, 111];
  const PC_LIGHTS = [502, 253, 14, 482, 258, 14, 460, 264, 14, 436, 272, 13, 211, 265, 12, 203, 254, 10, 186, 322, 12, 473, 331, 13];
  function pcHalo(rgb) {
    const c = document.createElement('canvas'); c.width = c.height = 64;
    const g = c.getContext('2d'), d = g.createRadialGradient(32, 32, 0, 32, 32, 32);
    [[0, 1], [0.22, 0.55], [0.55, 0.14], [1, 0]].forEach(([p, a]) => d.addColorStop(p, 'rgba(' + rgb + ',' + a + ')'));
    g.fillStyle = d; g.fillRect(0, 0, 64, 64);
    return c;
  }
  function pcFxDraw(cv, t) {
    const g = cv.getContext('2d'), [kind, trend, f] = cv.getAttribute('data-fx').split(':'), W = cv.width, H = cv.height, sin = Math.sin;
    if (!pcHalos) pcHalos = { cold: pcHalo('150,195,255'), coldV: pcHalo('225,240,255'), hot: pcHalo('249,130,40'), hotV: pcHalo('255,200,130'), lamp: pcHalo('255,176,84'), star: pcHalo('214,228,255'), blue: pcHalo('70,150,255'), white: pcHalo('225,238,255') };
    g.globalCompositeOperation = 'source-over'; g.globalAlpha = 1; g.clearRect(0, 0, W, H); g.globalCompositeOperation = 'lighter';
    const glow = (h, x, y, rx, ry, a) => { g.globalAlpha = clamp(a, 0, 1); g.drawImage(h, x - rx, y - ry, rx * 2, ry * 2); };
    if (kind === 'air') {
      if (!pcAir) { const r = pcRnd(130); pcAir = Array.from({ length: 240 }, () => ({ x: 0.22 + 0.8 * r(), y: r(), z: Math.pow(r(), 1.6), p: r() * 6.28, v: r() })); }
      const hot = trend === 'heat', k = +f, n = Math.round(240 * (0.35 + 0.65 * k)), way = (hot ? -1 : 1) * (0.35 + 0.65 * k) * (trend === 'hold' ? 0.35 : 1);
      for (let i = 0; i < n; i++) {
        const b = pcAir[i], y = ((b.y + way * (0.018 + 0.075 * b.z) * t + 0.08) % 1.16 + 1.16) % 1.16 - 0.08;
        const x = b.x + 0.012 * sin(t * (0.35 + 0.4 * b.v) + b.p) + (hot ? 0.006 * sin(t * 1.4 + b.p * 2) : 0);
        const a = (0.22 + 0.6 * b.z) * clamp(Math.min(y + 0.08, 1.08 - y) / 0.22, 0, 1) * (hot ? 0.7 + 0.3 * sin(t * (2 + 2 * b.v) + b.p) : 0.85 + 0.15 * sin(t * 0.8 + b.p)) * (0.5 + 0.5 * k) * (0.12 + 0.88 * clamp((x - 0.3) / 0.3, 0, 1));
        if (a < 0.02) continue;
        const q = (5 + 30 * b.z * b.z + 8 * b.v) * 0.94 * W / 1200 / 2;
        glow(hot ? (b.v > 0.82 ? pcHalos.hotV : pcHalos.hot) : (b.v > 0.82 ? pcHalos.coldV : pcHalos.cold), x * W, y * H, q, q, a);
      }
      return;
    }
    // Lanterne et feux : en coordonnées de la photo (870 × 580).
    const camp = kind === 'night', k = camp ? Math.max(PC_PHOTO.w / 870, PC_PHOTO.h / (580 - PC_CAMP_TOP)) : Math.max(PC_PHOTO.w / 870, PC_PHOTO.h / 580);
    const ox = PC_PHOTO.x + PC_SHIFT[camp ? 'camp' : 'watch'] + (PC_PHOTO.w - 870 * k) / 2, oy = camp ? -PC_CAMP_TOP * k : (PC_PHOTO.h - 580 * k) / 2;
    const on = (h, x, y, rx, ry, a) => glow(h, ox + x * k, oy + y * k, rx * k, ry * k, a);
    if (camp) {
      if (!pcStars) { const r = pcRnd(194); pcStars = Array.from({ length: PC_STARS.length / 2 * 3 }, r); }
      const fl = clamp(0.62 + 0.2 * sin(t * 1.9) + 0.12 * sin(t * 4.7 + 1.3) + 0.1 * sin(t * 9.1 + 0.4) * sin(t * 0.8), 0.15, 1);
      on(pcHalos.lamp, 150, 352, 112, 86, 0.52 * fl); on(pcHalos.lamp, 150 + sin(t * 5), 347, 20, 24, 0.95 * fl); on(pcHalos.lamp, 205, 408, 130, 30, 0.3 * fl);
      for (let i = 0; i < PC_STARS.length / 2; i++) {
        const e = pcStars[i * 3], tw = 0.5 + 0.5 * sin(t * (0.7 + 1.6 * pcStars[i * 3 + 2]) + pcStars[i * 3 + 1] * 6.28), q = (3.1 + 5.1 * e) * (0.8 + 0.3 * tw);
        on(pcHalos.star, PC_STARS[i * 2], PC_STARS[i * 2 + 1], q, q, (0.12 + 0.88 * tw * tw) * (0.45 + 0.55 * e));
      }
      return;
    }
    // Surveillance : trois ondes au sol, devant la voiture, et ses feux qui respirent.
    g.lineCap = 'butt';
    for (let w = 0; w < 3; w++) {
      const p = (t / 4.5 + w / 3) % 1, rx = 300 + 190 * p, ry = 50 + 52 * p, force = Math.min(1, p * 5) * (1 - p) * 0.85;
      for (let i = 0; i < 41; i++) {
        const a = force * clamp(Math.min(i, 40 - i) / 8.5, 0, 1);
        if (a < 0.02) continue;
        const a1 = (8 + 4 * i) * Math.PI / 180, a2 = a1 + 4 * Math.PI / 180;
        [[7, 0.22, '#3D8BFF'], [1.8, 1, '#6FB4FF']].forEach(([lw, al, col]) => {
          g.globalAlpha = a * al; g.strokeStyle = col; g.lineWidth = lw * k; g.beginPath();
          g.moveTo(ox + (462 + rx * Math.cos(a1)) * k, oy + (402 + ry * sin(a1)) * k); g.lineTo(ox + (462 + rx * Math.cos(a2)) * k, oy + (402 + ry * sin(a2)) * k); g.stroke();
        });
      }
    }
    const br = 0.5 + 0.5 * sin(t * 2 * Math.PI / 4.5 - Math.PI / 2), fl = 0.1 + 0.9 * br * br;
    for (let i = 0; i < PC_LIGHTS.length; i += 3) on(pcHalos.white, PC_LIGHTS[i], PC_LIGHTS[i + 1], PC_LIGHTS[i + 2] * 1.7, PC_LIGHTS[i + 2] * 1.1, 0.72 * fl);
    on(pcHalos.blue, 470, 268, 112, 54, 0.55 * fl); on(pcHalos.blue, 206, 262, 56, 44, 0.46 * fl); on(pcHalos.blue, 300, 452, 250, 26, 0.2 * fl);
  }
  /** Dessine tout de suite (le canevas vient d'être recréé), puis à 25 images par seconde. */
  function pcFxStart() {
    const still = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    const draw = () => { const l = document.querySelectorAll('canvas.pcs-fx'); l.forEach((c) => pcFxDraw(c, still ? 6 : performance.now() / 1000)); return l.length > 0; };
    draw();
    if (still || pcFxOn) return;
    pcFxOn = true;
    const loop = (now) => {
      if (now - pcFxLast >= 39) { pcFxLast = now; if (!draw()) { pcFxOn = false; return; } }
      requestAnimationFrame(loop);
    };
    requestAnimationFrame(loop);
  }
  /** Puissance tirée de la batterie pendant le Garde-voiture (#210) : lissée, arrondie à 10 W. */
  function pcPowerNum() {
    const pc = state.pc; if (!pc) return 0;
    const r = pc.req, on = !pcClimOff(r) && pc.plan.some(([a, b]) => pc.min >= a && pc.min < b), t = r.camping ? r.camp.temp : r.temp, f = r.camping ? r.camp.fan : r.fan;
    return Math.round(((on ? 900 + Math.abs(t - car().outside) * 90 + f * 55 : 0) + (r.surv ? 210 : 170) + Math.sin(Date.now() / 7000) * 25) / 10) * 10;
  }
  const pcW = (w) => (Math.round(w / 10) * 10).toLocaleString(appLang() === 'en' ? 'en-GB' : appLang()) + ' W';
  function pcPowerW() { return state.pc ? pcW(pcPowerNum()) : ''; }
  /** Batterie pendant le programme, une décimale : le niveau du curseur moins ce que le programme a tiré (64 kWh). */
  function pcSoc() { const pc = state.pc, c = car(); return pc && pc.soc0 != null ? Math.max(0, c.soc - pc.wh / 640) : c.soc; }
  const pcNum = (v, d) => v.toLocaleString(appLang() === 'en' ? 'en-GB' : appLang(), { minimumFractionDigits: d, maximumFractionDigits: d });
  const pcKwh = (wh) => { const k = wh / 1000; return pcNum(k, k < 0.1 ? 2 : k < 100 ? 1 : 0) + ' kWh'; };
  /** Événement de l'application caméra (DashcamEvents.label) : « Personne · côté gauche · ~2 m · 22:14 ». */
  const PC_EV = { impact: 'keeper_event_impact', person: 'keeper_event_person', vehicle: 'keeper_event_vehicle', movement: 'keeper_event_movement' };
  const pcEvLabel = (e, time) => [S(PC_EV[e.type]), e.level ? S('keeper_event_level_' + e.level) : S('keeper_event_side_' + e.side), e.dist ? S('keeper_event_distance', e.dist) : null, time ? pcClock(e.at) : null].filter(Boolean).join(' · ');
  const pcEvColor = (t) => t === 'impact' ? 'red' : t === 'person' ? 'orange' : 'yellow';
  /** L'application caméra signale un événement (dock du véhicule virtuel) : surveillance et camping seulement. */
  function pcEvent(type) {
    const pc = state.pc;
    if (!pc || pc.phase !== 'live' || !(pc.req.surv || pc.req.camping)) return false;
    const e = { type, at: Math.floor(pc.started + pc.min), side: type === 'impact' ? null : type === 'person' ? 'left' : 'rear', dist: type === 'person' ? 1 : type === 'vehicle' ? 5 : null, level: type === 'impact' ? 'high' : null, t: Date.now() };
    pc.events.push(e);
    // Alerte dissuasive (variante B) : choc, ou personne à 2 m au plus, en surveillance, 30 s au plus.
    if (pc.req.surv && pc.req.deter && (type === 'impact' || (type === 'person' && e.dist <= 2))) pc.alert = { e, until: Date.now() + 30000 };
    pc.wake = Date.now(); commit(); return true;
  }
  // ── Petits composants HTML ────────────────────────────────────────────────
  /**
   * Interrupteur 2.7.0 (SegmentSwitch) : « Non | Oui » en segments au lieu d'un Switch ; le
   * segment allumé dit l'état et chaque moitié choisit sa valeur.
   */
  function sw(on, a, disabled, x) {
    return '<button type="button" class="sw' + (on ? ' on' : '') + '" role="switch" aria-checked="' + (on ? 'true' : 'false') + '" data-a="' + a + '"' + (x ? ' data-x="' + x + '"' : '') + (disabled ? ' disabled' : '') + '>' +
      '<span class="n" data-segment="false">' + esc(S('segment_no')) + '</span><span class="y" data-segment="true">' + esc(S('segment_yes')) + '</span></button>';
  }
  /** Pictogrammes Tabler (MIT) du menu et des pastilles : ic_nav_* et ic_rail_* de l'application. */
  const ICONS = {
    nav_automation: 'M7,8h10a2,2 0,0 1,2 2v7a2,2 0,0 1,-2 2h-10a2,2 0,0 1,-2 -2v-7a2,2 0,0 1,2 -2z M12,8v-3 M2.5,12.5v3 M21.5,12.5v3 M8.5,11.5h2v2h-2z M13.5,11.5h2v2h-2z M10,16.5h4 M11,4a1,1 0,1 0,2 0a1,1 0,1 0,-2 0',
    nav_profiles: 'M3,12a9,9 0,1 0,18 0a9,9 0,1 0,-18 0 M9,10a3,3 0,1 0,6 0a3,3 0,1 0,-6 0 M6.168,18.849a4,4 0,0 1,3.832 -2.849h4a4,4 0,0 1,3.834 2.855',
    nav_settings: 'M10.325,4.317c0.426,-1.756 2.924,-1.756 3.35,0a1.724,1.724 0,0 0,2.573 1.066c1.543,-0.94 3.31,0.826 2.37,2.37a1.724,1.724 0,0 0,1.065 2.572c1.756,0.426 1.756,2.924 0,3.35a1.724,1.724 0,0 0,-1.066 2.573c0.94,1.543 -0.826,3.31 -2.37,2.37a1.724,1.724 0,0 0,-2.572 1.065c-0.426,1.756 -2.924,1.756 -3.35,0a1.724,1.724 0,0 0,-2.573 -1.066c-1.543,0.94 -3.31,-0.826 -2.37,-2.37a1.724,1.724 0,0 0,-1.065 -2.572c-1.756,-0.426 -1.756,-2.924 0,-3.35a1.724,1.724 0,0 0,1.066 -2.573c-0.94,-1.543 0.826,-3.31 2.37,-2.37c1,0.608 2.296,0.07 2.572,-1.065z M9,12a3,3 0,1 0,6 0a3,3 0,0 0,-6 0',
    nav_shortcuts: 'M3,12l3,0 M12,3l0,3 M7.8,7.8l-2.2,-2.2 M16.2,7.8l2.2,-2.2 M7.8,16.2l-2.2,2.2 M12,12l9,3l-4,2l-2,4l-3,-9',
    nav_stats: 'M3,13a1,1 0,0 1,1 -1h4a1,1 0,0 1,1 1v6a1,1 0,0 1,-1 1h-4a1,1 0,0 1,-1 -1z M15,9a1,1 0,0 1,1 -1h4a1,1 0,0 1,1 1v10a1,1 0,0 1,-1 1h-4a1,1 0,0 1,-1 -1z M9,5a1,1 0,0 1,1 -1h4a1,1 0,0 1,1 1v14a1,1 0,0 1,-1 1h-4a1,1 0,0 1,-1 -1z M4,20h14',
    adjustments: 'M4,10a2,2 0,1 0,4 0a2,2 0,0 0,-4 0 M6,4v4 M6,12v8 M10,16a2,2 0,1 0,4 0a2,2 0,0 0,-4 0 M12,4v10 M12,18v2 M16,7a2,2 0,1 0,4 0a2,2 0,0 0,-4 0 M18,4v1 M18,9v11',
    armchair: 'M5,11a2,2 0,0 1,2 2v2h10v-2a2,2 0,1 1,4 0v4a2,2 0,0 1,-2 2h-14a2,2 0,0 1,-2 -2v-4a2,2 0,0 1,2 -2z M5,11v-5a3,3 0,0 1,3 -3h8a3,3 0,0 1,3 3v5 M6,19v2 M18,19v2',
    bolt: 'M13,3v7h6l-8,11v-7h-6l8,-11',
    branch: 'M5,18a2,2 0,1 0,4 0a2,2 0,1 0,-4 0 M5,6a2,2 0,1 0,4 0a2,2 0,1 0,-4 0 M15,6a2,2 0,1 0,4 0a2,2 0,1 0,-4 0 M7,8v8 M9,18h6a2,2 0,0 0,2 -2v-5 M14,14l3,-3l3,3',
    chart: 'M3,13a1,1 0,0 1,1 -1h4a1,1 0,0 1,1 1v6a1,1 0,0 1,-1 1h-4a1,1 0,0 1,-1 -1z M15,9a1,1 0,0 1,1 -1h4a1,1 0,0 1,1 1v10a1,1 0,0 1,-1 1h-4a1,1 0,0 1,-1 -1z M9,5a1,1 0,0 1,1 -1h4a1,1 0,0 1,1 1v14a1,1 0,0 1,-1 1h-4a1,1 0,0 1,-1 -1z M4,20h14',
    circle_dot: 'M12,12m-1,0a1,1 0,1 0,2 0a1,1 0,1 0,-2 0 M12,12m-9,0a9,9 0,1 0,18 0a9,9 0,1 0,-18 0',
    door_exit: 'M13,12v0.01 M3,21h18 M5,21v-16a2,2 0,0 1,2 -2h7.5 M17,13.5v7.5 M14,7h7 M18,4l3,3l-3,3',
    info: 'M12,12m-9,0a9,9 0,1 0,18 0a9,9 0,1 0,-18 0 M12,8h0.01 M11,12h1v4h1',
    keyboard: 'M4,6h16a2,2 0,0 1,2 2v8a2,2 0,0 1,-2 2h-16a2,2 0,0 1,-2 -2v-8a2,2 0,0 1,2 -2z M6,10v0.01 M10,10v0.01 M14,10v0.01 M18,10v0.01 M6,14v0.01 M18,14v0.01 M10,14h4',
    language: 'M4,5h7 M9,3v2c0,4.418 -2.239,8 -5,8 M5,9c0,2.144 2.952,3.908 6.7,4 M12,20l4,-9l4,9 M19.1,18h-6.2',
    list: 'M9,6h11 M9,12h11 M9,18h11 M5,6v0.01 M5,12v0.01 M5,18v0.01',
    music: 'M3,17a3,3 0,1 0,6 0a3,3 0,0 0,-6 0 M13,17a3,3 0,1 0,6 0a3,3 0,0 0,-6 0 M9,17v-13h10v13 M9,8h10',
    palette: 'M12,21a9,9 0,0 1,0 -18c4.97,0 9,3.582 9,8c0,1.06 -0.474,2.078 -1.318,2.828c-0.844,0.75 -1.989,1.172 -3.182,1.172h-2.5a2,2 0,0 0,-1 3.75a1.3,1.3 0,0 1,-1 2.25 M8.5,10.5m-1,0a1,1 0,1 0,2 0a1,1 0,1 0,-2 0 M12.5,7.5m-1,0a1,1 0,1 0,2 0a1,1 0,1 0,-2 0 M16.5,10.5m-1,0a1,1 0,1 0,2 0a1,1 0,1 0,-2 0',
    pedal: 'M8,4h8a2,2 0,0 1,2 2v12a2,2 0,0 1,-2 2h-8a2,2 0,0 1,-2 -2v-12a2,2 0,0 1,2 -2z M9,8h6 M9,12h6 M9,16h6',
    repeat: 'M4,12v-3a3,3 0,0 1,3 -3h13m-3,-3l3,3l-3,3 M20,12v3a3,3 0,0 1,-3 3h-13m3,3l-3,-3l3,-3',
    route: 'M3,19a2,2 0,1 0,4 0a2,2 0,0 0,-4 0 M19,7a2,2 0,1 0,0 -4a2,2 0,0 0,0 4z M11,19h5.5a3.5,3.5 0,0 0,0 -7h-8a3.5,3.5 0,0 1,0 -7h4.5',
    shield: 'M12,3a12,12 0,0 0,8.5 3a12,12 0,0 1,-8.5 15a12,12 0,0 1,-8.5 -15a12,12 0,0 0,8.5 -3 M9,12l2,2l4,-4',
    steering: 'M12,12m-9,0a9,9 0,1 0,18 0a9,9 0,1 0,-18 0 M12,12m-2,0a2,2 0,1 0,4 0a2,2 0,1 0,-4 0 M12,14v7 M10,12l-6.75,-2 M14,12l6.75,-2',
    sun: 'M12,12m-4,0a4,4 0,1 0,8 0a4,4 0,1 0,-8 0 M3,12h1 M12,3v1 M20,12h1 M12,20v1 M5.6,5.6l0.7,0.7 M18.4,5.6l-0.7,0.7 M17.7,17.7l0.7,0.7 M6.3,17.7l-0.7,0.7',
    temperature: 'M10,13.5a4,4 0,1 0,4 0v-8.5a2,2 0,0 0,-4 0v8.5 M10,9h4',
    users: 'M9,7m-4,0a4,4 0,1 0,8 0a4,4 0,1 0,-8 0 M3,21v-2a4,4 0,0 1,4 -4h4a4,4 0,0 1,4 4v2 M16,3.13a4,4 0,0 1,0 7.75 M21,21v-2a4,4 0,0 0,-3 -3.85',
    wand: 'M6,21l15,-15l-3,-3l-15,15l3,3 M15,6l3,3 M9,3a2,2 0,0 0,2 2a2,2 0,0 0,-2 2a2,2 0,0 0,-2 -2a2,2 0,0 0,2 -2 M19,13a2,2 0,0 0,2 2a2,2 0,0 0,-2 2a2,2 0,0 0,-2 -2a2,2 0,0 0,2 -2',    overlay_preclim: 'M12,3a12,12 0,0 0,8.5 3a12,12 0,0 1,-8.5 15a12,12 0,0 1,-8.5 -15a12,12 0,0 0,8.5 -3 M11,11a1,1 0,1 0,2 0a1,1 0,1 0,-2 0 M12,12v2.5',
    cat_adjust: 'M4,10a2,2 0,1 0,4 0a2,2 0,0 0,-4 0 M6,4v4 M6,12v8 M10,16a2,2 0,1 0,4 0a2,2 0,0 0,-4 0 M12,4v10 M12,18v2 M16,7a2,2 0,1 0,4 0a2,2 0,0 0,-4 0 M18,4v1 M18,9v11'
  };
  ICONS.preclim = ICONS.shield;
  ICONS.mode_eco = 'M5,21c0.5,-4.5 2.5,-8 7,-10 M9,18c6.218,0 10.5,-3.288 11,-12v-2h-4.014c-9,0 -11.986,4 -12,9c0,1 0,3 2,5h3z';
  ICONS.mode_normal = 'M7,17m-2,0a2,2 0,1 0,4 0a2,2 0,1 0,-4 0 M17,17m-2,0a2,2 0,1 0,4 0a2,2 0,1 0,-4 0 M5,17h-2v-6l2,-5h9l4,5h1a2,2 0,0 1,2 2v4h-2m-4,0h-6m-6,-6h15m-6,0v-5';
  ICONS.mode_sport = 'M12,12c2,-2.96 0,-7 -1,-8c0,3.038 -1.773,4.741 -3,6c-1.226,1.26 -2,3.24 -2,5a6,6 0,1 0,12 0c0,-1.532 -1.056,-3.94 -2,-5c-1.786,3 -2.791,3 -4,2z';
  ICONS.mode_snow = 'M10,4l2,1l2,-1 M12,2v6.5l3,1.72 M17.928,6.268l0.134,2.232l1.866,1.232 M20.66,7l-5.629,3.25l0.01,3.458 M19.928,14.268l-1.866,1.232l-0.134,2.232 M20.66,17l-5.629,-3.25l-2.99,1.738 M14,20l-2,-1l-2,1 M12,22v-6.5l-3,-1.72 M6.072,17.732l-0.134,-2.232l-1.866,-1.232 M3.34,17l5.629,-3.25l-0.01,-3.458 M4.072,9.732l1.866,-1.232l0.134,-2.232 M3.34,7l5.629,3.25l2.99,-1.738';
  ICONS.mode_custom = 'M14,6m-2,0a2,2 0,1 0,4 0a2,2 0,1 0,-4 0 M4,6h8 M16,6h4 M8,12m-2,0a2,2 0,1 0,4 0a2,2 0,1 0,-4 0 M4,12h2 M10,12h10 M17,18m-2,0a2,2 0,1 0,4 0a2,2 0,1 0,-4 0 M4,18h11 M19,18h1';
  const ico = (k) => (ICONS[k] ? '<svg class="ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="' + ICONS[k] + '"/></svg>' : '');
  /** Côté du menu (NavSide) : Auto suit le volant lu sur la voiture simulée (à gauche par défaut). */
  function navRight() { const v = state.settings.navSide || 'auto'; return v === 'right' || (v === 'auto' && state.car.rhd); }
  function range(id, min, max, val, disabled, cls, step) {
    const p = max > min ? ((val - min) / (max - min)) * 100 : 0;
    return '<input type="range" class="a-slider ' + (cls || '') + '" min="' + min + '" max="' + max + '" step="' + (step || 1) + '" value="' + val + '" data-c="' + id + '" style="--p:' + p + '%"' + (disabled ? ' disabled' : '') + '>';
  }
  /** Barre des couleurs de la consommation : les poignées gardent 5 Wh/km d'écart, les tranches et les chiffres suivent. */
  function ccBarLive(t) {
    const bar = t.closest('.cc-bar'); if (!bar) return;
    const lo = bar.querySelector('[data-c=ccLow]'), hi = bar.querySelector('[data-c=ccHigh]');
    // La barre va de 0 à 400 Wh/km, les seuils de 50 à 400 (ConsumptionColors.MIN / MAX).
    if (+lo.value < 50) lo.value = 50;
    if (t === lo && +lo.value > +hi.value - 5) lo.value = +hi.value - 5;
    if (t === hi && +hi.value < +lo.value + 5) hi.value = +lo.value + 5;
    bar.style.setProperty('--l', (+lo.value / 4).toFixed(2) + '%'); bar.style.setProperty('--h', (+hi.value / 4).toFixed(2) + '%');
    bar.querySelector('[data-cc=l]').textContent = ccTxt(+lo.value); bar.querySelector('[data-cc=h]').textContent = ccTxt(+hi.value);
  }
  /** Libellé affiché à côté d'un curseur pendant le glissement. */
  function outText(id, v) {
    if (String(id).startsWith('sndVol')) return S('sound_row_volume', v);
    switch (id) {
      case 'pcLock': return S('preclim_value_seconds', +v);
      case 'pcSoc': return S('preclim_value_percent', +v);
      case 'flSize': return +v <= 3 ? S('floating_size_small') : Math.abs(v - 50) <= 3 ? S('floating_size_medium') : +v >= 97 ? S('floating_size_large') : S('floating_size_value', +v);
      case 'flOpacity': return S('floating_opacity_value', Math.round(+v / 5) * 5);
      case 'flWidthV': return S('floating_width_value', Math.round(+v / 10) * 10);
      case 'flText': return S('floating_text_value', +v);
      case 'flBarSize': case 'flBarGap': return S('floating_width_value', +v);
      case 'climTemp': return tempTxt(+v, car().clim, (t) => t + '°');
      case 'pkBri': return v + '%';
      case 'hvTemp': case 'rtTgtHot': case 'rtTgtCold': return S('profile_hvac_temp_value', v);
      case 'rtThrHot': return '\u2265 ' + v + ' °C';
      case 'rtThrCold': return '\u2264 ' + v + ' °C';
      case 'waSpeed': return v + ' km/h';
      case 'waTime': return v + ' min';
      case 'waDelay': case 'popupDelay': return v + ' s';
      case 'volShow': return (+v).toLocaleString(clLoc(), { maximumFractionDigits: 1 }) + ' s';
      case 'clusterRefresh': case 'clusterAnim': return fmtS(+v * 100) + ' s';
      case 'waBeepVol': case 'batThr': case 'briDay': case 'briNight': return v + ' %';
      case 'bhMin': return S('batheat_auto_minutes_value', v);
      case 'winCourse': return S('win_cal_seconds', fmtS(+v * 1000));
      case 'winPulse': return S('win_cal_seconds', fmtS(Math.round(+v * 10) * 100));
      default: return String(v);
    }
  }
  const fmtS = (ms) => (ms / 1000).toFixed(1).replace('.', appLang() === 'en' ? '.' : ',');
  // Icônes de l'app (res/drawable/ic_air_*.xml) : Google Material Symbols car_fan_mid_left,
  // car_fan_low_left, windshield_defrost_front et windshield_defrost_rear (Apache License 2.0).
  const AIR_PATH = {
    face: 'M320,240Q287,240 263.5,216.5Q240,193 240,160Q240,127 263.5,103.5Q287,80 320,80Q353,80 376.5,103.5Q400,127 400,160Q400,193 376.5,216.5Q353,240 320,240ZM731,880L615,680L366,680Q337,680 314.5,662Q292,644 287,616L244,401Q235,353 265.5,316.5Q296,280 344,280Q378,280 405,302Q432,324 442,359L500,560L592,560Q614,560 632.5,570.5Q651,581 662,600L800,840L731,880ZM680,440L520,280L680,120L736,176L673,240L840,240L840,320L673,320L737,384L680,440ZM223,880Q196,880 175,863.5Q154,847 146,821L50,448Q45,431 43,415.5Q41,400 41,386Q41,359 47.5,332Q54,305 67,279Q76,261 92.5,250.5Q109,240 129,240Q152,240 169,257Q186,274 186,297Q186,308 182,318Q178,328 170,336Q151,355 147,381.5Q143,408 155,434L175,476Q208,547 224.5,613.5Q241,680 241,743L241,787Q261,773 280,766.5Q299,760 317,760L521,760Q555,760 578.5,783.5Q602,807 602,840L602,880L223,880Z',
    feet: 'M320,240Q287,240 263.5,216.5Q240,193 240,160Q240,127 263.5,103.5Q287,80 320,80Q353,80 376.5,103.5Q400,127 400,160Q400,193 376.5,216.5Q353,240 320,240ZM731,880L615,680L366,680Q337,680 314.5,662Q292,644 287,616L244,401Q235,353 265.5,316.5Q296,280 344,280Q378,280 405,302Q432,324 442,359L500,560L592,560Q614,560 632.5,570.5Q651,581 662,600L800,840L731,880ZM680,440L520,280L576,224L640,287L640,120L720,120L720,287L784,223L840,280L680,440ZM223,880Q196,880 175,863.5Q154,847 146,821L50,448Q45,431 43,415.5Q41,400 41,386Q41,359 47.5,332Q54,305 67,279Q76,261 92.5,250.5Q109,240 129,240Q152,240 169,257Q186,274 186,297Q186,308 182,318Q178,328 170,336Q151,355 147,381.5Q143,408 155,434L175,476Q208,547 224.5,613.5Q241,680 241,743L241,787Q261,773 280,766.5Q299,760 317,760L521,760Q555,760 578.5,783.5Q602,807 602,840L602,880L223,880Z',
    ws: 'M480,160Q580,160 688.5,176Q797,192 926,227L839,688L761,673L834,286Q730,262 644,251Q558,240 480,240Q402,240 316,251Q230,262 126,286L199,673L121,688L34,227Q163,192 271.5,176Q380,160 480,160ZM681,822L615,778L628,757Q634,748 637,738.5Q640,729 640,718Q640,704 635,691Q630,678 620,668Q599,647 587.5,619.5Q576,592 576,562Q576,539 582.5,518Q589,497 601,478L614,458L681,502L667,523Q661,532 658.5,541.5Q656,551 656,562Q656,576 661,589Q666,602 676,612Q697,633 708.5,660.5Q720,688 720,718Q720,741 713.5,762Q707,783 695,802L681,822ZM513,822L447,778L460,757Q466,748 469,738.5Q472,729 472,718Q472,704 467,691Q462,678 452,668Q431,647 419.5,619.5Q408,592 408,562Q408,539 414.5,518Q421,497 433,478L446,458L513,502L499,523Q493,532 490.5,541.5Q488,551 488,562Q488,576 493,589Q498,602 508,612Q529,633 540.5,660.5Q552,688 552,718Q552,741 545.5,762Q539,783 527,802L513,822ZM346,822L279,778L293,757Q299,748 302,738.5Q305,729 305,718Q305,704 299.5,691Q294,678 284,668Q263,647 251.5,619.5Q240,592 240,562Q240,539 246,518Q252,497 265,478L279,458L346,502L332,523Q326,531 323,541Q320,551 320,562Q320,576 325,589Q330,602 340,612Q361,633 372.5,660.5Q384,688 384,718Q384,741 377.5,762Q371,783 359,802L346,822Z',
    rear: 'M760,720L760,640L800,640Q800,640 800,640Q800,640 800,640L800,240Q800,240 800,240Q800,240 800,240L160,240Q160,240 160,240Q160,240 160,240L160,640Q160,640 160,640Q160,640 160,640L200,640L200,720L160,720Q127,720 103.5,696.5Q80,673 80,640L80,240Q80,207 103.5,183.5Q127,160 160,160L800,160Q833,160 856.5,183.5Q880,207 880,240L880,640Q880,673 856.5,696.5Q833,720 800,720L760,720ZM681,822L615,778L628,757Q634,748 637,738.5Q640,729 640,718Q640,704 635,691Q630,678 620,668Q599,647 587.5,619.5Q576,592 576,562Q576,539 582.5,518Q589,497 601,478L614,458L681,502L667,523Q661,532 658.5,541.5Q656,551 656,562Q656,576 661,589Q666,602 676,612Q697,633 708.5,660.5Q720,688 720,718Q720,741 713.5,762Q707,783 695,802L681,822ZM513,822L447,778L460,757Q466,748 469,738.5Q472,729 472,718Q472,704 467,691Q462,678 452,668Q431,647 419.5,619.5Q408,592 408,562Q408,539 414.5,518Q421,497 433,478L446,458L513,502L499,523Q493,532 490.5,541.5Q488,551 488,562Q488,576 493,589Q498,602 508,612Q529,633 540.5,660.5Q552,688 552,718Q552,741 545.5,762Q539,783 527,802L513,822ZM346,822L279,778L293,757Q299,748 302,738.5Q305,729 305,718Q305,704 299.5,691Q294,678 284,668Q263,647 251.5,619.5Q240,592 240,562Q240,539 246,518Q252,497 265,478L279,458L346,502L332,523Q326,531 323,541Q320,551 320,562Q320,576 325,589Q330,602 340,612Q361,633 372.5,660.5Q384,688 384,718Q384,741 377.5,762Q371,783 359,802L346,822Z',
  };
  const airSvg = (k) => '<svg class="air-ico" viewBox="0 0 960 960" fill="currentColor" aria-hidden="true"><path d="' + AIR_PATH[k] + '"/></svg>';
  const AIR_ICON = { face: airSvg('face'), feet: airSvg('feet'), ws: airSvg('ws'), rear: airSvg('rear') };
  // Pictogrammes des pop-ups et fenêtres « modernes » : tracés repris tels quels des drawables de
  // l'application (res/drawable/ic_hvac_*.xml, ic_overlay_*.xml, ic_dialog_*.xml, ic_heat_level_*.xml),
  // par le script qui a servi à écrire ce bloc. Blancs dans l'application, ils prennent ici la couleur du texte.
  const VOL_UP = 'M3,9v6h4l5,5L12,4L7,9L3,9zM10,8.83v6.34L7.83,13L5,13v-2h2.83L10,8.83zM16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02zM14,3.23v2.06c2.89,0.86 5,3.54 5,6.71s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77 0,-4.28 -2.99,-7.86 -7,-8.77z';
  const VOL_OFF = 'M4.34,2.93L2.93,4.34 7.29,8.7 7,9L3,9v6h4l5,5v-6.59l4.18,4.18c-0.65,0.49 -1.38,0.88 -2.18,1.11v2.06c1.34,-0.3 2.57,-0.92 3.61,-1.75l2.05,2.05 1.41,-1.41L4.34,2.93zM10,15.17L7.83,13L5,13v-2h2.83l0.88,-0.88L10,11.41v3.76zM19,12c0,0.82 -0.15,1.61 -0.41,2.34l1.53,1.53c0.56,-1.17 0.88,-2.48 0.88,-3.87 0,-4.28 -2.99,-7.86 -7,-8.77v2.06c2.89,0.86 5,3.54 5,6.71zM12,4l-1.88,1.88L12,7.76zM16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v1.79l2.48,2.48c0.01,-0.08 0.02,-0.16 0.02,-0.24z';
  const STAR = 'M12,17.27L18.18,21l-1.64,-7.03L22,9.24l-7.19,-0.61L12,2L9.19,8.63L2,9.24l5.46,4.73L5.82,21L12,17.27z', STAR_O = 'M22,9.24l-7.19,-0.62L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21 12,17.27 18.18,21l-1.63,-7.03L22,9.24zM12,15.4l-3.76,2.27 1,-4.28 -3.32,-2.88 4.38,-0.38L12,6.1l1.71,4.04 4.38,0.38 -3.32,2.88 1,4.28L12,15.4z';
  const MW = {
    fan: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M12,12c0,-3 2.5,-5.5 5.5,-5.5S23,9 23,12H12zM12,12c0,3 -2.5,5.5 -5.5,5.5S1,15 1,12h11zM12,12c-3,0 -5.5,-2.5 -5.5,-5.5S9,1 12,1v11zM12,12c3,0 5.5,2.5 5.5,5.5S15,23 12,23V12z" fill="currentColor"/></svg>',
    close: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z" fill="currentColor"/></svg>',
    minus: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M6,12 H18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    plus: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M6,12 H18 M12,6 V18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    ac: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M22,11h-4.17l3.24,-3.24 -1.41,-1.42L15,11h-2V9l4.66,-4.66 -1.42,-1.41L13,6.17V2h-2v4.17L7.76,2.93 6.34,4.34 11,9v2H9L4.34,6.34 2.93,7.76 6.17,11H2v2h4.17l-3.24,3.24 1.41,1.42L9,13h2v2l-4.66,4.66 1.42,1.41L11,17.83V22h2v-4.17l3.24,3.24 1.42,-1.41L13,15v-2h2l4.66,4.66 1.41,-1.42L17.83,13H22z" fill="currentColor"/></svg>',
    target: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M12,7c-2.76,0 -5,2.24 -5,5s2.24,5 5,5 5,-2.24 5,-5 -2.24,-5 -5,-5zM12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8z" fill="currentColor"/></svg>',
    loopInner: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M5.2,17.5 H2.8 V13.2 C2.8,12.3 3.4,11.8 4.2,11.6 L6.6,11 L8.8,7.6 C9.2,6.9 9.9,6.5 10.7,6.5 H14.9 C15.7,6.5 16.4,6.9 16.9,7.5 L19.4,10.9 L20.4,11.3 C20.9,11.5 21.2,12 21.2,12.6 V17.5 H19 M15.4,17.5 H8.8 M5.2,17.5 a1.8,1.8 0 1,0 3.6,0 a1.8,1.8 0 1,0 -3.6,0 M15.4,17.5 a1.8,1.8 0 1,0 3.6,0 a1.8,1.8 0 1,0 -3.6,0" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"/><path d="M14.6,9.6 H11.6 C10.4,9.6 9.6,10.5 9.6,11.6 C9.6,12.7 10.4,13.6 11.6,13.6 H14 M12.6,11.9 L14.3,13.6 L12.6,15.3" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    loopOutside: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M5.2,17.5 H2.8 V13.2 C2.8,12.3 3.4,11.8 4.2,11.6 L6.6,11 L8.8,7.6 C9.2,6.9 9.9,6.5 10.7,6.5 H14.9 C15.7,6.5 16.4,6.9 16.9,7.5 L19.4,10.9 L20.4,11.3 C20.9,11.5 21.2,12 21.2,12.6 V17.5 H19 M15.4,17.5 H8.8 M5.2,17.5 a1.8,1.8 0 1,0 3.6,0 a1.8,1.8 0 1,0 -3.6,0 M15.4,17.5 a1.8,1.8 0 1,0 3.6,0 a1.8,1.8 0 1,0 -3.6,0" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"/><path d="M0.8,14.2 H12.6 M10.4,12 L12.6,14.2 L10.4,16.4" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    loopAuto: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M5.2,17.5 H2.8 V13.2 C2.8,12.3 3.4,11.8 4.2,11.6 L6.6,11 L8.8,7.6 C9.2,6.9 9.9,6.5 10.7,6.5 H14.9 C15.7,6.5 16.4,6.9 16.9,7.5 L19.4,10.9 L20.4,11.3 C20.9,11.5 21.2,12 21.2,12.6 V17.5 H19 M15.4,17.5 H8.8 M5.2,17.5 a1.8,1.8 0 1,0 3.6,0 a1.8,1.8 0 1,0 -3.6,0 M15.4,17.5 a1.8,1.8 0 1,0 3.6,0 a1.8,1.8 0 1,0 -3.6,0" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"/><path d="M9.9,15.2 L12.3,9.2 L14.7,15.2 M10.8,13.1 H13.8" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    heat1: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M5,14h3v5h-3z" fill="currentColor"/><path d="M10.5,10h3v9h-3z" fill="currentColor" opacity="0.3"/><path d="M16,6h3v13h-3z" fill="currentColor" opacity="0.3"/></svg>',
    heat2: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M5,14h3v5h-3z" fill="currentColor"/><path d="M10.5,10h3v9h-3z" fill="currentColor"/><path d="M16,6h3v13h-3z" fill="currentColor" opacity="0.3"/></svg>',
    heat3: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M5,14h3v5h-3z" fill="currentColor"/><path d="M10.5,10h3v9h-3z" fill="currentColor"/><path d="M16,6h3v13h-3z" fill="currentColor"/></svg>',
    stickV: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M12,4.5 V19.5 M8.5,8 L12,4.5 L15.5,8 M8.5,16 L12,19.5 L15.5,16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    stickH: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M4.5,12 H19.5 M8,8.5 L4.5,12 L8,15.5 M16,8.5 L19.5,12 L16,15.5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    stickClick: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M7,6 H17 a3,3 0 0 1 3,3 V15 a3,3 0 0 1 -3,3 H7 a3,3 0 0 1 -3,-3 V9 a3,3 0 0 1 3,-3 z" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/><path d="M9,12 a3,3 0 1,0 6,0 a3,3 0 1,0 -6,0z" fill="currentColor"/></svg>',
    stickMove: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M12,3.5 V20.5 M3.5,12 H20.5 M9.5,6 L12,3.5 L14.5,6 M9.5,18 L12,20.5 L14.5,18 M6,9.5 L3.5,12 L6,14.5 M18,9.5 L20.5,12 L18,14.5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    profiles: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M3,12 a9,9 0 1,0 18,0 a9,9 0 1,0 -18,0 M9.8,12 a2.2,2.2 0 1,0 4.4,0 a2.2,2.2 0 1,0 -4.4,0 M3.4,10.6 H9.9 M14.1,10.6 H20.6 M12,14.2 V21" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    brightness: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M8,12 a4,4 0 1,0 8,0 a4,4 0 1,0 -8,0 M12,2.5 V5 M12,19 V21.5 M2.5,12 H5 M19,12 H21.5 M5.3,5.3 L7,7 M17,17 L18.7,18.7 M5.3,18.7 L7,17 M17,7 L18.7,5.3" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    open: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M10,5 H6 a1,1 0 0 0 -1,1 V18 a1,1 0 0 0 1,1 H18 a1,1 0 0 0 1,-1 V14 M13.5,5 H19 V10.5 M19,5 L11,13" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    keeper: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M12,3 a12,12 0 0 0 8.5,3 a12,12 0 0 1 -8.5,15 a12,12 0 0 1 -8.5,-15 a12,12 0 0 0 8.5,-3 M11,11 a1,1 0 1 0 2,0 a1,1 0 1 0 -2,0 M12,12 v2.5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    key: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M16.555,3.843l3.602,3.602a2.877,2.877 0,0 1,0 4.069l-2.643,2.643a2.877,2.877 0,0 1,-4.069 0l-0.301,-0.301l-6.558,6.558a2,2 0,0 1,-1.239 0.578l-0.175,0.008h-1.172a1,1 0,0 1,-0.993 -0.883l-0.007,-0.117v-1.172a2,2 0,0 1,0.467 -1.284l0.119,-0.13l0.414,-0.414h2v-2h2v-2l2.144,-2.144l-0.301,-0.301a2.877,2.877 0,0 1,0 -4.069l2.643,-2.643a2.877,2.877 0,0 1,4.069 0z M15,9h0.01" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    handle: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M8,13V4.5a1.5,1.5 0,0 1,3 0V12 M11,11.5v-2a1.5,1.5 0,1 1,3 0V12 M14,10.5a1.5,1.5 0,0 1,3 0V12 M17,11.5a1.5,1.5 0,0 1,3 0V16a6,6 0,0 1,-6 6h-2h0.208a6,6 0,0 1,-5.012 -2.7l-0.196,-0.3c-0.312,-0.479 -1.407,-2.388 -3.286,-5.728a1.5,1.5 0,0 1,0.536 -2.022a1.867,1.867 0,0 1,2.28 0.28L8,13" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    phone: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M8,3h8a2,2 0,0 1,2 2v14a2,2 0,0 1,-2 2h-8a2,2 0,0 1,-2 -2v-14a2,2 0,0 1,2 -2z M11,4h2 M12,17v0.01" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    power: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M12,3.5 V11.5 M7.4,6.7 a7,7 0 1,0 9.2,0" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    temperature: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M14,14.8 V5 a2,2 0 0 0 -4,0 V14.8 a4,4 0 1 0 4,0 z M12,9 V17" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    battery: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M4,8 H18 a1,1 0 0 1 1,1 V15 a1,1 0 0 1 -1,1 H4 a1,1 0 0 1 -1,-1 V9 a1,1 0 0 1 1,-1 z M21.5,10.5 V13.5 M6,11 V13" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    update: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M12,4 V15 M7.5,10.5 L12,15 L16.5,10.5 M5,19.5 H19" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    arrow: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M5,12 H19 M13,6 L19,12 L13,18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    park: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M3,12 a9,9 0 1,0 18,0 a9,9 0 1,0 -18,0 M10,16.5 V7.5 H13 a2.5,2.5 0 0 1 0,5 H10" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    restore: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M4,12 a8,8 0 1,0 2.6,-5.9 M4,4.5 V8.5 H8 M12,8 V12.5 L15,14.5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    question: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M3,12 a9,9 0 1,0 18,0 a9,9 0 1,0 -18,0 M9.6,9.4 a2.5,2.5 0 1,1 3.6,2.3 c-0.8,0.5 -1.2,1 -1.2,2 M12,16.9 V17.1" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    warning: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M12,4.5 L21,19.5 H3 Z M12,10.5 V14.5 M12,17 V17.2" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    trash: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M5,7 H19 M10,7 V5 H14 V7 M7,7 L8,19 H16 L17,7 M10.5,10.5 V16 M13.5,10.5 V16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    swap: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M5,9 H18 M14.5,5.5 L18,9 L14.5,12.5 M19,15 H6 M9.5,11.5 L6,15 L9.5,18.5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    language: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M3,12 a9,9 0 1,0 18,0 a9,9 0 1,0 -18,0 M3,12 H21 M12,3 c-3,3 -3,15 0,18 M12,3 c3,3 3,15 0,18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    list: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M8,7 H20 M8,12 H20 M8,17 H20 M4,7 V7.1 M4,12 V12.1 M4,17 V17.1" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    edit: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M4,20 H8 L19,9 L15,5 L4,16 Z M13,7 L17,11" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    plug: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M9,3 V8 M15,3 V8 M6,8 H18 V12 a6,6 0 0 1 -12,0 Z M12,18 V21" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    bug: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M8,9 a4,4 0 0 1 8,0 V15 a4,4 0 0 1 -8,0 Z M4,12 H8 M16,12 H20 M5,7 L8,9 M19,7 L16,9 M5,18 L8,16 M19,18 L16,16 M12,11 V19" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    info: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M3,12 a9,9 0 1,0 18,0 a9,9 0 1,0 -18,0 M12,11 V16.5 M12,7.8 V8" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    bolt: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M13,2.5 L5.5,13.5 H11 L10,21.5 L18.5,10 H13 Z" fill="currentColor"/></svg>',
    lock: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M6.5,10.5 H17.5 V20 H6.5 Z M8.5,10.5 V7.5 a3.5,3.5 0 0 1 7,0 V10.5" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round"/></svg>',
    // Feuille (ECO), patte (mode chien), caméra (surveillance), note (sons) : Material Icons, Apache License 2.0.
    eco: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M6.05,8.05c-2.73,2.73 -2.73,7.15 -0.02,9.88c1.47,-3.4 4.09,-6.24 7.36,-7.93c-2.77,2.34 -4.71,5.61 -5.39,9.32c2.6,1.23 5.8,0.78 7.95,-1.37C19.43,14.47 20,4 20,4S9.53,4.57 6.05,8.05z" fill="currentColor"/></svg>',
    tent: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M11,14l4,6h6l-9,-16l-9,16h6l4,-6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    paw: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><circle cx="4.5" cy="9.5" r="2.5" fill="currentColor"/><circle cx="9" cy="5.5" r="2.5" fill="currentColor"/><circle cx="15" cy="5.5" r="2.5" fill="currentColor"/><circle cx="19.5" cy="9.5" r="2.5" fill="currentColor"/><path d="M17.34,14.86c-0.87,-1.02 -1.6,-1.89 -2.48,-2.91c-0.46,-0.54 -1.05,-1.08 -1.75,-1.32c-0.11,-0.04 -0.22,-0.07 -0.33,-0.09c-0.25,-0.04 -0.52,-0.04 -0.78,-0.04s-0.53,0 -0.79,0.05c-0.11,0.02 -0.22,0.05 -0.33,0.09c-0.7,0.24 -1.28,0.78 -1.75,1.32c-0.87,1.02 -1.6,1.89 -2.48,2.91c-1.31,1.31 -2.92,2.76 -2.62,4.79c0.29,1.02 1.02,2.03 2.33,2.32c0.73,0.15 3.06,-0.44 5.54,-0.44h0.18c2.48,0 4.81,0.58 5.54,0.44c1.31,-0.29 2.04,-1.31 2.33,-2.32c0.31,-2.04 -1.3,-3.49 -2.61,-4.8z" fill="currentColor"/></svg>',
    tune: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M3,17v2h6v-2H3zM3,5v2h10V5H3zM13,21v-2h8v-2h-8v-2h-2v6h2zM7,9v2H3v2h4v2h2V9H7zM21,13v-2H11v2h10zM15,9h2V7h4V5h-4V3h-2v6z" fill="currentColor"/></svg>',
    gear: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94c0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.8,11.69 4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.47 -0.12,-0.61L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6s3.6,1.62 3.6,3.6S13.98,15.6 12,15.6z" fill="currentColor"/></svg>',
    cam: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M17,10.5V7c0,-0.55 -0.45,-1 -1,-1H4c-0.55,0 -1,0.45 -1,1v10c0,0.55 0.45,1 1,1h12c0.55,0 1,-0.45 1,-1v-3.5l4,4v-11l-4,4z" fill="currentColor"/></svg>',
    music: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M12,3v10.55c-0.59,-0.34 -1.27,-0.55 -2,-0.55c-2.21,0 -4,1.79 -4,4s1.79,4 4,4s4,-1.79 4,-4V7h4V3h-6z" fill="currentColor"/></svg>',
    download: '<svg class="mw-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M12,4 V15 M7.5,10.5 L12,15 L16.5,10.5 M5,19.5 H19" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>'
  };
  // Volant chauffant du pop-up HVAC (res/drawable/ic_steering_wheel_heat.xml) : Google Material
  // Symbols steering_wheel_heat (Apache License 2.0).
  const HEAT_WHEEL = '<svg class="heat-ico" viewBox="0 0 960 960" fill="currentColor" aria-hidden="true"><path d="M881,382L815,338L828,317Q834,308 837,298.5Q840,289 840,278Q840,264 835,251Q830,238 820,228Q799,207 787.5,179.5Q776,152 776,122Q776,99 782.5,78Q789,57 801,38L814,18L881,62L867,83Q861,92 858.5,101.5Q856,111 856,122Q856,136 861,149Q866,162 876,172Q897,193 908.5,220.5Q920,248 920,278Q920,301 913.5,322Q907,343 895,362L881,382ZM713,382L647,338L660,317Q666,308 669,298.5Q672,289 672,278Q672,264 667,251Q662,238 652,228Q631,207 619.5,179.5Q608,152 608,122Q608,99 614.5,78Q621,57 633,38L646,18L713,62L699,83Q693,92 690.5,101.5Q688,111 688,122Q688,136 693,149Q698,162 708,172Q729,193 740.5,220.5Q752,248 752,278Q752,301 745.5,322Q739,343 727,362L713,382ZM520,797Q629,783 706,706Q783,629 797,520L640,520L520,670L520,797ZM546,382L479,338L493,317Q499,308 502,298.5Q505,289 505,278Q505,264 499.5,251Q494,238 484,228Q463,207 451.5,179.5Q440,152 440,122Q440,99 446,78Q452,57 465,38L479,18L546,62L532,83Q526,91 523,101Q520,111 520,122Q520,136 525,149Q530,162 540,172Q561,193 572.5,220.5Q584,248 584,278Q584,301 577.5,322Q571,343 559,362L546,382ZM163,520Q177,629 254,706Q331,783 440,797L440,670L320,520L163,520ZM163,440L878,440Q879,450 879.5,460Q880,470 880,480Q880,563 848.5,636Q817,709 763,763Q709,817 636,848.5Q563,880 480,880Q397,880 324,848.5Q251,817 197,763Q143,709 111.5,636Q80,563 80,480Q80,345 159,240.5Q238,136 360,98L360,184Q281,216 227.5,283.5Q174,351 163,440Z"/></svg>';
  // Pastille du mode de conduite d'un profil : une teinte par mode, la même partout où un profil est
  // montré (OverlayKit.pastilleMode). Sans la catégorie Conduite le profil n'écrit pas de mode : la
  // pastille garde sa place, vide, pour que les noms restent alignés.
  const MODE_PILL = { ECO: ['--dash-eco', '--hvac-on-eco'], NORMAL: ['--dash-accent', '--hvac-on-accent'], SPORT: ['--dash-danger', '--text-active'],
                      SNOW: ['--mode-snow', '--mode-on-snow'], CUSTOM: ['--dash-warn', '--hvac-on-heat'] };
  function modePill(p) {
    if (!catOn(p, 'drive')) return '<span class="mw-pill" style="visibility:hidden">–</span>';
    const m = MODE_PILL[p.driveMode] || MODE_PILL.NORMAL;
    return '<span class="mw-pill" style="background:var(' + m[0] + ');color:var(' + m[1] + ')">' + esc(DRIVE_LABEL[p.driveMode] || p.driveMode) + '</span>';
  }
  /** Icône d'une application dans la grille de choix : la maquette n'a pas les vraies, une pastille à l'initiale en tient lieu. */
  function appIcon(name) {
    let h = 0;
    for (let i = 0; i < name.length; i++) h = (h * 31 + name.charCodeAt(i)) % 360;
    return '<span class="mw-appico" style="background:hsl(' + h + ' 45% 42%)">' + esc(name.charAt(0)) + '</span>';
  }
  // Correction d'un tarif aux boutons − / + (PriceStepper) : quatre pas de dix en dix, calés sur
  // l'ordre de grandeur du prix — du millième à l'unité en euros.
  function priceSteps(ref) {
    const e = ref > 0 ? Math.floor(Math.log10(ref)) : 0, f = Math.max(0.001, Math.pow(10, e - 3));
    return [0, 1, 2, 3].map((i) => f * Math.pow(10, i));
  }
  const priceMove = (v, step, dir) => clamp(Math.round((v + dir * step) * 1000) / 1000, 0, 100000);
  /** Heure après un appui sur − ou + (ChargeTimes.step) : minutes de cinq en cinq, chaque compteur tourne sur lui-même. */
  function timeStep(t, part, dir) {
    if (part === 'h') return [(t[0] + dir + 24) % 24, t[1]];
    const cran = Math.floor(t[1] / 5);
    return [t[0], ((dir > 0 ? cran + 1 : t[1] % 5 === 0 ? cran - 1 : cran) * 5 + 60) % 60];
  }
  // Tout fermer / Tout ouvrir (res/drawable/ic_window_all_*.xml) : Material Symbols keyboard_double_arrow_up/down.
  const WIN_PATH = {
    allUp: 'M296,736L240,680L480,440L720,680L664,736L480,553L296,736ZM296,496L240,440L480,200L720,440L664,496L480,313L296,496Z',
    allDown: 'M480,760L240,520L296,464L480,647L664,464L720,520L480,760ZM480,520L240,280L296,224L480,407L664,224L720,280L480,520Z',
  };
  const winSvg = (k) => '<svg class="win-ico" viewBox="0 0 960 960" fill="currentColor" aria-hidden="true"><path d="' + WIN_PATH[k] + '"/></svg>';
  function paintRange(t) {
    const min = +t.min, max = +t.max, v = +t.value;
    t.style.setProperty('--p', (max > min ? ((v - min) / (max - min)) * 100 : 0) + '%');
  }
  function keyName(code) {
    const k = { 17: 'wheel_key_star_left', 286: 'wheel_key_star_right', 18: 'wheel_key_star_right', 297: 'wheel_key_joy_up', 298: 'wheel_key_joy_down',
      299: 'wheel_key_joy_left', 300: 'wheel_key_joy_right', 301: 'wheel_key_joy_center' }[code];
    if (k) return S(k);
    return S('adv_sc_key_unknown', code);
  }
  function qrBox(asset, label, url, size) {
    const src = new URL('qr-' + asset + '.png', SIM_ASSETS);
    return '<a class="mw-qr" href="' + esc(url) + '" target="_blank" rel="noopener"><img src="' + esc(src.href) + '" width="' + size + '" height="' + size + '" alt=""><span>' + esc(label) + '</span></a>';
  }
  function diagSample() {
    const g = gen();
    return [
      '── ' + L('Rapport de diagnostic (exemple)', 'Diagnostic report (example)') + ' ──',
      'app=' + APP_VERSION + '  firmware=' + g + (state.forced ? ' (forcé)' : ''),
      'MG4_GATE   sécurité=' + (state.settings.gate ? 'ON max=' + state.settings.gateMax + ' km/h' : 'OFF') + '  vitesse=' + state.car.speed + ' km/h',
      'MG4_API    API externe=' + (state.settings.api ? 'activée' : 'désactivée'),
      'MG4_VOL    volume média=' + state.car.volume + '/' + state.car.volMax,
      'MG4_TEMP   temp. extérieure=' + state.car.outside + ' °C',
      'MG4_DOOR   DIAG porte avant G=' + (state.car.doors.L ? 'ouverte' : 'fermée') + ' D=' + (state.car.doors.R ? 'ouverte' : 'fermée'),
      'MG4_SAFE   ESC=' + onOff(state.car.esc) + ' DMS=' + onOff(state.car.dms) + ' sensibilité=' + state.car.dmsSen,
      'MG4_THEME  source jour/nuit : launcher (' + appTheme() + ')',
      '…'
    ].join('\n');
  }

  // ══════════════════════════════════════════════════════════════════════════
  //  Véhicule virtuel (dock) : capteurs, contact, volant
  // ══════════════════════════════════════════════════════════════════════════
  function setDoor(side, open) {
    const c = car(), d = state.door;
    c.doors[side] = open;
    if (open && caps().doorSensor) { soundFire('door'); ruleEvent('door'); }
    if (!open && caps().doorSensor && !c.doors.L && !c.doors.R) ruleEvent('door_close');
    if (!caps().doorSensor || !d.on || garage()) return commit();
    if (open && d[side]) hud(L('Porte ouverte : ', 'Door open: ') + doorDrop());
    else if (!open && !c.doors.L && !c.doors.R) { const m = doorRestore(); if (m) hud(L('Portes fermées : ', 'Doors closed: ') + m); }
    commit();
  }
  /**
   * Connexion / déconnexion d'un téléphone. Comme MG4ControlService (ACTION_ACL_CONNECTED), la
   * connexion est seulement mémorisée : le profil associé ne s'applique qu'au démarrage de
   * l'infodivertissement ou au passage en READY, si le téléphone est alors connecté.
   */
  function toggleBt(mac) {
    const list = state.bt.connected;
    const i = list.indexOf(mac);
    if (i >= 0) { list.splice(i, 1); return commit(); }
    list.push(mac);
    const p = state.profiles.find((x) => x.bt === mac);
    if (p) hud(L('Téléphone connecté : « ', 'Phone connected: “') + p.name + L(' » s\'appliquera au prochain passage en READY', '” will apply at the next switch to READY'));
    commit();
  }
  function setFirmware(fw) {
    state.fw = fw; state.forced = null; state.fwDismissed = false;
    if (fw === 'SWI132' && car().elkLast === ELK.EMERGENCY) { car().elkLast = ELK.ALERT; if (car().elkMode === ELK.EMERGENCY) car().elkMode = ELK.ALERT; }
    try { localStorage.setItem(LS_KEY, fw); } catch (e) { /* ignoré */ }
    instances.forEach((i) => { if (i.ui.screen === 'closed') i.ui.screen = 'dashboard'; if (i.ui.screen === 'audio' && !caps().door) i.ui.screen = 'dashboard'; });
    commit();
  }
  function reset() {
    for (const id of rActive.keys()) rStop(id);
    rActive.clear();
    rLastRun.clear();
    Object.keys(rSeen).forEach((key) => delete rSeen[key]);
    rMinute = null;
    const fw = state.fw;
    state = initialState(); state.fw = fw; clMirror();
    clearTimeout(cycleTimer); cycleTarget = null;
    clearInterval(chargeTimer); chargeTimer = null;
    clearInterval(pcTimer); pcTimer = null;
    instances.forEach((i) => { i.ui.overlay = null; i.ui.dialog = null; i.ui.edit = null; i.ui.regenDraft = null; i.ui.profileDraft = null; if (i.ui.screen === 'profileEdit') i.startEdit(state.profiles[0]); });
    commit();
  }

  const WHEEL_KEYS = [
    { code: 17, label: '★', cls: 'star-l', title: ['★ gauche (17)', '★ left (17)'] },
    { code: 297, label: '▲', cls: 'up', title: ['Joystick haut (297)', 'Joystick up (297)'] },
    { code: 299, label: '◀', cls: 'left', title: ['Joystick gauche (299)', 'Joystick left (299)'] },
    { code: 301, label: '●', cls: 'center', title: ['Joystick centre (301)', 'Joystick centre (301)'] },
    { code: 300, label: '▶', cls: 'right', title: ['Joystick droite (300)', 'Joystick right (300)'] },
    { code: 298, label: '▼', cls: 'down', title: ['Joystick bas (298)', 'Joystick down (298)'] },
    { code: 286, label: '★', cls: 'star-r', title: ['★ droite (286)', '★ right (286)'] }
  ];
  /** Boutons de volant réutilisables (dock, labo d'appui). */
  function wheelHtml(size) {
    return '<div class="wheel ' + (size || '') + '">' + WHEEL_KEYS.map((k) =>
      '<button type="button" class="wk wk-' + k.cls + '" data-key="' + k.code + '" aria-label="' + esc(L(k.title[0], k.title[1])) + '" title="' + esc(L(k.title[0], k.title[1])) + '">' + k.label + '</button>').join('') + '</div>';
  }
  function bindWheel(root) {
    const down = new Set();
    root.addEventListener('pointerdown', (e) => {
      const b = e.target.closest('[data-key]'); if (!b) return;
      e.preventDefault();
      const code = +b.getAttribute('data-key');
      if (down.has(code)) return;
      down.add(code); b.classList.add('pressed');
      try { b.setPointerCapture(e.pointerId); } catch (err) { /* ignoré */ }
      keyDown(code);
    });
    const up = (e) => {
      const b = e.target.closest('[data-key]'); if (!b) return;
      const code = +b.getAttribute('data-key');
      if (!down.has(code)) return;
      down.delete(code); b.classList.remove('pressed');
      keyUp(code);
    };
    root.addEventListener('pointerup', up);
    root.addEventListener('pointercancel', up);
    root.addEventListener('keydown', (e) => {
      const b = e.target.closest('[data-key]'); if (!b || (e.key !== 'Enter' && e.key !== ' ') || e.repeat) return;
      e.preventDefault(); const code = +b.getAttribute('data-key');
      if (down.has(code)) return; down.add(code); b.classList.add('pressed'); keyDown(code);
    });
    root.addEventListener('keyup', (e) => {
      const b = e.target.closest('[data-key]'); if (!b || (e.key !== 'Enter' && e.key !== ' ')) return;
      const code = +b.getAttribute('data-key'); if (!down.has(code)) return; down.delete(code); b.classList.remove('pressed'); keyUp(code);
    });
  }
  function describeKeyEvent(t, d) {
    const nm = keyName(d.code);
    const pl = { single: L('appui court', 'short press'), long: L('appui long', 'long press'), double: L('double appui', 'double press') };
    if (t === 'capture') return L('Touche enregistrée : ', 'Key recorded: ') + nm + ' (' + d.code + ')';
    if (t === 'cluster') return nm + L(' → écran conducteur : ', ' → driver display: ') + d.name;
    if (t === 'nav' && d.popup === 'hvac') return nm + L(' → réglage direct dans le pop-up HVAC (joystick)', ' → direct adjustment in the HVAC pop-up (joystick)');
    if (t === 'nav' && d.popup === 'confirm') return nm + L(' → choix OUI / NON dans le popup de confirmation (joystick)', ' → YES / NO choice in the confirmation popup (joystick)');
    if (t === 'nav') return nm + L(' → navigation dans le popup de profils (joystick)', ' → navigating the profile popup (joystick)');
    if (t === 'fire') {
      if (d.path === 'launcher' && state.joyCluster && JOYSTICK[d.code]) return nm + ', ' + pl[d.press] + L(' → joystick sur l’écran conducteur', ' → joystick on the driver display');
      if (d.path === 'launcher') return nm + ', ' + pl[d.press] + (garage() ? L(' → Mode Garage : touche rendue au launcher', ' → Garage mode: key returned to the launcher') : L(' → transmise au launcher d\'origine (non interceptée)', ' → passed to the stock launcher (not intercepted)'));
      if (d.path === 'replay') return nm + ', ' + pl[d.press] + L(' sans action MG4Control → rendu au système (fonction d\'origine)', ' with no MG4Control action → returned to the system (original function)');
      const src = (d.path === 'adv' ? L('raccourci avancé', 'advanced shortcut') : L('raccourci classique', 'classic shortcut')) +
        (d.path === 'adv' ? ' · ' + (d.scope ? L('profil « ', 'profile “') + ((state.profiles.find((p) => p.id === d.scope) || {}).name || '?') + L(' »', '”') : S('adv_sc_all_profiles')) : '');
      const act = d.action && d.action !== 'NONE' ? S(ACTION_KEY[d.action]) : L('aucune action (touche réclamée : rien ne se passe)', 'no action (claimed key: nothing happens)');
      return nm + ', ' + pl[d.press] + ' → ' + act + ' · ' + src;
    }
    return '';
  }

  function mountDock(el) {
    el.innerHTML =
      '<button class="dock-pill" type="button" aria-expanded="false"><span class="dock-car" aria-hidden="true">🚗</span><span class="dock-sum"></span><span class="dock-chev" aria-hidden="true">▴</span></button>' +
      '<div class="dock-panel" hidden>' +
      '<div class="dock-head"><strong data-l10n="dock-title"></strong><button type="button" class="dock-x" aria-label="' + L('Fermer', 'Close') + '">✕</button></div>' +
      '<div class="dock-grid">' +
      '<label class="dock-f"><span data-l10n="dock-fw"></span><select data-d="fw">' + FIRMWARES.map((f) => '<option value="' + f + '">' + f + '</option>').join('') + '</select></label>' +
      '<label class="dock-f"><span><span data-l10n="dock-speed"></span> <b data-o="speed"></b></span><input type="range" min="0" max="130" step="5" data-d="speed"></label>' +
      '<div class="dock-f"><span data-l10n="dock-gear"></span><div class="dock-row"><button type="button" class="dock-btn" data-d="park" data-v="P">P</button><button type="button" class="dock-btn" data-d="park" data-v="D">D</button></div></div>' +
      '<label class="dock-f"><span><span data-l10n="dock-temp"></span> <b data-o="temp"></b></span><input type="range" min="-15" max="45" step="1" data-d="temp"></label>' +
      '<label class="dock-f"><span><span data-l10n="dock-soc"></span> <b data-o="soc"></b></span><input type="range" min="5" max="100" step="1" data-d="soc"></label>' +
      '<label class="dock-f" data-graph-history><span data-l10n="dock-graph-history"></span><input type="range" min="0" max="100" step="0.2" data-d="graphHistory"><b data-o="graphHistory"></b></label>' +
      '<label class="dock-f"><span data-l10n="dock-front-app"></span><select data-d="frontApp">' + ['MG4Control', 'Android Auto', 'CarPlay', ...APPS, 'Track mode'].map((app) => '<option>' + esc(app) + '</option>').join('') + '</select></label>' +
      '<div class="dock-f"><span data-l10n="dock-lights"></span><div class="dock-row"><button type="button" class="dock-btn" data-d="lights"></button></div></div>' +
      '<div class="dock-f" data-hvac-panel><span data-l10n="dock-climate"></span><div class="dock-row"><button type="button" class="dock-btn" data-d="hvacPanel" data-l10n="dock-climate-button"></button></div></div>' +
      '<div class="dock-f"><span><span data-l10n="dock-charge"></span> <b data-o="charge"></b></span><div class="dock-row"><button type="button" class="dock-btn" data-chg="AC"></button><button type="button" class="dock-btn" data-chg="DC"></button></div></div>' +
      '<div class="dock-f"><span data-l10n="dock-bt"></span><div class="dock-row" data-o="bt"></div></div>' +
      '<div class="dock-f"><span data-l10n="dock-doors"></span><div class="dock-row"><button type="button" class="dock-btn" data-door="L"></button><button type="button" class="dock-btn" data-door="R"></button></div></div>' +
      '<div class="dock-f"><span data-l10n="dock-turn"></span><div class="dock-row"><button type="button" class="dock-btn" data-turn="LEFT">◀</button><button type="button" class="dock-btn" data-turn="HAZARD">⚠</button><button type="button" class="dock-btn" data-turn="RIGHT">▶</button></div></div>' +
      '<div class="dock-f"><span data-l10n="dock-tyres"></span><div class="dock-row"><button type="button" class="dock-btn" data-d="tyreLow"></button></div></div>' +
      // Application caméra qui envoie ses événements (Rivela 360) : seulement pendant une surveillance ou un camping.
      '<div class="dock-f"><span data-l10n="dock-cam-ev"></span><div class="dock-row"><button type="button" class="dock-btn" data-ev="impact"></button><button type="button" class="dock-btn" data-ev="person"></button><button type="button" class="dock-btn" data-ev="vehicle"></button></div></div>' +
      '<div class="dock-f"><span data-l10n="dock-media"></span><div class="dock-row dock-media"><b data-o="vol"></b><button type="button" class="dock-btn" data-d="navPrompt"></button></div></div>' +
      '<div class="dock-f"><span data-l10n="dock-active"></span><div class="dock-row dock-media"><b data-o="active"></b></div></div>' +
      '<label class="dock-f"><span>MG4Dash</span><select data-d="mg4Dash">' +
      '<option value="absent">' + L('Non installé', 'Not installed') + '</option><option value="outdated">' + L('Ancienne version', 'Older version') + '</option>' +
      '<option value="compatible">' + L('Version compatible', 'Compatible version') + '</option></select></label>' +
      '<label class="dock-f"><span>MG4Link</span><select data-d="mg4Link">' +
      '<option value="absent">' + L('Non installé', 'Not installed') + '</option><option value="outdated">' + L('Avant 2.3.1-beta16', 'Before 2.3.1-beta16') + '</option>' +
      '<option value="compatible">' + L('2.3.1-beta16 ou plus récent', '2.3.1-beta16 or later') + '</option></select></label>' +
      '<label class="dock-f"><span>' + L('Sièges et volant chauffants', 'Heated seats and wheel') + '</span><select data-d="heatEq">' +
      '<option value="none">' + L('Aucun', 'None') + '</option><option value="onoff">' + L('Sièges On/Off et volant', 'On/Off seats and wheel') + '</option>' +
      '<option value="full">' + L('Sièges 3 niveaux et volant', '3-level seats and wheel') + '</option><option value="seats">' + L('Sièges 3 niveaux seuls', '3-level seats only') + '</option></select></label>' +
      '<label class="dock-f"><span>' + L('Côté du volant', 'Steering wheel side') + '</span><select data-d="driverSide">' +
      '<option value="left">' + L('Gauche', 'Left') + '</option><option value="right">' + L('Droite', 'Right') + '</option></select></label>' +
      '</div>' +
      '<div class="dock-wheel"><span class="dock-lbl" data-l10n="dock-wheel"></span>' + wheelHtml('sm') + '</div>' +
      '<div class="dock-log" aria-live="polite"></div>' +
      '<div class="dock-actions"><button type="button" class="dock-btn primary" data-d="ignition"></button><button type="button" class="dock-btn" data-d="leave"></button><button type="button" class="dock-btn" data-d="lock"></button><button type="button" class="dock-btn" data-d="reset"></button></div>' +
      '</div>';
    const pill = el.querySelector('.dock-pill'), panel = el.querySelector('.dock-panel');
    const toggle = (open) => { panel.hidden = !open; pill.setAttribute('aria-expanded', open ? 'true' : 'false'); el.classList.toggle('open', open); };
    pill.addEventListener('click', () => toggle(panel.hidden));
    el.querySelector('.dock-x').addEventListener('click', () => toggle(false));
    const q = (s) => el.querySelector(s);
    q('[data-d=fw]').addEventListener('change', (e) => setFirmware(e.target.value));
    q('[data-d=mg4Dash]').addEventListener('change', (e) => { car().mg4Dash = e.target.value; commit(); });
    q('[data-d=mg4Link]').addEventListener('change', (e) => { car().mg4Link = e.target.value; clMirror(); commit(); });
    q('[data-d=heatEq]').addEventListener('change', (e) => {
      const c = car();
      c.heatEq[caps().a9 ? 'a9' : 'old'] = e.target.value;
      c.seatL = seatShown(c.seatL); c.seatR = seatShown(c.seatR);
      commit();
    });
    q('[data-d=driverSide]').addEventListener('change', (e) => { car().rhd = e.target.value === 'right'; commit(); });
    q('[data-d=speed]').addEventListener('input', (e) => {
      const c = car();
      // Rouler débranche la borne.
      if (c.charge && +e.target.value > 0) stopCharge();
      const was = c.speed;
      c.speed = +e.target.value; c.maxSpeed = Math.max(c.maxSpeed || 0, c.speed);
      if (c.speed > 0) c.inPark = false;
      if (was === 0 && c.speed > 0) soundFire('drive'); else if (was > 0 && c.speed === 0) soundFire('park');
      commit();
    });
    el.querySelectorAll('[data-d=park]').forEach((b) => b.addEventListener('click', () => {
      if (b.dataset.v === 'P' && car().speed > 0) return;
      car().inPark = b.dataset.v === 'P';
      commit();
    }));
    q('[data-d=temp]').addEventListener('input', (e) => { car().outside = +e.target.value; commit(); });
    q('[data-d=graphHistory]').addEventListener('input', (e) => { car().graphHistoryKm = +e.target.value; commit(); });
    q('[data-d=frontApp]').addEventListener('change', (e) => {
      car().projection = ['Android Auto', 'CarPlay'].includes(e.target.value) ? e.target.value : null;
      visitApp(e.target.value); clMirror(); commit();
    });
    // Batterie : franchir le seuil en roulant déclenche le profil, une fois par épisode.
    q('[data-d=soc]').addEventListener('input', (e) => { car().soc = +e.target.value; batteryAutomation(null); commit(); });
    q('[data-d=lights]').addEventListener('click', () => {
      const c = car(), b = state.auto.bri;
      c.lights = !c.lights;
      if (b.on && b.lights && b.follow && c.ready) autoBrightness();
      commit();
    });
    q('[data-d=hvacPanel]').addEventListener('click', () => {
      const sim = activeSim();
      if (!sim || !caps().replaceHvac) return;
      toggle(false);
      if (state.settings.hideHvacStartup && !garage() && !car().hvacStartupClosed) {
        car().hvacStartupClosed = true;
        sim.toast(L('Simulation · premier panneau HVAC fermé sans ouvrir de popup', 'Simulation · first HVAC panel closed without opening a pop-up'));
        commit();
      } else if (state.settings.hideHvacStartup && state.settings.replaceHvac && !garage()) sim.openHvacPopup();
      else sim.toast(L('Simulation · ouverture du panneau de climatisation d’origine', 'Simulation · opening the stock climate panel'));
    });
    q('[data-o=bt]').addEventListener('click', (e) => { const b = e.target.closest('[data-mac]'); if (b) toggleBt(b.getAttribute('data-mac')); });
    el.querySelectorAll('[data-turn]').forEach((b) => b.addEventListener('click', () => { const c = car(), v = b.getAttribute('data-turn'); c.turn = c.turn === v ? 'OFF' : v; commit(); }));
    el.querySelectorAll('[data-ev]').forEach((b) => b.addEventListener('click', () => {
      const t = b.getAttribute('data-ev');
      setLog(pcEvent(t) ? '📹 ' + L('Rivela 360 signale : ', 'Rivela 360 reports: ') + b.textContent + (t !== 'vehicle' && state.pc && state.pc.alert ? L(' → alerte dissuasive', ' → deterrent alert') : '')
        : '📹 ' + L('Lancez d’abord une surveillance ou un camping (Garde-voiture).', 'Start a surveillance or camping first (Car keeper).'));
    }));
    q('[data-d=tyreLow]').addEventListener('click', () => {
      const t = car().tyres;
      t.RL = t.RL[2] ? [248, 15, 0] : [196, 17, 3];
      setLog(t.RL[2] ? L('🛞 Pneu arrière gauche à 1,96 bar : la voiture envoie une alerte (code 3).', '🛞 Rear left tyre at 1.96 bar: the car sends an alert (code 3).') : L('🛞 Pneus regonflés.', '🛞 Tyres inflated.'));
      commit();
    });
    el.querySelectorAll('[data-chg]').forEach((b) => b.addEventListener('click', () => {
      const t = b.getAttribute('data-chg'), ch = car().charge;
      if (ch && ch.type === t) {
        stopCharge();
        setLog('🔌 ' + L('Borne débranchée', 'Charger unplugged') + (state.stats.enabled ? L(' : la charge entre dans les Statistiques.', ': the charge goes into Statistics.') : '.'));
        return;
      }
      startCharge(t);
      setLog('⚡ ' + (t === 'DC' ? L('Borne rapide branchée', 'Fast charger plugged in') : L('Wallbox branchée', 'Wallbox plugged in')) +
        (state.settings.chargePopup ? L(' : le pop-up de charge s\u2019ouvre.', ': the charging pop-up opens.') : L(' (pop-up de charge désactivé).', ' (charging pop-up off).')));
    }));
    el.querySelectorAll('[data-door]').forEach((b) => b.addEventListener('click', () => { const s = b.getAttribute('data-door'); setDoor(s, !car().doors[s]); }));
    q('[data-d=ignition]').addEventListener('click', () => {
      const tr = ignition();
      if (tr.length) setLog('⏻ ' + L('Démarrage : ', 'Start-up: ') + tr.join(' → '));
    });
    q('[data-d=leave]').addEventListener('click', () => {
      const tr = leaveCar();
      setLog('🚪 ' + (tr.length ? tr.join(' · ') : L('La voiture n\'est pas en READY.', 'The car is not in READY.')));
    });
    // Portes : déverrouiller arrête le Garde-voiture (« Bon retour »), la voiture reste allumée.
    q('[data-d=lock]').addEventListener('click', () => { const c = car(); c.locked = !c.locked; setLog(c.locked ? '🔒 ' + L('Portes verrouillées', 'Doors locked') : '🔓 ' + L('Portes déverrouillées', 'Doors unlocked')); commit(); });
    // Annonce de navigation : pendant qu'elle parle, Volume + / − règle sa voix et plus le média.
    q('[data-d=navPrompt]').addEventListener('click', () => { const c = car(); c.navPrompt = !c.navPrompt; setLog(c.navPrompt ? '🗣 ' + L('Annonce GPS en cours : les raccourcis Volume + / − règlent sa voix.', 'GPS prompt playing: the Volume + / − shortcuts set its voice.') : L('Annonce GPS terminée : les raccourcis Volume + / − règlent de nouveau le média.', 'GPS prompt over: the Volume + / − shortcuts set the media again.')); commit(); });
    q('[data-d=reset]').addEventListener('click', () => { reset(); setLog(L('Véhicule virtuel réinitialisé.', 'Virtual vehicle reset.')); });
    bindWheel(q('.dock-wheel'));
    const log = q('.dock-log');
    function setLog(t) { log.textContent = t; log.classList.remove('flash'); void log.offsetWidth; log.classList.add('flash'); }
    keyListeners.add((t, d) => { const s = describeKeyEvent(t, d); if (s) setLog(s); });
    function paint() {
      const c = car(), k = caps();
      const L10N = {
        'dock-title': L('Véhicule virtuel', 'Virtual vehicle'), 'dock-fw': 'Firmware', 'dock-speed': L('Vitesse', 'Speed'),
        'dock-gear': L('Position du levier', 'Gear selector'),
        'dock-temp': L('Temp. extérieure', 'Outside temp.'), 'dock-bt': L('Bluetooth connecté', 'Bluetooth connected'),
        'dock-doors': L('Portes avant', 'Front doors'), 'dock-media': L('Volume média', 'Media volume'), 'dock-wheel': L('Volant', 'Steering wheel'),
        'dock-active': L('Profil en cours (dernier appliqué)', 'Current profile (last applied)'),
        'dock-soc': L('Batterie', 'Battery'), 'dock-lights': L('Feux', 'Lights'), 'dock-charge': L('Borne de recharge', 'Charger'),
        'dock-climate': L('Climatisation', 'Climate'), 'dock-climate-button': L('Touche climatisation', 'Climate button'),
        'dock-turn': L('Clignotant', 'Turn signal'), 'dock-tyres': L('Pneus', 'Tyres'), 'dock-cam-ev': L('Caméra 360 (Rivela)', '360 camera (Rivela)'),
        'dock-graph-history': L('Historique du graphique', 'Graph history'), 'dock-front-app': L('Application au premier plan', 'Foreground app')
      };
      el.querySelectorAll('[data-l10n]').forEach((n) => { n.textContent = L10N[n.getAttribute('data-l10n')] || ''; });
      el.querySelectorAll('[data-turn]').forEach((b) => b.classList.toggle('on', c.turn === b.getAttribute('data-turn')));
      [['impact', L('Choc', 'Impact')], ['person', L('Personne à 1 m', 'Person at 1 m')], ['vehicle', L('Véhicule', 'Vehicle')]].forEach(([t, x]) => { q('[data-ev=' + t + ']').textContent = x; });
      q('[data-d=tyreLow]').textContent = c.tyres.RL[2] ? L('Regonfler', 'Inflate') : L('Pneu AR gauche bas', 'Low rear left tyre');
      q('.dock-sum').textContent = L('Véhicule virtuel', 'Virtual vehicle') + ' · ' + (state.fw === 'UNKNOWN' && state.forced ? 'UNKNOWN→' + state.forced : state.fw) + ' · ' + c.speed + ' km/h · ' + c.outside + ' °C';
      q('[data-d=fw]').value = state.fw;
      q('[data-hvac-panel]').hidden = !caps().replaceHvac;
      q('[data-d=mg4Dash]').value = c.mg4Dash;
      q('[data-d=mg4Link]').value = c.mg4Link || 'absent';
      q('[data-d=heatEq]').value = c.heatEq[k.a9 ? 'a9' : 'old'];
      q('[data-d=heatEq]').disabled = !k.known;
      // Des sièges sans niveaux : famille A9 seulement. SWI173 n'a jamais de volant chauffant.
      const wheel = state.fw !== 'SWI173', heatTxt = (v, t) => { q('[data-d=heatEq] [value=' + v + ']').textContent = t; };
      q('[data-d=heatEq] [value=onoff]').hidden = !k.a9;
      q('[data-d=heatEq] [value=seats]').hidden = !wheel;
      heatTxt('onoff', wheel ? L('Sièges On/Off et volant', 'On/Off seats and wheel') : L('Sièges On/Off', 'On/Off seats'));
      heatTxt('full', wheel ? L('Sièges 3 niveaux et volant', '3-level seats and wheel') : L('Sièges 3 niveaux', '3-level seats'));
      q('[data-d=driverSide]').value = c.rhd ? 'right' : 'left';
      q('[data-d=speed]').value = c.speed; q('[data-o=speed]').textContent = c.speed + ' km/h';
      el.querySelectorAll('[data-d=park]').forEach((b) => {
        const park = b.dataset.v === 'P';
        b.disabled = park && c.speed > 0;
        b.setAttribute('aria-pressed', String(park === c.inPark));
        b.classList.toggle('on', park === c.inPark);
      });
      q('[data-d=temp]').value = c.outside; q('[data-o=temp]').textContent = c.outside + ' °C';
      q('[data-d=soc]').value = c.soc; q('[data-o=soc]').textContent = c.soc + ' %';
      q('[data-graph-history]').hidden = !k.cluster;
      q('[data-d=graphHistory]').value = c.graphHistoryKm;
      q('[data-o=graphHistory]').textContent = c.graphHistoryKm.toLocaleString(appLang()) + ' km';
      q('[data-d=frontApp]').value = state.appTasks[0] !== 'MG4Control' ? state.appTasks[0] : c.projection || 'MG4Control';
      q('[data-d=soc]').disabled = !!c.charge;
      q('[data-d=lights]').textContent = c.lights ? L('Allumés', 'On') : L('Éteints', 'Off'); q('[data-d=lights]').classList.toggle('on', c.lights);
      const ch = c.charge;
      q('[data-o=charge]').textContent = ch ? (ch.done ? L('charge terminée', 'charge complete') : Math.round(ch.kw) + ' kW') : '';
      el.querySelectorAll('[data-chg]').forEach((b) => {
        const t = b.getAttribute('data-chg'), on = !!ch && ch.type === t;
        b.textContent = (on ? '⚡ ' : '') + (t === 'DC' ? L('Rapide DC', 'Fast DC') : 'AC 7 kW') + (on ? L(' · débrancher', ' · unplug') : '');
        b.classList.toggle('on', on);
      });
      q('[data-o=bt]').innerHTML = state.bt.devices.map((d) => '<button type="button" class="dock-btn' + (state.bt.connected.includes(d.mac) ? ' on bt' : '') + '" data-mac="' + d.mac + '">' + (state.bt.connected.includes(d.mac) ? '● ' : '○ ') + esc(d.name) + '</button>').join('');
      const ap = activeProfile();
      q('[data-o=active]').textContent = ap ? ap.name : L('aucun', 'none');
      q('[data-d=leave]').textContent = '🚪 ' + L('Quitter la voiture', 'Leave the car');
      q('[data-d=leave]').title = L('Sortie du mode READY : ceinture détachée et porte conducteur ouverte, ou extinction, voiture en P', 'Leaving READY: seat belt unfastened and driver door opened, or car switched off, in P');
      el.querySelectorAll('[data-door]').forEach((b) => {
        const s = b.getAttribute('data-door');
        b.textContent = (s === 'L' ? L('Gauche', 'Left') : L('Droite', 'Right')) + ' : ' + (c.doors[s] ? L('ouverte', 'open') : L('fermée', 'closed'));
        b.classList.toggle('on', c.doors[s]);
      });
      q('[data-o=vol]').textContent = S(AUDIO_LABEL[c.media.source] || 'audio_source_radio') + ' · ' + c.volume + ' / ' + c.volMax + (c.media.playing ? '  ▶ ' : '  ⏸ ') + L('piste ', 'track ') + c.media.track + (c.navPrompt ? L(' · voix GPS ', ' · GPS voice ') + c.navVol + ' / ' + c.volMax : '');
      q('[data-d=navPrompt]').textContent = '🗣 ' + L('Annonce GPS', 'GPS prompt'); q('[data-d=navPrompt]').classList.toggle('on', c.navPrompt);
      q('[data-d=ignition]').textContent = '⏻ ' + (!c.on ? L('Démarrer le véhicule', 'Start the vehicle') : c.ready ? L('Simuler un démarrage', 'Simulate a start-up') : L('Revenir en READY', 'Back to READY'));
      q('[data-d=reset]').textContent = L('Réinitialiser', 'Reset');
      q('[data-d=lock]').textContent = c.locked ? '🔓 ' + L('Déverrouiller', 'Unlock') : '🔒 ' + L('Verrouiller', 'Lock');
      q('[data-d=lock]').classList.toggle('on', c.locked);
      el.classList.toggle('moving', c.speed > 0);
      void k;
    }
    listeners.add(paint);
    paint();
    return { open: () => toggle(true), paint };
  }

  // ── Écran conducteur : aperçu du module (ClusterGauge + ClusterGaugeView) ──
  const clusterUnavailable = () => L('Écran conducteur : choisissez SWI133, SWI68, SWI165 ou SWI173 dans la maquette.',
    'Driver display: choose SWI133, SWI68, SWI165 or SWI173 in the mockup.');
  /** Bornes de ClusterGauge, les mêmes que l'app. */
  const CG = { STOP_KMH: 5, WH_KM_FULL: 3000, WH_KM_CURVE: 100, REGEN_FULL_KW: 60, STOPPED_FULL_KW: 20, POWER_FULL_KW: 320,
                POWER_CURVE_KW: 20, REGEN_CURVE_KW: 10, SMOOTHING: 0.5, DISCREET_ZERO: 0.3, DISCREET_TAU_MS: 2000 };
  /**
   * Graduations (ClusterGauge) : consommation en Wh/km, puissance et récupération en kW ; style
   * discret, les crans de la barre de puissance et ceux qui portent un chiffre (200 kW et 200 Wh/km
   * gardent leur trait seul, trop serrés sur l'échelle logarithmique).
   */
  const CG_TICKS = { cons: [0, 100, 200, 500, 1000, 3000], power: [20, 50, 100, 200, 320], regen: [10, 30, 60],
                     dPower: [-60, -20, 0, 20, 50, 100, 200, 320], dPowerLab: [-60, -20, 0, 20, 50, 100, 320], dConsLab: [0, 100, 500, 1000, 3000] };
  const part01 = (f) => clamp(f, 0, 1);
  function whPerKm(kw, kmh) { return kmh == null || kmh < CG.STOP_KMH || kw < 0 ? null : kw * 1000 / kmh; }
  /** Consommation NÉGATIVE en récupération (issue #158) : 25 kW à 60 km/h font −417 Wh/km ; rien sous 5 km/h. */
  function regenWhPerKm(kw, kmh) { return kmh == null || kmh < CG.STOP_KMH || kw >= 0 ? null : kw * 1000 / kmh; }
  /** Module A : Wh/km sur une échelle logarithmique jusqu'à 3 000, kW à l'arrêt et en récupération. */
  function gaugeConsumption(kw, kmh, mi) {
    if (kw < 0) return { fraction: part01(-kw / CG.REGEN_FULL_KW), regen: true, value: -kw, unit: 'KW_REGEN' };
    const wh = whPerKm(kw, kmh);
    if (wh == null) return { fraction: part01(kw / CG.STOPPED_FULL_KW), regen: false, value: kw, unit: 'KW_STOPPED' };
    // En miles, l'anneau se lit en Wh/mi : mêmes graduations, la valeur convertie.
    return { fraction: consFraction(wh * (mi ? MI_KM : 1)), regen: false, value: wh, unit: 'WH_PER_KM' };
  }
  const consFraction = (wh) => part01(Math.log(1 + Math.max(0, wh) / CG.WH_KM_CURVE) / Math.log(1 + CG.WH_KM_FULL / CG.WH_KM_CURVE));
  /** Échelle resserrée du module B (ClusterGauge.powerFraction / regenFraction, 2026-10-15). */
  const powerFraction = (kw, full) => part01(Math.log(1 + Math.max(0, kw) / CG.POWER_CURVE_KW) / Math.log(1 + (full || CG.POWER_FULL_KW) / CG.POWER_CURVE_KW));
  /** Graduations de la jauge (ClusterGauge.powerTicks) : 20/50/100/200 sous la fin, retirées trop près d'elle. */
  const powerTicks = (full) => [20, 50, 100, 200].filter((t) => t < full && 1 - powerFraction(t, full) >= 0.1).concat([full]);
  /** Style discret : les crans, et un chiffre seulement assez loin de la fin (discreetPowerLabels). */
  const dPowerTicks = (full) => [-60, -20, 0, 20, 50, 100, 200].filter((t) => t < full).concat([full]);
  const dPowerLabel = (k, full) => k <= 0 || k === full || 1 - powerFraction(k, full) >= 0.2;
  /** Chevaux par kW, comme les blocs d'information et la jauge de l'app (2026-11-12). */
  const CH_KW = 1.36;
  /** Graduations [position en kW, chiffre] en chevaux : des valeurs rondes, la fin de l'échelle convertie. */
  const powerTicksHp = (full) => [25, 50, 100, 200, 300].map((h) => h / CH_KW).filter((k) => k < full && 1 - powerFraction(k, full) >= 0.1)
    .map((k) => [k, Math.round(k * CH_KW)]).concat([[full, Math.round(full * CH_KW)]]);
  /** Barre discrète en chevaux : un chiffre trop près du précédent garde son trait seul (50 ch à côté de 25). */
  function dPowerTicksHp(full) {
    let last = -Infinity;
    return [[-80 / CH_KW, -80], [-25 / CH_KW, -25], [0, 0]].concat(powerTicksHp(full).map(([k, c]) => [k, k === full || 1 - powerFraction(k, full) >= 0.2 ? c : null]))
      .map(([k, c]) => { const x = discreetPowerFraction(k, full); if (c == null || (x - last < 0.11 && k !== full)) return [k, null]; last = x; return [k, c]; });
  }
  const regenFraction = (kw) => part01(Math.log(1 + Math.max(0, kw) / CG.REGEN_CURVE_KW) / Math.log(1 + CG.REGEN_FULL_KW / CG.REGEN_CURVE_KW));
  /** Module B : puissance signée, de −60 kW (récupération, à gauche) à 320 kW (à droite). */
  function gaugePower(kw, full) {
    if (kw < 0) return { fraction: -regenFraction(-kw), regen: true, value: kw, unit: 'KW' };
    return { fraction: powerFraction(kw, full), regen: false, value: kw, unit: 'KW' };
  }
  /** Style discret : la récupération occupe les 30 premiers % de la barre, mêmes échelles que les jauges. */
  const discreetPowerFraction = (kw, full) => (kw < 0 ? CG.DISCREET_ZERO * (1 - regenFraction(-kw)) : CG.DISCREET_ZERO + (1 - CG.DISCREET_ZERO) * powerFraction(kw, full));

  /** Couleurs du combiné : toujours sombres, quel que soit le thème de l'application. */
  const CL = { bg: '#0C0C0C', track: '#2A2A2E', text: '#FFFFFF', text2: '#B0B0B0', accent: '#38BDF8', warn: '#F59E0B', eco: '#22C55E',
               discret: '#8A8A90', cran: '#4A4A52', clair: '#D4D4D8' };
  const MODE_COL = { ECO: '#22C55E', NORMAL: '#38BDF8', SPORT: '#F43F5E', SNOW: '#A5B4FC', CUSTOM: '#F59E0B' };
  const clLoc = () => (appLang() === 'en' ? 'en-GB' : appLang());
  const cl1 = (v) => v.toLocaleString(clLoc(), { minimumFractionDigits: 1, maximumFractionDigits: 1 });
  /** Valeur absolue des kW, une décimale sous 10 seulement (ClusterGauge.formatKw). */
  const clKw = (v) => { const a = Math.abs(v); return a < 9.95 ? cl1(a) : String(Math.round(a)); };
  /** Consommation dans l'unité de la jauge (formatConsumption) : [chiffre, unité], « − » gardé en récupération. */
  function clCons(wh, unit, mi) {
    // Calculs en Wh/km ; en miles, tout le module passe en miles, sans jamais mélanger (labelFor).
    const sign = wh < 0 ? '−' : '', a = Math.abs(wh) * (mi ? MI_KM : 1), d = mi ? 'mi' : 'km';
    if (unit !== 'kwh') return [sign + Math.round(a), 'Wh/' + d];
    const k = a / 10;
    return [sign + (k < 99.95 ? cl1(k) : String(Math.round(k))), 'kWh/100 ' + d];
  }
  /** Moyenne du trajet dans SON unité (formatAverage) : km/kWh = 1 000 ÷ Wh/km ; un tiret sans moyenne. */
  function clAvg(wh, unit, mi) {
    if (wh == null) return ['–', null];
    if (unit === 'km') return wh > 0 ? [cl1(1000 / (wh * (mi ? MI_KM : 1))), mi ? 'mi/kWh' : 'km/kWh'] : ['–', null];
    return clCons(wh, unit, mi);
  }
  /** Libellé d'une graduation de consommation : « 1k » plutôt que 1000, ou des kWh/100 km. */
  const clTick = (w, unit) => (unit === 'kwh' ? String(Math.round(w / 10)) : w >= 1000 ? Math.round(w / 1000) + 'k' : String(w));
  const clDur = (min) => (min >= 60 ? S('cluster_duration_hm', Math.floor(min / 60), min % 60) : S('cluster_duration_min', min));
  /**
   * Pastille (ClusterGauge.pill) : le dernier profil appliqué, dans la couleur du mode de conduite
   * DU PROFIL (celle de la voiture s'il ne règle pas la conduite) ; le mode lu sur la voiture ; ou rien.
   */
  function clusterPill() {
    const choice = state.settings.clusterPill, mode = car().driveMode;
    if (choice === 'none') return null;
    if (choice === 'mode') return { text: (DRIVE_LABEL[mode] || mode).toUpperCase(), mode };
    const p = activeProfile(), name = p ? p.name.trim() : '';
    if (!name) return null;
    return { text: name.toLocaleUpperCase(appLang()), mode: catOn(p, 'drive') ? p.driveMode : mode };
  }

  function clArc(cx, cy, r, start, sweep, col, width) {
    if (Math.abs(sweep) < 0.5) return '';
    const p = (a) => (cx + r * Math.cos(a * Math.PI / 180)).toFixed(2) + ' ' + (cy + r * Math.sin(a * Math.PI / 180)).toFixed(2);
    return '<path d="M' + p(start) + 'A' + r + ' ' + r + ' 0 ' + (Math.abs(sweep) > 180 ? 1 : 0) + ' ' + (sweep > 0 ? 1 : 0) + ' ' + p(start + sweep) + '" fill="none" stroke="' + col + '" stroke-width="' + width + '" stroke-linecap="round"/>';
  }
  /** Un texte : sans graisse, un léger espacement (petit()) ; [ls] le fixe. */
  const clTxt = (t, x, y, size, col, weight, anchor, ls) => (t ? '<text x="' + x.toFixed(1) + '" y="' + y.toFixed(1) + '" font-size="' + size + '" fill="' + col + '" text-anchor="' + (anchor || 'middle') + '"' +
    (weight ? ' font-weight="' + weight + '"' : '') + (ls != null ? ' letter-spacing="' + ls + '"' : weight ? '' : ' letter-spacing="0.5"') + '>' + esc(t) + '</text>' : '');
  /** « 172 Wh/km » centré : la valeur, puis son unité en petit et en gris (valeurEtUnite). */
  const clValue = (x, y, v, col, sv, su) => '<text x="' + x + '" y="' + y + '" text-anchor="middle" font-size="' + (sv || 16) + '" font-weight="500" fill="' + col + '">' + esc(v[0]) +
    (v[1] ? '<tspan font-size="' + (su || 11) + '" font-weight="400" fill="' + CL.text2 + '"> ' + esc(v[1]) + '</tspan>' : '') + '</text>';
  /** Deux colonnes sous la jauge, séparées d'un filet. */
  const clFoot = (l1, v1, c1, l2, v2, c2) => '<rect x="129.5" y="206" width="1" height="38" fill="' + CL.track + '"/>' +
    clTxt(l1, 70, 220, 11, CL.text2) + clValue(70, 241, v1, c1) + clTxt(l2, 190, 220, 11, CL.text2) + clValue(190, 241, v2, c2);
  /** Une seule colonne, centrée, la valeur en 20 (issue #158) : la moyenne du trajet seule. */
  const clFootCentre = (l, v) => clTxt(l, 130, 220, 11, CL.text2) + clValue(130, 244, v, CL.text, 20);
  /** Graduation à l'extérieur de la piste : un trait, et son libellé un peu plus loin. */
  const clGrad = (cx, cy, r, a, lab) => {
    const dx = Math.cos(a * Math.PI / 180), dy = Math.sin(a * Math.PI / 180);
    return '<line x1="' + (cx + (r + 8) * dx).toFixed(1) + '" y1="' + (cy + (r + 8) * dy).toFixed(1) + '" x2="' + (cx + (r + 13) * dx).toFixed(1) + '" y2="' + (cy + (r + 13) * dy).toFixed(1) + '" stroke="' + CL.text2 + '" stroke-width="1.5"/>' +
      clTxt(lab, cx + (r + 22) * dx, cy + (r + 22) * dy + 4, 11, CL.text2);
  };
  /** Pastille en haut à gauche, jamais plus large que celle du mode le plus long : un nom plus long finit en ellipse. */
  function clPillSvg(p) {
    const col = MODE_COL[p.mode] || CL.text2, name = p.text.length > 6 ? p.text.slice(0, 5) + '…' : p.text;
    return '<rect x="14" y="14" width="' + (name.length * 7.7 + 30).toFixed(1) + '" height="22" rx="11" fill="' + col + '" fill-opacity=".25"/><circle cx="26" cy="25" r="3.5" fill="' + col + '"/>' +
      '<text x="35" y="29.5" font-size="11" font-weight="500" letter-spacing="1" fill="' + col + '">' + esc(name) + '</text>';
  }

  /** Module B : l'arc de puissance (issues #152 et #158). */
  function clPower(g) {
    const cx = 130, cy = 122, R = 88, st = g.st;
    const thickness = 13 * g.thicknessFactor;
    let h = '';
    (g.hp ? powerTicksHp(g.full) : powerTicks(g.full).map((k) => [k, k])).forEach(([k, c]) => { h += clGrad(cx, cy, R, 270 + 120 * powerFraction(k, g.full), String(c)); });
    (g.hp ? [15, 40, 80].map((x) => [x / CH_KW, x]) : CG_TICKS.regen.map((k) => [k, k])).forEach(([k, c]) => { h += clGrad(cx, cy, R, 270 - 120 * regenFraction(k), String(c)); });
    h += clArc(cx, cy, R, 150, 240, CL.track, thickness);
    // Le remplissage s'arrête net au zéro : son bout arrondi ne passe pas de l'autre côté.
    if (st) h += '<defs><clipPath id="' + g.id + 'P"><rect x="130" y="0" width="130" height="260"/></clipPath><clipPath id="' + g.id + 'R"><rect x="0" y="0" width="130" height="260"/></clipPath></defs>' +
      '<g clip-path="url(#' + g.id + (g.part >= 0 ? 'P' : 'R') + ')">' + clArc(cx, cy, R, 270, 120 * g.part, st.regen ? g.regen : g.conso, thickness) + '</g>';
    h += '<line x1="130" y1="' + (cy - R - 8) + '" x2="130" y2="' + (cy - R + 8) + '" stroke="' + CL.text2 + '" stroke-width="2"/>' + clTxt('0', 130, cy - R - 12, 11, CL.text2);
    const v = g.value != null ? g.value : st && st.value;
    const recup = !!st && v != null && v < 0;
    // Des kW entiers en roulant, une décimale à l'arrêt (issue #152).
    const vu = v == null ? v : g.hp ? v * CH_KW : v;
    const big = !st || v == null ? '–' : (recup ? '−' : '') + (g.kmh != null && g.kmh >= CG.STOP_KMH ? String(Math.round(Math.abs(vu))) : clKw(vu));
    h += clTxt(big, cx, cy + 12, big.length > 3 ? 46 : 54, recup ? g.regen : CL.text, 500);
    if (st) h += clTxt(g.hp ? S('cluster_unit_hp') : 'kW', cx, cy + 28, 13, recup ? g.regen : CL.text2, 500);
    // La consommation instantanée en grand sous les kW (issue #152), négative et bleue en
    // récupération (issue #158) ; sous 5 km/h, le mot qui en tient lieu.
    const wh = !st || recup || g.kw == null ? null : whPerKm(g.kw, g.kmh);
    const whR = !st || !recup || g.kw == null ? null : regenWhPerKm(g.kw, g.kmh);
    if (g.powerCons === false) { /* consommation masquée sous les kW (issue #229) */ }
    else if (wh != null) h += clValue(cx, cy + 64, clCons(wh, g.unit, g.mi), CL.text, 28, 12);
    else if (whR != null) h += clValue(cx, cy + 64, clCons(whR, g.unit, g.mi), g.regen, 28, 12);
    else if (recup) h += clTxt(S('cluster_regen_word'), cx, cy + 58, 13, g.regen);
    else if (st) h += clTxt(S('cluster_stopped_word'), cx, cy + 58, 13, CL.text2);
    // La batterie est déjà sur le combiné : seule reste la moyenne du trajet, centrée.
    if (g.noFoot) return h;
    return h + clFootCentre(S('cluster_trip_avg'), clAvg(g.avgWh, g.avgUnit, g.mi));
  }
  /** Module A : l'anneau de consommation. */
  function clConsumption(g) {
    const cx = 130, cy = 120, st = g.st;
    const thickness = 13 * g.thicknessFactor;
    let h = '';
    // Graduations en Wh/km, libellées dans l'unité choisie : l'anneau, lui, ne change pas.
    CG_TICKS.cons.forEach((w) => { h += clGrad(cx, cy, 80, 135 + 270 * consFraction(w), clTick(w, g.unit)); });
    h += clArc(cx, cy, 80, 135, 270, CL.track, thickness);
    const v = g.value != null ? g.value : st ? st.value : 0;
    // Couleurs de la consommation en direct (2026-12-20) : en roulant, l'anneau et le grand chiffre prennent celle de la tranche.
    const tier = st && st.unit === 'WH_PER_KM' ? ccColor(v, ccPalette()) : null;
    if (st) h += clArc(cx, cy, 80, 135, 270 * g.part, st.regen ? g.regen : tier || g.conso, thickness);
    if (g.averageCursor && g.avgWh > 0) {
      const angle = (135 + 270 * consFraction(g.avgWh * (g.mi ? MI_KM : 1))) * Math.PI / 180;
      const radius = 80 - thickness / 2 - 7;
      h += '<circle cx="' + (cx + radius * Math.cos(angle)).toFixed(1) + '" cy="' + (cy + radius * Math.sin(angle)).toFixed(1) + '" r="3.5" fill="' + CL.text + '"/>';
    }
    let big = ['–', ''];
    if (st && st.unit === 'WH_PER_KM') big = clCons(v, g.unit, g.mi);
    // En roulant, la récupération s'écrit en consommation négative (issue #158) ; sous 5 km/h, les kW.
    else if (st && st.unit === 'KW_REGEN') { const w = regenWhPerKm(-v, g.kmh); big = w != null ? clCons(w, g.unit, g.mi) : ['↓' + clKw(g.hp ? v * CH_KW : v), hpWord(g, S('cluster_regen_kw'))]; }
    else if (st) big = [clKw(g.hp ? v * CH_KW : v), hpWord(g, S('cluster_stopped_kw'))];
    const recup = !!st && st.unit === 'KW_REGEN';
    h += clTxt(big[0], cx, cy + 16, big[0].length > 3 ? 46 : 54, recup ? g.regen : tier || CL.text, 500);
    h += clTxt(big[1], cx, cy + 40, 13, recup ? g.regen : CL.text2);
    // Les kW sous l'unité, en roulant (issue #229), en chevaux si choisi.
    if (g.consKw && g.kw != null && st && (st.unit === 'WH_PER_KM' || st.unit === 'KW_REGEN'))
      h += clTxt(clKw(g.hp ? Math.abs(g.kw) * CH_KW : Math.abs(g.kw)) + ' ' + (g.hp ? S('cluster_unit_hp') : 'kW'), cx, cy + 58, 13, recup ? g.regen : CL.text2);
    if (g.noFoot) return h;
    return h + clFoot(S('cluster_trip_avg'), clAvg(g.avgWh, g.avgUnit, g.mi), CL.text, S('cluster_regen'), g.regenWh != null ? ['+' + Math.round(g.regenWh), 'Wh'] : ['–', null], CL.accent);
  }
  // Style discret (issue #153, variante A) : une barre fine graduée, des chiffres fixes sous les crans.
  const clBar = (x0, x1, col, width) => (x1 - x0 < 0.5 ? '' : '<line x1="' + x0.toFixed(1) + '" y1="124" x2="' + x1.toFixed(1) + '" y2="124" stroke="' + col + '" stroke-width="' + width + '" stroke-linecap="round"/>');
  const clNotch = (x, lab, main) => '<line x1="' + x.toFixed(1) + '" y1="131" x2="' + x.toFixed(1) + '" y2="136" stroke="' + (main ? CL.text : CL.cran) + '" stroke-width="' + (main ? 2 : 1) + '"/>' +
    (lab == null ? '' : clTxt(lab, x, 152, 13, main ? CL.text2 : CL.discret, main ? 500 : null, 'middle', 0));
  const clTitle = (t) => clTxt(t.toLocaleUpperCase(appLang()), 130, 70, 11, CL.discret, null, 'middle', 1.5);
  function clDiscreetPower(g) {
    const X = (f) => 30 + 200 * f, zero = X(CG.DISCREET_ZERO), st = g.st;
    const thickness = 6 * g.thicknessFactor;
    let h = clTitle(S('settings_cluster_power')) + clBar(30, 230, CL.track, thickness);
    const v = g.value != null ? g.value : st && st.value;
    if (st && v != null) {
      const xv = X(discreetPowerFraction(v, g.full));
      if (v < -0.5) h += clBar(xv, zero, g.regen, thickness);
      else if (v > 0.5) h += clBar(zero, xv, g.discreteConso, thickness);
    }
    (g.hp ? dPowerTicksHp(g.full) : dPowerTicks(g.full).map((k) => [k, dPowerLabel(k, g.full) ? k : null])).forEach(([k, c]) => { h += clNotch(X(discreetPowerFraction(k, g.full)), c == null ? null : String(c), k === 0); });
    // Le zéro, repère de toute la barre.
    h += '<line x1="' + zero + '" y1="113" x2="' + zero + '" y2="135" stroke="' + CL.text + '" stroke-width="2"/>' + clTxt(g.hp ? S('cluster_unit_hp') : 'kW', 230, 110, 11, CL.discret, null, 'end', 0);
    if (g.noFoot) return h;
    return h + clFootCentre(S('cluster_trip_avg'), clAvg(g.avgWh, g.avgUnit, g.mi));
  }
  function clDiscreetCons(g) {
    const st = g.st, X = (wh) => 72 + 158 * consFraction(wh), avg = g.avgWh, f = g.mi ? MI_KM : 1;
    const thickness = 6 * g.thicknessFactor;
    // À gauche, une courte zone pour la récupération ; puis l'échelle de consommation.
    let h = clTitle(S('settings_cluster_consumption')) + clBar(30, 66, CL.track, thickness) + clBar(72, 230, CL.track, thickness);
    const v = g.value != null ? g.value : st && st.value;
    if (st && v != null) {
      if (st.unit === 'KW_REGEN') h += clBar(66 - 36 * regenFraction(v), 66, g.regen, thickness);
      else if (st.unit === 'WH_PER_KM') h += clBar(72, X(v * f), ccColor(v, ccPalette()) || (avg != null && v > avg ? g.conso : CL.eco), thickness);
    }
    CG_TICKS.cons.forEach((w) => { h += clNotch(X(w), CG_TICKS.dConsLab.includes(w) ? clTick(w, g.unit) : null, false); });
    h += clTxt(S('cluster_regen'), 48, 152, 11, g.regen, null, 'middle', 0) + clTxt((g.unit === 'kwh' ? 'kWh/100 ' : 'Wh/') + (g.mi ? 'mi' : 'km'), 230, 168, 11, CL.discret, null, 'end', 0);
    // La moyenne du trajet : un triangle au-dessus de la barre, et son mot.
    if (avg != null && g.averageCursor) {
      const xm = X(avg * f);
      h += '<path d="M' + (xm - 5).toFixed(1) + ' 108L' + (xm + 5).toFixed(1) + ' 108L' + xm.toFixed(1) + ' 116Z" fill="' + CL.text + '"/>' + clTxt(S('cluster_avg_short'), xm, 103, 11, CL.text2, null, 'middle', 0);
    }
    if (g.noFoot) return h;
    return h + clFootCentre(S('cluster_trip_avg'), clAvg(avg, g.avgUnit, g.mi));
  }
  // Pictogrammes du module de charge (ic_cluster_*) : Material Icons bolt, battery_charging_full et
  // schedule (Apache License 2.0), dans un carré de 24.
  const CL_ICON = {
    bolt: 'M11 21h-1l1-7H7.5c-.88 0-.33-.75-.31-.78C8.48 10.94 10.42 7.54 13.01 3h1l-1 7h3.51c.4 0 .62.19.4.66C12.97 17.55 11 21 11 21z',
    battery: 'M15.67 4H14V2h-4v2H8.33C7.6 4 7 4.6 7 5.33v15.33C7 21.4 7.6 22 8.33 22h7.33c.74 0 1.34-.6 1.34-1.33V5.33C17 4.6 16.4 4 15.67 4zM11 20v-5.5H9L13 7v5.5h2L11 20z',
    clock: 'M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8zm.5-13H11v6l5.25 3.15.75-1.23-4.5-2.67z'
  };
  /**
   * Module « charge » (maquette B) : il remplace la jauge pendant une charge — en grand le temps
   * restant jusqu'à la limite, dessous le niveau au dixième et l'heure de fin, la barre avec le
   * repère de la limite et son reflet, puis puissance, énergie et durée. L'éclair pulse ; à la fin,
   * tout se fige et passe au vert.
   */
  function clChargeSvg(ch) {
    const t = performance.now(), done = ch.done, col = done ? CL.eco : CL.accent;
    const name = S(done ? 'cluster_charge_done' : ch.type === 'DC' ? 'cluster_charge_dc' : 'cluster_charge_ac');
    const pulse = done ? 1 : 0.675 + 0.325 * Math.cos(2 * Math.PI * (t % 1400) / 1400);
    let h = '<rect x="14" y="14" width="' + (name.length * 6.6 + 34).toFixed(1) + '" height="22" rx="11" fill="' + col + '" fill-opacity=".25"/>' +
      '<path d="' + CL_ICON.bolt + '" transform="translate(19 17) scale(.667)" fill="' + col + '" opacity="' + pulse.toFixed(2) + '"/>' + clTxt(name, 37, 29.5, 11, col, 500, 'start');
    const lvl = cl1(ch.soc) + ' %';
    h += clTxt(done ? S('cluster_charge_level') : S('cluster_charge_until', ch.target), 130, 66, 13, CL.text2);
    const big = done ? lvl : ch.remMin != null ? clDur(ch.remMin) : '–';
    h += clTxt(big, 130, 108, big.length > 7 ? 34 : 40, done ? CL.eco : CL.text, 500);
    if (!done) h += clTxt([lvl, ch.endAt ? S('cluster_charge_end_at', ch.endAt) : null].filter(Boolean).join(' · '), 130, 130, 13, CL.text2);
    const g0 = 16, d0 = 244, xc = g0 + (d0 - g0) * clamp(ch.target, 0, 100) / 100;
    h += '<rect x="16" y="146" width="228" height="6" rx="3" fill="' + CL.track + '"/>';
    if (ch.soc > 0) h += '<rect x="16" y="146" width="' + ((d0 - g0) * clamp(ch.soc / 100, 0, 1)).toFixed(1) + '" height="6" rx="3" fill="' + col + '"/>';
    // Le reflet court du début jusqu'à la limite, jamais au-delà.
    if (!done) {
      const x = g0 + (t % 1800) / 1800 * (xc - g0 + 18) - 18;
      h += '<clipPath id="' + ch.id + 'S"><rect x="16" y="146" width="' + (xc - g0).toFixed(1) + '" height="6"/></clipPath>' +
        '<rect clip-path="url(#' + ch.id + 'S)" x="' + x.toFixed(1) + '" y="146" width="18" height="6" rx="3" fill="#fff" fill-opacity=".55"/>';
    }
    h += '<rect x="' + (xc - 1).toFixed(1) + '" y="143" width="2" height="12" fill="' + CL.text + '"/>';
    const line = (y, ico, lab, v, u) => '<path d="' + CL_ICON[ico] + '" transform="translate(16 ' + (y - 14) + ') scale(.75)" fill="' + CL.text2 + '"/>' + clTxt(lab, 42, y, 14, CL.text2, null, 'start', 0) +
      '<text x="244" y="' + y + '" text-anchor="end" font-size="15" font-weight="500" fill="' + CL.text + '">' + esc(v) + (u ? '<tspan font-size="11" font-weight="400" fill="' + CL.text2 + '"> ' + esc(u) + '</tspan>' : '') + '</text>';
    return h + line(184, 'bolt', S('cluster_charge_power'), done || ch.kw == null ? '–' : clKw(ch.kw), done ? null : 'kW') +
      line(208, 'battery', S('cluster_charge_energy'), '+' + cl1(ch.kwh), 'kWh') +
      line(232, 'clock', S('cluster_charge_duration'), clDur(ch.durMin), null);
  }
  /**
   * Fiche du Garde-voiture (maquette C, sans animation) : elle remplace le module sur les onglets
   * Navigation et Musique tant que le programme tourne. Surveillance : le temps restant en grand, en rouge.
   */
  function clPreclimSvg(p) {
    const col = p.surv ? '#F43F5E' : p.dog ? CL.warn : CL.accent;
    const name = S(p.surv ? 'preclim_surv' : p.dog ? 'preclim_dog' : p.camp ? 'preclim_camp' : 'preclim_title');
    let h = '<rect x="14" y="14" width="' + Math.min(232, name.length * 6.8 + 26).toFixed(1) + '" height="22" rx="11" fill="' + col + '" fill-opacity=".25"/><circle cx="26" cy="25" r="3.5" fill="' + col + '"/>' +
      clTxt(name, 36, 29.5, 11, col, 500, 'start');
    if (p.needReady) return h + clTxt('READY', 130, 140, 44, CL.text, 500) + clTxt(S('preclim_cd_camp_ready_title'), 130, 180, 13, CL.text2);
    if (p.cd != null) return h + clTxt(L('Verrouillage dans', 'Locking in'), 130, 96, 13, CL.text2) + clTxt(String(p.cd), 130, 156, 56, CL.text, 500) + clTxt('s', 130, 180, 13, CL.text2);
    if (p.unl) {
      // Sans limite : le temps écoulé à la place du temps restant.
      const ran = clDur(Math.max(0, Math.round(p.ran)));
      return h + clTxt(S('preclim_unlimited_label'), 130, 78, 13, CL.text2) + clTxt(ran, 130, 126, ran.length > 6 ? 40 : 50, CL.text, 500) +
        '<rect x="30" y="146" width="200" height="6" rx="3" fill="' + CL.track + '"/>' + clTxt(tempC(p.temp), 130, 184, 14, CL.text) +
        clTxt(S('cluster_preclim_unlimited', ran), 130, 220, 12, CL.text2) + clTxt('🔒 ' + S('preclim_lock_ok'), 130, 242, 11, CL.discret);
    }
    const big = clDur(Math.max(0, Math.round(p.left)));
    h += clTxt(p.running || p.surv ? S('preclim_remaining') : S('preclim_wait_label'), 130, 78, 13, CL.text2) +
      clTxt(big, 130, 126, big.length > 6 ? 40 : 50, p.surv ? col : CL.text, 500);
    h += '<rect x="30" y="146" width="200" height="6" rx="3" fill="' + CL.track + '"/>';
    if (p.surv) {
      h += clTxt(p.survClim ? S('cluster_surv_state_on', tempC(p.temp)) : S('cluster_surv_state'), 130, 184, 13, CL.text2);
    } else {
      h += clTxt((p.cycle ? S('preclim_cycle', p.cycle[0], p.cycle[1]) + ' · ' : '') + tempC(p.temp), 130, 184, 14, p.running ? CL.text : CL.discret);
    }
    return h + clTxt(S('preclim_stop_at', p.off), 130, 220, 12, CL.text2) + clTxt('🔒 ' + S('preclim_lock_ok'), 130, 242, 11, CL.discret);
  }
  /** La charge en cours, telle que le module la montre ; null sans borne branchée. */
  function clChargeInfo(id) {
    const ch = car().charge;
    if (!ch) return null;
    const rem = chargeRemainingMs(ch);
    return { id, type: ch.type, done: ch.done, kw: ch.done ? null : ch.kw, kwh: ch.kwh, soc: ch.soc, target: chargeTarget(),
             durMin: Math.round(ch.simMs / 60000), remMin: rem != null ? Math.round(rem / 60000) : null,
             endAt: rem != null ? new Intl.DateTimeFormat(clLoc(), { hour: '2-digit', minute: '2-digit' }).format(Date.now() + rem) : null };
  }
  /**
   * Le carré de 260 px de ClusterGaugeView, en SVG. `g` : mod ('consumption' | 'power'), style
   * ('dynamic' | 'discreet'), unit et avgUnit, st (état visé) avec part et value (ce qui est à
   * l'écran pendant le glissement), kw et kmh, avgWh, regenWh, pill, charge, et id (préfixe des
   * découpes, unique dans la page).
   */
  function clusterSvg(g) {
    const h = '<rect width="260" height="260" fill="' + CL.bg + '"/>';
    if (g.preclim) return h + clPreclimSvg(g.preclim);
    if (g.charge) return h + clChargeSvg(g.charge);
    if (g.layout) return h + clLayoutSvg(g);
    g = { ...g, thicknessFactor: 1, averageCursor: g.style === 'discreet', conso: CL.warn, regen: CL.accent, discreteConso: CL.clair };
    const pill = g.pill ? clPillSvg(g.pill) : '';
    if (g.style === 'discreet') return h + pill + (g.mod === 'power' ? clDiscreetPower(g) : clDiscreetCons(g));
    return h + pill + (g.mod === 'power' ? clPower(g) : clConsumption(g));
  }

  /** Un libellé qui contient « kW » (« RÉCUP. kW »…), passé en chevaux si la jauge compte ainsi. */
  const hpWord = (g, t) => (g.hp ? t.replace('kW', S('cluster_unit_hp')) : t);

  // ── Écran conducteur V2 (issue #229) : la jauge et jusqu'à 4 cases d'information ──
  /**
   * Informations proposées pour une case, dans l'ordre de l'application (ClusterInfo.choices) : les 7 du
   * combiné (puissance et consommation en direct d'abord, 2026-12-14), puis les plus utiles des bulles (BubbleInfo.FIRST), puis les autres signaux. Sans
   * firmware, réseau Wi-Fi, téléphone, données, soleil, clé, projection, média ni appel.
   */
  const CL_INFOS = ['POWER', 'LIVE_CONSUMPTION', 'TRIP_AVERAGE', 'TRIP_DISTANCE', 'TRIP_SPEED', 'TRIP_ENERGY', 'TRIP_REGEN', 'TRIP_COST',
    'SOC', 'RANGE', 'OUTSIDE_TEMP', 'TIME', 'SPEED', 'HVAC_TEMP', 'DRIVE_MODE', 'REGEN', 'PROFILE', 'VOLUME', 'CHARGE_LIMIT', 'CHARGE_CURRENT', 'ALTITUDE', 'ODOMETER',
    'READY', 'GEAR', 'CHARGING', 'HVAC_ON', 'ONE_PEDAL', 'ENERGY_SAVING', 'AEB', 'TSR', 'ESC', 'DROWSINESS', 'OVERSPEED_ALARM',
    'AC_ON', 'HVAC_AUTO', 'HVAC_ECO', 'FAN', 'RECIRC', 'DEFROST_FRONT', 'DEFROST_REAR', 'SEAT_HEAT_LEFT', 'SEAT_HEAT_RIGHT',
    'STEERING_HEAT', 'BATTERY_HEAT', 'FRONT_DOOR', 'LOCKED', 'BRIGHTNESS', 'NIGHT', 'DRIVE_MINUTES', 'PLUGGED', 'CHARGE_DC',
    'WIFI_ON', 'BT_ON', 'HOTSPOT_ON', 'TYRE_PRESSURE_MIN', 'TYRE_PRESSURE_FL', 'TYRE_PRESSURE_FR', 'TYRE_PRESSURE_RL', 'TYRE_PRESSURE_RR', 'TYRE_TEMP_MAX', 'TYRE_TEMP_FL', 'TYRE_TEMP_FR', 'TYRE_TEMP_RL', 'TYRE_TEMP_RR', 'TYRE_ALERT'];
  /** Ce que la voiture lit (InfoIcons.readable) : clim, ESC/somnolence, luminosité, chauffages, portes. */
  function clInfoChoices() {
    const k = caps(), CLIM = ['HVAC_ON', 'AC_ON', 'HVAC_AUTO', 'HVAC_ECO', 'HVAC_TEMP', 'FAN', 'RECIRC', 'DEFROST_FRONT', 'DEFROST_REAR'];
    return CL_INFOS.filter((i) => !(CLIM.includes(i) && !k.clim) && !(['ESC', 'DROWSINESS'].includes(i) && !k.esc) && !(i === 'BRIGHTNESS' && !k.bri) &&
      !(i === 'BATTERY_HEAT' && !k.batHeat) && !(i === 'FRONT_DOOR' && !k.doorSensor) && !(['SEAT_HEAT_LEFT', 'SEAT_HEAT_RIGHT'].includes(i) && !k.heatSeat) && !(i === 'STEERING_HEAT' && !k.heatWheel));
  }
  /** Nom (AndroidRuleWords.signalRes) et valeur (BubbleInfo.format) des signaux venus des automatisations. */
  const clOnOff = (v) => [S(v ? 'rule_on' : 'rule_off'), null];
  const CL_SIG = {
    HVAC_TEMP: ['rule_key_hvac_temp', (c) => [c.clim.temp.toLocaleString(clLoc()), '°C']],
    REGEN: ['rule_key_regen', (c) => [regenName(c.regen), null]],
    VOLUME: ['rule_sig_volume', (c) => [String(c.volume), null]],
    CHARGE_LIMIT: ['rule_sig_charge_limit', (c) => [String(c.chargeLimit), '%']],
    CHARGE_CURRENT: ['charge_popup_current', (c) => [chargeCurrentText(CHARGE_CURRENTS[c.acCurrent - 1]), null]],
    READY: ['rule_sig_ready', (c) => clOnOff(c.ready)],
    GEAR: ['rule_sig_gear', (c) => [c.inPark && !c.speed ? 'P' : 'D', null]],
    CHARGING: ['rule_sig_charging', (c) => clOnOff(!!c.charge && !c.charge.done)],
    HVAC_ON: ['rule_sig_hvac', (c) => clOnOff(c.clim.power)],
    ONE_PEDAL: ['rule_sig_one_pedal', (c) => clOnOff(c.regen === 'ONE_PEDAL')],
    ENERGY_SAVING: ['rule_sig_energy_saving', (c) => clOnOff(c.energy)],
    AEB: ['rule_sig_aeb', (c) => clOnOff(c.aebOn)],
    TSR: ['rule_sig_tsr', (c) => clOnOff(c.tsr)],
    ESC: ['rule_sig_esc', (c) => clOnOff(c.esc)],
    DROWSINESS: ['rule_sig_drowsiness', (c) => clOnOff(c.dms)],
    OVERSPEED_ALARM: ['rule_sig_overspeed', (c) => clOnOff(c.overspeed)],
    AC_ON: ['rule_key_ac', (c) => clOnOff(c.clim.ac)],
    HVAC_AUTO: ['rule_key_hvac_auto', (c) => clOnOff(c.clim.auto)],
    HVAC_ECO: ['rule_sig_hvac_eco', (c) => clOnOff(c.clim.eco)],
    FAN: ['rule_key_hvac_fan', (c) => [String(c.clim.fan), null]],
    RECIRC: ['rule_key_recirc', (c) => [S(['rule_recirc_inner', 'rule_recirc_outside', 'rule_recirc_auto'][c.clim.loop] || 'rule_recirc_auto'), null]],
    DEFROST_FRONT: ['rule_key_defrost_front', (c) => clOnOff(c.clim.defF)],
    DEFROST_REAR: ['rule_key_defrost_rear', (c) => clOnOff(c.clim.defR)],
    SEAT_HEAT_LEFT: ['rule_key_seat_left', (c) => [seatWord(c.seatL), null]],
    SEAT_HEAT_RIGHT: ['rule_key_seat_right', (c) => [seatWord(c.seatR), null]],
    STEERING_HEAT: ['rule_key_steering', (c) => clOnOff(c.steering)],
    BATTERY_HEAT: ['rule_key_battery_heat', (c) => clOnOff(c.batHeat)],
    FRONT_DOOR: ['rule_sig_front_door', (c) => clOnOff(c.doors.L)],
    LOCKED: ['rule_sig_locked', (c) => clOnOff(c.locked)],
    BRIGHTNESS: ['rule_sig_brightness', (c) => [String(c.brightness), '%']],
    NIGHT: ['rule_sig_night', (c) => clOnOff(c.lights)],
    // Temps depuis READY en chronomètre (2026-11-20) : « 12:34 », puis « 1:02:03 ».
    DRIVE_MINUTES: ['rule_sig_drive_minutes', () => [clChrono(), null]],
    TYRE_ALERT: ['rule_sig_tyre_alert', () => clOnOff(tyreAny())],
    PLUGGED: ['rule_sig_plugged', (c) => clOnOff(!!c.charge)],
    CHARGE_DC: ['rule_sig_charge_dc', (c) => clOnOff(!!c.charge && c.charge.type === 'DC')],
    WIFI_ON: ['rule_sig_wifi_on', () => clOnOff(true)],
    BT_ON: ['rule_sig_bt_on', () => clOnOff(true)],
    HOTSPOT_ON: ['rule_sig_hotspot', () => clOnOff(false)],
  };
  const clInfoName = (i) => S({ PROFILE: 'rule_sig_profile', DRIVE_MODE: 'rule_sig_drive_mode', TRIP_AVERAGE: 'cluster_info_trip_average', TRIP_REGEN: 'cluster_info_trip_regen',
    TRIP_DISTANCE: 'cluster_info_trip_distance', TRIP_SPEED: 'cluster_graph_info_speed', TRIP_ENERGY: 'cluster_info_trip_energy', TRIP_COST: 'cluster_info_trip_cost', POWER: 'cluster_info_power', LIVE_CONSUMPTION: 'cluster_info_live_consumption', SOC: 'rule_sig_soc', RANGE: 'rule_sig_range',
    OUTSIDE_TEMP: 'rule_sig_outside_temp', SPEED: 'rule_sig_speed', TIME: 'floating_info_time', ALTITUDE: 'rule_sig_altitude', ODOMETER: 'rule_sig_odometer' }[i] || CL_SIG[i]?.[0] || TYRE_SIG[i]?.[0]);
  /** Affichages proposés (ClusterInfo.styles) : pastille, valeur, icône pour le profil et le mode ; valeur, libellé, icône sinon. */
  const clPillOk = (i) => i === 'PROFILE' || i === 'DRIVE_MODE';
  const clInfoStyles = (i) => (clPillOk(i) ? ['pill', 'value', 'icon'] : ['value', 'label', 'icon']);
  const CL_DIST_INFOS = ['LIVE_CONSUMPTION', 'TRIP_AVERAGE', 'TRIP_DISTANCE', 'TRIP_SPEED', 'SPEED', 'RANGE', 'ALTITUDE', 'ODOMETER'];
  /** Libellés courts au-dessus de la valeur (ClusterBlocks.court, issue #268) ; sinon le nom de l'information, en capitales. */
  const CL_SHORT = { POWER: 'settings_cluster_power', LIVE_CONSUMPTION: 'settings_cluster_consumption', TRIP_AVERAGE: 'cluster_trip_avg', TRIP_REGEN: 'cluster_regen', TRIP_DISTANCE: 'cluster_lbl_trip_distance', TRIP_SPEED: 'cluster_lbl_trip_speed', TRIP_ENERGY: 'cluster_lbl_trip_energy', TRIP_COST: 'cluster_lbl_trip_cost',
    OUTSIDE_TEMP: 'cluster_lbl_outside_temp', HVAC_TEMP: 'cluster_lbl_hvac_temp', DRIVE_MINUTES: 'cluster_lbl_drive_time', DRIVE_MODE: 'cluster_lbl_drive_mode',
    REGEN: 'cluster_lbl_regen_level', CHARGE_LIMIT: 'cluster_lbl_charge_limit', CHARGE_CURRENT: 'cluster_lbl_charge_current', TYRE_PRESSURE_MIN: 'cluster_lbl_tyre_min',
    TYRE_PRESSURE_FL: 'cluster_lbl_tyre_fl', TYRE_PRESSURE_FR: 'cluster_lbl_tyre_fr', TYRE_PRESSURE_RL: 'cluster_lbl_tyre_rl', TYRE_PRESSURE_RR: 'cluster_lbl_tyre_rr',
    TYRE_TEMP_MAX: 'cluster_lbl_tyre_hot', TYRE_TEMP_FL: 'cluster_lbl_tyre_temp_fl', TYRE_TEMP_FR: 'cluster_lbl_tyre_temp_fr', TYRE_TEMP_RL: 'cluster_lbl_tyre_temp_rl',
    TYRE_TEMP_RR: 'cluster_lbl_tyre_temp_rr' };
  const clBlockMiles = (b, general) => b.distance ? b.distance === 'mi' : general;
  function clBlockUnits(info, miles) {
    if (info === 'TRIP_AVERAGE') {
      const unit = miles ? 'mi' : 'km';
      return [['wh', 'Wh/' + unit], ['kwh', 'kWh/100 ' + unit], ['km', unit + '/kWh']];
    }
    if (info === 'TRIP_REGEN' || info === 'TRIP_ENERGY') return [['kwh', 'kWh'], ['wh', 'Wh']];
    if (info === 'LIVE_CONSUMPTION') { const unit = miles ? 'mi' : 'km'; return [['kwh', 'kWh/100 ' + unit], ['wh', 'Wh/' + unit]]; }
    if (info === 'POWER') return [['kw', 'kW'], ['hp', S('cluster_unit_hp')]];
    return [];
  }
  function clTidySlots(slots) {
    slots.forEach((b, i) => { if (b?.wide && (i % 2 === 1 || slots[i + 1])) b.wide = false; });
  }
  /** Style d'une case : le sien s'il est permis, sinon la pastille ou « libellé + valeur » (ClusterInfo.style). */
  const clStyleOf = (b) => (b.style && clInfoStyles(b.info).includes(b.style) ? b.style : clPillOk(b.info) ? 'pill' : 'label');
  /** Pictogrammes des cases (InfoIcons.of), tracés recopiés des drawables ic_cat_* / ic_info_* (24 × 24, trait de 2). */
  /** Pictogrammes des informations : ceux de l'application (InfoIcons, un symbole plein par information,
   * 2026-11-26) — [côté du viewBox, tracé, 1 = evenodd]. Généré depuis les vecteurs de l'application. */
const CL_INFO_ICON = {"BATTERY_POWER":[24,"M11,21h-1l1,-7H7.5c-0.88,0 -0.33,-0.75 -0.31,-0.78C8.48,10.94 10.42,7.54 13.01,3h1l-1,7h3.51c0.4,0 0.62,0.19 0.4,0.66C12.97,17.55 11,21 11,21z"],"TRIP_SPEED":[24,"M11,17c0,0.55 0.45,1 1,1s1,-0.45 1,-1 -0.45,-1 -1,-1 -1,0.45 -1,1zM11,3v4h2L13,5.08c3.39,0.49 6,3.39 6,6.92 0,3.87 -3.13,7 -7,7s-7,-3.13 -7,-7c0,-1.68 0.59,-3.22 1.58,-4.42L12,13l1.41,-1.41 -6.8,-6.8v0.02C4.42,6.45 3,9.05 3,12c0,4.97 4.02,9 9,9 4.97,0 9,-4.03 9,-9s-4.03,-9 -9,-9h-1zM18,12c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1 0.45,1 1,1 1,-0.45 1,-1zM6,12c0,0.55 0.45,1 1,1s1,-0.45 1,-1 -0.45,-1 -1,-1 -1,0.45 -1,1z"],"LIVE_CONSUMPTION":[24,"M7,18h2L9,6L7,6v12zM11,22h2L13,2h-2v20zM3,14h2v-4L3,10v4zM15,18h2L17,6h-2v12zM19,10v4h2v-4h-2z"],"TRIP_COST":[24,"M15,18.5c-2.51,0 -4.68,-1.42 -5.76,-3.5H15l1,-2H8.58c-0.05,-0.33 -0.08,-0.66 -0.08,-1s0.03,-0.67 0.08,-1H15l1,-2H9.24C10.32,6.92 12.5,5.5 15,5.5c1.61,0 3.09,0.59 4.23,1.57L21,5.3C19.41,3.87 17.3,3 15,3c-3.92,0 -7.24,2.51 -8.48,6H3l-1,2h4.06C6.02,11.33 6,11.66 6,12s0.02,0.67 0.06,1H3l-1,2h4.52c1.24,3.49 4.56,6 8.48,6c2.31,0 4.41,-0.87 6,-2.3l-1.78,-1.77C18.09,17.91 16.62,18.5 15,18.5z"],"AC_ON":[24,"M22,11h-4.17l3.24,-3.24 -1.41,-1.42L15,11h-2V9l4.66,-4.66 -1.42,-1.41L13,6.17V2h-2v4.17L7.76,2.93 6.34,4.34 11,9v2H9L4.34,6.34 2.93,7.76 6.17,11H2v2h4.17l-3.24,3.24 1.41,1.42L9,13h2v2l-4.66,4.66 1.42,1.41L11,17.83V22h2v-4.17l3.24,3.24 1.42,-1.41L13,15v-2h2l4.66,4.66 1.41,-1.42L17.83,13H22v-2z"],"AEB":[24,"M18,1c-2.76,0 -5,2.24 -5,5s2.24,5 5,5s5,-2.24 5,-5S20.76,1 18,1zM18.5,7h-1V3h1V7zM18.5,8v1h-1V8H18.5zM6,13.5C6,12.67 6.67,12 7.5,12S9,12.67 9,13.5S8.33,15 7.5,15S6,14.33 6,13.5zM19,12.93c0.65,-0.09 1.34,-0.28 2,-0.6h0V19c0,0.55 -0.45,1 -1,1h-1c-0.55,0 -1,-0.45 -1,-1v-1H6v1c0,0.55 -0.45,1 -1,1H4c-0.55,0 -1,-0.45 -1,-1v-8l2.08,-5.99C5.29,4.42 5.84,4 6.5,4l4.79,0C11.1,4.63 11,5.31 11,6H6.85L5.81,9h5.86v0c0.36,0.75 0.84,1.43 1.43,2L5,11v5h14L19,12.93zM17.91,13c-0.89,-0.01 -1.74,-0.19 -2.53,-0.51C15.15,12.76 15,13.11 15,13.5c0,0.83 0.67,1.5 1.5,1.5s1.5,-0.67 1.5,-1.5C18,13.32 17.97,13.16 17.91,13z"],"ALTITUDE":[24,"M14,6l-4.22,5.63 1.25,1.67L14,9.33 19,16h-8.46l-4.01,-5.37L1,18h22L14,6zM5,16l1.52,-2.03L8.04,16H5z"],"BATTERY_HEAT":[24,"M19.48,12.35c-1.57,-4.08 -7.16,-4.3 -5.81,-10.23c0.1,-0.44 -0.37,-0.78 -0.75,-0.55C9.29,3.71 6.68,8 8.87,13.62c0.18,0.46 -0.36,0.89 -0.75,0.59c-1.81,-1.37 -2,-3.34 -1.84,-4.75c0.06,-0.52 -0.62,-0.77 -0.91,-0.34C4.69,10.16 4,11.84 4,14.37c0.38,5.6 5.11,7.32 6.81,7.54c2.43,0.31 5.06,-0.14 6.95,-1.87C19.84,18.11 20.6,15.03 19.48,12.35zM10.2,17.38c1.44,-0.35 2.18,-1.39 2.38,-2.31c0.33,-1.43 -0.96,-2.83 -0.09,-5.09c0.33,1.87 3.27,3.04 3.27,5.08C15.84,17.59 13.1,19.76 10.2,17.38z"],"BRIGHTNESS":[24,"M20,8.69L20,4h-4.69L12,0.69 8.69,4L4,4v4.69L0.69,12 4,15.31L4,20h4.69L12,23.31 15.31,20L20,20v-4.69L23.31,12 20,8.69zM18,14.48L18,18h-3.52L12,20.48 9.52,18L6,18v-3.52L3.52,12 6,9.52L6,6h3.52L12,3.52 14.48,6L18,6v3.52L20.48,12 18,14.48zM12,6c-3.31,0 -6,2.69 -6,6s2.69,6 6,6 6,-2.69 6,-6 -2.69,-6 -6,-6zM12,16c-2.21,0 -4,-1.79 -4,-4s1.79,-4 4,-4 4,1.79 4,4 -1.79,4 -4,4z M12,12m-2.5,0a2.5,2.5 0,1 1,5 0a2.5,2.5 0,1 1,-5 0"],"BT_DEVICE":[24,"M17,1.01L7,1c-1.1,0 -2,0.9 -2,2v18c0,1.1 0.9,2 2,2h10c1.1,0 2,-0.9 2,-2V3c0,-1.1 -0.9,-1.99 -2,-1.99zM17,19H7V5h10v14z"],"BT_ON":[24,"M17.71,7.71L12,2h-1v7.59L6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 11,14.41L11,22h1l5.71,-5.71 -4.3,-4.29 4.3,-4.29zM13,5.83l1.88,1.88L13,9.59L13,5.83zM14.88,16.29L13,18.17v-3.76l1.88,1.88z"],"CHARGE_CURRENT":[24,"M21,14c0,-0.55 -0.45,-1 -1,-1h-2v2h2C20.55,15 21,14.55 21,14z M20,17h-2v2h2c0.55,0 1,-0.45 1,-1C21,17.45 20.55,17 20,17z M12,14h-2v4h2c0,1.1 0.9,2 2,2h3v-8h-3C12.9,12 12,12.9 12,14z M5,13c0,-1.1 0.9,-2 2,-2h1.5c1.93,0 3.5,-1.57 3.5,-3.5S10.43,4 8.5,4H5C4.45,4 4,4.45 4,5c0,0.55 0.45,1 1,1h3.5C9.33,6 10,6.67 10,7.5S9.33,9 8.5,9H7c-2.21,0 -4,1.79 -4,4c0,2.21 1.79,4 4,4h2v-2H7C5.9,15 5,14.1 5,13z"],"CHARGE_DC":[24,"M19.77,7.23l0.01,-0.01 -3.72,-3.72L15,4.56l2.11,2.11c-0.94,0.36 -1.61,1.26 -1.61,2.33 0,1.38 1.12,2.5 2.5,2.5 0.36,0 0.69,-0.08 1,-0.21v7.21c0,0.55 -0.45,1 -1,1s-1,-0.45 -1,-1L17,14c0,-1.1 -0.9,-2 -2,-2h-1L14,5c0,-1.1 -0.9,-2 -2,-2L6,3c-1.1,0 -2,0.9 -2,2v16h10v-7.5h1.5v5c0,1.38 1.12,2.5 2.5,2.5s2.5,-1.12 2.5,-2.5L20.5,9c0,-0.69 -0.28,-1.32 -0.73,-1.77zM12,11v8L6,19L6,5h6v6zM18,10c-0.55,0 -1,-0.45 -1,-1s0.45,-1 1,-1 1,0.45 1,1 -0.45,1 -1,1zM10,6l-4,7.5h2L8,18l4,-7h-2z"],"CHARGE_LIMIT":[24,"M15.67,4H14V2h-4v2H8.33C7.6,4 7,4.6 7,5.33v15.33C7,21.4 7.6,22 8.33,22h7.33c0.74,0 1.34,-0.6 1.34,-1.33V5.33C17,4.6 16.4,4 15.67,4z"],"CHARGING":[24,"M15.67,4H14V2h-4v2H8.33C7.6,4 7,4.6 7,5.33v15.33C7,21.4 7.6,22 8.33,22h7.33c0.74,0 1.34,-0.6 1.34,-1.33V5.33C17,4.6 16.4,4 15.67,4zM11,20v-5.5H9L13,7v5.5h2L11,20z"],"DATA_MONTH_MB":[24,"M17,4h3v16h-3L17,4zM5,14h3v6L5,20v-6zM11,9h3v11h-3L11,9z"],"DATA_TODAY_MB":[24,"M17,4h3v16h-3L17,4zM5,14h3v6L5,20v-6zM11,9h3v11h-3L11,9z"],"DEFROST_FRONT":[960,"M480,160Q580,160 688.5,176Q797,192 926,227L839,688L761,673L834,286Q730,262 644,251Q558,240 480,240Q402,240 316,251Q230,262 126,286L199,673L121,688L34,227Q163,192 271.5,176Q380,160 480,160ZM681,822L615,778L628,757Q634,748 637,738.5Q640,729 640,718Q640,704 635,691Q630,678 620,668Q599,647 587.5,619.5Q576,592 576,562Q576,539 582.5,518Q589,497 601,478L614,458L681,502L667,523Q661,532 658.5,541.5Q656,551 656,562Q656,576 661,589Q666,602 676,612Q697,633 708.5,660.5Q720,688 720,718Q720,741 713.5,762Q707,783 695,802L681,822ZM513,822L447,778L460,757Q466,748 469,738.5Q472,729 472,718Q472,704 467,691Q462,678 452,668Q431,647 419.5,619.5Q408,592 408,562Q408,539 414.5,518Q421,497 433,478L446,458L513,502L499,523Q493,532 490.5,541.5Q488,551 488,562Q488,576 493,589Q498,602 508,612Q529,633 540.5,660.5Q552,688 552,718Q552,741 545.5,762Q539,783 527,802L513,822ZM346,822L279,778L293,757Q299,748 302,738.5Q305,729 305,718Q305,704 299.5,691Q294,678 284,668Q263,647 251.5,619.5Q240,592 240,562Q240,539 246,518Q252,497 265,478L279,458L346,502L332,523Q326,531 323,541Q320,551 320,562Q320,576 325,589Q330,602 340,612Q361,633 372.5,660.5Q384,688 384,718Q384,741 377.5,762Q371,783 359,802L346,822Z"],"DEFROST_REAR":[960,"M760,720L760,640L800,640Q800,640 800,640Q800,640 800,640L800,240Q800,240 800,240Q800,240 800,240L160,240Q160,240 160,240Q160,240 160,240L160,640Q160,640 160,640Q160,640 160,640L200,640L200,720L160,720Q127,720 103.5,696.5Q80,673 80,640L80,240Q80,207 103.5,183.5Q127,160 160,160L800,160Q833,160 856.5,183.5Q880,207 880,240L880,640Q880,673 856.5,696.5Q833,720 800,720L760,720ZM681,822L615,778L628,757Q634,748 637,738.5Q640,729 640,718Q640,704 635,691Q630,678 620,668Q599,647 587.5,619.5Q576,592 576,562Q576,539 582.5,518Q589,497 601,478L614,458L681,502L667,523Q661,532 658.5,541.5Q656,551 656,562Q656,576 661,589Q666,602 676,612Q697,633 708.5,660.5Q720,688 720,718Q720,741 713.5,762Q707,783 695,802L681,822ZM513,822L447,778L460,757Q466,748 469,738.5Q472,729 472,718Q472,704 467,691Q462,678 452,668Q431,647 419.5,619.5Q408,592 408,562Q408,539 414.5,518Q421,497 433,478L446,458L513,502L499,523Q493,532 490.5,541.5Q488,551 488,562Q488,576 493,589Q498,602 508,612Q529,633 540.5,660.5Q552,688 552,718Q552,741 545.5,762Q539,783 527,802L513,822ZM346,822L279,778L293,757Q299,748 302,738.5Q305,729 305,718Q305,704 299.5,691Q294,678 284,668Q263,647 251.5,619.5Q240,592 240,562Q240,539 246,518Q252,497 265,478L279,458L346,502L332,523Q326,531 323,541Q320,551 320,562Q320,576 325,589Q330,602 340,612Q361,633 372.5,660.5Q384,688 384,718Q384,741 377.5,762Q371,783 359,802L346,822Z"],"DRIVE_MINUTES":[24,"M15,1H9v2h6V1zM11,14h2V8h-2V14zM19.03,7.39l1.42,-1.42c-0.43,-0.51 -0.9,-0.99 -1.41,-1.41l-1.42,1.42C16.07,4.74 14.12,4 12,4c-4.97,0 -9,4.03 -9,9s4.02,9 9,9s9,-4.03 9,-9C21,10.88 20.26,8.93 19.03,7.39zM12,20c-3.87,0 -7,-3.13 -7,-7s3.13,-7 7,-7s7,3.13 7,7S15.87,20 12,20z"],"DRIVE_MODE":[24,"M3,17v2h6v-2L3,17zM3,5v2h10L13,5L3,5zM13,21v-2h8v-2h-8v-2h-2v6h2zM7,9v2L3,11v2h4v2h2L9,9L7,9zM21,13v-2L11,11v2h10zM15,9h2L17,7h4L21,5h-4L17,3h-2v6z"],"DROWSINESS":[24,"M18.5,3H6C4.9,3 4,3.9 4,5v5.71c0,3.83 2.95,7.18 6.78,7.29c3.96,0.12 7.22,-3.06 7.22,-7v-1h0.5c1.93,0 3.5,-1.57 3.5,-3.5S20.43,3 18.5,3zM16,5v3H6V5H16zM16,10v1c0,2.76 -2.24,5 -5,5s-5,-2.24 -5,-5v-1M18.5,8H18V5h0.5C19.33,5 20,5.67 20,6.5S19.33,8 18.5,8zM4,19h16v2H4V19z"],"ENERGY_SAVING":[24,"M16,4h-2V2h-4v2H8C7.45,4 7,4.45 7,5v16c0,0.55 0.45,1 1,1h8c0.55,0 1,-0.45 1,-1V5C17,4.45 16.55,4 16,4zM15,14h-2v2h-2v-2H9v-2h2v-2h2v2h2V14z"],"ESC":[24,"M12,1L3,5v6c0,5.55 3.84,10.74 9,12 5.16,-1.26 9,-6.45 9,-12L21,5l-9,-4zM12,11.99h7c-0.53,4.12 -3.28,7.79 -7,8.94L12,12L5,12L5,6.3l7,-3.11v8.8z"],"FAN":[24,"M12,12c0,-3 2.5,-5.5 5.5,-5.5S23,9 23,12H12zM12,12c0,3 -2.5,5.5 -5.5,5.5S1,15 1,12h11zM12,12c-3,0 -5.5,-2.5 -5.5,-5.5S9,1 12,1v11zM12,12c3,0 5.5,2.5 5.5,5.5S15,23 12,23V12z"],"FIRMWARE":[24,"M11,7h2v2h-2zM11,11h2v6h-2zM12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM12,20c-4.41,0 -8,-3.59 -8,-8s3.59,-8 8,-8 8,3.59 8,8 -3.59,8 -8,8z"],"FRONT_DOOR":[24,"M19,14H16V16H19V14M22,21H3V11L11,3H21A1,1 0,0 1,22 4V21M11.83,5L5.83,11H20V5H11.83Z"],"GEAR":[24,"M13,3L6,3v18h4v-6h3c3.31,0 6,-2.69 6,-6s-2.69,-6 -6,-6zM13.2,11L10,11L10,7h3.2c1.1,0 2,0.9 2,2s-0.9,2 -2,2z"],"HOTSPOT_ON":[24,"M14,12c0,0.74 -0.4,1.38 -1,1.72V22h-2v-8.28c-0.6,-0.35 -1,-0.98 -1,-1.72c0,-1.1 0.9,-2 2,-2S14,10.9 14,12zM12,6c-3.31,0 -6,2.69 -6,6c0,1.74 0.75,3.31 1.94,4.4l1.42,-1.42C8.53,14.25 8,13.19 8,12c0,-2.21 1.79,-4 4,-4s4,1.79 4,4c0,1.19 -0.53,2.25 -1.36,2.98l1.42,1.42C17.25,15.31 18,13.74 18,12C18,8.69 15.31,6 12,6zM12,2C6.48,2 2,6.48 2,12c0,2.85 1.2,5.41 3.11,7.24l1.42,-1.42C4.98,16.36 4,14.29 4,12c0,-4.41 3.59,-8 8,-8s8,3.59 8,8c0,2.29 -0.98,4.36 -2.53,5.82l1.42,1.42C20.8,17.41 22,14.85 22,12C22,6.48 17.52,2 12,2z"],"HVAC_AUTO":[24,"M12.5,2C8.93,2 8.14,5.96 10.13,9.65C9.72,9.97 9.4,10.39 9.21,10.87C8.28,10.68 7.23,10.25 6.73,9.26C5.56,6.89 2,7 2,11.5C2,15.07 5.95,15.85 9.64,13.87C9.96,14.27 10.39,14.59 10.88,14.79C10.68,15.71 10.24,16.75 9.26,17.24C6.9,18.42 7,22 11.5,22C12.31,22 13,21.78 13.5,21.41C13.19,20.67 13,19.86 13,19C13,17.59 13.5,16.3 14.3,15.28C14.17,14.97 14.03,14.65 13.86,14.34C14.26,14 14.57,13.59 14.77,13.11C15.26,13.21 15.78,13.39 16.25,13.67C17.07,13.25 18,13 19,13C20.05,13 21.03,13.27 21.89,13.74C21.95,13.37 22,12.96 22,12.5C22,8.92 18.03,8.13 14.33,10.13C14,9.73 13.59,9.42 13.11,9.22C13.3,8.29 13.74,7.24 14.73,6.75C17.09,5.57 17,2 12.5,2M12,11C12.54,11 13,11.45 13,12C13,12.55 12.54,13 12,13C11.43,13 11,12.55 11,12C11,11.45 11.43,11 12,11M18,15C16.89,15 16,15.9 16,17V23H18V21H20V23H22V17C22,15.9 21.1,15 20,15M18,17H20V19H18Z"],"HVAC_ECO":[24,"M6.05,8.05c-2.73,2.73 -2.73,7.15 -0.02,9.88c1.47,-3.4 4.09,-6.24 7.36,-7.93c-2.77,2.34 -4.71,5.61 -5.39,9.32c2.6,1.23 5.8,0.78 7.95,-1.37C19.43,14.47 20,4 20,4S9.53,4.57 6.05,8.05z"],"HVAC_ON":[24,"M14.5,17c0,1.65 -1.35,3 -3,3s-3,-1.35 -3,-3h2c0,0.55 0.45,1 1,1s1,-0.45 1,-1s-0.45,-1 -1,-1H2v-2h9.5C13.15,14 14.5,15.35 14.5,17zM19,6.5C19,4.57 17.43,3 15.5,3S12,4.57 12,6.5h2C14,5.67 14.67,5 15.5,5S17,5.67 17,6.5S16.33,8 15.5,8H2v2h13.5C17.43,10 19,8.43 19,6.5zM18.5,11H2v2h16.5c0.83,0 1.5,0.67 1.5,1.5S19.33,16 18.5,16v2c1.93,0 3.5,-1.57 3.5,-3.5S20.43,11 18.5,11z"],"HVAC_TEMP":[24,"M15,13L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v8c-1.21,0.91 -2,2.37 -2,4 0,2.76 2.24,5 5,5s5,-2.24 5,-5c0,-1.63 -0.79,-3.09 -2,-4zM11,5c0,-0.55 0.45,-1 1,-1s1,0.45 1,1h-1v1h1v2h-1v1h1v2h-2L11,5z"],"IN_CALL":[24,"M6.54,5c0.06,0.89 0.21,1.76 0.45,2.59l-1.2,1.2c-0.41,-1.2 -0.67,-2.47 -0.76,-3.79h1.51m9.86,12.02c0.85,0.24 1.72,0.39 2.6,0.45v1.49c-1.32,-0.09 -2.59,-0.35 -3.8,-0.75l1.2,-1.19M7.5,3H4c-0.55,0 -1,0.45 -1,1 0,9.39 7.61,17 17,17 0.55,0 1,-0.45 1,-1v-3.49c0,-0.55 -0.45,-1 -1,-1 -1.24,0 -2.45,-0.2 -3.57,-0.57 -0.1,-0.04 -0.21,-0.05 -0.31,-0.05 -0.26,0 -0.51,0.1 -0.71,0.29l-2.2,2.2c-2.83,-1.45 -5.15,-3.76 -6.59,-6.59l2.2,-2.2c0.28,-0.28 0.36,-0.67 0.25,-1.02C8.7,6.45 8.5,5.25 8.5,4c0,-0.55 -0.45,-1 -1,-1z"],"KEY_AWAY":[24,"M21,10h-8.35C11.83,7.67 9.61,6 7,6c-3.31,0 -6,2.69 -6,6s2.69,6 6,6c2.61,0 4.83,-1.67 5.65,-4H13l2,2l2,-2l2,2l4,-4.04L21,10zM7,15c-1.65,0 -3,-1.35 -3,-3c0,-1.65 1.35,-3 3,-3s3,1.35 3,3C10,13.65 8.65,15 7,15z"],"LOCKED":[24,"M18,8h-1L17,6c0,-2.76 -2.24,-5 -5,-5S7,3.24 7,6v2L6,8c-1.1,0 -2,0.9 -2,2v10c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2L20,10c0,-1.1 -0.9,-2 -2,-2zM9,6c0,-1.66 1.34,-3 3,-3s3,1.34 3,3v2L9,8L9,6zM18,20L6,20L6,10h12v10zM12,17c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2z"],"MEDIA_PLAYING":[24,"M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10s10,-4.48 10,-10S17.52,2 12,2zM12,20c-4.41,0 -8,-3.59 -8,-8s3.59,-8 8,-8s8,3.59 8,8S16.41,20 12,20zM9.5,16.5l7,-4.5l-7,-4.5V16.5z"],"NIGHT":[24,"M9.37,5.51C9.19,6.15 9.1,6.82 9.1,7.5c0,4.08 3.32,7.4 7.4,7.4c0.68,0 1.35,-0.09 1.99,-0.27C17.45,17.19 14.93,19 12,19c-3.86,0 -7,-3.14 -7,-7C5,9.07 6.81,6.55 9.37,5.51zM12,3c-4.97,0 -9,4.03 -9,9s4.03,9 9,9s9,-4.03 9,-9c0,-0.46 -0.04,-0.92 -0.1,-1.36c-0.98,1.37 -2.58,2.26 -4.4,2.26c-2.98,0 -5.4,-2.42 -5.4,-5.4c0,-1.81 0.89,-3.42 2.26,-4.4C12.92,3.04 12.46,3 12,3L12,3z"],"ODOMETER":[24,"M20.5,3l-0.16,0.03L15,5.1 9,3 3.36,4.9c-0.21,0.07 -0.36,0.25 -0.36,0.48L3,20.5c0,0.28 0.22,0.5 0.5,0.5l0.16,-0.03L9,18.9l6,2.1 5.64,-1.9c0.21,-0.07 0.36,-0.25 0.36,-0.48L21,3.5c0,-0.28 -0.22,-0.5 -0.5,-0.5zM10,5.47l4,1.4v11.66l-4,-1.4L10,5.47zM5,6.46l3,-1.01v11.7l-3,1.16L5,6.46zM19,17.54l-3,1.01L16,6.86l3,-1.16v11.84z"],"ONE_PEDAL":[24,"M8,2h8a2,2 0,0 1,2 2v12a2,2 0,0 1,-2 2h-8a2,2 0,0 1,-2 -2v-12a2,2 0,0 1,2 -2zM9,5.5h6v1.8h-6zM9,9.1h6v1.8h-6zM9,12.7h6v1.8h-6zM10,19h4v3h-4z",1],"OUTSIDE_TEMP":[24,"M15,13V5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v8c-1.21,0.91 -2,2.37 -2,4c0,2.76 2.24,5 5,5s5,-2.24 5,-5C17,15.37 16.21,13.91 15,13zM11,11V5c0,-0.55 0.45,-1 1,-1s1,0.45 1,1v1h-1v1h1v1v1h-1v1h1v1H11z"],"OVERSPEED_ALARM":[24,"M12,22c1.1,0 2,-0.9 2,-2h-4c0,1.1 0.9,2 2,2zM18,16v-5c0,-3.07 -1.63,-5.64 -4.5,-6.32L13.5,4c0,-0.83 -0.67,-1.5 -1.5,-1.5s-1.5,0.67 -1.5,1.5v0.68C7.64,5.36 6,7.92 6,11v5l-2,2v1h16v-1l-2,-2zM16,17L8,17v-6c0,-2.48 1.51,-4.5 4,-4.5s4,2.02 4,4.5v6z"],"PLUGGED":[24,"M16,9v4.66l-3.5,3.51V19h-1v-1.83L8,13.65V9h8m0,-6h-2v4h-4V3H8v4h-0.01C6.9,6.99 6,7.89 6,8.98v5.52L9.5,18v3h5v-3l3.5,-3.51V9c0,-1.1 -0.9,-2 -2,-2V3z"],"POWER":[24,"M11,21h-1l1,-7H7.5c-0.88,0 -0.33,-0.75 -0.31,-0.78C8.48,10.94 10.42,7.54 13.01,3h1l-1,7h3.51c0.4,0 0.62,0.19 0.4,0.66C12.97,17.55 11,21 11,21z"],"PROFILE":[24,"M12,6c1.1,0 2,0.9 2,2s-0.9,2 -2,2 -2,-0.9 -2,-2 0.9,-2 2,-2m0,10c2.7,0 5.8,1.29 6,2L6,18c0.23,-0.72 3.31,-2 6,-2m0,-12C9.79,4 8,5.79 8,8s1.79,4 4,4 4,-1.79 4,-4 -1.79,-4 -4,-4zM12,14c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z"],"PROJECTION":[24,"M16,1L8,1C6.34,1 5,2.34 5,4v16c0,1.66 1.34,3 3,3h8c1.66,0 3,-1.34 3,-3L19,4c0,-1.66 -1.34,-3 -3,-3zM14,21h-4v-1h4v1zM17.25,18L6.75,18L6.75,4h10.5v14z"],"RANGE":[24,"M18.92,2.01C18.72,1.42 18.16,1 17.5,1h-11C5.84,1 5.29,1.42 5.08,2.01L3,8v8c0,0.55 0.45,1 1,1h1c0.55,0 1,-0.45 1,-1v-1h12v1c0,0.55 0.45,1 1,1h1c0.55,0 1,-0.45 1,-1V8L18.92,2.01zM6.85,3h10.29l1.08,3.11H5.77L6.85,3zM19,13H5V8h14V13z M7.5,10.5m-1.5,0a1.5,1.5 0,1 1,3 0a1.5,1.5 0,1 1,-3 0 M16.5,10.5m-1.5,0a1.5,1.5 0,1 1,3 0a1.5,1.5 0,1 1,-3 0 M7,20l4,0l0,-2l6,3l-4,0l0,2z"],"READY":[24,"M13,3h-2v10h2L13,3zM17.83,5.17l-1.42,1.42C17.99,7.86 19,9.81 19,12c0,3.87 -3.13,7 -7,7s-7,-3.13 -7,-7c0,-2.19 1.01,-4.14 2.58,-5.42L6.17,5.17C4.23,6.82 3,9.26 3,12c0,4.97 4.03,9 9,9s9,-4.03 9,-9c0,-2.74 -1.23,-5.18 -3.17,-6.83z"],"RECIRC":[24,"M7,7h10v3l4,-4 -4,-4v3L5,5v6h2L7,7zM17,17L7,17v-3l-4,4 4,4v-3h12v-6h-2v4z"],"REGEN":[24,"M12,4L12,1L8,5l4,4L12,6c3.31,0 6,2.69 6,6 0,1.01 -0.25,1.97 -0.7,2.8l1.46,1.46C19.54,15.03 20,13.57 20,12c0,-4.42 -3.58,-8 -8,-8zM12,18c-3.31,0 -6,-2.69 -6,-6 0,-1.01 0.25,-1.97 0.7,-2.8L5.24,7.74C4.46,8.97 4,10.43 4,12c0,4.42 3.58,8 8,8v3l4,-4 -4,-4v3z"],"SEAT_HEAT_LEFT":[960,"M801,502L735,458L748,437Q754,428 757,418.5Q760,409 760,398Q760,384 755,371Q750,358 740,348Q719,327 707.5,299.5Q696,272 696,242Q696,219 702.5,198Q709,177 721,158L734,138L801,182L787,203Q781,212 778.5,221.5Q776,231 776,242Q776,256 781,269Q786,282 796,292Q817,313 828.5,340.5Q840,368 840,398Q840,421 833.5,442Q827,463 815,482L801,502ZM633,502L567,458L580,437Q586,428 589,418.5Q592,409 592,398Q592,384 587,371Q582,358 572,348Q551,327 539.5,299.5Q528,272 528,242Q528,219 534.5,198Q541,177 553,158L566,138L633,182L619,203Q613,212 610.5,221.5Q608,231 608,242Q608,256 613,269Q618,282 628,292Q649,313 660.5,340.5Q672,368 672,398Q672,421 665.5,442Q659,463 647,482L633,502ZM466,502L399,458L413,437Q419,428 422,418.5Q425,409 425,398Q425,384 419.5,371Q414,358 404,348Q383,327 371.5,299.5Q360,272 360,242Q360,219 366,198Q372,177 385,158L399,138L466,182L452,203Q446,211 443,221Q440,231 440,242Q440,256 445,269Q450,282 460,292Q481,313 492.5,340.5Q504,368 504,398Q504,421 497.5,442Q491,463 479,482L466,502ZM302,840Q275,840 254,823.5Q233,807 225,781L129,408Q125,393 122.5,377.5Q120,362 120,346Q120,318 126.5,291Q133,264 146,239Q155,221 171.5,210.5Q188,200 208,200Q231,200 248,217Q265,234 265,257Q265,268 261,278Q257,288 249,296Q230,316 226.5,342.5Q223,369 234,394L254,436Q283,499 301.5,566Q320,633 320,703L320,747Q337,736 356,728Q375,720 396,720L600,720Q634,720 657.5,743.5Q681,767 681,800L681,840L302,840Z"],"SEAT_HEAT_RIGHT":[960,"M561,502L495,458L508,437Q514,428 517,418.5Q520,409 520,398Q520,384 514.5,371Q509,358 499,348Q478,327 467,299.5Q456,272 456,242Q456,219 462.5,198Q469,177 481,158L494,138L561,182L547,203Q541,212 538,221.5Q535,231 535,242Q535,256 540.5,269Q546,282 556,292Q577,313 588,340.5Q599,368 599,398Q599,421 593,442Q587,463 575,482L561,502ZM393,502L327,458L340,437Q346,428 349,418.5Q352,409 352,398Q352,384 346.5,371Q341,358 331,348Q310,327 299,299.5Q288,272 288,242Q288,219 294.5,198Q301,177 313,158L326,138L393,182L379,203Q373,212 370,221.5Q367,231 367,242Q367,256 372.5,269Q378,282 388,292Q409,313 420,340.5Q431,368 431,398Q431,421 425,442Q419,463 407,482L393,502ZM225,502L159,458L173,437Q179,428 181.5,418.5Q184,409 184,398Q184,384 179,371Q174,358 164,348Q143,327 131.5,299.5Q120,272 120,242Q120,219 126,198Q132,177 145,158L159,138L225,182L211,203Q205,211 202,221Q199,231 199,242Q199,256 204.5,269Q210,282 220,292Q241,313 252.5,340.5Q264,368 264,398Q264,421 257.5,442Q251,463 239,482L225,502ZM279,840L279,800Q279,767 302,743.5Q325,720 359,720L563,720Q584,720 603,728Q622,736 639,747L639,703Q639,633 658,566Q677,499 706,436L725,394Q736,369 733,342.5Q730,316 711,296Q703,288 699,278Q695,268 695,257Q695,234 711.5,217Q728,200 751,200Q771,200 788,210.5Q805,221 814,239Q827,264 833.5,291Q840,318 840,346Q840,362 838,377.5Q836,393 831,408L735,781Q727,807 705.5,823.5Q684,840 657,840L279,840Z"],"SOC":[24,"M17,5v16c0,0.55 -0.45,1 -1,1H8c-0.55,0 -1,-0.45 -1,-1V5c0,-0.55 0.45,-1 1,-1h2V2h4v2h2C16.55,4 17,4.45 17,5zM15,6H9v4h6V6z"],"SPEED":[24,"M20.38,8.57l-1.23,1.85a8,8 0,0 1,-0.22 7.58H5.07A8,8 0,0 1,15.58 6.85l1.85,-1.23A10,10 0,0 0,3.35 19a2,2 0,0 0,1.72 1h13.85a2,2 0,0 0,1.74 -1,10 10,0 0,0 -0.27,-10.44z M10.59,15.41a2,2 0,0 0,2.83 0l5.66,-8.49 -8.49,5.66a2,2 0,0 0,0 2.83z"],"STEERING_HEAT":[960,"M881,382L815,338L828,317Q834,308 837,298.5Q840,289 840,278Q840,264 835,251Q830,238 820,228Q799,207 787.5,179.5Q776,152 776,122Q776,99 782.5,78Q789,57 801,38L814,18L881,62L867,83Q861,92 858.5,101.5Q856,111 856,122Q856,136 861,149Q866,162 876,172Q897,193 908.5,220.5Q920,248 920,278Q920,301 913.5,322Q907,343 895,362L881,382ZM713,382L647,338L660,317Q666,308 669,298.5Q672,289 672,278Q672,264 667,251Q662,238 652,228Q631,207 619.5,179.5Q608,152 608,122Q608,99 614.5,78Q621,57 633,38L646,18L713,62L699,83Q693,92 690.5,101.5Q688,111 688,122Q688,136 693,149Q698,162 708,172Q729,193 740.5,220.5Q752,248 752,278Q752,301 745.5,322Q739,343 727,362L713,382ZM520,797Q629,783 706,706Q783,629 797,520L640,520L520,670L520,797ZM546,382L479,338L493,317Q499,308 502,298.5Q505,289 505,278Q505,264 499.5,251Q494,238 484,228Q463,207 451.5,179.5Q440,152 440,122Q440,99 446,78Q452,57 465,38L479,18L546,62L532,83Q526,91 523,101Q520,111 520,122Q520,136 525,149Q530,162 540,172Q561,193 572.5,220.5Q584,248 584,278Q584,301 577.5,322Q571,343 559,362L546,382ZM163,520Q177,629 254,706Q331,783 440,797L440,670L320,520L163,520ZM163,440L878,440Q879,450 879.5,460Q880,470 880,480Q880,563 848.5,636Q817,709 763,763Q709,817 636,848.5Q563,880 480,880Q397,880 324,848.5Q251,817 197,763Q143,709 111.5,636Q80,563 80,480Q80,345 159,240.5Q238,136 360,98L360,184Q281,216 227.5,283.5Q174,351 163,440Z"],"SUN_UP":[24,"M6.76,4.84l-1.8,-1.79 -1.41,1.41 1.79,1.79zM1,10.5h3v2L1,12.5zM11,0.55h2L13,3.5h-2zM19.04,3.045l1.408,1.407 -1.79,1.79 -1.407,-1.408zM17.24,18.16l1.79,1.8 1.41,-1.41 -1.8,-1.79zM20,10.5h3v2h-3zM12,5.5c-3.31,0 -6,2.69 -6,6s2.69,6 6,6 6,-2.69 6,-6 -2.69,-6 -6,-6zM12,15.5c-2.21,0 -4,-1.79 -4,-4s1.79,-4 4,-4 4,1.79 4,4 -1.79,4 -4,4zM11,19.5h2v2.95h-2zM3.55,18.54l1.41,1.41 1.79,-1.8 -1.41,-1.41z"],"TIME":[24,"M11.99,2C6.47,2 2,6.48 2,12s4.47,10 9.99,10C17.52,22 22,17.52 22,12S17.52,2 11.99,2zM12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8zM12.5,7L11,7v6l5.25,3.15 0.75,-1.23 -4.5,-2.67z"],"TRIP_AVERAGE":[24,"M10,20h4L14,4h-4v16zM4,20h4v-8L4,12v8zM16,9v11h4L20,9h-4z"],"TRIP_DISTANCE":[24,"M19,15.18V7c0,-2.21 -1.79,-4 -4,-4s-4,1.79 -4,4v10c0,1.1 -0.9,2 -2,2s-2,-0.9 -2,-2V8.82C8.16,8.4 9,7.3 9,6c0,-1.66 -1.34,-3 -3,-3S3,4.34 3,6c0,1.3 0.84,2.4 2,2.82V17c0,2.21 1.79,4 4,4s4,-1.79 4,-4V7c0,-1.1 0.9,-2 2,-2s2,0.9 2,2v8.18c-1.16,0.41 -2,1.51 -2,2.82c0,1.66 1.34,3 3,3s3,-1.34 3,-3C21,16.7 20.16,15.6 19,15.18zM6,7C5.45,7 5,6.55 5,6s0.45,-1 1,-1s1,0.45 1,1S6.55,7 6,7zM18,19c-0.55,0 -1,-0.45 -1,-1s0.45,-1 1,-1s1,0.45 1,1S18.55,19 18,19z"],"TRIP_ENERGY":[24,"M12,2.02c-5.51,0 -9.98,4.47 -9.98,9.98s4.47,9.98 9.98,9.98 9.98,-4.47 9.98,-9.98S17.51,2.02 12,2.02zM12,19.98c-4.4,0 -7.98,-3.58 -7.98,-7.98S7.6,4.02 12,4.02 19.98,7.6 19.98,12 16.4,19.98 12,19.98zM12.75,5l-4.5,8.5h3.14L11.39,19l4.36,-8.5h-3z"],"TRIP_REGEN":[24,"M15,10c0,-0.55 0.45,-1 1,-1s1,0.45 1,1c0,0.55 -0.45,1 -1,1S15,10.55 15,10zM8,9h5V7H8V9zM22,7.5v6.97l-2.82,0.94L17.5,21L12,21v-2h-2v2l-5.5,0C4.5,21 2,12.54 2,9.5S4.46,4 7.5,4l5,0c0.91,-1.21 2.36,-2 4,-2C17.33,2 18,2.67 18,3.5c0,0.21 -0.04,0.4 -0.12,0.58c-0.14,0.34 -0.26,0.73 -0.32,1.15l2.27,2.27H22zM20,9.5h-1L15.5,6c0,-0.65 0.09,-1.29 0.26,-1.91C14.79,4.34 14,5.06 13.67,6L7.5,6C5.57,6 4,7.57 4,9.5c0,1.88 1.22,6.65 2.01,9.5L8,19v-2h6v2l2.01,0l1.55,-5.15L20,13.03V9.5z"],"TSR":[24,"M20,10h-3L17,8.86c1.72,-0.45 3,-2 3,-3.86h-3L17,4c0,-0.55 -0.45,-1 -1,-1L8,3c-0.55,0 -1,0.45 -1,1v1L4,5c0,1.86 1.28,3.41 3,3.86L7,10L4,10c0,1.86 1.28,3.41 3,3.86L7,15L4,15c0,1.86 1.28,3.41 3,3.86L7,20c0,0.55 0.45,1 1,1h8c0.55,0 1,-0.45 1,-1v-1.14c1.72,-0.45 3,-2 3,-3.86h-3v-1.14c1.72,-0.45 3,-2 3,-3.86zM15,19L9,19L9,5h6v14zM12,18c0.83,0 1.5,-0.67 1.5,-1.5S12.83,15 12,15s-1.5,0.67 -1.5,1.5 0.67,1.5 1.5,1.5zM12,13.5c0.83,0 1.5,-0.67 1.5,-1.5s-0.67,-1.5 -1.5,-1.5 -1.5,0.67 -1.5,1.5 0.67,1.5 1.5,1.5zM12,9c0.83,0 1.5,-0.67 1.5,-1.5S12.83,6 12,6s-1.5,0.67 -1.5,1.5S11.17,9 12,9z"],"TURN_SIGNAL":[24,"M6.99,11L3,15l3.99,4v-3H14v-2H6.99v-3zM21,9l-3.99,-4v3H10v2h7.01v3L21,9z"],"TYRE_ALERT":[24,"M1,21h22L12,2 1,21zM13,18h-2v-2h2v2zM13,14h-2v-4h2v4z"],"TYRE_PRESSURE_FL":[24,"M19,8c-0.55,0 -1,-0.45 -1,-1c0,-0.28 0.11,-0.53 0.29,-0.71c0.4,-0.4 2.46,-1.04 2.46,-1.04s-0.64,2.06 -1.04,2.46C19.53,7.89 19.28,8 19,8zM20,13v5c0,1.65 -1.35,3 -3,3s-3,-1.35 -3,-3v-2c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1v3c0,1.1 -0.9,2 -2,2H4c-1.1,0 -2,-0.9 -2,-2V5c0,-1.1 0.9,-2 2,-2h6c1.1,0 2,0.9 2,2v8.17c0.31,-0.11 0.65,-0.17 1,-0.17c1.65,0 3,1.35 3,3v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1v-5h-1l0,-1.42c-1.77,-0.77 -3,-2.53 -3,-4.58c0,-2.76 2.24,-5 5,-5s5,2.24 5,5c0,2.05 -1.23,3.81 -3,4.58L21,13H20zM22,7c0,-1.66 -1.34,-3 -3,-3s-3,1.34 -3,3s1.34,3 3,3S22,8.66 22,7zM10,7L8,9V6.17L9.17,5H4.83L6,6.17V9L4,7v2.17l2,2V14l-2,-2v2.17l2,2V19l-2,-2v2h6v-2l-2,2v-2.83l2,-2V12l-2,2v-2.83l2,-2V7z"],"TYRE_PRESSURE_FR":[24,"M19,8c-0.55,0 -1,-0.45 -1,-1c0,-0.28 0.11,-0.53 0.29,-0.71c0.4,-0.4 2.46,-1.04 2.46,-1.04s-0.64,2.06 -1.04,2.46C19.53,7.89 19.28,8 19,8zM20,13v5c0,1.65 -1.35,3 -3,3s-3,-1.35 -3,-3v-2c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1v3c0,1.1 -0.9,2 -2,2H4c-1.1,0 -2,-0.9 -2,-2V5c0,-1.1 0.9,-2 2,-2h6c1.1,0 2,0.9 2,2v8.17c0.31,-0.11 0.65,-0.17 1,-0.17c1.65,0 3,1.35 3,3v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1v-5h-1l0,-1.42c-1.77,-0.77 -3,-2.53 -3,-4.58c0,-2.76 2.24,-5 5,-5s5,2.24 5,5c0,2.05 -1.23,3.81 -3,4.58L21,13H20zM22,7c0,-1.66 -1.34,-3 -3,-3s-3,1.34 -3,3s1.34,3 3,3S22,8.66 22,7zM10,7L8,9V6.17L9.17,5H4.83L6,6.17V9L4,7v2.17l2,2V14l-2,-2v2.17l2,2V19l-2,-2v2h6v-2l-2,2v-2.83l2,-2V12l-2,2v-2.83l2,-2V7z"],"TYRE_PRESSURE_MIN":[24,"M19,8c-0.55,0 -1,-0.45 -1,-1c0,-0.28 0.11,-0.53 0.29,-0.71c0.4,-0.4 2.46,-1.04 2.46,-1.04s-0.64,2.06 -1.04,2.46C19.53,7.89 19.28,8 19,8zM20,13v5c0,1.65 -1.35,3 -3,3s-3,-1.35 -3,-3v-2c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1v3c0,1.1 -0.9,2 -2,2H4c-1.1,0 -2,-0.9 -2,-2V5c0,-1.1 0.9,-2 2,-2h6c1.1,0 2,0.9 2,2v8.17c0.31,-0.11 0.65,-0.17 1,-0.17c1.65,0 3,1.35 3,3v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1v-5h-1l0,-1.42c-1.77,-0.77 -3,-2.53 -3,-4.58c0,-2.76 2.24,-5 5,-5s5,2.24 5,5c0,2.05 -1.23,3.81 -3,4.58L21,13H20zM22,7c0,-1.66 -1.34,-3 -3,-3s-3,1.34 -3,3s1.34,3 3,3S22,8.66 22,7zM10,7L8,9V6.17L9.17,5H4.83L6,6.17V9L4,7v2.17l2,2V14l-2,-2v2.17l2,2V19l-2,-2v2h6v-2l-2,2v-2.83l2,-2V12l-2,2v-2.83l2,-2V7z"],"TYRE_PRESSURE_RL":[24,"M19,8c-0.55,0 -1,-0.45 -1,-1c0,-0.28 0.11,-0.53 0.29,-0.71c0.4,-0.4 2.46,-1.04 2.46,-1.04s-0.64,2.06 -1.04,2.46C19.53,7.89 19.28,8 19,8zM20,13v5c0,1.65 -1.35,3 -3,3s-3,-1.35 -3,-3v-2c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1v3c0,1.1 -0.9,2 -2,2H4c-1.1,0 -2,-0.9 -2,-2V5c0,-1.1 0.9,-2 2,-2h6c1.1,0 2,0.9 2,2v8.17c0.31,-0.11 0.65,-0.17 1,-0.17c1.65,0 3,1.35 3,3v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1v-5h-1l0,-1.42c-1.77,-0.77 -3,-2.53 -3,-4.58c0,-2.76 2.24,-5 5,-5s5,2.24 5,5c0,2.05 -1.23,3.81 -3,4.58L21,13H20zM22,7c0,-1.66 -1.34,-3 -3,-3s-3,1.34 -3,3s1.34,3 3,3S22,8.66 22,7zM10,7L8,9V6.17L9.17,5H4.83L6,6.17V9L4,7v2.17l2,2V14l-2,-2v2.17l2,2V19l-2,-2v2h6v-2l-2,2v-2.83l2,-2V12l-2,2v-2.83l2,-2V7z"],"TYRE_PRESSURE_RR":[24,"M19,8c-0.55,0 -1,-0.45 -1,-1c0,-0.28 0.11,-0.53 0.29,-0.71c0.4,-0.4 2.46,-1.04 2.46,-1.04s-0.64,2.06 -1.04,2.46C19.53,7.89 19.28,8 19,8zM20,13v5c0,1.65 -1.35,3 -3,3s-3,-1.35 -3,-3v-2c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1v3c0,1.1 -0.9,2 -2,2H4c-1.1,0 -2,-0.9 -2,-2V5c0,-1.1 0.9,-2 2,-2h6c1.1,0 2,0.9 2,2v8.17c0.31,-0.11 0.65,-0.17 1,-0.17c1.65,0 3,1.35 3,3v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1v-5h-1l0,-1.42c-1.77,-0.77 -3,-2.53 -3,-4.58c0,-2.76 2.24,-5 5,-5s5,2.24 5,5c0,2.05 -1.23,3.81 -3,4.58L21,13H20zM22,7c0,-1.66 -1.34,-3 -3,-3s-3,1.34 -3,3s1.34,3 3,3S22,8.66 22,7zM10,7L8,9V6.17L9.17,5H4.83L6,6.17V9L4,7v2.17l2,2V14l-2,-2v2.17l2,2V19l-2,-2v2h6v-2l-2,2v-2.83l2,-2V12l-2,2v-2.83l2,-2V7z"],"TYRE_TEMP_FL":[24,"M19,8c-0.55,0 -1,-0.45 -1,-1c0,-0.28 0.11,-0.53 0.29,-0.71c0.4,-0.4 2.46,-1.04 2.46,-1.04s-0.64,2.06 -1.04,2.46C19.53,7.89 19.28,8 19,8zM20,13v5c0,1.65 -1.35,3 -3,3s-3,-1.35 -3,-3v-2c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1v3c0,1.1 -0.9,2 -2,2H4c-1.1,0 -2,-0.9 -2,-2V5c0,-1.1 0.9,-2 2,-2h6c1.1,0 2,0.9 2,2v8.17c0.31,-0.11 0.65,-0.17 1,-0.17c1.65,0 3,1.35 3,3v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1v-5h-1l0,-1.42c-1.77,-0.77 -3,-2.53 -3,-4.58c0,-2.76 2.24,-5 5,-5s5,2.24 5,5c0,2.05 -1.23,3.81 -3,4.58L21,13H20zM22,7c0,-1.66 -1.34,-3 -3,-3s-3,1.34 -3,3s1.34,3 3,3S22,8.66 22,7zM10,7L8,9V6.17L9.17,5H4.83L6,6.17V9L4,7v2.17l2,2V14l-2,-2v2.17l2,2V19l-2,-2v2h6v-2l-2,2v-2.83l2,-2V12l-2,2v-2.83l2,-2V7z"],"TYRE_TEMP_FR":[24,"M19,8c-0.55,0 -1,-0.45 -1,-1c0,-0.28 0.11,-0.53 0.29,-0.71c0.4,-0.4 2.46,-1.04 2.46,-1.04s-0.64,2.06 -1.04,2.46C19.53,7.89 19.28,8 19,8zM20,13v5c0,1.65 -1.35,3 -3,3s-3,-1.35 -3,-3v-2c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1v3c0,1.1 -0.9,2 -2,2H4c-1.1,0 -2,-0.9 -2,-2V5c0,-1.1 0.9,-2 2,-2h6c1.1,0 2,0.9 2,2v8.17c0.31,-0.11 0.65,-0.17 1,-0.17c1.65,0 3,1.35 3,3v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1v-5h-1l0,-1.42c-1.77,-0.77 -3,-2.53 -3,-4.58c0,-2.76 2.24,-5 5,-5s5,2.24 5,5c0,2.05 -1.23,3.81 -3,4.58L21,13H20zM22,7c0,-1.66 -1.34,-3 -3,-3s-3,1.34 -3,3s1.34,3 3,3S22,8.66 22,7zM10,7L8,9V6.17L9.17,5H4.83L6,6.17V9L4,7v2.17l2,2V14l-2,-2v2.17l2,2V19l-2,-2v2h6v-2l-2,2v-2.83l2,-2V12l-2,2v-2.83l2,-2V7z"],"TYRE_TEMP_MAX":[24,"M19,8c-0.55,0 -1,-0.45 -1,-1c0,-0.28 0.11,-0.53 0.29,-0.71c0.4,-0.4 2.46,-1.04 2.46,-1.04s-0.64,2.06 -1.04,2.46C19.53,7.89 19.28,8 19,8zM20,13v5c0,1.65 -1.35,3 -3,3s-3,-1.35 -3,-3v-2c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1v3c0,1.1 -0.9,2 -2,2H4c-1.1,0 -2,-0.9 -2,-2V5c0,-1.1 0.9,-2 2,-2h6c1.1,0 2,0.9 2,2v8.17c0.31,-0.11 0.65,-0.17 1,-0.17c1.65,0 3,1.35 3,3v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1v-5h-1l0,-1.42c-1.77,-0.77 -3,-2.53 -3,-4.58c0,-2.76 2.24,-5 5,-5s5,2.24 5,5c0,2.05 -1.23,3.81 -3,4.58L21,13H20zM22,7c0,-1.66 -1.34,-3 -3,-3s-3,1.34 -3,3s1.34,3 3,3S22,8.66 22,7zM10,7L8,9V6.17L9.17,5H4.83L6,6.17V9L4,7v2.17l2,2V14l-2,-2v2.17l2,2V19l-2,-2v2h6v-2l-2,2v-2.83l2,-2V12l-2,2v-2.83l2,-2V7z"],"TYRE_TEMP_RL":[24,"M19,8c-0.55,0 -1,-0.45 -1,-1c0,-0.28 0.11,-0.53 0.29,-0.71c0.4,-0.4 2.46,-1.04 2.46,-1.04s-0.64,2.06 -1.04,2.46C19.53,7.89 19.28,8 19,8zM20,13v5c0,1.65 -1.35,3 -3,3s-3,-1.35 -3,-3v-2c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1v3c0,1.1 -0.9,2 -2,2H4c-1.1,0 -2,-0.9 -2,-2V5c0,-1.1 0.9,-2 2,-2h6c1.1,0 2,0.9 2,2v8.17c0.31,-0.11 0.65,-0.17 1,-0.17c1.65,0 3,1.35 3,3v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1v-5h-1l0,-1.42c-1.77,-0.77 -3,-2.53 -3,-4.58c0,-2.76 2.24,-5 5,-5s5,2.24 5,5c0,2.05 -1.23,3.81 -3,4.58L21,13H20zM22,7c0,-1.66 -1.34,-3 -3,-3s-3,1.34 -3,3s1.34,3 3,3S22,8.66 22,7zM10,7L8,9V6.17L9.17,5H4.83L6,6.17V9L4,7v2.17l2,2V14l-2,-2v2.17l2,2V19l-2,-2v2h6v-2l-2,2v-2.83l2,-2V12l-2,2v-2.83l2,-2V7z"],"TYRE_TEMP_RR":[24,"M19,8c-0.55,0 -1,-0.45 -1,-1c0,-0.28 0.11,-0.53 0.29,-0.71c0.4,-0.4 2.46,-1.04 2.46,-1.04s-0.64,2.06 -1.04,2.46C19.53,7.89 19.28,8 19,8zM20,13v5c0,1.65 -1.35,3 -3,3s-3,-1.35 -3,-3v-2c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1v3c0,1.1 -0.9,2 -2,2H4c-1.1,0 -2,-0.9 -2,-2V5c0,-1.1 0.9,-2 2,-2h6c1.1,0 2,0.9 2,2v8.17c0.31,-0.11 0.65,-0.17 1,-0.17c1.65,0 3,1.35 3,3v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1v-5h-1l0,-1.42c-1.77,-0.77 -3,-2.53 -3,-4.58c0,-2.76 2.24,-5 5,-5s5,2.24 5,5c0,2.05 -1.23,3.81 -3,4.58L21,13H20zM22,7c0,-1.66 -1.34,-3 -3,-3s-3,1.34 -3,3s1.34,3 3,3S22,8.66 22,7zM10,7L8,9V6.17L9.17,5H4.83L6,6.17V9L4,7v2.17l2,2V14l-2,-2v2.17l2,2V19l-2,-2v2h6v-2l-2,2v-2.83l2,-2V12l-2,2v-2.83l2,-2V7z"],"VOLUME":[24,"M3,9v6h4l5,5L12,4L7,9L3,9zM10,8.83v6.34L7.83,13L5,13v-2h2.83L10,8.83zM16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02zM14,3.23v2.06c2.89,0.86 5,3.54 5,6.71s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77 0,-4.28 -2.99,-7.86 -7,-8.77z"],"WIFI_ON":[24,"M1,9l2,2c4.97,-4.97 13.03,-4.97 18,0l2,-2C16.93,2.93 7.08,2.93 1,9zM9,17l3,3 3,-3c-1.65,-1.66 -4.34,-1.66 -6,0zM5,13l2,2c2.76,-2.76 7.24,-2.76 10,0l2,-2C15.14,9.14 8.87,9.14 5,13z"],"WIFI_SSID":[24,"M1,9l2,2c4.97,-4.97 13.03,-4.97 18,0l2,-2C16.93,2.93 7.08,2.93 1,9zM9,17l3,3 3,-3c-1.65,-1.66 -4.34,-1.66 -6,0zM5,13l2,2c2.76,-2.76 7.24,-2.76 10,0l2,-2C15.14,9.14 8.87,9.14 5,13z"]};
  /** Pictogramme d'une case : le symbole choisi (« sym:<nom> », 2026-11-26), sinon celui de l'information. */
  function clIcoOf(info, ref) {
    const n = ref && ref.startsWith('sym:') ? ref.slice(4) : null;
    if (n && FL_SYM[n]) return [24, FL_SYM[n].join(' ')];
    return CL_INFO_ICON[info] || CL_INFO_ICON.TIME;
  }
  /** Le pictogramme en SVG autonome (listes de choix). */
  const clIcoSvg = (ico, cls = 'ico') => '<svg class="' + cls + '" viewBox="0 0 ' + ico[0] + ' ' + ico[0] + '" aria-hidden="true"><path fill="currentColor"' +
    (ico[2] ? ' fill-rule="evenodd"' : '') + ' d="' + ico[1] + '"/></svg>';
  /** La disposition d'un profil, ou celle d'avant : pastille en Info 1, moyenne et récupération en bas. */
  function clLayoutOf(cfg) {
    const c = cfg || state.settings;
    if (c.clusterLayout) return c.clusterLayout;
    const pill = c.clusterPill || 'profile';
    return { gauge: 'middle', slots: [pill === 'none' ? null : { info: pill === 'mode' ? 'DRIVE_MODE' : 'PROFILE', style: 'pill' }, null,
      { info: 'TRIP_AVERAGE', style: 'label', unit: c.clusterAvg || c.clusterUnit || 'wh' }, { info: 'TRIP_REGEN', style: 'label', unit: 'wh' }] };
  }
  /** Places (ClusterLayouts.geometry) : rangées de 40 px ; une rangée vide disparaît, sauf en édition. */
  function clGeo(L, edit) {
    if (L.noGauge) {
      // Sans jauge : Info 1-2 en haut, 3-4 en bas, les rangées du centre se partagent le reste (ClusterLayouts.grid).
      const s = clSlots(L), used = (r) => edit || s[r * 2] || s[r * 2 + 1], cells = [];
      const row = (r, y, h) => {
        if (s[r * 2]?.wide && !s[r * 2 + 1]) cells.push({ slot: r * 2, x: 4, y, w: 252, h });
        else cells.push({ slot: r * 2, x: 4, y, w: 124, h }, { slot: r * 2 + 1, x: 132, y, w: 124, h });
      };
      const haut = used(0) ? 40 : 0, bas = used(1) ? 40 : 0, centre = [2, 3, 4].filter(used), h = (260 - haut - bas) / Math.max(1, centre.length);
      if (haut) row(0, 0, 40);
      centre.forEach((r, i) => row(r, haut + i * h, h));
      if (bas) row(1, 220, 40);
      return { cells, gauge: null };
    }
    const sl = L.slots || [], A = edit || sl[0] || sl[1], B = edit || sl[2] || sl[3];
    const order = L.gauge === 'top' ? 'GAB' : L.gauge === 'bottom' ? 'ABG' : 'AGB';
    const rows = order.split('').filter((x) => x === 'G' || (x === 'A' ? A : B)), gh = 260 - (rows.length - 1) * 40, out = { cells: [], gauge: null };
    let y = 0;
    rows.forEach((x) => {
      if (x === 'G') { out.gauge = { y, h: gh }; y += gh; return; }
      const base = x === 'A' ? 0 : 2;
      if (sl[base]?.wide && !sl[base + 1]) out.cells.push({ slot: base, x: 4, y, w: 252, h: 40 });
      else out.cells.push({ slot: base, x: 4, y, w: 124, h: 40 }, { slot: base + 1, x: 132, y, w: 124, h: 40 });
      y += 40;
    });
    return out;
  }
  /** Ce que chaque case affiche, prêt à dessiner. */
  function clBlocks(L, d) {
    const c = car(), hpU = S('cluster_unit_hp');
    return (L.slots || []).map((b) => {
      if (!b) return null;
      const st = clStyleOf(b), mi = clBlockMiles(b, d.mi), factor = mi ? MI_KM : 1, dist = mi ? 'mi' : 'km';
      // Compteurs de trajet : ceux de la période choisie pour la case (READY par défaut).
      let dd = tripPeriodOk(b.info) ? tripOf(d, b.period) : d;
      const zk = (state.settings.clusterShown || '') + ':' + (L.slots || []).indexOf(b), z = state.clZero && state.clZero[zk];
      if (z && tripPeriodOk(b.info)) {
        if (z.pending) Object.assign(z, { pending: false, km: dd.km || 0, kwh: dd.kwh || 0, regenWh: dd.regenWh || 0 });
        const km = Math.max(0, (dd.km || 0) - z.km), kwh = Math.max(0, (dd.kwh || 0) - z.kwh), regenWh = Math.max(0, (dd.regenWh || 0) - z.regenWh);
        dd = { ...dd, km, kwh, regenWh, avgWh: km < 0.2 ? null : (kwh * 1000 - regenWh) / km };
      }
      // Pas de « -0 » : une énergie nette presque nulle s'affiche 0.
      const energy = (kwh, sign) => { if (kwh == null) return ['–', null]; if (Math.abs(kwh) < 0.005) kwh = 0;
        return b.unit === 'wh' ? [sign + Math.round(kwh * 1000), 'Wh'] : [sign + kwh.toLocaleString(clLoc(), { minimumFractionDigits: 2, maximumFractionDigits: 2 }), 'kWh']; };
      const label = st === 'label' ? (CL_SHORT[b.info] ? S(CL_SHORT[b.info]) : clInfoName(b.info)) : null;
      let value = ['–', null], col = null, pill = null;
      switch (b.info) {
        case 'PROFILE': { const p = d.profile ?? activeProfile(), n = p ? p.name.trim() : '–'; value = [n, null];
          if (st === 'pill') pill = { text: n.toLocaleUpperCase(appLang()), mode: p && catOn(p, 'drive') ? p.driveMode : c.driveMode }; break; }
        case 'DRIVE_MODE': value = [DRIVE_LABEL[c.driveMode] || c.driveMode, null]; if (st === 'pill') pill = { text: value[0].toUpperCase(), mode: c.driveMode }; break;
        case 'TRIP_AVERAGE': value = clAvg(dd.avgWh, b.unit || 'wh', mi); break;
        case 'TRIP_REGEN': value = energy(dd.regenWh == null ? null : dd.regenWh / 1000, '+'); col = L.regenColor || CL.accent; break;
        case 'TRIP_DISTANCE': if (dd.km != null) value = [cl1(dd.km / factor), dist]; break;
        case 'TRIP_SPEED': { const v = tripSpeed(dd.km, b.period); value = v == null ? ['—', null] : [String(Math.round(v / factor)), mi ? 'mph' : 'km/h']; break; }
        // Énergie consommée (2026-11-21) : brute par défaut ; nette = récupération déduite, peut être négative.
        case 'TRIP_ENERGY': value = energy(dd.kwh == null ? null : b.net ? dd.kwh - (dd.regenWh || 0) / 1000 : dd.kwh, ''); break;
        // Coût du trajet (2026-12-11) : l'énergie de la période × le prix moyen des charges ; nette par défaut. Pas de « -0,00 ».
        case 'TRIP_COST': if (dd.kwh != null) {
          const cost = (tripNet(b) ? dd.kwh - (dd.regenWh || 0) / 1000 : dd.kwh) * tripPrice();
          value = [(Math.abs(cost) < 0.005 ? 0 : cost).toLocaleString(clLoc(), { minimumFractionDigits: 2, maximumFractionDigits: 2 }), state.stats.currency];
        } break;
        case 'DRIVE_MINUTES': { const v = chronoPeriod(b.period, b.seconds); value = Array.isArray(v) ? v : [v, null]; break; }
        case 'ODOMETER': value = [Math.round(c.odo / factor).toLocaleString(clLoc()), dist]; break;
        // Signée, comme dans l'application : négative en récupération.
        case 'POWER': value = d.kw == null ? ['–', null] : b.unit === 'hp' ? [String(Math.round(d.kw * CH_KW)), hpU] : [(d.kw <= -0.05 ? '-' : '') + clKw(d.kw), 'kW']; break;
        // Consommation en direct (2026-12-14) : le calcul de la jauge ; négative et colorée en récupération. Sous 5 km/h
        // (2026-12-20) : la puissance en kW, signée, en blanc ; en roulant, la couleur de sa tranche si l'option est active.
        case 'LIVE_CONSUMPTION': { const v = d.kmh ?? c.speed; if (d.kw == null) break;
          if (v < 5) { const t = clKw(d.kw); value = [(d.kw < 0 && /[1-9]/.test(t) ? '-' : '') + t, 'kW']; break; }
          const wh = d.kw * 1000 / v * factor, x = b.unit === 'wh' ? String(Math.round(Math.abs(wh))) : Math.abs(wh) / 10 < 99.95 ? cl1(Math.abs(wh) / 10) : String(Math.round(Math.abs(wh) / 10));
          const neg = wh < 0 && /[1-9]/.test(x); value = [(neg ? '-' : '') + x, (b.unit === 'wh' ? 'Wh/' : 'kWh/100 ') + dist];
          col = neg ? L.regenColor || CL.accent : ccColor(d.kw * 1000 / v, ccPalette()); break; }
        case 'SOC': value = [String(Math.round(c.soc)), '%']; break;
        case 'RANGE': value = [String(Math.round(rangeKm(c.soc) / factor)), dist]; break;
        case 'SPEED': value = [String(Math.round((d.kmh ?? c.speed) / factor)), mi ? 'mph' : 'km/h']; break;
        case 'OUTSIDE_TEMP': value = [c.outside.toLocaleString(clLoc(), { minimumFractionDigits: 1, maximumFractionDigits: 1 }), '°C']; break;
        case 'TIME': value = [shownHM(), null]; break;
        case 'ALTITUDE': value = altTxt(mi); break;
        default: if (CL_SIG[b.info]) value = CL_SIG[b.info][1](c); else if (TYRE_SIG[b.info]) value = tyreValue(b.info);
      }
      // Couleur de la valeur (2026-11-22) : le chiffre seul, jamais sur « – » ; elle remplace celle de la récupération.
      // Consommation en direct avec les couleurs par tranches (2026-12-20) : la couleur fixe est ignorée.
      const fixed = b.color && !(b.info === 'LIVE_CONSUMPTION' && ccCfg().on) ? b.color : null;
      return { style: st, info: b.info, icon: b.icon, size: b.size, label, value, col: fixed && !pill && value[0] !== '–' ? fixed : col, pill };
    });
  }
  /** Valeur, unité et libellé d'une case du centre (ClusterLayouts.centerText) : plus grands si elle est haute et large. */
  function clCenterText(size, h, wide) {
    const [s, m, l] = wide && h >= 150 ? [34, 46, 60] : wide && h >= 80 ? [24, 34, 46] : h >= 80 ? [20, 28, 36] : [17, 23, 29];
    const v = size === 'S' ? s : size === 'L' ? l : m;
    return [v, clamp(v * 0.5, 11, 24), h >= 80 ? 13 : 12];
  }
  /** Une case du centre, sans jauge (ClusterGaugeView.blocCentre) : les mêmes affichages, en plus grand et au milieu. */
  function clCenterSvg(b, c) {
    const cx = c.x + c.w / 2, mid = c.y + c.h / 2, dispo = c.w - 10;
    if (b.pill) {
      const col = MODE_COL[b.pill.mode] || CL.text2, name = b.pill.text.length > 8 ? b.pill.text.slice(0, 7) + '…' : b.pill.text, w = name.length * 7.7 + 30, e = Math.min(1.3, dispo / w);
      return '<g transform="translate(' + cx + ' ' + mid.toFixed(1) + ') scale(' + e.toFixed(3) + ')"><rect x="' + (-w / 2).toFixed(1) + '" y="-11" width="' + w.toFixed(1) + '" height="22" rx="11" fill="' + col + '" fill-opacity=".25"/><circle cx="' + (12 - w / 2).toFixed(1) +
        '" cy="0" r="3.5" fill="' + col + '"/><text x="' + (21 - w / 2).toFixed(1) + '" y="4.5" font-size="11" font-weight="500" letter-spacing="1" fill="' + col + '">' + esc(name) + '</text></g>';
    }
    const [tv, tu, tl] = clCenterText(b.size, c.h, c.w > 130);
    const width = (v, u) => b.value[0].length * v * 0.55 + (b.value[1] ? (b.value[1].length + 1) * u * 0.55 : 0);
    const val = (x, y, f, anchor) => '<text x="' + x.toFixed(1) + '" y="' + y.toFixed(1) + '" text-anchor="' + anchor + '" font-size="' + (tv * f).toFixed(1) + '" font-weight="500" fill="' + (b.col || CL.text) + '">' + esc(b.value[0]) +
      (b.value[1] ? '<tspan font-size="' + (tu * f).toFixed(1) + '" font-weight="400" fill="' + CL.text2 + '"> ' + esc(b.value[1]) + '</tspan>' : '') + '</text>';
    const fit = (w) => clamp(dispo / w, 0.4, 1);
    if (b.style === 'label') {
      const t = b.label.toLocaleUpperCase(appLang()), size = clamp(dispo / (t.length * 0.68), 8, tl), top = mid - (tl * 0.72 + 8 + tv * 0.72) / 2;
      return clTxt(t, cx, top + tl * 0.72, +size.toFixed(1), CL.text2, null, 'middle', 0.5) + val(cx, top + tl * 0.72 + 8 + tv * 0.72, fit(width(tv, tu)), 'middle');
    }
    if (b.style === 'icon') {
      const l = width(tv, tu), f = fit(tv + 3 + 8 + l), side = (tv + 3) * f, x0 = cx - (side + 8 * f + l * f) / 2, ico = clIcoOf(b.info, b.icon);
      return '<g transform="translate(' + x0.toFixed(1) + ' ' + (mid - side / 2).toFixed(1) + ') scale(' + (side / ico[0]).toFixed(4) + ')"><path d="' + ico[1] + '" fill="' + CL.text2 + '"' + (ico[2] ? ' fill-rule="evenodd"' : '') + '/></g>' +
        val(x0 + side + 8 * f, mid + tv * f * 0.36, f, 'start');
    }
    return val(cx, mid + tv * 0.36, fit(width(tv, tu)), 'middle');
  }
  function clBlockSvg(b, c) {
    if (c.slot >= 4) return clCenterSvg(b, c);
    const left = c.slot % 2 === 0, cx = c.x + c.w / 2, mid = c.y + c.h / 2;
    if (b.pill) {
      // La pastille : à gauche dans une case de gauche, à droite dans une case de droite.
      const col = MODE_COL[b.pill.mode] || CL.text2, name = b.pill.text.length > 8 ? b.pill.text.slice(0, 7) + '…' : b.pill.text, w = name.length * 7.7 + 30, x0 = left ? c.x + 6 : c.x + c.w - 6 - w;
      return '<rect x="' + x0.toFixed(1) + '" y="' + (mid - 11) + '" width="' + w.toFixed(1) + '" height="22" rx="11" fill="' + col + '" fill-opacity=".25"/><circle cx="' + (x0 + 12).toFixed(1) + '" cy="' + mid + '" r="3.5" fill="' + col + '"/>' +
        '<text x="' + (x0 + 21).toFixed(1) + '" y="' + (mid + 4.5) + '" font-size="11" font-weight="500" letter-spacing="1" fill="' + col + '">' + esc(name) + '</text>';
    }
    const [valueSize, unitSize, labelSize] = b.size === 'S' ? [13, 10, 10] : b.size === 'L' ? [21, 12, 11] : [16, 11, 11];
    const val = (x, y, anchor) => '<text x="' + x.toFixed(1) + '" y="' + y.toFixed(1) + '" text-anchor="' + anchor + '" font-size="' + valueSize + '" font-weight="500" fill="' + (b.col || CL.text) + '">' + esc(b.value[0]) +
      (b.value[1] ? '<tspan font-size="' + unitSize + '" font-weight="400" fill="' + CL.text2 + '"> ' + esc(b.value[1]) + '</tspan>' : '') + '</text>';
    if (b.style === 'label') return clTxt(b.label.toLocaleUpperCase(appLang()), cx, c.y + 15, labelSize, CL.text2, null, 'middle', 0.5) + val(cx, c.y + c.h - 5, 'middle');
    if (b.style === 'icon') {
      // L'icône (côté = valeur + 3) à gauche de la valeur, l'ensemble centré.
      const side = valueSize + 3, l = b.value[0].length * valueSize * .55 + (b.value[1] ? (b.value[1].length + 1) * unitSize * .55 : 0), total = side + 6 + l, x0 = cx - total / 2;
      const ico = clIcoOf(b.info, b.icon);
      return '<g transform="translate(' + x0.toFixed(1) + ' ' + (mid - side / 2).toFixed(1) + ') scale(' + (side / ico[0]).toFixed(4) + ')"><path d="' + ico[1] + '" fill="' + CL.text2 + '"' + (ico[2] ? ' fill-rule="evenodd"' : '') + '/></g>' +
        val(x0 + side + 6, mid + valueSize * .36, 'start');
    }
    return val(cx, mid + valueSize * .36, 'middle');
  }
  /** La jauge, réduite dans sa zone (sans son pied), puis les cases ; en édition, les cases libres et la sélection. */
  function clLayoutSvg(g) {
    const L = g.layout, ed = g.edit, geo = clGeo(L, !!ed), z = geo.gauge;
    const [top, bot] = g.style === 'discreet' ? [54, 174] : g.mod === 'power' ? [6, 194] : [4, 200];
    const thicknessFactor = L.thickness === 'thin' ? 0.6 : L.thickness === 'thick' ? 1.45 : 1;
    const inner = { ...g, noFoot: true, thicknessFactor, averageCursor: L.averageCursor ?? (g.style === 'discreet'),
      conso: L.consumptionColor || CL.warn, regen: L.regenColor || CL.accent, discreteConso: L.consumptionColor || CL.clair };
    let h;
    if (!z) h = '';   // centre « Aucun » : des cases à la place de la jauge
    else if (g.mod === 'tyres' || g.mod === 'graph') h = g.mod === 'tyres' ? clTyresSvg(z) : clGraphSvg(z, g);
    else {
      const gauge = g.style === 'discreet' ? (g.mod === 'power' ? clDiscreetPower(inner) : clDiscreetCons(inner)) : (g.mod === 'power' ? clPower(inner) : clConsumption(inner));
      const e = Math.min(z.h / (bot - top), 1), tx = (260 - 260 * e) / 2, ty = z.y + (z.h - (bot - top) * e) / 2 - top * e;
      h = '<defs><clipPath id="' + g.id + 'Z"><rect x="0" y="' + z.y + '" width="260" height="' + z.h + '"/></clipPath></defs><g clip-path="url(#' + g.id + 'Z)"><g transform="translate(' +
        tx.toFixed(1) + ' ' + ty.toFixed(1) + ') scale(' + e.toFixed(3) + ')">' + gauge + '</g></g>';
    }
    geo.cells.forEach((c) => {
      const b = (g.blocks || [])[c.slot];
      if (b) h += clBlockSvg(b, c);
      else if (ed) h += '<rect x="' + (c.x + 1) + '" y="' + (c.y + 3) + '" width="' + (c.w - 2) + '" height="' + (c.h - 6) + '" rx="8" fill="none" stroke="' + CL.cran + '" stroke-dasharray="4 3"/>' +
        clTxt('+ ' + S('cluster_layout_slot_fmt', c.slot + 1), c.x + c.w / 2, c.y + c.h / 2 + 4, 11, CL.discret);
      if (ed) h += '<rect class="cll-hit" x="' + c.x + '" y="' + c.y + '" width="' + c.w + '" height="' + c.h + '" rx="8" fill="transparent" stroke="' + (ed.drop === c.slot ? CL.warn : ed.sel === c.slot ? CL.accent : 'none') + '" stroke-width="2" data-a="clLaySel" data-v="' + c.slot + '"/>';
    });
    if (ed && z) h += '<rect class="cll-hit" x="2" y="' + (z.y + 2) + '" width="256" height="' + (z.h - 4) + '" rx="10" fill="transparent" stroke="' + (ed.sel === 'g' ? CL.accent : 'none') + '" stroke-width="2" data-a="clLaySel" data-v="g"/>';
    if (ed && z && typeof ed.drop === 'string') {
      const box = clGeo({ ...L, gauge: ed.drop }, true).gauge;
      h += '<rect x="2" y="' + (box.y + 2) + '" width="256" height="' + (box.h - 4) + '" rx="10" fill="none" stroke="' + CL.warn + '" stroke-width="2" stroke-dasharray="5 4" pointer-events="none"/>';
    }
    return h;
  }
  /** Voiture vue de dessus (TyreCarView) : roues orange en alerte. [x0, y0] coin, [cw × ch] taille. */
  /**
   * La voiture vue de dessus (TyreCarView) : contraste relevé (#279, variante B + contour) — carrosserie
   * claire et contour marqué. [pal] : couleurs du pop-up (thème de l'application) ou celles du combiné.
   */
  const TYRE_PAL_POPUP = { body: 'var(--tyre-body)', roof: 'var(--tyre-roof)', win: 'var(--tyre-win)', line: 'var(--tyre-line)', lw: 2 };
  const TYRE_PAL_CLUSTER = { body: '#3A3E48', roof: '#545A66', win: '#8E95A3', line: '#BCC3CF', lw: 2 };
  function tyreCarSvg(x0, y0, cw, ch, wheelCol, pal = TYRE_PAL_POPUP) {
    let h = '';
    [['FL', -1, 0.24], ['FR', 1, 0.24], ['RL', -1, 0.73], ['RR', 1, 0.73]].forEach(([w, side, f]) => {
      h += '<rect x="' + (side < 0 ? x0 - 6 : x0 + cw - 2).toFixed(1) + '" y="' + (y0 + ch * f - ch * 0.1).toFixed(1) + '" width="8" height="' + (ch * 0.2).toFixed(1) + '" rx="3" fill="' + wheelCol(w) + '" stroke="' + pal.line + '" stroke-width="' + pal.lw + '"/>';   // contour des roues (#279, 2026-12-02)
    });
    const r = cw * 0.45;
    return h + '<rect x="' + x0.toFixed(1) + '" y="' + y0.toFixed(1) + '" width="' + cw.toFixed(1) + '" height="' + ch.toFixed(1) + '" rx="' + r.toFixed(1) + '" fill="' + pal.body + '" stroke="' + pal.line + '" stroke-width="' + pal.lw + '"/>' +
      '<path d="M' + (x0 + cw * 0.14).toFixed(1) + ' ' + (y0 + ch * 0.36).toFixed(1) + ' Q' + (x0 + cw / 2).toFixed(1) + ' ' + (y0 + ch * 0.29).toFixed(1) + ' ' + (x0 + cw * 0.86).toFixed(1) + ' ' + (y0 + ch * 0.36).toFixed(1) +
      ' L' + (x0 + cw * 0.78).toFixed(1) + ' ' + (y0 + ch * 0.43).toFixed(1) + ' L' + (x0 + cw * 0.22).toFixed(1) + ' ' + (y0 + ch * 0.43).toFixed(1) + ' Z" fill="' + pal.win + '"/>' +
      '<rect x="' + (x0 + cw * 0.2).toFixed(1) + '" y="' + (y0 + ch * 0.47).toFixed(1) + '" width="' + (cw * 0.6).toFixed(1) + '" height="' + (ch * 0.25).toFixed(1) + '" rx="6" fill="' + pal.roof + '"/>' +
      '<path d="M' + (x0 + cw * 0.2).toFixed(1) + ' ' + (y0 + ch * 0.79).toFixed(1) + ' L' + (x0 + cw * 0.8).toFixed(1) + ' ' + (y0 + ch * 0.79).toFixed(1) +
      ' Q' + (x0 + cw / 2).toFixed(1) + ' ' + (y0 + ch * 0.86).toFixed(1) + ' ' + (x0 + cw * 0.2).toFixed(1) + ' ' + (y0 + ch * 0.79).toFixed(1) + ' Z" fill="' + pal.win + '"/>';
  }
  /** Module « Pneus » (variante A agrandie) : la voiture au centre, pression et température à chaque coin. */
  function clTyresSvg(z) {
    const c = car(), u = tyreUnit(), any = tyreAny(), top = z.y + 4, hh = z.h - (z.h > 120 ? 26 : 8), ch = Math.min(170, hh), cw = ch * 0.4;
    const x0 = 130 - cw / 2, y0 = top + (hh - ch) / 2, big = ch > 120 ? 22 : 16;
    let h = tyreCarSvg(x0, y0, cw, ch, (w) => (tyreAlert(w) === 'alert' ? CL.warn : '#3B4556'), TYRE_PAL_CLUSTER);
    [['FL', true, 0.24], ['FR', false, 0.24], ['RL', true, 0.73], ['RR', false, 0.73]].forEach(([w, left, f]) => {
      const [p, t] = c.tyres[w], x = left ? x0 - 14 : x0 + cw + 14, y = y0 + ch * f - (ch > 120 ? 14 : 6), al = tyreAlert(w) === 'alert', a = left ? 'end' : 'start';
      h += clTxt(tyreFmt(p, u), x, y + big * 0.4, big, al ? CL.warn : CL.text, 500, a);
      if (ch > 120) h += clTxt(TYRE_UNITS[u], x, y + big * 0.4 + 18, 12, CL.text2, null, a) + clTxt((t == null ? '–' : t) + ' °C', x, y + big * 0.4 + 36, 12, CL.text2, null, a);
    });
    if (z.h > 120) h += clTxt(S(any ? 'cluster_tyres_alert' : 'cluster_tyres_ok'), 130, z.y + z.h - 8, 12, any ? CL.warn : CL.text2, any ? 500 : null, 'middle');
    return h;
  }
  /** Courbe arrondie sans dépassement des points, comme SmoothCurve sur Android. */
  function clgSmoothPath(points) {
    if (!points.length) return '';
    let path = 'M' + points[0][0].toFixed(2) + ' ' + points[0][1].toFixed(2);
    if (points.length < 2) return path;
    // Interpolation monotone de SmoothCurve.controls, commune aux graphiques Android.
    const slopes = points.slice(1).map((point, i) => (point[1] - points[i][1]) / (point[0] - points[i][0]));
    const tangents = points.map((_, i) => i === 0 ? slopes[0] : i === points.length - 1 ? slopes[i - 1] :
      slopes[i - 1] * slopes[i] <= 0 ? 0 : (slopes[i - 1] + slopes[i]) / 2);
    slopes.forEach((slope, i) => {
      if (slope === 0) { tangents[i] = 0; tangents[i + 1] = 0; return; }
      const a = tangents[i] / slope, b = tangents[i + 1] / slope, sum = a * a + b * b;
      if (sum > 9) {
        const scale = 3 / Math.sqrt(sum);
        tangents[i] = scale * a * slope; tangents[i + 1] = scale * b * slope;
      }
    });
    slopes.forEach((_, i) => {
      const start = points[i], end = points[i + 1], step = (end[0] - start[0]) / 3;
      path += ' C' + [start[0] + step, start[1] + tangents[i] * step, end[0] - step, end[1] - tangents[i + 1] * step, end[0], end[1]].map((v) => v.toFixed(2)).join(' ');
    });
    return path;
  }
  /** Module Graphique : distance enregistrée, 10 à 50 points et échelle min/max. */
  function clGraphSvg(z, g) {
    const d = g.graph || {}, layout = g.layout || {};
    const info = CLG_INFOS.includes(d.gInfo) ? d.gInfo : 'consumption';
    const total = [20, 50, 100].includes(+d.gKm) ? +d.gKm : 50;
    const bins = g.graphBins ?? CLG_BINS.slice(0, Math.round((car().graphHistoryKm ?? 100) / 0.2));
    const covered = Math.min(total, bins.reduce((km, bin) => km + bin.km, 0));
    const steps = [1, 2, 3, 4, 5, 6, 8, 10, 12, 15, 20, 25, 30, 40, 50, 60, 80, 100];
    const shown = Math.min(total, steps.find((km) => km >= covered - 0.001) || total);
    const maxPoints = CLG_POINTS.includes(d.gPoints) ? d.gPoints : 50;
    const count = clamp(Math.round(shown / 0.2), 1, maxPoints);
    const kwh = info === 'consumption' && (d.unit || g.unit) === 'kwh';
    const convert = (v) => v == null ? null : kwh ? v / 10 : v;
    const values = clgSeries(bins, info, shown, count).map(convert);
    const average = convert(clgSeries(bins, info, shown, 1)[0]);
    const text = (v) => kwh ? v.toLocaleString(clLoc(), { minimumFractionDigits: 1, maximumFractionDigits: 1 }) : String(Math.round(v));
    const kmText = (v) => v.toLocaleString(clLoc(), { maximumFractionDigits: 1 }) + ' km';
    const x0 = 10, x1 = 250, top = z.y + 24, bottom = z.y + z.h - 18, grey = '#7A8699';
    let html = clTxt(clgName(info) + ' · ' + total + ' km', x0, z.y + 14, 11, CL.text2, null, 'start') +
      clTxt(kmText(shown), x0, bottom + 14, 10, grey, null, 'start') +
      clTxt(kmText(shown / 2), 130, bottom + 14, 10, grey, null, 'middle') +
      clTxt(S('cluster_graph_now'), x1, bottom + 14, 10, grey, null, 'end');
    if (covered < 0.4 - 0.0001) return html + clTxt(S('cluster_graph_empty'), 130, top + (bottom - top) / 2, 10, CL.text2, null, 'middle');
    const read = values.filter((v) => v != null);
    if (bottom - top < 20 || !read.length) return html;
    const minimum = Math.min(...read), maximum = Math.max(...read);
    const margin = Math.max(maximum - minimum, Math.abs(maximum) * 0.1, 0.5) * 0.06;
    const min = minimum - margin, max = maximum + margin;
    const y = (v) => bottom - (v - min) / (max - min) * (bottom - top);
    const crossesZero = min < 0 && max > 0, zero = crossesZero ? y(0) : bottom;
    const width = (x1 - x0) / values.length;
    const color = (v) => info === 'consumption' ? (v < 0 ? layout.regenColor || CL.accent : layout.consumptionColor || CL.warn) :
      info === 'regen' ? layout.regenColor || CL.accent : layout.gColor || CL.clair;
    if (crossesZero) html += '<line x1="' + x0 + '" y1="' + zero.toFixed(1) + '" x2="' + x1 + '" y2="' + zero.toFixed(1) + '" stroke="' + CL.cran + '"/>';
    let data = '';
    if (d.gLine) {
      const runs = [];
      let run = null;
      values.forEach((value, i) => {
        if (value == null) { run = null; return; }
        if (!run) { run = []; runs.push(run); }
        run.push([x0 + width * (i + 0.5), y(value)]);
      });
      data = '<path d="' + runs.map(clgSmoothPath).join(' ') + '" fill="none" stroke="' +
        color(read.reduce((sum, value) => sum + value, 0) / read.length) + '" stroke-width="2" stroke-linejoin="round" stroke-linecap="round"/>';
    } else {
      values.forEach((value, i) => {
        if (value == null) return;
        const pointY = y(value);
        data += '<rect x="' + (x0 + i * width + 0.6).toFixed(1) + '" y="' + Math.min(pointY, zero).toFixed(1) +
          '" width="' + (width - 1.2).toFixed(1) + '" height="' + Math.max(1, Math.abs(zero - pointY)).toFixed(1) + '" fill="' + color(value) + '"/>';
      });
    }
    const guide = (value, label, color, right, background, write) => {
      const lineY = y(value), textY = Math.max(lineY - 4, top + 10), textWidth = label.length * 5.6 + 6, textX = right ? x1 - textWidth : x0;
      let line = '';
      if (background) line = '<line x1="' + x0 + '" y1="' + lineY.toFixed(1) + '" x2="' + x1 + '" y2="' + lineY.toFixed(1) +
        '" stroke="' + color + '" stroke-dasharray="4 3"/><rect x="' + textX.toFixed(1) + '" y="' + (textY - 10).toFixed(1) +
        '" width="' + textWidth.toFixed(1) + '" height="13" rx="3" fill="' + CL.bg + '" fill-opacity=".85"/>';
      if (write) line += clTxt(label, textX + 3, textY, 10, color, 500, 'start');
      return line;
    };
    const guides = (background, write) => {
      let lines = '';
      if (d.gMinMax !== false) {
        lines += guide(maximum, S('cluster_graph_max_short', text(maximum)), grey, true, background, write);
        if (minimum !== maximum) lines += guide(minimum, S('cluster_graph_min_short', text(minimum)), grey, true, background, write);
      }
      if (d.gAvg !== false && average != null) lines += guide(average, S('cluster_graph_avg_short', text(average)), CL.text, false, background, write);
      return lines;
    };
    // La courbe passe sur les fonds des étiquettes, puis leur texte est redessiné.
    return html + (d.gLine ? guides(true, false) + data + guides(false, true) : data + guides(true, true));
  }

  /** Aide du clic central, 3 s en bas du module (« Appui : Vue · Maintien : Zéro »). */
  function clHintSvg() {
    const h = state.clHint; if (!h || performance.now() > h.until) return '';
    const l = Math.min(250, h.text.length * 6.6 + 24);
    return '<rect x="' + (130 - l / 2).toFixed(1) + '" y="230" width="' + l.toFixed(1) + '" height="24" rx="12" fill="#1B2638" fill-opacity=".92"/>' + clTxt(h.text, 130, 246, 11, CL.text, 500, 'middle');
  }
  /** Bandeau du module (clic central : vue, remise à zéro), par-dessus le dessin. */
  function clBannerSvg() {
    const b = state.clBanner; if (!b || performance.now() > b.until) return '';
    const l = Math.min(244, b.text.length * 7.4 + 28);
    return '<rect x="' + (130 - l / 2).toFixed(1) + '" y="8" width="' + l.toFixed(1) + '" height="26" rx="13" fill="#1B2638" fill-opacity=".92"/>' + clTxt(b.text, 130, 26, 13, CL.text, 500, 'middle');
  }
  /** La disposition en cours d'édition (fenêtre « Personnalisation avancée »), pour son aperçu. */
  let clLayDraft = null;
  /** Ce que la jauge reçoit d'une disposition : cases, chevaux, options. */
  const clLayoutArgs = (L, d) => ({ layout: L, blocks: clBlocks(L, d), hp: L.powerUnit === 'hp', consKw: !!L.consKw, powerCons: L.powerCons !== false });

  // Aperçu de la carte de réglages (ClusterSettingsPreview) : un trajet simulé de 24 s, en boucle,
  // redessiné à chaque pas avec tous les réglages du moment. [s, km/h, kW]
  const PREV_TRIP = [[0, 0, 1.6], [3, 30, 18], [6, 50, 9], [10, 70, 13], [13, 95, 45], [15, 85, -24], [18, 45, -12], [21, 12, 3], [24, 0, 1.6]];
  const prevT0 = performance.now();
  let prevN = 0, prevTimer = null;
  /** Réglages montrés dans la carte « Écran conducteur » (le profil réglé) : l'aperçu les suit. */
  let clPrevCfg = null;
  let clPrevProfile = null;
  function clPreviewSvg(svg) {
    const s = clPrevCfg || state.settings, mod = svg.getAttribute('data-clprev'), t = ((performance.now() - prevT0) / 1000) % 24;
    let i = 0;
    while (i < PREV_TRIP.length - 2 && PREV_TRIP[i + 1][0] <= t) i++;
    const a = PREV_TRIP[i], b = PREV_TRIP[i + 1], f = (t - a[0]) / (b[0] - a[0]);
    const kmh = Math.round(a[1] + (b[1] - a[1]) * f), kw = a[2] + (b[2] - a[2]) * f;
    const mi = clMiles(), full = clPowerFull(s);
    const st = mod === 'power' ? gaugePower(kw, full) : gaugeConsumption(kw, kmh, mi);
    if (!svg.id) svg.id = 'clp' + (++prevN);
    // Dans la personnalisation avancée : la disposition en cours d'édition, ses cases libres et la sélection.
    const draft = svg.hasAttribute('data-cllay') && clLayDraft, L = draft ? draft.L : clLayoutOf(s), avgUnit = s.clusterAvg || s.clusterUnit;
    svg.innerHTML = clusterSvg(Object.assign({ id: svg.id + 'c', mod, style: draft ? draft.style : s.clusterStyle, unit: draft ? draft.unit : s.clusterUnit, avgUnit, graph: draft || clDef(s.clusterShown), graphBins: CLG_BINS,
      st, part: st.fraction, value: st.value, kw, kmh, avgWh: 168, regenWh: 180, mi, full, preclim: draft ? null : pcClusterInfo(), edit: draft },
      clLayoutArgs(L, { avgWh: 168, regenWh: 180, km: 12.4, kwh: 2.1, kw, kmh, mi, profile: clPrevProfile })));
    if (!prevTimer) prevTimer = setInterval(() => instances.forEach((x) => x.app.querySelectorAll('svg[data-clprev]').forEach(clPreviewSvg)), 250);
  }

  /**
   * Aperçu du module : le carré de 260 px dessiné comme ClusterGaugeView, SEUL — le reste du
   * combiné n'est pas reproduit (demande du 2026-10-16 : pas de vitesse ni de batterie autour).
   * Style, unités, pastille, actualisation et animation viennent des réglages de la maquette ; la
   * puissance et la vitesse sont simulées (croisière, accélération, freinage), et le chiffre et la
   * jauge glissent d'un relevé au suivant, comme dans l'app. Une borne branchée (ici, ou dans le
   * véhicule virtuel) fait place au module de charge.
   */
  function mountCluster(el) {
    el.innerHTML =
      '<div class="cl-screen"><svg class="cl-sq" viewBox="0 0 260 260" role="img"></svg></div>' +
      '<div class="cl-ctl">' +
        '<div class="dock-f"><span data-o="modl"></span><div class="dock-row"><button type="button" class="dock-btn" data-cltab="nav"></button><button type="button" class="dock-btn" data-cltab="media"></button></div></div>' +
        '<div class="dock-f"><span data-o="joyl"></span><div class="dock-row"><button type="button" class="dock-btn" data-joy></button><button type="button" class="dock-btn" data-clstep="-1"></button><button type="button" class="dock-btn" data-clstep="1"></button><button type="button" class="dock-btn" data-clpress="s"></button><button type="button" class="dock-btn" data-clpress="l"></button></div></div>' +
        '<div class="dock-f"><span data-o="stylel"></span><div class="dock-row"><button type="button" class="dock-btn" data-clstyle="dynamic"></button><button type="button" class="dock-btn" data-clstyle="discreet"></button></div></div>' +
        '<div class="dock-f"><span data-o="unitl"></span><div class="dock-row"><button type="button" class="dock-btn" data-clunit="wh"></button><button type="button" class="dock-btn" data-clunit="kwh"></button></div></div>' +
        '<div class="dock-row"><button type="button" class="dock-btn" data-run="accel"></button><button type="button" class="dock-btn" data-run="brake"></button><button type="button" class="dock-btn" data-run="charge"></button></div>' +
        '<p class="cl-msg"></p>' +
      '</div>';
    const q = (sel) => el.querySelector(sel), svg = q('.cl-sq');
    // Module montré : celui de l'onglet Navigation dans les réglages de la maquette, puis au choix.
    // Le module affiché : celui de l'onglet choisi ici, au n° retenu par le joystick.
    let mod = clDef(state.settings.clusterShown)?.type || 'consumption';
    let speed = 50, smoothed = null, boost = null, anim = 0, timer = null, period = 0, lastT = null, visible = true, lastKey;
    const shown = { part: 0, value: null, unit: null };
    let target = null;
    const trip = { kwh: 0, regenKwh: 0, km: 0 };
    /** Croisière : 125 Wh/km plus la traînée ; à l'arrêt, la clim et les accessoires. */
    const cruiseKw = (v) => (v < CG.STOP_KMH ? 1.8 : (125 + 0.0075 * v * v) * v / 1000);

    function draw() {
      const s = state.settings;
      const avgWh = trip.km < 0.2 ? null : trip.kwh * 1000 / trip.km, avgUnit = s.clusterAvg || s.clusterUnit, mi = clMiles();
      if (!s.clusterShown && !car().charge) {
        svg.innerHTML = '<rect width="260" height="260" fill="' + CL.bg + '"/>' + clTxt(S('cluster_tab_note_none'), 130, 134, 11, CL.text2, null, 'middle');
        return;
      }
      if (s.clusterShown === CL_NATIVE && !car().charge && !state.pc) {
        // Page d'origine : MG4Control ne dessine rien, l'affichage de la voiture reparaît dessous.
        svg.innerHTML = '<rect width="260" height="260" fill="#0b1220"/><path d="M-10 200 L120 120 L270 150 M60 270 L120 120 L150 -10 M200 270 L170 150" stroke="#26324a" stroke-width="14" fill="none"/>' +
          '<path d="M120 120 L170 150 L200 270" stroke="#3b82f6" stroke-width="6" fill="none"/><path d="M130 214 l10 -24 l10 24 l-10 -6z" fill="#fff"/>' +
          (mlSession() ? '<rect x="80" y="18" width="100" height="26" rx="13" fill="#000" fill-opacity=".55"/>' + clTxt('MG4Link', 130, 36, 13, '#cfe0ff', 500, 'middle') : '') + clBannerSvg();
        return;
      }
      svg.innerHTML = clusterSvg(Object.assign({ id: 'clw', mod, style: s.clusterStyle, unit: s.clusterUnit, avgUnit, graph: clDef(s.clusterShown),
        st: target, part: shown.part, value: shown.value, kw: smoothed, kmh: speed,
        avgWh, regenWh: trip.regenKwh * 1000, charge: clChargeInfo('clw'),
        mi, full: clPowerFull(), preclim: pcClusterInfo() },
        clLayoutArgs(clLayoutOf(s), { avgWh, regenWh: trip.regenKwh * 1000, km: trip.km, kwh: trip.kwh, kw: smoothed, kmh: speed, mi }))) + clHintSvg() + clBannerSvg();
    }

    /** Nouveau relevé : la jauge et le chiffre partent de ce qui est à l'écran (ClusterGaugeView.montrer). */
    function show() {
      cancelAnimationFrame(anim);
      if (smoothed == null) { target = null; shown.value = null; shown.unit = null; shown.part = 0; draw(); return; }
      const next = mod === 'power' ? gaugePower(smoothed, clPowerFull()) : gaugeConsumption(smoothed, speed, clMiles());
      const from = { part: shown.part, value: shown.value, unit: shown.unit };
      shown.unit = next.unit; target = next;
      // Durée du glissement : réglée à part de l'actualisation (issue #152).
      const dur = clamp(state.settings.clusterAnim, 200, 2000), t0 = performance.now();
      const step = (now) => {
        const x = Math.min(1, Math.max(0, (now - t0) / dur)), ease = 1 - (1 - x) * (1 - x);
        shown.part = from.part + (next.fraction - from.part) * ease;
        // Même unité : le chiffre compte (100, 101… 300) ; sinon il saute (ClusterGauge.shownValue).
        shown.value = from.value == null || from.unit !== next.unit ? next.value : from.value + (next.value - from.value) * ease;
        draw();
        if (x < 1) anim = requestAnimationFrame(step);
      };
      anim = requestAnimationFrame(step);
    }

    function tick() {
      if (!visible || car().charge) return;
      const now = performance.now(), dt = lastT == null ? 0 : now - lastT;
      let raw;
      if (boost) {
        const p = Math.min(1, (now - boost.t0) / boost.dur);
        speed = Math.round(boost.from + (boost.to - boost.from) * p);
        raw = boost.kw * (1 - 0.35 * p);
        if (p >= 1) { boost = null; paint(); }
      } else raw = cruiseKw(speed);
      raw *= 1 + (Math.random() - 0.5) * 0.06;
      // Style discret : un lissage dans le temps — la barre suit en deux secondes, sans trembler,
      // quelle que soit l'actualisation (ClusterGauge.smoothTime).
      if (smoothed == null) smoothed = raw;
      else if (state.settings.clusterStyle === 'discreet') smoothed += (raw - smoothed) * Math.min(1, dt / CG.DISCREET_TAU_MS);
      else smoothed += CG.SMOOTHING * (raw - smoothed);
      if (state.settings.clusterPowerMax === 'auto' || !state.settings.clusterPowerMax) learnPower(smoothed);
      if (dt > 0) {
        trip.kwh += smoothed * dt / 3.6e6; trip.km += speed * dt / 3.6e6;
        if (smoothed < 0) trip.regenKwh += -smoothed * dt / 3.6e6;
      }
      lastT = now;
      show();
    }
    function schedule() {
      const p = state.settings.clusterRefresh;
      if (p === period) return;
      period = p; clearInterval(timer); timer = setInterval(tick, p);
    }
    // Module de charge : l'éclair pulse et le reflet court, une image toutes les 60 ms.
    setInterval(() => { if (visible && car().charge) { lastT = null; draw(); } }, 60);
    setInterval(() => { if (visible && state.pc && !car().charge) draw(); }, 500);

    el.addEventListener('click', (e) => {
      const tb = e.target.closest('[data-cltab]');
      if (tb) { state.clTab = tb.getAttribute('data-cltab'); clMirror(); commit(); return; }
      if (e.target.closest('[data-joy]')) { state.joyCluster = !state.joyCluster; commit(); return; }
      // Haut et Bas : ceux du joystick droit, comme sur le volant du véhicule virtuel.
      const prs = e.target.closest('[data-clpress]');
      if (prs) { const m = clPress(prs.getAttribute('data-clpress') === 'l'); if (m) { hud(m); emit('cluster', { code: 301, name: m }); } commit(); draw(); return; }
      const stp = e.target.closest('[data-clstep]');
      if (stp) { const c = stp.getAttribute('data-clstep') === '1' ? 298 : 297, m = clJoystick(c); if (m) { hud(m); emit('cluster', { code: c, name: m }); } commit(); setTimeout(draw, 1300); return; }
      // Style et unité sont ceux du module affiché : les changer ici les change dans la bibliothèque.
      const shownDef = clDef(state.settings.clusterShown);
      const st = e.target.closest('[data-clstyle]');
      if (st) { if (shownDef) shownDef.style = st.getAttribute('data-clstyle'); clMirror(); commit(); return; }
      const u = e.target.closest('[data-clunit]');
      if (u) { if (shownDef) shownDef.unit = u.getAttribute('data-clunit'); clMirror(); commit(); return; }
      const r = e.target.closest('[data-run]');
      if (!r) return;
      const what = r.getAttribute('data-run');
      if (what === 'charge') { if (car().charge) stopCharge(); else startCharge('DC'); return; }
      if (car().charge) stopCharge();
      const now = performance.now();
      boost = what === 'accel'
        ? { t0: now, dur: 3000, from: speed, to: Math.min(130, speed + 40), kw: 150 }
        : { t0: now, dur: 3500, from: speed, to: Math.max(0, speed - 50), kw: -45 };
      paint();
    });
    if ('IntersectionObserver' in window) new IntersectionObserver((en) => { visible = en.some((x) => x.isIntersecting); }).observe(el);

    function paint() {
      const k = caps(), s = state.settings, ch = car().charge;
      mod = clDef(s.clusterShown)?.type || 'consumption';
      q('[data-o=modl]').textContent = S('cluster_tabs_title') + (s.clusterShown ? ' · ' + clDef(s.clusterShown).name : '');
      q('[data-o=stylel]').textContent = S('settings_cluster_row_style');
      q('[data-o=unitl]').textContent = S('cluster_module_unit');
      el.querySelectorAll('[data-cltab]').forEach((b) => {
        const v = b.getAttribute('data-cltab');
        b.textContent = S(v === 'media' ? 'settings_cluster_row_media' : 'settings_cluster_row_nav'); b.classList.toggle('on', v === (state.clTab || 'nav'));
      });
      q('[data-o=joyl]').textContent = L('Joystick droit', 'Right joystick');
      q('[data-joy]').textContent = state.joyCluster ? L('Sur l’écran conducteur', 'On the driver display') : L('Sur les médias', 'On the media');
      q('[data-joy]').classList.toggle('on', !!state.joyCluster);
      q('[data-joy]').title = L('Bouton de bascule du volant', 'Switch button on the steering wheel');
      el.querySelectorAll('[data-clstep]').forEach((b) => {
        b.textContent = b.getAttribute('data-clstep') === '1' ? L('▼ Suivant', '▼ Next') : L('▲ Précédent', '▲ Previous');
        b.disabled = !state.joyCluster || !k.cluster || !s.cluster || !!ch || !!state.pc || clList(s, state.clTab || 'nav').length < 2;
      });
      el.querySelectorAll('[data-clpress]').forEach((b) => {
        b.textContent = b.getAttribute('data-clpress') === 'l' ? L('● Clic long', '● Long press') : L('● Clic', '● Press');
        b.disabled = !state.joyCluster || !k.cluster || !s.cluster || !!ch || !!state.pc;
      });
      el.querySelectorAll('[data-clstyle]').forEach((b) => {
        const v = b.getAttribute('data-clstyle');
        b.textContent = S(v === 'discreet' ? 'settings_cluster_style_discreet' : 'settings_cluster_style_dynamic'); b.classList.toggle('on', v === s.clusterStyle);
      });
      el.querySelectorAll('[data-clunit]').forEach((b) => {
        const v = b.getAttribute('data-clunit');
        b.textContent = v === 'kwh' ? 'kWh/100 km' : 'Wh/km'; b.classList.toggle('on', v === (s.clusterUnit === 'kwh' ? 'kwh' : 'wh'));
      });
      q('[data-run=accel]').textContent = L('Accélérer', 'Accelerate');
      q('[data-run=brake]').textContent = L('Freiner', 'Brake');
      q('[data-run=charge]').textContent = ch ? L('🔌 Débrancher', '🔌 Unplug') : L('⚡ Charge DC', '⚡ DC charge');
      q('[data-run=charge]').classList.toggle('on', !!ch);
      q('[data-run=accel]').disabled = speed >= 130 && !boost;
      q('[data-run=brake]').disabled = speed < 10 && !boost;
      q('.cl-msg').textContent = !k.cluster
        ? clusterUnavailable()
        : ch ? L('Une charge est en cours : le module de charge remplace la jauge. Débranchez pour la retrouver.', 'A charge is in progress: the charge module replaces the gauge. Unplug to get it back.')
        : L('Relevé toutes les ' + fmtS(s.clusterRefresh) + ' s, glissement en ' + fmtS(s.clusterAnim) + ' s : la jauge et le chiffre vont d’une valeur à la suivante.', 'Reading every ' + fmtS(s.clusterRefresh) + ' s, gliding over ' + fmtS(s.clusterAnim) + ' s: the gauge and the number move from one value to the next.');
      schedule();
      // Un autre réglage de la maquette ne relance pas la jauge ; ceux qui changent son dessin, si.
      const key = [s.clusterShown, JSON.stringify(clDef(s.clusterShown)), state.settings.tyreUnit, JSON.stringify(car().tyres), s.clusterUnit, s.clusterStyle, s.clusterAvg, s.clusterPill, s.distUnit, s.clusterPowerMax, JSON.stringify(s.clusterLayout), state.clLearned, appLang(), state.activeProfileId, car().driveMode, !!ch].join('|');
      if (key !== lastKey) { lastKey = key; if (!ch) show(); else draw(); }
    }
    listeners.add(paint);
    paint();
    tick();
    return { paint };
  }

  /** Labo d'appui : chronologie d'un appui sur une touche (court / long / double). */
  function mountPressLab(el) {
    el.innerHTML = '<div class="lab-wheel"></div><div class="lab-right"><div class="lab-track" aria-hidden="true"><div class="lab-scale"></div><div class="lab-bar"></div><div class="lab-long"></div><div class="lab-win"></div></div><div class="lab-out" aria-live="polite"></div></div>';
    el.querySelector('.lab-wheel').innerHTML = wheelHtml('lg');
    bindWheel(el.querySelector('.lab-wheel'));
    const bar = el.querySelector('.lab-bar'), win = el.querySelector('.lab-win'), out = el.querySelector('.lab-out');
    const scale = el.querySelector('.lab-scale');
    const MAX = 1000;
    scale.innerHTML = [0, 300, 500, 800, 1000].map((ms) => '<span style="left:' + (ms / MAX * 100) + '%">' + ms + ' ms</span>').join('');
    el.querySelector('.lab-long').style.left = (LONG_MS / MAX * 100) + '%';
    let t0 = 0, rafId = 0, cur = null;
    const loop = () => {
      const dt = Math.min(performance.now() - t0, MAX);
      bar.style.width = (dt / MAX * 100) + '%';
      bar.classList.toggle('long', dt >= LONG_MS);
      rafId = requestAnimationFrame(loop);
    };
    const set = (t) => { out.textContent = t; };
    set(L('Maintenez ou tapotez un bouton du volant. Les touches sans raccourci avancé passent par la voie classique (★) ou restent au launcher.', 'Hold or tap a steering-wheel button. Keys without an advanced shortcut go through the classic path (★) or stay with the launcher.'));
    keyListeners.add((t, d) => {
      if (!el.isConnected) return;
      if (t === 'down') { cur = d.code; t0 = performance.now(); win.style.display = 'none'; cancelAnimationFrame(rafId); loop(); el.classList.add('active'); }
      if (t === 'up' && d.code === cur) { cancelAnimationFrame(rafId); el.classList.remove('active'); }
      if (t === 'window' && d.code === cur) {
        const dt = performance.now() - t0;
        win.style.display = 'block'; win.style.left = (dt / MAX * 100) + '%'; win.style.width = (DOUBLE_MS / MAX * 100) + '%';
        set(L('Relâché avant 500 ms. La touche porte un double appui : on attend 300 ms un éventuel second appui avant de valider l\'appui court…', 'Released before 500 ms. This key carries a double press: waiting 300 ms for a possible second press before confirming the short press…'));
      }
      const s = describeKeyEvent(t, d);
      if (s) set(s);
    });
  }

  /** Console API : construit la commande adb et l'exécute sur le véhicule virtuel. */
  function mountApi(el) {
    const EXEC = ['REGEN_CYCLE', 'SEAT_HEAT_LEFT_CYCLE', 'SEAT_HEAT_RIGHT_CYCLE', 'STEERING_HEAT_TOGGLE', 'HVAC_TOGGLE', 'HVAC_TEMP_UP', 'HVAC_TEMP_DOWN', 'HVAC_FAN_UP', 'HVAC_FAN_DOWN',
      'DEFROST_FRONT_TOGGLE', 'DEFROST_REAR_TOGGLE', 'HVAC_RECIRC_CYCLE', 'BRIGHTNESS_UP', 'BRIGHTNESS_DOWN', 'ESC_TOGGLE', 'DROWSINESS_TOGGLE', 'DROWSINESS_SEN_CYCLE',
      'MEDIA_PLAY_PAUSE', 'MEDIA_NEXT', 'MEDIA_PREVIOUS', 'VOLUME_UP', 'VOLUME_DOWN', 'WINDOWS_OPEN_ALL', 'WINDOWS_CLOSE_ALL', 'APPLY_PROFILE', 'PROFILE_CYCLE', 'AUDIO_SOURCE_CYCLE', 'OPEN_CUSTOM_APP', 'ONE_PEDAL', 'ENERGY_SAVING_TOGGLE', 'PROFILE_PICKER', 'OPEN_APP',
      'ADAS_CYCLE', 'TSR_TOGGLE', 'VEHICLE_POWER_OFF'];
    const KEYS = { drive_mode: ['ECO', 'NORMAL', 'SPORT', 'SNOW', 'CUSTOM'], regen: ['OFF', 'LOW', 'MEDIUM', 'HIGH', 'ADAPTIVE', 'ONE_PEDAL'], seat_heat_left: ['0', '1', '2', '3', 'NEXT', 'PREV'],
      seat_heat_right: ['0', '1', '2', '3', 'NEXT', 'PREV'], steering_heat: ['1', '0', 'TOGGLE'], profile: null, hvac_power: ['1', '0', 'TOGGLE'], ac: ['1', '0', 'TOGGLE'], hvac_auto: ['1', '0', 'TOGGLE'],
      hvac_temp: ['18', '20', '22', '24', '35', 'NEXT', 'PREV'], hvac_fan: ['1', '3', '5', '10', 'NEXT', 'PREV'], hvac_recirc: ['INNER', 'OUTSIDE', 'AUTO', 'NEXT'], defrost_front: ['1', '0', 'TOGGLE'], defrost_rear: ['1', '0', 'TOGGLE'] };
    el.innerHTML =
      '<div class="api-form">' +
      '<div class="api-tabs" role="tablist"><button type="button" data-t="direct" class="on">' + esc(L('Action directe', 'Direct action')) + '</button><button type="button" data-t="execute">EXECUTE</button><button type="button" data-t="set">SET</button><button type="button" data-t="read">' + esc(L('Lecture (provider)', 'Read (provider)')) + '</button></div>' +
      '<div class="api-fields"></div>' +
      '<pre class="api-cmd"><code></code></pre>' +
      '<div class="api-actions"><button type="button" class="btn btn-primary" data-run></button><button type="button" class="btn btn-ghost" data-copy></button><span class="api-state"></span></div>' +
      '<pre class="api-log" aria-live="polite"></pre></div>';
    let tab = 'direct';
    const f = { direct: 'PROFILE_PICKER', exec: 'REGEN_CYCLE', profile: '', key: 'drive_mode', value: 'SPORT' };
    const fields = el.querySelector('.api-fields'), code = el.querySelector('.api-cmd code'), log = el.querySelector('.api-log');
    const opt = (list, cur) => list.map((x) => '<option' + (x === cur ? ' selected' : '') + '>' + esc(x) + '</option>').join('');
    function cmd() {
      if (tab === 'direct') return { intent: 'com.mg4.control.action.' + f.direct, text: 'adb shell am broadcast -a com.mg4.control.action.' + f.direct, run: { type: 'direct', action: f.direct, intent: f.direct } };
      if (tab === 'execute') {
        const prof = f.exec === 'APPLY_PROFILE' ? ' \\\n  --es profile "' + (f.profile || (state.profiles[0] && state.profiles[0].name) || '') + '"' : '';
        return { text: 'adb shell am broadcast -a com.mg4.control.action.EXECUTE \\\n  --es action ' + f.exec + prof, run: { type: 'execute', action: f.exec, profile: f.profile || (state.profiles[0] && state.profiles[0].name), intent: 'EXECUTE ' + f.exec } };
      }
      if (tab === 'set') return { text: 'adb shell am broadcast -a com.mg4.control.action.SET \\\n  --es key ' + f.key + ' --es value ' + (/\s/.test(f.value) ? '"' + f.value + '"' : f.value), run: { type: 'set', key: f.key, value: f.value, intent: 'SET ' + f.key } };
      return { text: 'adb shell content query --uri content://com.mg4.control.state/state', run: { type: 'read' } };
    }
    function draw() {
      el.querySelectorAll('.api-tabs button').forEach((b) => b.classList.toggle('on', b.getAttribute('data-t') === tab));
      let h = '';
      if (tab === 'direct') h = '<label>' + esc(L('Action', 'Action')) + '<select data-f="direct">' + opt(['ONE_PEDAL', 'ENERGY_SAVING_TOGGLE', 'PROFILE_PICKER', 'OPEN_APP'], f.direct) + '</select></label>';
      if (tab === 'execute') h = '<label>action<select data-f="exec">' + opt(EXEC, f.exec) + '</select></label>' + (f.exec === 'APPLY_PROFILE' ? '<label>profile<input data-f="profile" value="' + esc(f.profile || (state.profiles[0] && state.profiles[0].name) || '') + '"></label>' : '');
      if (tab === 'set') {
        const vals = KEYS[f.key];
        h = '<label>key<select data-f="key">' + opt(Object.keys(KEYS), f.key) + '</select></label>' +
          '<label>value' + (vals ? '<select data-f="value">' + opt(vals, f.value) + '</select>' : '<input data-f="value" value="' + esc(f.value) + '">') + '</label>';
      }
      if (tab === 'read') h = '<p class="api-note">' + esc(L('Tasker sait interroger un ContentProvider (KeyMapper non). Une valeur illisible vaut null, jamais 0.', 'Tasker can query a ContentProvider (KeyMapper cannot). An unreadable value is null, never 0.')) + '</p>';
      fields.innerHTML = h;
      code.textContent = cmd().text;
      el.querySelector('[data-run]').textContent = tab === 'read' ? L('Lire l\'état', 'Read state') : L('Envoyer au véhicule virtuel', 'Send to the virtual vehicle');
      el.querySelector('[data-copy]').textContent = L('Copier', 'Copy');
      paintState();
    }
    function paintState() {
      const st = el.querySelector('.api-state');
      st.textContent = state.settings.api ? L('API externe : activée', 'External API: enabled') : L('API externe : désactivée (Réglages → Réglages avancés)', 'External API: disabled (Settings → Advanced)');
      st.classList.toggle('ok', state.settings.api);
    }
    el.querySelector('.api-tabs').addEventListener('click', (e) => { const b = e.target.closest('[data-t]'); if (!b) return; tab = b.getAttribute('data-t'); draw(); });
    fields.addEventListener('change', (e) => {
      const k = e.target.getAttribute('data-f'); if (!k) return;
      f[k] = e.target.value;
      if (k === 'key') f.value = KEYS[f.key] ? KEYS[f.key][0] : (state.profiles[0] ? state.profiles[0].name : '');
      draw();
    });
    fields.addEventListener('input', (e) => { const k = e.target.getAttribute('data-f'); if (k && e.target.tagName === 'INPUT') { f[k] = e.target.value; code.textContent = cmd().text; } });
    el.querySelector('[data-run]').addEventListener('click', () => {
      const c = cmd();
      let line;
      if (c.run.type === 'read') {
        const row = providerRow();
        line = 'Row: 0 ' + Object.keys(row).map((k) => k + '=' + (row[k] == null ? 'NULL' : row[k])).join(', ');
      } else line = apiExec(c.run).text;
      log.textContent = ('$ ' + c.text.replace(/\\\n\s*/g, '') + '\n' + line + '\n\n' + log.textContent).slice(0, 4000);
    });
    el.querySelector('[data-copy]').addEventListener('click', () => {
      const t = cmd().text;
      if (navigator.clipboard) navigator.clipboard.writeText(t).then(() => { const b = el.querySelector('[data-copy]'); b.textContent = L('Copié ✓', 'Copied ✓'); setTimeout(draw, 1400); }, () => {});
    });
    listeners.add(paintState);
    draw();
    return { redraw: draw };
  }

  clMirror();

  // ── API publique ──────────────────────────────────────────────────────────
  const byId = {};
  window.MG4Sim = {
    mount(el, opts) {
      const s = new Sim(el, opts || {}); byId[s.id] = s;
      // « Démarrage de l'écran » (Mes automatisations) : une fois, quand la première maquette s'affiche.
      if (instances.length === 1) setTimeout(() => ruleEvent('app_start'), 1800);
      return s;
    },
    get: (id) => byId[id],
    all: () => instances.slice(),
    mountDock, mountPressLab, mountApi, mountCluster,
    setFirmware, reset, ignition, leaveCar,
    firmware: () => state.fw,
    caps,
    onChange: (f) => listeners.add(f),
    refresh: () => commit(),
    get state() { return state; }
  };
})();
