package com.mg4.control.model

import kotlin.math.max
import kotlin.math.roundToInt

/** Les quatre écrans du Garde-voiture qui ont une photo. [cle] : dans les réglages, ne pas changer. */
enum class KeeperMode(val cle: String) {
    WARM("warm"), DOG("dog"), WATCH("watch"), CAMP("camp");

    companion object {
        /** Même ordre que l'écran : le camping d'abord, puis la surveillance, puis le chien. */
        fun of(req: PreClimateRequest): KeeperMode = when {
            req.camping != null -> CAMP
            req.surveillance -> WATCH
            req.dog -> DOG
            else -> WARM
        }
    }
}

/**
 * Cadrage d'une image importée : [zoom] en % (100 = elle remplit juste la place), [x] et [y] en % de ce
 * qui dépasse (50 = centrée), [dim] = assombrie de tant de %.
 */
data class KeeperFraming(val zoom: Int = 100, val x: Int = 50, val y: Int = 50, val dim: Int = DEFAULT_DIM) {

    fun borne() = KeeperFraming(zoom.coerceIn(ZOOM_MIN, ZOOM_MAX), x.coerceIn(0, 100), y.coerceIn(0, 100), dim.coerceIn(0, DIM_MAX))

    companion object {
        const val ZOOM_MIN = 100
        const val ZOOM_MAX = 250
        const val DIM_MAX = 70
        /** Un titre blanc doit rester lisible sur une photo claire. */
        const val DEFAULT_DIM = 15
    }
}

/**
 * Images des écrans du Garde-voiture choisies par l'utilisateur (2026-11-29) — les règles, sans Android.
 * La place de l'image fait environ 1421 × 720 px sur l'écran de la voiture.
 */
object KeeperImages {
    const val BEST_W = 1440
    const val BEST_H = 720
    const val MIN_W = 960
    const val MIN_H = 480
    const val MAX_MB = 20
    const val MAX_BYTES = MAX_MB * 1024L * 1024L

    /** Plus grand côté de la copie gardée dans la voiture : de quoi zoomer, sans l'alourdir. */
    const val KEEP_PX = 2200
    /** En dessous, le décodage ne réduit plus : la copie perdrait en netteté. */
    private const val DECODE_PX = 1920

    /** Extensions montrées dans la liste ; le contenu est vérifié ensuite ([MIMES]). */
    val EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
    /** Ce que le contenu doit être : pas de HEIC (mal lu par Android 9), pas de GIF. */
    val MIMES = setOf("image/jpeg", "image/png", "image/webp")

    enum class Verdict { OK, TOO_SMALL, TOO_HEAVY, UNREADABLE }

    /** [w] × [h] : telle qu'on la verra, rotation de l'appareil photo comprise. */
    fun verdict(mime: String?, w: Int, h: Int, bytes: Long): Verdict = when {
        bytes > MAX_BYTES -> Verdict.TOO_HEAVY
        mime !in MIMES || w <= 0 || h <= 0 -> Verdict.UNREADABLE
        w < MIN_W || h < MIN_H -> Verdict.TOO_SMALL
        else -> Verdict.OK
    }

    /** Réduction au décodage (puissance de deux), pour ne pas charger 12 mégapixels en mémoire. */
    fun sampleSize(w: Int, h: Int): Int {
        var n = 1
        while (max(w, h) / (n * 2) >= DECODE_PX) n *= 2
        return n
    }

    /** Taille de la copie gardée : au plus [KEEP_PX] de côté, jamais agrandie. */
    fun keptSize(w: Int, h: Int): Pair<Int, Int> {
        val k = minOf(1f, KEEP_PX / max(w, h).toFloat())
        return (w * k).roundToInt().coerceAtLeast(1) to (h * k).roundToInt().coerceAtLeast(1)
    }

    /** Où poser l'image : agrandie [k] fois, décalée de ([dx], [dy]). */
    data class Placement(val k: Float, val dx: Float, val dy: Float)

    /** Image [iw] × [ih] dans une place [vw] × [vh] : elle la remplit toujours entièrement. */
    fun place(iw: Int, ih: Int, vw: Int, vh: Int, f: KeeperFraming): Placement {
        val c = f.borne()
        val k = max(vw / iw.toFloat(), vh / ih.toFloat()) * c.zoom / 100f
        return Placement(k, -(iw * k - vw) * c.x / 100f, -(ih * k - vh) * c.y / 100f)
    }

    /**
     * L'image glissée de ([pxX], [pxY]) : la part de ce qui dépasse qui suit le doigt. Un sens où rien ne
     * dépasse ne bouge pas. [x] et [y] en %, avec décimales : le doigt avance pixel par pixel.
     */
    fun drag(iw: Int, ih: Int, vw: Int, vh: Int, zoom: Int, x: Float, y: Float, pxX: Float, pxY: Float): Pair<Float, Float> {
        val k = max(vw / iw.toFloat(), vh / ih.toFloat()) * zoom / 100f
        val surX = iw * k - vw
        val surY = ih * k - vh
        return (if (surX > 1f) (x - pxX / surX * 100f).coerceIn(0f, 100f) else x) to
            (if (surY > 1f) (y - pxY / surY * 100f).coerceIn(0f, 100f) else y)
    }
}
