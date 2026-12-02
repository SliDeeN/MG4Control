package com.mg4.control.ui

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import com.mg4.control.R
import com.mg4.control.model.KeeperFraming
import com.mg4.control.model.KeeperImages
import com.mg4.control.model.KeeperMode
import com.mg4.control.service.OverlayKit
import kotlin.math.roundToInt

/**
 * Cadrage d'une image importée (2026-11-29, maquette validée) : l'aperçu est l'écran du mode lui-même
 * ([KeeperScene.apercu]) ; l'image se glisse au doigt, se zoome et s'assombrit. [valider] reçoit le
 * cadrage ; la fenêtre reste ouverte jusqu'à [fermer], pour qu'un échec d'enregistrement se voie.
 */
internal class KeeperFramingDialog(
    private val ctx: Context,
    private val mode: KeeperMode,
    private val image: Bitmap,
    depart: KeeperFraming,
    private val valider: (KeeperFraming, KeeperFramingDialog) -> Unit,
) {
    private var zoom = depart.zoom
    private var x = depart.x.toFloat()
    private var y = depart.y.toFloat()
    private var sombre = depart.dim
    private var dialog: AlertDialog? = null
    private lateinit var photo: ImageView

    fun cadrage() = KeeperFraming(zoom, x.roundToInt(), y.roundToInt(), sombre)

    @SuppressLint("ClickableViewAccessibility")
    fun ouvrir() {
        val vue = LayoutInflater.from(ctx).inflate(R.layout.dialog_keeper_framing, null)
        vue.findViewById<TextView>(R.id.keeper_framing_title).text =
            ctx.getString(R.string.keeper_img_frame_title, ctx.getString(KeeperScene.nom(mode)))
        // L'aperçu est aussi large que la fenêtre ; sur un petit écran, il se réduit pour laisser les boutons.
        val ecran = ctx.resources.displayMetrics
        val hauteur = minOf((ecran.heightPixels * PART_HAUTEUR).toInt(),
            (OverlayKit.dp(ctx, LARGEUR_DP - 2 * MARGE_DP) * KeeperScene.ECRAN_H_DP / KeeperScene.ECRAN_L_DP).toInt())
        val largeur = (hauteur * KeeperScene.ECRAN_L_DP / KeeperScene.ECRAN_H_DP).toInt()
        val cadre = vue.findViewById<FrameLayout>(R.id.keeper_framing_preview)
        cadre.layoutParams = cadre.layoutParams.apply { width = largeur; height = hauteur }
        val scene = KeeperScene.apercu(ctx, mode, largeur)
        cadre.addView(scene, 0, FrameLayout.LayoutParams(largeur, hauteur))
        photo = scene.findViewById(R.id.keeper_photo)
        photo.setImageDrawable(KeeperScene.drawable(ctx, image))
        photo.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placer() }

        var dernierX = 0f
        var dernierY = 0f
        // La couche du dessus prend les touchers : les boutons de l'aperçu ne sont que dessinés.
        vue.findViewById<View>(R.id.keeper_framing_touch).setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dernierX = e.x; dernierY = e.y }
                MotionEvent.ACTION_MOVE -> { glisser(e.x - dernierX, e.y - dernierY); dernierX = e.x; dernierY = e.y }
            }
            true
        }
        barre(vue.findViewById(R.id.keeper_framing_zoom), KeeperFraming.ZOOM_MAX - KeeperFraming.ZOOM_MIN,
            zoom - KeeperFraming.ZOOM_MIN) { zoom = KeeperFraming.ZOOM_MIN + it }
        barre(vue.findViewById(R.id.keeper_framing_dim), KeeperFraming.DIM_MAX, sombre) { sombre = it }
        vue.findViewById<View>(R.id.keeper_framing_center).setOnClickListener {
            x = 50f
            y = 50f
            vue.findViewById<SeekBar>(R.id.keeper_framing_zoom).progress = 0
            placer()
        }
        vue.findViewById<View>(R.id.keeper_framing_cancel).setOnClickListener { fermer() }
        vue.findViewById<View>(R.id.keeper_framing_save).setOnClickListener {
            it.isEnabled = false
            valider(cadrage(), this)
        }
        dialog = AppDialog.afficher(ctx, vue, LARGEUR_DP)
    }

    internal fun glisser(dx: Float, dy: Float) {
        val (nx, ny) = KeeperImages.drag(image.width, image.height, photo.width, photo.height, zoom, x, y, dx, dy)
        x = nx
        y = ny
        placer()
    }

    private fun placer() = KeeperScene.placer(photo, cadrage())

    private fun barre(b: SeekBar, maxi: Int, valeur: Int, regler: (Int) -> Unit) {
        b.max = maxi
        b.progress = valeur
        b.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { regler(p); placer() }
            override fun onStartTrackingTouch(s: SeekBar) = Unit
            override fun onStopTrackingTouch(s: SeekBar) = Unit
        })
    }

    /** L'enregistrement a échoué : on peut réessayer. */
    fun reessayer() {
        dialog?.findViewById<View>(R.id.keeper_framing_save)?.isEnabled = true
    }

    fun fermer() {
        dialog?.dismiss()
        dialog = null
    }

    private companion object {
        const val LARGEUR_DP = 1040f
        const val MARGE_DP = 20f
        /** Part de la hauteur de l'écran laissée à l'aperçu. */
        const val PART_HAUTEUR = 0.50f
    }
}
