package com.mg4.control.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.backup.SettingsBackup
import com.mg4.control.model.KeeperFraming
import com.mg4.control.model.KeeperImages
import com.mg4.control.model.KeeperMode
import com.mg4.control.util.KeeperImageStore
import com.mg4.control.util.TextSize
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.Locale

/** Images importées du Garde-voiture : lecture des fichiers, enregistrement, carte et fenêtres (2026-11-29). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeeperImageScreensTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val dossier get() = File(ctx.cacheDir, "essai").apply { mkdirs() }

    @After
    fun rendre() {
        KeeperMode.entries.forEach { KeeperImageStore.retablir(ctx, it) }
        dossier.deleteRecursively()
    }

    /** Moitié gauche rouge, moitié droite bleue : le sens se vérifie. */
    @Suppress("DEPRECATION")
    private fun fichier(nom: String, l: Int, h: Int, f: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG): File {
        val b = Bitmap.createBitmap(l, h, Bitmap.Config.ARGB_8888)
        Canvas(b).apply {
            drawColor(Color.BLUE)
            drawRect(0f, 0f, l / 2f, h.toFloat(), android.graphics.Paint().apply { color = Color.RED })
        }
        return File(dossier, nom).also { out -> out.outputStream().use { b.compress(f, 95, it) } }
    }

    private fun ok(f: File) = (KeeperImageStore.lire(ctx, f) as KeeperImageStore.Lecture.Ok).image
    private fun refus(f: File) = (KeeperImageStore.lire(ctx, f) as KeeperImageStore.Lecture.Refus).verdict
    private fun rouge(p: Int) = Color.red(p) > 180 && Color.blue(p) < 90
    private fun bleu(p: Int) = Color.blue(p) > 180 && Color.red(p) < 90

    // ── Lecture ──────────────────────────────────────────────────────────────

    @Test
    @Suppress("DEPRECATION")
    fun `jpg, png et webp se lisent, une grande image est reduite`() {
        for ((nom, format) in listOf("a.jpg" to Bitmap.CompressFormat.JPEG, "b.png" to Bitmap.CompressFormat.PNG, "c.webp" to Bitmap.CompressFormat.WEBP)) {
            val i = ok(fichier(nom, 1440, 720, format))
            assertEquals(nom, i.nom)
            assertEquals(1440 to 720, i.bitmap.width to i.bitmap.height)
            assertTrue(nom, rouge(i.bitmap.getPixel(100, 360)) && bleu(i.bitmap.getPixel(1300, 360)))
        }
        val grande = ok(fichier("d.jpg", 4032, 3024)).bitmap
        assertEquals(2016 to 1512, grande.width to grande.height)
        assertEquals(2200 to 1100, ok(fichier("e.jpg", 3000, 1500)).bitmap.let { it.width to it.height })
    }

    @Test
    fun `une photo de telephone couchee est redressee`() {
        val f = fichier("tel.jpg", 1600, 1200)
        ExifInterface(f.path).apply { setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString()); saveAttributes() }
        val b = ok(f).bitmap
        assertEquals(1200 to 1600, b.width to b.height)
        // Tournée d'un quart vers la droite : la gauche (rouge) passe en haut.
        assertTrue(rouge(b.getPixel(600, 100)) && bleu(b.getPixel(600, 1500)))
        val t = KeeperImageStore.chercher(listOf(dossier)).single()
        assertEquals(1200 to 1600, t.largeur to t.hauteur)
    }

    @Test
    fun `une image trop petite, trop lourde ou illisible est refusee`() {
        assertEquals(KeeperImages.Verdict.TOO_SMALL, refus(fichier("petite.jpg", 800, 600)))
        assertEquals(KeeperImages.Verdict.UNREADABLE, refus(File(dossier, "faux.jpg").apply { writeText("pas une image") }))
        assertEquals(KeeperImages.Verdict.UNREADABLE, refus(File(dossier, "anime.jpg").apply { writeBytes("GIF89a".toByteArray() + ByteArray(40)) }))
        val lourde = fichier("lourde.jpg", 1440, 720).apply { appendBytes(ByteArray(KeeperImages.MAX_BYTES.toInt())) }
        assertEquals(KeeperImages.Verdict.TOO_HEAVY, refus(lourde))
        // Par le sélecteur d'Android aussi, sans laisser de copie.
        val uri = Uri.parse("content://essai/lourde.jpg")
        shadowOf(ctx.contentResolver).registerInputStreamSupplier(uri) { lourde.inputStream() }
        assertEquals(KeeperImages.Verdict.TOO_HEAVY, (KeeperImageStore.lire(ctx, uri) as KeeperImageStore.Lecture.Refus).verdict)
        assertFalse(File(ctx.cacheDir, "keeper_import.tmp").exists())
    }

    @Test
    fun `la copie d'un fichier enorme s'arrete a la limite`() {
        val total = KeeperImages.MAX_BYTES * 3
        var lus = 0L
        val flux = object : java.io.InputStream() {
            override fun read(): Int = if (lus >= total) -1 else { lus++; 0 }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (lus >= total) return -1
                val n = minOf(len.toLong(), total - lus).toInt()
                lus += n
                return n
            }
        }
        val uri = Uri.parse("content://essai/enorme.jpg")
        shadowOf(ctx.contentResolver).registerInputStream(uri, flux)
        assertEquals(KeeperImages.Verdict.TOO_HEAVY, (KeeperImageStore.lire(ctx, uri) as KeeperImageStore.Lecture.Refus).verdict)
        assertTrue("lu : $lus", lus <= KeeperImages.MAX_BYTES + 128 * 1024)
    }

    @Test
    fun `un fichier du selecteur se lit et sa copie est effacee`() {
        val uri = Uri.parse("content://essai/photo.jpg")
        shadowOf(ctx.contentResolver).registerInputStreamSupplier(uri) { fichier("photo.jpg", 1440, 720).inputStream() }
        val i = (KeeperImageStore.lire(ctx, uri) as KeeperImageStore.Lecture.Ok).image
        assertEquals("photo.jpg", i.nom)
        assertFalse(File(ctx.cacheDir, "keeper_import.tmp").exists())
    }

    @Test
    fun `la recherche montre les images, les utilisables d'abord`() {
        fichier("petite.jpg", 400, 300)
        fichier("bonne.png", 1440, 720, Bitmap.CompressFormat.PNG)
        File(dossier, "note.txt").writeText("x")
        File(dossier, "faux.jpg").writeText("x")
        fichier(".cachee.jpg", 1440, 720)
        File(dossier, "sous").mkdirs()
        fichier("sous/vacances.JPG", 2000, 1000)
        val t = KeeperImageStore.chercher(listOf(dossier))
        assertEquals(setOf("bonne.png", "vacances.JPG", "petite.jpg"), t.map { it.fichier.name }.toSet())
        assertEquals("petite.jpg", t.last().fichier.name)
        assertEquals(KeeperImages.Verdict.TOO_SMALL, t.last().verdict)
    }

    // ── Enregistrement ───────────────────────────────────────────────────────

    @Test
    fun `l'image est copiee, remplacee puis retiree sans rien laisser`() {
        val copies = { File(ctx.filesDir, "keeper").listFiles().orEmpty().toList() }
        assertNull(KeeperImageStore.image(ctx, KeeperMode.DOG))
        val f = fichier("chien.jpg", 1440, 720)
        assertTrue(KeeperImageStore.enregistrer(ctx, KeeperMode.DOG, ok(f), KeeperFraming(150, 20, 80, 30)))
        f.delete()
        val i = KeeperImageStore.image(ctx, KeeperMode.DOG)!!
        assertEquals("chien.jpg", i.nom)
        assertEquals(KeeperFraming(150, 20, 80, 30), i.cadrage)
        assertNotNull(KeeperImageStore.charger(i))
        assertNull("un mode n'en touche pas un autre", KeeperImageStore.image(ctx, KeeperMode.CAMP))
        Thread.sleep(5)
        KeeperImageStore.enregistrer(ctx, KeeperMode.DOG, ok(fichier("autre.jpg", 1440, 720)), KeeperFraming())
        assertEquals("l'ancienne copie est effacée", 1, copies().size)
        KeeperImageStore.recadrer(ctx, KeeperMode.DOG, KeeperFraming(200, 0, 0, 0))
        assertEquals(KeeperFraming(200, 0, 0, 0), KeeperImageStore.image(ctx, KeeperMode.DOG)!!.cadrage)
        copies().single().delete()
        assertNull("fichier disparu : image d'origine", KeeperImageStore.image(ctx, KeeperMode.DOG))
        KeeperImageStore.retablir(ctx, KeeperMode.DOG)
        assertTrue(copies().isEmpty())
    }

    @Test
    fun `les images ne sont pas dans la sauvegarde des reglages`() {
        assertFalse(SettingsBackup.FICHIERS.contains("mg4_keeper_images"))
        KeeperImageStore.enregistrer(ctx, KeeperMode.DOG, ok(fichier("chien.jpg", 1440, 720)), KeeperFraming())
        assertFalse(SettingsBackup.export(ctx, stats = false, app = "x", firmware = "SWI133", dateIso = "2026-11-29").contains("chien.jpg"))
    }

    // ── Fenêtres ─────────────────────────────────────────────────────────────

    private fun contexte(taille: TextSize, langue: String): Context {
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        return ContextThemeWrapper(a, R.style.Theme_MG4Control).apply {
            applyOverrideConfiguration(Configuration(a.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(langue)); fontScale = taille.scale
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
            })
        }
    }

    private fun tout(v: View): List<View> =
        listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { tout(g.getChildAt(it)) } } ?: emptyList())

    /** Ce qui est coupé, ou sorti de la fenêtre, une fois [vue] posée dans la place de la voiture. */
    private fun defauts(vue: View, largeur: Int, sauf: Set<Int> = emptySet(), hauteur: Int = PLACE_H): List<String> {
        vue.measure(View.MeasureSpec.makeMeasureSpec(largeur, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(hauteur, View.MeasureSpec.AT_MOST))
        vue.layout(0, 0, vue.measuredWidth, vue.measuredHeight)
        fun ignore(v: View): Boolean = v.id in sauf || (v.parent as? View)?.let { it !== vue && ignore(it) } ?: false
        return tout(vue).filterIsInstance<TextView>().filter { it.isShown && it.text.isNotEmpty() && !ignore(it) }.mapNotNull { t ->
            val l = t.layout ?: return@mapNotNull null
            val r = Rect(0, 0, t.width, t.height).also { (vue as ViewGroup).offsetDescendantRectToMyCoords(t, it) }
            when {
                r.bottom > vue.measuredHeight || r.right > vue.measuredWidth -> "[${t.text}] sort de la fenêtre ($r)"
                l.height > t.height - t.compoundPaddingTop - t.compoundPaddingBottom + 1 -> "[${t.text}] coupé"
                (0 until l.lineCount).any { l.getEllipsisCount(it) > 0 } -> "[${t.text}] avec « … »"
                else -> null
            }
        }
    }

    private fun partout(voir: (String, Context) -> List<String>) {
        val mal = mutableListOf<String>()
        for (t in TextSize.entries) for (l in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs"))
            mal += voir("$t $l", contexte(t, l)).map { "$t $l : $it" }
        assertEquals("", mal.take(30).joinToString("\n"))
    }

    @Test
    fun `la fenetre d'import tient a l'ecran, dans les dix langues`() = partout { _, c ->
        KeeperMode.entries.flatMap { m ->
            KeeperImportDialog(c, m, parcourir = {}, surLaCle = { null }, telechargements = { emptyList() }, enFond = { it() }) {}.ouvrir()
            shadowOf(Looper.getMainLooper()).idle()
            val d = ShadowDialog.getLatestDialog()
            val vue = d.findViewById<View>(R.id.keeper_import_title).parent as ViewGroup
            val mal = defauts(vue, 1040, setOf(R.id.keeper_import_message)).toMutableList()
            // La liste garde de quoi montrer une rangée.
            val liste = (d.findViewById<View>(R.id.keeper_import_rows).parent.parent as View).height
            if (liste < 150) mal += "liste de $liste px"
            d.dismiss()
            mal.map { "$m $it" }
        }
    }

    @Test
    fun `la fenetre de cadrage tient a l'ecran, dans les dix langues`() = partout { _, c ->
        KeeperMode.entries.flatMap { m ->
            KeeperFramingDialog(c, m, Bitmap.createBitmap(1440, 1080, Bitmap.Config.ARGB_8888), KeeperFraming()) { _, _ -> }.ouvrir()
            val d = ShadowDialog.getLatestDialog()
            val vue = d.findViewById<View>(R.id.keeper_framing_title).parent as ViewGroup
            val mal = defauts(vue, 1040)
            d.dismiss()
            mal.map { "$m $it" }
        }
    }

    @Test
    fun `la carte tient dans les dix langues, image d'origine ou importee`() {
        KeeperImageStore.enregistrer(ctx, KeeperMode.DOG, ok(fichier("un-nom-de-fichier-vraiment-tres-long-pour-la-carte.jpg", 1440, 720)), KeeperFraming())
        partout { _, c ->
            val g = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
            KeeperImagesCard {}.bind(g)
            defauts(FrameLayout(c).apply { addView(g, FrameLayout.LayoutParams(-1, -2)) }, 1500, setOf(R.id.keeper_image_name), hauteur = 4_000)
        }
    }

    @Test
    fun `le message dit les dimensions et les formats`() {
        KeeperImportDialog(contexte(TextSize.STANDARD, "fr"), KeeperMode.CAMP, parcourir = {}, surLaCle = { null }, telechargements = { emptyList() },
            enFond = { it() }) {}.ouvrir()
        shadowOf(Looper.getMainLooper()).idle()
        val d = ShadowDialog.getLatestDialog()
        val t = d.findViewById<TextView>(R.id.keeper_import_info).text
        for (a in listOf("1440 × 720", "960 × 480", "JPG, PNG et WebP", "20 Mo")) assertTrue("$a : $t", t.contains(a))
        assertEquals("Aucune clé USB détectée.", d.findViewById<TextView>(R.id.keeper_import_message).text)
        d.findViewById<View>(R.id.keeper_import_downloads).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(d.findViewById<TextView>(R.id.keeper_import_message).text.startsWith("Aucune image trouvée"))
    }

    @Test
    fun `toucher une image la choisit, une image refusee dit pourquoi`() {
        fichier("bonne.jpg", 1440, 720)
        fichier("petite.jpg", 400, 300)
        var choisi: File? = null
        val c = contexte(TextSize.STANDARD, "fr")
        KeeperImportDialog(c, KeeperMode.WARM, parcourir = {}, surLaCle = { KeeperImageStore.chercher(listOf(dossier)) },
            telechargements = { emptyList() }, enFond = { it() }) { choisi = it }.ouvrir()
        shadowOf(Looper.getMainLooper()).idle()
        val rangee = ShadowDialog.getLatestDialog().findViewById<LinearLayout>(R.id.keeper_import_rows).getChildAt(0) as ViewGroup
        rangee.getChildAt(1).performClick()
        assertNull(choisi)
        assertEquals("Elle est trop petite : il faut au moins 960 × 480 px.",
            ShadowDialog.getLatestDialog().findViewById<TextView>(R.id.confirm_dialog_message).text.toString())
        ShadowDialog.getLatestDialog().dismiss()
        rangee.getChildAt(0).performClick()
        assertEquals("bonne.jpg", choisi?.name)
    }

    @Test
    fun `le cadrage suit le doigt et les curseurs`() {
        val c = contexte(TextSize.STANDARD, "fr")
        var recu: KeeperFraming? = null
        val f = KeeperFramingDialog(c, KeeperMode.WARM, Bitmap.createBitmap(1440, 1440, Bitmap.Config.ARGB_8888), KeeperFraming()) { k, _ -> recu = k }
        f.ouvrir()
        val d = ShadowDialog.getLatestDialog()
        val vue = d.findViewById<View>(R.id.keeper_framing_title).parent as ViewGroup
        assertEquals(emptyList<String>(), defauts(vue, 1040))
        d.findViewById<SeekBar>(R.id.keeper_framing_zoom).progress = 60
        d.findViewById<SeekBar>(R.id.keeper_framing_dim).progress = 40
        f.glisser(9_999f, -9_999f)
        d.findViewById<View>(R.id.keeper_framing_save).performClick()
        assertEquals(KeeperFraming(160, 0, 100, 40), recu)
        d.findViewById<View>(R.id.keeper_framing_save).isEnabled = true
        d.findViewById<View>(R.id.keeper_framing_center).performClick()
        d.findViewById<View>(R.id.keeper_framing_save).performClick()
        assertEquals("assombrir n'est pas du cadrage", KeeperFraming(100, 50, 50, 40), recu)
    }

    @Test
    fun `l'apercu a le meme cadrage que l'ecran`() {
        val c = contexte(TextSize.STANDARD, "fr")
        KeeperFramingDialog(c, KeeperMode.WARM, Bitmap.createBitmap(1440, 1080, Bitmap.Config.ARGB_8888), KeeperFraming(130, 10, 70)) { _, _ -> }.ouvrir()
        val d = ShadowDialog.getLatestDialog()
        defauts(d.findViewById<View>(R.id.keeper_framing_title).parent as ViewGroup, 1040)
        val photo = d.findViewById<ImageView>(R.id.keeper_photo)
        // Proportions de la place de l'image sur l'écran de la voiture : 1421 × 720.
        assertEquals(1421f / 720f, photo.width / photo.height.toFloat(), 0.03f)
    }

    @Test
    fun `l'apercu montre ce que le mode montrera`() {
        val c = contexte(TextSize.STANDARD, "fr")
        for (m in KeeperMode.entries) {
            val v = KeeperScene.apercu(c, m, 960)
            val surv = m == KeeperMode.WATCH
            assertEquals("$m caméra", surv, v.findViewById<TextView>(R.id.keeper_title).compoundDrawables[0] != null)
            assertEquals("$m cadre", surv, v.findViewById<View>(R.id.keeper_red_frame).visibility == View.VISIBLE)
            assertEquals("$m particules", !surv, v.findViewById<com.mg4.control.ui.widget.KeeperAirView>(R.id.keeper_air).actif)
        }
    }

    @Test
    fun `la carte montre le nom, et ses boutons apparaissent avec une image`() {
        KeeperImageStore.enregistrer(ctx, KeeperMode.WATCH, ok(fichier("garage.jpg", 1440, 720)), KeeperFraming())
        val c = contexte(TextSize.STANDARD, "fr")
        val g = LinearLayout(c)
        KeeperImagesCard {}.bind(g)
        fun t(i: Int, id: Int) = g.getChildAt(i).findViewById<TextView>(id)
        assertEquals("Image d’origine", t(0, R.id.keeper_image_name).text)
        assertEquals("Importer…", t(0, R.id.keeper_image_import).text)
        assertEquals(View.GONE, t(0, R.id.keeper_image_reset).visibility)
        assertEquals("garage.jpg", t(2, R.id.keeper_image_name).text)
        assertEquals("Changer…", t(2, R.id.keeper_image_import).text)
        assertEquals(View.VISIBLE, t(2, R.id.keeper_image_frame).visibility)
        // Rétablir demande confirmation.
        t(2, R.id.keeper_image_reset).performClick()
        assertNotNull(KeeperImageStore.image(ctx, KeeperMode.WATCH))
        ShadowDialog.getLatestDialog().findViewById<View>(R.id.confirm_dialog_yes).performClick()
        assertNull(KeeperImageStore.image(ctx, KeeperMode.WATCH))
        assertEquals("Image d’origine", t(2, R.id.keeper_image_name).text)
    }

    @Test
    fun `la page Garde-voiture a la carte`() {
        val c = Robolectric.buildActivity(androidx.fragment.app.FragmentActivity::class.java)
        c.get().setTheme(R.style.Theme_MG4Control)
        c.setup()
        val f = ShortcutsFragment()
        c.get().supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(4, f.requireView().findViewById<ViewGroup>(R.id.group_preclim_images).childCount)
    }

    private companion object {
        /** Hauteur laissée à une fenêtre sous la barre du haut de la voiture, en dp. */
        const val PLACE_H = 650
    }
}
