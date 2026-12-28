package com.mg4.control.model

/**
 * Style commun des boutons et barres flottants (2026-12-22, maquette validée), pour tous les profils :
 * couleur, opacité, fond, bordure, atténuation. Un élément le suit, ou a le sien (« Personnalisé »).
 * Il remplace la couleur générale, « Copier l'apparence de… » et « Appliquer à toutes les bulles ».
 * `null` = la valeur d'origine ([BubbleLook]).
 */
data class BubbleStyle(
    val color: Int? = null,
    val opacity: Int? = null,
    val fill: String? = null,
    val border: Boolean? = null,
    val dimIdle: Boolean? = null,
)

object BubbleStyles {

    /**
     * L'élément a son propre style. Jamais choisi (élément d'avant) : oui s'il a au moins un réglage
     * d'apparence — il garde alors son allure à la mise à jour ; les autres suivent le style commun.
     */
    fun isOwn(b: FloatingButton): Boolean = b.ownStyle
        ?: (b.color != null || b.opacity != null || b.fill != null || b.border != null || b.dimIdle != null)
    fun isOwn(b: FloatingBar): Boolean = isOwn(FloatingBars.look(b))

    fun of(b: FloatingButton) = BubbleStyle(b.color, b.opacity, b.fill, b.border, b.dimIdle)
    fun of(b: FloatingBar) = of(FloatingBars.look(b))

    /** [b] avec les réglages de [s], sans dire à qui ils sont. */
    fun with(b: FloatingButton, s: BubbleStyle) =
        b.copy(color = s.color, opacity = s.opacity, fill = s.fill, border = s.border, dimIdle = s.dimIdle)
    fun with(b: FloatingBar, s: BubbleStyle) =
        b.copy(color = s.color, opacity = s.opacity, fill = s.fill, border = s.border, dimIdle = s.dimIdle)

    /** « Personnalisé » : [b] part de [s], couleur comprise — sans elle, il suivrait encore la commune. */
    fun own(b: FloatingButton, s: BubbleStyle) = with(b, s.copy(color = s.color ?: BubbleColors.DEFAULT)).copy(ownStyle = true)
    fun own(b: FloatingBar, s: BubbleStyle) = with(b, s.copy(color = s.color ?: BubbleColors.DEFAULT)).copy(ownStyle = true)

    /** « Commun » : ses réglages sont oubliés. */
    fun common(b: FloatingButton) = with(b, BubbleStyle()).copy(ownStyle = false)
    fun common(b: FloatingBar) = with(b, BubbleStyle()).copy(ownStyle = false)

    /** Les réglages qui s'appliquent à [b] : les siens, ou ceux de [common]. */
    fun resolve(b: FloatingButton, common: BubbleStyle): FloatingButton =
        if (isOwn(b)) b.copy(color = b.color ?: common.color) else with(b, common)
}
