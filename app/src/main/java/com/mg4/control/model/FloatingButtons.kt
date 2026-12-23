package com.mg4.control.model

import kotlin.math.abs

/**
 * Boutons de raccourci flottants (2026-10-23) — les règles, sans Android.
 *
 * L'utilisateur pose des bulles par-dessus toutes les applications : appui COURT = le raccourci
 * associé (même chemin que les raccourcis du volant), appui LONG = la déplacer. Il choisit
 * l'action, la taille de la bulle (curseur à trois repères aimantés, valeurs intermédiaires
 * permises), la taille du texte et, s'il le veut, le titre — par défaut le nom du raccourci, qui
 * suit l'action tant qu'il n'a pas été modifié (le clavier tactile est peu pratique en voiture).
 *
 * Positions : le CENTRE de la bulle, en proportion de l'écran — la bulle garde sa place quelle
 * que soit la taille de l'écran ou la sienne.
 */
data class FloatingButton(
    val id: String,
    /** [ShortcutAction.name] ; un nom inconnu (action retirée) rend la bulle inerte. */
    val action: String,
    /** Titre saisi à la main ; `null` = le nom du raccourci, qui suit l'action. */
    val customTitle: String? = null,
    /**
     * Nom du raccourci, dans la langue de l'appli : retenu au choix de l'action et remis à jour à
     * chaque ouverture de la page de réglage — le service n'a pas la liste des libellés.
     */
    val actionLabel: String = "",
    /** Taille de la bulle, 0 à 100 ([FloatingButtons.heightDp]). */
    val size: Int = FloatingButtons.SIZE_DEFAULT,
    /** Taille du texte, en sp. */
    val textSp: Int = FloatingButtons.TEXT_DEFAULT,
    val x: Float = 0.92f,
    val y: Float = 0.5f,
    /**
     * Bouton de la barre noire du haut (2026-10-24) : à la hauteur de la barre. [x] est alors le
     * centre en proportion de la largeur de l'écran réel ([FloatingButtons.TOP_AUTO] : place à choisir
     * à la pose), [y] ne sert plus. `null` = bouton sur l'écran. Plus une option depuis le 2026-12-22 :
     * c'est l'endroit où l'utilisateur lâche la bulle qui le décide.
     */
    val topBar: Boolean? = null,
    /** Texte en gras (2026-10-24, sa demande) ; `null` = normal. */
    val bold: Boolean? = null,
    /** Raccourci perso lancé ([action] = CUSTOM, issue #172) ; son nom sert de [actionLabel]. */
    val customId: String? = null,
    /** Couleur de la bulle, ARGB (2026-11-04) ; `null` = la couleur générale ([BubbleColors]). */
    val color: Int? = null,
    // Apparence (issue #230, 2026-11-09), par bulle ; `null` = comme avant la fonction ([BubbleLook]).
    /** Opacité du fond, 0 à 100 ; `null` = [BubbleLook.OPACITY_DEFAULT]. */
    val opacity: Int? = null,
    /** Fond : [BubbleLook.FILL_DARK], [BubbleLook.FILL_TINT], [BubbleLook.FILL_LIGHT] ou [BubbleLook.FILL_BLACK] ; `null` = sombre. */
    val fill: String? = null,
    /** Bordure de la couleur de la bulle ; `null` = oui. */
    val border: Boolean? = null,
    /** Atténuée au repos ([BubbleLook.DIM_ALPHA] après [BubbleLook.DIM_AFTER_MS]) ; `null` = non. */
    val dimIdle: Boolean? = null,
    /**
     * Largeur fixe, en dp (issue #222, 2026-11-14) : la bulle ne change plus de largeur avec sa
     * valeur (« 6 °C » / « −3,5 °C ») ; `null` = automatique, la largeur de son texte.
     */
    val widthDp: Int? = null,
    // Bulle d'information (issue #236, 2026-11-10) ; `null` partout = bulle-titre d'avant ([BubbleInfo]).
    /** Information affichée : nom d'un [RuleSignal], [BubbleInfo.TIME] ou clé de [ClusterInfo] ; `null` = le titre. */
    val info: String? = null,
    /** [BubbleInfo.STYLE_VALUE], [BubbleInfo.STYLE_LABEL] (défaut) ou [BubbleInfo.STYLE_ICON]. */
    val infoStyle: String? = null,
    /** Au toucher : `false` = rien (affichage seul) ; `null` = l'action, comme avant. */
    val tapAction: Boolean? = null,
    // Bulle-icône (2026-11-17) ; `null` partout = comme avant ([BubbleIcon]).
    /** Contenu « Icône » : la bulle montre une icône à la place du titre ; `null` = non. */
    val iconContent: Boolean? = null,
    /** Bulle-icône : le titre en plus de l'icône ; `null` = l'icône seule. */
    val iconTitle: Boolean? = null,
    /**
     * Icône choisie : [BubbleIcon.APP_PREFIX] + paquet (l'icône d'une appli) ou [BubbleIcon.SYM_PREFIX]
     * + nom d'un symbole. `null` = celle par défaut (l'appli lancée, ou l'icône de l'information).
     */
    val icon: String? = null,
    // Compteurs de trajet dans une bulle (2026-11-22) ; `null` partout = comme sur l'écran conducteur
    // par défaut : unité par défaut, énergie brute, depuis READY.
    /** Unité d'un compteur de trajet ou de la consommation en direct ([ClusterInfo.units]). */
    val unit: String? = null,
    /** Énergie consommée nette (récupération déduite) ; `null` = brute. */
    val net: Boolean? = null,
    /** Période ([TripPeriod.key]) ; `null` = depuis READY. */
    val period: String? = null,
    /** « Durée depuis READY » avec ses secondes (issue #329, 2026-12-22) ; `null` = oui, comme avant. */
    val seconds: Boolean? = null,
    /**
     * Place retenue par application (issue #328, 2026-12-22), voir [FloatingPlaces] ; [x] et [y] restent
     * la dernière place utilisée. `null` = la même partout, comme avant.
     */
    val places: Map<String, FloatingPlace>? = null,
    /** Son propre style (`true`) ou le style commun (`false`) ; `null` = jamais choisi ([BubbleStyles.isOwn]). */
    val ownStyle: Boolean? = null,
    /** Applications où elle s'affiche ([ShowApps]) ; `null` = partout. */
    val showIn: ShowIn? = null,
    /** Rang dans la liste de la page, boutons et barres mêlés ([FloatingMerge.order]) ; `null` = à la suite. */
    val pos: Int? = null,
)

