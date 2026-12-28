package com.mg4.control.model

// Les quatre modes : [KeeperMode] (KeeperImages.kt) — WARM pré-climatisation, DOG, WATCH surveillance, CAMP.

/**
 * Clim « avancée » de la pré-climatisation et du mode chien : les mêmes réglages que le camping
 * ([CampingConfig]) — AUTO et son débit, sens de l'air (boutons [AirFlow], dégivrage arrière compris),
 * A/C, ECO, recirculation (0 intérieur, 1 extérieur, 2 auto).
 */
data class KeeperClimate(
    val auto: Boolean = false,
    val autoVolume: Int = 2,
    val airMask: Int = AirFlow.FACE or AirFlow.FEET,
    val ac: Boolean = true,
    val eco: Boolean = false,
    val recirc: Int = 2,
) {
    /** Au moins un sens de l'air, valeurs dans leurs plages. */
    fun normalized(): KeeperClimate {
        val sens = AirFlow.FACE or AirFlow.FEET or AirFlow.WINDSHIELD
        return copy(
            autoVolume = autoVolume.takeIf { it in 0..2 } ?: 2,
            airMask = if (airMask and sens == 0) airMask or AirFlow.FEET else airMask,
            recirc = recirc.takeIf { it in 0..2 } ?: 2,
        )
    }

    /** Un bouton du sens de l'air basculé ; le dernier allumé reste allumé. */
    fun toggleAir(bit: Int): KeeperClimate {
        val sens = AirFlow.FACE or AirFlow.FEET or AirFlow.WINDSHIELD
        val m = airMask xor bit
        return if (bit and sens != 0 && m and sens == 0) this else copy(airMask = m)
    }
}

/**
 * Réglages d'un mode (pré-climatisation, chien, surveillance). Délai et seuil valent toujours, cachés ou
 * non ; la clim avancée seulement quand [advanced] est coché (pré-climatisation et chien ; surveillance si
 * [climateOn] l'allume, 2026-12-14 — coupée sinon). L'écran ne
 * concerne que la pré-climatisation et la surveillance (le mode chien reste allumé pour les passants),
 * la vidéo la surveillance, et le chien et la pré-climatisation en avancé (2026-12-18), l'alerte dissuasive
 * la surveillance.
 */
data class KeeperModeConfig(
    val advanced: Boolean = false,
    val delayS: Int = PreClimatePlan.DEFAULT_LOCK_S,
    val minSoc: Int = PreClimatePlan.DEFAULT_SOC,
    val screen: PreClimateScreenMode = PreClimateScreenMode.DIM,
    val record: Boolean = false,
    val deterrent: Boolean = true,
    val climate: KeeperClimate = KeeperClimate(),
    /** Surveillance : la clim tourne au lieu d'être coupée, en avancé seulement. */
    val climateOn: Boolean = false,
) {
    /** La clim avancée s'applique : interrupteur coché, et un mode qui règle la clim. */
    fun appliesClimate(mode: KeeperMode): Boolean =
        advanced && (mode == KeeperMode.WARM || mode == KeeperMode.DOG || mode == KeeperMode.WATCH && climateOn)

    /** L'écran pendant l'attente : toujours allumé en mode chien. */
    fun screenFor(mode: KeeperMode): PreClimateScreenMode =
        if (mode == KeeperMode.DOG) PreClimateScreenMode.NORMAL else screen

    /** MG4Control demande la vidéo : surveillance selon son réglage, chien seulement en avancé. */
    fun records(mode: KeeperMode): Boolean = when (mode) {
        KeeperMode.WATCH -> record
        KeeperMode.DOG -> advanced && record
        // Pré-climatisation (2026-12-18) : comme le mode chien, dès « Démarrer », « À une heure » compris.
        KeeperMode.WARM -> advanced && record
        else -> false
    }
}
