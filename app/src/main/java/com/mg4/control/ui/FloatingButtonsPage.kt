package com.mg4.control.ui

import android.content.Context
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.mg4.control.R
import com.mg4.control.model.BubbleColors
import com.mg4.control.model.BubbleIcon
import com.mg4.control.model.BubbleInfo
import com.mg4.control.model.BubbleLook
import com.mg4.control.model.BubbleStyle
import com.mg4.control.model.BubbleStyles
import com.mg4.control.model.ClusterConfigs
import com.mg4.control.model.DrivingProfile
import com.mg4.control.model.FloatingBar
import com.mg4.control.model.FloatingBars
import com.mg4.control.model.FloatingButton
import com.mg4.control.model.FloatingButtons
import com.mg4.control.model.FloatingMerge
import com.mg4.control.model.ShowIn
import com.mg4.control.profile.ActiveProfile
import com.mg4.control.profile.ProfileManager
import com.mg4.control.service.FloatingButtonsOverlay
import com.mg4.control.service.OverlayKit
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.ui.widget.SegmentSwitch
import com.mg4.control.util.CustomShortcutSettings
import com.mg4.control.util.FloatingButtonSettings
import com.mg4.control.util.FloatingProfiles

/**
 * Ouvre la liste des raccourcis : l'action en cours, son élément (raccourci perso, application…),
 * ce que fait « Rien » (`null` = pas proposé), et le choix (action, nom, élément).
 */
internal typealias ChoixAction = (String?, String?, (() -> Unit)?, (ShortcutAction, String, String?) -> Unit) -> Unit

/**
 * Page « Boutons flottants » de l'onglet Raccourcis, à deux colonnes depuis le 2026-12-22 (maquette
 * validée) : à gauche la liste des boutons et des barres du profil réglé, en aperçu, puis « Style
 * commun » et « Options » ; à droite les réglages de ce qui est choisi — trois onglets, les mêmes pour
 * un bouton ([FloatingButtonEditor]) et une barre ([FloatingBarEditor]) : Contenu, Taille, Style. Un
 * bouton devient une barre à son deuxième élément, et l'inverse (2026-12-24, maquette validée,
 * [FloatingMerge]) : l'utilisateur n'a pas à choisir entre les deux. Chaque changement est enregistré ; les bulles à l'écran suivent après un court délai,
 * pour ne pas les reposer à chaque lettre tapée.
 *
 * Par profil depuis le 2026-10-24 : les puces du haut choisissent le profil réglé — à l'ouverture,
 * celui que suit l'écran conducteur. Tant que la page est à l'écran ([surPageVisible]), les bulles
 * montrées sont les siennes, pour les placer. Le style commun, lui, vaut pour tous les profils.
 */
class FloatingButtonsPage {

    private var fragment: Fragment? = null
    private lateinit var rows: FloatingRows
    private lateinit var racine: LinearLayout
    private lateinit var grilleProfils: LinearLayout
    private lateinit var interrupteur: SegmentSwitch
    private lateinit var noteMasques: TextView
    private lateinit var colonne: LinearLayout
    private lateinit var panneau: LinearLayout
    /** La colonne et le panneau, côte à côte. */
    private lateinit var colonnes: LinearLayout
    private lateinit var editeurBouton: FloatingButtonEditor
    private lateinit var editeurBarre: FloatingBarEditor
    private val valeurs = ValeursLues()
    private lateinit var actions: List<Pair<String, ShortcutAction>>
    private var choisirApp: ((String?, (String, String) -> Unit) -> Unit)? = null

    /** Ce que règle le panneau : l'identifiant d'un bouton ou d'une barre, [STYLE], [OPTIONS] ou rien. */
    private var choisi: String? = null
    private var onglet = 0
    /** Aperçus de la colonne, repeints sur place pendant une frappe ou un curseur. */
    private val apercus = HashMap<String, FrameLayout>()

    /** Profil dont la page règle les bulles ; `null` sans aucun profil (bulles communes). */
    private var profilRegle: String? = null
    /** Page à l'écran : les bulles montrées sont alors celles de [profilRegle]. */
    private var visible = false
    /** L'interrupteur est remis à l'état du profil par le code : ce n'est pas un choix. */
    private var majInterrupteur = false
    private var profils: List<DrivingProfile> = emptyList()
    /** Profil que suit l'écran conducteur : sa puce dit « en cours ». */
    private var enCours: String? = null
    private var puces: List<Pair<String, MaterialButton>> = emptyList()
    private var copieOuverte = false
    private var copieVers: Set<String> = emptySet()

