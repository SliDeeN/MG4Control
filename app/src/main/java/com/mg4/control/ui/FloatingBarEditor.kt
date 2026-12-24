package com.mg4.control.ui

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.mg4.control.R
import com.mg4.control.model.BubbleIcon
import com.mg4.control.model.BubbleInfo
import com.mg4.control.model.FloatingBar
import com.mg4.control.model.FloatingBars
import com.mg4.control.model.FloatingButton
import com.mg4.control.model.FloatingMerge
import com.mg4.control.service.BarCells
import com.mg4.control.service.FloatingButtonsOverlay
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.util.FloatingButtonSettings

/**
 * Réglages d'une barre flottante (issue #328 ; onglets « Contenu » et « Taille » de la page à deux
 * colonnes depuis le 2026-12-22) : ses éléments — des raccourcis, ou des informations depuis le
 * 2026-12-24 (maquette A) —, le sens, la taille et l'espacement.
 * Une barre qui ne tiendrait plus dans l'écran est refusée, avec un message ; sa place n'a pas de
 * réglage : elle se retient quand on la déplace.
 *
 * [barre] : la barre choisie, relue à l'instant ; [enregistrer] l'écrit, et repeint si demandé. Elle a
 * au moins deux éléments : quand il n'en reste qu'un, [seul] reçoit le bouton qu'elle devient.
 */
