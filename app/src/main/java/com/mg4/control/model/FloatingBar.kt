package com.mg4.control.model

/**
 * Place d'une bulle ou d'une barre : son CENTRE, en proportion de l'écran, comme [FloatingButton.x].
 */
data class FloatingPlace(
    val x: Float,
    val y: Float,
    /**
     * Sur la barre noire du haut (2026-12-22) : [x] et [y] sont alors en proportion de l'écran RÉEL,
     * menu et barre compris. Déduit de l'endroit où l'utilisateur lâche ; `null` = sur l'écran.
     */
    val top: Boolean? = null,
)

/**
 * Place retenue par application (issue #328, 2026-12-22) : quand l'utilisateur lâche une bulle ou une
 * barre, sa place est gardée pour l'application au premier plan, sans aucun réglage. Dans une
 * application où elle n'a jamais été déplacée, elle prend la DERNIÈRE place où elle a été lâchée
 * (sa décision) — celle de [FloatingButton.x] / [FloatingBar.x]. Les règles, sans Android.
 */
object FloatingPlaces {

    /** Où se met une bulle dans [app] : sa place retenue, sinon la dernière utilisée, [last]. */
    fun of(last: FloatingPlace, places: Map<String, FloatingPlace>?, app: String?): FloatingPlace =
        app?.let { places?.get(it) } ?: last

    /** Dernière place utilisée d'une bulle, d'une barre. */
    fun last(b: FloatingButton) = FloatingPlace(b.x, b.y, b.topBar.takeIf { it == true })
    fun last(b: FloatingBar) = FloatingPlace(b.x, b.y, b.topBar.takeIf { it == true })

    /** [b] mise en [place]. */
    fun at(b: FloatingButton, place: FloatingPlace) = b.copy(x = place.x, y = place.y, topBar = place.top.takeIf { it == true })
    fun at(b: FloatingBar, place: FloatingPlace) = b.copy(x = place.x, y = place.y, topBar = place.top.takeIf { it == true })

    /** Les places après un lâcher en [place] dans [app] ; application inconnue : inchangées. */
    fun moved(places: Map<String, FloatingPlace>?, app: String?, place: FloatingPlace): Map<String, FloatingPlace>? =
        if (app == null) places else places.orEmpty() + (app to place)
}

/**
 * Barre flottante (issue #328, 2026-12-22, maquette validée le même jour) : plusieurs icônes sur un
 * même fond, chacune avec son raccourci. Elle se déplace d'un bloc par un appui long n'importe où ;
 * entre deux icônes, un toucher ne déclenche rien. Pas de limite d'icônes ni de barres, mais une
 * barre doit tenir dans l'écran ([FloatingBars.fits]).
 *
 * Informations (2026-12-24, maquette A validée) : un élément est un raccourci, ou une information
 * comme celles des bulles ([BubbleInfo]) — sa case est aussi haute, mais plus large.
 *
 * Tout est facultatif, pour Gson ; `null` = la valeur par défaut.
 */
data class FloatingBar(
    val id: String,
    /**
     * Les éléments, dans l'ordre : des bulles-icônes dont seuls l'action, l'icône et le nom servent, ou
     * des bulles d'information ([FloatingButton.info]) avec leurs réglages.
     */
    val items: List<FloatingButton>? = null,
    /** Icônes les unes sous les autres ; `null` = côte à côte. */
    val vertical: Boolean? = null,
    /** Côté d'une icône, en dp ([FloatingBars.size]). */
    val sizeDp: Int? = null,
    /** Écart entre deux icônes, en dp ([FloatingBars.gap]). */
    val gapDp: Int? = null,
    /** Dernière place où la barre a été lâchée : son centre, en proportion de l'écran. */
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    /** Dernière place sur la barre noire du haut ([FloatingPlace.top]) ; la barre garde sa taille. */
    val topBar: Boolean? = null,
    /** Place retenue par application (paquet), voir [FloatingPlaces]. */
    val places: Map<String, FloatingPlace>? = null,
    // Apparence de toute la barre, mêmes réglages que les bulles ([BubbleLook]).
    val color: Int? = null,
    val opacity: Int? = null,
    val fill: String? = null,
    val border: Boolean? = null,
    val dimIdle: Boolean? = null,
    /** Voir [FloatingButton.ownStyle]. */
    val ownStyle: Boolean? = null,
    /** Applications où elle s'affiche ([ShowApps]) ; `null` = partout. */
    val showIn: ShowIn? = null,
    /** Voir [FloatingButton.pos]. */
    val pos: Int? = null,
)

