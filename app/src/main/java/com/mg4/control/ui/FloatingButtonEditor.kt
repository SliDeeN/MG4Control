package com.mg4.control.ui

import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import com.mg4.control.R
import com.mg4.control.model.AverageUnit
import com.mg4.control.model.BubbleIcon
import com.mg4.control.model.BubbleInfo
import com.mg4.control.model.BubbleLook
import com.mg4.control.model.ClusterBlock
import com.mg4.control.model.ClusterInfo
import com.mg4.control.model.DistanceUnit
import com.mg4.control.model.FloatingButton
import com.mg4.control.model.FloatingButtons
import com.mg4.control.model.TripPeriod
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.util.DistanceSetting
import com.mg4.control.util.FloatingButtonSettings

/** Les dernières valeurs lues pour les informations, et le texte de la page qui montre chacune. */
internal class ValeursLues {
    private val valeurs = HashMap<String, String>()
    private val vues = HashMap<String, android.widget.TextView>()

    fun de(id: String): String = valeurs[id] ?: BubbleInfo.UNKNOWN
    fun suivre(id: String, vue: android.widget.TextView) { vues[id] = vue }
    fun oublierVues() = vues.clear()

    /** Une valeur vient d'être lue ([com.mg4.control.service.FloatingButtonsOverlay.surInfo]). */
    fun lue(id: String, valeur: String) {
        valeurs[id] = valeur
        vues[id]?.text = valeur
    }
}

/**
 * Réglages d'un bouton flottant (2026-12-22) : onglets « Contenu » et « Taille » de la page à deux
 * colonnes. [modifier] change le bouton choisi, relu à l'instant, puis repeint le panneau si demandé.
 *
 * Un bouton est une barre à un seul élément (2026-12-24, [com.mg4.control.model.FloatingMerge]) : sa
 * première ligne montre cet élément, et ⊕ ([ajouter]) en fait une barre ([FloatingBarEditor]).
 */
