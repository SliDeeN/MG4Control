package com.mg4.control.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import kotlin.math.sin
import kotlin.random.Random

/**
 * La nuit du camping, sur sa photo (choisi le 2026-11-29 sur image animée) : la lanterne de la tente
 * vacille doucement et des étoiles scintillent. Les positions sont celles de keeper_camp.jpg, dans son
 * repère de 870 × 580 ([cadrage]) ; la vue se pose exactement sur la photo.
 */
class KeeperNightView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : KeeperEffectView(context, attrs) {

    private val lueur by lazy { halo(255, 176, 84) }
    private val etoile by lazy { halo(214, 228, 255) }

    private val hasard = Random(194)
    /** Par étoile : éclat, phase, rythme. */
    private val tirages = FloatArray(ETOILES.size / 2 * 3) { hasard.nextFloat() }

    /** Force de la flamme, de 0,15 à 1 : elle respire, avec de petits à-coups. */
    internal fun flamme(): Float {
        val s = t
        return (0.62f + 0.20f * sin(s * 1.9f) + 0.12f * sin(s * 4.7f + 1.3f) + 0.10f * sin(s * 9.1f + 0.4f) * sin(s * 0.8f))
            .coerceIn(0.15f, 1f)
    }

    override fun dessiner(canvas: Canvas) {
        val c = cadrage(width, height)
        val s = t
        val f = flamme()
        // La toile de tente, la flamme, puis son reflet sur l'herbe.
        lumiere(canvas, c, lueur, 150f, 352f, 112f, 86f, 0.52f * f)
        lumiere(canvas, c, lueur, 150f + sin(s * 5f), 347f, 20f, 24f, 0.95f * f)
        lumiere(canvas, c, lueur, 205f, 408f, 130f, 30f, 0.30f * f)
        for (i in 0 until ETOILES.size / 2) {
            val eclat = tirages[i * 3]
            val scintille = 0.5f + 0.5f * sin(s * (0.7f + 1.6f * tirages[i * 3 + 2]) + tirages[i * 3 + 1] * 6.28f)
            val r = (3.1f + 5.1f * eclat) * (0.8f + 0.3f * scintille)
            lumiere(canvas, c, etoile, ETOILES[i * 2].toFloat(), ETOILES[i * 2 + 1].toFloat(), r, r,
                (0.12f + 0.88f * scintille * scintille) * (0.45f + 0.55f * eclat))
        }
    }

    internal companion object {
        /** Haut de la photo coupé : juste assez pour garder la lune et le ciel (centrée, elle les perdait). */
        const val HAUT = 42f

        fun cadrage(l: Int, h: Int) = KeeperPhoto.calee(l, h, HAUT)

        /** Étoiles (x, y), vérifiées une à une : dans le ciel, hors de la lune, des arbres et des montagnes. */
        val ETOILES = intArrayOf(
            587, 67, 828, 79, 672, 80, 727, 69, 456, 71, 772, 88, 539, 110, 574, 59, 735, 91, 659, 55, 599, 93,
            484, 94, 553, 84, 838, 58, 680, 47, 413, 94, 844, 89, 513, 83, 568, 95, 553, 52, 499, 86, 405, 61,
            619, 83, 537, 77, 641, 57, 550, 66, 429, 84, 798, 65, 526, 103, 651, 92, 439, 55, 461, 89, 720, 47,
            706, 68, 578, 84, 806, 101, 527, 89, 734, 50, 522, 53, 682, 69, 412, 79, 815, 87, 646, 106, 558, 111,
        )
    }
}
