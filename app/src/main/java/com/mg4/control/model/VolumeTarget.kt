package com.mg4.control.model

/**
 * Le volume que règle un raccourci Volume + / − (2026-12-13) : celui du son en cours, comme la touche de la
 * voiture. Avant, c'était toujours le média : pendant une annonce GPS, la musique baissait et pas la voix.
 *
 * [oldSdkType] : type de `SmartSoundManager` (SWI133/68/165). [a9Type] : type d'`ICarAudioService` (A9), qui
 * refuse le 4 — la navigation et les voix y partagent un volume, le 2. Relevés dans les firmwares. Kotlin pur.
 */
enum class VolumeTarget(val oldSdkType: Int, val a9Type: Int) {
    MEDIA(0, 0),
    CALL(1, 1),
    /** Assistant vocal et synthèse vocale. */
    VOICE(2, 2),
    RING(3, 3),
    NAVIGATION(4, 2);

    companion object {
        /**
         * Ancien SDK : `getCurrentAudioUsage()` rend l'usage Android du son en cours. Même table que la touche
         * de la voiture (SystemUI, `HardKeyVolumeHandler`) ; tout le reste, illisible compris : le média.
         */
        fun ofUsage(usage: Int): VolumeTarget = when (usage) {
            2, 3   -> CALL
            11, 16 -> VOICE
            6      -> RING
            12     -> NAVIGATION
            else   -> MEDIA
        }

        /** A9 : `getCurrentAudioType()` rend déjà un type. Le 5 (notification, trop bref pour être visé) : le média. */
        fun ofA9Type(type: Int): VolumeTarget = when (type) {
            1    -> CALL
            2    -> NAVIGATION
            3    -> RING
            else -> MEDIA
        }

        fun step(level: Int, delta: Int, max: Int): Int = (level + delta).coerceIn(0, max)
    }
}