/**
 * Largeur, en dp, de la case d'une information dans sa barre : celle de sa plus longue valeur, mesurée
 * par l'écran ([com.mg4.control.service.BarCells]), pour que la barre ne bouge pas avec la valeur.
 */
typealias CellWidth = (FloatingBar, FloatingButton) -> Int

object FloatingBars {

    /** Sans mesure : toutes les cases carrées, comme une barre de raccourcis. */
    val SQUARE: CellWidth = { b, _ -> size(b) }

    /** Côté d'une icône, en dp : les mêmes bornes que la hauteur d'une bulle. */
    const val SIZE_MIN = 44
    const val SIZE_MAX = 96
    const val SIZE_DEFAULT = 60
    /** Écart entre deux icônes, en dp : sans action, contre les erreurs de toucher. */
    const val GAP_MIN = 12
    const val GAP_MAX = 64
    const val GAP_DEFAULT = 32
    /** Marge de la barre autour de ses icônes, en dp. */
    const val PAD = 14
    /** Place laissée libre au total aux deux bouts de la barre, en dp. */
    const val MARGIN = 16

    fun items(b: FloatingBar): List<FloatingButton> = b.items.orEmpty()
    fun vertical(b: FloatingBar): Boolean = b.vertical == true
    fun size(b: FloatingBar): Int = (b.sizeDp ?: SIZE_DEFAULT).coerceIn(SIZE_MIN, SIZE_MAX)
    fun gap(b: FloatingBar): Int = (b.gapDp ?: GAP_DEFAULT).coerceIn(GAP_MIN, GAP_MAX)

    /** Largeur de la case de [i], en dp : carrée pour un raccourci, jamais moins pour une information. */
    fun cellDp(b: FloatingBar, i: FloatingButton, w: CellWidth): Int =
        if (BubbleInfo.isInfo(i)) maxOf(size(b), w(b, i)) else size(b)

    /** Ce que [i] occupe dans le sens de la barre : sa largeur, ou sa hauteur si la barre est verticale. */
    private fun along(b: FloatingBar, i: FloatingButton, w: CellWidth): Int = if (vertical(b)) size(b) else cellDp(b, i, w)

    /** Largeur (barre verticale) ou hauteur (horizontale) des cases, en dp : celle de la plus grande. */
    fun acrossDp(b: FloatingBar, w: CellWidth = SQUARE): Int =
        if (vertical(b)) items(b).maxOfOrNull { cellDp(b, it, w) } ?: size(b) else size(b)

    /** Longueur de la barre, dans son sens, en dp. */
    fun lengthDp(b: FloatingBar, w: CellWidth = SQUARE): Int {
        val l = items(b)
        return l.sumOf { along(b, it, w) } + (l.size - 1).coerceAtLeast(0) * gap(b) + 2 * PAD
    }

    /** L'autre côté de la barre, en dp. */
    fun thicknessDp(b: FloatingBar, w: CellWidth = SQUARE): Int = acrossDp(b, w) + 2 * PAD