    /** Applications de la voiture, lues au premier besoin, et relues à chaque ouverture de la page. */
    private var applis: List<Pair<String, String>>? = null
    private fun applis(): List<Pair<String, String>> = applis ?: ShowAppsDialog.candidates(rows.ctx).also { applis = it }

    private val rafraichir = Runnable { fragment?.context?.let { FloatingButtonsOverlay.refresh(it) } }

    /**
     * [actions] : celles des raccourcis du volant, sans celles qui demandent un réglage à part ;
     * [choisirApp] : la grille des applis, pour « Lancer une application » (2026-11-17).
     */
    fun bind(f: Fragment, view: View, actions: List<Pair<String, ShortcutAction>>,
             choisirApp: (deja: String?, surChoix: (paquet: String, nom: String) -> Unit) -> Unit) {
        fragment = f
        this.actions = actions
        this.choisirApp = choisirApp
        val ctx = f.requireContext()
        rows = FloatingRows(ctx)
        // Page encore cachée : les bulles lues et écrites sont celles du profil à l'écran.
        profilRegle = FloatingProfiles.target(ctx)?.id
        relibeller(ctx)
        editeurBouton = FloatingButtonEditor(rows, ::choisirAction, valeurs, ::ajouterElement) { repeindre, change ->
            bouton(choisi)?.let { b -> FloatingButtonSettings.update(ctx, change(b)); change(repeindre) }
        }
        editeurBarre = FloatingBarEditor(rows, ::choisirAction, valeurs, { barre(choisi) }, seul = { b ->
            FloatingButtonSettings.barToButton(ctx, b)
            editeurBarre.rang = 0
            change(true)
        }) { repeindre, b ->
            FloatingButtonSettings.updateBar(ctx, b)
            change(repeindre)
        }
        construire(view.findViewById(R.id.floating_page))
        construirePuces()
        peindreProfil(ctx)
    }

