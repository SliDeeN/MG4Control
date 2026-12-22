package com.mg4.control.ui

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.mg4.control.R
import com.mg4.control.model.ProjectionKind
import com.mg4.control.model.ShowApps
import com.mg4.control.model.ShowIn
import com.mg4.control.service.OverlayKit
import com.mg4.control.ui.AppDialog.dp

/**
 * « Afficher « … » dans » (2026-12-22, maquette validée) : les applications de la voiture, une case
 * chacune sur deux colonnes, « Tout cocher » et « Tout décocher », et une recherche. Rien n'est
 * enregistré avant « Enregistrer ». Les règles sont dans [ShowApps].
 */
internal object ShowAppsDialog {

    private const val LARGEUR_DP = 1100f

    /** Paquet et nom de chaque application proposée ; lit les noms de toutes, à ne pas refaire à chaque peinture. */
    fun candidates(ctx: Context): List<Pair<String, String>> {
        val pm = ctx.packageManager
        // Android Auto et CarPlay (AllGo) : installés mais pas « lançables », ajoutés à la main.
        val projections = ProjectionKind.entries.map { it.packageName to it.label }
            .filter { (p, _) -> runCatching { pm.getApplicationInfo(p, 0) }.isSuccess }
        fun lister(categorie: String) = runCatching {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(categorie), 0)
                .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }.distinctBy { it.first }
        }.getOrDefault(emptyList())
        // L'écran d'accueil ; celui, vide, des Paramètres Android ne se voit qu'au démarrage.
        val accueil = ctx.getString(R.string.floating_show_home)
        val accueils = lister(Intent.CATEGORY_HOME).filter { it.first != "com.android.settings" }
            .let { l -> if (l.size == 1) listOf(l[0].first to accueil) else l.map { (p, nom) -> p to "$accueil ($nom)" } }
        return ShowApps.candidates(projections, accueils, lister(Intent.CATEGORY_LAUNCHER), ctx.packageName)
    }

    /** Le choix en quelques mots : « partout », « partout sauf CarPlay », « Android Auto »… */
    fun summary(ctx: Context, rule: ShowIn?, applis: () -> List<Pair<String, String>>): String {
        val partout = ctx.getString(R.string.floating_show_everywhere)
        // Le cas courant, sans lire les applications.
        if (rule == null) return partout
        val liste = applis()
        return ShowApps.summary(ShowApps.ticked(rule, liste.map { it.first }), liste, partout, ctx.getString(R.string.floating_show_nowhere),
            { ctx.getString(R.string.floating_show_except, it) }, { ctx.getString(R.string.floating_show_count, it) })
    }

    fun show(ctx: Context, nom: String, rule: ShowIn?, applis: List<Pair<String, String>>, surChoix: (ShowIn?) -> Unit) {
        val paquets = applis.map { it.first }
        val coches = ShowApps.ticked(rule, paquets).toMutableSet()
        var seulement = rule?.only == true
        val pm = ctx.packageManager
        lateinit var dialog: AlertDialog

        val vue = LayoutInflater.from(ctx).inflate(R.layout.dialog_choice, null)
        vue.findViewById<ImageView>(R.id.choice_icon).apply {
            setImageResource(R.drawable.ic_cat_screen)
            imageTintList = ColorStateList.valueOf(ctx.getColor(R.color.dash_accent))
        }
        vue.findViewById<TextView>(R.id.choice_title).text = ctx.getString(R.string.floating_show_title, nom)
        val sousTitre = vue.findViewById<TextView>(R.id.choice_subtitle)
        val rangees = vue.findViewById<LinearLayout>(R.id.choice_rows)
        val cases = HashMap<String, CheckBox>()

        fun maj() {
            sousTitre.text = ctx.getString(R.string.floating_show_ticked, coches.size, paquets.size)
            cases.forEach { (p, c) -> c.isChecked = p in coches }
        }

        fun tuile(paquet: String, libelle: String): View = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_dialog_tile)
            setPadding(dp(ctx, 14f), 0, dp(ctx, 14f), 0)
            addView(CheckBox(ctx).apply {
                isClickable = false
                isFocusable = false
                buttonTintList = ColorStateList.valueOf(ctx.getColor(R.color.dash_accent))
                scaleX = 1.3f
                scaleY = 1.3f
                cases[paquet] = this
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { it.marginEnd = dp(ctx, 12f) })
            addView(ImageView(ctx).apply {
                setImageDrawable(runCatching { pm.getApplicationIcon(paquet) }.getOrNull())
            }, LinearLayout.LayoutParams(dp(ctx, 40f), dp(ctx, 40f)).also { it.marginEnd = dp(ctx, 12f) })
            addView(TextView(ctx).apply {
                text = libelle
                setTextColor(ctx.getColor(R.color.text_primary))
                textSize = 19f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            setOnClickListener {
                if (!coches.remove(paquet)) coches += paquet
                maj()
            }
        }

        // Les tuiles gardées d'une recherche à l'autre : une icône d'application est lente à lire.
        val tuiles = applis.map { (p, n) -> Triple(p, n, tuile(p, n)) }
        fun dessiner(filtre: String) {
            tuiles.forEach { (it.third.parent as? LinearLayout)?.removeView(it.third) }
            rangees.removeAllViews()
            val vues = tuiles.filter { (p, n, _) -> filtre.isEmpty() || n.lowercase().contains(filtre) || p.lowercase().contains(filtre) }
            vues.chunked(2).forEachIndexed { i, paire ->
                rangees.addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    repeat(2) { c ->
                        addView(paire.getOrNull(c)?.third ?: View(ctx), LinearLayout.LayoutParams(0, dp(ctx, 64f), 1f).also { if (c > 0) it.marginStart = dp(ctx, 10f) })
                    }
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .also { if (i > 0) it.topMargin = dp(ctx, 10f) })
            }
            if (vues.isEmpty()) rangees.addView(TextView(ctx).apply {
                text = ctx.getString(R.string.immersive_empty)
                setTextColor(ctx.getColor(R.color.text_secondary))
                textSize = 18f
                gravity = Gravity.CENTER
                setPadding(0, dp(ctx, 24f), 0, dp(ctx, 24f))
            })
        }
        dessiner("")
        maj()

        // Recherche et « tout » sur une ligne, au-dessus de la liste : elle défile, pas eux.
        val racine = vue as LinearLayout
        val rows = FloatingRows(ctx)
        racine.addView(rows.rangee(
            rows.large(AppDialog.champRecherche(ctx, { dialog }) { dessiner(it.trim().lowercase()) }, 1f),
            rows.ajuste(rows.bouton(ctx.getString(R.string.floating_show_all), null) { coches += paquets; seulement = false; maj() }),
            rows.ajuste(rows.bouton(ctx.getString(R.string.floating_show_none), null) { coches.clear(); seulement = true; maj() }, 0f)),
            racine.indexOfChild(vue.findViewById(R.id.choice_scroll)), rows.dessus(14f))

        vue.findViewById<TextView>(R.id.choice_back).apply {
            visibility = View.VISIBLE
            text = ctx.getString(R.string.profile_cancel)
            setOnClickListener { dialog.dismiss() }
        }
        vue.findViewById<TextView>(R.id.choice_cancel).apply {
            text = ctx.getString(R.string.profile_save)
            setTextColor(ctx.getColor(R.color.hvac_on_accent))
            OverlayKit.fond(this, ctx.getColor(R.color.dash_accent), rayon = dp(ctx, 16f).toFloat())
            setOnClickListener {
                dialog.dismiss()
                surChoix(ShowApps.rule(coches, paquets, seulement))
            }
        }
        dialog = AppDialog.afficher(ctx, vue, LARGEUR_DP)
    }
}
