package com.mg4.control.ui

import androidx.core.animation.doOnEnd
import androidx.core.graphics.ColorUtils
import android.graphics.Color
import android.graphics.Typeface
import android.app.AlertDialog
import android.widget.ProgressBar
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Bundle
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import com.mg4.control.R
import com.mg4.control.debug.AppLogger
import com.mg4.control.model.CampingScreen
import com.mg4.control.model.KeeperMode
import com.mg4.control.model.PreClimateEnd
import com.mg4.control.model.PreClimateMode
import com.mg4.control.model.PreClimatePlan
import com.mg4.control.model.PreClimateScreenMode
import com.mg4.control.model.PreClimateTrend
import com.mg4.control.service.DashcamRemote
import com.mg4.control.model.DashcamEventType
import com.mg4.control.model.DashcamEvents
import com.mg4.control.ui.widget.KeeperEventIconView
import com.mg4.control.service.OverlayKit
import com.mg4.control.service.PreClimate
import com.mg4.control.service.PreClimateScreen
import com.mg4.control.ui.widget.KeeperAirView
import com.mg4.control.ui.widget.KeeperNightView
import com.mg4.control.ui.widget.KeeperWatchView
import com.mg4.control.ui.widget.PreClimateRingView
import com.mg4.control.util.FullScreen
import com.mg4.control.util.KeeperImageStore
import com.mg4.control.util.PreClimateSettings
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Garde-voiture : l'écran pendant le programme, en plein écran et TOUJOURS sombre. Deux vues : le
 * décompte et la scène (une photo par mode, refonte du 2026-11-29). Il suit [PreClimate] et
 * n'agit que par lui ; [PreClimateScreen] l'ouvre et le ferme.
 *
 * Il s'atténue au bout de quelques secondes selon le réglage ; un toucher le rallume 10 s, et il ne
 * s'atténue pas tant qu'une de ses fenêtres est ouverte. « Masquer » ne coupe pas le programme.
 */
class PreClimateActivity : Activity() {

    private lateinit var v: Vues
    private var sommeilManuel = false
    private var dialogue: AlertDialog? = null
    /** Contexte des fenêtres : celui de l'activité (sans son jeton, Android refuse la fenêtre), au thème de l'écran. */
    private lateinit var contexteDialogue: Context
    /** Ce que montre la photo : une image importée ([KeeperImageStore.Image]) ou une ressource d'origine. */
    private var photoAffichee: Any? = null
    /** L'image importée affichée ; `null` : celle d'origine, avec ses animations. */
    private var imagePerso: KeeperImageStore.Image? = null
    private var persoIllisible: KeeperImageStore.Image? = null
    private var eveilJusqua = 0L
    /** Boutons affichés ou effacés, le fondu compris ; geste avalé, qui ne fait que les ramener. */
    private var boutonsMontres = true
    private var boutonsJusqua = 0L
    private var gesteAvale = false
    private var sceneAffichee = false
    /** Le cadre blanc de l'alerte dissuasive, qui pulse tant qu'elle est affichée. */
    private var pulsationAlerte: android.animation.ObjectAnimator? = null
    /** Le choc dont le cadre rouge a déjà clignoté : une fois par choc, pas à chaque relevé. */
    private var cadreClignote: String? = null
    /** Voile posé : (atténuer, mode) — repeint seulement quand l'un change. */
    private var attenue: Pair<Boolean, PreClimateScreenMode>? = null
    private val ecoute: (PreClimate.Etat) -> Unit = { e -> peindre(e) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val c = OverlayKit.contextes(this, LARGEUR_DP, HAUTEUR_DP, PART_LARGEUR, PART_HAUTEUR)
        // Toujours sombre : c'est l'écran qu'on voit à travers la vitre, voiture verrouillée.
        val nuit = Configuration(c.themed.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        }
        val sombre = ContextThemeWrapper(c.themed.createConfigurationContext(nuit), R.style.Theme_MG4Control)
        val racine = LayoutInflater.from(sombre).inflate(R.layout.activity_preclim, null)
        contexteDialogue = ContextThemeWrapper(this, R.style.Theme_MG4Control).apply {
            applyOverrideConfiguration(Configuration(sombre.resources.configuration))
        }
        v = Vues(racine, c.localized)
        brancher()
        setContentView(v.racine)
        OverlayKit.tenirDansLaFenetre(v.racine, (MARGE_DP * c.mesures.density).roundToInt(), "Pré-climatisation (suivi)",
            carte = v.racine.findViewById(R.id.preclim_frame))
        pleinEcran()
        journaliserFenetre(c)
        PreClimateScreen.attacher(this)
        eveilJusqua = SystemClock.elapsedRealtime() + EVEIL_MS
        AppLogger.i(TAG, "Écran de suivi affiché (plein écran)")
    }

