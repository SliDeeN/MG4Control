package com.mg4.control.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.mg4.control.MainActivity
import com.mg4.control.debug.AppLogger
import com.mg4.control.service.HvacPopupOverlay
import com.mg4.control.service.MG4ControlService
import com.mg4.control.service.QuickSettingsOverlay
import com.mg4.control.service.ProfileConfirmOverlay
import com.mg4.control.service.ProfilePickerOverlay
import com.mg4.control.shortcut.PressType
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.util.GarageMode
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Interception des touches volant, AVANT le launcher.
 *
 * Pourquoi ce service existe alors que MG4Control reçoit déjà les touches : le chemin actuel est
 * un *broadcast* (`com.saic.keyevent.hardkey.report`), c'est-à-dire une notification émise APRÈS
 * coup par ce qui a déjà traité la touche. Un BroadcastReceiver ne rend rien au pipeline d'entrée,
 * il ne peut donc pas empêcher le launcher d'agir — d'où le double effet constaté. Seul un service
 * d'accessibilité portant [AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS] voit la touche
 * AVANT l'application au premier plan, et peut la consommer en renvoyant `true` depuis [onKeyEvent].
 *
 * ⚠️ PÉRIMÈTRE DE LA CONSOMMATION, à ne pas élargir à la légère. Trois cas seulement :
 *  • les touches qui portent une action dans [AdvancedShortcuts] POUR LE PROFIL ACTIF, et
 *    uniquement si l'interrupteur des raccourcis avancés est actif — un appui qui s'avère sans
 *    action y est renvoyé au système (voir [rejouer]) ;
 *  • la touche pressée PENDANT un enregistrement, le temps d'un seul appui ;
 *  • le joystick droit (297-301) PENDANT qu'un de nos popups est affiché (profils,
 *    confirmation, HVAC) — il y sert à naviguer ou à régler, et l'avaler est ce qui empêche le
 *    volume et la piste de changer en même temps.
 * Tout le reste traverse. Avaler une
 * touche par erreur sur une voiture est autrement plus grave que le désagrément qu'on corrige,
 * d'où ce double verrou et le try/catch qui renvoie false en cas d'imprévu.
 */
