package com.mg4.control.ui

import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.mg4.control.R
import com.mg4.control.debug.AppLogger
import com.mg4.control.hardware.MG4Hardware
import com.mg4.control.service.OverlayKit

/**
 * Essai de l'issue #302 (jamakr4) : luminosité de l'écran conducteur et son mode jour/nuit, écrits par
 * l'écran central (FICM). Sous le bouton Diagnostic : chaque bouton écrit sa valeur, la fenêtre relit les
 * deux propriétés chaque seconde, et le journal (MG4_IPK) garde ce qui a été écrit et relu.
 */
object IpkProbeDialog {

    private const val TAG = "MG4_IPK"
    private const val RELECTURE_MS = 1_000L
    private const val LARGEUR_DP = 760f

    fun show(ctx: Context) {
        val vue = LayoutInflater.from(ctx).inflate(R.layout.dialog_choice, null)
        val dp = { v: Float -> AppDialog.dp(ctx, v) }
        vue.findViewById<ImageView>(R.id.choice_icon).setImageResource(R.drawable.ic_overlay_brightness)
        vue.findViewById<TextView>(R.id.choice_title).text = ctx.getString(R.string.ipk_probe_title)
        val lu = vue.findViewById<TextView>(R.id.choice_subtitle).apply { visibility = View.VISIBLE }
        val rangees = vue.findViewById<LinearLayout>(R.id.choice_rows)
        val journal = TextView(ctx).apply {
            setTextColor(ctx.getColor(R.color.text_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        }
        val main = Handler(Looper.getMainLooper())
        val lignes = ArrayDeque<String>()

        fun texte(v: Int) = if (v < 0) "?" else v.toString()
        fun relire() = Thread {
            val niveau = MG4Hardware.readIpkProbe(MG4Hardware.PROP_IPK_DIM_LEVEL)
            val mode = MG4Hardware.readIpkProbe(MG4Hardware.PROP_IPK_DAY_NIGHT)
            main.post { lu.text = ctx.getString(R.string.ipk_probe_read_fmt, texte(niveau), texte(mode)) }
        }.start()

        fun ecrire(nom: String, prop: Int, valeur: Int) = Thread {
            val avant = MG4Hardware.readIpkProbe(prop)
            val ok = MG4Hardware.writeIpkProbe(prop, valeur)
            Thread.sleep(600)
            val apres = MG4Hardware.readIpkProbe(prop)
            AppLogger.i(TAG, "$nom (0x${Integer.toHexString(prop)}) : lu $avant → écrit $valeur (${if (ok) "envoyé" else "refusé"}) → relu $apres")
            val ligne = ctx.getString(R.string.ipk_probe_result_fmt, nom, valeur,
                ctx.getString(if (ok) R.string.ipk_probe_sent else R.string.ipk_probe_refused), texte(apres))
            main.post {
                lignes.addFirst(ligne)
                while (lignes.size > 6) lignes.removeLast()
                journal.text = lignes.joinToString("\n")
            }
            relire()
        }.start()

        fun rangee(titre: Int, nom: Int, prop: Int, valeurs: List<Int>) {
            rangees.addView(TextView(ctx).apply {
                text = ctx.getString(titre)
                setTextColor(ctx.getColor(R.color.text_primary))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .also { it.topMargin = dp(12f) })
            val ligne = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            valeurs.forEachIndexed { i, v ->
                ligne.addView(MaterialButton(ctx).apply {
                    text = v.toString()
                    isAllCaps = false
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                    insetTop = 0; insetBottom = 0
                    cornerRadius = dp(14f)
                    strokeWidth = dp(1f)
                    ProfileChips.peindre(this, false)
                    setOnClickListener { ecrire(ctx.getString(nom), prop, v) }
                }, LinearLayout.LayoutParams(0, dp(60f), 1f).also { if (i > 0) it.marginStart = dp(8f) })
            }
            rangees.addView(ligne, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .also { it.topMargin = dp(6f) })
        }
        rangee(R.string.ipk_probe_level, R.string.ipk_probe_level_short, MG4Hardware.PROP_IPK_DIM_LEVEL, listOf(1, 2, 3))
        rangee(R.string.ipk_probe_mode, R.string.ipk_probe_mode_short, MG4Hardware.PROP_IPK_DAY_NIGHT, listOf(0, 1, 2))
        rangees.addView(TextView(ctx).apply {
            text = ctx.getString(R.string.ipk_probe_note)
            setTextColor(ctx.getColor(R.color.dash_text_lo))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .also { it.topMargin = dp(12f) })
        rangees.addView(journal, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .also { it.topMargin = dp(8f) })

        lateinit var dialog: AlertDialog
        val tic = object : Runnable {
            override fun run() {
                if (!dialog.isShowing) return
                relire()
                main.postDelayed(this, RELECTURE_MS)
            }
        }
        vue.findViewById<TextView>(R.id.choice_cancel).apply {
            text = ctx.getString(R.string.nav_close)
            setTextColor(ctx.getColor(R.color.hvac_on_accent))
            OverlayKit.fond(this, ctx.getColor(R.color.dash_accent), rayon = dp(12f).toFloat())
            setOnClickListener { dialog.dismiss() }
        }
        lu.text = ctx.getString(R.string.ipk_probe_read_fmt, "…", "…")
        dialog = AppDialog.afficher(ctx, vue, LARGEUR_DP)
        dialog.setOnDismissListener { main.removeCallbacks(tic) }
        AppLogger.i(TAG, "essai luminosité / jour-nuit de l'écran conducteur ouvert")
        main.post(tic)
    }
}
