package com.mg4.control.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.widget.FrameLayout
import android.widget.ImageView
import com.mg4.control.model.BubbleInfo
import com.mg4.control.model.BubbleLook
import com.mg4.control.model.FloatingBar
import com.mg4.control.model.FloatingBars
import com.mg4.control.ui.BubbleIcons
import com.mg4.control.util.FloatingButtonSettings
import kotlin.math.roundToInt

/**
 * Une barre flottante (issue #328, 2026-12-22) : le fond arrondi et ses icônes, aux cotes de
 * [FloatingBars]. Une bascule activée a un rond plein derrière son icône. Une information montre sa
 * valeur ([BarInfoCell], 2026-12-24) ; activée (oui / non), elle est pleine aussi. La vue ne traite
 * aucun toucher : [FloatingButtonsOverlay] s'en charge, avec [rangEn].
 */
@SuppressLint("ViewConstructor")
class FloatingBarView(ctx: Context, val barre: FloatingBar) : FrameLayout(ctx) {

    private val d = resources.displayMetrics.density
    private val allure = FloatingButtonSettings.styled(ctx, FloatingBars.look(barre))
    private val etats = HashMap<String, Boolean?>()
    /** Icône d'une application : ses couleurs d'origine, pas de teinte. */
    private val teintes = ArrayList<Boolean>()
    private val largeurs = BarCells.widths(ctx)

    var enDeplacement = false
        set(v) { field = v; habiller() }

    init {
        val cote = px(FloatingBars.size(barre))
        val vertical = FloatingBars.vertical(barre)
        minimumWidth = px(if (vertical) FloatingBars.thicknessDp(barre, largeurs) else FloatingBars.lengthDp(barre, largeurs))
        minimumHeight = px(if (vertical) FloatingBars.lengthDp(barre, largeurs) else FloatingBars.thicknessDp(barre, largeurs))
        FloatingBars.items(barre).forEachIndexed { i, b ->
            val icone = BubbleIcons.forBar(ctx, b)
            teintes += icone.tint
            val marge = (cote * (if (icone.tint) 0.16f else 0.09f)).roundToInt()
            val largeur = px(FloatingBars.cellDp(barre, b, largeurs))
            addView(if (BubbleInfo.isInfo(b)) BarInfoCell(ctx, FloatingBars.infoStyle(barre, b), icone, cote, largeur)
            else ImageView(ctx).apply {
                setImageDrawable(icone.drawable)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(marge, marge, marge, marge)
                contentDescription = b.actionLabel
            }, LayoutParams(largeur, cote).apply {
                val debut = px(FloatingBars.offsetDp(barre, i, largeurs))
                // Barre verticale élargie par une information : chaque case y est centrée.
                val travers = px(FloatingBars.PAD) + (px(FloatingBars.acrossDp(barre, largeurs)) - (if (vertical) largeur else cote)) / 2
                leftMargin = if (vertical) travers else debut
                topMargin = if (vertical) debut else travers
            })
        }
        habiller()
    }

    private fun px(dp: Int): Int = (dp * d).roundToInt()

    /** Rang de l'icône en ([x], [y]) px depuis le coin de la barre ; `null` entre deux icônes. */
    fun rangEn(x: Float, y: Float): Int? = FloatingBars.hit(barre, x / d, y / d, largeurs)

    fun porte(id: String): Boolean = FloatingBars.items(barre).any { it.id == id }

    /** Nouvel état de la bascule [id] ; `null` = inconnu. */
    fun etat(id: String, etat: Boolean?) {
        if (etats[id] == etat) return
        etats[id] = etat
        habiller()
    }

    private fun cellule(id: String): BarInfoCell? =
        FloatingBars.items(barre).indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { getChildAt(it) as? BarInfoCell }

    /** Nouvelle valeur de l'information [id], et son état si c'est un oui / non. */
    fun info(id: String, valeur: String, etat: Boolean?) {
        cellule(id)?.afficher(valeur)
        etat(id, etat)
    }

    /** Même allure que [autre], bascules et valeurs comprises : le double montré pendant un déplacement. */
    fun copierEtats(autre: FloatingBarView) {
        etats.putAll(autre.etats)
        FloatingBars.items(barre).forEach { b -> autre.cellule(b.id)?.let { cellule(b.id)?.afficher(it.valeur) } }
        habiller()
    }

    private fun habiller() {
        val couleur = FloatingButtonSettings.colorOf(context, allure)
        val fond = BubbleLook.paint(allure, couleur, null, enDeplacement)
        val pleine = BubbleLook.paint(allure, couleur, true)
        background = GradientDrawable().apply {
            // Les bouts d'une barre de raccourcis, même quand une information l'élargit.
            cornerRadius = px(FloatingBars.size(barre) + 2 * FloatingBars.PAD) / 2f
            setColor(fond.background)
            fond.border?.let { setStroke((2 * d).roundToInt(), it) }
        }
        FloatingBars.items(barre).forEachIndexed { i, b ->
            val v = getChildAt(i)
            val active = etats[b.id] == true
            if (v is BarInfoCell) {
                v.background = if (active) GradientDrawable().apply { cornerRadius = px(FloatingBars.size(barre)) / 2f; setColor(pleine.background) } else null
                v.teinter(if (active) pleine.text else fond.text, fond.halo && !active, CONTOUR, d)
                return@forEachIndexed
            }
            v as ImageView
            v.background = if (active) GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(pleine.background) } else null
            v.imageTintList = if (teintes[i]) ColorStateList.valueOf(if (active) pleine.text else fond.text) else null
        }
    }

    private companion object {
        /** Contour du texte d'une barre presque sans fond, comme celui d'une bulle. */
        val CONTOUR = android.graphics.Color.argb(0xCC, 0, 0, 0)
    }
}
