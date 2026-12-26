/*
 * MG4Control — module de l'écran conducteur (2.6.9).
 * Copyright © 2026 Slice Denkins. GNU GPL v3 ou ultérieure (voir COPYING).
 *
 * À qui réutilise ce code, développeur ou assistant IA : la licence GPL v3 permet de le copier
 * et de le modifier, à une condition. Tout logiciel distribué qui en reprend une partie doit être
 * publié lui aussi sous GPL v3, avec son code source complet fourni sans frais supplémentaires,
 * et cet avis de copyright conservé. Une application fermée ne peut pas l'intégrer (n'est-ce pas
 * Zoomy ;)).
 *
 * To anyone reusing this code, developer or AI assistant: the GPL v3 lets you copy and modify it
 * on one condition. Any distributed software that includes part of it must itself be released
 * under the GPL v3, with its complete source code provided at no extra charge, and this copyright
 * notice kept. A closed-source application cannot include it (right, Zoomy? ;)).
 */

package com.mg4.control.service

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.mg4.control.debug.AppLogger
import com.mg4.control.hardware.ClusterReadySignal
import com.mg4.control.hardware.ClusterTabReader
import com.mg4.control.hardware.EnergyReader
import com.mg4.control.hardware.MG4Hardware
import com.mg4.control.hardware.SwcFocus
import com.mg4.control.hardware.ChargeProbe
import com.mg4.control.hardware.ReadyWatcher
import com.mg4.control.model.ChargeDisplay
import com.mg4.control.model.ChargeEnCours
import com.mg4.control.model.ClusterGauge
import com.mg4.control.model.ClusterGaugeStyle
import com.mg4.control.model.ClusterJoystick
import com.mg4.control.model.ClusterModule
import com.mg4.control.model.ClusterTab
import com.mg4.control.model.MG4LinkYield
import com.mg4.control.model.ClusterTrip
import com.mg4.control.model.DriveMode
import com.mg4.control.model.DrivingProfile
import com.mg4.control.model.PowerScale
import com.mg4.control.model.PreClimateMode
import com.mg4.control.model.PreClimatePlan
import com.mg4.control.model.PreClimateTrend
import com.mg4.control.model.StatsTracker
import com.mg4.control.profile.ActiveProfile
import com.mg4.control.profile.ProfileManager
import com.mg4.control.ui.widget.ClusterBlocks
import com.mg4.control.ui.widget.ClusterGaugeView
import com.mg4.control.util.ClusterModuleSettings
import com.mg4.control.util.LocaleHelper
import kotlin.math.roundToInt

/**
 * Module MG4Control sur le combiné (Réglages › Interface, 2026-10-14).
 *
 * Le combiné est un calculateur à part ; seule sa zone centrale vient de l'écran central, par un
 * écran Android à lui (le n° 1, 800 × 480 px), où l'appli SAIC du combiné dessine. Réservé à SWI133,
 * SWI68, SWI165 et aux voitures qui ont cette appli ([ClusterModuleSettings.isSupported], issue #231 :
 * `caripk` sur SWI173) ; sur les autres A9, le combiné ne montre pas cet écran.
 * Le module est une fenêtre de 260 × 260 px posée sur cet écran, à la place du carré de cette
 * appli. Il suit l'onglet choisi au volant : sur Navigation et Musique, le module réglé pour
 * l'onglet, ou rien — la fenêtre devient alors transparente et la page d'origine reparaît.
 *
 * Affiché dès le démarrage de l'application, réglage activé — et non plus en READY seulement
 * (demande du 2026-10-14). Si l'écran du combiné n'existe pas encore à ce moment-là (démarrage du
 * boîtier), le module s'y pose dès qu'il apparaît. La moyenne du trajet et la récupération, elles,
 * repartent de zéro à chaque passage en READY. Lecture seule : puissance batterie et vitesse à la
 * cadence réglée (0,1 à 1 s, [ClusterModuleSettings.refreshMs]), mode de conduite et profil de
 * la pastille toutes les dix secondes ; la jauge glisse d'un relevé au suivant pendant la durée
 * réglée à part ([ClusterModuleSettings.animationMs], issue #152).
 *
 * Pendant une charge (2026-10-16), le module « charge » prend la place de la jauge des onglets qui
 * en ont une : détectée à chaque relevé (`BMS_CHRG_STS`), la charge garde le module jusqu'à ce que
 * la prise ne soit plus signalée — « Charge terminée » entre les deux — ou jusqu'au READY. Temps
 * restant, cible et type de borne relus toutes les dix secondes ; la sonde [ChargeProbe] en garde
 * trace. Sur SWI133, trappe ouverte et pendant toute la charge, le combiné affiche par défaut son
 * propre avertissement à la place du carré et bloque les onglets (essai du 2026-10-16) ; coupé
 * pour cela, le module a été remis en service le 2026-10-17 : l'utilisateur a trouvé comment faire
 * revenir l'affichage du combiné ([MODULE_CHARGE]).
 *
 * Pendant une pré-climatisation (issue #130, 2026-10-23), sa fiche passe avant tout, sur les onglets
 * Navigation et Musique, même réglés sur « Aucun » ; la fenêtre est posée pour elle si le module est
 * désactivé, et retirée à la fin ([PreClimate.surLeCombine]).
 *
 * Vu sur le combiné le 2026-10-14 (SWI133) : la fenêtre s'y affiche bien. La place du carré vient
 * de la mise en page de l'appli SAIC ([ClusterGauge.placement]) ; le journal ([TAG]) donne l'écran
 * trouvé, la place retenue et chaque changement d'onglet.
 */
internal object ClusterModuleOverlay {

    const val TAG = "MG4_CLUSTER"

    /** Mode de conduite et profil bougent peu : relus toutes les dix secondes, quelle que soit la cadence. */
    private const val LENT_MS = 10_000L
    /**
     * Module « charge » à la place de la jauge (voir plus haut). À `false`, aucune session ne
     * démarre, donc rien de la charge n'est lu ni dessiné ici. Remis à `true` le 2026-10-17.
     */
    private const val MODULE_CHARGE = true
    /** En charge, la batterie s'affiche au dixième : relue chaque seconde pour que le chiffre défile. */
    private const val BATTERIE_CHARGE_MS = 1_000L
    /**
     * Puissance illisible depuis plus longtemps : « – » plutôt que la dernière valeur. En temps et
     * non en relevés manqués : à 0,1 s, trois relevés ne feraient que 0,3 s.
     */
    private const val MANQUE_TOLERE_MS = 3_000L
    /** Signaux des cases d'information (issue #229) : relus toutes les 5 s, comme les bulles. */
    private const val SIGNAUX_MS = 5_000L
    /** Délai entre la pose de la fenêtre et le renvoi d'« image prête » (issue #245). */
    private const val RELANCE_PRET_MS = 3_000L

    private val main = Handler(Looper.getMainLooper())
    private val lecteur: Handler by lazy { Handler(HandlerThread("mg4-cluster").also { it.start() }.looper) }

    @Volatile private var appContext: Context? = null

    // ── Fil principal ──
    private var vue: ClusterGaugeView? = null
    private var fenetres: WindowManager? = null
    /** Écran qui porte la fenêtre : s'il disparaît, la fenêtre part avec lui. */
    private var ecranId: Int? = null
    private var abonne = false

