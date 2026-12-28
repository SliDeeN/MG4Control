package com.mg4.control.service

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.mg4.control.MainActivity
import com.mg4.control.R
import com.mg4.control.debug.AppLogger
import com.mg4.control.hardware.MG4Hardware
import com.mg4.control.model.CampingConfig
import com.mg4.control.model.CampingPlan
import com.mg4.control.model.CampingScreen
import com.mg4.control.model.KeeperClimate
import com.mg4.control.model.KeeperMode
import com.mg4.control.model.KeeperModeConfig
import com.mg4.control.model.PreClimateScreenMode
import com.mg4.control.model.PreClimateMode
import com.mg4.control.model.PreClimatePlan
import com.mg4.control.model.PreClimateRequest
import com.mg4.control.ui.AppDialog
import com.mg4.control.ui.DashcamUi
import com.mg4.control.util.DashcamApp
import com.mg4.control.util.PreClimateSettings
import java.util.Calendar
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Pré-climatisation (issue #130) : le pop-up de réglage, ouvert par le raccourci au volant.
 *
 * Il s'ouvre TOUJOURS sur « Maintenant » et reprend les derniers choix pour le reste
 * ([PreClimateSettings]). Température et ventilation sont bornées par ce que la voiture annonce
 * (7 crans sur l'ancien SDK, 11 sur A9) ; l'A/C est activé par défaut. « Démarrer » passe la main
 * à [PreClimate], qui affiche l'écran de suivi.
 *
 * Au toucher seulement depuis le 2026-11-08 (sa demande) : la fenêtre se règle à l'arrêt, le
 * joystick droit n'y navigue plus et garde ses fonctions habituelles. Pas de fermeture au délai :
 * elle reste jusqu'à la croix, « Annuler » ou un second appui du raccourci. Fil principal seulement.
 */
object PreClimatePopupOverlay {

    private const val TAG = PreClimate.TAG
    private const val LARGEUR_DP = 1140f
    private const val HAUTEUR_DP = 440f
    private const val MARGE_FENETRE_DP = 12f
    /** Bornes de repli si la clim ne répond pas à l'ouverture (celles de l'ancien SDK). */
    private const val TEMP_MIN_REPLI = 16
    private const val TEMP_MAX_REPLI = 32
    private const val FAN_MIN_REPLI = 1
    private const val FAN_MAX_REPLI = 7
    /** Durées non choisissables en mode chien. */
    private const val ALPHA_GRISE = 0.35f

    private val handler = Handler(Looper.getMainLooper())
    private val lecture = Executors.newSingleThreadExecutor()

    @Volatile private var vue: View? = null
    private var gestionnaire: WindowManager? = null
    private var ouverture = false
    private var demarrage = false
    private var vues: Vues? = null
    private var req: PreClimateRequest? = null
    /**
     * Réglages du mode camping (2026-11-24), relus à l'ouverture : ceux de la dernière nuit. Choisi,
     * le camping les porte dans [req] ; ils sont enregistrés à chaque changement ([changer]).
     */
    private var camping: CampingConfig = CampingConfig()
    /** Le choix d'avant la tuile « Camping » : « Annuler » dans l'avertissement y revient. */
    private var avantCamping: PreClimateRequest? = null
    /**
     * Réglages de chaque mode (2026-12-09, refonte du Garde-voiture) : délai, seuil, écran, vidéo, alerte,
     * clim avancée et leur interrupteur « Avancés », relus à l'ouverture, enregistrés à chaque changement.
     */
    private val cfgs = mutableMapOf<KeeperMode, KeeperModeConfig>()
    /** « Avancés » du camping : ses réglages moins utilisés montrés. */
    private var campAvance = false
    /** Mode dont les lignes « Avancés » sont construites : refaites à chaque changement de mode. */
    private var lignesDe: KeeperMode? = null

    /** Le mode montré : pré-climatisation à une heure, sinon celui de la demande. */
    private fun modeDe(r: PreClimateRequest): KeeperMode =
        if (r.mode != PreClimateMode.NOW) KeeperMode.WARM else KeeperMode.of(r)

    /**
     * Tuile « Camping » proposée : « Maintenant », READY ou non (issue #194, 2026-11-26) — le passage
     * en READY est demandé au lancement, par l'écran de suivi.
     */
    private fun campingPossible(r: PreClimateRequest): Boolean = r.mode == PreClimateMode.NOW
    /**
     * Appli caméra (issue #180), lue à l'ouverture : la surveillance est proposée à tous depuis le
     * 2026-11-08 ; l'appli ne fait que dire, sous « Clim coupée », si quelque chose sera filmé.
     */
    private var camera: DashcamApp.Detection = DashcamApp.Detection.Absente
    /** « Surveillance sans caméra » permis (lu à l'ouverture, comme [camera]). */
    private var sansCamera = false
    private val survPossible get() = DashcamApp.surveillancePossible(camera, sansCamera)
    /** Réponse au test de la clé USB lancé à l'ouverture ; `null` tant qu'elle n'est pas là. */
    private var cleUsb: DashcamRemote.Usb? = null

    fun isShowing(): Boolean = vue != null

    /** Raccourci : ouvre le pop-up, ou le referme s'il est déjà là. */
    fun toggle(context: Context) {
        val app = context.applicationContext
        handler.post {
            if (vue != null) { fermer("second appui du raccourci"); return@post }
            if (ouverture) return@post
            ouverture = true
            lecture.execute {
                val clim = runCatching { MG4Hardware.getClimateState() }.getOrNull()
                handler.post {
                    ouverture = false
                    ouvrir(app, clim)
                }
            }
        }
    }

    /** Bornes et valeurs de la clim lues à l'ouverture. */
    private class Clim(
        val tempMin: Int, val tempMax: Int, val fanMin: Int, val fanMax: Int,
        val temp: Int?, val fan: Int?, val auto: Boolean, val ac: Boolean?, val on: Boolean?,
        /** Ce que la voiture expose (mode camping, 2026-11-24) : ECO, débit en AUTO, dégivrage arrière. */
        val ecoOk: Boolean = false, val autoVolOk: Boolean = false, val degivrageArOk: Boolean = false,
    )

    private fun ouvrir(app: Context, lu: MG4Hardware.ClimateState?) {
        if (vue != null) return
        val r = lu?.reglages()
        val clim = Clim(
            tempMin = lu?.tempMin ?: TEMP_MIN_REPLI, tempMax = lu?.tempMax ?: TEMP_MAX_REPLI,
            fanMin = lu?.fanMin ?: FAN_MIN_REPLI, fanMax = lu?.fanMax ?: FAN_MAX_REPLI,
            temp = lu?.tempC, fan = r?.ventilationReelle ?: lu?.lastManualFan, auto = r?.enAuto == true,
            ac = lu?.acOn, on = lu?.powerOn,
            ecoOk = lu?.ecoOn != null, autoVolOk = lu?.autoVolume != null, degivrageArOk = lu?.defrostRear != null)
        val dernier = PreClimateSettings.lastRequest(app, PreClimate.minuteDuJour(), clim.temp, clim.fan)
        camera = DashcamApp.detecter(app)
        sansCamera = PreClimateSettings.survWithoutCamera(app)
        cleUsb = null
        req = dernier.copy(
            tempC = dernier.tempC.coerceIn(clim.tempMin, clim.tempMax),
            fan = dernier.fan.coerceIn(clim.fanMin, clim.fanMax),
        )
        camping = PreClimateSettings.camping(app).let {
            it.copy(tempC = it.tempC.coerceIn(clim.tempMin, clim.tempMax), fan = it.fan.coerceIn(clim.fanMin, clim.fanMax))
        }
        avantCamping = null
        listOf(KeeperMode.WARM, KeeperMode.DOG, KeeperMode.WATCH).forEach { cfgs[it] = PreClimateSettings.keeper(app, it) }
        campAvance = PreClimateSettings.campingAdvanced(app)
        lignesDe = null
        val c = OverlayKit.contextes(app, LARGEUR_DP, HAUTEUR_DP)
        val v = try {
            val racine = LayoutInflater.from(c.themed).inflate(R.layout.overlay_preclim_setup, null)
            Vues(racine, c.localized, clim).also { brancher(app, it) }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Pop-up non affiché — mise en page : ${e.javaClass.simpleName} ${e.message}")
            return
        }
        OverlayKit.tenirDansLaFenetre(v.racine, (MARGE_FENETRE_DP * c.mesures.density).roundToInt(), "Pré-climatisation")
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.CENTER }
        try {
            wm.addView(v.racine, params)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Pop-up non affiché — fenêtre : ${e.javaClass.simpleName} ${e.message}")
            return
        }
        vue = v.racine
        gestionnaire = wm
        vues = v
        demarrage = false
        peindre()
        AppLogger.i(TAG, "Pop-up affiché — clim ${clim.temp ?: "?"} °C, ventilation ${if (clim.auto) "AUTO" else clim.fan ?: "?"}, " +
            "bornes ${clim.tempMin}–${clim.tempMax} °C / ${clim.fanMin}–${clim.fanMax}, " +
            "appli caméra : ${when (val c = camera) {
                is DashcamApp.Detection.Pilotable -> "${c.nom}, pilotable"
                is DashcamApp.Detection.Ancienne -> "${c.nom}, version non pilotable"
                else -> if (sansCamera) "aucune (surveillance sans vidéo permise)" else "aucune"
            }}")
        // La ligne caméra du mode Surveillance dit s'il reste de la place sur la clé (≤ 8 s).
        if (camera.pilotable && cfgs[KeeperMode.WATCH]?.record == true) {
            val ouverte = v.racine
            DashcamRemote.testerUsb(app) { u -> if (vue === ouverte) { cleUsb = u; peindre() } }
        }
    }

    fun fermer(raison: String) {
        handler.post {
            val v = vue ?: return@post
            runCatching { gestionnaire?.removeView(v) }
            vue = null
            vues = null
            gestionnaire = null
            AppLogger.i(TAG, "Pop-up fermé ($raison)")
        }
    }

    // ── Vues ─────────────────────────────────────────────────────────────────

    /** Une ligne « intitulé − valeur + » (item_preclim_stepper). */
    private class Ligne(racine: View) {
        val libelle: TextView = racine.findViewById(R.id.stepper_label)
        val moins: ImageView = racine.findViewById(R.id.stepper_minus)
        val valeur: TextView = racine.findViewById(R.id.stepper_value)
        val plus: ImageView = racine.findViewById(R.id.stepper_plus)
    }

    private class Vues(val racine: View, val loc: Context, val clim: Clim) {
        val themed: Context = racine.context
        val fermer: ImageView = racine.findViewById(R.id.preclim_close)
        val icone: ImageView = racine.findViewById(R.id.preclim_title_icon)
        val modes: LinearLayout = racine.findViewById(R.id.preclim_modes)
        val blocMaintenant: View = racine.findViewById(R.id.preclim_now)
        val rangeeMax: LinearLayout = racine.findViewById(R.id.preclim_max_row)
        val blocHeure: View = racine.findViewById(R.id.preclim_at)
        val premier = Ligne(racine.findViewById(R.id.preclim_row_first))
        val duree = Ligne(racine.findViewById(R.id.preclim_row_run))
        val cycles = Ligne(racine.findViewById(R.id.preclim_row_runs))
        val pause = Ligne(racine.findViewById(R.id.preclim_row_pause))
        val temp = Ligne(racine.findViewById(R.id.preclim_row_temp))
        val ventil = Ligne(racine.findViewById(R.id.preclim_row_fan))
        val barre: LinearLayout = racine.findViewById(R.id.preclim_fan_bar)
        val actuels: TextView = racine.findViewById(R.id.preclim_current)
        val plan: TextView = racine.findViewById(R.id.preclim_plan)
        val chien: TextView = racine.findViewById(R.id.preclim_dog_toggle)
        // Surveillance (issue #180).
        val surveillance: TextView = racine.findViewById(R.id.preclim_surv_toggle)
        val titre: TextView = racine.findViewById(R.id.preclim_title_text)
        val legendeMaintenant: TextView = racine.findViewById(R.id.preclim_now_caption)
        val arretsSurveillance: TextView = racine.findViewById(R.id.preclim_surv_stops)
        val ligneTemp: View = racine.findViewById(R.id.preclim_row_temp)
        val ligneVentil: View = racine.findViewById(R.id.preclim_row_fan)
        val panneauSurveillance: LinearLayout = racine.findViewById(R.id.preclim_surv_panel)
        /** Surveillance en « Avancés » (2026-12-14) : clim coupée ou allumée, et la place de la caméra à gauche. */
        val survMarche: LinearLayout = racine.findViewById(R.id.preclim_surv_power)
        val placeCamera: LinearLayout = racine.findViewById(R.id.preclim_surv_cam_slot)
        val titreClimCoupee: View = racine.findViewById(R.id.preclim_surv_off_title)
        val iconeClimCoupee: ImageView = racine.findViewById(R.id.preclim_surv_off_icon)
        val avertSurveillance: TextView = racine.findViewById(R.id.preclim_surv_warning)
        val cameraSurveillance: TextView = racine.findViewById(R.id.preclim_surv_camera)
        val bandeauCamera: View = racine.findViewById(R.id.preclim_surv_cam_banner)
        val bandeauIcone: ImageView = racine.findViewById(R.id.preclim_surv_cam_banner_icon)
        val bandeauTitre: TextView = racine.findViewById(R.id.preclim_surv_cam_banner_title)
        val bandeauTexte: TextView = racine.findViewById(R.id.preclim_surv_cam_banner_text)
        val texteClimCoupee: View = racine.findViewById(R.id.preclim_surv_off_text)
        val avertChien: TextView = racine.findViewById(R.id.preclim_dog_warning)
        val annuler: TextView = racine.findViewById(R.id.preclim_cancel)
        val demarrer: TextView = racine.findViewById(R.id.preclim_start)
        // Rappel avant le départ (2026-10-31), par-dessus la carte.
        val rappel: View = racine.findViewById(R.id.preclim_unlock_layer)
        val rappelJamais: TextView = racine.findViewById(R.id.preclim_unlock_never)
        val rappelOk: TextView = racine.findViewById(R.id.preclim_unlock_ok)
        // Mode camping (2026-11-24) : tuile, réglages, clim en plus, avertissement par-dessus la carte.
        val campTuile: TextView = racine.findViewById(R.id.preclim_camp_toggle)
        val campBloc: LinearLayout = racine.findViewById(R.id.preclim_camping)
        val campClim: LinearLayout = racine.findViewById(R.id.preclim_camp_climate)
        val legendeClim: View = racine.findViewById(R.id.preclim_clim_caption)
        val avertCamping: View = racine.findViewById(R.id.preclim_camp_warn_layer)
        val campRangees: LinearLayout = racine.findViewById(R.id.preclim_camp_warn_rows)
        val campOk: TextView = racine.findViewById(R.id.preclim_camp_warn_ok)
        val campAnnuler: TextView = racine.findViewById(R.id.preclim_camp_warn_cancel)
        var campDelai: Ligne? = null
        var campBatterie: Ligne? = null
        /** Ligne « Enregistrement vidéo » : seulement si l'appli caméra se pilote et filme d'office. */
        var campVideo: View? = null
        var puceCamera: TextView? = null
        var puceEcall: TextView? = null
        // Clim du camping (2026-11-24) : ventilation ou débit en AUTO selon le mode, sens de l'air, options.
        var campVentil: View? = null
        var campLigneVentil: Ligne? = null
        var campDebit: View? = null
        var campAir: View? = null
        val campBoutonsAir = mutableListOf<Pair<Int, TextView>>()
        var puceAc: TextView? = null
        var puceEco: TextView? = null
        var puceDegivrage: TextView? = null
        // Refonte du Garde-voiture (2026-12-09) : « Avancés », roue dentée, lignes des réglages par mode.
        val avance: TextView = racine.findViewById(R.id.preclim_advanced)
        val reglages: ImageView = racine.findViewById(R.id.preclim_settings)
        val defilement: android.widget.ScrollView = racine.findViewById(R.id.preclim_scroll)
        val advProg: LinearLayout = racine.findViewById(R.id.preclim_adv_prog)
        val advClim: LinearLayout = racine.findViewById(R.id.preclim_adv_clim)
        val advSurv: LinearLayout = racine.findViewById(R.id.preclim_adv_surv)
        var advDelai: Ligne? = null
        var advBatterie: Ligne? = null
        var advDebit: View? = null
        var advAir: View? = null
        val advBoutonsAir = mutableListOf<Pair<Int, TextView>>()
        var advAc: TextView? = null
        var advEco: TextView? = null
        var advDegivrage: TextView? = null
        /** Camping : lignes montrées seulement avec « Avancés ». */
        val campAvancees = mutableListOf<View>()
        val cases = mutableListOf<TextView>()
        val puces = mutableListOf<TextView>()
        val crans = mutableListOf<View>()

        val accent = themed.getColor(R.color.dash_accent)
        val accentDoux = themed.getColor(R.color.dash_accent_dim)
        val bouton = themed.getColor(R.color.dash_btn)
        val bordure = themed.getColor(R.color.dash_border)
        val texte = themed.getColor(R.color.text_primary)
        val texte2 = themed.getColor(R.color.text_secondary)
        val alerte = themed.getColor(R.color.dash_warn)
        val alerteDoux = themed.getColor(R.color.dash_warn_dim)
        val surAlerte = themed.getColor(R.color.hvac_on_heat)
        val section = themed.getColor(R.color.dash_section)
        val danger = themed.getColor(R.color.dash_danger)
        val dangerDoux = themed.getColor(R.color.dash_danger_dim)
        val surAccent = themed.getColor(R.color.hvac_on_accent)
        val blanc = themed.getColor(R.color.text_active)
        fun dp(x: Float) = OverlayKit.dp(themed, x)

        fun s(id: Int, vararg args: Any): String = if (args.isEmpty()) loc.getString(id) else loc.getString(id, *args)
    }

    private fun brancher(app: Context, v: Vues) {
        v.racine.findViewById<View>(R.id.preclim_backdrop).setOnClickListener { fermer("toucher hors de la carte") }
        v.fermer.setOnClickListener { fermer("bouton de fermeture") }
        v.annuler.setOnClickListener { fermer("Annuler") }
        // L'icône de fermeture et les − / + sont blancs : teintés, ils restent visibles en thème clair.
        v.fermer.imageTintList = ColorStateList.valueOf(v.texte2)
        v.icone.imageTintList = ColorStateList.valueOf(v.accent)
        v.reglages.imageTintList = ColorStateList.valueOf(v.texte2)
        v.reglages.setOnClickListener { ouvrirReglages(app) }
        v.avance.setOnClickListener { basculerAvance() }
        OverlayKit.fond(v.avertChien, v.alerteDoux, v.alerte, v.dp(1f), v.dp(12f).toFloat())
        v.avertChien.compoundDrawableTintList = ColorStateList.valueOf(v.alerte)
        OverlayKit.fond(v.avertSurveillance, v.alerteDoux, v.alerte, v.dp(1f), v.dp(12f).toFloat())
        v.avertSurveillance.compoundDrawableTintList = ColorStateList.valueOf(v.alerte)
        v.iconeClimCoupee.imageTintList = ColorStateList.valueOf(v.texte2)
        listOf(v.premier, v.duree, v.cycles, v.pause, v.temp, v.ventil).forEach {
            it.moins.imageTintList = ColorStateList.valueOf(v.texte)
            it.plus.imageTintList = ColorStateList.valueOf(v.texte)
        }

        // Mode : « Maintenant » d'abord, toujours choisi à l'ouverture.
        AppDialog.segments(v.modes, listOf(v.s(R.string.preclim_mode_now), v.s(R.string.preclim_mode_at)), 0) { rang ->
            changer { it.copy(mode = if (rang == 0) PreClimateMode.NOW else PreClimateMode.AT_TIME) }
        }
        (0 until v.modes.childCount).forEach { v.cases += v.modes.getChildAt(it) as TextView }

        // Durées maximales, en puces.
        PreClimatePlan.MAX_CHOICES.forEach { minutes ->
            val puce = TextView(v.themed).apply {
                gravity = Gravity.CENTER
                textSize = 16f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                maxLines = 1
                text = duree(v, minutes)
                // Mode chien : 2 h imposées, les autres durées sont grisées.
                setOnClickListener { if (req?.dog != true) changer { it.copy(maxMin = minutes) } }
            }
            v.rangeeMax.addView(puce, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                if (v.puces.isNotEmpty()) marginStart = v.dp(8f)
            })
            v.puces += puce
        }
        v.premier.libelle.text = v.s(R.string.preclim_first)
        v.duree.libelle.text = v.s(R.string.preclim_run)
        v.cycles.libelle.text = v.s(R.string.preclim_runs)
        v.pause.libelle.text = v.s(R.string.preclim_pause)
        v.temp.libelle.text = v.s(R.string.preclim_temp)
        v.ventil.libelle.text = v.s(R.string.preclim_fan)
        pas(v.premier) { r, d -> r.copy(firstMinuteOfDay = PreClimatePlan.stepFirst(r.firstMinuteOfDay, d)) }
        pas(v.duree) { r, d -> r.copy(runMin = PreClimatePlan.clampRun(r.runMin + d * PreClimatePlan.RUN_STEP)) }
        pas(v.cycles) { r, d -> r.copy(runs = PreClimatePlan.clampRuns(r.runs + d)) }
        pas(v.pause) { r, d -> r.copy(pauseMin = PreClimatePlan.clampPause(r.pauseMin + d * PreClimatePlan.PAUSE_STEP)) }
        // En camping, la température et la ventilation sont les siennes (retenues d'une nuit à l'autre).
        pas(v.temp) { r, d ->
            val c = r.camping
            if (c != null) r.copy(camping = c.copy(tempC = (c.tempC + d).coerceIn(v.clim.tempMin, v.clim.tempMax)))
            else r.copy(tempC = (r.tempC + d).coerceIn(v.clim.tempMin, v.clim.tempMax))
        }
        pas(v.ventil) { r, d ->
            val c = r.camping
            if (c != null) r.copy(camping = c.copy(fan = (c.fan + d).coerceIn(v.clim.fanMin, v.clim.fanMax)))
            else r.copy(fan = (r.fan + d).coerceIn(v.clim.fanMin, v.clim.fanMax))
        }

        // Crans de la ventilation, sous sa ligne.
        (v.clim.fanMin..v.clim.fanMax).forEach { _ ->
            val cran = View(v.themed)
            v.barre.addView(cran, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                if (v.crans.isNotEmpty()) marginStart = v.dp(3f)
            })
            v.crans += cran
        }

        v.chien.setOnClickListener {
            changer { it.copy(dog = !it.dog, surveillance = false, camping = null) }
        }
        // Surveillance : exclusive du mode chien et du camping.
        v.surveillance.setOnClickListener {
            changer { it.copy(surveillance = !it.surveillance, dog = false, camping = null) }
        }
        brancherCamping(app, v)
        v.demarrer.setOnClickListener { demarrer(app) }
        brancherRappel(app, v)
    }

    /**
     * Rappel avant le départ (2026-10-31) : la pastille, les pictogrammes et OK aux couleurs d'un
     * avertissement, comme AppDialog. Toucher à côté de sa carte ramène au réglage sans démarrer.
     */
    private fun brancherRappel(app: Context, v: Vues) {
        OverlayKit.fond(v.racine.findViewById(R.id.preclim_unlock_badge), v.alerteDoux, ovale = true)
        v.racine.findViewById<ImageView>(R.id.preclim_unlock_icon).imageTintList = ColorStateList.valueOf(v.alerte)
        val lignes = listOf(
            listOf(R.id.preclim_unlock_row1, R.id.preclim_unlock_ic1, R.id.preclim_unlock_t1, R.id.preclim_unlock_d1,
                R.string.preclim_unlock_handle, R.string.preclim_unlock_handle_desc),
            listOf(R.id.preclim_unlock_row2, R.id.preclim_unlock_ic2, R.id.preclim_unlock_t2, R.id.preclim_unlock_d2,
                R.string.preclim_unlock_key, R.string.preclim_unlock_key_desc),
            listOf(R.id.preclim_unlock_row3, R.id.preclim_unlock_ic3, R.id.preclim_unlock_t3, R.id.preclim_unlock_d3,
                R.string.preclim_unlock_app, R.string.preclim_unlock_app_desc),
        )
        lignes.forEach { (rangee, icone, titre, texte, chaineTitre, chaineTexte) ->
            OverlayKit.fond(v.racine.findViewById(rangee), v.section, rayon = v.dp(12f).toFloat())
            v.racine.findViewById<ImageView>(icone).imageTintList = ColorStateList.valueOf(v.alerte)
            v.racine.findViewById<TextView>(titre).text = v.s(chaineTitre)
            v.racine.findViewById<TextView>(texte).text = v.s(chaineTexte)
        }
        OverlayKit.fond(v.rappelOk, v.alerte, rayon = v.dp(12f).toFloat())
        v.rappelOk.setTextColor(v.surAlerte)
        v.rappel.setOnClickListener { cacherRappel("toucher hors du rappel") }
        v.rappelOk.setOnClickListener { partir(app, "OK") }
        v.rappelJamais.setOnClickListener {
            PreClimateSettings.setUnlockReminder(app, false)
            partir(app, "Ne plus me rappeler — rappel désactivé")
        }
    }

    /**
     * Mode camping (2026-11-24) : la tuile (avertissement à chaque choix), ses réglages à gauche —
     * délai, portes, batterie minimum, vidéo, écran la nuit, message — et l'A/C et la recirculation
     * à droite. Lignes de 42 dp : elles tiennent dans la carte de 440 dp.
     */
    private fun brancherCamping(app: Context, v: Vues) {
        v.campTuile.setOnClickListener {
            val r = req ?: return@setOnClickListener
            if (r.camping != null) { changer { it.copy(camping = null) }; return@setOnClickListener }
            avantCamping = r
            changer { it.copy(camping = camping, dog = false, surveillance = false) }
            montrerAvertCamping(v)
        }
        OverlayKit.fond(v.racine.findViewById(R.id.preclim_camp_warn_badge), v.alerteDoux, ovale = true)
        v.racine.findViewById<ImageView>(R.id.preclim_camp_warn_icon).imageTintList = ColorStateList.valueOf(v.alerte)
        OverlayKit.fond(v.campOk, v.alerte, rayon = v.dp(12f).toFloat())
        v.campOk.setTextColor(v.surAlerte)
        v.campOk.setOnClickListener {
            v.avertCamping.visibility = View.GONE
            AppLogger.i(TAG, "Pop-up — mode camping confirmé")
        }
        val renoncer = View.OnClickListener {
            v.avertCamping.visibility = View.GONE
            val avant = avantCamping
            changer { avant ?: it.copy(camping = null) }
            AppLogger.i(TAG, "Pop-up — mode camping annulé")
        }
        v.campAnnuler.setOnClickListener(renoncer)
        v.avertCamping.setOnClickListener(renoncer)

        // ── Gauche : les réglages du camping ──
        fun modifier(f: (CampingConfig) -> CampingConfig) = changer { r -> r.camping?.let { r.copy(camping = f(it)) } ?: r }
        val delai = ligneReglage(v, v.campBloc)
        delai.libelle.text = v.s(R.string.preclim_camp_delay)
        pas(delai) { r, d -> r.camping?.let { r.copy(camping = it.copy(delayS = CampingPlan.stepDelay(it.delayS, d))) } ?: r }
        v.campDelai = delai
        val batterie = ligneReglage(v, v.campBloc)
        batterie.libelle.text = v.s(R.string.preclim_camp_soc)
        pas(batterie) { r, d -> r.camping?.let { r.copy(camping = it.copy(minSoc = CampingPlan.clampSoc(it.minSoc + d * CampingPlan.SOC_STEP))) } ?: r }
        v.campBatterie = batterie
        val video = rangeeChoix(v, R.string.preclim_camp_record, listOf(v.s(R.string.segment_no), v.s(R.string.segment_yes)),
            if (camping.record) 1 else 0, 200f) { modifier { c -> c.copy(record = it == 1) } }
        v.campBloc.addView(video)
        v.campVideo = video
        val ecrans = listOf(CampingScreen.DIM, CampingScreen.FULL, CampingScreen.OFF)
        v.campBloc.addView(rangeeChoix(v, R.string.preclim_camp_screen,
            listOf(R.string.preclim_camp_screen_dim, R.string.preclim_camp_screen_full, R.string.preclim_camp_screen_off).map { v.s(it) },
            ecrans.indexOf(camping.screen).coerceAtLeast(0), 360f) { modifier { c -> c.copy(screen = ecrans[it]) } })
        // Message : deux puces à cocher, aucune ou les deux.
        val messages = LinearLayout(v.themed).apply { orientation = LinearLayout.HORIZONTAL }
        fun puce(texte: Int, bascule: (CampingConfig) -> CampingConfig): TextView = TextView(v.themed).apply {
            text = v.s(texte)
            gravity = Gravity.CENTER
            textSize = 15f
            maxLines = 1
            setPadding(v.dp(14f), 0, v.dp(14f), 0)
            setOnClickListener { modifier(bascule) }
            messages.addView(this, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, v.dp(38f)).apply {
                if (messages.childCount > 0) marginStart = v.dp(8f)
            })
        }
        v.puceCamera = puce(R.string.preclim_camp_msg_cam) { it.copy(msgCamera = !it.msgCamera) }
        v.puceEcall = puce(R.string.preclim_camp_msg_ecall) { it.copy(msgEcall = !it.msgEcall) }
        v.campBloc.addView(rangee(v, R.string.preclim_camp_message, messages).also { v.campAvancees += it })
        // « Réglages retenus… » en bas de cette colonne : celle de la clim est pleine.
        v.campBloc.addView(TextView(v.themed).apply {
            text = v.s(R.string.preclim_camp_kept)
            setTextColor(v.texte2)
            textSize = 13f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = v.dp(8f) })

        // ── Droite, sous la température : mode, ventilation ou débit, sens de l'air, options, recirculation ──
        v.campClim.addView(rangeeChoix(v, R.string.preclim_camp_hvac_mode, listOf(v.s(R.string.clim_auto), v.s(R.string.preclim_camp_manual)),
            if (camping.auto) 0 else 1, 220f) { modifier { c -> c.copy(auto = it == 0) } })
        val ventil = ligneReglage(v, v.campClim)
        ventil.libelle.text = v.s(R.string.clim_fan)
        pas(ventil) { r, d -> r.camping?.let { r.copy(camping = it.copy(fan = (it.fan + d).coerceIn(v.clim.fanMin, v.clim.fanMax))) } ?: r }
        v.campLigneVentil = ventil
        v.campVentil = ventil.libelle.parent as View
        // Débit en AUTO (#178) : Faible, Moyen, Fort — 2, 1, 0 pour la voiture.
        val debits = listOf(2, 1, 0)
        val debit = rangeeChoix(v, R.string.clim_section_autovol,
            listOf(R.string.rule_level_low, R.string.rule_level_medium, R.string.rule_level_high).map { v.s(it) },
            debits.indexOf(camping.autoVolume).coerceAtLeast(0), 280f) { modifier { c -> c.copy(autoVolume = debits[it]) } }
        v.campClim.addView(debit)
        v.campDebit = debit
        // Sens de l'air : trois boutons à pictogramme, cumulables ; le dernier allumé reste allumé.
        val boutons = LinearLayout(v.themed).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            Triple(com.mg4.control.model.AirFlow.FACE, R.drawable.ic_air_face, R.string.clim_air_face),
            Triple(com.mg4.control.model.AirFlow.FEET, R.drawable.ic_air_feet, R.string.clim_air_feet),
            Triple(com.mg4.control.model.AirFlow.WINDSHIELD, R.drawable.ic_air_windshield_front, R.string.clim_air_windshield_front),
        ).forEach { (bit, icone, nom) ->
            val b = TextView(v.themed).apply {
                gravity = Gravity.CENTER
                contentDescription = v.s(nom)
                setCompoundDrawablesWithIntrinsicBounds(0, 0, 0, 0)
                background = null
                setOnClickListener {
                    modifier { c ->
                        val sens = com.mg4.control.model.AirFlow.FACE or com.mg4.control.model.AirFlow.FEET or com.mg4.control.model.AirFlow.WINDSHIELD
                        val m = c.airMask xor bit
                        if (m and sens == 0) c else c.copy(airMask = m)
                    }
                }
            }
            val ic = v.themed.getDrawable(icone)?.mutate()
            val cote = v.dp(26f)
            ic?.setBounds(0, 0, cote, cote)
            b.setCompoundDrawables(ic, null, null, null)
            b.setPadding(v.dp(16f), 0, v.dp(16f), 0)
            boutons.addView(b, LinearLayout.LayoutParams(v.dp(62f), v.dp(38f)).apply {
                if (boutons.childCount > 0) marginStart = v.dp(6f)
            })
            v.campBoutonsAir += bit to b
        }
        val air = rangee(v, R.string.clim_section_airflow, boutons)
        v.campClim.addView(air)
        v.campAir = air
        v.campAvancees += air
        // Options : A/C, ECO et dégivrage arrière, puces cumulables (les deux dernières si la voiture les expose).
        val options = LinearLayout(v.themed).apply { orientation = LinearLayout.HORIZONTAL }
        fun option(texte: Int, bascule: (CampingConfig) -> CampingConfig): TextView = TextView(v.themed).apply {
            text = v.s(texte)
            gravity = Gravity.CENTER
            textSize = 15f
            maxLines = 1
            setPadding(v.dp(13f), 0, v.dp(13f), 0)
            setOnClickListener { modifier(bascule) }
            options.addView(this, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, v.dp(38f)).apply {
                if (options.childCount > 0) marginStart = v.dp(6f)
            })
        }
        v.puceAc = option(R.string.clim_ac) { it.copy(ac = !it.ac) }
        if (v.clim.ecoOk) v.puceEco = option(R.string.clim_eco) { it.copy(eco = !it.eco) }
        if (v.clim.degivrageArOk) v.puceDegivrage = option(R.string.clim_air_windshield_rear) {
            it.copy(airMask = it.airMask xor com.mg4.control.model.AirFlow.REAR_DEFROST)
        }
        v.campClim.addView(rangee(v, R.string.rule_sec_options, options).also { v.campAvancees += it })
        v.campClim.addView(rangeeChoix(v, R.string.clim_section_loop,
            listOf(v.s(R.string.clim_loop_inner), v.s(R.string.clim_loop_outside), v.s(R.string.clim_loop_auto)),
            camping.recirc.coerceIn(0, 2), 300f) { modifier { c -> c.copy(recirc = it) } }.also { v.campAvancees += it })
    }

    // ── « Avancés » et réglages par mode (2026-12-09) ───────────────────────

    /** L'interrupteur du mode montré ; retenu pour ce mode. */
    private fun basculerAvance() {
        val r = req ?: return
        val m = modeDe(r)
        if (m == KeeperMode.CAMP) {
            campAvance = !campAvance
            vues?.let { PreClimateSettings.setCampingAdvanced(it.loc, campAvance) }
            AppLogger.i(TAG, "Pop-up — camping : avancés ${if (campAvance) "montrés" else "cachés"}")
            peindre()
        } else {
            changerCfg(m) { it.copy(advanced = !it.advanced) }
            AppLogger.i(TAG, "Pop-up — ${m.cle} : avancés ${if (cfgs[m]?.advanced == true) "activés" else "coupés"}")
        }
    }

    private fun changerCfg(m: KeeperMode, f: (KeeperModeConfig) -> KeeperModeConfig) {
        val c = f(cfgs[m] ?: return)
        cfgs[m] = c
        vues?.let { PreClimateSettings.saveKeeper(it.loc, m, c) }
        peindre()
    }

    /** Roue dentée : la page Raccourcis › Garde-voiture, dans MG4Control. */
    private fun ouvrirReglages(app: Context) {
        AppLogger.i(TAG, "Pop-up — ouverture des réglages du Garde-voiture")
        fermer("réglages du Garde-voiture")
        runCatching {
            app.startActivity(Intent(app, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_PAGE, MainActivity.PAGE_CAR_KEEPER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }.onFailure { AppLogger.w(TAG, "Lancement de MG4Control échoué : ${it.message}") }
    }

    /**
     * Les lignes « Avancés » du mode [m], refaites à chaque changement de mode : délai, batterie
     * minimum, puis l'écran (pré-climatisation, surveillance) ou la vidéo (chien) à gauche, avec l'alerte
     * dissuasive et la vidéo en surveillance ; la clim du camping à droite — en surveillance, sous le
     * choix « Coupée / Allumée » (2026-12-14).
     */
    private fun construireAvance(v: Vues, m: KeeperMode) {
        listOf(v.advProg, v.advClim, v.advSurv, v.survMarche).forEach { it.removeAllViews() }
        v.advBoutonsAir.clear()
        v.advDelai = null; v.advBatterie = null; v.advDebit = null; v.advAir = null
        v.advAc = null; v.advEco = null; v.advDegivrage = null
        val cfg = cfgs[m] ?: return
        val delai = ligneReglage(v, v.advProg)
        delai.libelle.text = v.s(R.string.preclim_cfg_lock)
        AppDialog.repeter(delai.moins) { changerCfg(m) { it.copy(delayS = PreClimatePlan.clampLock(it.delayS - PreClimatePlan.LOCK_STEP_S)) } }
        AppDialog.repeter(delai.plus) { changerCfg(m) { it.copy(delayS = PreClimatePlan.clampLock(it.delayS + PreClimatePlan.LOCK_STEP_S)) } }
        v.advDelai = delai
        val batterie = ligneReglage(v, v.advProg)
        batterie.libelle.text = v.s(R.string.preclim_camp_soc)
        AppDialog.repeter(batterie.moins) { changerCfg(m) { it.copy(minSoc = PreClimatePlan.clampSoc(it.minSoc - PreClimatePlan.SOC_STEP)) } }
        AppDialog.repeter(batterie.plus) { changerCfg(m) { it.copy(minSoc = PreClimatePlan.clampSoc(it.minSoc + PreClimatePlan.SOC_STEP)) } }
        v.advBatterie = batterie
        val ouiNon = listOf(v.s(R.string.segment_no), v.s(R.string.segment_yes))
        if (m == KeeperMode.WARM || m == KeeperMode.WATCH) {
            val ecrans = listOf(PreClimateScreenMode.NORMAL, PreClimateScreenMode.DIM, PreClimateScreenMode.OFF)
            v.advProg.addView(rangeeChoix(v, R.string.preclim_cfg_screen,
                listOf(R.string.preclim_screen_normal, R.string.preclim_screen_dim, R.string.preclim_screen_off).map { v.s(it) },
                ecrans.indexOf(cfg.screen).coerceAtLeast(0), 330f) { i -> changerCfg(m) { it.copy(screen = ecrans[i]) } })
        }
        if (m == KeeperMode.WATCH) {
            v.advSurv.addView(rangeeChoix(v, R.string.preclim_cfg_alert, ouiNon, if (cfg.deterrent) 1 else 0, 200f) { i ->
                changerCfg(m) { it.copy(deterrent = i == 1) }
            })
            v.survMarche.addView(rangeeChoix(v, R.string.clim_card_title,
                listOf(v.s(R.string.preclim_surv_clim_off), v.s(R.string.preclim_surv_clim_on)), if (cfg.climateOn) 1 else 0, 240f) { i ->
                changerCfg(m) { it.copy(climateOn = i == 1) }
                AppLogger.i(TAG, "Pop-up — surveillance : clim ${if (i == 1) "allumée" else "coupée"}")
            })
        }
        // Vidéo : seulement si l'appli caméra se pilote (sinon MG4Control ne peut rien lancer).
        if (camera.pilotable && (m == KeeperMode.DOG || m == KeeperMode.WATCH || m == KeeperMode.WARM)) {
            val video = rangeeChoix(v, R.string.preclim_camp_record, ouiNon, if (cfg.record) 1 else 0, 200f) { i ->
                changerCfg(m) { it.copy(record = i == 1) }
            }
            (if (m == KeeperMode.WATCH) v.advSurv else v.advProg).addView(video)
        }
        construireClimAvance(v, m, cfg.climate)
    }

    /** La clim du camping pour [m] : mode, débit en AUTO, sens de l'air, options, recirculation. */
    private fun construireClimAvance(v: Vues, m: KeeperMode, c0: KeeperClimate) {
        fun clim(f: (KeeperClimate) -> KeeperClimate) = changerCfg(m) { it.copy(climate = f(it.climate).normalized()) }
        v.advClim.addView(rangeeChoix(v, R.string.preclim_camp_hvac_mode, listOf(v.s(R.string.clim_auto), v.s(R.string.preclim_camp_manual)),
            if (c0.auto) 0 else 1, 220f) { i -> clim { it.copy(auto = i == 0) } })
        val debits = listOf(2, 1, 0)
        val debit = rangeeChoix(v, R.string.clim_section_autovol,
            listOf(R.string.rule_level_low, R.string.rule_level_medium, R.string.rule_level_high).map { v.s(it) },
            debits.indexOf(c0.autoVolume).coerceAtLeast(0), 280f) { i -> clim { it.copy(autoVolume = debits[i]) } }
        v.advClim.addView(debit)
        v.advDebit = debit
        val boutons = LinearLayout(v.themed).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            Triple(com.mg4.control.model.AirFlow.FACE, R.drawable.ic_air_face, R.string.clim_air_face),
            Triple(com.mg4.control.model.AirFlow.FEET, R.drawable.ic_air_feet, R.string.clim_air_feet),
            Triple(com.mg4.control.model.AirFlow.WINDSHIELD, R.drawable.ic_air_windshield_front, R.string.clim_air_windshield_front),
        ).forEach { (bit, icone, nom) ->
            val b = TextView(v.themed).apply {
                gravity = Gravity.CENTER
                contentDescription = v.s(nom)
                setOnClickListener { clim { it.toggleAir(bit) } }
            }
            val ic = v.themed.getDrawable(icone)?.mutate()
            val cote = v.dp(26f)
            ic?.setBounds(0, 0, cote, cote)
            b.setCompoundDrawables(ic, null, null, null)
            b.setPadding(v.dp(16f), 0, v.dp(16f), 0)
            boutons.addView(b, LinearLayout.LayoutParams(v.dp(62f), v.dp(38f)).apply {
                if (boutons.childCount > 0) marginStart = v.dp(6f)
            })
            v.advBoutonsAir += bit to b
        }
        val air = rangee(v, R.string.clim_section_airflow, boutons)
        v.advClim.addView(air)
        v.advAir = air
        val options = LinearLayout(v.themed).apply { orientation = LinearLayout.HORIZONTAL }
        fun option(texte: Int, bascule: (KeeperClimate) -> KeeperClimate): TextView = TextView(v.themed).apply {
            text = v.s(texte)
            gravity = Gravity.CENTER
            textSize = 15f
            maxLines = 1
            setPadding(v.dp(13f), 0, v.dp(13f), 0)
            setOnClickListener { clim(bascule) }
            options.addView(this, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, v.dp(38f)).apply {
                if (options.childCount > 0) marginStart = v.dp(6f)
            })
        }
        v.advAc = option(R.string.clim_ac) { it.copy(ac = !it.ac) }
        if (v.clim.ecoOk) v.advEco = option(R.string.clim_eco) { it.copy(eco = !it.eco) }
        if (v.clim.degivrageArOk) v.advDegivrage = option(R.string.clim_air_windshield_rear) { it.toggleAir(com.mg4.control.model.AirFlow.REAR_DEFROST) }
        v.advClim.addView(rangee(v, R.string.rule_sec_options, options))
        v.advClim.addView(rangeeChoix(v, R.string.clim_section_loop,
            listOf(v.s(R.string.clim_loop_inner), v.s(R.string.clim_loop_outside), v.s(R.string.clim_loop_auto)),
            c0.recirc.coerceIn(0, 2), 300f) { i -> clim { it.copy(recirc = i) } })
    }

    /** Valeurs des lignes « Avancés » du mode [m]. */
    private fun peindreAvance(v: Vues, m: KeeperMode, cfg: KeeperModeConfig) {
        v.advDelai?.let { l ->
            l.valeur.text = v.s(R.string.preclim_value_seconds, cfg.delayS)
            l.moins.alpha = if (cfg.delayS <= PreClimatePlan.clampLock(0)) ALPHA_GRISE else 1f
            l.plus.alpha = if (cfg.delayS >= PreClimatePlan.clampLock(Int.MAX_VALUE)) ALPHA_GRISE else 1f
        }
        v.advBatterie?.let { l ->
            l.valeur.text = v.s(R.string.preclim_value_percent, cfg.minSoc)
            l.moins.alpha = if (cfg.minSoc <= PreClimatePlan.clampSoc(0)) ALPHA_GRISE else 1f
            l.plus.alpha = if (cfg.minSoc >= PreClimatePlan.clampSoc(100)) ALPHA_GRISE else 1f
        }
        val c = cfg.climate
        v.advDebit?.visibility = if (c.auto && v.clim.autoVolOk) View.VISIBLE else View.GONE
        val airVoiture = c.auto && com.mg4.control.util.ClimateAutoScope.carSetsAir(v.loc)
        v.advAir?.alpha = if (airVoiture) ALPHA_GRISE else 1f
        v.advBoutonsAir.forEach { (bit, b) ->
            val on = c.airMask and bit != 0
            b.isEnabled = !airVoiture
            OverlayKit.fond(b, if (on) v.accentDoux else v.bouton, if (on) v.accent else v.bordure,
                v.dp(if (on) 2f else 1f), v.dp(12f).toFloat())
            b.compoundDrawables[0]?.setTint(if (on) v.texte else v.texte2)
        }
        listOf(v.advAc to c.ac, v.advEco to c.eco,
            v.advDegivrage to (c.airMask and com.mg4.control.model.AirFlow.REAR_DEFROST != 0)).forEach { (puce, on) ->
            puce ?: return@forEach
            OverlayKit.fond(puce, if (on) v.accentDoux else v.bouton, if (on) v.accent else v.bordure,
                v.dp(if (on) 2f else 1f), v.dp(19f).toFloat())
            puce.setTextColor(if (on) v.texte else v.texte2)
        }
    }

    /** Une ligne « intitulé − valeur + » ajoutée à [dans], resserrée à 42 dp. */
    private fun ligneReglage(v: Vues, dans: LinearLayout): Ligne {
        val vue = LayoutInflater.from(v.themed).inflate(R.layout.item_preclim_stepper, dans, false)
        vue.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, v.dp(42f))
        dans.addView(vue)
        return Ligne(vue).also {
            // Boutons à 40 dp : ils tiennent dans la ligne de 42 dp.
            listOf(it.moins, it.plus).forEach { bouton ->
                bouton.imageTintList = ColorStateList.valueOf(v.texte)
                bouton.layoutParams = bouton.layoutParams.apply { width = v.dp(40f); height = v.dp(40f) }
            }
        }
    }

    /** Une ligne « intitulé · [contenu] » de 42 dp. */
    private fun rangee(v: Vues, intitule: Int, contenu: View, largeurDp: Float? = null): LinearLayout =
        LinearLayout(v.themed).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, v.dp(42f))
            addView(TextView(v.themed).apply {
                text = v.s(intitule)
                setTextColor(v.texte)
                textSize = 16f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = v.dp(10f) })
            addView(contenu, LinearLayout.LayoutParams(largeurDp?.let { v.dp(it) } ?: LinearLayout.LayoutParams.WRAP_CONTENT,
                if (largeurDp != null) v.dp(38f) else LinearLayout.LayoutParams.WRAP_CONTENT))
        }

    /** Une ligne à segments (AppDialog.segments), de [largeurDp] de large. */
    private fun rangeeChoix(v: Vues, intitule: Int, libelles: List<String>, choisi: Int, largeurDp: Float, onChoix: (Int) -> Unit): LinearLayout {
        val segments = LinearLayout(v.themed).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundResource(R.drawable.bg_dialog_segments)
            setPadding(v.dp(3f), v.dp(3f), v.dp(3f), v.dp(3f))
        }
        AppDialog.segments(segments, libelles, choisi, onChoix)
        (0 until segments.childCount).forEach { (segments.getChildAt(it) as TextView).textSize = 14f }
        return rangee(v, intitule, segments, largeurDp)
    }

    /** Avertissement du camping (2026-11-24), à chaque choix de la tuile : ses lignes relues chaque fois. */
    private fun montrerAvertCamping(v: Vues) {
        val c = req?.camping ?: return
        v.campRangees.removeAllViews()
        listOfNotNull(
            R.drawable.ic_preclim_tent to v.s(R.string.preclim_camp_warn_ready),
            R.drawable.ic_preclim_key to v.s(R.string.preclim_camp_warn_unlock),
            R.drawable.ic_cluster_battery_charging to v.s(R.string.preclim_camp_warn_battery, c.minSoc),
            R.drawable.ic_dialog_warning to v.s(R.string.preclim_camp_warn_lights),
        ).forEach { (icone, texte) ->
            v.campRangees.addView(LinearLayout(v.themed).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, v.dp(7f), 0, v.dp(7f))
                addView(ImageView(v.themed).apply {
                    setImageResource(icone)
                    imageTintList = ColorStateList.valueOf(v.alerte)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(v.dp(24f), v.dp(24f)).apply { marginEnd = v.dp(14f) })
                addView(TextView(v.themed).apply {
                    text = texte
                    setTextColor(v.texte2)
                    textSize = 16f
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            })
        }
        v.racine.findViewById<View>(R.id.preclim_camp_warn_scroll).scrollTo(0, 0)
        v.avertCamping.visibility = View.VISIBLE
        AppLogger.i(TAG, "Pop-up — mode camping choisi, avertissement affiché")
    }

    /** « 45 s », « 2 min », « 10 min » : le délai avant activation. */
    private fun delai(v: Vues, secondes: Int): String =
        if (secondes >= 60) v.s(R.string.cluster_duration_min, secondes / 60) else "$secondes s"

    private operator fun <T> List<T>.component6(): T = this[5]

    /** Branche − et + d'une ligne ; maintenus, ils répètent le pas. */
    private fun pas(l: Ligne, f: (PreClimateRequest, Int) -> PreClimateRequest) {
        AppDialog.repeter(l.moins) { changer { f(it, -1) } }
        AppDialog.repeter(l.plus) { changer { f(it, 1) } }
    }

    private fun changer(f: (PreClimateRequest) -> PreClimateRequest) {
        val r = f(req ?: return)
        req = r
        r.camping?.let { camping = it }
        // Enregistré à chaque changement, et pas seulement à « Démarrer » : fermé sans démarrer, ou
        // démarrage refusé (pas en P), le pop-up rouvre quand même sur ces réglages.
        vues?.let { PreClimateSettings.saveRequest(it.loc, r) }
        peindre()
    }

    private fun peindre() {
        val v = vues ?: return
        val r = req ?: return
        val maintenant = r.mode == PreClimateMode.NOW
        val camp = PreClimatePlan.camping(r)
        // « Maintenant » ou « À une heure » : en pré-climatisation seulement (2026-12-14). Le chien, la
        // surveillance et le camping partent toujours tout de suite ; le camping a aussi ses propres durées.
        v.modes.visibility = if (camp || maintenant && (r.dog || r.surveillance)) View.GONE else View.VISIBLE
        v.blocMaintenant.visibility = if (maintenant && !camp) View.VISIBLE else View.GONE
        v.blocHeure.visibility = if (maintenant) View.GONE else View.VISIBLE
        v.campBloc.visibility = if (camp) View.VISIBLE else View.GONE
        v.campClim.visibility = if (camp) View.VISIBLE else View.GONE
        v.campTuile.visibility = if (camp || campingPossible(r)) View.VISIBLE else View.GONE
        peindreBascule(v, v.campTuile, camp, v.accent, v.accentDoux)
        if (camp) peindreCamping(v, r.camping!!)
        val max = PreClimatePlan.maxMinutes(r)
        v.puces.forEachIndexed { i, puce ->
            val on = PreClimatePlan.MAX_CHOICES[i] == max
            OverlayKit.fond(puce, if (on) v.accentDoux else v.bouton, if (on) v.accent else v.bordure,
                v.dp(if (on) 2f else 1f), v.dp(12f).toFloat())
            puce.setTextColor(if (on) v.texte else v.texte2)
            puce.alpha = if (r.dog && !on) ALPHA_GRISE else 1f
        }
        val mur = PreClimate.minuteDuJour()
        v.premier.valeur.text = heure(v, r.firstMinuteOfDay)
        v.duree.valeur.text = duree(v, r.runMin)
        v.cycles.valeur.text = r.runs.toString()
        v.pause.valeur.text = duree(v, r.pauseMin)
        val temp = r.camping?.takeIf { camp }?.tempC ?: r.tempC
        val ventil = r.camping?.takeIf { camp }?.fan ?: r.fan
        v.temp.valeur.text = celsius(v, temp)
        v.ventil.valeur.text = ventil.toString()
        v.crans.forEachIndexed { i, cran ->
            OverlayKit.fond(cran, if (v.clim.fanMin + i <= ventil) v.accent else v.bordure, rayon = v.dp(3f).toFloat())
        }
        v.actuels.text = if (camp) v.s(R.string.preclim_camp_kept) else v.s(R.string.preclim_current, resumeActuel(v))
        v.chien.visibility = if (maintenant) View.VISIBLE else View.GONE
        v.avertChien.visibility = if (maintenant && r.dog) View.VISIBLE else View.GONE
        peindreBascule(v, v.chien, r.dog, v.accent, v.accentDoux)

        // Surveillance (issue #180) : clim coupée à la place de ses réglages, titre et Démarrer en rouge.
        val surv = maintenant && r.surveillance
        v.surveillance.visibility = if (maintenant) View.VISIBLE else View.GONE
        peindreBascule(v, v.surveillance, surv, v.danger, v.dangerDoux)
        v.titre.text = v.s(when { surv -> R.string.preclim_surv; camp -> R.string.preclim_camp; maintenant && r.dog -> R.string.preclim_dog; else -> R.string.preclim_title })
        v.icone.setImageResource(when { surv -> R.drawable.ic_preclim_cctv; camp -> R.drawable.ic_preclim_tent; maintenant && r.dog -> R.drawable.ic_preclim_paw; else -> R.drawable.ic_hvac_ac })
        v.icone.imageTintList = ColorStateList.valueOf(if (surv) v.danger else v.accent)
        v.legendeMaintenant.text = v.s(if (surv) R.string.preclim_surv_caption else R.string.preclim_now_caption)
        v.arretsSurveillance.visibility = if (surv) View.VISIBLE else View.GONE
        v.arretsSurveillance.text = v.s(R.string.preclim_surv_stops, cfgs[KeeperMode.WATCH]?.minSoc ?: PreClimateSettings.minSoc(v.loc))
        val survClim = surv && cfgs[KeeperMode.WATCH]?.appliesClimate(KeeperMode.WATCH) == true
        listOf(v.ligneTemp, v.ligneVentil, v.barre).forEach { it.visibility = if (surv && !survClim) View.GONE else View.VISIBLE }
        v.actuels.visibility = if (surv) View.GONE else View.VISIBLE
        // Camping : six lignes de clim — sans titre, ni ligne « actuels », ni ventilation de la pré-climatisation.
        if (camp) listOf(v.ligneVentil, v.barre, v.legendeClim, v.actuels).forEach { it.visibility = View.GONE }
        else v.legendeClim.visibility = View.VISIBLE
        v.panneauSurveillance.visibility = if (surv) View.VISIBLE else View.GONE
        peindreCamera(v, surv)
        peindreModes(v, r, camp, surv)
        if (surv && !survPossible) {
            // Aucune appli dashcam : la surveillance ne peut pas démarrer (2026-11-08).
            OverlayKit.fond(v.demarrer, v.bouton, v.bordure, v.dp(1f), v.dp(12f).toFloat())
            v.demarrer.setTextColor(v.texte2)
            v.demarrer.alpha = ALPHA_GRISE
        } else {
            // Bleu dans tous les modes (2026-12-18), surveillance comprise. Peint sur place, pas par
            // setBackgroundResource : la vue porte déjà cette ressource, Android ignorait l'appel et le
            // bouton restait rouge (ou gris) en revenant d'une surveillance.
            OverlayKit.fond(v.demarrer, v.accent, rayon = v.dp(12f).toFloat())
            v.demarrer.setTextColor(v.surAccent)
        }
        if (!(surv && !survPossible)) v.demarrer.alpha = 1f
        v.plan.text = when {
            survClim -> v.s(R.string.preclim_plan_surv_on, celsius(v, temp), heure(v, (mur + max).roundToInt()))
            surv -> v.s(R.string.preclim_plan_surv, heure(v, (mur + max).roundToInt()))
            maintenant && r.dog -> v.s(R.string.preclim_plan_dog, heure(v, (mur + max).roundToInt()))
            camp -> r.camping!!.let { v.s(R.string.preclim_plan_camp, delai(v, it.delayS), it.minSoc) }
            maintenant -> v.s(R.string.preclim_plan_now, heure(v, (mur + max).roundToInt()))
            else -> {
                val cycles = PreClimatePlan.wallTimes(r, mur)
                val debuts = cycles.joinToString(" · ") { heure(v, it.first) }
                val premiers = if (PreClimatePlan.isTomorrow(r.firstMinuteOfDay, mur)) v.s(R.string.preclim_tomorrow, debuts) else debuts
                v.s(R.string.preclim_plan_at, premiers, heure(v, cycles.last().second))
            }
        }
    }

    /**
     * Surveillance et appli caméra (2026-11-08). Appli pilotable et enregistrement auto : une
     * ligne sous « Clim coupée » (point rouge, place sur la clé). Sinon un avertissement dans la
     * colonne de droite, à la place du texte « 0,2 kW » (proposition 1, 2026-11-08 — le bandeau
     * pleine largeur faisait déborder la carte de l'écran) : orange quand l'enregistrement se lance
     * à la main, rouge sans appli — Démarrer est alors grisé.
     */
    private fun peindreCamera(v: Vues, surv: Boolean) {
        val pilotable = camera as? DashcamApp.Detection.Pilotable
        val auto = cfgs[KeeperMode.WATCH]?.record == true
        val filmera = surv && pilotable != null && auto
        v.cameraSurveillance.visibility = if (filmera) View.VISIBLE else View.GONE
        if (filmera && pilotable != null) {
            val texte = SpannableStringBuilder("●  ")
            texte.setSpan(ForegroundColorSpan(v.danger), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            texte.append(v.s(R.string.preclim_surv_cam_on, pilotable.nom))
            DashcamUi.popup(v.loc, cleUsb)?.let { cle ->
                texte.append(" · ")
                val debut = texte.length
                texte.append(cle.texte)
                if (cle.niveau == DashcamUi.Niveau.ALERTE)
                    texte.setSpan(ForegroundColorSpan(v.alerte), debut, texte.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            v.cameraSurveillance.text = texte
            v.cameraSurveillance.setTextColor(v.texte)
        }

        val c = camera
        val bandeau: Triple<String, String, Boolean>? = when {
            !surv || filmera -> null
            pilotable != null -> Triple(v.s(R.string.preclim_surv_ban_off_title),
                v.s(R.string.preclim_surv_ban_off_text, pilotable.nom), false)
            c is DashcamApp.Detection.Ancienne && c.aMettreAJour -> Triple(v.s(R.string.preclim_surv_ban_old_title, c.nom),
                v.s(R.string.preclim_surv_ban_old_text), false)
            c is DashcamApp.Detection.Ancienne -> Triple(v.s(R.string.preclim_surv_ban_incompat_title, c.nom),
                v.s(R.string.preclim_surv_ban_incompat_text), false)
            // Permise sans caméra (2026-11-13) : rappel orange à chaque lancement, Démarrer actif.
            sansCamera -> Triple(v.s(R.string.preclim_cam_nocam_warn_title), v.s(R.string.preclim_surv_ban_novideo_text), false)
            else -> Triple(v.s(R.string.preclim_surv_ban_none_title), v.s(R.string.preclim_surv_ban_none_text), true)
        }
        val visible = bandeau != null
        if (bandeau != null) {
            val (vif, doux) = if (bandeau.third) v.danger to v.dangerDoux else v.alerte to v.alerteDoux
            v.bandeauTitre.text = bandeau.first
            v.bandeauTexte.text = bandeau.second
            OverlayKit.fond(v.bandeauCamera, doux, vif, v.dp(1f), v.dp(12f).toFloat())
            v.bandeauIcone.setImageResource(if (bandeau.third) R.drawable.ic_preclim_cctv else R.drawable.ic_dialog_warning)
            v.bandeauIcone.imageTintList = ColorStateList.valueOf(vif)
        }
        v.bandeauCamera.visibility = if (visible) View.VISIBLE else View.GONE
        // En « Avancés », la caméra rejoint les réglages de la surveillance à gauche, et la droite parle de
        // la clim seule ; sinon la ligne du bas dit déjà « clim coupée · écran allumé » : le texte
        // « 0,2 kW » cède sa place au bandeau.
        val cfg = cfgs[KeeperMode.WATCH]
        val avance = surv && cfg?.advanced == true
        val climAllumee = surv && cfg?.appliesClimate(KeeperMode.WATCH) == true
        placerCamera(v, aGauche = avance)
        v.survMarche.visibility = if (avance) View.VISIBLE else View.GONE
        v.iconeClimCoupee.visibility = if (climAllumee) View.GONE else View.VISIBLE
        v.titreClimCoupee.visibility = if (avance) View.GONE else View.VISIBLE
        v.texteClimCoupee.visibility = if (climAllumee || visible && !avance) View.GONE else View.VISIBLE
    }

    /** La ligne et l'avertissement caméra, dans la colonne de gauche ou à leur place d'origine, à droite. */
    private fun placerCamera(v: Vues, aGauche: Boolean) {
        val cible = if (aGauche) v.placeCamera else v.panneauSurveillance
        if (v.bandeauCamera.parent === cible) return
        listOf(v.bandeauCamera, v.cameraSurveillance).forEach { (it.parent as android.view.ViewGroup).removeView(it) }
        if (aGauche) {
            cible.addView(v.bandeauCamera)
            cible.addView(v.cameraSurveillance)
        } else {
            cible.addView(v.bandeauCamera, cible.indexOfChild(v.texteClimCoupee))
            cible.addView(v.cameraSurveillance, cible.indexOfChild(v.texteClimCoupee) + 1)
        }
    }

    /**
     * « Avancés » (2026-12-09) : l'interrupteur du mode montré, ses lignes, et ce qu'elles cachent — la
     * ventilation manuelle quand la clim avancée est en AUTO, les lignes moins utilisées du camping.
     */
    private fun peindreModes(v: Vues, r: PreClimateRequest, camp: Boolean, surv: Boolean) {
        val m = modeDe(r)
        if (lignesDe != m) {
            construireAvance(v, m)
            lignesDe = m
        }
        val cfg = cfgs[m]
        val avance = if (camp) campAvance else cfg?.advanced == true
        peindreBascule(v, v.avance, avance, v.accent, v.accentDoux)
        v.advProg.visibility = if (!camp && avance) View.VISIBLE else View.GONE
        val climAvancee = !camp && cfg?.appliesClimate(m) == true
        v.advClim.visibility = if (climAvancee) View.VISIBLE else View.GONE
        v.advSurv.visibility = if (surv && avance) View.VISIBLE else View.GONE
        if (climAvancee && cfg?.climate?.auto == true) listOf(v.ligneVentil, v.barre).forEach { it.visibility = View.GONE }
        v.campAvancees.forEach { it.visibility = if (campAvance) View.VISIBLE else View.GONE }
        if (cfg != null && !camp) peindreAvance(v, m, cfg)
    }

    /** Valeurs du camping : délai, seuil, puces du message ; la ligne vidéo seulement si l'appli caméra filme d'office. */
    private fun peindreCamping(v: Vues, c: CampingConfig) {
        v.campDelai?.valeur?.text = delai(v, c.delayS)
        v.campDelai?.moins?.alpha = if (c.delayS == CampingPlan.DELAYS_S.first()) ALPHA_GRISE else 1f
        v.campDelai?.plus?.alpha = if (c.delayS == CampingPlan.DELAYS_S.last()) ALPHA_GRISE else 1f
        v.campBatterie?.valeur?.text = v.s(R.string.preclim_value_percent, c.minSoc)
        v.campBatterie?.moins?.alpha = if (c.minSoc <= CampingPlan.SOC_MIN) ALPHA_GRISE else 1f
        v.campBatterie?.plus?.alpha = if (c.minSoc >= CampingPlan.SOC_MAX) ALPHA_GRISE else 1f
        // Vidéo (2026-11-24) : la ligne dès que l'appli caméra se pilote ; seul son Oui / Non compte
        // (l'interrupteur de la page Garde-voiture ne vaut que pour la surveillance).
        v.campVideo?.visibility = if (camera.pilotable) View.VISIBLE else View.GONE
        // Clim : ventilation en manuel, débit en AUTO (si la voiture l'expose) ; sens de l'air grisé
        // quand AUTO le laisse à la voiture (« Ce que règle AUTO »).
        v.campVentil?.visibility = if (c.auto) View.GONE else View.VISIBLE
        v.campLigneVentil?.valeur?.text = c.fan.toString()
        v.campDebit?.visibility = if (c.auto && v.clim.autoVolOk) View.VISIBLE else View.GONE
        val airVoiture = c.auto && com.mg4.control.util.ClimateAutoScope.carSetsAir(v.loc)
        v.campAir?.alpha = if (airVoiture) ALPHA_GRISE else 1f
        v.campBoutonsAir.forEach { (bit, b) ->
            val on = c.airMask and bit != 0
            b.isEnabled = !airVoiture
            OverlayKit.fond(b, if (on) v.accentDoux else v.bouton, if (on) v.accent else v.bordure,
                v.dp(if (on) 2f else 1f), v.dp(12f).toFloat())
            b.compoundDrawables[0]?.setTint(if (on) v.texte else v.texte2)
        }
        listOf(v.puceAc to c.ac, v.puceEco to c.eco,
            v.puceDegivrage to (c.airMask and com.mg4.control.model.AirFlow.REAR_DEFROST != 0)).forEach { (puce, on) ->
            puce ?: return@forEach
            OverlayKit.fond(puce, if (on) v.accentDoux else v.bouton, if (on) v.accent else v.bordure,
                v.dp(if (on) 2f else 1f), v.dp(19f).toFloat())
            puce.setTextColor(if (on) v.texte else v.texte2)
        }
        // « Surveillance vidéo active » toujours au choix (2026-11-25) : une dashcam que MG4Control ne
        // pilote pas peut filmer seule en READY — le message reste utile sans vidéo lancée par nous.
        listOf(v.puceCamera to c.msgCamera, v.puceEcall to c.msgEcall).forEach { (puce, on) ->
            puce ?: return@forEach
            OverlayKit.fond(puce, if (on) v.accentDoux else v.bouton, if (on) v.accent else v.bordure,
                v.dp(if (on) 2f else 1f), v.dp(19f).toFloat())
            puce.setTextColor(if (on) v.texte else v.texte2)
        }
    }

    /** Bouton à bascule du bas (mode chien, surveillance, camping) : cerclé de [vif] quand il est choisi. */
    private fun peindreBascule(v: Vues, t: TextView, choisi: Boolean, vif: Int, doux: Int) {
        OverlayKit.fond(t, if (choisi) doux else v.bouton, if (choisi) vif else v.bordure,
            v.dp(if (choisi) 2f else 1f), v.dp(12f).toFloat())
        t.setTextColor(if (choisi) vif else v.texte2)
        t.compoundDrawableTintList = ColorStateList.valueOf(if (choisi) vif else v.texte2)
    }

    /** Consigne en « 21 °C », ou LO / HI aux bornes de la clim (issue #325). */
    private fun celsius(v: Vues, t: Int): String =
        com.mg4.control.model.ClimateTemp.texte(t, v.clim.tempMin..v.clim.tempMax) { v.s(R.string.preclim_value_celsius, it) }

    /** « 21 °C · ventilation 4 · A/C » de la clim telle qu'elle est maintenant. */
    private fun resumeActuel(v: Vues): String {
        val c = v.clim
        val temp = c.temp?.let { celsius(v, it) } ?: "–"
        val ventil = if (c.auto) v.s(R.string.clim_auto).uppercase(v.loc.resources.configuration.locales[0]) else c.fan?.toString() ?: "–"
        return v.s(if (c.ac == true) R.string.preclim_summary_ac else R.string.preclim_summary, temp, ventil)
    }

    /**
     * « Démarrer ». Rappel activé : il passe avant le décompte, mais seulement si le départ est
     * possible — pas en P, le refus vient tout de suite, sans faire lire le rappel pour rien.
     */
    private fun demarrer(app: Context) {
        val r0 = req ?: return
        if (demarrage) return
        if (r0.mode == PreClimateMode.NOW && r0.surveillance && !survPossible) {
            AppLogger.i(TAG, "Pop-up — Démarrer ignoré : surveillance sans appli dashcam")
            return
        }
        AppLogger.i(TAG, "Pop-up — Démarrer")
        if (!PreClimateSettings.unlockReminder(app)) { lancer(app); return }
        demarrage = true
        lecture.execute {
            val enP = runCatching { MG4Hardware.isVehicleInPark() }.getOrNull() == true
            handler.post {
                demarrage = false
                val v = vues ?: return@post
                if (enP) montrerRappel(v)
                else {
                    AppLogger.w(TAG, "refusée avant le rappel : levier pas confirmé en P")
                    Toast.makeText(app, v.s(R.string.preclim_need_park), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** OK ou « Ne plus me rappeler » : le départ, le rappel restant affiché jusqu'au décompte. */
    private fun partir(app: Context, bouton: String) {
        AppLogger.i(TAG, "Rappel avant le départ — $bouton")
        lancer(app)
    }

    private fun lancer(app: Context) {
        val r = req ?: return
        if (demarrage) return
        demarrage = true
        PreClimate.demarrer(app, r,
            surRefus = { texte ->
                demarrage = false
                cacherRappel("départ refusé")
                vues?.let { Toast.makeText(app, it.s(texte), Toast.LENGTH_LONG).show() }
            },
            surDepart = { fermer("démarrage") })
    }

    /** Rappel avant le départ, par-dessus la carte. */
    private fun montrerRappel(v: Vues) {
        v.racine.findViewById<View>(R.id.preclim_unlock_scroll).scrollTo(0, 0)
        v.rappel.visibility = View.VISIBLE
        AppLogger.i(TAG, "Rappel avant le départ affiché")
    }

    /** Retour au réglage. */
    private fun cacherRappel(raison: String) {
        val v = vues ?: return
        if (v.rappel.visibility != View.VISIBLE) return
        v.rappel.visibility = View.GONE
        AppLogger.i(TAG, "Rappel avant le départ fermé ($raison)")
    }

    // ── Mise en forme ────────────────────────────────────────────────────────

    /** Heure murale [minuteDuJour] au format de la voiture (24 h ou 12 h). */
    private fun heure(v: Vues, minuteDuJour: Int): String {
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, Math.floorMod(minuteDuJour, 1440) / 60)
            set(Calendar.MINUTE, Math.floorMod(minuteDuJour, 1440) % 60)
        }
        return DateFormat.getTimeFormat(v.loc).format(c.time)
    }

    private fun duree(v: Vues, minutes: Int): String =
        if (minutes >= 60) v.s(R.string.cluster_duration_hm, minutes / 60, minutes % 60)
        else v.s(R.string.cluster_duration_min, minutes)
}
