package com.mg4.control.service

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.mg4.control.R
import com.mg4.control.debug.AppLogger
import com.mg4.control.hardware.MG4Hardware
import com.mg4.control.model.DashcamEventReport
import com.mg4.control.model.DashcamEventType
import com.mg4.control.model.DashcamEvents
import com.mg4.control.model.KeeperEnergy
import com.mg4.control.model.KeeperKind
import com.mg4.control.model.KeeperSessionEnergy
import com.mg4.control.model.PreClimateEnd
import com.mg4.control.ui.widget.KeeperEventIconView
import java.util.Calendar
import kotlin.math.roundToInt

/**
 * « Pendant votre absence » / « Pendant la nuit » (2026-12-03, sa demande) : à la fin d'une surveillance
 * ou d'une nuit de camping qui a filmé, s'il y a eu au moins un événement caméra, la liste détaillée —
 * type, côté ou force, distance, heure, vidéo pleine cadence. Ne se ferme pas seule (la fin peut
 * survenir en l'absence du conducteur) ; jamais en roulant : elle attend l'arrêt. Fil principal.
 */
object KeeperEventsPopup {

    private const val TAG = DashcamRemote.TAG
    private const val LARGEUR_DP = 760f
    private const val HAUTEUR_DP = 470f
    /** Carte sans événement : la consommation seule. */
    private const val LARGEUR_SEULE_DP = 470f
    private const val MARGE_FENETRE_DP = 12f
    /** Relecture de la vitesse tant que la voiture roule. */
    private const val ATTENTE_MS = 3_000L

    private val handler = Handler(Looper.getMainLooper())
    private var vue: View? = null
    private var gestionnaire: WindowManager? = null
    private var enAttente: Runnable? = null

    fun isShowing(): Boolean = vue != null

    /**
     * Fin du Garde-voiture ([fin]) : le bilan des événements de la séance, s'il y en a. Appelable de
     * n'importe quel fil ; le bilan est pris sur le fil principal, où vivent les événements.
     */
    fun apresSeance(
        context: Context, camping: Boolean, startMinute: Int, endMinute: Int, fin: PreClimateEnd,
        kind: KeeperKind = if (camping) KeeperKind.CAMPING else KeeperKind.SURVEILLANCE,
        energy: KeeperSessionEnergy? = null,
        /** L'application caméra a filmé : ses événements comptent. Sinon, ceux d'une séance d'avant restent de côté. */
        filmed: Boolean = true,
    ) {
        val app = context.applicationContext
        handler.post {
            val camera = DashcamRemote.bilan(camping, startMinute, endMinute, fin)
            val r = if (filmed) camera.copy(kind = kind, energy = energy)
                else camera.copy(count = 0, events = emptyList(), kind = kind, energy = energy)
            if (!DashcamEventReport.shows(fin, r.count, r.energy)) return@post
            AppLogger.i(TAG, "bilan : ${r.count} événement(s), ${r.energy?.let { "${it.kwh} kWh, ${it.avgW} W" } ?: "sans mesure"}, " +
                "${r.kind}, fin $fin")
            montrer(app, r)
        }
    }

    private fun montrer(app: Context, r: DashcamEventReport) {
        enAttente?.let { handler.removeCallbacks(it) }
        val essai = object : Runnable {
            override fun run() {
                val vitesse = runCatching { MG4Hardware.getVehicleSpeedKmh() }.getOrNull()
                if (DashcamEventReport.mustWait(vitesse)) {
                    handler.postDelayed(this, ATTENTE_MS)
                    return
                }
                enAttente = null
                ouvrir(app, r)
            }
        }
        enAttente = essai
        essai.run()
    }

