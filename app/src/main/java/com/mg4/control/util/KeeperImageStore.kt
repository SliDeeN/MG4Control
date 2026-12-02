package com.mg4.control.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Environment
import com.mg4.control.R
import com.mg4.control.debug.AppLogger
import com.mg4.control.hardware.MG4Hardware
import com.mg4.control.model.KeeperFraming
import com.mg4.control.model.KeeperImages
import com.mg4.control.model.KeeperMode
import java.io.File
import java.io.InputStream
import java.util.Locale

/**
 * Images des écrans du Garde-voiture choisies par l'utilisateur (2026-11-29). Le fichier choisi est COPIÉ
 * dans l'application, redressé et réduit : un chemin vers la clé ne survivrait pas à son retrait. Leurs
 * réglages ont leur propre fichier, hors de la sauvegarde (#269) : les images n'y sont pas non plus.
 */
object KeeperImageStore {

    private const val TAG = "MG4_KEEPER_IMG"
    private const val PREFS = "mg4_keeper_images"
    private const val PROFONDEUR_MAX = 4
    private const val FICHIERS_MAX = 200
    private const val QUALITE_JPEG = 92

    /** Une image importée : sa copie, le nom du fichier d'origine et son cadrage. */
    data class Image(val fichier: File, val nom: String, val cadrage: KeeperFraming)

    /** Un fichier trouvé sur la clé ou dans Téléchargements. [largeur] × [hauteur], rotation comprise. */
    class Trouve(val fichier: File, val largeur: Int, val hauteur: Int, val verdict: KeeperImages.Verdict)

    /** Une image lue et réduite, prête à cadrer ; rien n'est encore enregistré. */
    class Lue(val bitmap: Bitmap, val nom: String)

    sealed class Lecture {
        class Ok(val image: Lue) : Lecture()
        class Refus(val verdict: KeeperImages.Verdict) : Lecture()
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun dossier(ctx: Context) = File(ctx.filesDir, "keeper").apply { mkdirs() }

    /** L'image du mode, ou `null` : celle d'origine. Un fichier disparu compte comme pas d'image. */
    fun image(ctx: Context, m: KeeperMode): Image? {
        val p = prefs(ctx)
        val nom = p.getString("${m.cle}_file", null) ?: return null
        val f = File(dossier(ctx), nom).takeIf { it.isFile } ?: return null
        return Image(f, p.getString("${m.cle}_name", null) ?: nom, KeeperFraming(
            p.getInt("${m.cle}_zoom", 100), p.getInt("${m.cle}_x", 50), p.getInt("${m.cle}_y", 50),
            p.getInt("${m.cle}_dim", KeeperFraming.DEFAULT_DIM)).borne())
    }

    /** Hors du fil principal : enregistre [image] pour [m], à la place de la précédente. Faux si la copie échoue. */
    fun enregistrer(ctx: Context, m: KeeperMode, image: Lue, cadrage: KeeperFraming): Boolean = try {
        // Nom unique, écrit à côté puis renommé : une copie interrompue ne remplace jamais la bonne.
        val cible = File(dossier(ctx), "${m.cle}_${System.currentTimeMillis()}.jpg")
        val brouillon = File(dossier(ctx), cible.name + ".tmp")
        brouillon.outputStream().use { check(image.bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITE_JPEG, it)) }
        check(brouillon.renameTo(cible))
        val ok = prefs(ctx).edit().putString("${m.cle}_file", cible.name).putString("${m.cle}_name", image.nom)
            .cadrage(m, cadrage).commit()
        nettoyer(ctx)
        AppLogger.i(TAG, "image ${m.cle} : ${image.nom} (${image.bitmap.width}×${image.bitmap.height}, ${cible.length() / 1024} Ko, $cadrage)")
        ok
    } catch (e: Exception) {
        AppLogger.w(TAG, "image ${m.cle} non enregistrée : ${e.javaClass.simpleName} ${e.message}")
        nettoyer(ctx)
        false
    }

    fun recadrer(ctx: Context, m: KeeperMode, cadrage: KeeperFraming) {
        prefs(ctx).edit().cadrage(m, cadrage).apply()
        AppLogger.i(TAG, "image ${m.cle} recadrée : $cadrage")
    }

