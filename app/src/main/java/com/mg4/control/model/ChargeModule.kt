package com.mg4.control.model

/**
 * Module « charge » de l'écran conducteur (2026-10-16, ancien SDK) : il prend la place des jauges
 * dès qu'une charge est détectée. La règle, sans Android.
 *
 * Sources, décompilées sur SWI133 (`vehiclesettingservice`, `VehicleChargingBinder`) et lues par
 * [com.mg4.control.hardware.EnergyReader.chargeRaw] :
 *  - temps restant : `BMS_CHRG_TIME` 0x2140f417 (`getPredictChargingTime`), la valeur de l'écran
 *    d'origine — supposée en minutes, 1023 = pas de valeur ;
 *  - cible : `BMS_CHRG_TRGT_SOC` 0x2140f40c (`getChargingCloseSoc`), un code de 1 à 7 (bornes
 *    `min/max_bms_chrg_trgt_soc` de l'appli SAIC) — supposé être les sept crans du launcher,
 *    40 à 100 % par dix. Les deux suppositions sont vérifiées par la sonde `MG4_CHARGE`.
 */
object ChargeDisplay {

    /** Sentinelle des grandeurs de charge hors charge (relevé du 2026-09-19). */
    const val SENTINELLE = 1023

    /** Code de cible 1..7 → 40..100 %, ou `null` hors de ces codes. */
    fun ciblePourcent(code: Int?): Int? = code?.takeIf { it in 1..7 }?.let { 30 + 10 * it }

    /** Temps restant en minutes, ou `null` : sentinelle, valeur négative ou illisible. */
    fun minutesRestantes(brut: Int?): Int? = brut?.takeIf { it in 0 until SENTINELLE }

    /**
     * États de `BMS_CHRG_STS` comptés « en charge ». Relevés SWI133 :
     * 1 en alternatif (2026-09-19), **10 en continu** (2026-10-16, 108 kW) ; 5 = branché sur une
     * borne rapide, charge pas encore lancée.
     *
     * Charge alternative suivie de bout en bout le 2026-10-23 :
     * 0 → 5 → 7 → **1** → 3 → 2 → 0. L'équilibrage (3) et « charge terminée » (2) ne sont plus de
     * la charge — sa décision pour 3, et 2 suit forcément : compté seul, il faisait « reprendre » la
     * charge juste après l'équilibrage. `EnergyManager.isCharging` de SaicAdapterService, d'où
     * venait l'ancien ensemble, compte les deux : on s'en écarte exprès.
     *
     * 11 n'en est pas non plus (2026-12-28) : c'est un adaptateur V2L branché ([V2l]).
     */
    private val ETATS_EN_CHARGE = setOf(1, 10, 12)

    /** La voiture charge-t-elle ? `null` si l'état est illisible. */
    fun enCharge(statut: Int?): Boolean? = statut?.let { it in ETATS_EN_CHARGE }

    /**
     * Type de borne d'après les deux signaux de prise (`CCU_ONBD` alternatif, `CCU_OFFBD` continu) :
     * la prise branchée n'est plus à zéro. Relevés SWI133 : charge alternative → alternatif 2,
     * continu 0 (2026-09-19) ; borne rapide, avant comme pendant la charge → alternatif 4, continu 1
     * (2026-10-16). Le continu d'abord, puisque l'alternatif n'est pas à zéro sur une borne rapide.
     * `null` si aucun ne le dit.
     */
    fun type(ac: Int?, dc: Int?): ChargeType? = when {
        dc != null && dc != 0 && dc != SENTINELLE -> ChargeType.DC
        ac != null && ac != 0 && ac != SENTINELLE -> ChargeType.AC
        else -> null
    }

    /** Une prise est-elle encore signalée (charge terminée mais câble toujours branché) ? */
    fun priseSignalee(ac: Int?, dc: Int?): Boolean = type(ac, dc) != null

    /**
     * Quelque chose est-il branché ? Le statut le dit dès « connexion en cours » (5) et « ne charge pas » (7), en charge
     * ou pas ; à zéro ou illisible, les signaux de prise. `null` si rien ne se lit. L'adaptateur V2L (11 et plus) a
     * son propre suivi ([V2l]).
     */
    fun branchee(statut: Int?, ac: Int?, dc: Int?): Boolean? = when {
        statut in 1..10 || statut == 12 -> true
        ac != null || dc != null -> priseSignalee(ac, dc)
        else -> if (statut == 0) false else null
    }

    /** Statut « connexion en cours » : la prise vient d'être branchée, la borne et la voiture se parlent. */
    const val STATUT_CONNEXION = 5

    /** Durée en minutes → (heures, minutes). */
    fun heuresMinutes(minutes: Int): Pair<Int, Int> = (minutes.coerceAtLeast(0) / 60) to (minutes.coerceAtLeast(0) % 60)
}

/**
 * Session de charge vue par l'application : début et énergie entrée dans la batterie, intégrée à
 * chaque relevé de puissance. Un trou de plus de [TROU_MAX_MS] entre deux relevés (boîtier en
 * veille, relevés suspendus) n'est pas intégré : on ne sait pas ce qui s'est passé pendant.
 */
class ChargeEnCours {

    var debutMs: Long? = null
        private set
    var energieKwh = 0f
        private set
    private var dernierMs: Long? = null
    private var dernierKw: Float? = null

    val active: Boolean get() = debutMs != null

    fun commencer(maintenantMs: Long) {
        debutMs = maintenantMs
        energieKwh = 0f
        dernierMs = null
        dernierKw = null
    }

    fun terminer() {
        debutMs = null
        dernierMs = null
        dernierKw = null
    }

    /** [kw] : puissance qui ENTRE dans la batterie (positive en charge) ; `null` = illisible. */
    fun ajouter(maintenantMs: Long, kw: Float?) {
        if (debutMs == null) return
        val avant = dernierMs
        val kwAvant = dernierKw
        if (kw != null && avant != null && kwAvant != null) {
            val dt = maintenantMs - avant
            // Trapèze, et seulement l'énergie qui entre : un instant de décharge n'en retire pas.
            if (dt in 1..TROU_MAX_MS) energieKwh += ((kwAvant + kw) / 2f).coerceAtLeast(0f) * dt / 3_600_000f
        }
        dernierMs = maintenantMs
        dernierKw = kw
    }

    /** Durée depuis le début, en minutes entières. */
    fun dureeMinutes(maintenantMs: Long): Int = debutMs?.let { ((maintenantMs - it) / 60_000L).toInt() } ?: 0

    companion object {
        const val TROU_MAX_MS = 10_000L
    }
}
