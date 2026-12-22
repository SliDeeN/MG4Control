package com.mg4.control.ui

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.LabelFormatter
import com.google.android.material.slider.Slider
import com.mg4.control.R
import com.mg4.control.model.BubbleLook
import com.mg4.control.model.FloatingBar
import com.mg4.control.model.FloatingBars
import com.mg4.control.model.FloatingButton
import com.mg4.control.service.FloatingButtonsOverlay
import com.mg4.control.service.OverlayKit
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.util.FloatingButtonSettings

/**
 * « Barres flottantes » de la page Boutons flottants (issue #328, 2026-12-22, maquette validée le
 * même jour) : les barres du profil réglé, les icônes de la barre choisie et leurs raccourcis, le
 * sens, la taille, l'espacement et l'apparence. Une barre qui ne tiendrait plus dans l'écran est
 * refusée, avec un message ; la place de la barre, elle, n'a pas de réglage : elle se retient quand
 * on la déplace.
 *
 * [choisirAction] : la liste des raccourcis de la page (action en cours, son élément, choix) ;
 * [surChange] : une barre vient de changer, les bulles à l'écran sont à reposer.
 */
internal class FloatingBarsSection(
    private val boite: LinearLayout,
    private val choisirAction: (String?, String?, (ShortcutAction, String, String?) -> Unit) -> Unit,
    private val surChange: () -> Unit,
) {
    private val ctx: Context = boite.context
    private var choisie: String? = null
    private var rang = 0
    private var ajustement: TextView? = null
    private var places: TextView? = null
    private var dernierRefus = 0L

    private fun dp(v: Float) = OverlayKit.dp(ctx, v)
    private fun barre(): FloatingBar? = FloatingButtonSettings.bars(ctx).firstOrNull { it.id == choisie }

    /** Tout repeindre : profil, barre ou icône choisie, structure de la barre. */
    fun peindre() {
        val liste = FloatingButtonSettings.bars(ctx)
        if (liste.none { it.id == choisie }) { choisie = liste.firstOrNull()?.id; rang = 0 }
        boite.removeAllViews()
        ajustement = null
        places = null
        boite.addView(titre(R.string.floating_bars_title))
        boite.addView(note(R.string.floating_bars_desc))
        boite.addView(rangee().also { r ->
            liste.forEachIndexed { i, b ->
                r.addView(bouton(ProfileChips.texte(ctx.getString(R.string.floating_bar_name, i + 1),
                    ctx.getString(R.string.floating_bar_icons_count, FloatingBars.items(b).size)), b.id == choisie) {
                    choisie = b.id
                    rang = 0
                    peindre()
                }.also { it.minHeight = dp(64f) }, LinearLayout.LayoutParams(dp(150f), LinearLayout.LayoutParams.WRAP_CONTENT).also { it.marginEnd = dp(8f) })
            }
            r.addView(bouton(ctx.getString(R.string.floating_bar_add), null) { ajouterBarre() },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(64f)).also { it.marginEnd = dp(8f) })
            // Supprime la barre choisie.
            if (choisie != null) r.addView(bouton(ctx.getString(R.string.floating_delete), null) { supprimer() }
                .also { it.setTextColor(ctx.getColor(R.color.text_secondary)) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(64f)))
        }.let { r ->
            // Pas de limite de barres : la rangée défile si elle dépasse.
            android.widget.HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(r) }
        }, dessus(8f))
        val b = barre() ?: return
        rang = rang.coerceIn(0, FloatingBars.items(b).lastIndex.coerceAtLeast(0))
        val carte = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_sound_slot)
            setPadding(dp(12f), dp(4f), dp(12f), dp(12f))
        }
        boite.addView(carte, dessus(10f))
        peindreIcones(carte, b)
        peindreIconeChoisie(carte, b)
        rangeeChoix(carte, R.string.floating_bar_direction, listOf(
            Triple(ctx.getString(R.string.floating_bar_horizontal), !FloatingBars.vertical(b)) { structurer { it.copy(vertical = null) } },
            Triple(ctx.getString(R.string.floating_bar_vertical), FloatingBars.vertical(b)) { structurer { it.copy(vertical = true) } },
        ))
        curseur(carte, R.string.floating_bar_size, FloatingBars.SIZE_MIN, FloatingBars.SIZE_MAX, FloatingBars.size(b)) { x, v -> x.copy(sizeDp = v) }
        curseur(carte, R.string.floating_bar_gap, FloatingBars.GAP_MIN, FloatingBars.GAP_MAX, FloatingBars.gap(b)) { x, v -> x.copy(gapDp = v) }
        ajustement = note(null).also { carte.addView(it, dessus(10f)) }
        places = note(null).also { carte.addView(it, dessus(2f)) }
        majAjustement(b)
        majPlaces()
        peindreApparence(carte, b)
    }

    private fun supprimer() {
        FloatingButtonSettings.removeBar(ctx, choisie ?: return)
        choisie = null
        surChange()
        peindre()
    }

    /** Applications où la place de la barre est retenue : relu quand elle vient d'être déplacée. */
    fun majPlaces() {
        val b = barre() ?: return
        val pm = ctx.packageManager
        val noms = b.places.orEmpty().keys.map { p ->
            runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)
        }.distinct()
        places?.text = if (noms.isEmpty()) ctx.getString(R.string.floating_bar_places_none)
            else ctx.getString(R.string.floating_bar_places, noms.joinToString(", "))
    }

    private fun majAjustement(b: FloatingBar) {
        val z = FloatingButtonsOverlay.zoneDp(ctx)
        ajustement?.text = ctx.getString(if (FloatingBars.vertical(b)) R.string.floating_bar_fit_v else R.string.floating_bar_fit_h,
            FloatingBars.items(b).size, FloatingBars.maxIcons(b, z.x, z.y))
    }

    private fun tient(b: FloatingBar): Boolean = FloatingButtonsOverlay.zoneDp(ctx).let { FloatingBars.fits(b, it.x, it.y) }

    private fun refuser() {
        // Un curseur tenu contre sa limite refuse à chaque pas : un seul message.
        val t = android.os.SystemClock.elapsedRealtime()
        if (dernierRefus != 0L && t - dernierRefus < REFUS_MS) return
        dernierRefus = t
        Toast.makeText(ctx, R.string.floating_bar_no_room, Toast.LENGTH_LONG).show()
    }

    private fun enregistrer(b: FloatingBar) {
        FloatingButtonSettings.updateBar(ctx, b)
        surChange()
    }

    /**
     * Change la barre choisie, relue à l'instant (elle a pu être déplacée entre-temps), et repeint ;
     * refusé si elle ne tient plus dans l'écran.
     */
    private fun structurer(change: (FloatingBar) -> FloatingBar): Boolean {
        val b = barre() ?: return false
        val n = change(b)
        if (n == b) return true
        val grandit = FloatingBars.lengthDp(n) > FloatingBars.lengthDp(b) || FloatingBars.vertical(n) != FloatingBars.vertical(b)
        if (grandit && !tient(n)) { refuser(); return false }
        enregistrer(n)
        peindre()
        return true
    }

    // ── Icônes ───────────────────────────────────────────────────────────────

    private fun icone(action: ShortcutAction, nom: String, perso: String?): FloatingButton =
        FloatingButtonSettings.barIcon(action.name).copy(actionLabel = nom, customId = perso)

    private fun ajouterBarre() = choisirAction(null, null) { action, nom, perso ->
        val b = FloatingButtonSettings.addBar(ctx, action.name)
        FloatingButtonSettings.updateBar(ctx, b.copy(items = listOf(icone(action, nom, perso))))
        choisie = b.id
        rang = 0
        surChange()
        peindre()
    }

    private fun ajouterIcone() {
        val b = barre() ?: return
        // Dit avant d'ouvrir la liste des raccourcis, pas après le choix.
        if (!tient(b.copy(items = FloatingBars.items(b) + FloatingButton(id = "", action = "")))) return refuser()
        choisirAction(null, null) { action, nom, perso ->
            structurer { x -> rang = FloatingBars.items(x).size; x.copy(items = FloatingBars.items(x) + icone(action, nom, perso)) }
        }
    }

    private fun modifierIcone(change: (FloatingButton) -> FloatingButton) {
        structurer { x -> x.copy(items = FloatingBars.items(x).mapIndexed { i, it -> if (i == rang) change(it) else it }) }
    }

    private fun peindreIcones(carte: LinearLayout, b: FloatingBar) {
        val lignes = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val tuiles: List<View> = FloatingBars.items(b).mapIndexed { i, it ->
            val ic = BubbleIcons.forBar(ctx, it)
            tuile(ic.drawable, ic.tint, i == rang, it.actionLabel) { rang = i; peindre() }
        } + tuile(ctx.getDrawable(R.drawable.ic_sym_add_circle)!!, true, false, ctx.getString(R.string.floating_bar_icon_add)) { ajouterIcone() }
        tuiles.chunked(TUILES_PAR_LIGNE).forEachIndexed { i, ligne ->
            lignes.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                ligne.forEach { t -> addView(t, LinearLayout.LayoutParams(dp(64f), dp(64f)).also { it.marginEnd = dp(8f) }) }
            }, if (i == 0) dessus(0f) else dessus(8f))
        }
        carte.addView(rangee().apply {
            addView(libelle(R.string.floating_bar_icons))
            addView(lignes, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }, dessus(10f))
    }

    private fun tuile(image: android.graphics.drawable.Drawable, teinte: Boolean, on: Boolean, nom: String, action: () -> Unit): View =
        FrameLayout(ctx).apply {
            OverlayKit.fond(this, ctx.getColor(if (on) R.color.dash_accent_dim else R.color.dash_btn),
                ctx.getColor(if (on) R.color.dash_accent else R.color.dash_border), dp(if (on) 2f else 1f), rayon = dp(14f).toFloat())
            addView(ImageView(ctx).apply {
                setImageDrawable(image)
                if (teinte) imageTintList = ColorStateList.valueOf(ctx.getColor(if (on) R.color.dash_accent else R.color.text_primary))
            }, FrameLayout.LayoutParams(dp(36f), dp(36f), Gravity.CENTER))
            contentDescription = nom
            setOnClickListener { action() }
        }

    /** Le raccourci de l'icône choisie, son dessin, sa place dans la barre. */
    private fun peindreIconeChoisie(carte: LinearLayout, b: FloatingBar) {
        val i = FloatingBars.items(b).getOrNull(rang) ?: return
        val dernier = FloatingBars.items(b).lastIndex
        carte.addView(rangee().apply {
            addView(libelle(R.string.floating_bar_icon_chosen))
            addView(bouton(i.actionLabel.ifEmpty { ctx.getString(R.string.floating_unknown_action) }, null) {
                choisirAction(i.action, i.customId) { action, nom, perso ->
                    // Autre raccourci : son icône à lui, sauf la même action (autre élément) déjà illustrée.
                    modifierIcone { it.copy(action = action.name, actionLabel = nom, customId = perso, icon = it.icon.takeIf { _ -> action.name == i.action }) }
                }
            }, poids(1f))
            addView(bouton(ctx.getString(R.string.floating_icon_pick_title), null) {
                val autres = FloatingButtonSettings.bars(ctx).flatMap { it.items.orEmpty() }.filter { it.id != i.id }.mapNotNull { it.icon }
                BubbleIcons.choisir(ctx, i, i.icon, autres) { ref -> modifierIcone { it.copy(icon = ref) } }
            }, poids(0.7f))
            addView(fleche("←", R.string.floating_bar_icon_before, rang > 0) { deplacer(-1) }, carre())
            addView(fleche("→", R.string.floating_bar_icon_after, rang < dernier) { deplacer(1) }, carre())
            addView(tuile(ctx.getDrawable(R.drawable.ic_sym_delete)!!, true, false, ctx.getString(R.string.floating_bar_icon_remove)) {
                val x = barre() ?: return@tuile
                if (FloatingBars.without(x, rang) == null) Toast.makeText(ctx, R.string.floating_bar_last, Toast.LENGTH_SHORT).show()
                else structurer { FloatingBars.without(it, rang) ?: it }
            }, LinearLayout.LayoutParams(dp(64f), dp(64f)))
        }, dessus(10f))
    }

    private fun deplacer(delta: Int) {
        val dernier = FloatingBars.items(barre() ?: return).lastIndex
        if (rang + delta !in 0..dernier) return
        val depuis = rang
        rang += delta
        structurer { FloatingBars.move(it, depuis, delta) }
    }

    private fun fleche(signe: String, nom: Int, active: Boolean, action: () -> Unit) = bouton(signe, null, action).apply {
        contentDescription = ctx.getString(nom)
        setPadding(0, 0, 0, 0)
        textSize = 24f
        alpha = if (active) 1f else 0.4f
        isEnabled = active
    }

    // ── Taille, espacement, apparence ────────────────────────────────────────

    /** Curseur en dp ; ce qui ne tiendrait plus dans l'écran est ramené à la plus grande valeur possible. */
    private fun curseur(carte: LinearLayout, titre: Int, min: Int, max: Int, valeur: Int, change: (FloatingBar, Int) -> FloatingBar) {
        val lu = TextView(ctx).apply {
            text = ctx.getString(R.string.floating_width_value, valeur)
            gravity = Gravity.END
            textSize = 19f
            setTextColor(ctx.getColor(R.color.text_primary))
        }
        carte.addView(rangee().apply {
            addView(libelle(titre))
            addView(glissiere(min, max, 1, valeur) { s, v ->
                val b = barre() ?: return@glissiere
                var retenue = v
                if (FloatingBars.lengthDp(change(b, v)) > FloatingBars.lengthDp(b)) {
                    while (retenue > min && !tient(change(b, retenue))) retenue--
                    if (retenue != v) { s.value = retenue.toFloat(); refuser() }
                }
                lu.text = ctx.getString(R.string.floating_width_value, retenue)
                val n = change(b, retenue)
                if (n != b) enregistrer(n)
                majAjustement(n)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(lu, LinearLayout.LayoutParams(dp(96f), LinearLayout.LayoutParams.WRAP_CONTENT))
        }, dessus(10f))
    }

    private fun glissiere(min: Int, max: Int, pas: Int, valeur: Int, surValeur: (Slider, Int) -> Unit) = Slider(ctx).apply {
        valueFrom = min.toFloat()
        valueTo = max.toFloat()
        stepSize = pas.toFloat()
        value = valeur.toFloat()
        labelBehavior = LabelFormatter.LABEL_GONE
        thumbRadius = dp(14f)
        trackHeight = dp(10f)
        thumbTintList = ColorStateList.valueOf(ctx.getColor(R.color.dash_accent))
        trackActiveTintList = ColorStateList.valueOf(ctx.getColor(R.color.dash_accent))
        trackInactiveTintList = ColorStateList.valueOf(ctx.getColor(R.color.dash_border))
        isTickVisible = false
        addOnChangeListener { s, v, parUtilisateur -> if (parUtilisateur) surValeur(s, v.toInt()) }
    }

    /** Les réglages des bulles, pour toute la barre. */
    private fun peindreApparence(carte: LinearLayout, b: FloatingBar) {
        carte.addView(titre(R.string.floating_look_title), dessus(16f))
        val allure = FloatingBars.look(b)
        val couleurs = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        CouleurRangee(ctx, couleurs, defaut = { FloatingButtonSettings.defaultColor(ctx) }) { c ->
            barre()?.let { enregistrer(it.copy(color = c)) }
        }.peindre(b.color)
        carte.addView(rangee().apply {
            addView(libelle(R.string.floating_field_color))
            addView(couleurs, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }, dessus(10f))
        val lu = TextView(ctx).apply {
            text = ctx.getString(R.string.floating_opacity_value, BubbleLook.opacity(allure))
            gravity = Gravity.END
            textSize = 19f
            setTextColor(ctx.getColor(R.color.text_primary))
        }
        carte.addView(rangee().apply {
            addView(libelle(R.string.floating_field_opacity))
            addView(glissiere(0, 100, BubbleLook.OPACITY_STEP, BubbleLook.opacity(allure) / BubbleLook.OPACITY_STEP * BubbleLook.OPACITY_STEP) { _, v ->
                lu.text = ctx.getString(R.string.floating_opacity_value, v)
                barre()?.let { enregistrer(it.copy(opacity = v)) }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(lu, LinearLayout.LayoutParams(dp(96f), LinearLayout.LayoutParams.WRAP_CONTENT))
        }, dessus(10f))
        rangeeChoix(carte, R.string.floating_field_fill, listOf(BubbleLook.FILL_DARK to R.string.floating_fill_dark,
            BubbleLook.FILL_TINT to R.string.floating_fill_tint, BubbleLook.FILL_LIGHT to R.string.floating_fill_light,
            BubbleLook.FILL_BLACK to R.string.floating_fill_black).map { (f, nom) ->
            Triple(ctx.getString(nom), BubbleLook.fill(allure) == f) { structurer { it.copy(fill = f.takeIf { f != BubbleLook.FILL_DARK }) }; Unit }
        })
        rangeeChoix(carte, R.string.floating_field_border, listOf(
            Triple(ctx.getString(R.string.floating_border_color), BubbleLook.border(allure)) { structurer { it.copy(border = null) }; Unit },
            Triple(ctx.getString(R.string.floating_border_none), !BubbleLook.border(allure)) { structurer { it.copy(border = false) }; Unit },
        ))
        rangeeChoix(carte, R.string.floating_field_dim, listOf(
            Triple(ctx.getString(R.string.segment_yes), BubbleLook.dims(allure)) { structurer { it.copy(dimIdle = true) }; Unit },
            Triple(ctx.getString(R.string.segment_no), !BubbleLook.dims(allure)) { structurer { it.copy(dimIdle = null) }; Unit },
        ))
    }

    // ── Vues ─────────────────────────────────────────────────────────────────

    private fun rangee() = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    private fun dessus(marge: Float) = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(marge) }

    private fun poids(p: Float) = LinearLayout.LayoutParams(0, dp(64f), p).also { it.marginEnd = dp(8f) }
    private fun carre() = LinearLayout.LayoutParams(dp(64f), dp(64f)).also { it.marginEnd = dp(8f) }

    private fun libelle(id: Int) = TextView(ctx).apply {
        setText(id)
        textSize = 19f
        setTextColor(ctx.getColor(R.color.text_secondary))
        layoutParams = LinearLayout.LayoutParams(dp(170f), LinearLayout.LayoutParams.WRAP_CONTENT)
    }

    private fun titre(id: Int) = TextView(ctx).apply {
        setText(id)
        textSize = 18f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        letterSpacing = 0.1f
        isAllCaps = true
        setTextColor(ctx.getColor(R.color.dash_text_lo))
    }

    private fun note(id: Int?) = TextView(ctx).apply {
        id?.let(::setText)
        textSize = 17f
        setTextColor(ctx.getColor(R.color.dash_text_lo))
    }

    /** [choisie] : `null` = un bouton d'action, pas un choix. */
    private fun bouton(texte: CharSequence, choisie: Boolean?, action: () -> Unit) = MaterialButton(ctx).apply {
        text = texte
        isAllCaps = false
        textSize = 18f
        maxLines = 2
        insetTop = 0
        insetBottom = 0
        cornerRadius = dp(14f)
        strokeWidth = dp(1f)
        strokeColor = ColorStateList.valueOf(ctx.getColor(R.color.dash_border))
        backgroundTintList = ColorStateList.valueOf(ctx.getColor(R.color.dash_btn))
        setTextColor(ctx.getColor(R.color.text_primary))
        choisie?.let { ProfileChips.peindre(this, it) }
        setOnClickListener { action() }
    }

    private companion object {
        const val TUILES_PAR_LIGNE = 11
        const val REFUS_MS = 3_000L
    }
}