    /**
     * Affichage d'une information : [BubbleInfo.STYLE_ICON] par défaut, [BubbleInfo.STYLE_STACK] ou
     * [BubbleInfo.STYLE_VALUE]. À la verticale, l'icône passe au-dessus : la barre reste étroite.
     */
    fun infoStyle(b: FloatingBar, i: FloatingButton): String = when (chosenStyle(i)) {
        BubbleInfo.STYLE_ICON -> if (vertical(b)) BubbleInfo.STYLE_STACK else BubbleInfo.STYLE_ICON
        else -> chosenStyle(i)
    }

    /** Le réglage choisi pour [i], quel que soit le sens de la barre. */
    fun chosenStyle(i: FloatingButton): String =
        i.infoStyle?.takeIf { it == BubbleInfo.STYLE_VALUE || it == BubbleInfo.STYLE_STACK } ?: BubbleInfo.STYLE_ICON

    private fun room(b: FloatingBar, screenW: Int, screenH: Int) = (if (vertical(b)) screenH else screenW) - MARGIN

    /** La barre tient dans un écran de [screenW] × [screenH] dp. */
    fun fits(b: FloatingBar, screenW: Int, screenH: Int, w: CellWidth = SQUARE): Boolean = lengthDp(b, w) <= room(b, screenW, screenH)

    /** Nombre d'éléments que l'écran permet à cette taille, cet écart et dans ce sens : ceux-ci, plus des raccourcis. */
    fun maxItems(b: FloatingBar, screenW: Int, screenH: Int, w: CellWidth = SQUARE): Int =
        (items(b).size + Math.floorDiv(room(b, screenW, screenH) - lengthDp(b, w), size(b) + gap(b))).coerceAtLeast(0)

    /** Début de l'élément de rang [index] dans le sens de la barre, en dp. */
    fun offsetDp(b: FloatingBar, index: Int, w: CellWidth = SQUARE): Int =
        PAD + items(b).take(index).sumOf { along(b, it, w) + gap(b) }

    /**
     * Rang de l'élément touché en ([x], [y]) dp depuis le coin de la barre ; `null` dans l'écart entre
     * deux éléments ou sur le bord : rien ne se déclenche.
     */
    fun hit(b: FloatingBar, x: Float, y: Float, w: CellWidth = SQUARE): Int? {
        val (long, travers) = if (vertical(b)) y to x else x to y
        if (travers < PAD || travers >= PAD + acrossDp(b, w)) return null
        return items(b).indices.firstOrNull { i ->
            val debut = offsetDp(b, i, w)
            long >= debut && long < debut + along(b, items(b)[i], w)
        }
    }

    /** L'icône [index] avancée (-1) ou reculée (+1) d'un rang ; inchangée au bout. */
    fun move(b: FloatingBar, index: Int, delta: Int): FloatingBar {
        val l = items(b).toMutableList()
        val vers = index + delta
        if (index !in l.indices || vers !in l.indices) return b
        l.add(vers, l.removeAt(index))
        return b.copy(items = l)
    }

    /** Sans l'icône [index] ; `null` s'il n'en resterait aucune : une barre en garde au moins une. */
    fun without(b: FloatingBar, index: Int): FloatingBar? =
        items(b).filterIndexed { i, _ -> i != index }.takeIf { it.isNotEmpty() }?.let { b.copy(items = it) }

    /** Les réglages d'apparence de la barre, sous la forme que lit [BubbleLook]. */
    fun look(b: FloatingBar): FloatingButton = FloatingButton(id = b.id, action = "", color = b.color,
        opacity = b.opacity, fill = b.fill, border = b.border, dimIdle = b.dimIdle, ownStyle = b.ownStyle)

    /** Place d'origine de la barre de rang [index] : en bas au centre, ou à gauche si elle est verticale. */
    fun defaultPosition(index: Int, vertical: Boolean): FloatingPlace =
        if (vertical) FloatingPlace((0.06f + 0.08f * index).coerceAtMost(0.8f), 0.5f)
        else FloatingPlace(0.5f, (0.9f - 0.15f * index).coerceAtLeast(0.1f))
}
