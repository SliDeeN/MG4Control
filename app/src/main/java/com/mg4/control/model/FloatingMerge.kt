package com.mg4.control.model

import kotlin.math.roundToInt

/**
 * Bouton et barre, une seule chose pour l'utilisateur (2026-12-24, sa demande) : un élément = un
 * bouton ([FloatingButton]), deux ou plus = une barre ([FloatingBar]). Les deux types restent, ce qui
 * est à l'écran et dans les profils ne change pas ; ici, le passage de l'un à l'autre quand on ajoute
 * ou retire un élément.
 *
 * La place, le style, « Afficher dans » et l'identifiant suivent dans les deux sens. Les réglages qu'une
 * barre ne montre pas (titre, taille du texte, gras, largeur) restent sur l'élément, et reviennent avec lui.
 */
object FloatingMerge {

    /**
     * Côté des icônes d'une barre pour une taille de bouton, et l'inverse : à l'œil, l'icône garde sa
     * taille, et les deux tailles par défaut se répondent (70 dp de haut ↔ 60 dp de côté).
     */
    fun barSize(button: Int): Int =
        (FloatingButtons.heightDp(button) * 6 / 7).roundToInt().coerceIn(FloatingBars.SIZE_MIN, FloatingBars.SIZE_MAX)

    fun buttonSize(bar: Int): Int = ((bar * 7 / 6f - FloatingButtons.heightDp(0)) / HAUTEUR_PAR_CRAN).roundToInt().coerceIn(0, 100)

    private val HAUTEUR_PAR_CRAN = (FloatingButtons.heightDp(100) - FloatingButtons.heightDp(0)) / 100f

    /**
     * Le bouton [b] et [plus], en barre horizontale. [icon] : l'icône que montrait un bouton-icône sans
     * choix, pour qu'elle ne change pas ; `null` = celle de son application ou de son raccourci.
     */
    fun toBar(b: FloatingButton, plus: FloatingButton, icon: String? = null): FloatingBar = FloatingBar(
        id = b.id,
        items = listOf(b.copy(
            icon = b.icon ?: icon,
            // Écrit en toutes lettres : dans une barre, sans réglage, c'est « icône + valeur ».
            infoStyle = if (BubbleInfo.isInfo(b)) BubbleInfo.style(b) else b.infoStyle,
            color = null, opacity = null, fill = null, border = null, dimIdle = null, ownStyle = null,
            topBar = null, places = null, showIn = null, pos = null), plus),
        sizeDp = barSize(b.size).takeIf { it != FloatingBars.SIZE_DEFAULT },
        x = b.x, y = b.y, topBar = b.topBar, places = b.places,
        color = b.color, opacity = b.opacity, fill = b.fill, border = b.border, dimIdle = b.dimIdle, ownStyle = b.ownStyle,
        showIn = b.showIn, pos = b.pos)

    /** Le bouton que redevient la barre [b] à un seul élément ; `null` si elle en a plusieurs, ou aucun. */
    fun toButton(b: FloatingBar): FloatingButton? {
        val i = FloatingBars.items(b).singleOrNull() ?: return null
        return i.copy(
            id = b.id,
            // Sa taille d'avant, sauf si celle de la barre a été changée entre-temps.
            size = if (barSize(i.size) == FloatingBars.size(b)) i.size else buttonSize(FloatingBars.size(b)),
            infoStyle = if (!BubbleInfo.isInfo(i)) i.infoStyle else when (i.infoStyle) {
                BubbleInfo.STYLE_LABEL -> null
                BubbleInfo.STYLE_VALUE -> BubbleInfo.STYLE_VALUE
                else -> BubbleInfo.STYLE_ICON
            },
            // Né dans une barre : le pictogramme de son raccourci, pas celui d'un bouton-icône sans choix.
            icon = i.icon ?: BubbleIcon.ACTION.takeIf { BubbleIcon.isIcon(i) },
            x = b.x, y = b.y, topBar = b.topBar, places = b.places,
            color = b.color, opacity = b.opacity, fill = b.fill, border = b.border, dimIdle = b.dimIdle, ownStyle = b.ownStyle,
            showIn = b.showIn, pos = b.pos)
    }

    /**
     * Identifiants dans l'ordre de la liste. Les boutons et les barres sont enregistrés à part ; sans
     * rang ([FloatingButton.pos]), les boutons d'abord, comme avant.
     */
    fun order(buttons: List<FloatingButton>, bars: List<FloatingBar>): List<String> =
        (buttons.map { it.id to it.pos } + bars.map { it.id to it.pos })
            .mapIndexed { i, (id, pos) -> id to (pos ?: (SANS_RANG + i)) }.sortedBy { it.second }.map { it.first }

    /** Les mêmes, chacun à son rang de [ids] : un élément qui change de type garde sa place dans la liste. */
    fun ranked(buttons: List<FloatingButton>, bars: List<FloatingBar>, ids: List<String>): Pair<List<FloatingButton>, List<FloatingBar>> =
        buttons.map { it.copy(pos = ids.indexOf(it.id).takeIf { r -> r >= 0 }) } to bars.map { it.copy(pos = ids.indexOf(it.id).takeIf { r -> r >= 0 }) }

    private const val SANS_RANG = 100_000
}