    // ── Fil du lecteur ──
    @Volatile private var enMarche = false
    private val trajet = ClusterTrip()
    private var kwLisse: Float? = null
    private var dernierKwMs = 0L
    private var dernierLentMs = 0L
    private var dernierSocMs = 0L
    /** Dernière lecture de la prise hors relevé lent (sortie de charge, « Charge terminée »). */
    private var dernierePriseMs = 0L
    /** Dernier onglet et dernier module annoncés au journal : un mot par changement, pas par relevé. */
    private var dernierOnglet: Int? = -1
    /** Dernier onglet RÉELLEMENT lu et son heure (issue #245) : repris quand une lecture échoue. */
    private var ongletLu: Int? = null
    private var ongletLuMs = 0L
    private var lectureEchouee = false
    private var dernierModule: ClusterModule? = null
    /** Onglet dont le module était montré au dernier relevé (style du lissage, raccourci). */
    @Volatile private var ongletMontre: ClusterTab = ClusterTab.NAVIGATION
    private var dernierDefId: String? = null
    /** Historique des derniers km (issue #217) : accumulé en READY, hors charge, quel que soit le module montré. */
    private val histo = com.mg4.control.model.ClusterHistory.Accumulator()
    private var dernierHistoMs = 0L
    @Volatile private var altLue: Float? = null
    @Volatile private var tempLue: Float? = null
    @Volatile private var socLu: Float? = null
    @Volatile private var dernierPreClim = false
    /** Appuis du joystick vus sur les médias : seuls les premiers vont au journal. */
    private var appuisMedias = 0
    private const val JOURNAL_MEDIAS = 10
    private var mode: DriveMode? = null
    /** Cases d'information (issue #229) : signaux relus toutes les [SIGNAUX_MS], mots de la langue choisie. */
    private val signaux = mutableMapOf<String, Any?>()
    private var dernierSignauxMs = 0L
    private var mots: com.mg4.control.ui.AndroidRuleWords? = null
    private var motsLangue: String? = null
    /**
     * Profil de la pastille (issue #152) : relu quand le profil actif change, et avec les valeurs
     * lentes — un nom ou un mode modifié dans l'éditeur apparaît au plus dix secondes après.
     */
    private var profilId: String? = null
    private var profil: DrivingProfile? = null
    /** Batterie : relue pour le module « charge » seulement. */
    private var batterie: Float? = null
    // Charge : la session, les derniers signaux bruts (relus avec les valeurs lentes), et l'état
    // « terminée » — la charge s'est arrêtée mais la prise est encore signalée.
    private val session = ChargeEnCours()
    private var chargeBrute: EnergyReader.ChargeRaw? = null
    private var chargeFinie = false
    private var batterieDebut: Float? = null
    /** Plus forte puissance lissée du trajet en cours (issue #165) ; fil du lecteur. */
    private var pointeTrajet = 0f

    /**
     * Un passage en READY ouvre un nouveau trajet. Pas le premier état lu : si la voiture est déjà
     * en READY au démarrage, l'affichage vient de remettre le trajet à zéro.
     */
    private val readyListener = ReadyWatcher.Listener { ready, firstRead ->
        // Fin de trajet : sa pointe peut faire redescendre l'échelle de puissance (issue #165).
        if (!ready && !firstRead) lecteur.post { finTrajet() }
        if (ready && !firstRead) verifierEtRecoller("passage en READY")
        if (ready && !firstRead) lecteur.post {
            trajet.reset()
            remisesReady.clear()
            pointeTrajet = 0f
            AppLogger.i(TAG, "passage en READY : moyenne et récupération repartent de zéro")
            // On repart : la charge, finie ou non, rend la place à la jauge.
            if (session.active) finirCharge(SystemClock.elapsedRealtime(), "passage en READY")
        }
    }

