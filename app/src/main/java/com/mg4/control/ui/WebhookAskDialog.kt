package com.mg4.control.ui

import android.content.Context
import com.mg4.control.R
import com.mg4.control.model.CustomShortcut
import com.mg4.control.model.CustomShortcuts
import com.mg4.control.model.WebhookAsk
import java.util.Locale

/**
 * Issue #303 (2026-12-05) : la valeur qu'un webhook demande au moment de l'envoi — une heure (− / +,
 * minutes par 5), un nombre ou un texte. Titre : le nom du raccourci ; dessous, sa question.
 * Annuler ou toucher à côté : rien n'est envoyé.
 */
object WebhookAskDialog {

    /** Demande la valeur de [c] ; [onValeur] la reçoit, prête pour `{value}`. Rien si [c] ne demande rien. */
    fun demander(ctx: Context, c: CustomShortcut, superpose: Boolean = false, onValeur: (String) -> Unit) {
        val ask = CustomShortcuts.askOf(c) ?: return
        val titre = c.name.ifBlank { ctx.getString(R.string.custom_kind_webhook) }
        val question = c.askQuestion?.trim()?.takeIf { it.isNotEmpty() }
        val envoyer = ctx.getString(R.string.custom_ask_send)
        val depart = CustomShortcuts.initialValue(c)
        when (ask) {
            WebhookAsk.TIME -> {
                val (h, m) = depart.split(':').map { it.toInt() }
                RuleValueDialogs.heure(ctx, titre, h * 60 + m, sousTitre = question,
                    pasMinutes = CustomShortcuts.TIME_STEP_MIN, superpose = superpose, ok = envoyer) { minute ->
                    onValeur(String.format(Locale.US, "%02d:%02d", minute / 60, minute % 60))
                }
            }
            WebhookAsk.NUMBER -> RuleValueDialogs.texte(ctx, titre, depart,
                sousTitre = listOfNotNull(question, ctx.getString(R.string.custom_ask_number_hint)).joinToString("\n"),
                nombre = true, valide = { CustomShortcuts.valueValid(WebhookAsk.NUMBER, it) },
                superpose = superpose, ok = envoyer, onOk = onValeur)
            WebhookAsk.TEXT -> RuleValueDialogs.texte(ctx, titre, depart, sousTitre = question,
                valide = { CustomShortcuts.valueValid(WebhookAsk.TEXT, it) },
                superpose = superpose, ok = envoyer, onOk = onValeur)
        }
    }
}
