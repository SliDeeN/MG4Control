package com.mg4.control.model

/**
 * Décalage de la consigne de température (2026-12-18). Sur certains firmwares (RXX), la voiture chauffe
 * moins que la consigne, d'un écart constant : il faut demander 27 °C pour en avoir 20. MG4Control
 * montre la température voulue et envoie à la voiture la consigne décalée : avec +5, 20 °C affichés,
 * 25 °C envoyés. Appliqué une seule fois, là où la consigne est lue et écrite ([com.mg4.control.hardware.MG4Hardware]).
 * Kotlin pur.
 */
object SetpointOffset {
    const val MIN = -10
    const val MAX = 10

    fun clamp(degres: Int): Int = degres.coerceIn(MIN, MAX)

    /** La consigne à envoyer pour la température voulue [celsius]. */
    fun versVoiture(celsius: Int, degres: Int): Int = celsius + clamp(degres)

    /** La température voulue pour la consigne [celsius] lue sur la voiture. */
    fun depuisVoiture(celsius: Int, degres: Int): Int = celsius - clamp(degres)

    /** « +5 », « −3 » (vrai signe moins) ; `null` pour 0, qui vaut désactivé. */
    fun signed(degres: Int): String? = when {
        degres > 0 -> "+$degres"
        degres < 0 -> "\u2212${-degres}"
        else -> null
    }
}