    private fun ouvrir(app: Context, r: DashcamEventReport) {
        fermer("nouveau bilan")
        val c = OverlayKit.contextes(app, LARGEUR_DP, HAUTEUR_DP)
        val (racine, v) = try {
            preparer(c.themed, c.localized).also { (gonflee, vues) ->
                peindre(vues, r)
                OverlayKit.tenirDansLaFenetre(gonflee, (MARGE_FENETRE_DP * c.mesures.density).roundToInt(), "Bilan des événements")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "bilan non affiché — mise en page : ${e.javaClass.simpleName} ${e.message}")
            return
        }
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.CENTER }
        try {
            wm.addView(racine, params)
        } catch (e: Exception) {
            AppLogger.e(TAG, "bilan non affiché — fenêtre : ${e.javaClass.simpleName} ${e.message}")
            return
        }
        vue = racine
        gestionnaire = wm
        brancher(v, app, r)
    }

    internal fun brancher(v: Vues, app: Context, r: DashcamEventReport) {
        v.fermer.setOnClickListener { fermer("bouton de fermeture") }
        v.ok.setOnClickListener { fermer("OK") }
        v.racine.findViewById<View>(R.id.keeper_events_backdrop).setOnClickListener { fermer("toucher hors de la carte") }
        v.ouvrir.setOnClickListener {
            val paquet = r.appPackage
            val lancement = paquet?.let { app.packageManager.getLaunchIntentForPackage(it) }
            if (lancement == null) {
                AppLogger.w(TAG, "bilan : application caméra ${paquet ?: "?"} introuvable")
            } else {
                runCatching { app.startActivity(lancement.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { AppLogger.w(TAG, "bilan : ouverture de $paquet impossible : ${it.message}") }
            }
            fermer("ouverture de l'application caméra")
        }
    }

    /** Ferme la fenêtre si elle est ouverte. */
    fun fermer(raison: String) {
        val v = vue ?: return
        runCatching { gestionnaire?.removeView(v) }
        vue = null
        gestionnaire = null
        AppLogger.i(TAG, "bilan fermé ($raison)")
    }

    // ── Vues ──────────────────────────────────────────────────────────────────

    internal class Vues(val racine: View, val loc: Context) {
        val themed: Context = racine.context
        val pastilleTitre: View = racine.findViewById(R.id.keeper_events_badge)
        val icone: ImageView = racine.findViewById(R.id.keeper_events_icon)
        val titre: TextView = racine.findViewById(R.id.keeper_events_title)
        val sousTitre: TextView = racine.findViewById(R.id.keeper_events_subtitle)
        val fermer: ImageView = racine.findViewById(R.id.keeper_events_close)
        val compte: com.mg4.control.ui.FlowRow = com.mg4.control.ui.FlowRow(themed).also {
            racine.findViewById<android.widget.FrameLayout>(R.id.keeper_events_chips_box).addView(it)
        }
        val carte: View = racine.findViewById(R.id.keeper_events_card)
        val corps: View = racine.findViewById(R.id.keeper_summary_body)
        val colonneEvenements: View = racine.findViewById(R.id.keeper_events_column)
        val colonneEnergie: View = racine.findViewById(R.id.keeper_energy_column)
        val kwh: View = racine.findViewById(R.id.keeper_energy_kwh)
        val moyenne: View = racine.findViewById(R.id.keeper_energy_avg)
        val batterie: View = racine.findViewById(R.id.keeper_energy_soc)
        val duree: View = racine.findViewById(R.id.keeper_energy_time)
        val accent = themed.getColor(R.color.dash_accent)
        val accentDoux = themed.getColor(R.color.dash_accent_dim)
        val fondValeur = themed.getColor(R.color.dash_btn)
        val liste: LinearLayout = racine.findViewById(R.id.keeper_events_list)
        val ouvrir: TextView = racine.findViewById(R.id.keeper_events_open)
        val ok: TextView = racine.findViewById(R.id.keeper_events_ok)
        val danger = themed.getColor(R.color.dash_danger)
        val dangerDoux = themed.getColor(R.color.dash_danger_dim)
        val personne = themed.getColor(R.color.keeper_event_person)
        val mouvement = themed.getColor(R.color.keeper_event_motion)
        val texte = themed.getColor(R.color.text_primary)
        val texte2 = themed.getColor(R.color.text_secondary)
        val bordure = themed.getColor(R.color.dash_border)
        val bouton = themed.getColor(R.color.dash_btn)
        fun dp(x: Float) = OverlayKit.dp(themed, x)
        fun s(id: Int, vararg a: Any): String = if (a.isEmpty()) loc.getString(id) else loc.getString(id, *a)
        fun q(id: Int, n: Int): String = loc.resources.getQuantityString(id, n, n)
    }

    /** Gonfle la fenêtre sans la poser à l'écran. Séparé pour les tests. */
    internal fun preparer(themed: Context, localized: Context): Pair<View, Vues> {
        val racine = LayoutInflater.from(themed).inflate(R.layout.overlay_keeper_events, null)
        return racine to Vues(racine, localized)
    }

    internal fun peindre(v: Vues, r: DashcamEventReport) {
        val evenements = r.count > 0
        // En-tête : celui des événements s'il y en a ; sinon le programme terminé, en bleu.
        OverlayKit.fond(v.pastilleTitre, if (evenements) v.dangerDoux else v.accentDoux, rayon = v.dp(20f).toFloat())
        v.icone.imageTintList = ColorStateList.valueOf(if (evenements) v.danger else v.accent)
        v.icone.setImageResource(if (evenements) R.drawable.ic_preclim_cctv else when (r.kind) {
            KeeperKind.DOG -> R.drawable.ic_preclim_paw
            KeeperKind.CAMPING -> R.drawable.ic_preclim_tent
            KeeperKind.SURVEILLANCE -> R.drawable.ic_preclim_cctv
            KeeperKind.PRECLIM -> R.drawable.ic_sym_bolt
        })
        if (evenements) {
            v.titre.text = v.s(if (r.camping) R.string.keeper_events_title_night else R.string.keeper_events_title_away)
            v.sousTitre.text = v.s(R.string.keeper_events_subtitle, v.s(if (r.camping) R.string.preclim_camp else R.string.preclim_surv),
                heure(v, r.startMinute), heure(v, r.endMinute), v.s(when (r.end) {
                    PreClimateEnd.UNLOCKED -> R.string.keeper_events_end_unlocked
                    PreClimateEnd.STOPPED -> R.string.keeper_events_end_stopped
                    PreClimateEnd.BATTERY -> R.string.keeper_events_end_battery
                    PreClimateEnd.DRIVING -> R.string.keeper_events_end_driving
                    else -> R.string.keeper_events_end_done
                }))
        } else {
            v.titre.text = v.s(when (r.kind) {
                KeeperKind.PRECLIM -> R.string.keeper_summary_title_preclim
                KeeperKind.DOG -> R.string.keeper_summary_title_dog
                KeeperKind.SURVEILLANCE -> R.string.keeper_summary_title_surv
                KeeperKind.CAMPING -> R.string.keeper_summary_title_camp
            })
            v.sousTitre.text = v.s(R.string.keeper_summary_subtitle, heure(v, r.startMinute), heure(v, r.endMinute), v.s(when (r.end) {
                PreClimateEnd.UNLOCKED -> R.string.keeper_summary_end_unlocked
                PreClimateEnd.STOPPED -> R.string.keeper_summary_end_stopped
                PreClimateEnd.BATTERY -> R.string.keeper_events_end_battery
                PreClimateEnd.DRIVING -> R.string.keeper_events_end_driving
                else -> R.string.keeper_events_end_done
            }))
        }
        peindreEnergie(v, r.energy)
        // Sans événement : la consommation seule, dans une carte plus étroite à sa hauteur.
        v.colonneEvenements.visibility = if (evenements) View.VISIBLE else View.GONE
        v.carte.layoutParams = v.carte.layoutParams.apply {
            width = v.dp(if (evenements) LARGEUR_DP else LARGEUR_SEULE_DP)
            height = if (evenements) v.dp(HAUTEUR_DP) else android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        }
        (v.corps.layoutParams as LinearLayout.LayoutParams).apply {
            height = if (evenements) 0 else LinearLayout.LayoutParams.WRAP_CONTENT
            weight = if (evenements) 1f else 0f
        }
        (v.colonneEnergie.layoutParams as LinearLayout.LayoutParams).marginStart = if (evenements) v.dp(16f) else 0
        // Compte par famille, sans les familles absentes.
        v.compte.removeAllViews()
        listOf(Triple(r.impacts, R.plurals.keeper_events_chip_impact, v.danger),
            Triple(r.persons, R.plurals.keeper_events_chip_person, v.personne),
            Triple(r.motions, R.plurals.keeper_events_chip_motion, v.mouvement)).filter { it.first > 0 }.forEach { (n, id, couleur) ->
            v.compte.addView(TextView(v.themed).apply {
                text = v.q(id, n)
                setTextColor(v.texte)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                maxLines = 1
                setPadding(v.dp(12f), v.dp(5f), v.dp(12f), v.dp(5f))
                OverlayKit.fond(this, ColorUtils.setAlphaComponent(couleur, 0x40), couleur, v.dp(1f), v.dp(16f).toFloat())
            }, android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        // La liste, du plus récent au plus ancien.
        v.liste.removeAllViews()
        OverlayKit.fond(v.liste, android.graphics.Color.TRANSPARENT, v.bordure, v.dp(1f), v.dp(12f).toFloat())
        r.events.forEachIndexed { i, dernier ->
            if (i > 0) v.liste.addView(trait(v))
            v.liste.addView(ligne(v, dernier))
        }
        if (r.hidden > 0) {
            v.liste.addView(trait(v))
            v.liste.addView(TextView(v.themed).apply {
                text = v.q(R.plurals.keeper_events_more, r.hidden)
                setTextColor(v.texte2)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(v.dp(14f), v.dp(10f), v.dp(14f), v.dp(10f))
            })
        }
        val nomAppli = r.appName?.takeIf { it.isNotBlank() }
        v.ouvrir.text = if (nomAppli != null) v.s(R.string.keeper_events_open, nomAppli) else v.s(R.string.keeper_events_open_camera)
        v.ouvrir.visibility = if (r.appPackage != null && r.count > 0) View.VISIBLE else View.GONE
        // Seul, OK prend toute la largeur, aligné sur le reste de la carte.
        (v.ok.layoutParams as LinearLayout.LayoutParams).marginStart = if (v.ouvrir.visibility == View.VISIBLE) v.dp(6f) else 0
        OverlayKit.fond(v.ouvrir, v.bouton, v.bordure, v.dp(1f), v.dp(14f).toFloat())
    }

    /** La consommation du programme : énergie, moyenne, batterie au début et à la fin, durée ; absente sans mesure. */
    private fun peindreEnergie(v: Vues, e: KeeperSessionEnergy?) {
        v.colonneEnergie.visibility = if (e == null) View.GONE else View.VISIBLE
        if (e == null) return
        val nombres = java.text.NumberFormat.getIntegerInstance(v.loc.resources.configuration.locales[0])
        // [detail] : la petite ligne sous la valeur. [reserver] : sans détail, garder sa place, pour que la case
        // voisine d'une case détaillée (la durée, à côté de la batterie) aligne sa valeur sur elle.
        fun valeur(case: View, libelle: Int, texte: String, detail: String? = null, reserver: Boolean = false) {
            case.findViewById<TextView>(R.id.keeper_kpi_label).text = v.s(libelle)
            case.findViewById<TextView>(R.id.keeper_kpi_value).text = texte
            case.findViewById<TextView>(R.id.keeper_kpi_sub).apply {
                text = detail ?: " "
                visibility = when { detail != null -> View.VISIBLE; reserver -> View.INVISIBLE; else -> View.GONE }
            }
            OverlayKit.fond(case, v.fondValeur, rayon = v.dp(12f).toFloat())
        }
        val langue = v.loc.resources.configuration.locales[0]
        valeur(v.kwh, R.string.keeper_summary_energy, KeeperEnergy.kwhText(e.kwh, v.loc.resources.configuration.locales[0]))
        valeur(v.moyenne, R.string.keeper_summary_average, nombres.format(e.avgW) + " W")
        // Variante B (2026-12-04) : la baisse en grand, le début et la fin dessous, une décimale.
        val debut = e.socStart
        val fin = e.socEnd
        if (debut != null && fin != null) {
            valeur(v.batterie, R.string.keeper_summary_battery,
                v.s(R.string.keeper_summary_soc_delta, KeeperEnergy.socDeltaText(debut, fin, langue)),
                v.s(R.string.keeper_summary_soc, KeeperEnergy.socText(debut, langue), KeeperEnergy.socText(fin, langue)))
        } else {
            valeur(v.batterie, R.string.keeper_summary_battery, "–")
        }
        // Une rangée sur deux lignes de détail : la durée réserve aussi la sienne.
        valeur(v.duree, R.string.keeper_summary_duration,
            if (e.minutes >= 60) v.s(R.string.cluster_duration_hm, e.minutes / 60, e.minutes % 60) else v.s(R.string.cluster_duration_min, e.minutes),
            reserver = v.batterie.findViewById<View>(R.id.keeper_kpi_sub).visibility == View.VISIBLE)
    }

    private fun trait(v: Vues) = View(v.themed).apply {
        setBackgroundColor(v.bordure)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, v.dp(1f))
    }

    private fun ligne(v: Vues, d: com.mg4.control.model.DashcamEventBoard.Last): View {
        val e = d.event
        val couleur = when (e.type) {
            DashcamEventType.IMPACT -> v.danger
            DashcamEventType.PERSON -> v.personne
            else -> v.mouvement
        }
        return LinearLayout(v.themed).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(v.dp(12f), v.dp(9f), v.dp(14f), v.dp(9f))
            addView(KeeperEventIconView(v.themed).apply {
                this.couleur = couleur
                cote = e.side
                carrosserie = v.themed.getColor(R.color.tyre_car_body)
                contour = v.themed.getColor(R.color.tyre_car_outline)
            },
                LinearLayout.LayoutParams(v.dp(16f), v.dp(30f)).apply { marginEnd = v.dp(14f) })
            addView(LinearLayout(v.themed).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(v.themed).apply {
                    text = SpannableStringBuilder("●  ").apply {
                        setSpan(ForegroundColorSpan(couleur), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        append(DashcamEvents.label(e, { motEvenement(v, it) }, { v.s(R.string.keeper_event_distance, it) }, null))
                    }
                    setTextColor(v.texte)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    tag = "evenement"
                })
                if (e.fullRateS > 0) addView(TextView(v.themed).apply {
                    text = v.s(R.string.keeper_events_full_rate, e.fullRateS)
                    setTextColor(v.texte2)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(v.themed).apply {
                text = heure(v, d.minuteOfDay)
                setTextColor(v.texte)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                maxLines = 1
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = v.dp(12f) })
        }
    }

    private fun motEvenement(v: Vues, cle: String): String = v.s(when (cle) {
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

    private fun heure(v: Vues, minuteDuJour: Int): String {
        val m = Math.floorMod(minuteDuJour, 1440)
        val c = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, m / 60); set(Calendar.MINUTE, m % 60) }
        return DateFormat.getTimeFormat(v.loc).format(c.time)
    }
}