internal class FloatingBarEditor(
    private val rows: FloatingRows,
    private val choisirAction: ChoixAction,
    private val valeurs: ValeursLues,
    private val barre: () -> FloatingBar?,
    private val seul: (FloatingButton) -> Unit,
    private val enregistrer: (repeindre: Boolean, FloatingBar) -> Unit,
) {
    private val ctx = rows.ctx
    /** Rang de l'élément réglé ; remis au début quand une autre barre est choisie. */
    var rang = 0
    private var dernierRefus = 0L
    /**
     * Largeurs des informations, gardées d'un cran de curseur à l'autre ; refaites à chaque repeinture du
     * panneau (un profil a pu changer de nom).
     */
    private var largeurs = BarCells.widths(rows.ctx)

    /** Les réglages d'une information sont ceux d'un bouton : liste, période, unité, secondes. */
    private val infos = FloatingButtonEditor(rows, choisirAction) { _, change -> modifierElement(change) }

    fun tient(b: FloatingBar): Boolean = FloatingButtonsOverlay.zoneDp(ctx).let { FloatingBars.fits(b, it.x, it.y, largeurs) }

    fun refuser() {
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
        val grandit = FloatingBars.lengthDp(n, largeurs) > FloatingBars.lengthDp(b, largeurs) || FloatingBars.vertical(n) != FloatingBars.vertical(b)
        if (grandit && !tient(n)) refuser() else enregistrer(true, n)
    }

    fun icone(action: ShortcutAction, nom: String, perso: String?): FloatingButton =
        FloatingButtonSettings.barIcon(action.name).copy(actionLabel = nom, customId = perso)

    /** Un nouvel élément, du raccourci ou de l'information choisis ([FloatingButtonEditor.choisirNouveau]). */
    fun choisirElement(surChoix: (FloatingButton) -> Unit) = infos.choisirNouveau(R.string.floating_bar_icon_add,
        { action, nom, perso -> surChoix(icone(action, nom, perso)) }, { cle -> surChoix(FloatingButtonSettings.barInfo(cle)) })

    // ── Contenu ──────────────────────────────────────────────────────────────

    fun contenu(carte: LinearLayout, b: FloatingBar) {
        largeurs = BarCells.widths(ctx)
        val icones = FloatingBars.items(b)
        rang = rang.coerceIn(0, icones.lastIndex.coerceAtLeast(0))
        val lignes = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        valeurs.oublierVues()
        // Chaque tuile et la place qu'elle prend : une information en vaut deux.
        val tuiles = icones.mapIndexed { i, x ->
            val ic = BubbleIcons.forBar(ctx, x)
            val choisir = { rang = i; barre()?.let { enregistrer(true, it) }; Unit }
            if (BubbleInfo.isInfo(x)) rows.tuileInfo(ic.drawable, i == rang, infos.nomInfo(x.info), valeurs.de(x.id), choisir)
                .let { (tuile, texte) -> valeurs.suivre(x.id, texte); tuile to 2 }
            else rows.carre(rows.tuile(ic.drawable, ic.tint, i == rang, x.actionLabel, choisir)) to 1
        } + (rows.carre(rows.tuile(ctx.getDrawable(R.drawable.ic_sym_add_circle), true, false, ctx.getString(R.string.floating_bar_icon_add)) { ajouterElement() }) to 1)
        var ligne = rows.rangee()
        var prises = 0
        for ((tuile, places) in tuiles) {
            if (prises + places > TUILES_PAR_LIGNE) { ligne = rows.rangee(); prises = 0 }
            if (prises == 0) lignes.addView(ligne, rows.dessus(if (lignes.childCount == 0) 0f else 8f))
            ligne.addView(tuile)
            prises += places
        }
        rows.ligne(carte, R.string.floating_bar_icons, lignes)
        icones.getOrNull(rang)?.let { if (BubbleInfo.isInfo(it)) infoChoisie(carte, it, icones.lastIndex) else iconeChoisie(carte, it, icones.lastIndex) }
        rows.choix(carte, R.string.floating_bar_direction, listOf(
            Triple(ctx.getString(R.string.floating_bar_horizontal), !FloatingBars.vertical(b)) { structurer { it.copy(vertical = null) } },
            Triple(ctx.getString(R.string.floating_bar_vertical), FloatingBars.vertical(b)) { structurer { it.copy(vertical = true) } },
        ))
    }

    private fun ajouterElement() {
        val b = barre() ?: return
        // Dit avant d'ouvrir la liste, pas après le choix. Une information, plus large, est revue après.
        if (!tient(b.copy(items = FloatingBars.items(b) + FloatingButton(id = "", action = "")))) return refuser()
        choisirElement { nouveau ->
            val avant = rang
            structurer { x -> rang = FloatingBars.items(x).size; x.copy(items = FloatingBars.items(x) + nouveau) }
            // Refusée faute de place : l'élément réglé reste celui d'avant.
            if (barre()?.items.orEmpty().none { it.id == nouveau.id }) rang = avant
        }
    }

    private fun modifierElement(change: (FloatingButton) -> FloatingButton) =
        structurer { x -> x.copy(items = FloatingBars.items(x).mapIndexed { i, it -> if (i == rang) change(it) else it }) }

    /** Le raccourci de l'icône choisie, son dessin, sa place dans la barre. */
    private fun iconeChoisie(carte: LinearLayout, i: FloatingButton, dernier: Int) = rows.ligne(carte, R.string.floating_field_tap,
        // Venu d'un bouton réglé sur « Rien » au toucher : c'est dit, et un raccourci choisi le réveille.
        rows.large(rows.menu(if (BubbleInfo.tapRuns(i)) infos.nomAction(i) else ctx.getString(R.string.floating_tap_none)) {
            choisirAction(i.action.takeIf { BubbleInfo.tapRuns(i) }, i.customId, null) { action, nom, perso ->
                // Autre raccourci : son icône à lui, sauf la même action (autre élément) déjà illustrée.
                modifierElement { it.copy(action = action.name, actionLabel = nom, customId = perso, icon = it.icon.takeIf { _ -> action.name == i.action },
                    // Un titre d'avant la barre ne dit plus ce qu'il lance.
                    customTitle = null, tapAction = null) }
            }
        }, 1f),
        rows.large(rows.menu(ctx.getString(R.string.floating_icon_pick_title)) {
            BubbleIcons.choisir(ctx, i, i.icon, autresIcones(i)) { ref -> modifierElement { it.copy(icon = ref) } }
        }, 0.7f), *rangement(dernier))

    /** Avancer, reculer, retirer : les mêmes pour tout élément. */
    private fun rangement(dernier: Int): Array<View> = arrayOf(
        rows.carre(fleche("←", R.string.floating_bar_icon_before, rang > 0) { deplacer(-1) }),
        rows.carre(fleche("→", R.string.floating_bar_icon_after, rang < dernier) { deplacer(1) }),
        rows.carre(rows.tuile(ctx.getDrawable(R.drawable.ic_sym_delete), true, false, ctx.getString(R.string.floating_bar_icon_remove)) {
            val reste = barre()?.let { FloatingBars.without(it, rang) } ?: return@tuile
            FloatingMerge.toButton(reste)?.let { return@tuile seul(it) }
            structurer { reste }
        }, 0f))

    private fun autresIcones(i: FloatingButton) =
        FloatingButtonSettings.bars(ctx).flatMap { it.items.orEmpty() }.filter { it.id != i.id }.mapNotNull { it.icon }

    /** L'information choisie : laquelle, son affichage et son icône ; puis ce qu'elle fait au toucher et ses détails. */
    private fun infoChoisie(carte: LinearLayout, i: FloatingButton, dernier: Int) {
        // À la verticale, l'icône est toujours au-dessus : « Icône + valeur » y ferait double emploi.
        val b = barre() ?: return
        val style = FloatingBars.infoStyle(b, i)
        val styles = STYLES.filter { it.first != BubbleInfo.STYLE_ICON || !FloatingBars.vertical(b) }
        rows.ligne(carte, R.string.floating_field_info, *listOfNotNull(
            rows.large(rows.menu(infos.nomInfo(i.info)) {
                infos.choisirCle(i.info) { cle -> modifierElement { it.copy(info = cle, customTitle = null, icon = it.icon?.takeIf { s -> BubbleIcon.symbolName(s) != null }) } }
            }, 1.3f),
            rows.large(rows.menu(R.string.floating_field_info_style, styles.map { ctx.getString(it.second) },
                styles.indexOfFirst { it.first == style }) { n ->
                modifierElement { it.copy(infoStyle = styles[n].first.takeIf { s -> s != BubbleInfo.STYLE_ICON }) }
            }, 1f),
            if (style == BubbleInfo.STYLE_VALUE) null else {
                val ic = BubbleIcons.forBar(ctx, i)
                rows.carre(rows.tuile(ic.drawable, true, false, ctx.getString(R.string.floating_icon_pick_title)) {
                    BubbleIcons.choisir(ctx, i, i.icon, autresIcones(i)) { ref -> modifierElement { it.copy(icon = ref) } }
                })
            }).toTypedArray(), *rangement(dernier))
        val agit = BubbleInfo.tapRuns(i)
        rows.ligne(carte, R.string.floating_field_tap, rows.large(rows.menu(if (agit) infos.nomAction(i) else ctx.getString(R.string.floating_tap_none)) {
            choisirAction(i.action.takeIf { agit }, i.customId, { modifierElement { it.copy(tapAction = false) } }) { action, nom, perso ->
                modifierElement { it.copy(action = action.name, actionLabel = nom, customId = perso, tapAction = null) }
            }
        }, 1.3f, if (infos.details(i) == null) 0f else 8f), *infos.details(i).orEmpty().toTypedArray())
    }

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
        largeurs = BarCells.widths(ctx)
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
            if (FloatingBars.lengthDp(change(b, v), largeurs) > FloatingBars.lengthDp(b, largeurs)) {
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
            FloatingBars.items(b).size, FloatingBars.maxItems(b, z.x, z.y, largeurs))
    }

    private companion object {
        const val TUILES_PAR_LIGNE = 15
        val STYLES = listOf(BubbleInfo.STYLE_ICON to R.string.floating_info_style_icon,
            BubbleInfo.STYLE_STACK to R.string.floating_info_style_stack, BubbleInfo.STYLE_VALUE to R.string.floating_info_style_value)
        const val REFUS_MS = 3_000L
    }
}
