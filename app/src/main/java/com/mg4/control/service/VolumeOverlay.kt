package com.mg4.control.service

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.mg4.control.R
import com.mg4.control.debug.AppLogger
import com.mg4.control.model.VolumeDisplay

/**
 * Pastille du volume (issue #315, variante A) : en haut au centre de l'écran, sous la barre noire, quand un
 * raccourci de MG4Control règle le volume (la barre de la voiture ne s'affiche alors pas). Elle ne prend aucun toucher ; elle s'ouvre en s'étirant depuis un rond autour de
 * l'icône et se replie sur elle-même après la durée réglée (curseur des Réglages, 3 s par défaut) depuis le dernier cran. Appelable de n'importe quel fil.
 */
object VolumeOverlay {

    private const val TAG = "MG4_VOLUME"
    /** Écart sous la barre noire du haut, en dp de base : une fenêtre en haut se pose déjà sous elle. */
    private const val MARGE_HAUT_DP = 10f

    private val main = Handler(Looper.getMainLooper())
    private var cadre: FrameLayout? = null
    private val masquer = Runnable { retirer() }

    fun show(ctx: Context, level: Int, max: Int) {
        main.post { afficher(ctx.applicationContext, level, max) }
    }

    private fun afficher(app: Context, level: Int, max: Int) {
        val existant = cadre
        if (existant != null) {
            peindre(contenu(existant), level, max)
            // En train de se replier : elle se rouvre depuis où elle en est ; déjà ouverte : seul le niveau change.
            if (existant.getTag(R.id.fl_volume_bar) == FERMETURE) ouvrir(existant)
        } else {
            val c = OverlayKit.contextesBandeau(app)
            val v = construireFenetre(c.themed, level, max)
            val params = WindowManager.LayoutParams(
                v.layoutParams.width,
                v.layoutParams.height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = OverlayKit.dp(c.themed, MARGE_HAUT_DP)
                title = "MG4Control volume"
            }
            try {
                (app.getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(v, params)
                cadre = v
            } catch (e: Exception) {
                AppLogger.w(TAG, "pastille non posée : ${e.javaClass.simpleName} ${e.message}")
                return
            }
            ouvrir(v)
        }
        main.removeCallbacks(masquer)
        main.postDelayed(masquer, com.mg4.control.util.VolumeDisplaySetting.showMs(app))
    }

    private fun retirer() {
        val v = cadre ?: return
        fermer(v) {
            runCatching { (v.context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeViewImmediate(v) }
            if (cadre === v) cadre = null
        }
    }

    // ── Animation « île » (choix de l'utilisateur, vitesses « Moyen ») ─────────────────────────────────────
    // La fenêtre garde la taille de la pastille ouverte ; dedans, une coque arrondie centrée passe d'un rond
    // autour de l'icône à la pleine largeur. Le contenu garde sa vraie largeur et la coque le rogne : rien ne
    // se tasse pendant l'étirement.

    private const val OUVERTURE = "ouverture"
    private const val FERMETURE = "fermeture"
    private const val APPARITION_MS = 180L
    private const val RETARD_MS = 120L
    private const val ECHELLE_ROND = 0.6f

    private fun coque(cadre: FrameLayout) = cadre.getChildAt(0) as FrameLayout
    private fun contenu(cadre: FrameLayout) = coque(cadre).getChildAt(0)
    private fun pleine(cadre: FrameLayout) = cadre.layoutParams.width
    private fun rond(cadre: FrameLayout) = cadre.layoutParams.height

    /** La fenêtre de la pastille, fermée (un rond autour de l'icône, invisible) ; sa taille est celle de la pastille ouverte. */
    fun construireFenetre(ctx: Context, level: Int, max: Int): FrameLayout {
        val contenu = construire(ctx, level, max)
        val themed = contenu.context
        // Largeur mesurée avec le plus long niveau possible : un « 100 » plus tard ne serait pas rogné.
        val chiffre = contenu.findViewById<TextView>(R.id.tv_volume_level)
        chiffre.text = maxOf(level, max).toString()
        contenu.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val pleine = contenu.measuredWidth
        val haut = contenu.measuredHeight
        chiffre.text = level.toString()
        // Le fond passe du contenu à la coque, qui seule change de largeur.
        val fond = contenu.background
        contenu.background = null
        val coque = FrameLayout(themed).apply { background = fond; alpha = 0f; scaleX = ECHELLE_ROND; scaleY = ECHELLE_ROND }
        coque.addView(contenu, FrameLayout.LayoutParams(pleine, haut, Gravity.START or Gravity.CENTER_VERTICAL))
        contenu.findViewById<View>(R.id.fl_volume_bar).alpha = 0f
        chiffre.alpha = 0f
        return FrameLayout(themed).apply {
            layoutParams = ViewGroup.LayoutParams(pleine, haut)
            addView(coque, FrameLayout.LayoutParams(haut, haut, Gravity.CENTER))
        }
    }

    private fun largeur(cadre: FrameLayout, de: Int, a: Int, duree: Long, retard: Long, courbe: TimeInterpolator): Animator {
        val c = coque(cadre)
        return ValueAnimator.ofInt(de, a).apply {
            duration = duree; startDelay = retard; interpolator = courbe
            addUpdateListener { anim -> c.layoutParams = c.layoutParams.apply { width = anim.animatedValue as Int } }
        }
    }

    private fun fondu(vues: List<View>, vers: Float, duree: Long, retard: Long): List<Animator> = vues.map {
        ObjectAnimator.ofFloat(it, View.ALPHA, vers).apply { duration = duree; startDelay = retard }
    }

    private fun lancer(cadre: FrameLayout, etat: String, set: AnimatorSet, fin: (() -> Unit)? = null) {
        (cadre.tag as? AnimatorSet)?.cancel()
        cadre.setTag(R.id.fl_volume_bar, etat)
        set.addListener(object : AnimatorListenerAdapter() {
            private var annule = false
            override fun onAnimationCancel(animation: Animator) { annule = true }
            override fun onAnimationEnd(animation: Animator) { if (!annule) fin?.invoke() }
        })
        cadre.tag = set
        set.start()
    }

    /** Le rond apparaît, s'étire jusqu'à la pastille, puis la barre et le chiffre arrivent en fondu. */
    fun ouvrir(cadre: FrameLayout) = lancer(cadre, OUVERTURE, animationOuverture(cadre))

    /** L'ouverture, non lancée, depuis l'état présent (aussi pour les tests, qui la parcourent à des instants fixés). */
    internal fun animationOuverture(cadre: FrameLayout): AnimatorSet {
        val c = coque(cadre)
        val reste = listOf(contenu(cadre).findViewById<View>(R.id.fl_volume_bar), contenu(cadre).findViewById(R.id.tv_volume_level))
        val o = VolumeDisplay.OPEN_MS
        return AnimatorSet().apply { playTogether(listOf(
            ObjectAnimator.ofFloat(c, View.ALPHA, 1f).setDuration(APPARITION_MS),
            ObjectAnimator.ofFloat(c, View.SCALE_X, 1f).setDuration(APPARITION_MS),
            ObjectAnimator.ofFloat(c, View.SCALE_Y, 1f).setDuration(APPARITION_MS),
            largeur(cadre, c.layoutParams.width, pleine(cadre), o, RETARD_MS, PathInterpolator(0.2f, 0.8f, 0.2f, 1f)),
        ) + fondu(reste, 1f, VolumeDisplay.CONTENT_FADE_MS, RETARD_MS + o * 45 / 100)) }
    }

    /** La barre et le chiffre s'effacent, la pastille se replie en rond puis disparaît ; [fin] ensuite. */
    fun fermer(cadre: FrameLayout, fin: () -> Unit) = lancer(cadre, FERMETURE, animationFermeture(cadre), fin)

    /** La fermeture, non lancée, depuis l'état présent. */
    internal fun animationFermeture(cadre: FrameLayout): AnimatorSet {
        val c = coque(cadre)
        val reste = listOf(contenu(cadre).findViewById<View>(R.id.fl_volume_bar), contenu(cadre).findViewById(R.id.tv_volume_level))
        val f = VolumeDisplay.CLOSE_MS
        val effacement = minOf(VolumeDisplay.CONTENT_FADE_MS, f / 2)
        val repli = effacement * 6 / 10
        val disparition = repli + f
        return AnimatorSet().apply { playTogether(fondu(reste, 0f, effacement, 0) + listOf(
            largeur(cadre, c.layoutParams.width, rond(cadre), f, repli, PathInterpolator(0.4f, 0f, 0.6f, 1f)),
            ObjectAnimator.ofFloat(c, View.ALPHA, 0f).apply { duration = APPARITION_MS; startDelay = disparition },
            ObjectAnimator.ofFloat(c, View.SCALE_X, ECHELLE_ROND).apply { duration = APPARITION_MS; startDelay = disparition },
            ObjectAnimator.ofFloat(c, View.SCALE_Y, ECHELLE_ROND).apply { duration = APPARITION_MS; startDelay = disparition },
        )) }
    }

    /** La pastille pour [level] sur [max] (aussi pour les tests et les captures). */
    fun construire(ctx: Context, level: Int, max: Int): View {
        val themed = ContextThemeWrapper(ctx, R.style.Theme_MG4Control)
        val v = LayoutInflater.from(themed).inflate(R.layout.overlay_volume_pill, null)
        OverlayKit.fond(v, themed.getColor(R.color.dash_card), themed.getColor(R.color.dash_border),
            OverlayKit.dp(themed, 1f), OverlayKit.dp(themed, 28f).toFloat())
        OverlayKit.fond(v.findViewById(R.id.v_volume_track), themed.getColor(R.color.dash_border), rayon = OverlayKit.dp(themed, 4f).toFloat())
        OverlayKit.fond(v.findViewById(R.id.v_volume_fill), themed.getColor(R.color.dash_accent), rayon = OverlayKit.dp(themed, 4f).toFloat())
        peindre(v, level, max)
        return v
    }

    private fun peindre(v: View, level: Int, max: Int) {
        val themed = v.context
        v.findViewById<TextView>(R.id.tv_volume_level).text = level.toString()
        val icone = v.findViewById<ImageView>(R.id.iv_volume_icon)
        icone.setImageResource(if (level <= 0) R.drawable.ic_sym_volume_off else R.drawable.ic_sym_volume_up)
        icone.imageTintList = ColorStateList.valueOf(themed.getColor(R.color.dash_accent))
        val piste = OverlayKit.dp(themed, 200f)
        val rempli = v.findViewById<View>(R.id.v_volume_fill)
        rempli.layoutParams = (rempli.layoutParams as FrameLayout.LayoutParams).apply {
            width = if (max > 0) (piste * level.coerceIn(0, max) / max) else 0
        }
        rempli.visibility = if (level > 0) View.VISIBLE else View.INVISIBLE
        rempli.requestLayout()
    }
}