    /** Raccourci pendant un programme alors que l'écran existe déjà : il revient devant, rallumé. */
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        eveiller()
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration?) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        AppLogger.w(TAG, "Écran de suivi : multi-fenêtre $isInMultiWindowMode")
    }

    /**
     * Diagnostic de l'affichage « format téléphone » vu parfois (2026-11-02) : la taille réelle de
     * la fenêtre à chaque changement, l'écran annoncé, l'échelle retenue et le mode multi-fenêtre.
     */
    private fun journaliserFenetre(c: OverlayKit.Contextes) {
        var derniere = ""
        v.racine.addOnLayoutChangeListener { _, gauche, haut, droite, bas, _, _, _, _ ->
            val taille = "${droite - gauche}×${bas - haut}"
            if (taille == derniere) return@addOnLayoutChangeListener
            derniere = taille
            val m = resources.displayMetrics
            AppLogger.i(TAG, "Écran de suivi : fenêtre $taille px (écran ${m.widthPixels}×${m.heightPixels}, " +
                "à la création ${c.mesures.widthPixels}×${c.mesures.heightPixels}, échelle " +
                "${String.format(Locale.US, "%.2f", c.echelle)}, multi-fenêtre $isInMultiWindowMode)")
        }
    }

    override fun onStart() {
        super.onStart()
        PreClimate.ecouteur = ecoute
        // État de l'appli caméra : la pastille « REC » suit sans attendre le relevé suivant.
        DashcamRemote.ecouteur = {
            val e = PreClimate.etat
            if (e != null && (e.req.surveillance || e.req.camping != null)) {
                peindreRec()
                peindreEvenement(e, SystemClock.elapsedRealtime())
                peindreAlerte(e, SystemClock.elapsedRealtime())
            }
        }
        val e = PreClimate.etat
        if (e == null) finish() else peindre(e)
    }

    override fun onStop() {
        if (PreClimate.ecouteur === ecoute) PreClimate.ecouteur = null
        DashcamRemote.ecouteur = null
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) pleinEcran()
    }

    override fun onDestroy() {
        dialogue?.dismiss()
        PreClimateScreen.detacher(this)
        super.onDestroy()
    }

    @Deprecated("Remplacé par OnBackPressedDispatcher dans AndroidX ; ici une activité simple.")
    override fun onBackPressed() {
        // Comme « Masquer » : le programme continue, le raccourci réaffiche l'écran.
        finish()
    }

    /** Toujours en plein écran, quel que soit le réglage de l'application. */
    private fun pleinEcran() = FullScreen.apply(window, true)

    // ── Vues ─────────────────────────────────────────────────────────────────

    private class Vues(val racine: View, val loc: Context) {
        val themed: Context = racine.context
        val locale: Locale = loc.resources.configuration.locales[0]
        val voile: View = racine.findViewById(R.id.preclim_dim)
        val decompte: View = racine.findViewById(R.id.preclim_cd)
        val cdAnneau: PreClimateRingView = racine.findViewById(R.id.preclim_cd_ring)
        val cdChiffre: TextView = racine.findViewById(R.id.preclim_cd_number)
        val cdClim: TextView = racine.findViewById(R.id.preclim_cd_clim)
        val cdAvertChien: TextView = racine.findViewById(R.id.preclim_cd_dog_warning)
        val cdUnite: TextView = racine.findViewById(R.id.preclim_cd_unit)
        val cdTitre: TextView = racine.findViewById(R.id.preclim_cd_title)
        val cdTexte: TextView = racine.findViewById(R.id.preclim_cd_text)
        val cdAnnuler: TextView = racine.findViewById(R.id.preclim_cd_cancel)
        val cycles: View = racine.findViewById(R.id.keeper_cycles)
        val scene: View = racine.findViewById(R.id.keeper_scene)
        val fondPhoto: View = racine.findViewById(R.id.keeper_backdrop)
        val cadreRouge: View = racine.findViewById(R.id.keeper_red_frame)
        val dehors: TextView = racine.findViewById(R.id.keeper_outside)
        val consigne: TextView = racine.findViewById(R.id.keeper_unlock)
        val veille: KeeperWatchView = racine.findViewById(R.id.keeper_watch_fx)
        val nuit: KeeperNightView = racine.findViewById(R.id.keeper_night)
        val air: KeeperAirView = racine.findViewById(R.id.keeper_air)
        val voilePhoto: View = racine.findViewById(R.id.keeper_shade)
        val photo: ImageView = racine.findViewById(R.id.keeper_photo)
        val mode: TextView = racine.findViewById(R.id.keeper_mode)
        val telemetry: TextView = racine.findViewById(R.id.keeper_telemetry)
        val title: TextView = racine.findViewById(R.id.keeper_title)
        val message: TextView = racine.findViewById(R.id.keeper_message)
        val thermostat: View = racine.findViewById(R.id.keeper_thermostat)
        val degrees: TextView = racine.findViewById(R.id.keeper_degrees)
        val setpoint: TextView = racine.findViewById(R.id.keeper_setpoint)
        val progress: ProgressBar = racine.findViewById(R.id.keeper_progress)
        val status: TextView = racine.findViewById(R.id.keeper_status)
        val lock: TextView = racine.findViewById(R.id.keeper_lock)
        val threshold: TextView = racine.findViewById(R.id.keeper_threshold)
        val action: TextView = racine.findViewById(R.id.keeper_action)
        val sleep: TextView = racine.findViewById(R.id.keeper_sleep)
        val boutons: View = racine.findViewById(R.id.keeper_buttons)
        val hide: TextView = racine.findViewById(R.id.keeper_hide)
        val stop: TextView = racine.findViewById(R.id.keeper_stop)
        val rec: TextView = racine.findViewById(R.id.keeper_rec)
        val evenement: View = racine.findViewById(R.id.keeper_event)
        val evenementIcone: KeeperEventIconView = racine.findViewById(R.id.keeper_event_icon)
        val evenementTexte: TextView = racine.findViewById(R.id.keeper_event_text)
        val evenementCompte: TextView = racine.findViewById(R.id.keeper_event_count)
        val ecranAlerte: View = racine.findViewById(R.id.keeper_alert)
        val ecranAlerteCadre: View = racine.findViewById(R.id.keeper_alert_frame)
        val alerteEvenement: TextView = racine.findViewById(R.id.keeper_alert_event)
        val alerteRetour: TextView = racine.findViewById(R.id.keeper_alert_back)
        val alerteRec: TextView = racine.findViewById(R.id.keeper_alert_rec)

        val alerte = themed.getColor(R.color.dash_warn)
        val alerteDoux = themed.getColor(R.color.dash_warn_dim)
        val danger = themed.getColor(R.color.dash_danger)
        val dangerDoux = themed.getColor(R.color.dash_danger_dim)
        val bouton = themed.getColor(R.color.dash_btn)
        val bordure = themed.getColor(R.color.dash_border)
        val texte = themed.getColor(R.color.text_primary)
        val texteBas = themed.getColor(R.color.dash_text_lo)
        val chaud = themed.getColor(R.color.keeper_heat)
        val froid = themed.getColor(R.color.keeper_cool)
        val encre = themed.getColor(R.color.keeper_ink)
        fun dp(x: Float) = OverlayKit.dp(themed, x)
        val camera = KeeperScene.pictogramme(themed, R.drawable.ic_preclim_cctv, danger, KeeperScene.CAMERA_DP)
        val attention = KeeperScene.pictogramme(themed, R.drawable.ic_dialog_warning, alerte, 22f)

        fun s(id: Int, vararg args: Any): String = if (args.isEmpty()) loc.getString(id) else loc.getString(id, *args)
    }

    private fun brancher() {
        v.racine.setOnClickListener { eveiller() }
        v.voile.setOnClickListener { eveiller() }
        v.cdAnnuler.setOnClickListener { PreClimate.annuler() }
        v.photo.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> cadrerPhoto() }
        v.cycles.setOnClickListener { PreClimate.etat?.let { montrerCycles(it) } }
        v.hide.setOnClickListener { PreClimateScreen.fermer("Masquer") }
        v.stop.setOnClickListener {
            val session = PreClimate.etat?.startMs ?: return@setOnClickListener
            montrer { AppDialog.confirmer(contexteDialogue, v.s(R.string.preclim_scene_exit), ton = AppDialog.Ton.DANGER,
                oui = v.s(R.string.preclim_stop), non = v.s(R.string.preclim_cancel),
                onOui = { if (PreClimate.etat?.startMs == session) PreClimate.arreter() }) }
        }
        v.action.setOnClickListener { PreClimate.etat?.let { choisirConsigne(it) } }
        v.sleep.setOnClickListener {
            sommeilManuel = true
            attenuer(true, PreClimateScreenMode.OFF)
        }
        // Surveillance (issue #180) : cadre rouge FIXE sur tout l'écran.
        OverlayKit.fond(v.cadreRouge, Color.TRANSPARENT, v.danger, v.dp(8f))
        OverlayKit.fond(v.cdAvertChien, v.alerteDoux, v.alerte, v.dp(1f), v.dp(12f).toFloat())
        v.cdAvertChien.compoundDrawableTintList = ColorStateList.valueOf(v.alerte)
    }

    /** Une fenêtre à la fois ; tant qu'elle est ouverte l'écran reste éclairé, puis encore [EVEIL_MS]. */
    private fun montrer(ouvrir: () -> AlertDialog) {
        dialogue?.dismiss()
        dialogue = ouvrir().apply {
            window?.let { FullScreen.apply(it, true) }
            setOnDismissListener {
                eveilJusqua = SystemClock.elapsedRealtime() + EVEIL_MS
                boutonsJusqua = eveilJusqua
            }
        }
    }

    /** Les cycles et leur état : terminé, en cours ou à venir. */
    private fun montrerCycles(e: PreClimate.Etat) {
        val (courant, enMarche) = when (val step = e.step) {
            is PreClimatePlan.Step.Waiting -> step.index to false
            is PreClimatePlan.Step.Running -> step.index to true
            else -> 0 to false
        }
        val lignes = e.wallTimes.mapIndexed { i, (debut, fin) ->
            val (puce, etat) = when {
                i < courant -> "✓" to R.string.preclim_scene_run_done
                i == courant && enMarche -> "●" to R.string.preclim_scene_run_now
                else -> "○" to R.string.preclim_scene_run_next
            }
            "$puce  " + v.s(R.string.preclim_run_line, i + 1, heure(debut), heure(fin)) + " · " + v.s(etat)
        }
        montrer { AppDialog.confirmer(contexteDialogue, v.s(R.string.preclim_runs), lignes.joinToString("\n\n"),
            icone = R.drawable.ic_dialog_list, oui = v.s(R.string.preclim_unlock_ok)) }
    }

    private fun choisirConsigne(e: PreClimate.Etat) {
        val vue = LayoutInflater.from(contexteDialogue).inflate(R.layout.dialog_keeper_temp, null)
        val valeur = vue.findViewById<TextView>(R.id.keeper_temp_value)
        var temp = e.req.tempC
        fun regler(t: Int) {
            temp = t.coerceIn(e.temperatureRange)
            valeur.text = celsius(temp, e.temperatureRange)
        }
        regler(temp)
        AppDialog.repeter(vue.findViewById(R.id.keeper_temp_minus)) { regler(temp - 1) }
        AppDialog.repeter(vue.findViewById(R.id.keeper_temp_plus)) { regler(temp + 1) }
        vue.findViewById<View>(R.id.keeper_temp_cancel).setOnClickListener { dialogue?.dismiss() }
        vue.findViewById<View>(R.id.keeper_temp_ok).setOnClickListener {
            dialogue?.dismiss()
            PreClimate.changerConsigne(e.startMs, temp) {
                if (!isFinishing && !isDestroyed)
                    Toast.makeText(this, v.s(R.string.preclim_clim_unreachable), Toast.LENGTH_SHORT).show()
            }
        }
        montrer { AppDialog.afficher(contexteDialogue, vue, LARGEUR_CONSIGNE_DP) }
    }

    /** Un toucher : l'écran se rallume pour [EVEIL_MS]. */
    fun eveiller() {
        sommeilManuel = false
        eveilJusqua = SystemClock.elapsedRealtime() + EVEIL_MS
        boutonsJusqua = eveilJusqua
        montrerBoutons(true)
        attenuer(false, attenue?.second ?: PreClimateScreenMode.NORMAL)
    }

    /**
     * Chaque toucher relance les 10 s. Boutons effacés, en train de l'être, ou sous l'écran atténué ou
     * noir, il ne fait QUE les ramener : rien ne doit partir d'un bouton qu'on ne voit pas.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // Alerte dissuasive : un toucher la ferme, et ne fait rien d'autre.
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && v.ecranAlerte.visibility == View.VISIBLE) {
            DashcamRemote.evenements()?.dismissAlert()
            AppLogger.i(DashcamRemote.TAG, "alerte dissuasive fermée d'un toucher")
            gesteAvale = true
            finirAlerte()
            eveiller()
            return true
        }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && sceneAffichee) {
            gesteAvale = !boutonsMontres || v.voile.visibility == View.VISIBLE
            eveiller()
        }
        if (!gesteAvale) return super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) gesteAvale = false
        return true
    }

    /** En fondu, jamais d'un coup ; effacés, ils gardent leur place. */
    private fun montrerBoutons(oui: Boolean) {
        if (boutonsMontres == oui) return
        boutonsMontres = oui
        val fondu = v.boutons.animate()
        fondu.cancel()
        if (oui) {
            v.boutons.visibility = View.VISIBLE
            fondu.alpha(1f).setDuration(FONDU_RETOUR_MS).withEndAction(null).start()
        } else fondu.alpha(0f).setDuration(FONDU_DEPART_MS).withEndAction { v.boutons.visibility = View.INVISIBLE }.start()
    }

    /**
     * Mode camping (2026-11-24) : le voile suit son propre choix — Atténué et Éteint comme ceux de la
     * page, Plein jamais atténué.
     */
    private fun modeEcran(e: PreClimate.Etat): PreClimateScreenMode = when (e.req.camping?.screen) {
        CampingScreen.DIM -> PreClimateScreenMode.DIM
        CampingScreen.OFF -> PreClimateScreenMode.OFF
        CampingScreen.FULL -> PreClimateScreenMode.NORMAL
        // Les autres modes : leur propre réglage, choisi dans la fenêtre de lancement (2026-12-09) ; chien toujours allumé.
        null -> com.mg4.control.model.KeeperMode.of(e.req).let { m ->
            (e.cfg ?: PreClimateSettings.keeper(v.loc, m)).screenFor(m)
        }
    }

    /**
     * Voile et luminosité de la fenêtre : selon le réglage, pendant l'attente ; rendus au toucher.
     * [mode] : celui de la page Garde-voiture, ou celui choisi pour le camping ([modeEcran]).
     */
    private fun attenuer(oui: Boolean, mode: PreClimateScreenMode) {
        if (attenue == (oui to mode)) return
        attenue = oui to mode
        val voile = when {
            !oui || mode == PreClimateScreenMode.NORMAL -> 0f
            mode == PreClimateScreenMode.OFF -> VOILE_ETEINT
            else -> VOILE_ATTENUE
        }
        v.voile.visibility = if (voile > 0f) View.VISIBLE else View.GONE
        v.voile.alpha = voile
        if (voile > 0f) {
            v.air.actif = false
            v.nuit.actif = false
            v.veille.actif = false
        }
        window.attributes = window.attributes.apply {
            screenBrightness = if (voile > 0f) LUMINOSITE_MIN else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }

    // ── Peinture ─────────────────────────────────────────────────────────────

    private fun peindre(e: PreClimate.Etat) {
        if (e.phase == PreClimate.Phase.ENDED) { quitter(e); return }
        val maintenant = SystemClock.elapsedRealtime()
        val actif = e.phase == PreClimate.Phase.ACTIVE
        val camp = e.req.camping != null
        v.decompte.visibility = if (e.phase == PreClimate.Phase.COUNTDOWN) View.VISIBLE else View.GONE
        v.scene.visibility = if (actif) View.VISIBLE else View.GONE
        v.fondPhoto.visibility = v.scene.visibility
        if (!actif) v.cadreRouge.visibility = View.GONE
        if (actif) peindreScene(e, maintenant) else peindreDecompte(e, maintenant)
        // Les 10 s des boutons partent de l'écran, pas du décompte qui le précède.
        if (actif && !sceneAffichee) boutonsJusqua = maintenant + EVEIL_MS
        sceneAffichee = actif
        montrerBoutons(!actif || PreClimatePlan.showsButtons(maintenant, boutonsJusqua, dialogue?.isShowing == true))
        if (peindreAlerte(e, maintenant)) Unit
        else if (sommeilManuel && actif && camp) attenuer(true, PreClimateScreenMode.OFF)
        else attenuer(actif && maintenant > eveilJusqua && dialogue?.isShowing != true && modeEcran(e) != PreClimateScreenMode.NORMAL,
            modeEcran(e))
        peindreAir(e)
    }

    /**
     * L'air de la clim : particules orange qui montent si elle chauffe, bleues qui descendent si elle
     * refroidit, d'après la consigne et l'extérieur (l'habitacle n'est pas lisible). La consigne prend
     * leur couleur. Rien sous le voile, où on ne les verrait pas.
     */
    private fun peindreAir(e: PreClimate.Etat) {
        val air = e.phase == PreClimate.Phase.ACTIVE && PreClimatePlan.showsAir(e.req, e.step, imagePerso != null)
        val tendance = PreClimatePlan.trend(e.req.tempC, e.outsideC)
        v.air.tendance = tendance
        v.air.intensite = PreClimatePlan.intensity(e.req.tempC, e.outsideC)
        v.air.actif = air && v.voile.visibility != View.VISIBLE
        v.veille.actif = e.phase == PreClimate.Phase.ACTIVE && e.req.surveillance && imagePerso == null &&
            v.voile.visibility != View.VISIBLE
        v.nuit.actif = e.phase == PreClimate.Phase.ACTIVE && e.req.camping != null && imagePerso == null &&
            v.voile.visibility != View.VISIBLE
        v.degrees.setTextColor(when {
            !air -> v.encre
            tendance == PreClimateTrend.HEATING -> v.chaud
            else -> v.froid
        })
    }

    private fun peindreDecompte(e: PreClimate.Etat, maintenant: Long) {
        if (e.waitReady) { peindreAttenteReady(e); return }
        val reste = (e.lockAtMs - maintenant).coerceAtLeast(0L)
        val secondes = ((reste + 999) / 1000).toInt()
        val camp = e.req.camping != null
        // Camping : jusqu'à 10 min, en « m:ss » au-delà d'une minute (2026-11-24).
        v.cdChiffre.text = if (secondes >= 60) "${secondes / 60}:${"%02d".format(Locale.US, secondes % 60)}" else secondes.toString()
        v.cdChiffre.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (secondes >= 60) 64f else 96f)
        v.cdUnite.text = v.s(if (camp) R.string.preclim_cd_unit_camp else R.string.preclim_cd_unit)
        v.cdTitre.text = v.s(if (camp) R.string.preclim_cd_camp_title else R.string.preclim_cd_title)
        v.cdTexte.text = v.s(if (camp) R.string.preclim_cd_camp_text else R.string.preclim_cd_text)
        v.cdAnneau.fraction = reste.toFloat() / (e.lockAtMs - e.startMs).coerceAtLeast(1L)
        val clim = resumeDemande(e)
        v.cdClim.text = when {
            camp -> v.s(R.string.preclim_cd_camp, clim)
            e.req.climateOff -> v.s(R.string.preclim_cd_surv)
            e.req.surveillance -> climSurveillance(e)
            e.req.mode == PreClimateMode.NOW -> v.s(R.string.preclim_cd_now, clim)
            else -> v.s(R.string.preclim_cd_at, heure(e.wallTimes.firstOrNull()?.first ?: 0), clim)
        }
        // Le même encadré, avec le texte du mode choisi.
        v.cdAvertChien.visibility = if (e.req.dog || e.req.surveillance) View.VISIBLE else View.GONE
        v.cdAvertChien.text = v.s(if (e.req.surveillance) R.string.preclim_surv_warning else R.string.preclim_dog_warning)
    }

    /**
     * Camping (issue #194, 2026-11-26) : avant le décompte, la voiture doit passer une fois en READY.
     * Pas de limite d'attente : « Annuler » seulement.
     */
    private fun peindreAttenteReady(e: PreClimate.Etat) {
        v.cdChiffre.text = "READY"
        v.cdChiffre.setTextSize(TypedValue.COMPLEX_UNIT_SP, 64f)
        v.cdUnite.text = v.s(R.string.preclim_cd_camp_ready_unit)
        v.cdTitre.text = v.s(R.string.preclim_cd_camp_ready_title)
        v.cdTexte.text = v.s(R.string.preclim_cd_camp_ready_text)
        v.cdAnneau.fraction = 1f
        v.cdClim.text = v.s(R.string.preclim_cd_camp, resumeDemande(e))
        v.cdAvertChien.visibility = View.GONE
    }

    private fun peindreScene(e: PreClimate.Etat, maintenant: Long) {
        val camp = e.req.camping
        val surveillance = e.req.surveillance
        val camera = surveillance || camp?.msgCamera == true
        val ecall = camp?.msgEcall == true
        val (image, mode) = when {
            camp != null -> R.drawable.keeper_camp to R.string.preclim_camp
            surveillance -> R.drawable.keeper_watch to R.string.preclim_surv
            e.req.dog -> R.drawable.keeper_dog to R.string.preclim_dog
            else -> R.drawable.keeper_warm to R.string.preclim_title
        }
        val perso = KeeperImageStore.image(this, KeeperMode.of(e.req))
        // Une image importée illisible n'est pas retentée chaque seconde : [persoIllisible].
        val cle: Any = perso?.takeIf { it != persoIllisible } ?: image
        if (photoAffichee != cle) {
            val bitmap = (cle as? KeeperImageStore.Image)?.let { KeeperImageStore.charger(it) }
            if (cle is KeeperImageStore.Image && bitmap == null) persoIllisible = cle
            imagePerso = if (bitmap != null) perso else null
            if (bitmap != null) v.photo.setImageDrawable(KeeperScene.drawable(this, bitmap)) else v.photo.setImageResource(image)
            photoAffichee = if (bitmap != null) perso else image
            // Surveillance : photo vers la droite, pour dégager le grand titre ; camping : la tente. Le voile suit
            // et cache le bord.
            val decalage = v.dp(when { imagePerso != null -> 0f; surveillance -> DECALAGE_SURV_DP; camp != null -> DECALAGE_CAMP_DP; else -> 0f }).toFloat()
            for (vue in listOf(v.photo, v.voilePhoto, v.nuit, v.veille)) vue.translationX = decalage
            cadrerPhoto()
        }
        v.mode.text = v.s(mode)
        // Consommation (issue #210) : absente tant que la mesure est illisible. Variante A (2026-12-03) : une fois
        // une minute mesurée, la moyenne et le total du programme suivent la puissance, qui perd son libellé.
        val energie = e.energy
        v.telemetry.text = listOfNotNull(v.s(R.string.preclim_battery, batterie(e)),
            e.powerW?.let { if (energie != null) watts(it) else v.s(R.string.preclim_power, watts(it)) },
            energie?.let { v.s(R.string.preclim_power_avg, watts(it.avgW)) },
            energie?.let { com.mg4.control.model.KeeperEnergy.kwhText(it.kwh, v.locale) },
            heure(PreClimate.minuteDuJour().toInt())).joinToString("  ·  ")
        // Surveillance et avertissement du camping : titre rouge. Le cadre, en surveillance seulement (sa demande, 2026-11-29).
        v.cadreRouge.visibility = if (surveillance) View.VISIBLE else View.GONE
        peindreTitre(v.s(when {
            surveillance -> R.string.preclim_surv_screen_title
            camera -> R.string.preclim_camp_msg_cam
            ecall -> R.string.preclim_camp_msg_ecall
            camp != null -> R.string.preclim_scene_night
            e.req.dog -> R.string.preclim_scene_dog
            else -> R.string.preclim_scene_warm
        }), rouge = camera || ecall, icone = camera, taille = if (surveillance) 44f else if (ecall && !camera) 58f else 40f)
        val step = e.step
        v.message.text = when {
            surveillance -> grand(v.s(R.string.preclim_surv_screen_text)).append("\n" +
                if (e.req.climateOff) v.s(R.string.preclim_surv_off_title) else climSurveillance(e))
            camera -> grand(v.s(R.string.preclim_surv_screen_text)).apply {
                if (ecall) append("\n").append(v.s(R.string.preclim_camp_msg_ecall), StyleSpan(Typeface.BOLD), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            e.req.dog -> grand(v.s(R.string.preclim_dog_title)).append("\n" + v.s(R.string.preclim_scene_dog_text))
            step is PreClimatePlan.Step.Waiting -> v.s(R.string.preclim_state_wait)
            else -> v.s(R.string.preclim_state_run) + " · " + resumeVentilation(e)
        }
        v.thermostat.visibility = if (surveillance) View.GONE else View.VISIBLE
        v.degrees.text = celsius(e.req.tempC, e.temperatureRange)
        v.degrees.setTextSize(TypedValue.COMPLEX_UNIT_SP, when { e.req.dog -> 88f; camera && ecall -> 52f; else -> 64f })
        // Mode chien (2026-11-29, sa demande) : seule la consigne est près du grand chiffre. L'extérieur, en
        // petit sur la ligne du bas, ne doit pas pouvoir être pris pour la température de l'habitacle.
        v.setpoint.text = v.s(R.string.preclim_scene_setpoint)
        v.setpoint.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (e.req.dog) 22f else 18f)
        v.setpoint.setTypeface(null, if (e.req.dog) Typeface.BOLD else Typeface.NORMAL)
        v.dehors.visibility = if (e.req.dog) View.GONE else View.VISIBLE
        v.dehors.text = v.s(R.string.preclim_outside, temperatureDehors(e))
        v.cycles.visibility = if (e.req.mode == PreClimateMode.AT_TIME) View.VISIBLE else View.GONE
        v.action.visibility = if (e.req.climateOff) View.GONE else View.VISIBLE
        v.sleep.visibility = if (camp != null) View.VISIBLE else View.GONE
        KeeperScene.serrer(listOf(v.action, v.sleep, v.hide, v.stop), camping = camp != null)
        v.threshold.text = v.s(R.string.preclim_scene_threshold, e.minSoc)
        peindreVerrou(e)
        val chronometre = camp == null && !surveillance && !e.req.dog && step != null
        v.progress.visibility = if (chronometre) View.VISIBLE else View.GONE
        if (chronometre && step != null) v.progress.progress = (1000 * PreClimatePlan.fraction(step, maintenant)).roundToInt()
        v.status.text = SpannableStringBuilder(etatDuProgramme(e, maintenant)).apply {
            if (e.req.dog && e.outsideC != null) append("\n" + v.s(R.string.preclim_dog_outside, temperatureDehors(e)),
                RelativeSizeSpan(0.8f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (surveillance || camp != null) peindreRec() else v.rec.visibility = View.GONE
        peindreEvenement(e, maintenant)
    }

    /**
     * Événement de l'application caméra (2026-12-03, variante B) : pastille sous le message — mini voiture
     * dont le côté s'allume, puis « Personne · côté gauche · ~2 m · 22:14 » — et compteur sous l'état.
     * Seulement pendant une surveillance ou un camping qu'elle filme pour nous. Un choc fait clignoter le
     * cadre rouge de la surveillance 3 s.
     */
    private fun peindreEvenement(e: PreClimate.Etat, maintenant: Long) {
        val tableau = if (e.phase == PreClimate.Phase.ACTIVE && (e.req.surveillance || e.req.camping != null))
            DashcamRemote.evenements() else null
        val dernier = tableau?.last
        if (tableau == null || dernier == null) {
            v.evenement.visibility = View.GONE
            v.evenementCompte.visibility = View.GONE
            v.evenementIcone.pulse = false
            return
        }
        val ev = dernier.event
        val couleur = when (DashcamEvents.colorKey(ev.type)) {
            "person" -> v.themed.getColor(R.color.keeper_event_person)
            "motion" -> v.themed.getColor(R.color.keeper_event_motion)
            else -> v.danger
        }
        v.evenementIcone.couleur = couleur
        v.evenementIcone.cote = ev.side
        v.evenementIcone.pulse = tableau.highlighted(maintenant) && v.voile.visibility != View.VISIBLE
        v.evenementTexte.text = DashcamEvents.label(ev, ::motEvenement, { v.s(R.string.keeper_event_distance, it) },
            heure(dernier.minuteOfDay))
        OverlayKit.fond(v.evenement, ColorUtils.setAlphaComponent(couleur, 0x40), couleur, v.dp(2f), v.dp(40f).toFloat())
        v.evenement.visibility = View.VISIBLE
        v.evenementCompte.text = v.loc.resources.getQuantityString(R.plurals.keeper_event_count, tableau.count, tableau.count)
        v.evenementCompte.visibility = View.VISIBLE
        if (e.req.surveillance && ev.type == DashcamEventType.IMPACT && tableau.flashing(maintenant) && cadreClignote != ev.id) {
            cadreClignote = ev.id
            v.cadreRouge.animate().cancel()
            android.animation.ObjectAnimator.ofFloat(v.cadreRouge, View.ALPHA, 1f, 0.15f).apply {
                duration = 250
                repeatCount = 11
                repeatMode = android.animation.ValueAnimator.REVERSE
                doOnEnd { v.cadreRouge.alpha = 1f }
                start()
            }
        }
    }

    /**
     * Alerte dissuasive (2026-12-03, variante B) : sur un choc ou une personne tout près, en surveillance et
     * si le réglage est actif, l'écran passe en rouge avec « ENREGISTREMENT VIDÉO EN COURS » en très grand,
     * voile levé et luminosité au maximum, jusqu'à la fin de la vidéo pleine cadence (30 s au plus). Vrai
     * tant qu'elle est affichée : l'atténuation attend.
     */
    private fun peindreAlerte(e: PreClimate.Etat, maintenant: Long): Boolean {
        val tableau = if (e.phase == PreClimate.Phase.ACTIVE && e.req.surveillance &&
            (e.cfg ?: PreClimateSettings.keeper(v.loc, com.mg4.control.model.KeeperMode.WATCH)).deterrent)
            DashcamRemote.evenements() else null
        val d = tableau?.alert(maintenant)
        if (d == null) {
            if (v.ecranAlerte.visibility == View.VISIBLE) finirAlerte()
            return false
        }
        val ev = d.event
        v.alerteEvenement.text = DashcamEvents.label(ev, ::motEvenement, { v.s(R.string.keeper_event_distance, it) }, heure(d.minuteOfDay))
        OverlayKit.fond(v.alerteEvenement, 0x40000000, android.graphics.Color.WHITE, v.dp(2f), v.dp(40f).toFloat())
        v.alerteRetour.text = v.s(R.string.keeper_alert_back, tableau.alertSecondsLeft(maintenant))
        val rec = DashcamRemote.rec()
        v.alerteRec.visibility = if (rec != null && !rec.enPause) View.VISIBLE else View.GONE
        if (rec != null) {
            v.alerteRec.text = "●   " + v.s(R.string.preclim_surv_rec, rec.duree)
            OverlayKit.fond(v.alerteRec, 0x59000000, android.graphics.Color.WHITE, v.dp(1f), v.dp(22f).toFloat())
        }
        if (v.ecranAlerte.visibility != View.VISIBLE) {
            AppLogger.i(DashcamRemote.TAG, "alerte dissuasive : ${ev.type.name.lowercase()}, ${tableau.alertSecondsLeft(maintenant)} s")
            v.ecranAlerte.visibility = View.VISIBLE
            OverlayKit.fond(v.ecranAlerteCadre, android.graphics.Color.TRANSPARENT, android.graphics.Color.WHITE, v.dp(10f))
            pulsationAlerte = android.animation.ObjectAnimator.ofFloat(v.ecranAlerteCadre, View.ALPHA, 1f, 0.3f).apply {
                duration = 500
                repeatCount = android.animation.ValueAnimator.INFINITE
                repeatMode = android.animation.ValueAnimator.REVERSE
                start()
            }
        }
        // Voile levé et pleine luminosité, le temps de l'alerte.
        v.voile.visibility = View.GONE
        attenue = null
        window.attributes = window.attributes.apply { screenBrightness = 1f }
        return true
    }

    /** Fin de l'alerte : l'écran normal reprend, l'atténuation et la luminosité aussi au relevé suivant. */
    private fun finirAlerte() {
        pulsationAlerte?.cancel()
        pulsationAlerte = null
        v.ecranAlerteCadre.alpha = 1f
        v.ecranAlerte.visibility = View.GONE
        attenue = null
        window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
    }

    private fun motEvenement(cle: String): String = v.s(when (cle) {
        "person" -> R.string.keeper_event_person
        "vehicle" -> R.string.keeper_event_vehicle
        "movement" -> R.string.keeper_event_movement
        "impact" -> R.string.keeper_event_impact
        "side_front" -> R.string.keeper_event_side_front
        "side_rear" -> R.string.keeper_event_side_rear
        "side_left" -> R.string.keeper_event_side_left
        "side_right" -> R.string.keeper_event_side_right
        "level_low" -> R.string.keeper_event_level_low
        "level_high" -> R.string.keeper_event_level_high
        else -> R.string.keeper_event_level_medium
    })

    /** La phrase destinée aux passants : plus grande que le reste du texte. */
    private fun grand(texte: String) = SpannableStringBuilder().append(texte, RelativeSizeSpan(1.25f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

    /** Image importée : son cadrage. Camping : la photo garde la lune et le ciel ; les autres sont centrées. */
    private fun cadrerPhoto() {
        val photo = v.photo
        imagePerso?.let { KeeperScene.placer(photo, it.cadrage); return }
        photo.clearColorFilter()
        if (photoAffichee != R.drawable.keeper_camp) { photo.scaleType = ImageView.ScaleType.CENTER_CROP; return }
        val largeur = photo.drawable?.intrinsicWidth ?: return
        if (photo.width == 0 || photo.height == 0 || largeur <= 0) return
        photo.scaleType = ImageView.ScaleType.MATRIX
        photo.imageMatrix = KeeperNightView.cadrage(photo.width, photo.height).matrice(largeur)
    }

    private fun peindreTitre(texte: String, rouge: Boolean, icone: Boolean, taille: Float) =
        KeeperScene.titre(v.title, texte, rouge, if (icone) v.camera else null, taille)

    /** La ligne sous la température : où en est le programme, et quand il finit. */
    private fun etatDuProgramme(e: PreClimate.Etat, maintenant: Long): String {
        val depart = heure(e.startWallMinute.toInt())
        val step = e.step
        val aUneHeure = e.req.mode == PreClimateMode.AT_TIME
        return when (step) {
            is PreClimatePlan.Step.Waiting -> listOf(v.s(R.string.preclim_cycle, step.index + 1, e.cycles.size),
                v.s(R.string.preclim_wait_label) + " " + duree(minutesRestantes(step.untilMs, maintenant)),
                v.s(R.string.preclim_at_time, heure(e.wallTimes.getOrNull(step.index)?.first ?: 0)))
            is PreClimatePlan.Step.Running -> {
                val reste = v.s(R.string.preclim_remaining) + " " + duree(minutesRestantes(step.untilMs, maintenant))
                val arret = v.s(R.string.preclim_stop_at, heure((e.startWallMinute + e.req.maxMin).roundToInt()))
                when {
                    e.req.camping != null -> listOf(
                        v.s(R.string.preclim_unlimited_label) + " " + duree(((maintenant - step.fromMs) / 60_000L).toInt()),
                        v.s(R.string.preclim_unlimited_line))
                    aUneHeure -> listOf(v.s(R.string.preclim_cycle, step.index + 1, e.cycles.size), reste,
                        v.s(R.string.preclim_until, heure(e.wallTimes.getOrNull(step.index)?.second ?: 0)))
                    e.req.dog -> listOf(v.s(R.string.preclim_scene_dog_since, depart), reste)
                    else -> listOf(v.s(R.string.preclim_started_at, depart), reste, arret)
                }
            }
            else -> listOf(v.s(R.string.preclim_started_at, depart))
        }.joinToString(" · ")
    }

    private fun peindreVerrou(e: PreClimate.Etat) {
        val echec = e.lock == PreClimate.LockState.FAILED
        v.lock.text = when (e.lock) {
            PreClimate.LockState.NONE -> ""
            PreClimate.LockState.PENDING -> v.s(R.string.preclim_lock_pending)
            PreClimate.LockState.LOCKED -> v.s(R.string.preclim_lock_ok)
            PreClimate.LockState.FAILED -> v.s(R.string.preclim_lock_failed)
        }
        v.lock.visibility = if (e.lock == PreClimate.LockState.NONE) View.GONE else View.VISIBLE
        v.lock.setTextColor(if (echec) v.alerte else v.encre)
        v.lock.setCompoundDrawablesRelative(if (echec) v.attention else null, null, null, null)
        if (echec) {
            OverlayKit.fond(v.lock, v.alerteDoux, v.alerte, v.dp(1f), v.dp(22f).toFloat())
            v.lock.setPadding(v.dp(12f), v.dp(6f), v.dp(14f), v.dp(6f))
        } else {
            v.lock.background = null
            v.lock.setPadding(0, 0, 0, 0)
        }
        // Portes non verrouillées : le retour n'est pas guetté, déverrouiller n'arrêterait rien.
        v.consigne.visibility = if (echec || e.lock == PreClimate.LockState.NONE) View.GONE else View.VISIBLE
        v.consigne.text = v.s(if (e.req.surveillance || e.req.camping != null) R.string.preclim_scene_unlock else R.string.preclim_hint)
    }

    /** « Ventilation 4 · A/C », ou « Ventilation AUTO » en camping. */
    private fun resumeVentilation(e: PreClimate.Etat): String {
        val camp = e.req.camping
        val niveau = if (camp?.auto == true) v.s(R.string.clim_auto).uppercase(v.locale) else e.req.fan.toString()
        return v.s(R.string.preclim_fan) + " " + niveau + if (camp?.ac == false) "" else " · A/C"
    }

    /**
     * Pastille « REC » (2026-11-08, variante A) : point rouge fixe et durée filmée, d'après l'état
     * annoncé par l'appli caméra ([DashcamRemote]) ; grise en pause, absente si rien ne filme.
     */
    private fun peindreRec() {
        val rec = DashcamRemote.rec()
        if (rec == null) { v.rec.visibility = View.GONE; return }
        val couleur = if (rec.enPause) v.texteBas else v.danger
        val texte = v.s(if (rec.enPause) R.string.preclim_surv_rec_paused else R.string.preclim_surv_rec, rec.duree)
        v.rec.text = SpannableStringBuilder("●   $texte").apply {
            setSpan(ForegroundColorSpan(couleur), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        v.rec.setTextColor(if (rec.enPause) v.texteBas else v.texte)
        OverlayKit.fond(v.rec, if (rec.enPause) v.bouton else v.dangerDoux, if (rec.enPause) v.bordure else v.danger,
            v.dp(1f), v.dp(22f).toFloat())
        v.rec.visibility = View.VISIBLE
    }

    /**
     * Fin du programme : pas d'écran de fin (2026-11-29, sa demande). Écran vidé, puis fermé ; un simple
     * toast si le programme est annulé pendant le décompte.
     */
    private fun quitter(e: PreClimate.Etat) {
        if (isFinishing) return
        v.racine.visibility = View.INVISIBLE
        if (e.end == PreClimateEnd.CANCELLED) Toast.makeText(v.loc, v.s(when {
            e.req.camping != null -> R.string.preclim_camp_cancelled
            e.req.surveillance -> R.string.preclim_surv_cancelled
            else -> R.string.preclim_cancelled
        }), Toast.LENGTH_SHORT).show()
        PreClimate.oublierFin()
        finish()
    }

    // ── Mise en forme ────────────────────────────────────────────────────────

    /** « 78,4 % » : une décimale (2026-12-09, sa demande), arrondie et non tronquée. */
    private fun batterie(e: PreClimate.Etat): String =
        e.soc?.let { v.s(R.string.preclim_value_percent_one, com.mg4.control.model.KeeperEnergy.socText(it, v.locale)) } ?: "–"

    private fun temperatureDehors(e: PreClimate.Etat): String =
        e.outsideC?.let { v.s(R.string.preclim_value_celsius, it.roundToInt()) } ?: "–"

    /** « 1 850 W », séparateur de milliers de la langue. */
    private fun watts(w: Int): String =
        java.text.NumberFormat.getIntegerInstance(v.locale).format(w) + " W"

    /** « 25 °C · ventilation 8 · A/C » : ce que la pré-climatisation règle (compresseur toujours en marche, sauf camping sans A/C). */
    /** Surveillance clim allumée : « Clim en marche : 21 °C », la ventilation pouvant être en AUTO. */
    private fun climSurveillance(e: PreClimate.Etat): String =
        v.s(R.string.preclim_cd_now, celsius(e.req.tempC, e.temperatureRange))

    private fun resumeDemande(e: PreClimate.Etat): String = v.s(
        if (e.req.camping?.ac == false) R.string.preclim_summary else R.string.preclim_summary_ac,
        celsius(e.req.tempC, e.temperatureRange), e.req.fan.toString())

    /** Consigne en « 21 °C », ou LO / HI aux bornes de la clim (issue #325). */
    private fun celsius(t: Int, bornes: IntRange): String =
        com.mg4.control.model.ClimateTemp.texte(t, bornes) { v.s(R.string.preclim_value_celsius, it) }

    /** Minutes restantes jusqu'à [jusqua], arrondies au-dessus : « 1 min » jusqu'à la dernière seconde. */
    private fun minutesRestantes(jusqua: Long, maintenant: Long): Int =
        (((jusqua - maintenant).coerceAtLeast(0L) + 59_999L) / 60_000L).toInt()

    private fun heure(minuteDuJour: Int): String {
        val m = Math.floorMod(minuteDuJour, 1440)
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, m / 60)
            set(Calendar.MINUTE, m % 60)
        }
        return DateFormat.getTimeFormat(v.loc).format(c.time)
    }

    private fun duree(minutes: Int): String =
        if (minutes >= 60) v.s(R.string.cluster_duration_hm, minutes / 60, minutes % 60)
        else v.s(R.string.cluster_duration_min, minutes)

    private companion object {
        const val TAG = PreClimate.TAG
        /** Contenu de base, agrandi pour remplir l'écran — presque tout, barres masquées. */
        const val LARGEUR_DP = 1280f
        const val HAUTEUR_DP = 480f
        const val PART_LARGEUR = 0.98f
        const val PART_HAUTEUR = 0.95f
        const val MARGE_DP = 8f
        const val LARGEUR_CONSIGNE_DP = 520f
        const val DECALAGE_SURV_DP = 80f
        const val DECALAGE_CAMP_DP = 52f
        /** Allumé ce temps à l'ouverture et après un toucher, puis atténué selon le réglage. */
        const val EVEIL_MS = 10_000L
        const val FONDU_DEPART_MS = 800L
        const val FONDU_RETOUR_MS = 300L
        const val VOILE_ATTENUE = 0.6f
        /** « Éteint » : noir complet (2026-11-13, 97 % avant), luminosité au minimum ([LUMINOSITE_MIN]). */
        const val VOILE_ETEINT = 1f
        const val LUMINOSITE_MIN = 0.01f
    }
}