object FloatingButtons {

    const val SIZE_DEFAULT = 50
    const val TEXT_MIN = 10
    /** 40 depuis le 2026-10-24 (30 avant) : texte plus grand demandé après essai. */
    const val TEXT_MAX = 40
    const val TEXT_DEFAULT = 16
    /** Assez pour « Clim : A/C (ON/OFF) » (19), sur deux lignes au plus. */
    const val TITLE_MAX = 24

    /** Repères du curseur de taille : Petit, Moyen, Grand. */
    val SIZE_PRESETS = listOf(0, 50, 100)
    /** À moins de ce nombre de crans d'un repère, le curseur s'y cale. */
    const val SIZE_SNAP = 3

    /** Valeur de taille retenue : le repère le plus proche s'il est à portée, sinon la valeur même. */
    fun snapSize(value: Int): Int {
        val v = value.coerceIn(0, 100)
        return SIZE_PRESETS.firstOrNull { abs(it - v) <= SIZE_SNAP } ?: v
    }

    /** Rang du repère (0 Petit, 1 Moyen, 2 Grand) si [size] en est un ; `null` entre deux. */
    fun presetIndex(size: Int): Int? = SIZE_PRESETS.indexOf(size).takeIf { it >= 0 }

    /** Hauteur de la bulle, en dp : 44 (Petit) à 96 (Grand). */
    fun heightDp(size: Int): Float = 44f + 0.52f * size.coerceIn(0, 100)

    /** Largeur minimale : une bulle étroite resterait difficile à toucher. */
    fun minWidthDp(size: Int): Float = heightDp(size) * 1.6f

    fun clampText(sp: Int): Int = sp.coerceIn(TEXT_MIN, TEXT_MAX)

    // ── Barre du haut (2026-10-24) ───────────────────────────────────────────

    /**
     * Texte au plus, dans la barre : la bulle n'y a que la hauteur de la barre (36 dp sur SWI133,
     * moins les marges), soit une ligne de 22 sp. 14 au premier essai : trop petit (2026-10-24).
     */
    const val TOP_TEXT_MAX = 22
    /**
     * Largeur gardée libre au centre de la barre : la languette de la clim — la même que la zone
     * clim pendant Android Auto / CarPlay, pour qu'ils ne se gênent jamais.
     */
    const val TOP_HVAC_DP = 320f
    /** Écart gardé avec les bords de la barre, la languette et les boutons voisins. */
    const val TOP_GAP_DP = 6f
    /** Marge en haut et en bas de la bulle, dans la barre. */
    const val TOP_INSET_DP = 2f
    /** [FloatingButton.x] d'un bouton dont la place dans la barre est à choisir à la pose. */
    const val TOP_AUTO = -1f

