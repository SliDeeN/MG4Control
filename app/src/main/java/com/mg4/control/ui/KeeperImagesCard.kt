package com.mg4.control.ui

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.mg4.control.R
import com.mg4.control.model.KeeperFraming
import com.mg4.control.model.KeeperMode
import com.mg4.control.service.OverlayKit
import com.mg4.control.util.KeeperImageStore

/**
 * Carte « Images des écrans » de la page Garde-voiture (2026-11-29) : une image par mode, d'origine ou
 * importée. [parcourir] ouvre le sélecteur de fichiers d'Android ; sa réponse revient par [surFichier].
 */
internal class KeeperImagesCard(private val parcourir: () -> Unit) {

    private val main = Handler(Looper.getMainLooper())
    private var groupe: ViewGroup? = null
    private var cellules = emptyMap<KeeperMode, View>()
    private var importation: KeeperImportDialog? = null
    /** Une lecture à la fois. */
    private var enCours = false

    fun bind(g: ViewGroup) {
        groupe = g
        g.removeAllViews()
        cellules = KeeperMode.entries.mapIndexed { i, m ->
            val c = LayoutInflater.from(g.context).inflate(R.layout.item_keeper_image, g, false)
            (c.layoutParams as LinearLayout.LayoutParams).marginStart = if (i > 0) OverlayKit.dp(g.context, 12f) else 0
            c.findViewById<TextView>(R.id.keeper_image_mode).setText(KeeperScene.nom(m))
            c.findViewById<View>(R.id.keeper_image_import).setOnClickListener { ouvrirImport(m) }
            c.findViewById<View>(R.id.keeper_image_frame).setOnClickListener { recadrer(m) }
            c.findViewById<View>(R.id.keeper_image_reset).setOnClickListener { retablir(m) }
            g.addView(c)
            m to c
        }.toMap()
        KeeperMode.entries.forEach { peindre(it) }
    }

    fun unbind() {
        importation?.fermer()
        importation = null
        groupe = null
        cellules = emptyMap()
    }

    private val ctx: Context? get() = groupe?.context

    private fun peindre(m: KeeperMode) {
        val c = cellules[m] ?: return
        val vue = c.findViewById<ImageView>(R.id.keeper_image_thumb)
        val perso = KeeperImageStore.image(c.context, m)
        c.findViewById<TextView>(R.id.keeper_image_name).text = perso?.nom ?: c.context.getString(R.string.keeper_img_default)
        c.findViewById<MaterialButton>(R.id.keeper_image_import).setText(if (perso == null) R.string.keeper_img_import else R.string.keeper_img_change)
        for (id in listOf(R.id.keeper_image_frame, R.id.keeper_image_reset))
            c.findViewById<View>(id).visibility = if (perso == null) View.GONE else View.VISIBLE
        vue.tag = perso
        if (perso == null) {
            vue.clearColorFilter()
            vue.scaleType = ImageView.ScaleType.CENTER_CROP
            vue.setImageResource(KeeperScene.imageOrigine(m))
            return
        }
        vue.setImageDrawable(null)
        Thread {
            val b = KeeperImageStore.vignette(perso.fichier, VIGNETTE_PX) ?: return@Thread
            main.post {
                if (vue.tag != perso) return@post
                vue.setImageDrawable(KeeperScene.drawable(vue.context, b))
                KeeperScene.placer(vue, perso.cadrage)
                vue.post { if (vue.tag == perso) KeeperScene.placer(vue, perso.cadrage) }
            }
        }.start()
    }

    private fun ouvrirImport(m: KeeperMode) {
        val c = ctx ?: return
        modeEnCours = m
        importation = KeeperImportDialog(c, m, parcourir = parcourir) { f -> lire(m) { KeeperImageStore.lire(c.applicationContext, f) } }
            .also { it.ouvrir() }
    }

    /** Fichier rendu par le sélecteur d'Android, pour le mode dont la fenêtre d'import était ouverte. */
    fun surFichier(uri: Uri?) {
        val c = ctx ?: return
        lire(modeEnCours) { if (uri == null) null else KeeperImageStore.lire(c.applicationContext, uri) }
    }

    private fun lire(m: KeeperMode, lecture: () -> KeeperImageStore.Lecture?) {
        if (enCours) return
        enCours = true
        importation?.lecture()
        Thread {
            val r = lecture()
            main.post {
                enCours = false
                val c = ctx ?: return@post
                when (r) {
                    is KeeperImageStore.Lecture.Ok -> {
                        importation?.fermer()
                        importation = null
                        cadrer(m, r.image)
                    }
                    is KeeperImageStore.Lecture.Refus -> { importation?.recharger(); KeeperImportDialog.refuser(c, r.verdict) }
                    null -> importation?.recharger()
                }
            }
        }.start()
    }

    private fun cadrer(m: KeeperMode, image: KeeperImageStore.Lue) {
        val c = ctx ?: return
        KeeperFramingDialog(c, m, image.bitmap, KeeperFraming()) { cadrage, fenetre ->
            Thread {
                val ok = KeeperImageStore.enregistrer(c.applicationContext, m, image, cadrage)
                main.post {
                    if (ok) fenetre.fermer() else {
                        fenetre.reessayer()
                        Toast.makeText(c.applicationContext, c.getString(R.string.keeper_img_failed), Toast.LENGTH_LONG).show()
                    }
                    peindre(m)
                }
            }.start()
        }.ouvrir()
    }

    private fun recadrer(m: KeeperMode) {
        val c = ctx ?: return
        val i = KeeperImageStore.image(c, m) ?: return peindre(m)
        val b = KeeperImageStore.charger(i)
        if (b == null) { KeeperImportDialog.refuser(c, com.mg4.control.model.KeeperImages.Verdict.UNREADABLE); return }
        KeeperFramingDialog(c, m, b, i.cadrage) { cadrage, fenetre ->
            KeeperImageStore.recadrer(c, m, cadrage)
            fenetre.fermer()
            peindre(m)
        }.ouvrir()
    }

    private fun retablir(m: KeeperMode) {
        val c = ctx ?: return
        AppDialog.confirmer(c, titre = c.getString(R.string.keeper_img_reset_title), message = c.getString(R.string.keeper_img_reset_text),
            ton = AppDialog.Ton.ALERTE, oui = c.getString(R.string.keeper_img_reset), non = c.getString(R.string.profile_cancel),
            onOui = { KeeperImageStore.retablir(c, m); peindre(m) })
    }

    private companion object {
        const val VIGNETTE_PX = 480
        /** Gardé hors de la carte : le sélecteur d'Android peut recréer la page avant de répondre. */
        var modeEnCours = KeeperMode.WARM
    }
}
