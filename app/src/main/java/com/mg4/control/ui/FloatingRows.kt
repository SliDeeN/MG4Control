package com.mg4.control.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.LabelFormatter
import com.google.android.material.slider.Slider
import com.mg4.control.R
import com.mg4.control.model.BubbleLook
import com.mg4.control.model.BubbleStyle
import com.mg4.control.service.OverlayKit

/**
 * Les lignes de la page « Boutons flottants » (2026-12-22), les mêmes pour un bouton, une barre, le
 * style commun et les options : un libellé de 170 dp, puis des boutons de 64 dp, un curseur ou des
 * tuiles.
 */
internal class FloatingRows(val ctx: Context) {

    fun dp(v: Float) = OverlayKit.dp(ctx, v)

    fun rangee(vararg vues: View) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        vues.forEach { v -> if (v.layoutParams == null) addView(v) else addView(v, v.layoutParams) }
    }

    fun dessus(marge: Float) = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(marge) }

    /** Une ligne : son libellé, puis [vues]. */
    fun ligne(carte: LinearLayout, titre: Int, vararg vues: View) {
        carte.addView(rangee(TextView(ctx).apply {
            setText(titre)
            textSize = 19f
            setTextColor(ctx.getColor(R.color.text_secondary))
            layoutParams = LinearLayout.LayoutParams(dp(170f), LinearLayout.LayoutParams.WRAP_CONTENT)
        }, *vues), dessus(10f))
    }

    /** Une ligne de choix exclusifs, de même largeur. */
    fun choix(carte: LinearLayout, titre: Int, options: List<Triple<String, Boolean, () -> Unit>>) =
        ligne(carte, titre, *options.mapIndexed { i, (texte, on, action) ->
            large(bouton(texte, on, action), 1f, if (i < options.lastIndex) 4f else 0f)
        }.toTypedArray())

    /** [v] sur [poids] parts de la ligne, haute de 64 dp. */
    fun large(v: View, poids: Float, marge: Float = 8f): View = v.apply {
        layoutParams = LinearLayout.LayoutParams(0, dp(64f), poids).also { it.marginEnd = dp(marge) }
    }

    fun ajuste(v: View, marge: Float = 8f): View = v.apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(64f)).also { it.marginEnd = dp(marge) }
    }

    fun carre(v: View, marge: Float = 8f): View = v.apply {
        layoutParams = LinearLayout.LayoutParams(dp(64f), dp(64f)).also { it.marginEnd = dp(marge) }
    }

    fun titre(texte: CharSequence) = TextView(ctx).apply {
        text = texte
        textSize = 21f
        setTypeface(typeface, Typeface.BOLD)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setTextColor(ctx.getColor(R.color.text_primary))
    }

    fun note(texte: CharSequence) = TextView(ctx).apply {
        text = texte
        textSize = 17f
        setTextColor(ctx.getColor(R.color.dash_text_lo))
    }

    /** [choisi] : `null` = un bouton d'action, pas un choix. */
    fun bouton(texte: CharSequence, choisi: Boolean?, action: () -> Unit) = MaterialButton(ctx).apply {
        text = texte
        isAllCaps = false
        textSize = 18f
        maxLines = 2
        insetTop = 0
        insetBottom = 0
        cornerRadius = dp(14f)
        strokeWidth = dp(1f)
        strokeColor = ColorStateList.valueOf(ctx.getColor(R.color.dash_border))
        backgroundTintList = ColorStateList.valueOf(ctx.getColor(R.color.dash_btn))
        setTextColor(ctx.getColor(R.color.text_primary))
        choisi?.let { ProfileChips.peindre(this, it) }
        setOnClickListener { action() }
    }

    /** Un bouton qui ouvre une liste. */
    fun menu(texte: CharSequence, action: () -> Unit) = bouton("$texte  ▾", null, action)

    /** Un menu dont les choix tiennent dans une petite liste. */
    fun menu(titre: Int, options: List<String>, choisi: Int, surChoix: (Int) -> Unit) = menu(options.getOrElse(choisi) { "—" }) {
        AppDialog.choisir(ctx, ctx.getString(titre), options.map { AppDialog.Choix(it) },
            annuler = ctx.getString(R.string.profile_cancel), choisi = choisi, onChoix = surChoix)
    }

    fun tuile(image: Drawable?, teinte: Boolean, on: Boolean, nom: String, action: () -> Unit): View = FrameLayout(ctx).apply {
        OverlayKit.fond(this, ctx.getColor(if (on) R.color.dash_accent_dim else R.color.dash_btn),
            ctx.getColor(if (on) R.color.dash_accent else R.color.dash_border), dp(if (on) 2f else 1f), rayon = dp(14f).toFloat())
        addView(ImageView(ctx).apply {
            setImageDrawable(image)
            if (teinte) imageTintList = ColorStateList.valueOf(ctx.getColor(if (on) R.color.dash_accent else R.color.text_primary))
        }, FrameLayout.LayoutParams(dp(36f), dp(36f), Gravity.CENTER))
        contentDescription = nom
        setOnClickListener { action() }
    }

    /**
     * Une information dans la ligne des éléments d'une barre : son icône et [valeur], large de deux tuiles.
     * Le texte est rendu à part, pour suivre la valeur sans repeindre la ligne.
     */
    fun tuileInfo(image: Drawable?, on: Boolean, nom: String, valeur: CharSequence, action: () -> Unit): Pair<View, TextView> {
        val couleur = ctx.getColor(if (on) R.color.dash_accent else R.color.text_primary)
        val texte = TextView(ctx).apply {
            text = valeur
            textSize = 17f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(couleur)
        }
        return rangee(ImageView(ctx).apply {
            setImageDrawable(image)
            imageTintList = ColorStateList.valueOf(couleur)
            layoutParams = LinearLayout.LayoutParams(dp(30f), dp(30f)).also { it.marginEnd = dp(6f) }
        }, texte).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8f), 0, dp(8f), 0)
            OverlayKit.fond(this, ctx.getColor(if (on) R.color.dash_accent_dim else R.color.dash_btn),
                ctx.getColor(if (on) R.color.dash_accent else R.color.dash_border), dp(if (on) 2f else 1f), rayon = dp(14f).toFloat())
            contentDescription = nom
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(dp(136f), dp(64f)).also { it.marginEnd = dp(8f) }
        } to texte
    }

    /**
     * Un curseur et sa valeur écrite. [surValeur] reçoit la valeur de l'utilisateur et rend celle qui est
     * retenue (aimantée, ou ramenée à ce qui tient) : le curseur s'y met.
     */
    fun curseur(min: Int, max: Int, pas: Int, valeur: Int, texte: (Int) -> String, surValeur: (Int) -> Int): Array<View> {
        val lu = TextView(ctx).apply {
            text = texte(valeur)
            gravity = Gravity.END
            textSize = 19f
            setTextColor(ctx.getColor(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(dp(110f), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val s = Slider(ctx).apply {
            valueFrom = min.toFloat()
            valueTo = max.toFloat()
            stepSize = pas.toFloat()
            value = valeur.coerceIn(min, max).toFloat()
            labelBehavior = LabelFormatter.LABEL_GONE
            thumbRadius = dp(14f)
            trackHeight = dp(10f)
            isTickVisible = false
            thumbTintList = ColorStateList.valueOf(ctx.getColor(R.color.dash_accent))
            trackActiveTintList = ColorStateList.valueOf(ctx.getColor(R.color.dash_accent))
            trackInactiveTintList = ColorStateList.valueOf(ctx.getColor(R.color.dash_border))
            addOnChangeListener { s, v, parUtilisateur ->
                if (!parUtilisateur) return@addOnChangeListener
                val retenue = surValeur(v.toInt())
                if (retenue.toFloat() != v) s.value = retenue.toFloat()
                lu.text = texte(retenue)
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(64f), 1f)
        }
        return arrayOf(s, lu)
    }

    /**
     * Les réglages d'un style : couleur, fond, opacité, bordure et atténuation. [lire] à chaque
     * changement : le style a pu changer entre-temps ; [surChange] l'enregistre, [repeindre] : les
     * boutons de cette page changent d'allure.
     */
    fun style(carte: LinearLayout, lire: () -> BubbleStyle, surChange: (BubbleStyle) -> Unit, repeindre: () -> Unit) {
        val s = lire()
        // Lu comme le fait une bulle : bornes et valeurs d'origine au même endroit.
        val allure = com.mg4.control.model.BubbleStyles.with(com.mg4.control.model.FloatingButton(id = "", action = ""), s)
        val couleurs = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        CouleurRangee(ctx, couleurs, defaut = { com.mg4.control.model.BubbleColors.DEFAULT }, compacte = true) { c ->
            surChange(lire().copy(color = c))
        }.peindre(s.color ?: com.mg4.control.model.BubbleColors.DEFAULT)
        ligne(carte, R.string.floating_field_color, couleurs)
        choix(carte, R.string.floating_field_fill, listOf(BubbleLook.FILL_DARK to R.string.floating_fill_dark,
            BubbleLook.FILL_TINT to R.string.floating_fill_tint, BubbleLook.FILL_LIGHT to R.string.floating_fill_light,
            BubbleLook.FILL_BLACK to R.string.floating_fill_black).map { (f, nom) ->
            Triple(ctx.getString(nom), BubbleLook.fill(allure) == f) { surChange(lire().copy(fill = f.takeIf { it != BubbleLook.FILL_DARK })); repeindre() }
        })
        ligne(carte, R.string.floating_field_opacity, *curseur(0, 100, BubbleLook.OPACITY_STEP,
            BubbleLook.opacity(allure) / BubbleLook.OPACITY_STEP * BubbleLook.OPACITY_STEP,
            { ctx.getString(R.string.floating_opacity_value, it) }) { v -> surChange(lire().copy(opacity = v)); v })
        ligne(carte, R.string.floating_options,
            large(bouton(ctx.getString(R.string.floating_field_border), BubbleLook.border(allure)) {
                surChange(lire().copy(border = if (BubbleLook.border(allure)) false else null)); repeindre()
            }, 1f, 4f),
            large(bouton(ctx.getString(R.string.floating_field_dim), BubbleLook.dims(allure)) {
                surChange(lire().copy(dimIdle = if (BubbleLook.dims(allure)) null else true)); repeindre()
            }, 1f, 0f))
        if (BubbleLook.dims(allure)) carte.addView(note(ctx.getString(R.string.floating_dim_hint)), dessus(4f))
    }
}
