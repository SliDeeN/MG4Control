package com.saicmotor.carapi.constant

import android.content.Context

/**
 * Double de test du `CarModel` des lanceurs A9 (SWI69 / SWI132), chargé par MG4Hardware depuis le
 * chargeur de classes du lanceur. [seizeATrente] : la réponse de `isTempRange16to30CarModel()` ;
 * null = la méthode échoue, comme sur un lanceur qui ne la connaît pas.
 */
class CarModel private constructor() {

    fun isTempRange16to30CarModel(): Boolean = seizeATrente ?: throw NoSuchMethodError("absente")

    companion object {
        @JvmStatic var seizeATrente: Boolean? = true
        @JvmStatic var appels = 0

        @JvmStatic
        fun getInstance(@Suppress("UNUSED_PARAMETER") context: Context?): CarModel {
            appels++
            return CarModel()
        }
    }
}
