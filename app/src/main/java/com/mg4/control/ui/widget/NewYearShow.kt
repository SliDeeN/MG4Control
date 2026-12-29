package com.mg4.control.ui.widget

/**
 * Le spectacle de bonne année : l'[year] à écrire, seule chose qui change d'une année à l'autre, et la place de
 * tout le reste, réglée sur le décor ([NewYearDecor]) — l'année à gauche, les éclats au-dessus de la voiture.
 * [Fireworks] dessine les étoiles d'après lui, [FireworksView] l'affiche. Longueurs dans l'unité de [Fireworks] :
 * 480 de haut ; abscisses en part de la largeur.
 */
class NewYearShow(val year: Int) {

    class Burst(val part: Float, val y: Float, val r: Float)
    /** De [part] × largeur, sur une étendue de [span] × largeur. */
    class Side(val part: Float, val span: Float)

    /** Tirage au sort du spectacle : le même chaque année, celui qui a été réglé et vu en voiture. */
    val seed = 2028L
    /** Milieu de l'année et du message, en part de la largeur. */
    val centre = .3f
    /** L'année : milieu, taille des chiffres (1 : 160 de haut environ) et écart entre deux. */
    val yearY = 97f
    val yearScale = .9f
    val yearStep = 138f
    /** Les trois éclats d'ouverture. */
    val opening = listOf(Burst(.24f, 122f, 160f), Burst(.78f, 108f, 178f), Burst(.5f, 118f, 178f))
    /** Hauteur des suivants : la plus haute, et l'étendue ; rayon pendant l'année, puis au bouquet final. */
    val burstTop = 62f
    val burstSpan = 82f
    val burstRadius = 120f
    val finaleRadius = 158f
    /** Secondes entre deux tirs, pendant l'année puis au bouquet final. */
    val burstEvery = .55f
    val finaleEvery = .27f
    /** Tant que l'année est écrite : les deux côtés où tirer, tour à tour, sans la couvrir. */
    val sides = listOf(Side(.79f, .165f), Side(.60f, .165f))
    /** Le message : hauteur et taille de ses deux lignes, puis « Touchez l'écran ». */
    val titleY = 200f
    val titleSize = 37f
    val thanksY = 230f
    val thanksSize = 18.5f
    val touchY = 456f
}
