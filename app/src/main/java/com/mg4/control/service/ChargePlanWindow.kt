package com.mg4.control.service

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.mg4.control.R
import com.mg4.control.debug.AppLogger
import com.mg4.control.model.ChargeSchedule
import com.mg4.control.ui.AppDialog
import com.mg4.control.ui.widget.ChargeScheduleBarView
import java.util.Date
import java.util.TimeZone

/**
 * Fenêtre « Charge programmée » du pop-up de charge (2026-12-29, maquette 3 avec réglage à la minute) : marche ou
 * arrêt, début, fin, et poursuite après l'heure de fin. On travaille sur un brouillon : [surValider] ne le reçoit
 * qu'au bouton « Valider », et seulement s'il change quelque chose. Annuler, ou toucher à côté, ne change rien.
 *
 * [racine] : la mise en page du pop-up de charge ; [loc] : le contexte à la langue choisie.
 */
internal class ChargePlanWindow(private val racine: View, private val loc: Context, private val surValider: (ChargeSchedule) -> Unit) {

    private val themed = racine.context
    private val fond: View = racine.findViewById(R.id.plan_backdrop)
    private val sous: TextView = racine.findViewById(R.id.plan_sub)
    private val heures: View = racine.findViewById(R.id.plan_times)
    private val barre: ChargeScheduleBarView = racine.findViewById(R.id.plan_bar)
    private val ligneSuite: View = racine.findViewById(R.id.plan_keep_row)
    private val sousSuite: TextView = racine.findViewById(R.id.plan_keep_sub)
    private val marche = bascule(R.id.plan_on) { on -> changer { copy(on = on, keepGoing = keepGoing && on) } }
    private val suite = bascule(R.id.plan_keep) { oui -> changer { copy(on = on || oui, keepGoing = oui) } }
    private val debut = Heure(R.id.plan_start, true)
    private val fin = Heure(R.id.plan_end, false)

    private var depart: ChargeSchedule? = null
    private var brouillon: ChargeSchedule? = null
    /** L'heure en cours de réglage : le début (vrai), la fin (faux), aucune. */
    private var choisie: Boolean? = null

    val ouverte: Boolean get() = brouillon != null

    init {
        racine.findViewById<TextView>(R.id.plan_title).text = loc.getString(R.string.charge_plan_title)
        racine.findViewById<TextView>(R.id.plan_keep_title).text = loc.getString(R.string.charge_plan_keep)
        racine.findViewById<TextView>(R.id.plan_cancel).apply {
            text = loc.getString(R.string.vehicle_power_dialog_cancel)
            setOnClickListener { fermer() }
        }
        racine.findViewById<TextView>(R.id.plan_ok).apply {
            text = loc.getString(R.string.charge_popup_price_ok)
            setOnClickListener { valider() }
        }
        fond.setOnClickListener { fermer() }
        barre.heures = listOf(12, 18, 0, 6, 12).map { heure(loc, it * 60) }
        barre.surGlisse = { d, minute ->
            choisie = d
            changer { copy(on = true).move(d, minute) }
        }
    }

    fun ouvrir(s: ChargeSchedule) {
        depart = s
        brouillon = s
        choisie = null
        fond.visibility = View.VISIBLE
        peindre()
    }

    fun fermer() {
        brouillon = null
        fond.visibility = View.GONE
    }

    private fun valider() {
        val b = brouillon ?: return
        // Coupée avant comme après : des heures essayées puis abandonnées ne comptent pas.
        val change = b != depart && (b.on || depart?.on == true)
        AppLogger.i(ChargeMonitor.TAG, "Pop-up de charge — charge programmée validée : ${if (change) b else "inchangée"}")
        fermer()
        if (change) surValider(b)
    }

    private fun changer(quoi: ChargeSchedule.() -> ChargeSchedule) {
        brouillon = brouillon?.quoi() ?: return
        peindre()
    }

    private fun peindre() {
        val b = brouillon ?: return
        if (!b.on) choisie = null
        marche(b.on)
        suite(b.keepGoing)
        sous.text = if (b.on) loc.getString(R.string.charge_plan_every_day, duree(loc, b.minutes)) else loc.getString(R.string.charge_plan_off)
        sousSuite.text = if (b.keepGoing) loc.getString(R.string.charge_plan_keep_on) else loc.getString(R.string.charge_plan_keep_off, heure(loc, b.end))
        debut.peindre(b)
        fin.peindre(b)
        barre.plage = b
        val alpha = if (b.on) 1f else ETEINT
        heures.alpha = alpha
        barre.alpha = alpha
        ligneSuite.alpha = alpha
    }

