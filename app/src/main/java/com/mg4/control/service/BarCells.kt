package com.mg4.control.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.mg4.control.model.BubbleInfo
import com.mg4.control.model.CellWidth
import com.mg4.control.model.FloatingBars
import com.mg4.control.ui.AndroidRuleWords
import com.mg4.control.ui.BubbleIcons
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Les cotes d'une information dans une barre flottante (2026-12-24, maquette A validée), en parts du
 * côté d'une icône : tout suit le curseur « Taille ».
 */
object BarCells {

    /** Côté de l'icône. */
    const val ICONE = 0.5f
    const val ICONE_DESSUS = 0.42f
    /** Taille du texte : à côté de l'icône ou seul, puis sous elle. */
    const val TEXTE = 0.38f
    const val TEXTE_DESSOUS = 0.3f
    /** Entre l'icône et la valeur, et aux deux bouts de la case. */
    const val ECART = 0.1f
    const val BORD = 0.06f
    /** Un nom très long (un profil) n'élargit pas la case au-delà : son texte rétrécit, puis se coupe. */
    private const val LARGEUR_MAX = 5f

    fun texte(style: String): Float = if (style == BubbleInfo.STYLE_STACK) TEXTE_DESSOUS else TEXTE

    /** Largeurs mesurées pour la langue, les unités et les profils du moment. */
    fun widths(ctx: Context): CellWidth {
        val mots by lazy { AndroidRuleWords(ctx) }
        val connues = HashMap<String, Int>()
        val pinceau = TextPaint(TextPaint.ANTI_ALIAS_FLAG)
        return { barre, info ->
            val cote = FloatingBars.size(barre)
            val style = FloatingBars.infoStyle(barre, info)
            // Le côté et le sens en font partie : la même mesure sert à essayer un réglage.
            connues.getOrPut("$cote $style ${info.info} ${info.unit} ${info.net} ${info.seconds}") {
                pinceau.textSize = cote * texte(style)
                val valeur = InfoTexts.widest(ctx, mots, info).maxOfOrNull { pinceau.measureText(it) } ?: 0f
                val icone = if (style == BubbleInfo.STYLE_ICON) cote * (ICONE + ECART) else 0f
                ceil((valeur + icone + 2 * BORD * cote).coerceAtMost(cote * LARGEUR_MAX)).toInt() + 1
            }
        }
    }
}

/** La case d'une information : son icône et sa valeur, ou la valeur seule ; de taille fixe. */
@SuppressLint("ViewConstructor")
class BarInfoCell(ctx: Context, private val style: String, icone: BubbleIcons.Icone?, cote: Int, private val largeur: Int) : LinearLayout(ctx) {

    private val image: ImageView? = icone?.takeIf { style != BubbleInfo.STYLE_VALUE }?.let { i ->
        ImageView(ctx).apply { setImageDrawable(i.drawable); scaleType = ImageView.ScaleType.FIT_CENTER }
    }
    private val texte = TextView(ctx).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
    }
    private val corps = cote * BarCells.texte(style)
    /** Place de la valeur, en px. */
    private val place: Float

    var valeur: String = ""
        private set

    init {
        val dessus = style == BubbleInfo.STYLE_STACK
        orientation = if (dessus) VERTICAL else HORIZONTAL
        gravity = Gravity.CENTER
        val c = (cote * if (dessus) BarCells.ICONE_DESSUS else BarCells.ICONE).roundToInt()
        val ecart = if (image == null || dessus) 0 else (cote * BarCells.ECART).roundToInt()
        image?.let { addView(it, LayoutParams(c, c).apply { marginEnd = ecart }) }
        addView(texte, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        place = largeur - (if (image == null || dessus) 0 else c + ecart) - 2 * BarCells.BORD * cote
        afficher(BubbleInfo.UNKNOWN)
    }

    /** [v] à sa taille normale ; plus longue que prévu, elle rétrécit, puis se coupe : la case ne bouge pas. */
    fun afficher(v: String) {
        if (v == valeur) return
        valeur = v
        texte.setTextSize(TypedValue.COMPLEX_UNIT_PX, corps)
        val l = texte.paint.measureText(v)
        if (l > place) texte.setTextSize(TypedValue.COMPLEX_UNIT_PX, corps * (place / l * MARGE).coerceAtLeast(RETRECI_MIN))
        texte.maxWidth = ceil(place).toInt() + 1
        texte.text = v
    }

    fun teinter(couleur: Int, halo: Boolean, contour: Int, densite: Float) {
        texte.setTextColor(couleur)
        if (halo) texte.setShadowLayer(3 * densite, 0f, 0f, contour) else texte.setShadowLayer(0f, 0f, 0f, 0)
        image?.imageTintList = ColorStateList.valueOf(couleur)
    }

    private companion object {
        const val RETRECI_MIN = 0.7f
        /** La largeur d'un texte ne suit pas exactement sa taille : un peu moins que la place. */
        const val MARGE = 0.98f
    }
}