    fun inTopBar(button: FloatingButton): Boolean = button.topBar == true

    /**
     * Bulle déplacée, haut à [top] px de l'écran réel : est-elle dans la barre noire de [barH] px ?
     * Elle y entre au-dessus du milieu de la barre et n'en sort que sous elle : un glissé de côté un
     * peu de travers ne l'en fait pas tomber.
     */
    fun inBarWhileMoving(top: Float, barH: Int, inBar: Boolean): Boolean = if (inBar) top <= barH else top < barH / 2f

    /** Taille du texte affichée : bornée, et [TOP_TEXT_MAX] au plus dans la barre. */
    fun textFor(button: FloatingButton): Int =
        clampText(button.textSp).let { if (inTopBar(button)) it.coerceAtMost(TOP_TEXT_MAX) else it }

    /** La languette de la clim, en px, dans une barre de [barW] px : [zoneW] px au centre. */
    fun topBarHvac(barW: Float, zoneW: Float): ClosedFloatingPointRange<Float> =
        (barW / 2f - zoneW / 2f)..(barW / 2f + zoneW / 2f)

    /**
     * Bord gauche (px) d'un bouton déjà placé, hors glissé (2026-11-21, discussion #252) : sa place
     * enregistrée [want], seulement ramenée dans la barre de [barW] px. Pas d'évitement des voisins :
     * la place a été choisie sans chevauchement pendant le glissé, et pousser ici faisait dépendre la
     * place de l'ordre de pose — la bulle se décalait de quelques px, puis cette place était gardée.
     */
    fun topBarExact(want: Float, w: Float, barW: Float): Float = want.coerceIn(0f, (barW - w).coerceAtLeast(0f))

    /**
     * Origine possible des fenêtres de la barre (issue #266, 2026-11-22) : 0 (menu caché, ou à droite
     * en conduite à droite) ou la largeur du menu affiché à gauche, [railPx]. Toute autre mesure vient
     * d'une fenêtre qu'Android a ramenée dans sa zone : la suivre décalait toutes les bulles, qui se
     * faisaient ramener à leur tour — elles filaient vers la droite, un pas par seconde.
     */
    fun plausibleTopOffset(measured: Int, railPx: Int): Boolean = measured == 0 || measured == railPx

    /**
     * Bord gauche (px) d'un bouton de [w] px dans une barre de [barW] px : au plus près de [want],
     * sans toucher [bloques] (la languette, les boutons voisins) ni les bords, à [gap] près. Pendant
     * le glissé, le bouton saute ainsi par-dessus ce qu'il ne doit pas recouvrir. Plus aucune place
     * libre : [want] ramené dans la barre — un chevauchement plutôt qu'un bouton perdu.
     */
    fun placeInTopBar(
        want: Float, w: Float, barW: Float, bloques: List<ClosedFloatingPointRange<Float>>, gap: Float,
    ): Float {
        val obstacles = bloques.map { (it.start - gap)..(it.endInclusive + gap) }.sortedBy { it.start }
        val libres = mutableListOf<ClosedFloatingPointRange<Float>>()
        var debut = gap
        for (o in obstacles) {
            if (o.start > debut) libres += debut..o.start
            debut = maxOf(debut, o.endInclusive)
        }
        if (barW - gap > debut) libres += debut..(barW - gap)
        return libres.filter { it.endInclusive - it.start >= w }
            .map { want.coerceIn(it.start, it.endInclusive - w) }
            .minByOrNull { abs(it - want) }
            ?: want.coerceIn(0f, (barW - w).coerceAtLeast(0f))
    }

    /** Titre affiché : celui saisi, ou le nom du raccourci ([actionLabel]). */
    fun title(button: FloatingButton, actionLabel: String): String =
        button.customTitle?.trim()?.takeIf { it.isNotEmpty() } ?: actionLabel

    /**
     * Titre à enregistrer après saisie : vide ou identique au nom du raccourci = « suit l'action »
     * (`null`), sinon le texte, coupé à [TITLE_MAX].
     */
    fun customTitleFor(typed: String, actionLabel: String): String? {
        val t = typed.trim().take(TITLE_MAX)
        return t.takeIf { it.isNotEmpty() && it != actionLabel }
    }

