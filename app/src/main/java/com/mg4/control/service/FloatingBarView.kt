package com.mg4.control.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.widget.FrameLayout
import android.widget.ImageView
import com.mg4.control.model.BubbleLook
import com.mg4.control.model.FloatingBar
import com.mg4.control.model.FloatingBars
import com.mg4.control.ui.BubbleIcons
import com.mg4.control.util.FloatingButtonSettings
import kotlin.math.roundToInt

/**
 * Une barre flottante (issue #328, 2026-12-22) : le fond arrondi et ses icônes, aux cotes de
 * [FloatingBars]. Une bascule activée a un rond plein derrière son icône. La vue ne traite aucun
 * toucher : [FloatingButtonsOverlay] s'en charge, avec [rangEn].
 */
@SuppressLint("ViewConstructor")
class FloatingBarView(ctx: Context, val barre: FloatingBar) : FrameLayout(ctx) {

    private val d = resources.displayMetrics.density
    private val allure = FloatingButtonSettings.styled(ctx, FloatingBars.look(barre))
    private val etats = HashMap<String, Boolean?>()
    /** Icône d'une application : ses couleurs d'origine, pas de teinte. */
    private val teintes = ArrayList<Boolean>()

    var enDeplacement = false
        set(v) { field = v; habiller() }

    init {
        val cote = px(FloatingBars.size(barre))
        val vertical = FloatingBars.vertical(barre)
        minimumWidth = px(if (vertical) FloatingBars.thicknessDp(barre) else FloatingBars.lengthDp(barre))
        minimumHeight = px(if (vertical) FloatingBars.lengthDp(barre) else FloatingBars.thicknessDp(barre))
        FloatingBars.items(barre).forEachIndexed { i, b ->
            val icone = BubbleIcons.forBar(ctx, b)
            teintes += icone.tint
            val marge = (cote * (if (icone.tint) 0.16f else 0.09f)).roundToInt()
            addView(ImageView(ctx).apply {
                setImageDrawable(icone.drawable)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(marge, marge, marge, marge)
                contentDescription = b.actionLabel
            }, LayoutParams(cote, cote).apply {
                val debut = px(FloatingBars.offsetDp(barre, i))
                val travers = px(FloatingBars.PAD)
                leftMargin = if (vertical) travers else debut
                topMargin = if (vertical) debut else travers
            })
        }
        habiller()
    }

    private fun px(dp: Int): Int = (dp * d).roundToInt()

    /** Rang de l'icône en ([x], [y]) px depuis le coin de la barre ; `null` entre deux icônes. */
    fun rangEn(x: Float, y: Float): Int? = FloatingBars.hit(barre, x / d, y / d)

    fun porte(id: String): Boolean = FloatingBars.items(barre).any { it.id == id }

    /** Nouvel état de la bascule [id] ; `null` = inconnu. */
    fun etat(id: String, etat: Boolean?) {
        if (etats[id] == etat) return
        etats[id] = etat
        habiller()
    }

    /** Même allure que [autre], bascules comprises : le double montré pendant un déplacement. */
    fun copierEtats(autre: FloatingBarView) { etats.putAll(autre.etats); habiller() }

    private fun habiller() {
        val couleur = FloatingButtonSettings.colorOf(context, allure)
        val fond = BubbleLook.paint(allure, couleur, null, enDeplacement)
        val pleine = BubbleLook.paint(allure, couleur, true)
        background = GradientDrawable().apply {
            cornerRadius = px(FloatingBars.thicknessDp(barre)) / 2f
            setColor(fond.background)
            fond.border?.let { setStroke((2 * d).roundToInt(), it) }
        }
        FloatingBars.items(barre).forEachIndexed { i, b ->
            val v = getChildAt(i) as ImageView
            val active = etats[b.id] == true
            v.background = if (active) GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(pleine.background) } else null
            v.imageTintList = if (teintes[i]) ColorStateList.valueOf(if (active) pleine.text else fond.text) else null
        }
    }
}