    private fun android.content.SharedPreferences.Editor.cadrage(m: KeeperMode, c: KeeperFraming) = apply {
        val b = c.borne()
        putInt("${m.cle}_zoom", b.zoom); putInt("${m.cle}_x", b.x); putInt("${m.cle}_y", b.y); putInt("${m.cle}_dim", b.dim)
    }

    /** Retour à l'image d'origine ; la copie est effacée. */
    fun retablir(ctx: Context, m: KeeperMode) {
        prefs(ctx).edit().apply { listOf("file", "name", "zoom", "x", "y", "dim").forEach { remove("${m.cle}_$it") } }.commit()
        nettoyer(ctx)
        AppLogger.i(TAG, "image ${m.cle} : retour à l'origine")
    }

    /** Efface tout fichier qu'aucun mode ne désigne plus : image remplacée ou rétablie, copie interrompue. */
    private fun nettoyer(ctx: Context) {
        val gardes = KeeperMode.entries.mapNotNull { prefs(ctx).getString("${it.cle}_file", null) }.toSet()
        dossier(ctx).listFiles()?.filter { it.isFile && it.name !in gardes }?.forEach { it.delete() }
    }

    // ── Lecture d'un fichier ─────────────────────────────────────────────────

    /** Les images de la clé USB ; `null` : aucune clé. Hors du fil principal. */
    fun surLaCle(): List<Trouve>? {
        val racines = MG4Hardware.usbVolumeRoots()
        return if (racines.isEmpty()) null else chercher(racines)
    }