    /** Une des deux heures ; [estDebut] : laquelle. */
    private inner class Heure(id: Int, private val estDebut: Boolean) {
        private val vue: View = racine.findViewById(id)
        private val nom: TextView = vue.findViewById(R.id.time_label)
        private val valeur: TextView = vue.findViewById(R.id.time_value)
        private val moins: ImageView = vue.findViewById(R.id.time_minus)
        private val plus: ImageView = vue.findViewById(R.id.time_plus)

        init {
            val teinte = ColorStateList.valueOf(themed.getColor(R.color.text_primary))
            for ((bouton, sens, texte) in listOf(Triple(moins, -1, R.string.charge_plan_minute_less), Triple(plus, 1, R.string.charge_plan_minute_more))) {
                bouton.imageTintList = teinte
                bouton.contentDescription = loc.getString(texte)
                AppDialog.repeter(bouton) { changer { move(estDebut, (if (estDebut) start else end) + sens) } }
            }
            // Touchée : elle se règle ; touchée encore : c'est fini. Programmation coupée : elle se remet en marche.
            vue.setOnClickListener {
                choisie = if (choisie == estDebut) null else estDebut
                changer { copy(on = true) }
            }
        }

        fun peindre(b: ChargeSchedule) {
            val ici = choisie == estDebut
            nom.text = loc.getString(if (estDebut) R.string.charge_plan_start else if (b.nextDay) R.string.charge_plan_end_next else R.string.charge_plan_end)
            valeur.text = heure(loc, if (estDebut) b.start else b.end)
            // La charge continue après la fin : cette heure ne l'arrête plus.
            valeur.alpha = if (!estDebut && b.keepGoing) ETEINT else 1f
            val vis = if (ici) View.VISIBLE else View.INVISIBLE
            moins.visibility = vis
            plus.visibility = vis
            val d = themed.resources.displayMetrics.density
            OverlayKit.fond(vue, themed.getColor(if (ici) R.color.dash_accent_dim else R.color.dash_section),
                trait = themed.getColor(if (ici) R.color.dash_accent else R.color.dash_border), epaisseur = d.toInt().coerceAtLeast(1), rayon = 14f * d)
        }
    }

    /** « Non | Oui » : rend de quoi le peindre. */
    private fun bascule(id: Int, surChoix: (Boolean) -> Unit): (Boolean) -> Unit {
        val rangee: LinearLayout = racine.findViewById(id)
        val gonfleur = LayoutInflater.from(themed)
        val cases = listOf(R.string.segment_no to false, R.string.segment_yes to true).map { (texte, valeur) ->
            (gonfleur.inflate(R.layout.item_dialog_segment, rangee, false) as TextView).also {
                it.text = loc.getString(texte)
                it.setOnClickListener { surChoix(valeur) }
                rangee.addView(it)
            } to valeur
        }
        val rayon = 9f * themed.resources.displayMetrics.density
        return { choix ->
            for ((case, valeur) in cases) {
                val ici = valeur == choix
                case.isSelected = ici
                OverlayKit.fond(case, if (!ici) Color.TRANSPARENT else themed.getColor(if (valeur) R.color.dash_accent else R.color.hvac_segment_on), rayon = rayon)
                case.setTextColor(themed.getColor(if (!ici) R.color.text_secondary else if (valeur) R.color.hvac_on_accent else R.color.text_primary))
            }
        }
    }

    companion object {
        private const val ETEINT = 0.45f

        /** Une heure de la journée, au format 12 ou 24 h de la voiture. */
        fun heure(ctx: Context, minute: Int): String =
            DateFormat.getTimeFormat(ctx).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(minute * 60_000L))

        fun duree(ctx: Context, minutes: Int): String = minutes.coerceAtLeast(0).let { m ->
            if (m >= 60) ctx.getString(R.string.cluster_duration_hm, m / 60, m % 60) else ctx.getString(R.string.cluster_duration_min, m)
        }
    }
}
