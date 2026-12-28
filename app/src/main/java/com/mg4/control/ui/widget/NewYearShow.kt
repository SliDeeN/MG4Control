package com.mg4.control.ui.widget

import android.content.res.Resources

/**
 * Une édition du feu d'artifice : où s'écrit l'année, où partent les éclats, où se pose le message, et le
 * [decor]. [Fireworks] dessine les étoiles d'après elle, [FireworksView] l'affiche. Longueurs dans l'unité de
 * [Fireworks] : 480 de haut ; abscisses en part de la largeur, plus un décalage dans la même unité.
 */
class NewYearShow private constructor(
    val year: Int,
    /** Tirage au sort du spectacle : le même à chaque fois. */
    val seed: Long,
    /** Milieu de l'année et du message, en part de la largeur. */
    val centre: Float,
    /** L'année : milieu, taille des chiffres (1 : 160 de haut environ) et écart entre deux. */
    val yearY: Float, val yearScale: Float, val yearStep: Float,
    /** Les trois éclats d'ouverture. */
    val opening: List<Burst>,
    /** Hauteur des suivants : la plus haute, et l'étendue ; rayon pendant l'année, puis au bouquet final. */
    val burstTop: Float, val burstSpan: Float, val burstRadius: Float, val finaleRadius: Float,
    /** Secondes entre deux tirs, pendant l'année puis au bouquet final. */
    val burstEvery: Float, val finaleEvery: Float,
    /** Tant que l'année est écrite : les deux côtés où tirer, tour à tour, sans la couvrir. */
    val sides: List<Side>,
    /** Le message : hauteur et taille de ses deux lignes. */
    val titleY: Float, val titleSize: Float, val thanksY: Float, val thanksSize: Float, val touchY: Float,
    /** Un sol mouillé et une voiture à éclairer : [Fireworks.Frame.sides] et [Fireworks.Frame.ground] sont calculés. */
    val terrace: Boolean,
    val decor: (Resources) -> NewYearDecor,
) {
    class Burst(val part: Float, val shift: Float, val y: Float, val r: Float)
    /** De [part] × largeur + [shift], sur une étendue de [spanPart] × largeur + [span]. */
    class Side(val part: Float, val shift: Float, val spanPart: Float, val span: Float)

    companion object {
        /** Le village au bord du lac (2026-12-28) : l'année au centre. À retirer après janvier 2027. */
        val LAKE_2027 = NewYearShow(2027, 2027L, .5f, 172f, 1f, 146f,
            listOf(Burst(.5f, -340f, 150f, 165f), Burst(.5f, 345f, 138f, 185f), Burst(.5f, 0f, 150f, 185f)),
            78f, 118f, 112f, 150f, .62f, .36f,
            listOf(Side(0f, 115f, 0f, 215f), Side(1f, -330f, 0f, 215f)),
            289f, 42f, 327f, 21f, 452f, terrace = false, decor = ::LakeDecor)

        /** La MG4 devant la ville, d'après ses deux images : l'année à gauche, les éclats au-dessus de la voiture. */
        val MG4_2028 = NewYearShow(2028, 2028L, .3f, 97f, .9f, 138f,
            listOf(Burst(.24f, 0f, 122f, 160f), Burst(.78f, 0f, 108f, 178f), Burst(.5f, 0f, 118f, 178f)),
            62f, 82f, 120f, 158f, .55f, .27f,
            listOf(Side(.79f, 0f, .165f, 0f), Side(.60f, 0f, .165f, 0f)),
            200f, 37f, 230f, 18.5f, 456f, terrace = true, decor = ::TerraceDecor)

        fun of(year: Int): NewYearShow = if (year == LAKE_2027.year) LAKE_2027 else MG4_2028
    }
}