    /** Bulles par colonne, à leur place d'origine. */
    private const val PAR_COLONNE = 6
    private const val COLONNES = 7

    /**
     * Place d'une nouvelle bulle : en colonne sur la droite, sous les précédentes, puis dans la colonne
     * d'à côté — plus de limite de nombre depuis le 2026-12-22.
     */
    fun defaultPosition(index: Int): Pair<Float, Float> =
        0.92f - 0.14f * (index / PAR_COLONNE % COLONNES) to 0.22f + 0.13f * (index % PAR_COLONNE)

    /**
     * Place d'une copie : la première libre après ([x], [y]), par pas de [stepY] vers le bas (puis en
     * repartant du haut), puis de [stepX] vers la gauche. [taken] : les places prises, la sienne comprise.
     */
    fun freeNear(x: Float, y: Float, stepX: Float, stepY: Float, taken: List<Pair<Float, Float>>): Pair<Float, Float> {
        fun ramener(v: Float) = BORD + ((v - BORD) % PLAGE + PLAGE) % PLAGE
        for (colonne in 0..COLONNES) for (rang in 0..COLONNES) {
            if (colonne == 0 && rang == 0) continue
            val cx = if (colonne == 0) x else ramener(x - stepX * colonne)
            val cy = if (rang == 0) y else ramener(y + stepY * rang)
            if (taken.none { abs(it.first - cx) < stepX / 2 && abs(it.second - cy) < stepY / 2 }) return cx to cy
        }
        return x to ramener(y + stepY)
    }

    /** Centres possibles d'une copie : de [BORD] à [BORD] + [PLAGE]. */
    private const val BORD = 0.07f
    private const val PLAGE = 0.86f

    /**
     * Coin haut-gauche (px) d'une bulle de [w]×[h] dont le centre est en ([cx], [cy]) (proportions),
     * gardée entière dans un écran de [ecranW]×[ecranH].
     */
    fun topLeft(cx: Float, cy: Float, w: Int, h: Int, ecranW: Int, ecranH: Int): Pair<Int, Int> {
        val x = (cx * ecranW - w / 2f).toInt().coerceIn(0, (ecranW - w).coerceAtLeast(0))
        val y = (cy * ecranH - h / 2f).toInt().coerceIn(0, (ecranH - h).coerceAtLeast(0))
        return x to y
    }

    /**
     * Largeur où une bulle peut aller, en px (2026-12-22) : celle que laisse l'application à l'écran,
     * [frame], menu de gauche masqué compris. La taille annoncée par Android, [size], retire toujours
     * ce menu : en plein écran, une bulle s'arrêtait à sa largeur du bord droit. Une mesure impossible
     * (hors de [size]..[real]) est écartée.
     */
    fun usableWidth(frame: Int, size: Int, real: Int): Int = if (frame in size..real) frame else size

    /** Centre (proportions) d'une bulle posée en ([x], [y]) px — l'inverse de [topLeft]. */
    fun centre(x: Int, y: Int, w: Int, h: Int, ecranW: Int, ecranH: Int): Pair<Float, Float> =
        ((x + w / 2f) / ecranW.coerceAtLeast(1)).coerceIn(0f, 1f) to
            ((y + h / 2f) / ecranH.coerceAtLeast(1)).coerceIn(0f, 1f)

    /** Fenêtre du halo, en px : position à l'écran et taille. */
    data class HaloFrame(val left: Int, val top: Int, val width: Int, val height: Int)

    /**
     * Fenêtre du halo d'une bulle posée en ([x], [y]) px (2026-10-23) : la bulle agrandie de [marge]
     * de chaque côté, rognée aux bords de l'écran — l'anneau d'une bulle collée au bord est coupé,
     * plutôt que décalé par le gestionnaire de fenêtres.
     */
    fun haloFrame(x: Int, y: Int, w: Int, h: Int, marge: Int, ecranW: Int, ecranH: Int): HaloFrame {
        val gauche = (x - marge).coerceAtLeast(0)
        val haut = (y - marge).coerceAtLeast(0)
        val droite = (x + w + marge).coerceAtMost(ecranW)
        val bas = (y + h + marge).coerceAtMost(ecranH)
        return HaloFrame(gauche, haut, (droite - gauche).coerceAtLeast(1), (bas - haut).coerceAtLeast(1))
    }

    /** Rapport engagé en marche arrière, valeur SAIC (P = 1, R = 2, N = 3, D = 4 ; R à confirmer). */
    const val GEAR_REVERSE = 2
}