internal class FloatingButtonEditor(
    private val rows: FloatingRows,
    private val choisirAction: ChoixAction,
    private val valeurs: ValeursLues = ValeursLues(),
    private val ajouter: () -> Unit = {},
    private val modifier: (repeindre: Boolean, (FloatingButton) -> FloatingButton) -> Unit,
) {
    private val ctx = rows.ctx

    /** Nom d'une information : « Heure », ou le nom de la valeur dans les automatisations. */
    fun nomInfo(cle: String?): String = com.mg4.control.ui.widget.ClusterBlocks.nom(ctx, cle, AndroidRuleWords(ctx))

    fun nomAction(b: FloatingButton): String = b.actionLabel.ifEmpty { ctx.getString(R.string.floating_unknown_action) }

    /** Ce que le titre vaut par défaut : le raccourci, ou l'information affichée. */
    fun nomParDefaut(b: FloatingButton): String = if (BubbleInfo.isInfo(b)) nomInfo(b.info) else nomAction(b)

    // ── Contenu ──────────────────────────────────────────────────────────────

    fun contenu(carte: LinearLayout, b: FloatingButton) {
        val c = BubbleIcon.content(b)
        valeurs.oublierVues()
        val ic = BubbleIcons.forBar(ctx, b)
        rows.ligne(carte, R.string.floating_bar_icons,
            if (c == BubbleIcon.Content.INFO) rows.tuileInfo(ic.drawable, true, nomInfo(b.info), valeurs.de(b.id)) {}.let { (tuile, texte) -> valeurs.suivre(b.id, texte); tuile }
            else rows.carre(rows.tuile(ic.drawable, ic.tint, true, nomAction(b)) {}),
            rows.carre(rows.tuile(ctx.getDrawable(R.drawable.ic_sym_add_circle), true, false, ctx.getString(R.string.floating_bar_icon_add)) { ajouter() }))
        rows.choix(carte, R.string.floating_shows, listOf(
            Triple(ctx.getString(R.string.floating_content_title), c == BubbleIcon.Content.TITLE) {
                if (c != BubbleIcon.Content.TITLE) sansInfo { it.copy(info = null, infoStyle = null, iconContent = null, iconTitle = null, icon = null) }
            },
            // La valeur se choisit tout de suite ; sans choix, le bouton reste ce qu'il est.
            Triple(ctx.getString(R.string.floating_content_info), c == BubbleIcon.Content.INFO) { if (c != BubbleIcon.Content.INFO) choisirInfo(b) },
            Triple(ctx.getString(R.string.floating_content_icon), c == BubbleIcon.Content.ICON) {
                if (c != BubbleIcon.Content.ICON) sansInfo { it.copy(info = null, infoStyle = null, iconContent = true, icon = null) }
            },
        ))
        when (c) {
            BubbleIcon.Content.INFO -> {
                val styles = listOf(BubbleInfo.STYLE_VALUE to R.string.floating_info_style_value,
                    BubbleInfo.STYLE_LABEL to R.string.floating_info_style_label, BubbleInfo.STYLE_ICON to R.string.floating_info_style_icon)
                rows.ligne(carte, R.string.floating_field_info, *listOfNotNull(
                    rows.large(rows.menu(nomInfo(b.info)) { choisirInfo(b) }, 1.4f),
                    rows.large(rows.menu(R.string.floating_field_info_style, styles.map { ctx.getString(it.second) },
                        styles.indexOfFirst { it.first == BubbleInfo.style(b) }) { i ->
                        modifier(true) { it.copy(infoStyle = styles[i].first.takeIf { s -> s != BubbleInfo.STYLE_LABEL }) }
                    }, 1f, if (BubbleInfo.style(b) == BubbleInfo.STYLE_VALUE) 0f else 8f),
                    if (BubbleIcon.showsIcon(b)) rows.carre(tuileIcone(b), 0f) else null,
                    // Sur la même ligne : la page tient à l'écran. Son rôle est écrit dans le champ vide.
                    if (BubbleInfo.style(b) == BubbleInfo.STYLE_LABEL) champTitre(b, ctx.getString(R.string.floating_field_title) + " : " + nomInfo(b.info)) else null,
                ).toTypedArray())
                // D'où vient le prix du coût (2026-12-11).
                if (b.info == ClusterInfo.TRIP_COST) carte.addView(rows.note(ctx.getString(R.string.cluster_cost_price_note)), rows.dessus(4f))
            }
            BubbleIcon.Content.ICON -> rows.ligne(carte, R.string.floating_field_icon, *listOfNotNull(
                rows.carre(tuileIcone(b)),
                rows.large(rows.menu(ctx.getString(R.string.floating_icon_pick_title)) { choisirIcone(b) }, 1f),
                if (b.icon != null) rows.large(rows.bouton(ctx.getString(R.string.color_default), null) { modifier(true) { it.copy(icon = null) } }, 0.6f) else null,
                rows.large(rows.bouton(ctx.getString(R.string.floating_icon_with_title), BubbleIcon.showsTitle(b)) {
                    modifier(true) { it.copy(iconTitle = if (BubbleIcon.showsTitle(it)) null else true) }
                }, 1f, 0f),
            ).toTypedArray())
            BubbleIcon.Content.TITLE -> Unit
        }
        val titre = when (c) {
            BubbleIcon.Content.TITLE -> true
            BubbleIcon.Content.ICON -> BubbleIcon.showsTitle(b)
            BubbleIcon.Content.INFO -> false
        }
        if (titre) rows.ligne(carte, R.string.floating_field_title, champTitre(b))
        val agit = BubbleInfo.tapRuns(b)
        rows.ligne(carte, R.string.floating_field_tap, rows.large(rows.menu(
            if (agit) nomAction(b) else ctx.getString(R.string.floating_tap_none)) {
            choisirAction(b.action.takeIf { agit }, b.customId, { modifier(true) { it.copy(tapAction = false) } }) { action, nom, perso ->
                modifier(true) { it.copy(action = action.name, actionLabel = nom, customId = perso, tapAction = null,
                    // Une icône que le titre ne montre pas resterait celle d'avant dans une barre.
                    icon = it.icon.takeIf { _ -> BubbleIcon.content(b) != BubbleIcon.Content.TITLE }) }
            }
        }, 1.3f, if (details(b) == null) 0f else 8f), *details(b).orEmpty().toTypedArray())
    }

    /**
     * Titre ou icône à la place de l'information. Un bouton créé pour une information n'a pas de
     * raccourci : il en prend le nom et l'icône, et ne fait toujours rien au toucher (retour d'essai du
     * 2026-12-24 : une fenêtre de choix s'ouvrait ici).
     */
    private fun sansInfo(change: (FloatingButton) -> FloatingButton) = modifier(true) { b ->
        val n = change(b)
        if (b.action.isNotEmpty()) n
        else n.copy(actionLabel = b.info?.let(::nomInfo) ?: b.actionLabel,
            icon = b.icon ?: BubbleSymbols.byRes(InfoIcons.of(b.info))?.takeIf { b.info != null }?.let { BubbleIcon.symbol(it.name) })
    }

    /**
     * Un nouveau bouton, une nouvelle barre ou un élément de plus (maquettes du 2026-12-24) :
     * « Raccourci » ou « Information », puis la liste, dans la même fenêtre — « Retour » ramène au choix.
     */
    fun choisirNouveau(titre: Int, surRaccourci: (ShortcutAction, String, String?) -> Unit, surInfo: (String) -> Unit) =
        Assistant.dans(Assistant(ctx)) {
            AppDialog.choisir(ctx, titre = ctx.getString(titre), choix = listOf(
                AppDialog.Choix(ctx.getString(R.string.floating_new_shortcut), icone = ctx.getDrawable(R.drawable.ic_sym_touch_app),
                    sousLibelle = ctx.getString(R.string.floating_new_shortcut_hint), teinte = true),
                AppDialog.Choix(ctx.getString(R.string.floating_content_info), icone = ctx.getDrawable(R.drawable.ic_sym_info),
                    sousLibelle = ctx.getString(R.string.floating_new_info_hint), teinte = true),
            ), annuler = ctx.getString(R.string.profile_cancel), colonnes = 2) { rang ->
                if (rang == 0) choisirAction(null, null, null, surRaccourci) else choisirCle(null, surInfo)
            }
        }

    /** Le titre ; vidé, il reprend le nom du raccourci ou de l'information, montré en gris. */
    private fun champTitre(b: FloatingButton, vide: String = nomParDefaut(b)): View {
        val base = nomParDefaut(b)
        return EditText(ctx).apply {
            id = R.id.floating_title_field
            filters = arrayOf(InputFilter.LengthFilter(FloatingButtons.TITLE_MAX))
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_DONE
            maxLines = 1
            textSize = 19f
            setTextColor(ctx.getColor(R.color.text_primary))
            setHintTextColor(ctx.getColor(R.color.dash_text_lo))
            hint = vide
            setText(b.customTitle.orEmpty())
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) =
                    modifier(false) { it.copy(customTitle = FloatingButtons.customTitleFor(s?.toString().orEmpty(), base)) }
            })
            layoutParams = LinearLayout.LayoutParams(0, rows.dp(64f), 1f)
        }
    }

    private fun tuileIcone(b: FloatingButton): View {
        val icone = BubbleIcons.forBubble(ctx, b)
        return rows.tuile(icone?.drawable, icone?.tint != false, false, ctx.getString(R.string.floating_icon_pick_title)) { choisirIcone(b) }
    }

    private fun choisirInfo(b: FloatingButton) = choisirCle(b.info) { cle ->
        modifier(true) {
            it.copy(info = cle, iconContent = null,
                icon = it.icon?.takeIf { i -> !BubbleIcon.isIcon(it) && BubbleIcon.symbolName(i) != null })
        }
    }

    /** La liste des informations que la voiture sait lire, [actuelle] marquée. */
    fun choisirCle(actuelle: String?, surChoix: (String) -> Unit) {
        val cles = BubbleInfo.choices { InfoIcons.readable(it) }
        AppDialog.choisir(ctx, titre = ctx.getString(R.string.floating_info_pick_title),
            choix = cles.map { AppDialog.Choix(nomInfo(it), icone = ctx.getDrawable(InfoIcons.of(it)), teinte = true) },
            annuler = ctx.getString(R.string.profile_cancel), choisi = cles.indexOf(actuelle), compact = true) { rang -> surChoix(cles[rang]) }
    }

    /** « Récentes » = les icônes choisies pour les autres boutons du profil. */
    private fun choisirIcone(b: FloatingButton) {
        val recentes = FloatingButtonSettings.buttons(ctx).filter { it.id != b.id }.mapNotNull { it.icon }
        BubbleIcons.choisir(ctx, b, BubbleIcon.resolve(b, BubbleIcons.apps(ctx, b)), recentes) { ref -> modifier(true) { it.copy(icon = ref) } }
    }

    /**
     * Ce qui se règle sur l'information affichée, sur une ligne : période, unité, énergie brute ou
     * nette, secondes ; `null` si elle n'a rien à régler.
     */
    fun details(b: FloatingButton): List<View>? {
        val cle = b.info ?: return null
        val bloc = ClusterBlock(cle, unit = b.unit, net = b.net)
        val vues = mutableListOf<View>()
        if (TripPeriod.applies(cle)) vues += rows.menu(R.string.trip_period, TripPeriod.entries.map { ctx.getString(nomPeriode(it)) },
            TripPeriod.of(b.period).ordinal) { i -> modifier(true) { it.copy(period = TripPeriod.keyOf(TripPeriod.entries[i])) } }
        val unites = if (cle in ClusterInfo.TRIP_KEYS || cle == ClusterInfo.LIVE_CONSUMPTION) ClusterInfo.units(cle) else emptyList()
        if (unites.isNotEmpty()) {
            val d = DistanceSetting.unit(ctx)
            vues += rows.menu(R.string.cluster_layout_unit, unites.map { nomUnite(it, d) }, unites.indexOf(ClusterInfo.unit(bloc))) { i ->
                modifier(true) { it.copy(unit = unites[i]) }
            }
        }
        if (cle == ClusterInfo.TRIP_ENERGY || cle == ClusterInfo.TRIP_COST) vues += rows.menu(R.string.cluster_layout_energy_calc,
            listOf(ctx.getString(R.string.cluster_layout_energy_gross), ctx.getString(R.string.cluster_layout_energy_net)),
            if (ClusterInfo.isNet(bloc)) 1 else 0) { i ->
            modifier(true) { it.copy(net = ClusterInfo.withNet(ClusterBlock(cle, unit = it.unit, net = it.net), i == 1).net) }
        }
        // Durée depuis READY sans ses secondes (issue #329).
        if (BubbleInfo.hasSeconds(cle)) vues += rows.bouton(ctx.getString(R.string.cluster_layout_seconds), b.seconds != false) {
            modifier(true) { it.copy(seconds = if (it.seconds == false) null else false) }
        }
        return vues.takeIf { it.isNotEmpty() }?.onEachIndexed { i, v -> rows.large(v, 1f, if (i < vues.lastIndex) 8f else 0f) }
    }

    private fun nomPeriode(p: TripPeriod): Int = when (p) {
        TripPeriod.READY -> R.string.trip_period_ready
        TripPeriod.BOOT -> R.string.trip_period_boot
        TripPeriod.CHARGE -> R.string.trip_period_charge
    }

    private fun nomUnite(k: String, d: DistanceUnit): String = when (k) {
        ClusterInfo.UNIT_KWH -> "kWh"
        ClusterInfo.UNIT_WH -> "Wh"
        else -> AverageUnit.entries.firstOrNull { it.key == k }?.labelFor(d) ?: k
    }

    // ── Taille ───────────────────────────────────────────────────────────────

    fun taille(carte: LinearLayout, b: FloatingButton) {
        // Aimanté aux trois repères ; entre eux, la valeur telle quelle.
        rows.ligne(carte, R.string.floating_size_button, *rows.curseur(0, 100, 1, b.size, ::nomTaille) { v ->
            FloatingButtons.snapSize(v).also { t -> modifier(false) { it.copy(size = t) } }
        })
        // Posé quelque part dans la barre du haut : la taille réglée ne s'y voit pas, c'est dit.
        if (FloatingButtons.inTopBar(b) || b.places.orEmpty().values.any { it.top == true })
            carte.addView(rows.note(ctx.getString(R.string.floating_size_bar)), rows.dessus(0f))
        rows.ligne(carte, R.string.floating_size_text, *rows.curseur(FloatingButtons.TEXT_MIN, FloatingButtons.TEXT_MAX, 1,
            FloatingButtons.clampText(b.textSp), { ctx.getString(R.string.floating_text_value, it) }) { v ->
            v.also { modifier(false) { it.copy(textSp = v) } }
        })
        rows.choix(carte, R.string.floating_field_bold, listOf(
            Triple(ctx.getString(R.string.segment_no), b.bold != true) { modifier(true) { it.copy(bold = null) } },
            Triple(ctx.getString(R.string.segment_yes), b.bold == true) { modifier(true) { it.copy(bold = true) } },
        ))
        val largeur = BubbleLook.width(b)
        rows.ligne(carte, R.string.floating_field_width, *listOf(
            rows.large(rows.bouton(ctx.getString(R.string.floating_width_auto), largeur == null) { modifier(true) { it.copy(widthDp = null) } }, 0.5f, 4f),
            rows.large(rows.bouton(ctx.getString(R.string.floating_width_fixed), largeur != null) {
                modifier(true) { it.copy(widthDp = it.widthDp ?: BubbleLook.WIDTH_DEFAULT) }
            }, 0.5f, 0f)).toTypedArray(),
            *if (largeur == null) emptyArray() else rows.curseur(BubbleLook.WIDTH_MIN, BubbleLook.WIDTH_MAX, BubbleLook.WIDTH_STEP,
                largeur / BubbleLook.WIDTH_STEP * BubbleLook.WIDTH_STEP, { ctx.getString(R.string.floating_width_value, it) }) { v ->
                v.also { modifier(false) { it.copy(widthDp = v) } }
            })
    }

    private fun nomTaille(size: Int): String = when (FloatingButtons.presetIndex(size)) {
        0 -> ctx.getString(R.string.floating_size_small)
        1 -> ctx.getString(R.string.floating_size_medium)
        2 -> ctx.getString(R.string.floating_size_large)
        else -> ctx.getString(R.string.floating_size_value, size)
    }
}
