package com.mg4.control.model

import com.mg4.control.util.FirmwareInfo.Gen
import java.util.UUID

data class DrivingProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val driveMode: DriveMode,
    val regenLevel: RegenLevel,
    val steeringHeat: Boolean = false,
    val seatHeatLeft: Int = 0,        // 0=off, 1, 2, 3
    val seatHeatRight: Int = 0,
    // Prise en compte du chauffage : décorrélée de la valeur. `seatHeatLeft=0` voulait dire
    // « appliquer : éteint » — il manquait un moyen de dire « ne pas y toucher ».
    // ⚠️ NULLABLES À DESSEIN : Gson n'appelle pas le constructeur Kotlin, donc un défaut `= true`
    // ne s'appliquerait PAS aux profils déjà enregistrés (champ absent → false) et le chauffage
    // cesserait silencieusement d'être appliqué. Avec `Boolean?`, un champ absent reste null, et
    // null se lit « activé » via les accesseurs ci-dessous → aucune migration, aucune régression.
    val steeringHeatEnabled: Boolean? = null,
    val seatHeatEnabled: Boolean? = null,
    // A9 : profil enregistré en voyant les réglages de chauffage (2026-11-30). NULLABLE À DESSEIN,
    // comme les deux du dessus. Voir [forHeatChoice].
    val heatChosen: Boolean? = null,
    // ADAS SWI133 (Katman4) — valeurs par défaut OFF pour compatibilité profils existants
    val overspeedAlarm: Boolean = false,
    val speedLimitTone: Boolean = false,
    val adasMode: Int = 0,            // 0=Off, 1=Limiteur, 2=Auto, 3=ACC, 4=ICA
    // ADAS SWI68 — champs distincts pour isoler les configurations par firmware
    val soundWarning: Boolean = false,
    val swi68AdasMode: Int = 0x4,     // Mode ACC/TJA (CarAccTja) : 0x4=Off, 0x1=ACC, 0x2=TJA/ICA
    // Limiteur de vitesse (SAS) — réglage INDÉPENDANT du mode ACC/TJA (SWI132).
    // swi132LimiterConfigured=false (défaut + profils créés avant cette fonction) → le limiteur
    // n'est PAS touché lors de l'application du profil (aucune régression sur l'état voiture).
    val swi132LimiterConfigured: Boolean = false,
    val swi132SasMode: Int = 0,       // SAS : 0=Désactivé, 2=Manuel, 3=Intelligent
    // AEB — Système anti-collision avant (commun SWI133 + SWI68)
    val aebEnabled: Boolean = false,   // false=OFF, true=ON
    val aebMode: Int = 1,              // 1=Alerte seule, 2=Alerte+Freinage auto
    val aebSensitivity: Int = 0,       // 0=non configuré, 1=Faible, 2=Standard, 3=Élevé (SWI133)
    // ELK — Assistant de sortie de voie
    val elkMode: Int = 0,              // 0=non configuré, 1=OFF, 2=Alerte(LDW), 3=Aider(LDP), 5=ELK
    val elkSensitivity: Int = 0,       // 0=non configuré, 1=Faible, 2=Standard, 3=Élevé
    // Avertissement sonore et vibration du maintien de voie (issue #345) : `null` = inchangé.
    // [laneChosen] marque un profil enregistré avec ces deux réglages. NULLABLE À DESSEIN, comme
    // [heatChosen] : absent d'un profil d'avant, dont les anciens champs ([soundWarning], et les deux
    // d'en dessous pour SWI132) comptent encore. Voir [laneSoundChoice].
    val laneChosen: Boolean? = null,
    val laneSound: Boolean? = null,
    val laneVibration: Boolean? = null,
    // Anciens champs SWI132, encore écrits pour qu'une version précédente relise le profil.
    val lasAudibleWarning: Boolean = true,    // true=ON (défaut ON dans la voiture)
    val lasVibrationReminder: Boolean = true, // true=ON (défaut ON dans la voiture)
    // Économie d'énergie + TSR
    val energySaving: Boolean = false,
    val tsrEnabled: Boolean = false,
    val isDefault: Boolean = false,
    // ESC + avertissement de somnolence + sensibilité de son alerte
    //
    // ⚠️ NULLABLES À DESSEIN, comme le volant/les sièges chauffants : Gson n'appelle pas le
    // constructeur Kotlin, donc un `Boolean = true` ne s'appliquerait PAS aux profils déjà
    // enregistrés — champ absent du JSON → défaut de la JVM, c'est-à-dire `false`. L'ESC se
    // retrouverait DÉSACTIVÉ sur tous les anciens profils, l'inverse de ce qu'on veut.
    // `null` = profil antérieur à la fonctionnalité, et ce sont les accesseurs qui tranchent.
    val escEnabled: Boolean? = null,
    val drowsinessEnabled: Boolean? = null,
    val drowsinessSensitivity: Int? = null,   // 1=Faible, 2=Standard, 3=Élevé
    /** Alerte de collision arrière (issue #334) ; `null` = inchangée, comme tout profil d'avant. */
    val rearCollision: Boolean? = null,
    // ── Mode de conduite Personnalisé ────────────────────────────────────────
    //
    // Index 0/1/2 (Éco ou Confort, Normal, Sport) — jamais les valeurs véhicule, dont l'échelle
    // varie d'un firmware à l'autre. La conversion vit dans MG4Hardware.
    //
    // ⚠️ NULLABLES À DESSEIN, comme les chauffages : Gson n'appelle pas le constructeur Kotlin,
    // donc un profil enregistré avant cette fonctionnalité rend `null` et n'écrit RIEN. Un
    // `Int = 1` aurait rendu 0 (défaut de la JVM) et se serait appliqué comme « Éco/Confort »
    // sur tous les profils Personnalisé existants.
    //
    // Ils ne sont appliqués que si [driveMode] vaut CUSTOM : le véhicule les ignore ailleurs.
    val customPower: Int? = null,
    val customSteering: Int? = null,
    val customPedal: Int? = null,
    // ── Climatisation ────────────────────────────────────────────────────────────
    /**
     * Interrupteur du bloc clim. FAUX par défaut, et c'est ce que Gson donne aux profils
     * enregistrés avant la fonctionnalité (champ absent → défaut de la JVM) : aucun d'eux ne se
     * met donc à piloter la climatisation.
     *
     * ⚠️ C'est aussi ce qui rend les défauts ci-dessous sans conséquence. Un profil ancien les
     * lit à 0/false, ce qui n'aurait aucun sens appliqué tel quel — mais ils ne sont JAMAIS lus
     * tant que celui-ci est faux.
     */
    val hvacEnabled: Boolean = false,
    val hvacPower: Boolean = true,
    val hvacAc: Boolean = true,
    /** Ventilation automatique. Exclusive de [hvacFan] : voir MG4Hardware.applyProfileClimate. */
    val hvacAuto: Boolean = false,
    val hvacTemp: Int = 21,
    val hvacFan: Int = 4,
    /**
     * ANCIENNES lignes « Dég. AV / Dég. AR », retirées de l'éditeur le 2026-09-17 au profit de
     * [hvacAirFlow]. Conservées pour relire les profils existants : ProfileManager.getAll() les
     * reprend dans [hvacAirFlow] puis les remet à `null`. Plus rien ne les applique.
     */
    val hvacDefrostFront: Boolean? = null,
    val hvacDefrostRear: Boolean? = null,
    /** `null` = inchangé, sinon 0=Intérieur, 1=Extérieur, 2=Auto. */
    val hvacLoopMode: Int? = null,
    /**
     * Ligne « Air » : boutons cochés, en bits [AirFlow.FACE] / [AirFlow.FEET] /
     * [AirFlow.WINDSHIELD] / [AirFlow.REAR_DEFROST]. `null` = inchangé — c'est aussi ce que Gson
     * rend pour un profil enregistré avant l'ajout du champ.
     */
    val hvacAirFlow: Int? = null,
    /**
     * Mode ECO de la clim (2026-10-23). `null` = inchangé — c'est aussi ce que Gson rend pour un
     * profil enregistré avant l'ajout du champ : un profil existant n'y touche pas.
     */
    val hvacEco: Boolean? = null,
    /**
     * Débit d'air en mode AUTO (issue #178), encodage de la voiture : 0 = fort, 1 = moyen,
     * 2 = faible (MG4Hardware.AutoVolume). Écrit seulement si le profil passe en AUTO. `null` =
     * inchangé — c'est aussi ce que Gson rend pour un profil enregistré avant l'ajout du champ.
     */
    val hvacAutoVolume: Int? = null,
    /**
     * Feux de route automatiques. `null` = le profil n'y touche pas : interrupteur de l'éditeur
     * sur OFF, et c'est aussi ce que Gson rend pour un profil enregistré avant la fonctionnalité.
     * Un seul champ suffit, contrairement aux chauffages : la valeur n'existe que si elle s'applique.
     */
    val autoHighBeam: Boolean? = null,
    // ── Catégories prises en compte ──────────────────────────────────────────
    //
    // Interrupteur général de chaque page de l'éditeur (Conduite, Sécurité, Confort). Coupée,
    // la catégorie n'est PAS appliquée : le profil n'y écrit rien, ni « éteint » ni autre chose,
    // et la voiture garde ses réglages. Les valeurs de la page restent enregistrées, pour les
    // retrouver en la réactivant.
    //
    // ⚠️ NULLABLES À DESSEIN, comme les chauffages : Gson n'appelle pas le constructeur Kotlin,
    // donc un `Boolean = true` rendrait `false` pour tout profil déjà enregistré, qui cesserait
    // d'un coup de s'appliquer. `null` = profil antérieur à la fonction = catégorie active,
    // via les accesseurs ci-dessous.
    val driveEnabled: Boolean? = null,
    val safetyEnabled: Boolean? = null,
    val comfortEnabled: Boolean? = null,
    // Régénération « inchangée » (issue #140) : le profil ne touche ni au niveau de régénération
    // ni à la conduite à une pédale, qui en est un niveau. NULLABLE À DESSEIN, comme les
    // chauffages : un profil enregistré avant la fonction rend `null`, lu « appliquée ».
    val regenEnabled: Boolean? = null,
    // [BT-PROFILES] MAC de l'appareil Bluetooth associé à ce profil (null = aucun)
    val btDeviceMac: String? = null,
    // Écran conducteur de ce profil (2026-10-24), réglé dans Réglages › Interface et non dans
    // l'éditeur. `null` = jamais réglé : module coupé (voir [ClusterConfigs.of]). Les profils
    // existants ont reçu les réglages communs d'avant à la mise à jour (ClusterProfiles).
    val cluster: ClusterConfig? = null,
    // Boutons flottants de ce profil (2026-10-24), réglés dans Raccourcis › Boutons flottants.
    // `null` = jamais réglés : aucune bulle (voir [FloatingSets]). Les profils existants ont reçu
    // les bulles communes d'avant à la mise à jour (FloatingProfiles).
    val floating: FloatingSet? = null
) {
    /** Volant chauffant à appliquer ? (profil d'avant la fonction → oui, comportement inchangé) */
    val appliesSteeringHeat: Boolean get() = steeringHeatEnabled ?: true

    /** Sièges chauffants à appliquer ? (idem) */
    val appliesSeatHeat: Boolean get() = seatHeatEnabled ?: true

    /** Régénération à appliquer ? (idem — issue #140) */
    val appliesRegen: Boolean get() = regenEnabled ?: true

    // Défauts pour un profil antérieur à la fonctionnalité : ce sont ceux que la voiture
    // rétablit elle-même à chaque démarrage, donc les appliquer ne change rien à l'état
    // habituel — et surtout, jamais un ESC désactivé par omission.
    val appliesEsc: Boolean get() = escEnabled ?: true
    val appliesDrowsiness: Boolean get() = drowsinessEnabled ?: true
    /** 2 = Standard. Valeur littérale : le modèle ne doit pas dépendre de la couche matérielle. */
    val appliesDrowsinessSensitivity: Int get() = drowsinessSensitivity ?: 2

    /**
     * A9 ([needed]) : l'éditeur y masquait les chauffages, mais les enregistrait « pris en compte,
     * éteints ». Un profil d'avant éteindrait donc les sièges et le volant : tant que ces réglages n'ont
     * pas été vus dans l'éditeur ([heatChosen]), ils comptent comme décochés. Marque portée par le profil,
     * et non une migration : elle vaut aussi pour un profil restauré ou importé plus tard.
     */
    fun forHeatChoice(needed: Boolean): DrivingProfile =
        if (!needed || heatChosen == true) this else copy(steeringHeatEnabled = false, seatHeatEnabled = false)

    // ── Catégories ───────────────────────────────────────────────────────────
    /** Page Conduite prise en compte ? (profil d'avant la fonction → oui, comportement inchangé) */
    val appliesDrive: Boolean get() = driveEnabled ?: true
    /** Page Sécurité prise en compte ? (idem) */
    val appliesSafety: Boolean get() = safetyEnabled ?: true
    /** Page Confort prise en compte ? (idem) */
    val appliesComfort: Boolean get() = comfortEnabled ?: true

    // Ce qui part RÉELLEMENT vers la voiture pour la page Confort, dont chaque réglage a déjà
    // son propre interrupteur : il faut la catégorie ET l'interrupteur. Les `applies…` plus
    // haut restent l'état de l'interrupteur seul — c'est eux que l'éditeur relit, sans quoi
    // couper la catégorie décocherait tout à l'enregistrement suivant.
    val writesSteeringHeat: Boolean get() = appliesComfort && appliesSteeringHeat
    val writesSeatHeat: Boolean get() = appliesComfort && appliesSeatHeat
    val writesClimate: Boolean get() = appliesComfort && hvacEnabled
    /** Consigne des feux de route automatiques, ou `null` = le profil n'y touche pas. */
    val writesAutoHighBeam: Boolean? get() = if (appliesComfort) autoHighBeam else null

    /** Consigne de l'alerte de collision arrière (page Sécurité), ou `null` = le profil n'y touche pas. */
    val writesRearCollision: Boolean? get() = if (appliesSafety) rearCollision else null

    // ── Son et vibration du maintien de voie (issue #345) ────────────────────
    /** Le réglage du profil sur ce firmware ; `null` = inchangé. Un profil d'avant garde le sien. */
    fun laneSoundChoice(gen: Gen): Boolean? = when {
        laneChosen == true -> laneSound
        gen == Gen.SWI132 -> lasAudibleWarning
        gen == Gen.SWI133 || gen == Gen.UNKNOWN -> null
        else -> soundWarning
    }

    fun laneVibrationChoice(gen: Gen): Boolean? = when {
        laneChosen == true -> laneVibration
        gen == Gen.SWI132 -> lasVibrationReminder
        else -> null
    }

    /**
     * Ce qui part vers la voiture : la page Sécurité, et un mode qui propose ces réglages. Exception, le
     * son d'un profil d'avant hors SWI132 : il partait quel que soit le mode, il continue.
     */
    fun writesLaneSound(gen: Gen): Boolean? = when {
        !appliesSafety -> null
        laneChosen != true && gen != Gen.SWI132 -> laneSoundChoice(gen)
        LaneWarnings.offered(gen, elkMode) -> laneSoundChoice(gen)
        else -> null
    }

    fun writesLaneVibration(gen: Gen): Boolean? =
        if (appliesSafety && LaneWarnings.offered(gen, elkMode)) laneVibrationChoice(gen) else null

    /** Même règle pour la régénération, qui vit sur la page Conduite. */
    val writesRegen: Boolean get() = appliesDrive && appliesRegen
}