class KeyCaptureService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        connecte = true
        // Le XML déclare la CAPACITÉ (canRequestFilterKeyEvents) ; le drapeau, lui, doit être
        // posé ici. Déclarer la capacité sans demander le drapeau ne filtre rien du tout.
        serviceInfo = serviceInfo?.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        }
        // Capture active : les étoiles réglées sur le chemin classique passent à la capture.
        if (AdvancedShortcuts.isEnabled(this)) AdvancedShortcuts.migrateStars(this)
        AppLogger.i(TAG, "service connecté — filtrage actif ; " +
            "${AdvancedShortcuts.all(this).size} raccourci(s) avancé(s) enregistré(s), " +
            "interrupteur=${AdvancedShortcuts.isEnabled(this)}")
    }

    private val handler = Handler(Looper.getMainLooper())

    /** Minuterie d'appui long en cours, par touche. */
    private val minuterieLongue = mutableMapOf<Int, Runnable>()

    /** Fenêtre de double appui ouverte, par touche : sa présence signale « un simple attend ». */
    private val fenetreDouble = mutableMapOf<Int, Runnable>()

    /** Touches dont l'appui long a déjà agi : leur relâchement ne doit plus rien déclencher. */
    private val longDeclenche = mutableSetOf<Int>()

    /** Touches dont le second appui a déjà agi : idem pour le relâchement qui suit. */
    private val doubleDeclenche = mutableSetOf<Int>()

    /** Touche en cours d'apprentissage : sert à avaler aussi la fin de son appui. */
    private var codeEnregistre: Int? = null

    /** Touches du joystick dont l'appui a servi à naviguer : leur fin d'appui est avalée aussi. */
    private val navigationEnCours = mutableSetOf<Int>()

    /**
     * Appuis du joystick mis en attente pendant qu'un pop-up est ouvert (issue #137) : la touche
     * porte, en appui long, le raccourci qui ouvre ce pop-up. Relâchée avant le seuil, elle
     * navigue — au relâchement ; tenue jusqu'au seuil, elle referme le pop-up SANS naviguer.
     * Naviguer d'abord aurait été plus vif, mais au pop-up HVAC le joystick règle la température
     * et la ventilation : refermer le pop-up aurait d'abord changé un réglage.
     */
    private class Attente(val minuterie: Runnable, val naviguer: () -> Unit)
    private val attentes = mutableMapOf<Int, Attente>()

    /**
     * Clic central enfoncé dans le pop-up HVAC (issue #178) : il se joue au RELÂCHEMENT, et tenu
     * une seconde il fait avancer le débit en AUTO d'un cran — d'où l'enfoncement ET le relâchement transmis.
     */
    private val centresHvac = mutableSetOf<Int>()

    /**
     * Touches interceptées pour un raccourci avancé, entre leur DOWN et leur UP.
     *
     * La décision est prise UNE fois, au DOWN, puis tenue jusqu'au UP : elle dépend du profil actif,
     * qui peut changer pendant l'appui (connexion Bluetooth), et un UP dont le DOWN n'a pas été
     * vu par le système — ou l'inverse — laisserait une touche à moitié enfoncée.
     */
    private val touchesPrises = mutableSetOf<Int>()

    /** Dernier DOWN intercepté par touche : modèle de l'événement renvoyé au système. */
    private val modeles = mutableMapOf<Int, KeyEvent>()

    /**
     * Appuis renvoyés au système, repérés par leur `downTime` → code de touche.
     *
     * Un événement injecté ne repasse normalement pas par le filtre d'accessibilité. Mais si ce
     * firmware le faisait, on le réintercepterait et le renverrait sans fin — le volant serait
     * paralysé. Le coût de la précaution est nul.
     */
    private val rejeux = ConcurrentHashMap<Long, Int>()

    /** `Instrumentation.sendKeySync` refuse le thread principal : les renvois ont leur propre fil. */
    private val injecteur = Executors.newSingleThreadExecutor()

    /**
     * Raccourci de secours (Réglages › Avancé) : le clic central du joystick droit TENU
     * [SECOURS_MS] ouvre MG4Control — de quoi revenir à l'appli sans icône à portée, en Mode Garage
     * notamment. La touche n'est pas prise : elle suit son chemin habituel.
     */
    private val ouvrirApp = Runnable {
        AppLogger.i(TAG, "raccourci de secours : clic central tenu ${SECOURS_MS / 1000} s → ouverture de MG4Control")
        runCatching {
            // En mode Garage, MG4Control propose d'en sortir (2026-12-07, variante B).
            startActivity(Intent(this, MainActivity::class.java)
                .putExtra(com.mg4.control.ui.GarageRescueDialog.EXTRA_RESCUE, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }.onFailure { AppLogger.w(TAG, "raccourci de secours : ouverture impossible — ${it.message}") }
    }

    private fun secours(event: KeyEvent) {
        if (event.keyCode != CODE_SECOURS) return
        when {
            event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 -> {
                handler.removeCallbacks(ouvrirApp)
                if (GarageMode.isRescueOn(this)) handler.postDelayed(ouvrirApp, SECOURS_MS)
            }
            event.action == KeyEvent.ACTION_UP -> handler.removeCallbacks(ouvrirApp)
        }
    }

    // ── Volume au joystick (issue #315) ─────────────────────────────────────────
    /** Haut / Bas pris au DOWN pour le volume : répétitions et UP restent ici. */
    private val volumePris = mutableSetOf<Int>()
    @Volatile private var dernierPasVolume = 0L
    private val executeurVolume = Executors.newSingleThreadExecutor()

    /** Quelqu'un parle : appel, annonce de navigation ou assistant — la voiture règle alors son volume. */
    private fun voixActive(): Boolean {
        val am = getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return false
        if (am.mode != android.media.AudioManager.MODE_NORMAL) return true
        val parle = setOf(android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
            android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION, android.media.AudioAttributes.USAGE_ASSISTANT,
            android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
        return runCatching { am.activePlaybackConfigurations.any { it.audioAttributes.usage in parle } }.getOrDefault(false)
    }

    /** Premier appui sur Haut ou Bas : MG4Control prend-il le volume (issue #315) ? */
    private fun prendLeVolume(code: Int): Boolean {
        val mode = com.mg4.control.util.VolumeDisplaySetting.mode(this)
        if (mode == com.mg4.control.model.VolumeDisplay.Mode.ORIGINAL || com.mg4.control.model.VolumeDisplay.step(code) == null) return false
        val raccourci = AdvancedShortcuts.isEnabled(this) && AdvancedShortcuts.isClaimedNow(this, code)
        val joystick = if (raccourci) null else runCatching { com.mg4.control.hardware.SwcFocus.lire().mode }.getOrNull()
        val voix = !raccourci && voixActive()
        val prend = com.mg4.control.model.VolumeDisplay.takes(mode, code, joystick, raccourci, voix) &&
            com.mg4.control.hardware.MG4Hardware.getMediaVolumeMax() > 0
        if (!prend) AppLogger.i(TAG, "touche $code — volume laissé à la voiture (joystick=$joystick raccourci=$raccourci voix=$voix)")
        return prend
    }

    /** Un cran de volume, écrit par MG4Control ; la pastille si elle est choisie. Hors du fil principal. */
    private fun pasDeVolume(code: Int, premier: Boolean) {
        val maintenant = SystemClock.uptimeMillis()
        if (!premier && maintenant - dernierPasVolume < com.mg4.control.model.VolumeDisplay.REPEAT_MS) return
        dernierPasVolume = maintenant
        val delta = com.mg4.control.model.VolumeDisplay.step(code) ?: return
        val app = applicationContext
        executeurVolume.execute {
            val hw = com.mg4.control.hardware.MG4Hardware
            val actuel = hw.getMediaVolume()
            val max = hw.getMediaVolumeMax()
            if (actuel < 0 || max <= 0) return@execute
            val cible = com.mg4.control.model.VolumeDisplay.next(actuel, max, delta)
            if (cible != actuel) hw.setMediaVolume(cible)
            AppLogger.i(TAG, "touche $code — volume $actuel → $cible (max $max), affichage ${com.mg4.control.util.VolumeDisplaySetting.mode(app).key}")
            if (com.mg4.control.util.VolumeDisplaySetting.mode(app) == com.mg4.control.model.VolumeDisplay.Mode.MG4CONTROL)
                com.mg4.control.service.VolumeOverlay.show(app, cible, max)
        }
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        // Tout est encapsulé : une exception qui remonterait d'ici déciderait à notre place du
        // sort de la touche. On ne laisse jamais une erreur avaler une commande du volant.
        try {
            event ?: return false
            // L'étoile droite arrive en 286 ou en 18 selon le firmware : un seul code pour tout
            // le reste (réglages, appuis en cours, renvois — le renvoi garde le code d'origine).
            val code = AdvancedShortcuts.canonical(event.keyCode)

            // Notre propre renvoi : il appartient au système, on n'y touche pas.
            if (rejeux[event.downTime] == code) return false

            // Raccourci de secours : suivi en parallèle de tout le reste, sans jamais prendre la
            // touche — Mode Garage compris, où rien d'autre n'est intercepté.
            secours(event)

            if (event.action == KeyEvent.ACTION_DOWN) {
                AppLogger.i(TAG, "TOUCHE keycode=${event.keyCode} (${KeyEvent.keyCodeToString(event.keyCode)}) " +
                    "source=${event.source} repeat=${event.repeatCount}")
            }

            // ── Mode enregistrement : on RÉCLAME la touche le temps de l'apprendre ──
            //
            // Sans ça, la touche partait au système pendant qu'on la captait : appuyer sur
            // « Accueil » basculait vers le launcher MG et l'utilisateur quittait l'écran avant
            // d'avoir pu terminer. Autrement dit, on ne pouvait enregistrer que les touches qui
            // ne font rien — l'inverse du besoin.
            //
            // Le risque de rester coincé est nul : l'enregistrement est à USAGE UNIQUE, le
            // listener se détache dès la première touche. Une seule pression est avalée.
            if (listener != null && event.action == KeyEvent.ACTION_DOWN) {
                codeEnregistre = code
                listener?.invoke(code)
                return true
            }
            // Fin de l'appui en cours d'enregistrement : le listener est déjà détaché, mais il
            // reste les répétitions et le UP. Les laisser passer livrerait au système un UP
            // orphelin — voire une action sur la touche qu'on vient justement de capturer.
            if (codeEnregistre == code) {
                if (event.action == KeyEvent.ACTION_UP) codeEnregistre = null
                return true
            }

            // Fin d'un appui qui a navigué dans le popup. Testé AVANT tout le reste : le popup a
            // pu se fermer entre-temps (le clic central choisit un profil et le ferme), et ce UP
            // ne doit partir ni au système ni vers un raccourci avancé de la même touche.
            if (code in navigationEnCours) {
                if (event.action == KeyEvent.ACTION_UP) {
                    navigationEnCours.remove(code)
                    if (centresHvac.remove(code)) HvacPopupOverlay.centreRelache()
                    // Relâchée avant le seuil : ce n'était pas le raccourci, c'était un déplacement.
                    attentes.remove(code)?.let { a ->
                        handler.removeCallbacks(a.minuterie)
                        a.naviguer()
                    }
                }
                return true
            }

            // Appui de volume pris au DOWN (issue #315) : chaque répétition fait un cran, le UP le termine.
            if (code in volumePris) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0) pasDeVolume(code, premier = false)
                if (event.action == KeyEvent.ACTION_UP) volumePris.remove(code)
                return true
            }

            // Suite d'un appui intercepté au DOWN : répétitions avalées, UP traité. Testé avant le
            // Mode Garage et l'interrupteur, pour la même raison : un appui commencé se termine
            // chez celui qui l'a commencé.
            if (code in touchesPrises && !(event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0)) {
                if (event.action == KeyEvent.ACTION_UP) {
                    touchesPrises.remove(code)
                    surRelachement(code)
                }
                return true
            }

            // Mode Garage : ne RIEN consommer. C'est ici que se joue le retour des touches au
            // launcher d'origine — un raccourci avancé réclame sa touche en bloc, et seul un
            // `false` rendu ici la laisse repartir vers l'application au premier plan.
            if (GarageMode.isOn(this)) return false

            // ── Popup de profils ou de confirmation ouvert : le joystick droit y navigue ──
            //
            // Prioritaire sur les raccourcis avancés, qui ne doivent pas se déclencher pendant
            // qu'on choisit un profil, et indépendant de leur interrupteur. Seul un PREMIER down
            // ouvre la navigation : une répétition sans premier down signale un appui commencé
            // avant l'ouverture (un appui long qui vient d'ouvrir le popup, typiquement), et son
            // relâchement appartient au raccourci qui l'a pris en charge.
            // Si plusieurs sont ouverts, la confirmation passe d'abord : sa question expire toute seule.
            // Le pop-up HVAC vient en dernier — il n'attend aucune réponse.
            val commande = JoystickFocus.commande(code)
            if (commande != null && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                val confirmation = ProfileConfirmOverlay.isShowing()
                val profils = ProfilePickerOverlay.isShowing()
                // Réglages rapides (2026-11-06) : avant le pop-up HVAC, qui garde la dernière place.
                val rapides = QuickSettingsOverlay.isShowing()
                // Le pop-up du Garde-voiture n'en fait plus partie (2026-11-08) : il se règle à
                // l'arrêt, au toucher, et le joystick garde ses fonctions pendant qu'il est ouvert.
                if (confirmation || profils || rapides || HvacPopupOverlay.isShowing()) {
                    navigationEnCours.add(code)
                    // Pop-up HVAC, clic central : l'appui maintenu fait avancer le débit en AUTO.
                    // Il passe avant l'appui long qui refermerait le pop-up par son raccourci : une
                    // même touche ne peut pas faire les deux, et le pop-up se ferme aussi autrement.
                    if (!confirmation && !profils && !rapides && commande == JoystickFocus.Commande.VALIDER) {
                        AppLogger.i(TAG, "touche $code — pop-up HVAC → clic central enfoncé")
                        centresHvac.add(code)
                        HvacPopupOverlay.centreEnfonce()
                        return true
                    }
                    val naviguer: () -> Unit = {
                        when {
                            confirmation -> {
                                AppLogger.i(TAG, "touche $code — navigation popup confirmation → ${commande.name}")
                                ProfileConfirmOverlay.naviguer(commande)
                            }
                            profils -> {
                                AppLogger.i(TAG, "touche $code — navigation popup profils → ${commande.name}")
                                ProfilePickerOverlay.naviguer(commande)
                            }
                            rapides -> {
                                AppLogger.i(TAG, "touche $code — pop-up Réglages rapides → ${commande.name}")
                                QuickSettingsOverlay.naviguer(commande)
                            }
                            else -> {
                                AppLogger.i(TAG, "touche $code — pop-up HVAC → ${commande.name}")
                                HvacPopupOverlay.naviguer(commande)
                            }
                        }
                    }
                    // La confirmation ne s'ouvre jamais par un raccourci : rien à refermer ainsi.
                    val fermer: (() -> Unit)? = when {
                        confirmation -> null
                        profils -> if (ouvreEnAppuiLong(code, ShortcutAction.PROFILE_PICKER)) {
                            { ProfilePickerOverlay.fermerParRaccourci(this) }
                        } else null
                        rapides -> if (ouvreEnAppuiLong(code, ShortcutAction.QUICK_SETTINGS)) {
                            { QuickSettingsOverlay.fermerParRaccourci() }
                        } else null
                        else -> if (ouvreEnAppuiLong(code, ShortcutAction.HVAC_POPUP)) {
                            { HvacPopupOverlay.fermerParRaccourci() }
                        } else null
                    }
                    if (fermer == null) {
                        naviguer()
                        return true
                    }
                    val minuterie = Runnable {
                        attentes.remove(code)
                        AppLogger.i(TAG, "touche $code — appui LONG sur le raccourci du pop-up ouvert → fermeture")
                        fermer()
                    }
                    attentes[code] = Attente(minuterie, naviguer)
                    handler.postDelayed(minuterie, AdvancedShortcuts.LONG_PRESS_MS)
                    return true
                }
            }

            // Volume au joystick (issue #315) : Haut / Bas pris avant la voiture, qui n'affiche alors pas sa fenêtre.
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && prendLeVolume(code)) {
                volumePris.add(code)
                pasDeVolume(code, premier = true)
                return true
            }

            // Tout ce qui n'est pas le PREMIER down d'un appui traverse : répétitions et UP d'un
            // appui que le système a vu commencer lui reviennent.
            if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) return false
            if (!AdvancedShortcuts.isEnabled(this)) return false

            // Clic central avec le joystick sur l'écran conducteur (issue #295, 2026-12-04) : il revient au
            // module affiché, qui le reçoit par la touche système. Un raccourci avancé sur la même touche
            // ne doit pas passer avant (vu en voiture : AA/CarPlay à la place de la remise à zéro).
            if (code == com.mg4.control.model.ClusterCenterPress.CENTER &&
                AdvancedShortcuts.isClaimedNow(this, code) &&
                com.mg4.control.service.ClusterModuleOverlay.prendLeClicCentral(this)) {
                AppLogger.i(TAG, "touche $code — joystick sur l'écran conducteur → laissée au module")
                return false
            }

            // Seules les touches qui portent une action pour le profil ACTIF sont interceptées.
            // Tout le reste traverse : c'est ce qui garantit qu'un bug ici ne peut pas paralyser
            // le volant. Exception : le second appui d'un double appui en attente, attendu quoi
            // qu'il arrive au profil entre-temps.
            if (code !in fenetreDouble && !AdvancedShortcuts.isClaimedNow(this, code)) {
                if (AdvancedShortcuts.isClaimed(this, code)) {
                    AppLogger.i(TAG, "touche $code — raccourcis réservés à d'autres profils → laissée au système")
                }
                return false
            }

            touchesPrises.add(code)
            modeles[code] = KeyEvent(event)   // copie : l'événement reçu peut être recyclé
            surAppui(code)
            return true   // touche réclamée : le launcher ne la verra pas
        } catch (e: Exception) {
            AppLogger.w(TAG, "onKeyEvent exception : ${e.message}")
            return false
        }
    }

    /**
     * Vrai si [code], en appui long, déclenche [action] pour le profil actif : c'est alors aussi
     * la touche qui referme le pop-up de cette action (issue #137).
     */
    private fun ouvreEnAppuiLong(code: Int, action: ShortcutAction): Boolean =
        AdvancedShortcuts.isEnabled(this) && AdvancedShortcuts.resolve(this, code, PressType.LONG)?.action == action

    /**
     * Début d'un appui.
     *
     * Deux cas : soit il tombe dans la fenêtre ouverte par un appui précédent — c'est un double
     * appui, et il part TOUT DE SUITE — soit c'est un premier appui, et on arme la minuterie de
     * l'appui long.
     */
    private fun surAppui(code: Int) {
        val fenetre = fenetreDouble.remove(code)
        if (fenetre != null) {
            handler.removeCallbacks(fenetre)
            val m = AdvancedShortcuts.resolve(this, code, PressType.DOUBLE)
            if (m != null) {
                annulerLong(code)   // un second appui n'ouvre pas d'appui long
                AppLogger.i(TAG, "touche $code — DOUBLE appui → ${m.action.name}" +
                    (m.profileId?.let { " (profil $it)" } ?: ""))
                doubleDeclenche.add(code)
                declencher(m)
                return
            }
            // Le double appui a disparu pendant la fenêtre (changement de profil) : le premier
            // appui se conclut comme un simple, et celui-ci suit son cours normal.
            fenetre.run()
        }

        // ── Appui long : déclenché au SEUIL, pas au relâchement ──
        //
        // Attendre le relâchement rendait l'action tributaire du moment où l'utilisateur lâche
        // le bouton — donc jamais deux fois pareil, et toujours en retard sur la sensation
        // d'avoir « appuyé longtemps ». La minuterie donne un repère fixe : l'action part à
        // 500 ms précises, la touche est encore enfoncée, et le relâchement ne fait plus rien.
        // Résolue MAINTENANT et non à l'échéance : le profil peut changer pendant les 500 ms
        // (une connexion Bluetooth, par exemple), et l'action doit être celle qui correspondait
        // au moment où l'utilisateur a appuyé.
        val m = AdvancedShortcuts.resolve(this, code, PressType.LONG) ?: return
        val minuterie = Runnable {
            minuterieLongue.remove(code)
            longDeclenche.add(code)
            AppLogger.i(TAG, "touche $code — appui LONG au seuil " +
                "(${AdvancedShortcuts.LONG_PRESS_MS} ms, sans attendre le relâchement) " +
                "→ ${m.action.name}" + (m.profileId?.let { " (profil $it)" } ?: ""))
            declencher(m)
        }
        minuterieLongue[code] = minuterie
        handler.postDelayed(minuterie, AdvancedShortcuts.LONG_PRESS_MS)
    }

    /**
     * Fin d'un appui.
     *
     * Le relâchement ne déclenche plus que l'appui court — et encore, à retardement si la touche
     * porte aussi un double appui. Un appui maintenu sans appui long configuré arrive ici aussi :
     * la voiture ne connaissant que l'appui simple, c'est ainsi qu'elle l'aurait traité.
     */
    private fun surRelachement(code: Int) {
        annulerLong(code)   // relâchée avant le seuil : l'appui long n'aura pas lieu

        // Ces deux cas ont déjà agi pendant que la touche était enfoncée.
        if (doubleDeclenche.remove(code)) return
        if (longDeclenche.remove(code)) return

        val simple = AdvancedShortcuts.resolve(this, code, PressType.SINGLE)
        // Résolu pour le profil ACTIF : un double appui réservé à un autre profil ne se
        // déclencherait pas ici, l'attendre ne ferait que retarder l'appui simple.
        val aDouble = AdvancedShortcuts.resolve(this, code, PressType.DOUBLE) != null

        // Sans double appui sur cette touche, rien à attendre : l'action part immédiatement.
        if (!aDouble) {
            conclureAppuiCourt(code, simple, "appui court")
            return
        }

        // Avec un double appui, il faut s'assurer qu'aucun second appui n'arrive : déclencher le
        // simple tout de suite le ferait partir systématiquement AVANT le double. La fenêtre est
        // ouverte même sans action d'appui court, car c'est elle qui détecte le second appui.
        val fenetre = Runnable {
            fenetreDouble.remove(code)
            conclureAppuiCourt(code, simple,
                "appui court confirmé (aucun second appui en ${AdvancedShortcuts.DOUBLE_TAP_MS} ms)")
        }
        fenetreDouble[code] = fenetre
        handler.postDelayed(fenetre, AdvancedShortcuts.DOUBLE_TAP_MS)
    }

    /** Appui simple établi : son action s'il en a une, sinon la fonction d'origine de la touche. */
    private fun conclureAppuiCourt(code: Int, simple: AdvancedShortcuts.Mapping?, quoi: String) {
        if (simple != null) {
            AppLogger.i(TAG, "touche $code — $quoi → ${simple.action.name}")
            declencher(simple)
        } else {
            AppLogger.i(TAG, "touche $code — $quoi sans action MG4Control → rendu au système")
            rejouer(code)
        }
    }

    /**
     * Renvoie au système un appui simple sur [code], comme si la touche venait d'être pressée.
     *
     * C'est la seule façon de rendre sa fonction d'origine à une touche déjà interceptée : un
     * DOWN consommé ne peut pas être « relâché » vers le launcher. On injecte donc un appui neuf,
     * copié du DOWN d'origine (périphérique, scan code, source) pour que le système le traite
     * exactement comme la vraie touche. Possible parce que l'app tourne en `android.uid.system`,
     * qui détient l'injection d'événements — c'est aussi ce que fait KeyMapper.
     */
    private fun rejouer(code: Int) {
        val modele = modeles[code] ?: return
        val t = SystemClock.uptimeMillis()
        rejeux[t] = code
        handler.postDelayed({ rejeux.remove(t) }, 2_000L)

        fun evenement(action: Int) = KeyEvent(
            t, SystemClock.uptimeMillis(), action, modele.keyCode, 0,
            modele.metaState, modele.deviceId, modele.scanCode, modele.flags, modele.source
        )
        injecteur.execute {
            runCatching {
                val instrumentation = Instrumentation()
                instrumentation.sendKeySync(evenement(KeyEvent.ACTION_DOWN))
                instrumentation.sendKeySync(evenement(KeyEvent.ACTION_UP))
            }.onFailure { AppLogger.w(TAG, "touche $code — renvoi au système impossible : ${it.message}") }
        }
    }

    private fun annulerLong(code: Int) {
        minuterieLongue.remove(code)?.let { handler.removeCallbacks(it) }
    }

    /**
     * Relaie l'action au service principal, qui détient déjà tout le répartiteur et l'état des
     * bascules. On ne réimplémente rien ici — un second chemin d'exécution finirait par diverger.
     */
    private fun declencher(m: AdvancedShortcuts.Mapping) {
        val i = android.content.Intent(this, MG4ControlService::class.java).apply {
            setAction(MG4ControlService.ACTION_ADV_SHORTCUT)
            putExtra(MG4ControlService.EXTRA_ADV_ACTION, m.action.name)
            // Clé de bascule propre aux raccourcis avancés : sans elle, une action à deux états
            // partagerait son état avec le bouton classique du même nom. Le profil en fait
            // partie, sinon deux variantes de la même touche partageraient leur cible.
            putExtra(MG4ControlService.EXTRA_ADV_SLOT,
                AdvancedShortcuts.slotKey(m.keyCode, m.press, m.profileId))
        }
        runCatching { startForegroundService(i) }
            .onFailure { AppLogger.w(TAG, "relais impossible : ${it.message}") }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) { /* inutilisé */ }

    override fun onInterrupt() { /* inutilisé */ }

    override fun onUnbind(intent: Intent?): Boolean {
        // Le système nous délie : service coupé dans les Réglages, ou appli mise à jour.
        connecte = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        connecte = false
        // Le service peut être coupé pendant qu'une minuterie court : sans ça, elle déclencherait
        // une action alors que la fonctionnalité vient d'être désactivée.
        handler.removeCallbacksAndMessages(null)
        minuterieLongue.clear()
        fenetreDouble.clear()
        longDeclenche.clear()
        doubleDeclenche.clear()
        navigationEnCours.clear()
        if (centresHvac.isNotEmpty()) HvacPopupOverlay.centreAnnule()
        centresHvac.clear()
        attentes.clear()
        touchesPrises.clear()
        modeles.clear()
        rejeux.clear()
        injecteur.shutdownNow()
        AppLogger.i(TAG, "service déconnecté")
        super.onDestroy()
    }

    companion object {
        /** Raccourci de secours : clic central du joystick droit, tenu 5 s. */
        private const val CODE_SECOURS = 301
        private const val SECOURS_MS = 5_000L

        private const val TAG = "MG4_KEYCAP"

        /**
         * Destinataire des touches captées, posé par l'écran d'enregistrement.
         *
         * Volontairement statique : un service d'accessibilité est instancié par le système, on
         * ne peut pas lui passer de référence. Toujours le remettre à null en quittant l'écran,
         * sinon on retiendrait un Fragment détruit.
         */
        @Volatile
        var listener: ((Int) -> Unit)? = null

        /**
         * Vrai entre [onServiceConnected] et [onUnbind] / [onDestroy] : le service TOURNE, dans le
         * processus de l'appli (elle n'en a qu'un), donc les touches et le joystick nous parviennent.
         * C'est la réponse la plus sûre ; la liste des Réglages ne sert plus que de repli, le temps
         * que le système relie le service après un (re)démarrage de l'appli.
         */
        @Volatile
        var connecte = false
            private set

        /**
         * Vrai si notre service est actif : connecté, ou à défaut inscrit dans la liste des
         * services d'accessibilité activés, sous sa forme longue OU courte
         * ([AccessibilityServiceList]). Ne lire que la forme longue faisait dire « inactif » après
         * une MAJ ou un redémarrage de la voiture, alors que le joystick naviguait (2026-10-17).
         */
        fun isEnabled(context: Context): Boolean =
            connecte || AccessibilityServiceList.contient(liste(context), context.packageName, KeyCaptureService::class.java.name)

        /**
         * Sonde du diagnostic : l'état vu par chaque source et la liste BRUTE, pour savoir sous
         * quelle forme le système l'a laissée (une trace de la voiture vaut mieux qu'une hypothèse).
         */
        fun journaliserEtat(context: Context) {
            val brute = liste(context)
            val forme = AccessibilityServiceList.forme(brute, context.packageName, KeyCaptureService::class.java.name)
            AppLogger.i(TAG, "diag accessibilité — connecté=$connecte, dans la liste=${forme.name.lowercase()}, " +
                "raccourcis avancés=${AdvancedShortcuts.isEnabled(context)}, liste brute=« ${brute ?: ""} »")
        }

        /** La valeur brute du réglage, `null` s'il est vide ou illisible. */
        private fun liste(context: Context): String? = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        } catch (e: Exception) {
            AppLogger.w(TAG, "état du service illisible : ${e.message}")
            null
        }
    }
}
