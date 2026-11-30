package com.mg4.control.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.mg4.control.R
import com.mg4.control.model.KeeperFraming
import com.mg4.control.model.KeeperImages
import com.mg4.control.model.KeeperMode
import com.mg4.control.model.PreClimateTrend
import com.mg4.control.service.OverlayKit
import com.mg4.control.ui.widget.KeeperAirView

/**
 * Ce que partagent l'écran du Garde-voiture ([PreClimateActivity]) et l'aperçu du cadrage
 * ([KeeperFramingDialog]) : la même photo, le même titre.
 */
internal object KeeperScene {

    /** Colonne des textes (preclim_scene.xml). */
    const val LARGEUR_TEXTE_DP = 640f
    private const val REDUCTION_MIN = 0.75f
    private const val BORD_DP = 20f
    private const val BORD_CAMP_DP = 14f
    const val CAMERA_DP = 52f

    /** L'écran entier, dans le repère de la mise en page : 1920 × 720 px à l'échelle de la voiture. */
    const val ECRAN_L_DP = 1347f
    const val ECRAN_H_DP = 505f

    fun imageOrigine(m: KeeperMode): Int = when (m) {
        KeeperMode.WARM -> R.drawable.keeper_warm
        KeeperMode.DOG -> R.drawable.keeper_dog
        KeeperMode.WATCH -> R.drawable.keeper_watch
        KeeperMode.CAMP -> R.drawable.keeper_camp
    }

    fun nom(m: KeeperMode): Int = when (m) {
        KeeperMode.WARM -> R.string.preclim_title
        KeeperMode.DOG -> R.string.preclim_dog
        KeeperMode.WATCH -> R.string.preclim_surv
        KeeperMode.CAMP -> R.string.preclim_camp
    }

    /** Une image importée, en pixels : sa densité ne doit pas la redimensionner. */
    fun drawable(ctx: Context, b: Bitmap): Drawable {
        b.density = Bitmap.DENSITY_NONE
        return BitmapDrawable(ctx.resources, b)
    }

    /** Pose l'image importée de [vue] selon son cadrage. Sans effet tant que la vue n'a pas sa taille. */
    fun placer(vue: ImageView, c: KeeperFraming) {
        val d = vue.drawable ?: return
        assombrir(vue, c.dim)
        if (vue.width == 0 || vue.height == 0 || d.intrinsicWidth <= 0 || d.intrinsicHeight <= 0) return
        val p = KeeperImages.place(d.intrinsicWidth, d.intrinsicHeight, vue.width, vue.height, c)
        vue.scaleType = ImageView.ScaleType.MATRIX
        vue.imageMatrix = Matrix().apply { setScale(p.k, p.k); postTranslate(p.dx, p.dy) }
    }

    fun assombrir(vue: ImageView, pct: Int) =
        if (pct <= 0) vue.clearColorFilter() else vue.setColorFilter(Color.argb(255 * pct / 100, 0, 0, 0), PorterDuff.Mode.SRC_ATOP)

    fun pictogramme(ctx: Context, id: Int, couleur: Int, coteDp: Float): Drawable? = ctx.getDrawable(id)?.mutate()?.apply {
        setTint(couleur)
        setBounds(0, 0, OverlayKit.dp(ctx, coteDp), OverlayKit.dp(ctx, coteDp))
    }

    /** Camping : quatre boutons, plus étroits, à côté de REC, du verrouillage et du seuil. */
    fun serrer(boutons: List<View>, camping: Boolean) = boutons.forEach {
        val bord = OverlayKit.dp(it.context, if (camping) BORD_CAMP_DP else BORD_DP)
        it.setPadding(bord, it.paddingTop, bord, it.paddingBottom)
    }

    /** Le grand titre, sur une ligne si un léger rétrécissement suffit (« KAMERAÜBERWACHUNG » en Très grand était coupé). */
    fun titre(vue: TextView, texte: String, rouge: Boolean, camera: Drawable?, taille: Float) {
        val ctx = vue.context
        vue.text = texte
        vue.setTextColor(ctx.getColor(if (rouge) R.color.dash_danger else R.color.keeper_ink))
        vue.setTypeface(null, if (rouge) Typeface.BOLD else Typeface.NORMAL)
        vue.setCompoundDrawables(camera, null, null, null)
        vue.setTextSize(TypedValue.COMPLEX_UNIT_SP, taille)
        val place = OverlayKit.dp(ctx, LARGEUR_TEXTE_DP) -
            (if (camera != null) OverlayKit.dp(ctx, CAMERA_DP) + vue.compoundDrawablePadding else 0) - 1
        val reduction = 0.97f * place / vue.paint.measureText(texte)
        if (reduction < 1f) vue.setTextSize(TypedValue.COMPLEX_UNIT_SP, taille * reduction.coerceAtLeast(REDUCTION_MIN))
    }

