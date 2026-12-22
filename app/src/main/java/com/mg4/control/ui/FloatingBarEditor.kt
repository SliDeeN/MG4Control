package com.mg4.control.ui

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.mg4.control.R
import com.mg4.control.model.FloatingBar
import com.mg4.control.model.FloatingBars
import com.mg4.control.model.FloatingButton
import com.mg4.control.service.FloatingButtonsOverlay
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.util.FloatingButtonSettings

/**
 * Réglages d'une barre flottante (issue #328 ; onglets « Contenu » et « Taille » de la page à deux
 * colonnes depuis le 2026-12-22) : ses icônes et leurs raccourcis, le sens, la taille et l'espacement.
 * Une barre qui ne tiendrait plus dans l'écran est refusée, avec un message ; sa place n'a pas de
 * réglage : elle se retient quand on la déplace.
 *
 * [barre] : la barre choisie, relue à l'instant ; [enregistrer] l'écrit, et repeint si demandé.
 */
internal class FloatingBarEditor(
    private val rows: FloatingRows,
    private val choisirAction: ChoixAction,
    private val barre: () -> FloatingBar?,
    private val enregistrer: (repeindre: Boolean, FloatingBar) -> Unit,
) {
    private val ctx = rows.ctx
    /** Rang de l'icône réglée ; remis au début quand une autre barre est choisie. */
    var rang = 0
    private var dernierRefus = 0L

    private fun tient(b: FloatingBar): Boolean = FloatingButtonsOverlay.zoneDp(ctx).let { FloatingBars.fits(b, it.x, it.y) }

    private fun refuser() {
        // Un curseur tenu contre sa limite refuse à chaque pas : un seul message.
        val t = android.os.SystemClock.elapsedRealtime()
        if (dernierRefus != 0L && t - dernierRefus < REFUS_MS) return
        dernierRefus = t
        Toast.makeText(ctx, R.string.floating_bar_no_room, Toast.LENGTH_LONG).show()
    }

    /** Change la barre et repeint ; refusé si elle ne tient plus dans l'écran. */
    private fun structurer(change: (FloatingBar) -> FloatingBar) {
        val b = barre() ?: return
        val n = change(b)
        if (n == b) return
        val grandit = FloatingBars.lengthDp(n) > FloatingBars.lengthDp(b) || FloatingBars.vertical(n) != FloatingBars.vertical(b)
        if (grandit && !tient(n)) refuser() else enregistrer(true, n)
    }

    fun icone(action: ShortcutAction, nom: String, perso: String?): FloatingButton =
        FloatingButtonSettings.barIcon(action.name).copy(actionLabel = nom, customId = perso)

    // ── Contenu ──────────────────────────────────────────────────────────────

    fun contenu(carte: LinearLayout, b: FloatingBar) {
        val icones = FloatingBars.items(b)
        rang = rang.coerceIn(0, icones.lastIndex.coerceAtLeast(0))
        val lignes = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tuiles = icones.mapIndexed { i, x ->
            val ic = BubbleIcons.forBar(ctx, x)
            rows.tuile(ic.drawable, ic.tint, i == rang, x.actionLabel) { rang = i; barre()?.let { enregistrer(true, it) } }
        } + rows.tuile(ctx.getDrawable(R.drawable.ic_sym_add_circle), true, false, ctx.getString(R.string.floating_bar_icon_add)) { ajouterIcone() }
        tuiles.chunked(TUILES_PAR_LIGNE).forEachIndexed { i, l ->
            lignes.addView(rows.rangee(*l.map { rows.carre(it) }.toTypedArray()), rows.dessus(if (i == 0) 0f else 8f))
        }
        rows.ligne(carte, R.string.floating_bar_icons, lignes)
        icones.getOrNull(rang)?.let { iconeChoisie(carte, it, icones.lastIndex) }
        rows.choix(carte, R.string.floating_bar_direction, listOf(
            Triple(ctx.getString(R.string.floating_bar_horizontal), !FloatingBars.vertical(b)) { structurer { it.copy(vertical = null) } },
            Triple(ctx.getString(R.string.floating_bar_vertical), FloatingBars.vertical(b)) { structurer { it.copy(vertical = true) } },
        ))
    }

    private fun ajouterIcone() {
        val b = barre() ?: return
        // Dit avant d'ouvrir la liste des raccourcis, pas après le choix.
        if (!tient(b.copy(items = FloatingBars.items(b) + FloatingButton(id = "", action = "")))) return refuser()
        choisirAction(null, null, null) { action, nom, perso ->
            structurer { x -> rang = FloatingBars.items(x).size; x.copy(items = FloatingBars.items(x) + icone(action, nom, perso)) }
        }
    }

    private fun modifierIcone(change: (FloatingButton) -> FloatingButton) =
        structurer { x -> x.copy(items = FloatingBars.items(x).mapIndexed { i, it -> if (i == rang) change(it) else it }) }

    /** Le raccourci de l'icône choisie, son dessin, sa place dans la barre. */
    private fun iconeChoisie(carte: LinearLayout, i: FloatingButton, dernier: Int) = rows.ligne(carte, R.string.floating_field_tap,
        rows.large(rows.menu(i.actionLabel.ifEmpty { ctx.getString(R.string.floating_unknown_action) }) {
            choisirAction(i.action, i.customId, null) { action, nom, perso ->
                // Autre raccourci : son icône à lui, sauf la même action (autre élément) déjà illustrée.
                modifierIcone { it.copy(action = action.name, actionLabel = nom, customId = perso, icon = it.icon.takeIf { _ -> action.name == i.action }) }
            }
        }, 1f),
        rows.large(rows.menu(ctx.getString(R.string.floating_icon_pick_title)) {
            val autres = FloatingButtonSettings.bars(ctx).flatMap { it.items.orEmpty() }.filter { it.id != i.id }.mapNotNull { it.icon }
            BubbleIcons.choisir(ctx, i, i.icon, autres) { ref -> modifierIcone { it.copy(icon = ref) } }
        }, 0.7f),
        rows.carre(fleche("←", R.string.floating_bar_icon_before, rang > 0) { deplacer(-1) }),
        rows.carre(fleche("→", R.string.floating_bar_icon_after, rang < dernier) { deplacer(1) }),
        rows.carre(rows.tuile(ctx.getDrawable(R.drawable.ic_sym_delete), true, false, ctx.getString(R.string.floating_bar_icon_remove)) {
            val x = barre() ?: return@tuile
            if (FloatingBars.without(x, rang) == null) Toast.makeText(ctx, R.string.floating_bar_last, Toast.LENGTH_SHORT).show()
            else structurer { FloatingBars.without(it, rang) ?: it }
        }, 0f))

    private fun deplacer(delta: Int) {
        val depuis = rang
        rang += delta
        structurer { FloatingBars.move(it, depuis, delta) }
    }

    private fun fleche(signe: String, nom: Int, active: Boolean, action: () -> Unit): View = rows.bouton(signe, null, action).apply {
        contentDescription = ctx.getString(nom)
        setPadding(0, 0, 0, 0)
        textSize = 24f
        alpha = if (active) 1f else 0.4f
        isEnabled = active
    }

    // ── Taille ───────────────────────────────────────────────────────────────

    fun taille(carte: LinearLayout, b: FloatingBar) {
        val possible = rows.note(ajustement(b))
        curseur(carte, R.string.floating_bar_size, FloatingBars.SIZE_MIN, FloatingBars.SIZE_MAX, FloatingBars.size(b), possible) { x, v -> x.copy(sizeDp = v) }
        curseur(carte, R.string.floating_bar_gap, FloatingBars.GAP_MIN, FloatingBars.GAP_MAX, FloatingBars.gap(b), possible) { x, v -> x.copy(gapDp = v) }
        carte.addView(possible, rows.dessus(10f))
    }

    /** Curseur en dp ; ce qui ne tiendrait plus dans l'écran est ramené à la plus grande valeur possible. */
    private fun curseur(carte: LinearLayout, titre: Int, min: Int, max: Int, valeur: Int, possible: TextView, change: (FloatingBar, Int) -> FloatingBar) =
        rows.ligne(carte, titre, *rows.curseur(min, max, 1, valeur, { ctx.getString(R.string.floating_width_value, it) }) { v ->
            val b = barre() ?: return@curseur v
            var retenue = v
            if (FloatingBars.lengthDp(change(b, v)) > FloatingBars.lengthDp(b)) {
                while (retenue > min && !tient(change(b, retenue))) retenue--
                if (retenue != v) refuser()
            }
            val n = change(b, retenue)
            if (n != b) enregistrer(false, n)
            possible.text = ajustement(n)
            retenue
        })

    private fun ajustement(b: FloatingBar): String {
        val z = FloatingButtonsOverlay.zoneDp(ctx)
        return ctx.getString(if (FloatingBars.vertical(b)) R.string.floating_bar_fit_v else R.string.floating_bar_fit_h,
            FloatingBars.items(b).size, FloatingBars.maxIcons(b, z.x, z.y))
    }

    private companion object {
        const val TUILES_PAR_LIGNE = 15
        const val REFUS_MS = 3_000L
    }
}
