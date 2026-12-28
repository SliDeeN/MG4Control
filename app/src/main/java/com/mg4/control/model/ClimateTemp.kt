package com.mg4.control.model

import kotlin.math.roundToInt

/**
 * Consigne de température : LO et HI aux bornes (issue #325, 2026-12-17).
 *
 * Vérifié dans le code d'origine, sur toutes les familles : la borne basse de la consigne est la
 * position LO, la borne haute la position HI — lanceurs SWI133 / SWI68 (`ac_temp_low` / `ac_temp_high`),
 * clim et SystemUI SWI165 (`drv_temp_low` / `drv_temp_high`), application clim A9. Les écrans
 * d'origine écrivent « LO » et « HI » dans toutes les langues ; l'application écrit « LOW » et
 * « HIGH » (choix de l'utilisateur, 2026-12-17), mots identiques dans toutes ses langues.
 */
object ClimateTemp {

    const val LO = "LOW"
    const val HI = "HIGH"

    /**
     * Dernières bornes connues (tempMin..tempMax), posées à chaque lecture de l'état clim : pour les
     * écrans qui n'ont que la consigne sous la main (pré-clim, écran conducteur).
     */
    @Volatile var bornesConnues: IntRange? = null

    /**
     * « LO », « HI » ou [chiffre] de [celsius]. Bornes inconnues, ou réduites à une valeur (la
     * pré-clim sans clim lisible prend la consigne seule comme plage) : le chiffre.
     */
    fun texte(celsius: Int, bornes: IntRange? = bornesConnues, chiffre: (Int) -> String): String = when {
        bornes == null || bornes.first >= bornes.last -> chiffre(celsius)
        celsius <= bornes.first -> LO
        celsius >= bornes.last -> HI
        else -> chiffre(celsius)
    }
}

/**
 * Plage de consigne des firmwares A9 (SWI69 / SWI131 / SWI132), que le service clim ne donne pas.
 *
 * L'application clim d'origine la choisit selon le modèle (`CarModel.isTempRange16to30CarModel()`,
 * d'après `ro.product.carmode` et le code pays) : LO, 16 à 30, HI ou LO, 18 à 32, HI. Elle écrit LO
 * et HI en x,5 °C (`HvacManager.getMinTemp / getMaxTemp`) et ramène 30,5 lu à HI.
 */
object A9Temp {

    data class Plage(val bornes: IntRange, val loEcrit: Float, val hiEcrit: Float)

    private val SEIZE_TRENTE = Plage(15..31, 15.5f, 30.5f)
    private val DIX_HUIT_TRENTE_DEUX = Plage(17..33, 17.5f, 32.5f)

    fun plage(seizeATrente: Boolean): Plage = if (seizeATrente) SEIZE_TRENTE else DIX_HUIT_TRENTE_DEUX

    /** Valeur à envoyer pour [celsius] : LO et HI comme l'application d'origine. */
    fun ecrire(celsius: Int, p: Plage): Float = when {
        celsius <= p.bornes.first -> p.loEcrit
        celsius >= p.bornes.last -> p.hiEcrit
        else -> celsius.toFloat()
    }

    /** Consigne lue sur la voiture, ramenée aux bornes LO / HI. */
    fun lire(valeur: Float, p: Plage): Int = when {
        valeur >= p.hiEcrit -> p.bornes.last
        valeur <= p.loEcrit -> p.bornes.first
        else -> valeur.roundToInt()
    }
}