    /**
     * L'écran du mode [m], tel qu'il sera en voiture mais à [largeurPx] de large, avec des valeurs
     * d'exemple. [localized] : langue et taille de texte de l'application.
     */
    fun apercu(localized: Context, m: KeeperMode, largeurPx: Int): View {
        val conf = Configuration(localized.resources.configuration).apply {
            densityDpi = (160f * largeurPx / ECRAN_L_DP).toInt().coerceAtLeast(1)
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        }
        val ctx = ContextThemeWrapper(localized.createConfigurationContext(conf), R.style.Theme_MG4Control)
        val racine = LayoutInflater.from(ctx).inflate(R.layout.activity_preclim, null) as ViewGroup
        fun texte(id: Int, t: CharSequence) { racine.findViewById<TextView>(id).text = t }
        fun voir(id: Int, oui: Boolean) { racine.findViewById<View>(id).visibility = if (oui) View.VISIBLE else View.GONE }
        fun s(id: Int, vararg a: Any) = if (a.isEmpty()) localized.getString(id) else localized.getString(id, *a)
        val surv = m == KeeperMode.WATCH
        val chien = m == KeeperMode.DOG
        voir(R.id.preclim_cd, false)
        voir(R.id.keeper_scene, true)
        voir(R.id.keeper_backdrop, true)
        voir(R.id.keeper_red_frame, surv)
        OverlayKit.fond(racine.findViewById(R.id.keeper_red_frame), Color.TRANSPARENT, ctx.getColor(R.color.dash_danger), OverlayKit.dp(ctx, 8f))
        texte(R.id.keeper_mode, s(nom(m)))
        texte(R.id.keeper_telemetry, s(R.string.preclim_battery, s(R.string.preclim_value_percent, 78)) + "  ·   14:30")
        titre(racine.findViewById(R.id.keeper_title), s(when (m) {
            KeeperMode.WARM -> R.string.preclim_scene_warm
            KeeperMode.DOG -> R.string.preclim_scene_dog
            KeeperMode.WATCH -> R.string.preclim_surv_screen_title
            KeeperMode.CAMP -> R.string.preclim_scene_night
        }), rouge = surv, camera = if (surv) pictogramme(ctx, R.drawable.ic_preclim_cctv, ctx.getColor(R.color.dash_danger), CAMERA_DP) else null,
            taille = if (surv) 44f else 40f)
        texte(R.id.keeper_message, when (m) {
            KeeperMode.WATCH -> s(R.string.preclim_surv_screen_text)
            KeeperMode.DOG -> s(R.string.preclim_dog_title)
            else -> s(R.string.preclim_state_run) + " · " + s(R.string.preclim_fan) + " 4 · A/C"
        })
        voir(R.id.keeper_thermostat, !surv)
        racine.findViewById<TextView>(R.id.keeper_degrees).apply {
            text = s(R.string.preclim_value_celsius, 22)
            setTextColor(ctx.getColor(R.color.keeper_heat))
            if (chien) setTextSize(TypedValue.COMPLEX_UNIT_SP, 88f)
        }
        texte(R.id.keeper_setpoint, s(R.string.preclim_scene_setpoint))
        voir(R.id.keeper_outside, !chien)
        texte(R.id.keeper_outside, s(R.string.preclim_outside, s(R.string.preclim_value_celsius, 12)))
        voir(R.id.keeper_progress, false)
        texte(R.id.keeper_status, s(R.string.preclim_started_at, "14:00"))
        texte(R.id.keeper_lock, s(R.string.preclim_lock_ok))
        texte(R.id.keeper_threshold, s(R.string.preclim_scene_threshold, 30))
        texte(R.id.keeper_unlock, s(R.string.preclim_scene_unlock))
        for ((id, t) in listOf(R.id.keeper_action to R.string.preclim_temp, R.id.keeper_sleep to R.string.preclim_scene_sleep,
            R.id.keeper_hide to R.string.preclim_hide, R.id.keeper_stop to R.string.preclim_stop)) texte(id, s(t))
        voir(R.id.keeper_action, !surv)
        voir(R.id.keeper_sleep, m == KeeperMode.CAMP)
        serrer(listOf(R.id.keeper_action, R.id.keeper_sleep, R.id.keeper_hide, R.id.keeper_stop).map { racine.findViewById(it) },
            camping = m == KeeperMode.CAMP)
        voir(R.id.keeper_cycles, false)
        // Avec une image importée : l'air de la clim, sauf en surveillance.
        racine.findViewById<KeeperAirView>(R.id.keeper_air).apply {
            tendance = PreClimateTrend.HEATING
            intensite = 1f
            actif = !surv
        }
        return racine
    }
}
