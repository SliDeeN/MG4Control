package com.mg4.control.ui

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.mg4.control.R
import com.mg4.control.model.KeeperImages
import com.mg4.control.model.KeeperMode
import com.mg4.control.service.OverlayKit
import com.mg4.control.util.KeeperImageStore
import java.io.File

/**
 * Choix d'une image pour un écran du Garde-voiture (2026-11-29, maquette validée) : les dimensions et les
 * formats, puis les images de la clé USB ou de Téléchargements, ou le sélecteur d'Android ([parcourir]).
 * [choisi] reçoit le fichier touché. Les images refusées restent montrées, avec la raison.
 */
internal class KeeperImportDialog(
    private val ctx: Context,
    private val mode: KeeperMode,
    private val parcourir: () -> Unit,
    /** Clé USB (`null` : aucune) et Téléchargements, cherchés hors du fil principal. */
    private val surLaCle: () -> List<KeeperImageStore.Trouve>? = KeeperImageStore::surLaCle,
    private val telechargements: () -> List<KeeperImageStore.Trouve> = KeeperImageStore::telechargements,
    private val enFond: (() -> Unit) -> Unit = { Thread(it).start() },
    private val choisi: (File) -> Unit,
) {
    private enum class Source { USB, DOWNLOADS }

    private val main = Handler(Looper.getMainLooper())
    private var dialog: AlertDialog? = null
    private var source = Source.USB
    /** Un changement de source, ou la fenêtre fermée, rend périmée une recherche en cours. */
    private var tour = 0
    private lateinit var lignes: LinearLayout
    private lateinit var message: TextView
    private lateinit var boutons: Map<Source, TextView>

    private fun s(id: Int, vararg a: Any): String = if (a.isEmpty()) ctx.getString(id) else ctx.getString(id, *a)
    private fun dp(v: Float) = OverlayKit.dp(ctx, v)

    fun ouvrir() {
        val vue = LayoutInflater.from(ctx).inflate(R.layout.dialog_keeper_import, null)
        vue.findViewById<TextView>(R.id.keeper_import_title).text = s(R.string.keeper_img_for, s(KeeperScene.nom(mode)))
        vue.findViewById<TextView>(R.id.keeper_import_info).text = s(R.string.keeper_img_info,
            KeeperImages.BEST_W, KeeperImages.BEST_H, KeeperImages.MIN_W, KeeperImages.MIN_H, KeeperImages.MAX_MB)
        vue.findViewById<TextView>(R.id.keeper_import_note).apply {
            visibility = if (mode == KeeperMode.WATCH || mode == KeeperMode.CAMP) View.VISIBLE else View.GONE
            OverlayKit.fond(this, ctx.getColor(R.color.dash_warn_dim), ctx.getColor(R.color.dash_warn), dp(1f), dp(12f).toFloat())
            text = s(if (mode == KeeperMode.WATCH) R.string.keeper_img_note_watch else R.string.keeper_img_note_camp)
        }
        lignes = vue.findViewById(R.id.keeper_import_rows)
        message = vue.findViewById(R.id.keeper_import_message)
        boutons = mapOf(Source.USB to vue.findViewById(R.id.keeper_import_usb), Source.DOWNLOADS to vue.findViewById(R.id.keeper_import_downloads))
        boutons.forEach { (src, b) -> b.setOnClickListener { source = src; charger() } }
        vue.findViewById<View>(R.id.keeper_import_other).setOnClickListener {
            try {
                parcourir()
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(ctx, s(R.string.stats_export_no_picker), Toast.LENGTH_LONG).show()
            }
        }
        vue.findViewById<View>(R.id.keeper_import_cancel).setOnClickListener { fermer() }
        dialog = AppDialog.afficher(ctx, vue, LARGEUR_DP).also { it.setOnDismissListener { tour++; dialog = null } }
        charger()
    }

    fun fermer() = dialog?.dismiss()

    /** La lecture d'un gros fichier prend un instant : la fenêtre le dit, et ne se touche plus. */
    fun lecture() {
        tour++
        lignes.removeAllViews()
        message.text = s(R.string.keeper_img_loading)
        message.visibility = View.VISIBLE
    }

    /** La lecture a échoué : on peut choisir un autre fichier. */
    fun recharger() {
        if (dialog != null) charger()
    }

    private fun charger() {
        val t = ++tour
        boutons.forEach { (src, b) ->
            val on = src == source
            OverlayKit.fond(b, ctx.getColor(if (on) R.color.dash_accent_dim else R.color.dash_btn),
                ctx.getColor(if (on) R.color.dash_accent else R.color.dash_border), dp(1f), dp(12f).toFloat())
        }
        lignes.removeAllViews()
        message.text = s(R.string.keeper_img_searching)
        message.visibility = View.VISIBLE
        val src = source
        enFond {
            val trouves = if (src == Source.USB) surLaCle() else telechargements()
            main.post { if (t == tour) remplir(t, src, trouves) }
        }
    }

    private fun remplir(t: Int, src: Source, trouves: List<KeeperImageStore.Trouve>?) {
        message.visibility = if (trouves.isNullOrEmpty()) View.VISIBLE else View.GONE
        message.text = s(if (src == Source.USB && trouves == null) R.string.keeper_img_no_usb else R.string.keeper_img_none)
        val vignettes = mutableListOf<Pair<ImageView, File>>()
        trouves.orEmpty().chunked(COLONNES).forEachIndexed { i, ligne ->
            val rangee = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
            repeat(COLONNES) { c ->
                val cellule = LayoutInflater.from(ctx).inflate(R.layout.item_keeper_file, rangee, false)
                (cellule.layoutParams as LinearLayout.LayoutParams).marginStart = if (c > 0) dp(10f) else 0
                val f = ligne.getOrNull(c)
                if (f == null) cellule.visibility = View.INVISIBLE else {
                    val refus = when (f.verdict) {
                        KeeperImages.Verdict.TOO_SMALL -> R.string.keeper_img_small
                        KeeperImages.Verdict.TOO_HEAVY -> R.string.keeper_img_heavy
                        else -> null
                    }
                    cellule.alpha = if (refus == null) 1f else 0.5f
                    cellule.findViewById<TextView>(R.id.keeper_file_name).text = f.fichier.name
                    cellule.findViewById<TextView>(R.id.keeper_file_size).text =
                        "${f.largeur} × ${f.hauteur}" + (refus?.let { " · " + s(it) } ?: "")
                    cellule.setOnClickListener { if (refus == null) choisi(f.fichier) else refuser(ctx, f.verdict) }
                    vignettes += cellule.findViewById<ImageView>(R.id.keeper_file_thumb) to f.fichier
                }
                rangee.addView(cellule)
            }
            lignes.addView(rangee, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .also { if (i > 0) it.topMargin = dp(10f) })
        }
        enFond {
            for ((vue, f) in vignettes) {
                if (t != tour) return@enFond
                val b = KeeperImageStore.vignette(f, VIGNETTE_PX) ?: continue
                main.post { if (t == tour) vue.setImageBitmap(b) }
            }
        }
    }

    companion object {
        private const val LARGEUR_DP = 1040f
        private const val COLONNES = 4
        private const val VIGNETTE_PX = 260

        /** Dit pourquoi une image n'est pas prise. */
        fun refuser(ctx: Context, v: KeeperImages.Verdict): AlertDialog = AppDialog.confirmer(ctx,
            titre = ctx.getString(R.string.keeper_img_err_title),
            message = when (v) {
                KeeperImages.Verdict.TOO_SMALL -> ctx.getString(R.string.keeper_img_err_small, KeeperImages.MIN_W, KeeperImages.MIN_H)
                KeeperImages.Verdict.TOO_HEAVY -> ctx.getString(R.string.keeper_img_err_heavy, KeeperImages.MAX_MB)
                else -> ctx.getString(R.string.keeper_img_err_read)
            },
            ton = AppDialog.Ton.ALERTE, oui = ctx.getString(R.string.preclim_unlock_ok))
    }
}