    private fun construire(boite: LinearLayout) {
        val ctx = rows.ctx
        racine = boite
        boite.removeAllViews()
        grilleProfils = LinearLayout(ctx).apply {
            id = R.id.grid_floating_profiles
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        interrupteur = SegmentSwitch(ctx).apply {
            id = R.id.switch_floating
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            setOnCheckedChangeListener { _, on ->
                noteMasques.visibility = if (on) View.GONE else View.VISIBLE
                if (majInterrupteur) return@setOnCheckedChangeListener
                FloatingButtonSettings.setEnabled(ctx, on)
                FloatingButtonsOverlay.refresh(ctx)
            }
        }
        boite.addView(rows.rangee(grilleProfils, TextView(ctx).apply {
            setText(R.string.floating_shown)
            textSize = 19f
            setTextColor(ctx.getColor(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .also { it.marginStart = rows.dp(16f); it.marginEnd = rows.dp(12f) }
        }, interrupteur))
        noteMasques = rows.note(ctx.getString(R.string.floating_state_off)).also { boite.addView(it, rows.dessus(4f)) }
        colonne = LinearLayout(ctx).apply { id = R.id.floating_list; orientation = LinearLayout.VERTICAL }
        panneau = LinearLayout(ctx).apply {
            id = R.id.floating_edit
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_sound_slot)
            setPadding(rows.dp(14f), rows.dp(10f), rows.dp(14f), rows.dp(12f))
        }
        boite.addView(LinearLayout(ctx).apply {
            colonnes = this
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            addView(colonne, LinearLayout.LayoutParams(rows.dp(COLONNE_DP), LinearLayout.LayoutParams.WRAP_CONTENT).also { it.marginEnd = rows.dp(12f) })
            addView(panneau, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }, rows.dessus(10f))
        // Panneau repeint ou liste allongée : sa place est revue, comme au défilement.
        colonnes.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> suivreDefilement() }
        // Seul écouteur du défilement de l'onglet Raccourcis ; il part avec la vue.
        defilement()?.setOnScrollChangeListener { _, _, _, _, _ -> suivreDefilement() }
    }

    private fun defilement(): ScrollView? = generateSequence(racine.parent) { it.parent }.firstOrNull { it is ScrollView } as? ScrollView

    /**
     * Une longue liste (plus de limite de boutons depuis le 2026-12-22) défile, et le panneau avec elle :
     * il redescend d'autant, pour rester sous les yeux quand on touche un élément du bas, sans sortir de
     * la page.
     */
    private fun suivreDefilement() {
        val vue = defilement() ?: return
        val r = Rect(0, 0, colonnes.width, colonnes.height).also { vue.offsetDescendantRectToMyCoords(colonnes, it) }
        // Coordonnées du contenu : ce qui a défilé au-dessus des colonnes.
        val cache = vue.scrollY - r.top
        panneau.translationY = cache.coerceIn(0, (colonnes.height - panneau.height).coerceAtLeast(0)).toFloat()
    }

    /**
     * L'onglet Raccourcis montre ou cache la page. Montrée, les bulles à l'écran deviennent celles
     * du profil réglé ; cachée, celles du profil en cours reviennent.
     */
    fun surPageVisible(v: Boolean) {
        if (v == visible) return
        visible = v
        FloatingProfiles.editingId = if (v) profilRegle else null
        // Une bulle ou une barre déplacée : ce que la page dit de sa place suit.
        FloatingButtonsOverlay.surPlace = if (v) ::peindrePanneau else null
        // Les valeurs lues s'écrivent aussi dans les réglages.
        FloatingButtonsOverlay.surInfo = if (v) valeurs::lue else null
        val ctx = fragment?.context ?: return
        if (!v) FloatingProfiles.flush(ctx) else FloatingButtonSettings.mergeSingles(ctx)
        FloatingButtonsOverlay.suivreProfil(ctx)
        if (v) {
            applis = null
            // Un profil a pu changer entre-temps (créé, supprimé, appliqué).
            construirePuces()
            peindreProfil(ctx)
        }
    }

    /** Le nom de chaque raccourci, dans la langue de l'appli : le service ne connaît pas les libellés. */
    private fun relibeller(ctx: Context) {
        val listeLue = FloatingButtonSettings.buttons(ctx)
        val relibelles = listeLue.map { relibelle(ctx, it) }
        if (relibelles != listeLue) {
            FloatingButtonSettings.save(ctx, relibelles)
            FloatingButtonsOverlay.refresh(ctx)
        }
        val barresLues = FloatingButtonSettings.bars(ctx)
        val barresRelibellees = barresLues.map { b -> b.copy(items = b.items?.map { relibelle(ctx, it) }) }
        if (barresRelibellees != barresLues) {
            FloatingButtonSettings.saveBars(ctx, barresRelibellees)
            FloatingButtonsOverlay.refresh(ctx)
        }
    }

    /** [b] avec le nom de son raccourci dans la langue en cours ; un raccourci perso garde le sien. */
    private fun relibelle(ctx: Context, b: FloatingButton): FloatingButton {
        val nom = when (b.action) {
            ShortcutAction.CUSTOM.name -> CustomShortcutSettings.get(ctx, b.customId)?.name
            ShortcutAction.RUN_RULE.name -> RuleChooser.nom(ctx, b.customId)
            ShortcutAction.OPEN_CUSTOM_APP.name -> b.customId?.let { pkg ->
                runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
            }
            else -> libelle(b.action)
        }
        return nom?.let { b.copy(actionLabel = it) } ?: b
    }

    private fun libelle(action: String): String? = actions.firstOrNull { it.second.name == action }?.first

    // ── Profils ──────────────────────────────────────────────────────────────

    private fun construirePuces() {
        val ctx = fragment?.context ?: return
        profils = ProfileManager(ctx).getAll()
        enCours = ClusterConfigs.shown(profils, ActiveProfile.id(ctx), ProfileManager.defaultIdOf(ctx))?.id
        if (profils.none { it.id == profilRegle }) {
            // Profil réglé supprimé depuis : celui que suit l'écran conducteur.
            profilRegle = enCours
            if (visible) FloatingProfiles.editingId = profilRegle
        }
        puces = ProfileChips.construire(grilleProfils, profils, texte = { p -> textePuce(ctx, p) }) { id -> choisirProfil(id) }
        puces.forEach { (id, btn) -> ProfileChips.peindre(btn, id == profilRegle) }
    }

    /** Le nom, « en cours » pour le profil que suit l'écran conducteur, et combien de boutons et de barres. */
    private fun textePuce(ctx: Context, p: DrivingProfile): CharSequence = ProfileChips.texte(p.name,
        listOfNotNull(ctx.getString(R.string.settings_cluster_profile_current).takeIf { p.id == enCours },
            ctx.getString(R.string.floating_items_count, FloatingProfiles.buttonsOf(p).size + FloatingProfiles.barsOf(p).size)).joinToString(" · "))

    /** La puce du profil réglé suit ses bulles et ses barres. */
    private fun majPuce(ctx: Context) {
        val p = profils.firstOrNull { it.id == profilRegle } ?: return
        puces.firstOrNull { it.first == p.id }?.second?.text = textePuce(ctx, p)
    }

    private fun choisirProfil(id: String) {
        val ctx = fragment?.context ?: return
        if (id == profilRegle) return
        FloatingProfiles.flush(ctx)
        profilRegle = id
        if (visible) FloatingProfiles.editingId = id
        copieOuverte = false
        // Le style commun et les options restent ouverts ; un bouton, lui, est d'un seul profil.
        if (choisi != STYLE && choisi != OPTIONS) choisi = null
        if (visible) FloatingButtonSettings.mergeSingles(ctx)
        relibeller(ctx)
        puces.forEach { (pid, btn) -> ProfileChips.peindre(btn, pid == profilRegle) }
        peindreProfil(ctx)
        FloatingButtonsOverlay.suivreProfil(ctx)
    }

    /** L'interrupteur, la liste et le panneau du profil réglé. */
    private fun peindreProfil(ctx: Context) {
        majInterrupteur = true
        interrupteur.isChecked = FloatingButtonSettings.isEnabled(ctx)
        noteMasques.visibility = if (interrupteur.isChecked) View.GONE else View.VISIBLE
        majInterrupteur = false
        peindre()
    }

    // ── Colonne ──────────────────────────────────────────────────────────────

    private fun bouton(id: String?): FloatingButton? = id?.let { i -> FloatingButtonSettings.buttons(rows.ctx).firstOrNull { it.id == i } }
    private fun barre(id: String?): FloatingBar? = id?.let { i -> FloatingButtonSettings.bars(rows.ctx).firstOrNull { it.id == i } }

    private fun peindre() {
        peindreColonne()
        peindrePanneau()
    }

    /** Un réglage vient de changer : l'aperçu tout de suite, le panneau si demandé, l'écran un peu après. */
    private fun change(repeindre: Boolean) {
        if (repeindre) peindre() else choisi?.let { id -> apercus[id]?.let { peindreApercu(it, id) } }
        racine.removeCallbacks(rafraichir)
        racine.postDelayed(rafraichir, RAFRAICHIR_MS)
    }

    private fun choisir(id: String?) {
        if (id != choisi) editeurBarre.rang = 0
        choisi = id
        copieOuverte = false
        peindre()
    }

    private fun peindreColonne() {
        val ctx = rows.ctx
        val ids = FloatingButtonSettings.order(ctx)
        if (choisi != STYLE && choisi != OPTIONS && choisi !in ids) choisi = ids.firstOrNull()
        majPuce(ctx)
        colonne.removeAllViews()
        apercus.clear()
        ids.forEachIndexed { i, id ->
            val case = FrameLayout(ctx).apply {
                val on = id == choisi
                OverlayKit.fond(this, ctx.getColor(if (on) R.color.dash_accent_dim else R.color.dash_btn),
                    ctx.getColor(if (on) R.color.dash_accent else R.color.dash_border), rows.dp(if (on) 2f else 1f), rayon = rows.dp(14f).toFloat())
                setPadding(rows.dp(12f), 0, rows.dp(12f), 0)
                setOnClickListener { choisir(id) }
            }
            apercus[id] = case
            peindreApercu(case, id)
            colonne.addView(case, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, rows.dp(64f)).also { if (i > 0) it.topMargin = rows.dp(8f) })
        }
        colonne.addView(rows.rangee(rows.large(rows.bouton(ctx.getString(R.string.floating_add), null) { ajouter() }, 1f, 0f)),
            rows.dessus(if (ids.isEmpty()) 0f else 8f))
        colonne.addView(View(ctx).apply { setBackgroundColor(ctx.getColor(R.color.dash_border)) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, rows.dp(1f)).also { it.topMargin = rows.dp(12f); it.bottomMargin = rows.dp(4f) })
        for ((id, nom) in listOf(STYLE to R.string.floating_style_common, OPTIONS to R.string.floating_options))
            colonne.addView(rows.bouton(ctx.getString(nom), choisi == id) { choisir(id) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, rows.dp(64f)).also { it.topMargin = rows.dp(8f) })
    }

    /** Le bouton ou la barre en petit, avec son vrai style ; de taille fixe, pour garder la liste alignée. */
    private fun peindreApercu(case: FrameLayout, id: String) {
        val ctx = rows.ctx
        case.removeAllViews()
        val place = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL)
        bouton(id)?.let { b ->
            val petit = b.copy(size = 0, textSp = 15, widthDp = null, topBar = null)
            val titre = FloatingButtons.title(b, editeurBouton.nomParDefaut(b))
            case.contentDescription = titre
            val vue = TextView(ctx).also { v ->
                FloatingButtonsOverlay.peindre(v, petit,
                    if (BubbleInfo.isInfo(b)) FloatingButtonsOverlay.texteInfo(ctx, petit, BubbleInfo.UNKNOWN) else titre, deplacement = false)
                v.maxWidth = rows.dp(COLONNE_DP - 24f)
            }
            // Une valeur ou une icône seule ne dit pas ce qu'elle est : son nom à côté.
            val muet = if (BubbleInfo.isInfo(b)) BubbleInfo.style(b) != BubbleInfo.STYLE_LABEL else !BubbleIcon.showsTitle(b)
            if (!muet) case.addView(vue, place)
            else case.addView(rows.rangee(vue, TextView(ctx).apply {
                text = titre
                textSize = 16f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(ctx.getColor(R.color.text_secondary))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).also { it.marginStart = rows.dp(10f) }
            }), FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL))
        }
        barre(id)?.let { b ->
            val style = FloatingButtonSettings.styled(ctx, FloatingBars.look(b))
            val p = BubbleLook.paint(style, style.color ?: BubbleColors.DEFAULT, null)
            case.contentDescription = nomBarre(b)
            case.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                OverlayKit.fond(this, p.background, p.border ?: android.graphics.Color.TRANSPARENT, if (p.border != null) rows.dp(2f) else 0, rayon = rows.dp(22f).toFloat())
                setPadding(rows.dp(14f), 0, rows.dp(14f), 0)
                val icones = FloatingBars.items(b)
                icones.take(APERCU_ICONES).forEachIndexed { i, x ->
                    val ic = BubbleIcons.forBar(ctx, x)
                    addView(ImageView(ctx).apply {
                        setImageDrawable(ic.drawable)
                        if (ic.tint) imageTintList = android.content.res.ColorStateList.valueOf(p.text)
                    }, LinearLayout.LayoutParams(rows.dp(28f), rows.dp(28f)).also { if (i > 0) it.marginStart = rows.dp(12f) })
                }
                if (icones.size > APERCU_ICONES) addView(TextView(ctx).apply {
                    text = "+${icones.size - APERCU_ICONES}"
                    textSize = 15f
                    setTextColor(p.text)
                    setPadding(rows.dp(10f), 0, 0, 0)
                })
            }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, rows.dp(44f), Gravity.CENTER_VERTICAL))
        }
    }

    /** Une barre porte le nom de son premier élément, et le nombre des autres : « Android Auto / CarPlay + 2 ». */
    private fun nomBarre(b: FloatingBar): String =
        editeurBouton.nomParDefaut(FloatingBars.items(b).first()) + " + ${FloatingBars.items(b).size - 1}"

    /** Le raccourci ou l'information d'abord (2026-12-24) : le titre en découle, rien à taper. */
    private fun ajouter() = editeurBouton.choisirNouveau(R.string.floating_new_button, { action, nom, perso ->
        val b = FloatingButtonSettings.add(rows.ctx, action.name)
        FloatingButtonSettings.update(rows.ctx, b.copy(actionLabel = nom, customId = perso))
        ajoute(b.id)
    }, { cle -> ajoute(FloatingButtonSettings.addInfo(rows.ctx, cle).id) })

    /** Un deuxième élément : le bouton choisi devient une barre, à sa place et avec son style. */
    private fun ajouterElement() = editeurBarre.choisirElement { nouveau ->
        val b = bouton(choisi) ?: return@choisirElement
        // Un bouton-icône sans choix montre l'icône de son application, sinon un doigt : elle ne change pas.
        val icone = BubbleIcon.resolve(b, BubbleIcons.apps(rows.ctx, b)).takeIf { BubbleIcon.isIcon(b) && BubbleIcon.symbolName(it) != null }
        val r = FloatingMerge.toBar(b, nouveau, icone)
        if (!editeurBarre.tient(r)) return@choisirElement editeurBarre.refuser()
        FloatingButtonSettings.buttonToBar(rows.ctx, r)
        editeurBarre.rang = 1
        change(true)
    }

    private fun ajoute(id: String) {
        onglet = 0
        choisir(id)
        FloatingButtonsOverlay.refresh(rows.ctx)
    }

    private fun dire(message: Int) = Toast.makeText(rows.ctx, message, Toast.LENGTH_SHORT).show()

    /** La liste des raccourcis. Raccourci perso, automatisation ou application : on choisit ensuite lequel. */
    private fun choisirAction(actuelle: String?, dejaPerso: String?, surRien: (() -> Unit)?, surChoix: (ShortcutAction, String, String?) -> Unit) {
        val ctx = fragment?.context ?: return
        AppDialog.choisir(ctx, ctx.getString(R.string.floating_choose_action),
            actions.map { (nom, a) -> AppDialog.Choix(nom, icone = ctx.getDrawable(ShortcutIcons.of(a)), teinte = true) },
            annuler = ctx.getString(android.R.string.cancel),
            choisi = actions.indexOfFirst { it.second.name == actuelle }, compact = true,
            aucun = surRien?.let { ctx.getString(R.string.floating_tap_none) }, onAucun = { surRien?.invoke() }) { rang ->
            val (nom, action) = actions[rang]
            when (action) {
                // L'appli lancée : son paquet est gardé comme l'id d'un raccourci perso, son nom sert de titre.
                ShortcutAction.OPEN_CUSTOM_APP -> choisirApp?.invoke(dejaPerso) { paquet, nomAppli -> surChoix(action, nomAppli, paquet) }
                ShortcutAction.CUSTOM -> CustomShortcutDialog.choisir(ctx, dejaPerso) { c -> surChoix(action, c.name, c.id) }
                ShortcutAction.RUN_RULE -> RuleChooser.choisir(ctx, dejaPerso) { r -> surChoix(action, r.name, r.id) }
                else -> surChoix(action, nom, null)
            }
        }
    }

    // ── Panneau ──────────────────────────────────────────────────────────────

    private fun peindrePanneau() {
        panneau.removeAllViews()
        val b = bouton(choisi)
        val r = barre(choisi)
        when {
            choisi == STYLE -> panneauStyle()
            choisi == OPTIONS -> panneauOptions()
            b != null -> {
                entete(FloatingButtons.title(b, editeurBouton.nomParDefaut(b)), b.showIn) { regle ->
                    bouton(choisi)?.let { FloatingButtonSettings.update(rows.ctx, it.copy(showIn = regle)) }
                }
                when (onglet) {
                    0 -> editeurBouton.contenu(panneau, b)
                    1 -> editeurBouton.taille(panneau, b)
                    else -> ongletStyle(BubbleStyles.isOwn(b), { bouton(choisi)?.let(BubbleStyles::of) ?: BubbleStyle() }) { s ->
                        bouton(choisi)?.let { x -> FloatingButtonSettings.update(rows.ctx, appliquer(s, { BubbleStyles.common(x) }, { BubbleStyles.own(x, it) })) }
                    }
                }
            }
            r != null -> {
                entete(nomBarre(r), r.showIn) { regle ->
                    barre(choisi)?.let { FloatingButtonSettings.updateBar(rows.ctx, it.copy(showIn = regle)) }
                }
                when (onglet) {
                    0 -> { editeurBarre.contenu(panneau, r); panneau.addView(rows.note(places(r)), rows.dessus(10f)) }
                    1 -> editeurBarre.taille(panneau, r)
                    else -> ongletStyle(BubbleStyles.isOwn(r), { barre(choisi)?.let(BubbleStyles::of) ?: BubbleStyle() }) { s ->
                        barre(choisi)?.let { x -> FloatingButtonSettings.updateBar(rows.ctx, appliquer(s, { BubbleStyles.common(x) }, { BubbleStyles.own(x, it) })) }
                    }
                }
            }
            else -> {
                panneau.addView(rows.titre(rows.ctx.getString(R.string.floating_empty_title)), rows.dessus(6f))
                panneau.addView(rows.note(rows.ctx.getString(R.string.floating_empty)), rows.dessus(6f))
            }
        }
    }

    private fun <T> appliquer(s: BubbleStyle?, commun: () -> T, propre: (BubbleStyle) -> T): T = if (s == null) commun() else propre(s)

    /** Le nom de l'élément, où il s'affiche, Dupliquer et Supprimer, puis ses trois onglets. */
    private fun entete(nom: String, regle: ShowIn?, surRegle: (ShowIn?) -> Unit) {
        val ctx = rows.ctx
        panneau.addView(rows.rangee(
            rows.titre(nom).also { it.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).also { p -> p.marginEnd = rows.dp(12f) } },
            rows.ajuste(rows.menu(ctx.getString(R.string.floating_show_in, ShowAppsDialog.summary(ctx, regle, ::applis))) {
                ShowAppsDialog.show(ctx, nom, regle, applis()) { surRegle(it); change(true) }
            }.also { it.maxWidth = rows.dp(560f) }),
            rows.ajuste(rows.bouton(ctx.getString(R.string.floating_duplicate), null) { dupliquer() }),
            rows.ajuste(rows.bouton(ctx.getString(R.string.floating_delete), null) { supprimer() }, 0f)))
        panneau.addView(rows.rangee(*listOf(R.string.floating_field_content, R.string.floating_tab_size, R.string.floating_tab_style).mapIndexed { i, id ->
            rows.large(rows.bouton(ctx.getString(id), i == onglet) { onglet = i; peindrePanneau() }, 1f, if (i < 2) 4f else 0f)
        }.toTypedArray()), rows.dessus(8f))
    }

    private fun dupliquer() {
        val id = choisi ?: return
        val copie = if (barre(id) != null) FloatingButtonSettings.duplicateBar(rows.ctx, id)?.id else FloatingButtonSettings.duplicate(rows.ctx, id)?.id
        choisir(copie ?: return)
        FloatingButtonsOverlay.refresh(rows.ctx)
    }

    private fun supprimer() {
        val id = choisi ?: return
        if (barre(id) != null) FloatingButtonSettings.removeBar(rows.ctx, id) else FloatingButtonSettings.remove(rows.ctx, id)
        choisir(null)
        FloatingButtonsOverlay.refresh(rows.ctx)
    }

    /**
     * Style commun, ou le sien : « Personnalisé » part du style commun du moment, « Commun » oublie ses
     * réglages. [ecrire] : le nouveau style de l'élément, `null` = le style commun.
     */
    private fun ongletStyle(propre: Boolean, lire: () -> BubbleStyle, ecrire: (BubbleStyle?) -> Unit) {
        val ctx = rows.ctx
        rows.choix(panneau, R.string.floating_tab_style, listOf(
            Triple(ctx.getString(R.string.floating_style_follow), !propre) { if (propre) { ecrire(null); change(true) } },
            Triple(ctx.getString(R.string.floating_style_own), propre) { if (!propre) { ecrire(FloatingButtonSettings.commonStyle(ctx)); change(true) } },
        ))
        // Un élément d'avant peut n'avoir pas de couleur à lui : celle du style commun, qu'il montre.
        if (propre) rows.style(panneau, { lire().let { it.copy(color = it.color ?: FloatingButtonSettings.commonStyle(ctx).color) } },
            { ecrire(it); change(false) }) { change(true) }
        else {
            panneau.addView(rows.note(ctx.getString(R.string.floating_style_follows)), rows.dessus(12f))
            panneau.addView(rows.rangee(rows.ajuste(rows.bouton(ctx.getString(R.string.floating_style_edit), null) { choisir(STYLE) }, 0f)), rows.dessus(8f))
        }
    }

    private fun panneauStyle() {
        val ctx = rows.ctx
        val tous = FloatingButtonSettings.buttons(ctx).map(BubbleStyles::isOwn) + FloatingButtonSettings.bars(ctx).map(BubbleStyles::isOwn)
        panneau.addView(rows.titre(ctx.getString(R.string.floating_style_common)), rows.dessus(6f))
        panneau.addView(rows.note(ctx.getString(R.string.floating_style_common_note, tous.count { !it }, tous.size)), rows.dessus(4f))
        rows.style(panneau, { FloatingButtonSettings.commonStyle(ctx) }, {
            FloatingButtonSettings.setCommonStyle(ctx, it)
            apercus.forEach { (id, case) -> peindreApercu(case, id) }
            change(false)
        }) { change(true) }
    }

    /** Applications où la place de la barre est retenue. */
    private fun places(b: FloatingBar): String {
        val ctx = rows.ctx
        val pm = ctx.packageManager
        val noms = b.places.orEmpty().keys.map { p ->
            runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)
        }.distinct()
        return if (noms.isEmpty()) ctx.getString(R.string.floating_bar_places_none)
            else ctx.getString(R.string.floating_bar_places, noms.joinToString(", "))
    }

    // ── Options ──────────────────────────────────────────────────────────────

    private fun panneauOptions() {
        val ctx = rows.ctx
        fun phrase(id: Int) = TextView(ctx).apply {
            setText(id)
            textSize = 19f
            setTextColor(ctx.getColor(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).also { it.marginEnd = rows.dp(12f) }
        }
        panneau.addView(rows.titre(ctx.getString(R.string.floating_options)), rows.dessus(6f))
        panneau.addView(rows.rangee(phrase(R.string.floating_hide_reverse), SegmentSwitch(ctx).apply {
            id = R.id.switch_floating_reverse
            isChecked = FloatingButtonSettings.hideInReverse(ctx)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            setOnCheckedChangeListener { _, on ->
                FloatingButtonSettings.setHideInReverse(ctx, on)
                FloatingButtonsOverlay.refresh(ctx)
            }
        }), rows.dessus(10f))
        panneau.addView(rows.rangee(phrase(R.string.floating_reset), rows.ajuste(rows.bouton(ctx.getString(R.string.floating_reset_btn), null) {
            FloatingButtonSettings.resetPositions(ctx)
            FloatingButtonsOverlay.refresh(ctx)
            dire(R.string.floating_reset_done)
        }, 0f)), rows.dessus(10f))
        panneau.addView(rows.note(ctx.getString(R.string.floating_places_note)), rows.dessus(2f))
        val source = profils.firstOrNull { it.id == profilRegle }
        if (source != null && profils.size >= 2) panneauCopie(source)
        panneau.addView(rows.note(ctx.getString(R.string.floating_state_on)), rows.dessus(14f))
        panneau.addView(rows.note(ctx.getString(R.string.floating_profiles_info)), rows.dessus(6f))
    }

    /** « Copier ces boutons vers… » : les profils choisis reçoivent les boutons et les barres d'ici. */
    private fun panneauCopie(source: DrivingProfile) {
        val ctx = rows.ctx
        if (!copieOuverte) {
            panneau.addView(rows.rangee(rows.ajuste(rows.bouton(ctx.getString(R.string.floating_copy), null) {
                if (FloatingButtonSettings.buttons(ctx).isEmpty() && FloatingButtonSettings.bars(ctx).isEmpty()) return@bouton dire(R.string.floating_copy_empty)
                copieVers = emptySet()
                copieOuverte = true
                peindrePanneau()
            }, 0f)), rows.dessus(12f))
            return
        }
        panneau.addView(TextView(ctx).apply {
            text = ctx.getString(R.string.floating_copy_info, source.name)
            textSize = 19f
            setTextColor(ctx.getColor(R.color.text_primary))
        }, rows.dessus(14f))
        val grille = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        var cibles: List<Pair<String, MaterialButton>> = emptyList()
        cibles = ProfileChips.construire(grille, profils.filter { it.id != source.id }, texte = { p -> ProfileChips.texte(p.name, null) }) { id ->
            copieVers = if (id in copieVers) copieVers - id else copieVers + id
            cibles.forEach { (pid, btn) -> ProfileChips.peindre(btn, pid in copieVers) }
        }
        cibles.forEach { (id, btn) -> ProfileChips.peindre(btn, id in copieVers) }
        panneau.addView(grille, rows.dessus(8f))
        panneau.addView(rows.rangee(
            rows.ajuste(rows.bouton(ctx.getString(R.string.floating_copy_go), null) { copier(source) }),
            rows.ajuste(rows.bouton(ctx.getString(android.R.string.cancel), null) { copieOuverte = false; peindrePanneau() }),
            rows.note(ctx.getString(R.string.floating_copy_note)).also { it.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) },
        ), rows.dessus(8f))
    }

    private fun copier(source: DrivingProfile) {
        val ctx = rows.ctx
        if (copieVers.isEmpty()) return dire(R.string.floating_copy_choose)
        val noms = profils.filter { it.id in copieVers }.joinToString { it.name }
        FloatingProfiles.copyTo(ctx, source.id, copieVers)
        Toast.makeText(ctx, ctx.getString(R.string.floating_copy_done, noms), Toast.LENGTH_SHORT).show()
        copieOuverte = false
        // Les puces disent combien de bulles a chaque profil.
        construirePuces()
        peindrePanneau()
    }

    private companion object {
        const val STYLE = "#style"
        const val OPTIONS = "#options"
        /** Largeur de la colonne de gauche. */
        const val COLONNE_DP = 300f
        /** Icônes montrées dans l'aperçu d'une barre ; les autres sont comptées. */
        const val APERCU_ICONES = 5
        /** Délai avant de reposer les bulles à l'écran après un changement. */
        const val RAFRAICHIR_MS = 400L
    }
}