    /** Les images de Téléchargements. Hors du fil principal. */
    @Suppress("DEPRECATION")
    fun telechargements(): List<Trouve> =
        chercher(listOf(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)))

    internal fun chercher(racines: List<File>): List<Trouve> {
        val vus = mutableListOf<File>()
        racines.forEach { parcourir(it, 0, vus) }
        val trouves = vus.map { f ->
            val b = bornes { f.inputStream() }
            Trouve(f, b.largeur, b.hauteur, KeeperImages.verdict(b.mime, b.largeur, b.hauteur, f.length()))
        }.filter { it.verdict != KeeperImages.Verdict.UNREADABLE }
            // Les utilisables d'abord, les plus récentes en tête.
            .sortedWith(compareBy<Trouve> { it.verdict != KeeperImages.Verdict.OK }.thenByDescending { it.fichier.lastModified() })
        AppLogger.i(TAG, "recherche dans ${racines.joinToString { it.path }} : ${vus.size} fichier(s), ${trouves.size} image(s)")
        return trouves
    }

    private fun parcourir(dossier: File, profondeur: Int, vus: MutableList<File>) {
        if (profondeur > PROFONDEUR_MAX) return
        for (f in runCatching { dossier.listFiles() }.getOrNull() ?: return) {
            if (vus.size >= FICHIERS_MAX) return
            if (f.name.startsWith(".")) continue
            when {
                f.isDirectory && f.name != "LOST.DIR" && f.name != "Android" -> parcourir(f, profondeur + 1, vus)
                f.isFile && f.extension.lowercase(Locale.ROOT) in KeeperImages.EXTENSIONS -> vus += f
            }
        }
    }

    private class Bornes(val mime: String?, val largeur: Int, val hauteur: Int, val rotation: Int, val brutL: Int, val brutH: Int)

    private fun bornes(ouvrir: () -> InputStream?): Bornes {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { ouvrir()?.use { BitmapFactory.decodeStream(it, null, o) } }
        val rotation = runCatching { ouvrir()?.use { rotation(it) } }.getOrNull() ?: 0
        val couchee = rotation % 180 != 0
        return Bornes(o.outMimeType, if (couchee) o.outHeight else o.outWidth, if (couchee) o.outWidth else o.outHeight,
            rotation, o.outWidth, o.outHeight)
    }

    /** Les photos de téléphone sont souvent enregistrées couchées, avec l'indication de les redresser. */
    private fun rotation(flux: InputStream): Int =
        when (ExifInterface(flux).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
            else -> 0
        }

    /** Hors du fil principal. */
    fun lire(ctx: Context, f: File): Lecture = lire(ctx, f.name, f.length()) { f.inputStream() }

    /** Fichier rendu par le sélecteur d'Android, copié d'abord : on le lit plusieurs fois. Hors du fil principal. */
    fun lire(ctx: Context, uri: Uri): Lecture {
        val copie = File(ctx.cacheDir, "keeper_import.tmp")
        return try {
            val complete = ctx.contentResolver.openInputStream(uri)?.use { entree ->
                copie.outputStream().use { sortie -> copier(entree, sortie) }
            } ?: return Lecture.Refus(KeeperImages.Verdict.UNREADABLE)
            if (!complete) Lecture.Refus(KeeperImages.Verdict.TOO_HEAVY)
            else lire(ctx, nom(ctx, uri), copie.length()) { copie.inputStream() }
        } catch (e: Exception) {
            AppLogger.w(TAG, "fichier choisi illisible : ${e.javaClass.simpleName} ${e.message}")
            Lecture.Refus(KeeperImages.Verdict.UNREADABLE)
        } finally {
            copie.delete()
        }
    }

    /** Faux dès que la limite de poids est dépassée. */
    private fun copier(entree: InputStream, sortie: java.io.OutputStream): Boolean {
        val tampon = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = entree.read(tampon)
            if (n < 0) return true
            total += n
            if (total > KeeperImages.MAX_BYTES) return false
            sortie.write(tampon, 0, n)
        }
    }

    private fun nom(ctx: Context, uri: Uri): String = runCatching {
        ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "image"

    private fun lire(ctx: Context, nom: String, octets: Long, ouvrir: () -> InputStream?): Lecture = try {
        val b = bornes(ouvrir)
        when (val v = KeeperImages.verdict(b.mime, b.largeur, b.hauteur, octets)) {
            KeeperImages.Verdict.OK -> {
                val brut = ouvrir()?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = KeeperImages.sampleSize(b.brutL, b.brutH) })
                }
                if (brut == null) Lecture.Refus(KeeperImages.Verdict.UNREADABLE) else Lecture.Ok(Lue(finale(ctx, brut, b.rotation), nom))
            }
            else -> {
                AppLogger.i(TAG, "$nom refusée : $v (${b.mime}, ${b.largeur}×${b.hauteur}, ${octets / 1024} Ko)")
                Lecture.Refus(v)
            }
        }
    } catch (e: Exception) {
        AppLogger.w(TAG, "$nom illisible : ${e.javaClass.simpleName} ${e.message}")
        Lecture.Refus(KeeperImages.Verdict.UNREADABLE)
    } catch (e: OutOfMemoryError) {
        AppLogger.w(TAG, "$nom : mémoire insuffisante")
        Lecture.Refus(KeeperImages.Verdict.TOO_HEAVY)
    }

    /** Redressée, réduite, et posée sur le fond de l'écran : une image transparente n'a pas de noir dessous. */
    private fun finale(ctx: Context, brut: Bitmap, rotation: Int): Bitmap {
        val couchee = rotation % 180 != 0
        val (l, h) = KeeperImages.keptSize(if (couchee) brut.height else brut.width, if (couchee) brut.width else brut.height)
        val sortie = Bitmap.createBitmap(l, h, Bitmap.Config.ARGB_8888)
        Canvas(sortie).apply {
            drawColor(ctx.getColor(R.color.keeper_background))
            val k = l / (if (couchee) brut.height else brut.width).toFloat()
            val m = Matrix().apply {
                postTranslate(-brut.width / 2f, -brut.height / 2f)
                postRotate(rotation.toFloat())
                postScale(k, k)
                postTranslate(l / 2f, h / 2f)
            }
            drawBitmap(brut, m, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        }
        brut.recycle()
        return sortie
    }

    /** Vignette d'environ [largeur] px, ou `null`. Hors du fil principal. */
    fun vignette(f: File, largeur: Int): Bitmap? = try {
        val b = bornes { f.inputStream() }
        var n = 1
        while (b.largeur / (n * 2) >= largeur) n *= 2
        val brut = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = n })
        if (brut == null || b.rotation == 0) brut
        else Bitmap.createBitmap(brut, 0, 0, brut.width, brut.height, Matrix().apply { postRotate(b.rotation.toFloat()) }, true)
    } catch (e: Throwable) {
        null
    }

    /** La copie en entier, pour l'écran. `null` si elle ne se lit plus : l'image d'origine la remplace. */
    fun charger(i: Image): Bitmap? = try {
        BitmapFactory.decodeFile(i.fichier.path)
    } catch (e: OutOfMemoryError) {
        AppLogger.w(TAG, "image ${i.nom} : mémoire insuffisante")
        null
    }
}