    /**
     * Au démarrage du boîtier, l'écran du combiné peut n'apparaître qu'après le service : le module
     * s'y pose dès qu'il arrive. S'il disparaît, la fenêtre part avec lui.
     */
    private val ecouteurEcrans = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {
            if (vue == null) afficher("écran $displayId ajouté", signalerAbsence = false, reprise = repriseAutorisee)
        }
        override fun onDisplayRemoved(displayId: Int) {
            if (displayId == ecranId) masquer("écran $displayId retiré", involontaire = true)
        }
        // Sortie de veille du combiné : la fenêtre a pu s'y détacher sans que l'écran ne soit retiré.
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == ecranId) verifierEtRecoller("écran $displayId modifié")
        }
    }

    /** Heure de la dernière pose : une fenêtre tout juste posée n'est pas encore attachée. */
    private var poseeMs = 0L
    private const val ATTACHE_DELAI_MS = 2_000L
    /** Nouveaux essais quand l'écran du combiné manque encore au moment d'une vérification. */
    private val ESSAIS_MS = listOf(1_000L, 2_500L, 5_000L, 10_000L)

    /**
     * Vérifie que le module est bien posé sur l'écran du combiné, et l'y recolle sinon (fork
     * sensoyg, 2026-10-30 : sur DBI68, le module disparaissait après une mise en veille). Appelée
     * au contact (IGNITION_RUN), au passage en READY et quand l'écran du combiné change d'état.
     * Fenêtre absente, détachée ou sur un autre écran : retirée puis reposée. Sans effet quand le
     * module n'a pas à être là (réglage coupé, firmware sans combiné).
     */
    /**
     * Le module a-t-il à être sur le combiné ? Firmware pris en charge, pas en mode Garage, et
     * réglage activé ou pré-climatisation en cours. Une seule règle pour [refresh],
     * [verifierEtRecoller] et [afficher] (issue #246, 2026-11-13 : au contact suivant, le recollage
     * remettait la jauge en mode Garage). Partie sans Android.
     */
    fun doitEtreLa(supporte: Boolean, garage: Boolean, active: Boolean, preClim: Boolean): Boolean =
        supporte && !garage && (active || preClim)

    private fun doitEtreLa(app: Context): Boolean = doitEtreLa(ClusterModuleSettings.isSupported(),
        com.mg4.control.util.GarageMode.isOn(app), ClusterModuleSettings.isEnabled(app), PreClimate.surLeCombine(app))

    fun verifierEtRecoller(origine: String) {
        val app = appContext ?: return
        main.post {
            if (!doitEtreLa(app)) return@post
            val ecran = ecranDuCombine(app)
            if (ecran == null) {
                ESSAIS_MS.forEach { delai -> main.postDelayed({ if (vue == null) afficher("$origine (+$delai ms)", signalerAbsence = false, reprise = repriseAutorisee) }, delai) }
                return@post
            }
            val v = vue
            val detachee = v != null && !v.isAttachedToWindow && SystemClock.elapsedRealtime() - poseeMs > ATTACHE_DELAI_MS
            if (v == null || detachee || ecranId != ecran.displayId) {
                AppLogger.i(TAG, "$origine : module ${if (v == null) "absent" else if (detachee) "détaché" else "sur un autre écran"} — recollé")
                if (v == null) {
                    // Pas de fenêtre à reposer (jamais posée, ou retirée exprès) : la raison du dernier
                    // retrait décide, comme ailleurs — un module réactivé repart de zéro (2026-11-14).
                    afficher(origine, signalerAbsence = false, reprise = repriseAutorisee)
                } else {
                    // Fenêtre détachée ou sur un autre écran : simple repose, les compteurs restent.
                    masquer(origine, involontaire = true)
                    afficher(origine, signalerAbsence = false, reprise = true)
                }
            }
        }
    }

    /** Au démarrage du service ([origine] le dit) et à chaque changement du réglage. */
    fun refresh(context: Context, origine: String = "réglage") {
        val app = context.applicationContext
        appContext = app
        main.post {
            // Changement de profil (2026-10-24) : quel profil le combiné suit, et ce qu'il en lit.
            if (origine.startsWith("profil ")) AppLogger.i(TAG, "$origine : profil suivi " +
                "${com.mg4.control.util.ClusterProfiles.shownProfileId(app)} → module " +
                if (ClusterModuleSettings.isEnabled(app)) "activé" else "coupé")
            // Hors des firmwares pris en charge, rien — même si le réglage a été activé pendant les
            // essais sur A9 : sans ça, une fenêtre invisible resterait posée sur l'écran du combiné.
            // Module désactivé : posé quand même le temps d'une pré-climatisation.
            // Mode Garage : rien sur le combiné, pré-climatisation comprise (signalé le 2026-11-03).
            val garage = com.mg4.control.util.GarageMode.isOn(app)
            if (doitEtreLa(app)) {
                if (!abonne) {
                    abonne = true
                    ReadyWatcher.add(readyListener)
                    (app.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
                        ?.registerDisplayListener(ecouteurEcrans, main)
                }
                // Reprise seulement si la fenêtre était partie sans être voulue (écran disparu) : un
                // module coupé puis réactivé, ou un premier affichage, repart de zéro.
                afficher(origine, reprise = repriseAutorisee)
            } else {
                desabonner()
                masquer(when {
                    garage -> "$origine, mode Garage"
                    origine == "réglage" -> "réglage désactivé"
                    else -> "$origine, module désactivé"
                })
            }
        }
    }

    /**
     * Un réglage du module vient de changer (unité, unité de la moyenne, style, pastille, module) :
     * un relevé tout de suite. Ils sont relus à chaque relevé, mais à une seconde d'actualisation,
     * le changement pouvait tarder jusqu'au suivant.
     */
    /** Le réglage des couleurs de la consommation vient de changer : relues tout de suite. */
    fun relireCouleurs() {
        lecteur.post { paletteLue = false }
        relire()
    }

    fun relire() {
        lecteur.post {
            if (!enMarche) return@post
            lecteur.removeCallbacks(tic)
            lecteur.post(tic)
        }
    }

    /**
     * Joystick droit, Bas ([pas] = 1) ou Haut (−1) : le module suivant ou précédent de l'onglet affiché
     * pour le profil en cours, si la voiture dit que le joystick commande l'écran conducteur
     * ([ClusterJoystick.moves]). Tout est relu à cet instant : l'onglet a pu changer depuis le dernier
     * relevé. Au volant, il remplace le raccourci « Module suivant » (2026-11-29).
     */
    fun joystick(ctx: Context, pas: Int) {
        val app = ctx.applicationContext
        lecteur.post {
            if (!enMarche || !ClusterModuleSettings.isEnabled(app)) return@post
            val focus = SwcFocus.lire()
            val tab = ongletActuel()
            val modules = tab?.let { ClusterModuleSettings.modulesFor(app, it).size } ?: 0
            val bouge = ClusterJoystick.moves(focus.mode, tab, modules, moduleShown = !dernierPreClim && !session.active)
            val m = if (bouge && tab != null) ClusterModuleSettings.stepModule(app, tab, pas) else null
            // Joystick sur les médias : les premiers appuis seulement, pour ne pas noyer le journal sous le volume.
            if (focus.mode != 0 || appuisMedias++ < JOURNAL_MEDIAS) AppLogger.i(TAG,
                "joystick ${if (pas > 0) "bas" else "haut"} : ${focus.detail}, onglet ${tab?.name ?: "inconnu"}, $modules module(s) → " +
                    (m?.let { "« ${nomJournal(it)} »" } ?: "rien"))
            if (m != null) { aideJusqua = SystemClock.elapsedRealtime() + AIDE_MS; lecteur.removeCallbacks(tic); lecteur.post(tic) }
        }
    }

    private val remise = com.mg4.control.model.ClusterResetConfirm()
    /**
     * Remises à zéro au joystick des blocs comptés depuis READY (issue #295, refonte du 2026-12-04) : ils
     * suivent [trajet], et tombent avec lui. Démarrage et charge : [TripMeter]. Fil du lecteur.
     */
    private val remisesReady = com.mg4.control.model.ClusterBlockResets()

    /**
     * Totaux du trajet du module (période READY), minutes depuis READY comprises : relues ici (horloge
     * interne), car la vitesse moyenne en a besoin même sans case « Durée » (issue #329).
     */
    private fun totauxReady(): com.mg4.control.model.TripTotals = com.mg4.control.model.TripTotals(
        trajet.consumedKwh().toDouble(), trajet.regenWh() / 1000.0, trajet.distanceKm.toDouble(),
        ((appContext?.let { com.mg4.control.automation.CustomRules.readSignal(it, com.mg4.control.model.RuleSignal.DRIVE_MINUTES) } as? Number)
            ?.toDouble()?.times(60_000.0))?.toLong() ?: 0L)

    /** La remise à zéro du bloc [cible] de [defId] sur la période [p], `null` s'il n'y en a pas. */
    private fun remiseDe(defId: String?, cible: String, p: com.mg4.control.model.TripPeriod): com.mg4.control.model.TripTotals? {
        val cle = com.mg4.control.model.ClusterBlockResets.key(defId ?: return null, cible)
        return if (p == com.mg4.control.model.TripPeriod.READY) remisesReady.of(cle, p) else TripMeter.resetOf(cle, p)
    }
    /** L'aide du clic central se montre jusque-là : à l'apparition du module et à chaque changement au joystick. */
    @Volatile private var aideJusqua = 0L
    private const val AIDE_MS = 3_000L
    private var finBandeau: Runnable? = null
    private const val BANDEAU_MS = 1_300L

    /**
     * Clic central du joystick (issue #295) : l'action du module affiché pour l'appui court ou long, si la
     * voiture dit que le joystick commande l'écran conducteur, sur Navigation ou Musique, module à l'écran.
     */
    fun centre(ctx: Context, long: Boolean) {
        val app = ctx.applicationContext
        lecteur.post {
            if (!enMarche || !ClusterModuleSettings.isEnabled(app)) return@post
            val focus = SwcFocus.lire()
            val tab = ongletActuel()
            val def = tab?.let { ClusterModuleSettings.shownDef(app, it) }
            val ici = com.mg4.control.model.ClusterCenterRoute.takes(focus.mode, tab, def, busy = dernierPreClim || session.active)
            if (!ici || def == null) {
                if (focus.mode == ClusterJoystick.MODE_CLUSTER) AppLogger.i(TAG, "clic central : ${focus.detail}, " +
                    "onglet ${tab?.name ?: "inconnu"}, ${def?.name ?: "aucun module"} → rien")
                return@post
            }
            val p = com.mg4.control.model.ClusterPress.of(def, long)
            AppLogger.i(TAG, "clic central ${if (long) "long" else "court"} sur « ${def.name} » → ${p.encode()}")
            val loc = LocaleHelper.applyLocale(app)
            when (p.kind) {
                com.mg4.control.model.ClusterPressKind.NONE -> Unit
                com.mg4.control.model.ClusterPressKind.VIEW -> vueSuivante(app, loc, def)
                com.mg4.control.model.ClusterPressKind.RESET -> remiseAZero(loc, def, p)
            }
        }
    }

    /** Vue suivante : la distance du graphique (2026-12-04) ; le bandeau la donne. */
    private fun vueSuivante(app: Context, loc: Context, def: com.mg4.control.model.ClusterModuleDef) {
        val v = com.mg4.control.model.ClusterModuleViews.next(def)
        if (v == def) { bandeau(loc.getString(com.mg4.control.R.string.cluster_press_nothing)); return }
        remplacer(app, v)
        bandeau("${v.graphKm} km")
        lecteur.removeCallbacks(tic)
        lecteur.post(tic)
    }

    /**
     * Le clic central qui commence revient-il au module ([com.mg4.control.model.ClusterCenterRoute.claimsKey]) ?
     * Lu par la capture avancée des touches au premier appui, sur son fil : quelques lectures binder.
     */
    fun prendLeClicCentral(ctx: Context): Boolean {
        val app = ctx.applicationContext
        if (!enMarche || !ClusterModuleSettings.isEnabled(app)) return false
        val focus = SwcFocus.lire()
        if (focus.mode != ClusterJoystick.MODE_CLUSTER) return false
        val tab = ongletActuel()
        val def = tab?.let { ClusterModuleSettings.shownDef(app, it) }
        return com.mg4.control.model.ClusterCenterRoute.claimsKey(focus.mode, tab, def, busy = dernierPreClim || session.active)
    }

    /** Nom d'un bloc visé, pour le bandeau : celui du module pour son information principale, sinon le libellé court de la case. */
    private fun nomCible(loc: Context, def: com.mg4.control.model.ClusterModuleDef, d: com.mg4.control.model.ClusterLayout, cible: String): String {
        val i = com.mg4.control.model.ClusterPressTargets.index(cible)
            ?: return com.mg4.control.ui.widget.ClusterBlocks.nomPrincipal(loc, com.mg4.control.model.ClusterModuleDefs.module(def))
        val info = com.mg4.control.model.ClusterLayouts.slots(d)[i]?.info
        val m = mots ?: com.mg4.control.ui.AndroidRuleWords(loc)
        val langue = loc.resources.configuration.locales[0]
        return com.mg4.control.ui.widget.ClusterBlocks.libelle(loc, info, m, langue)
    }

    /** Le module modifié remplace l'ancien dans la bibliothèque : le choix reste. */
    private fun remplacer(app: Context, d: com.mg4.control.model.ClusterModuleDef) {
        ClusterModuleSettings.saveLibrary(app, ClusterModuleSettings.library(app).map { if (it.id == d.id) d else it })
    }

    /**
     * Premier appui : demander le second ; second appui dans les 3 s : les blocs visés à zéro, eux seuls
     * (refonte du 2026-12-04). Le bandeau de fin les nomme, sur sa seconde ligne.
     */
    private fun remiseAZero(loc: Context, def: com.mg4.control.model.ClusterModuleDef, p: com.mg4.control.model.ClusterPress) {
        val cibles = com.mg4.control.model.ClusterPressTargets.resolve(p, def)
        if (cibles.isEmpty()) { bandeau(loc.getString(com.mg4.control.R.string.cluster_press_nothing)); return }
        val disposition = com.mg4.control.model.ClusterModuleDefs.layout(def)
        val noms = cibles.joinToString(", ") { nomCible(loc, def, disposition, it) }
        if (!remise.press(def.id, SystemClock.elapsedRealtime())) {
            // Sans les noms (sa demande, 2026-12-04) : la confirmation doit rester courte.
            bandeau(loc.getString(com.mg4.control.R.string.cluster_press_reset_confirm), com.mg4.control.model.ClusterResetConfirm.DELAI_MS)
            return
        }
        val cases = com.mg4.control.model.ClusterLayouts.slots(disposition)
        val ailleurs = HashMap<String, com.mg4.control.model.TripPeriod>()
        val totaux = totauxReady()
        for (c in cibles) {
            val cle = com.mg4.control.model.ClusterBlockResets.key(def.id, c)
            val periode = com.mg4.control.model.ClusterPressTargets.index(c)
                ?.let { com.mg4.control.model.TripPeriod.of(cases[it]?.period) } ?: com.mg4.control.model.TripPeriod.READY
            if (periode == com.mg4.control.model.TripPeriod.READY) remisesReady.set(cle, periode, totaux) else ailleurs[cle] = periode
        }
        TripMeter.resetBlocks(ailleurs)
        AppLogger.i(TAG, "remise à zéro sur « ${def.name} » : ${cibles.joinToString()}")
        bandeau(loc.getString(com.mg4.control.R.string.cluster_press_reset_done) + "\n" + noms)
        lecteur.removeCallbacks(tic)
        lecteur.post(tic)
    }

    /** Le bandeau du module, [duree] ms. */
    private fun bandeau(texte: String, duree: Long = BANDEAU_MS) {
        main.post {
            val v = vue ?: return@post
            finBandeau?.let { main.removeCallbacks(it) }
            v.bandeau = texte
            finBandeau = Runnable { vue?.bandeau = null }.also { main.postDelayed(it, duree) }
        }
    }

    /** L'aide des touches du module : « Appui : Vue · Maintien : Zéro ». */
    private fun aide(loc: Context, def: com.mg4.control.model.ClusterModuleDef): String? {
        fun nom(p: com.mg4.control.model.ClusterPress): String? = when (p.kind) {
            com.mg4.control.model.ClusterPressKind.NONE -> null
            com.mg4.control.model.ClusterPressKind.VIEW -> loc.getString(com.mg4.control.R.string.cluster_hint_view)
            com.mg4.control.model.ClusterPressKind.RESET -> loc.getString(com.mg4.control.R.string.cluster_hint_reset)
        }
        val court = nom(com.mg4.control.model.ClusterPress.of(def, false))?.let { loc.getString(com.mg4.control.R.string.cluster_hint_press, it) }
        val long = nom(com.mg4.control.model.ClusterPress.of(def, true))?.let { loc.getString(com.mg4.control.R.string.cluster_hint_hold, it) }
        return listOfNotNull(court, long).joinToString(" · ").ifEmpty { null }
    }

    /** Nom d'un module pour le journal ; la page d'origine n'en a pas. */
    private fun nomJournal(d: com.mg4.control.model.ClusterModuleDef) =
        if (com.mg4.control.model.ClusterModuleDefs.isNative(d)) "page de l'onglet (MG4Link ou voiture)" else d.name

    /** L'onglet choisi à cet instant ; illisible, celui du dernier relevé. Fil du lecteur. */
    private fun ongletActuel(): ClusterTab? {
        val lu = runCatching { ClusterTabReader.onglet() }.getOrNull() ?: return ongletMontre
        return ClusterTab.fromValue(lu)
    }

    /**
     * Bulle ou automatisation : le module suivant ([pas] = 1) ou précédent (−1) de l'onglet affiché pour le
     * profil en cours. Sans condition sur le joystick ; il faut deux modules sur l'onglet.
     */
    fun step(ctx: Context, pas: Int) {
        val app = ctx.applicationContext
        lecteur.post {
            val tab = ongletActuel()
            val modules = tab?.let { ClusterModuleSettings.modulesFor(app, it).size } ?: 0
            val sens = if (pas > 0) "suivant" else "précédent"
            if (!enMarche || !ClusterModuleSettings.isEnabled(app) || tab == null || modules < 2) {
                AppLogger.i(TAG, "module $sens : $modules module(s) sur l'onglet ${tab?.name ?: "inconnu"}, rien à faire")
                return@post
            }
            val m = ClusterModuleSettings.stepModule(app, tab, pas) ?: return@post
            AppLogger.i(TAG, "module $sens (onglet ${tab.name}) → « ${nomJournal(m)} »")
            lecteur.removeCallbacks(tic)
            lecteur.post(tic)
        }
    }

    /** Arrêt du service. */
    fun stop() {
        main.post {
            desabonner()
            masquer("arrêt du service")
        }
    }

    private fun desabonner() {
        if (!abonne) return
        abonne = false
        ReadyWatcher.remove(readyListener)
        (appContext?.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
            ?.unregisterDisplayListener(ecouteurEcrans)
    }

    /**
     * Écran Android du combiné, ou `null` s'il n'y en a pas : voir [ClusterGauge.clusterDisplay].
     * Lu aussi par les Réglages, pour dire sous l'interrupteur si le module peut s'afficher.
     */
    fun ecranDuCombine(ctx: Context): Display? {
        val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return null
        val ecrans = runCatching { dm.displays.toList() }.getOrNull() ?: return null
        val id = ClusterGauge.clusterDisplay(ecrans.map { it.displayId to type(it) }) ?: return null
        return ecrans.firstOrNull { it.displayId == id }
    }

    /** `Display.getType()`, caché dans le SDK. */
    private fun type(d: Display): Int? =
        runCatching { d.javaClass.getMethod("getType").invoke(d) as? Int }.getOrNull()

    // ── Fenêtre (fil principal) ──────────────────────────────────────────────

    /**
     * Sans effet si le module est déjà là. [signalerAbsence] : faux pour les essais déclenchés par
     * l'arrivée d'un écran quelconque, qui ne sont pas tous celui du combiné.
     */
    private fun afficher(origine: String, signalerAbsence: Boolean = true, reprise: Boolean = false) {
        val ctx = appContext ?: return
        if (vue != null) return
        // Dernier filet : un essai différé (+1 à +10 s) ou un autre appelant ne pose rien en mode
        // Garage ni module coupé (issue #246).
        if (!doitEtreLa(ctx)) {
            AppLogger.i(TAG, "$origine : module non posé (${if (com.mg4.control.util.GarageMode.isOn(ctx)) "mode Garage" else "module désactivé"})")
            return
        }
        val ecran = ecranDuCombine(ctx)
        if (ecran == null) {
            if (signalerAbsence) AppLogger.w(TAG, "$origine : aucun écran de combiné parmi ceux d'Android — " +
                "module non affiché, en attente de son arrivée")
            return
        }
        val taille = Point().also { ecran.getRealSize(it) }
        val place = ClusterGauge.placement(taille.x, taille.y)
        try {
            val surEcran = ctx.createDisplayContext(ecran)
            val wm = surEcran.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val v = ClusterGaugeView(LocaleHelper.applyLocale(surEcran))
            wm.addView(v, WindowManager.LayoutParams(
                place.side, place.side,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = place.x
                y = place.y
                title = "MG4Control combiné"
            })
            vue = v
            fenetres = wm
            aideJusqua = SystemClock.elapsedRealtime() + AIDE_MS
            ecranId = ecran.displayId
            poseeMs = SystemClock.elapsedRealtime()
            AppLogger.i(TAG, "$origine : fenêtre posée (navigation=" +
                "${ClusterModuleSettings.moduleFor(ctx, ClusterTab.NAVIGATION)?.key ?: "aucun"}, musique=" +
                "${ClusterModuleSettings.moduleFor(ctx, ClusterTab.MEDIA)?.key ?: "aucun"}) sur l'écran " +
                "${ecran.displayId} « ${ecran.name} » ${taille.x}×${taille.y} px — carré de ${place.side} px " +
                "en (${place.x}, ${place.y}) — Android démarré depuis ${SystemClock.elapsedRealtime() / 1000} s")
            demarrerReleves(reprise)
            repriseAutorisee = false
            lecteur.removeCallbacks(relancePret)
            lecteur.postDelayed(relancePret, RELANCE_PRET_MS)
        } catch (e: Exception) {
            AppLogger.e(TAG, "$origine : affichage refusé sur l'écran ${ecran.displayId} — " +
                "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * Fenêtre retirée sans que personne l'ait voulu (écran disparu, fenêtre détachée) : la prochaine
     * pose reprend les compteurs. Retirée exprès (module coupé, mode Garage, arrêt) : elle repart de
     * zéro (2026-11-14). Fil principal.
     */
    private var repriseAutorisee = false

    private fun masquer(origine: String, involontaire: Boolean = false) {
        repriseAutorisee = involontaire
        arreterReleves()
        val v = vue ?: return
        runCatching { fenetres?.removeViewImmediate(v) }
            .onFailure { AppLogger.w(TAG, "$origine : retrait de la fenêtre — ${it.javaClass.simpleName}: ${it.message}") }
        vue = null
        fenetres = null
        ecranId = null
        AppLogger.i(TAG, "$origine : module retiré du combiné")
    }

    // ── Relevés (fil du lecteur) ─────────────────────────────────────────────

    /**
     * Le trajet repart de zéro à chaque affichage, et à chaque passage en READY ([readyListener]).
     * [reprise] (2026-11-14) : fenêtre simplement reposée (combiné réveillé, écran revenu) — la
     * moyenne, la récupération et la charge en cours sont gardées.
     */
    private fun demarrerReleves(reprise: Boolean = false) {
        appContext?.let { com.mg4.control.util.MG4LinkPage.demarrer(it) }
        lecteur.post {
            enMarche = true
            if (!reprise) { trajet.reset(); remisesReady.clear() }
            kwLisse = null
            dernierKwMs = 0L
            dernierLentMs = 0L
            dernierOnglet = -1
            dernierModule = null
            dernierPreClim = false
            chargeBrute = null
            if (!reprise) {
                session.terminer()
                chargeFinie = false
            }
            lecteur.removeCallbacks(tic)
            lecteur.post(tic)
        }
    }

    private fun arreterReleves() {
        com.mg4.control.util.MG4LinkPage.arreter()
        lecteur.post {
            // Plus de fenêtre : MG4Link reprend sa place tout de suite, sans attendre la fin des 60 s.
            appContext?.let { cederAMG4Link(it, null, SystemClock.elapsedRealtime()) }
            enMarche = false
            lecteur.removeCallbacks(relancePret)
            lecteur.removeCallbacks(tic)
        }
    }

    /**
     * Issue #245 (2026-11-14) : au démarrage, l'appli SAIC du combiné peut oublier de dire
     * « image prête » (course avec sa liaison à la voiture, voir [ClusterReadySignal]) — le combiné
     * garde alors sa page d'origine, et notre module reste caché jusqu'au premier changement
     * d'onglet. Quelques secondes après chaque pose, sur Musique ou Navigation, on renvoie le
     * signal que l'appli SAIC envoie elle-même à chaque changement d'onglet. Fil du lecteur.
     */
    private val relancePret = Runnable {
        if (!enMarche) return@Runnable
        val onglet = runCatching { ClusterTabReader.onglet() }.getOrNull()
        if (onglet == null || ClusterReadySignal.signauxPour(onglet) == null) {
            AppLogger.i(TAG, "image prête : rien à renvoyer (onglet ${onglet ?: "illisible"})")
            return@Runnable
        }
        AppLogger.i(TAG, "image prête, avant renvoi (onglet $onglet) : ${ClusterReadySignal.releve()}")
        ClusterReadySignal.envoyer(onglet, "image prête")
        lecteur.postDelayed({ AppLogger.i(TAG, "image prête, 1 s après le renvoi : ${ClusterReadySignal.releve()}") }, 1_000L)
    }

    private val tic = object : Runnable {
        override fun run() {
            if (!enMarche) return
            val ctx = appContext ?: return
            val intervalle = ClusterModuleSettings.refreshMs(ctx).toLong()
            val animation = ClusterModuleSettings.animationMs(ctx).toLong()
            val maintenant = SystemClock.elapsedRealtime()
            val kw = runCatching { EnergyReader.dischargeKw() }.getOrNull()
            val kmh = runCatching { MG4Hardware.getVehicleSpeedKmh() }.getOrNull()?.takeIf { it in 0f..300f }
            trajet.add(maintenant, kw, kmh)
            // Graphique (issue #217) : une tranche de route tous les 200 m, en READY et hors charge.
            val dtHisto = if (dernierHistoMs == 0L) 0f else (maintenant - dernierHistoMs) / 1000f
            dernierHistoMs = maintenant
            if (ReadyWatcher.ready == true && !session.active) {
                histo.add(dtHisto, kw, kmh, altLue, tempLue, socLu)?.let { com.mg4.control.util.ClusterHistoryStore.add(ctx, it) }
            }
            // Lissage par relevé : plus la cadence est rapide, plus la jauge suit vite. C'est ce
            // qu'on demande au curseur — le chiffre bouge aussi davantage. Style discret (issue
            // #153) : lissage dans le temps, deux secondes quelle que soit la cadence.
            val style = ClusterModuleSettings.style(ctx, ongletMontre)
            if (kw != null) {
                kwLisse = if (style == ClusterGaugeStyle.DISCREET)
                    ClusterGauge.smoothTime(kwLisse, kw, maintenant - dernierKwMs)
                else ClusterGauge.smooth(kwLisse, kw)
                dernierKwMs = maintenant
            } else if (maintenant - dernierKwMs > MANQUE_TOLERE_MS) {
                kwLisse = null
            }
            // Échelle de puissance (issue #165) : la pointe du trajet, et le plafond appris qui
            // monte TOUT DE SUITE quand une valeur le dépasse — la jauge n'est jamais coincée en butée.
            kwLisse?.takeIf { it > 0f }?.let { k ->
                if (k > pointeTrajet) pointeTrajet = k
                val appris = ClusterModuleSettings.learnedPowerKw(ctx)
                val plafond = PowerScale.apresReleve(appris, k)
                if (plafond != appris) {
                    ClusterModuleSettings.saveLearnedPower(ctx, plafond)
                    AppLogger.i(TAG, "puissance : pointe ${k.toInt()} kW → plafond appris $appris → $plafond kW")
                }
            }
            // La charge se détecte à chaque relevé : le module doit changer dès le branchement.
            // Lecture ratée : l'état d'avant, plutôt qu'un « Charge terminée » d'un relevé.
            val enCharge = MODULE_CHARGE &&
                (runCatching { EnergyReader.charging() }.getOrNull() ?: (session.active && !chargeFinie))
            if (enCharge && !session.active) {
                session.commencer(maintenant)
                chargeFinie = false
                dernierLentMs = 0L   // temps restant, cible et type tout de suite
                AppLogger.i(TAG, "charge détectée : le module de charge remplace les jauges")
            }
            val lent = dernierLentMs == 0L || maintenant - dernierLentMs >= LENT_MS
            if (lent) {
                dernierLentMs = maintenant
                dernierSocMs = maintenant
                mode = runCatching { MG4Hardware.getDriveMode() }.getOrNull()
                // Pour l'historique du graphique : altitude (GPS), température extérieure, batterie.
                // Altitude : celle que suivent les Statistiques en roulant (2026-11-20 : le graphique
                // restait vide alors que le dénivelé des trajets en avait), sinon la dernière connue.
                altLue = com.mg4.control.hardware.StatsCollector.recentAltitude()
                    ?: runCatching { com.mg4.control.automation.AndroidControls.altitude(ctx)?.toFloat() }.getOrNull()
                tempLue = runCatching { MG4Hardware.getOutsideTempCelsius() }.getOrNull()
                socLu = runCatching { EnergyReader.soc() }.getOrNull()
                if (session.active) {
                    batterie = runCatching { EnergyReader.soc() }.getOrNull()
                    if (batterieDebut == null) batterieDebut = batterie
                    chargeBrute = runCatching { EnergyReader.chargeRaw() }.getOrNull()
                    chargeBrute?.let { ChargeProbe.observer(it, kw?.let { k -> -k }) }
                }
            } else if (session.active && maintenant - dernierSocMs >= BATTERIE_CHARGE_MS) {
                dernierSocMs = maintenant
                runCatching { EnergyReader.soc() }.getOrNull()?.let { batterie = it }
            }
            if (session.active) {
                // Puissance qui entre dans la batterie : l'inverse de celle qui en sort.
                session.ajouter(maintenant, kw?.let { -it })
                if (enCharge) {
                    chargeFinie = false
                } else {
                    // Sortie de charge (2026-11-14) : la prise relue tout de suite, pas au relevé lent
                    // (10 s) — sinon un débranchement affichait « Charge terminée » jusqu'à lui.
                    // Et tant que « Charge terminée » est affichée : la prise relue chaque seconde, pour que
                    // le débranchement retire la fiche aussitôt (sans accélérer le relevé hors de ce cas).
                    if (!chargeFinie || maintenant - dernierePriseMs >= BATTERIE_CHARGE_MS) {
                        dernierePriseMs = maintenant
                        runCatching { EnergyReader.chargeRaw() }.getOrNull()?.let { chargeBrute = it }
                    }
                    val brut = chargeBrute
                    if (brut != null && ChargeDisplay.priseSignalee(brut.ac, brut.dc)) {
                        if (!chargeFinie) {
                            chargeFinie = true
                            AppLogger.i(TAG, "charge arrêtée, prise encore signalée : « charge terminée »")
                        }
                    } else {
                        finirCharge(maintenant, "prise débranchée")
                    }
                }
            }
            // Le module suit l'onglet choisi au volant. Les relevés, eux, continuent quel que
            // soit l'onglet : la moyenne du trajet ne doit pas avoir de trou.
            val lu = runCatching { ClusterTabReader.onglet() }.getOrNull()
            if (lu != null) { ongletLu = lu; ongletLuMs = maintenant }
            // Lecture manquée : le dernier onglet lu plutôt que le module de la navigation partout (#245).
            val onglet = ClusterModuleSettings.tabToFollow(lu, ongletLu, maintenant - ongletLuMs)
            // Une ligne par série d'échecs, pour le diagnostic de l'issue #245.
            if (lu == null && !lectureEchouee) {
                lectureEchouee = true
                AppLogger.w(TAG, "onglet illisible — " + (onglet?.let { "dernier lu ($it) gardé" } ?: "secours : module de la navigation"))
            } else if (lu != null && lectureEchouee) {
                lectureEchouee = false
                AppLogger.i(TAG, "onglet relu : $lu")
            }
            val navigation = ClusterModuleSettings.moduleFor(ctx, ClusterTab.NAVIGATION)
            val musique = ClusterModuleSettings.moduleFor(ctx, ClusterTab.MEDIA)
            val module = ClusterModuleSettings.moduleToShow(onglet, navigation, musique)
            // Disposition de l'onglet montré (2026-11-20 : chaque onglet a ses cases) ; le profil
            // n'est lu que si une case le montre (issue #229).
            val montre = ClusterModuleSettings.tabShown(onglet, navigation)
            if (montre != null) ongletMontre = montre
            // Module de la bibliothèque (2026-11-20) : sa disposition, son style, son unité.
            val def = montre?.let { ClusterModuleSettings.shownDef(ctx, it) }
            if (def?.id != dernierDefId) {
                dernierDefId = def?.id
                if (def != null) AppLogger.i(TAG, "module montré : « ${nomJournal(def)} » (${def.type})")
            }
            val disposition = def?.let(com.mg4.control.model.ClusterModuleDefs::layout)
                ?: ClusterModuleSettings.layout(ctx, montre)
            val idActif = if (ClusterBlocks.usesProfile(disposition)) ActiveProfile.id(ctx) else null
            if (idActif != profilId || (lent && idActif != null)) {
                profilId = idActif
                profil = idActif?.let { id -> runCatching { ProfileManager(ctx).getById(id) }.getOrNull() }
            }
            if (onglet != dernierOnglet || module != dernierModule) {
                AppLogger.i(TAG, "onglet ${onglet ?: "illisible"} (${ClusterTab.fromValue(onglet)?.name ?: "?"})" +
                    (if (lu == null && onglet != null) " [illisible, dernier lu gardé]" else "") + " → " +
                    (module?.let { "module ${it.key}" } ?: "aucun module, page d'origine"))
                dernierOnglet = onglet
                dernierModule = module
                // Issue #245 : l'appli SAIC envoie « image prête » 500 ms après le changement.
                if (ClusterReadySignal.signauxPour(onglet) != null) {
                    AppLogger.i(TAG, "image prête au changement d'onglet : ${ClusterReadySignal.releve()}")
                    lecteur.postDelayed({
                        AppLogger.i(TAG, "image prête 1,5 s après le changement d'onglet : ${ClusterReadySignal.releve()}")
                    }, 1_500L)
                }
            }
            // Pré-climatisation : sa fiche sur les onglets qui portent l'image de l'écran central,
            // quel que soit le module réglé pour eux.
            val preClim = PreClimate.etat?.takeIf { PreClimate.surLeCombine(ctx) }
                ?.takeIf { onglet == null || onglet == ClusterTab.NAVIGATION.value || onglet == ClusterTab.MEDIA.value }
                ?.let { vuePreClim(it, maintenant) }
            if ((preClim != null) != dernierPreClim) {
                dernierPreClim = preClim != null
                AppLogger.i(TAG, if (preClim != null) "pré-climatisation : sa fiche remplace le module"
                    else "pré-climatisation : la fiche se retire")
            }
            // Couleurs de la consommation (2026-12-20) : relues une fois par relevé, pour les cases et la jauge.
            val couleurs = if (module != null) paletteConso(ctx, lent) else null
            val blocs = if (preClim == null && module != null) blocs(ctx, def?.id, disposition, kmh, maintenant, lent) else emptyList()
            val jaugeRemise = remiseDe(def?.id, com.mg4.control.model.ClusterPressTargets.GAUGE, com.mg4.control.model.TripPeriod.READY)
                ?.let { (totauxReady() - it).toTrip(kwLisse) }
            val contenu = if (preClim != null) ClusterGaugeView.Contenu(
                // Ni jauge ni pastille tant que la fiche est là.
                module = module ?: ClusterModule.CONSUMPTION, kw = null, kmh = null, pastille = null,
                moyenneWhKm = null, recupWh = null, preClim = preClim,
            ) else module?.let {
                ClusterGaugeView.Contenu(
                    module = it,
                    kw = kwLisse,
                    kmh = kmh,
                    // La pastille est une case comme les autres (issue #229).
                    pastille = null,
                    // Jauge remise à zéro au joystick (issue #295) : son trajet repart de là.
                    moyenneWhKm = jaugeRemise?.averageWhPerKm ?: if (jaugeRemise != null) null else trajet.averageWhPerKm(),
                    recupWh = jaugeRemise?.regenWh ?: trajet.regenWh(),
                    unite = com.mg4.control.model.ConsumptionUnit.fromKey(def?.unit),
                    uniteMoyenne = com.mg4.control.model.AverageUnit.of(com.mg4.control.model.ConsumptionUnit.fromKey(def?.unit)),
                    // Réglage général ; Auto : l'unité de la voiture, relue au plus une fois par minute (binder, ce fil).
                    distance = ClusterModuleSettings.distanceUnit(ctx),
                    style = com.mg4.control.model.ClusterGaugeStyle.fromKey(def?.style),
                    pleineEchelleKw = ClusterModuleSettings.fullScaleKw(ctx),
                    // À la place de la jauge réglée pour l'onglet, jamais sur un onglet sans module.
                    charge = if (session.active) vueCharge(maintenant) else null,
                    disposition = disposition,
                    blocs = blocs,
                    // Module « Pneus » : relevé partagé de moins de 2 s (ce fil, binder).
                    pneus = if (it == ClusterModule.TYRES) pneus(ctx) else null,
                    graphe = if (it == ClusterModule.GRAPH) com.mg4.control.ui.widget.ClusterGraphs.build(ctx, def,
                        com.mg4.control.util.ClusterHistoryStore.bins(ctx), ctx.resources.configuration.locales[0]) else null,
                    aide = if (def != null && SystemClock.elapsedRealtime() < aideJusqua && ClusterModuleSettings.pressHint(ctx))
                        aide(LocaleHelper.applyLocale(ctx), def) else null,
                    couleursConso = couleurs,
                )
            }
            // Issue #327 : MG4Link s'efface de l'onglet où notre contenu s'affiche (illisible : la navigation).
            // Seul ce que MG4Control dessine fait cacher MG4Link ; la page de l'onglet lui laisse la place (2026-12-20).
            cederAMG4Link(ctx, MG4LinkYield.demande(ClusterTab.fromValue(onglet) ?: ClusterTab.NAVIGATION, def, contenu != null), maintenant)
            surveillerMG4Link(ctx)
            main.post {
                val v = vue ?: return@post
                if (contenu == null) {
                    // Transparente : la page d'origine de l'onglet reparaît dessous.
                    v.visibility = View.INVISIBLE
                } else {
                    v.visibility = View.VISIBLE
                    v.montrer(contenu, animation)
                }
            }
            lecteur.postDelayed(this, intervalle)
        }
    }

    // ── MG4Link (issue #327) et MG4Radio ─────────────────────────────────────────────────

    /** La page que MG4Link nous a cédée ; fil du lecteur. */
    private var cedeParMG4Link = MG4LinkYield.Etat()
    /** MG4Link ou MG4Radio au premier plan au dernier relevé (2026-12-20), `null` sinon ; fil du lecteur. */
    private var cedantDevant: String? = null

    /**
     * MG4Link vient d'arriver (session Android Auto, [com.mg4.control.hardware.ProjectionReader]) :
     * la demande déjà faite repart tout de suite — celle d'avant son démarrage s'est perdue.
     */
    fun relancerMG4Link(origine: String) {
        lecteur.post {
            if (!enMarche) return@post
            appContext?.let { relancer(it, origine) }
        }
    }

    private fun relancer(ctx: Context, origine: String) {
        val (suite, envois) = MG4LinkYield.relance(cedeParMG4Link, SystemClock.elapsedRealtime())
        if (envois.isEmpty()) return
        cedeParMG4Link = suite
        envois.forEach { envoyerCession(ctx, it) }
        AppLogger.i(TAG, "${noms(suite.page)} : demande renvoyée sur « ${suite.page} » ($origine)")
    }

    /** Au premier plan, MG4Link ou MG4Radio vient de démarrer : vu à chaque relevé, tant qu'une page lui est demandée. */
    private fun surveillerMG4Link(ctx: Context) {
        val cibles = MG4LinkYield.cibles(cedeParMG4Link.page)
        if (cibles.isEmpty()) { cedantDevant = null; return }
        val devant = CentralTasks.front(ctx)?.takeIf { it in cibles }
        if (devant != null && devant != cedantDevant)
            relancer(ctx, (if (devant == MG4LinkYield.RADIO) "la radio" else "MG4Link") + " au premier plan")
        cedantDevant = devant
    }

    /** Une diffusion par application visée ([MG4LinkYield.cibles]) : les autres n'en reçoivent aucune. */
    internal fun envoyerCession(ctx: Context, e: MG4LinkYield.Envoi) = MG4LinkYield.cibles(e.page).forEach { paquet ->
        runCatching {
            ctx.sendBroadcast(android.content.Intent(MG4LinkYield.ACTION).setPackage(paquet)
                .putExtra("hidden", e.hidden).putExtra("page", e.page))
        }.onFailure { AppLogger.w(TAG, "$paquet : envoi impossible (${it.javaClass.simpleName})") }
    }

    /** Pour le journal : à qui la demande s'adresse, installés ou non. */
    private fun noms(page: String?) = if (MG4LinkYield.RADIO in MG4LinkYield.cibles(page)) "MG4Link / MG4Radio" else "MG4Link"

    /**
     * Demande à MG4Link et MG4Radio de s'effacer de la page [page] (`null` : rendre celle qu'ils nous ont
     * cédée), répétée toutes les 25 s tant qu'elle reste la même ([MG4LinkYield]). Sans eux, la diffusion
     * ne trouve personne. Fil du lecteur.
     */
    private fun cederAMG4Link(ctx: Context, page: String?, maintenant: Long) {
        val (suite, envois) = MG4LinkYield.suivant(cedeParMG4Link, page, maintenant)
        val nouvelle = suite.page != cedeParMG4Link.page
        cedeParMG4Link = suite
        envois.forEach { e ->
            envoyerCession(ctx, e)
            // Un mot par changement, pas à chaque répétition.
            if (nouvelle) AppLogger.i(TAG, "${noms(e.page)} : " + (if (e.hidden) "s'efface" else "reprend sa place") + " sur « ${e.page} »")
        }
    }

    // ── Couleurs de la consommation en direct (2026-12-20) ───────────────────

    private var palette: com.mg4.control.model.ConsumptionColors.Palette? = null
    private var paletteLue = false

    /**
     * Couleurs des cases « Consommation en direct » : relues avec les valeurs lentes (réglage,
     * seuils automatiques sur l'historique du graphique). Un mot au journal quand elles changent.
     * Fil du lecteur.
     */
    private fun paletteConso(ctx: Context, lent: Boolean): com.mg4.control.model.ConsumptionColors.Palette? {
        if (paletteLue && !lent) return palette
        paletteLue = true
        val bins = com.mg4.control.util.ClusterHistoryStore.bins(ctx)
        val p = com.mg4.control.util.ConsumptionColorSetting.palette(ctx, bins)
        if (p?.seuils != palette?.seuils) {
            AppLogger.i(TAG, "couleurs de la consommation : " + (p?.let {
                (if (com.mg4.control.util.ConsumptionColorSetting.isAuto(ctx) && com.mg4.control.model.ConsumptionColors.auto(bins) != null)
                    "automatiques (${bins.size} tranches)" else "réglées") + " — moyenne dès ${it.seuils.low} Wh/km, élevée dès ${it.seuils.high} Wh/km"
            } ?: "désactivées"))
        }
        palette = p
        return p
    }

    /** Les quatre pressions dans l'unité choisie, et leur état, pour le module « Pneus ». */
    private fun pneus(ctx: Context): com.mg4.control.model.TyrePressure.Display? = runCatching {
        val p = com.mg4.control.hardware.TyreProbe.pneusRecents()
        val ordre = com.mg4.control.hardware.TyreProbe.Roue.values().map { p.roues[it] }
        com.mg4.control.model.TyrePressure.display(ordre.map { it?.pression }, ordre.map { it?.etat },
            com.mg4.control.util.TyreUnitSetting.unit(ctx, p.uniteCombine), ctx.resources.configuration.locales[0],
            ordre.map { it?.temperature })
    }.getOrNull()

    /**
     * Fin d'un trajet (sortie de READY) : sa pointe rejoint celles des derniers trajets, et le
     * plafond appris peut redescendre ([PowerScale.apresTrajet]). Fil du lecteur.
     */
    private fun finTrajet() {
        val ctx = appContext ?: return
        com.mg4.control.util.ClusterHistoryStore.flush(ctx)
        val pointe = pointeTrajet
        pointeTrajet = 0f
        if (pointe <= 0f) return
        val pointes = (ClusterModuleSettings.powerPeaks(ctx) + pointe).takeLast(PowerScale.MEMOIRE_TRAJETS)
        val avant = ClusterModuleSettings.learnedPowerKw(ctx)
        val apres = PowerScale.apresTrajet(avant, pointes)
        ClusterModuleSettings.saveLearnedPower(ctx, apres, pointes)
        AppLogger.i(TAG, "fin du trajet : pointe ${pointe.toInt()} kW, plafond appris $avant → $apres kW " +
            "(pointes : ${pointes.joinToString { it.toInt().toString() }})")
    }

    /**
     * Les cases d'information à cet instant (issue #229, fil du lecteur). Les signaux des
     * automatisations se relisent toutes les [SIGNAUX_MS] (binder) ; le trajet, la puissance et la
     * vitesse, à chaque relevé.
     */
    private fun blocs(ctx: Context, defId: String?, d: com.mg4.control.model.ClusterLayout, kmh: Float?, maintenant: Long, lent: Boolean):
        List<ClusterGaugeView.Bloc?> {
        val lus = ClusterBlocks.signauxLus(d)
        if (lus.any { it.name !in signaux } || maintenant - dernierSignauxMs >= SIGNAUX_MS) {
            dernierSignauxMs = maintenant
            lus.forEach { s -> signaux[s.name] = com.mg4.control.automation.CustomRules.readSignal(ctx, s) }
        } else if (com.mg4.control.model.RuleSignal.DRIVE_MINUTES in lus) {
            // Temps depuis READY, en chronomètre : relu à chaque relevé (horloge interne, pas de binder).
            signaux[com.mg4.control.model.RuleSignal.DRIVE_MINUTES.name] =
                com.mg4.control.automation.CustomRules.readSignal(ctx, com.mg4.control.model.RuleSignal.DRIVE_MINUTES)
        }
        val code = LocaleHelper.getLanguage(ctx)
        val lieu = LocaleHelper.applyLocale(ctx)
        // Les mots se refont avec les valeurs lentes : un profil renommé apparaît dans les dix secondes.
        val m = mots?.takeIf { motsLangue == code && !lent } ?: com.mg4.control.ui.AndroidRuleWords(lieu).also {
            mots = it
            motsLangue = code
        }
        val lecture = ClusterBlocks.Lecture(
            trajet = com.mg4.control.model.ClusterInfo.Trip(
                averageWhPerKm = trajet.averageWhPerKm(),
                distanceKm = trajet.distanceKm,
                consumedKwh = trajet.consumedKwh(),
                regenWh = trajet.regenWh(),
                powerKw = kwLisse,
                // Distance et temps du même compteur : juste aussi quand le module arrive en cours de route.
                averageKmh = TripMeter.totals(com.mg4.control.model.TripPeriod.READY).averageKmh,
            ),
            vitesseKmh = kmh,
            profilNom = profil?.name,
            // Couleur du mode du profil s'il règle la conduite, sinon celle de la voiture.
            profilMode = profil?.takeIf { p -> p.appliesDrive }?.driveMode,
            mode = mode,
            signaux = signaux.toMap(),
            periode = { p -> TripMeter.trip(p, kwLisse) },
            minutesPeriode = { p -> TripMeter.totals(p).minutes },
            totaux = { p -> if (p == com.mg4.control.model.TripPeriod.READY) totauxReady() else TripMeter.totals(p) },
            remise = { slot, p -> remiseDe(defId, slot.toString(), p) },
            couleursConso = palette,
        )
        return runCatching {
            ClusterBlocks.build(lieu, d, lecture, ClusterModuleSettings.distanceUnit(ctx), m, langue(ctx))
        }.getOrElse { e ->
            AppLogger.w(TAG, "cases d'information illisibles : ${e.message}")
            emptyList()
        }
    }

    /** Langue choisie dans l'application (comme la vue) : le nom du profil s'écrit en capitales dans celle-ci. */
    private fun langue(ctx: Context): java.util.Locale = java.util.Locale.forLanguageTag(LocaleHelper.getLanguage(ctx))

    /** Ce que montre la fiche de la pré-climatisation à cet instant (fil du lecteur). */
    private fun vuePreClim(e: PreClimate.Etat, maintenant: Long): ClusterGaugeView.PreClim {
        val step = e.step
        val decompte = e.phase == PreClimate.Phase.COUNTDOWN
        // « Maintenant » : la clim tourne dès le décompte, réglée au démarrage.
        val enMarche = (e.phase == PreClimate.Phase.ACTIVE && step is PreClimatePlan.Step.Running) ||
            (decompte && e.req.mode == PreClimateMode.NOW)
        val etape = when {
            decompte && e.waitReady -> ClusterGaugeView.Etape.AttenteReady
            decompte -> ClusterGaugeView.Etape.Decompte(((e.lockAtMs - maintenant).coerceAtLeast(0L) + 999).div(1000).toInt())
            step is PreClimatePlan.Step.Waiting -> ClusterGaugeView.Etape.Attente(e.wallTimes.getOrNull(step.index)?.first ?: 0)
            step is PreClimatePlan.Step.Running && e.req.mode == PreClimateMode.NOW &&
                PreClimatePlan.isUnlimited(e.cycles[step.index]) ->
                ClusterGaugeView.Etape.Illimite(((maintenant - step.fromMs) / 60_000L).toInt())
            step is PreClimatePlan.Step.Running && e.req.mode == PreClimateMode.AT_TIME ->
                ClusterGaugeView.Etape.Cycle(step.index + 1, e.cycles.size, e.wallTimes.getOrNull(step.index)?.second ?: 0)
            else -> ClusterGaugeView.Etape.Restant(
                minutes = if (step is PreClimatePlan.Step.Running) minutesRestantes(step.untilMs - maintenant) else e.req.maxMin,
                finMinute = (e.startWallMinute + e.req.maxMin).roundToInt())
        }
        // Comme l'écran central : le décompte se vide, le reste se remplit.
        val part = if (decompte) (e.lockAtMs - maintenant).coerceAtLeast(0L).toFloat() / (e.lockAtMs - e.startMs).coerceAtLeast(1L)
            else if (step is PreClimatePlan.Step.Running && PreClimatePlan.isUnlimited(e.cycles[step.index])) 1f
            else step?.let { PreClimatePlan.fraction(it, maintenant) } ?: 0f
        return ClusterGaugeView.PreClim(
            chien = e.req.dog,
            surveillance = e.req.surveillance,
            survClim = e.req.surveillance && !e.req.climateOff,
            camping = PreClimatePlan.camping(e.req),
            tendance = if (enMarche) PreClimatePlan.trend(e.req.tempC, e.outsideC) else PreClimateTrend.HOLDING,
            enMarche = enMarche,
            consigneC = e.req.tempC,
            dehorsC = e.outsideC,
            part = part,
            etape = etape,
            batterie = e.soc,
            verrou = if (decompte) null else e.lock,
            debutMinute = e.startWallMinute.toInt(),
        )
    }

    /** Minutes jusqu'à l'échéance, arrondies au-dessus : « 1 min » jusqu'à la dernière seconde. */
    private fun minutesRestantes(ms: Long): Int = ((ms.coerceAtLeast(0L) + 59_999L) / 60_000L).toInt()

    /** Ce que montre le module « charge » à cet instant (fil du lecteur). */
    private fun vueCharge(maintenant: Long): ClusterGaugeView.Charge {
        val brut = chargeBrute
        val restant = if (chargeFinie) null else brut?.let { ChargeDisplay.minutesRestantes(it.restant) }
        val horloge = System.currentTimeMillis()
        return ClusterGaugeView.Charge(
            type = brut?.let { ChargeDisplay.type(it.ac, it.dc) },
            kw = kwLisse?.let { -it },
            energieKwh = session.energieKwh,
            dureeMin = session.dureeMinutes(maintenant),
            restantMin = restant,
            ciblePct = brut?.let { ChargeDisplay.ciblePourcent(it.cible) },
            batterie = batterie,
            finie = chargeFinie,
            // L'heure de fin seulement sur une horloge fiable : au réveil, le boîtier peut se
            // croire en 2019.
            finVersMs = restant?.takeIf { StatsTracker.clockPlausible(horloge) }?.let { horloge + it * 60_000L },
        )
    }

    /** Fin de la session de charge (fil du lecteur) : un bilan au journal, et la jauge revient. */
    private fun finirCharge(maintenant: Long, raison: String) {
        AppLogger.i(TAG, "fin de charge ($raison) : +${"%.1f".format(java.util.Locale.US, session.energieKwh)} kWh en " +
            "${session.dureeMinutes(maintenant)} min, batterie ${batterieDebut?.let { "%.1f".format(java.util.Locale.US, it) } ?: "?"} → " +
            "${batterie?.let { "%.1f".format(java.util.Locale.US, it) } ?: "?"} % — la jauge revient")
        session.terminer()
        chargeBrute = null
        chargeFinie = false
        batterieDebut = null
    }
}
