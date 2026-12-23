package com.mg4.control.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.MainActivity
import com.mg4.control.R
import com.mg4.control.util.FirmwareInfo
import com.google.android.material.button.MaterialButton
import com.mg4.control.model.BubbleLook
import com.mg4.control.model.BubbleStyles
import com.mg4.control.model.ClusterInfo
import com.mg4.control.model.DriveMode
import com.mg4.control.model.DrivingProfile
import com.mg4.control.model.FloatingPlace
import com.mg4.control.model.RegenLevel
import com.mg4.control.model.ShowIn
import com.mg4.control.profile.ProfileManager
import com.mg4.control.service.FloatingButtonsOverlay
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.util.FloatingButtonSettings
import com.mg4.control.util.FloatingProfiles
import com.mg4.control.util.LocaleHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** La vraie page « Boutons flottants » à deux colonnes (2026-12-22), dans l'application. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FloatingButtonsPageTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    @Before fun vider() {
        FloatingProfiles.flush(ctx)
        FloatingProfiles.editingId = null
        for (f in listOf("mg4_settings", "mg4_profiles", "mg4_shortcuts")) ctx.getSharedPreferences(f, Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE).edit()
            .putBoolean("auto_check_update", false).putBoolean("restore_prompt_dismissed", true).commit()
        FirmwareInfo.forceGeneration(ctx, FirmwareInfo.Gen.SWI133)
        LocaleHelper.setLanguage(ctx, "fr")
    }

    @After fun ranger() {
        FloatingProfiles.flush(ctx)
        FloatingProfiles.editingId = null
        FloatingButtonsOverlay.surPlace = null
    }

    private fun idle(ms: Long = 300) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun tous(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v; if (v is ViewGroup) for (i in 0 until v.childCount) tous(v.getChildAt(i), out); return out
    }
    private fun textes(v: View) = tous(v).filterIsInstance<TextView>().map { it.text.toString() }

    private fun capture(a: MainActivity, nom: String) {
        val dossier = File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        val v = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File(dossier, "$nom.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun defiler(a: MainActivity, cible: View, decalage: Int = 0) {
        val s = generateSequence(cible.parent) { it.parent }.first { it is ScrollView } as ScrollView
        val r = android.graphics.Rect(0, 0, cible.width, cible.height)
        s.offsetDescendantRectToMyCoords(cible, r)
        s.scrollTo(0, r.top + decalage)
        idle()
    }

    // ── Aides ──

    private lateinit var a: MainActivity

    private fun profils(vararg noms: String) = noms.forEach {
        ProfileManager(ctx).save(DrivingProfile(id = it, name = it, driveMode = DriveMode.NORMAL, regenLevel = RegenLevel.MEDIUM)) }

    /** Des réglages posés pour le profil [p] avant d'ouvrir la page. */
    private fun pour(p: String, faire: () -> Unit) {
        FloatingProfiles.editingId = p
        faire()
        FloatingProfiles.flush(ctx)
        FloatingProfiles.editingId = null
    }

    private fun ouvrir() {
        a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); idle()
        a.findViewById<View>(R.id.btn_nav_shortcuts).performClick(); idle()
        a.findViewById<View>(R.id.btn_sc_sub_floating).performClick(); idle()
    }

    private val page get() = a.findViewById<LinearLayout>(R.id.floating_page)
    private val liste get() = a.findViewById<LinearLayout>(R.id.floating_list)
    private val panneau get() = a.findViewById<LinearLayout>(R.id.floating_edit)
    private fun dansPanneau(texte: String) = textes(panneau).any { it == texte }
    private fun toucher(texte: String, ou: View = panneau) {
        tous(ou).filterIsInstance<MaterialButton>().first { it.text.toString() == texte }.performClick(); idle()
    }
    private fun element(rang: Int) { liste.getChildAt(rang).performClick(); idle() }
    private fun boutons() = FloatingButtonSettings.buttons(ctx)

    private fun energie() = FloatingButtonSettings.add(ctx, "HVAC_POPUP").let {
        FloatingButtonSettings.update(ctx, it.copy(info = ClusterInfo.TRIP_ENERGY, infoStyle = "icon", tapAction = false,
            fill = BubbleLook.FILL_BLACK, opacity = 100, color = 0xFF22C55E.toInt())) }

    private fun barre4() = FloatingButtonSettings.addBar(ctx, "VEHICLE_POWER_OFF").let { b ->
        val noms = listOf("Éteindre la voiture", "Ouvrir MG4Control", "Android Auto / CarPlay", "Pop-up Réglages rapides")
        FloatingButtonSettings.updateBar(ctx, b.copy(places = mapOf(ctx.packageName to FloatingPlace(0.2f, 0.1f)), items =
            listOf(ShortcutAction.VEHICLE_POWER_OFF, ShortcutAction.OPEN_APP, ShortcutAction.PROJECTION, ShortcutAction.QUICK_SETTINGS)
                .mapIndexed { i, x -> FloatingButtonSettings.barIcon(x.name).copy(actionLabel = noms[i]) }))
    }

    /** Une barre dont le premier élément est l'information la plus réglable : période, unité et calcul. */
    private fun barreInfo() = FloatingButtonSettings.addBar(ctx, FloatingButtonSettings.barInfo(ClusterInfo.TRIP_ENERGY)).let { b ->
        FloatingButtonSettings.updateBar(ctx, b.copy(items = b.items!! + FloatingButtonSettings.barIcon("OPEN_APP").copy(actionLabel = "Ouvrir MG4Control") +
            FloatingButtonSettings.barInfo("OUTSIDE_TEMP") + FloatingButtonSettings.barInfo("VOLUME"))) }

    // ── Tests ──

    @Test
    fun `une seule liste, et le panneau de ce qui est choisi`() {
        profils("Quotidien", "Route")
        pour("Quotidien") { FloatingButtonSettings.add(ctx, "OPEN_APP"); energie(); barre4() }
        ouvrir()
        val puce = tous(page).filterIsInstance<TextView>().first { it.text.startsWith("Quotidien") }
        assertTrue(puce.text.toString(), puce.text.endsWith("éléments : 3"))
        // Le premier élément est choisi d'office, sur son contenu.
        assertTrue(dansPanneau("Ouvrir MG4Control") && dansPanneau("Affiche"))
        capture(a, "1_bouton_contenu")
        toucher("Taille"); assertTrue(dansPanneau("Largeur") && dansPanneau("Moyen")); capture(a, "2_bouton_taille")
        // L'onglet reste le même d'un élément à l'autre.
        element(2)
        assertTrue(dansPanneau("Barre 1") && dansPanneau("Taille des éléments"))
        capture(a, "3_barre_taille")
        toucher("Contenu"); assertTrue(dansPanneau("Sens") && textes(panneau).any { it.startsWith("Places retenues : ") }); capture(a, "4_barre_contenu")
        element(1)
        assertTrue("une valeur seule est nommée dans la liste", "Énergie consommée" in textes(liste))
        assertTrue(dansPanneau("Énergie consommée") && dansPanneau("Détails") && dansPanneau("Rien  ▾"))
        capture(a, "5_information_contenu")
        toucher("Style"); assertTrue(dansPanneau("Couleur")); capture(a, "6_information_style")
        element(0); assertTrue(dansPanneau("Cet élément suit le style commun.")); capture(a, "7_bouton_style")
        toucher("Style commun", liste); assertTrue(textes(panneau).any { it.endsWith("ici : 2 sur 3.") }); capture(a, "8_style_commun")
        toucher("Options", liste); capture(a, "9_options")
        // L'autre profil est vide.
        tous(page).filterIsInstance<TextView>().first { it.text.startsWith("Route") }.performClick(); idle()
        element(0)
        toucher("Style commun", liste)
        assertTrue(textes(panneau).any { it.endsWith("ici : 0 sur 0.") })
    }

    @Test
    fun `chaque onglet tient sur l ecran`() {
        profils("Quotidien", "Route")
        pour("Quotidien") { FloatingButtonSettings.add(ctx, "OPEN_APP"); energie(); barre4(); barreInfo() }
        ouvrir()
        val vue = generateSequence(page.parent) { it.parent }.first { it is ScrollView } as ScrollView
        val hauteurs = sortedMapOf<String, Int>()
        for ((i, nom) in listOf("bouton", "information", "barre", "barre et information").withIndex()) for (o in listOf("Contenu", "Taille", "Style")) {
            element(i); toucher(o); hauteurs["$nom/$o"] = page.height
        }
        toucher("Style commun", liste); hauteurs["commun"] = page.height
        toucher("Options", liste); hauteurs["options"] = page.height
        for ((k, h) in hauteurs) assertTrue("$k : $h > ${vue.height}", h <= vue.height)
    }

    @Test
    fun `titre, rien au toucher et style, par la page`() {
        FloatingButtonSettings.add(ctx, "OPEN_APP")
        ouvrir()
        val champ = panneau.findViewById<android.widget.EditText>(R.id.floating_title_field)
        assertEquals("", champ.text.toString())
        assertEquals("Ouvrir MG4Control", champ.hint.toString())
        champ.setText("Accueil"); idle()
        assertEquals("Accueil", boutons().single().customTitle)
        assertTrue("l'aperçu suit la frappe", "Accueil" in textes(liste))
        champ.setText(""); idle()
        assertNull("vidé, le nom du raccourci revient", boutons().single().customTitle)
        assertTrue("Ouvrir MG4Control" in textes(liste))

        toucher("Style"); toucher("Personnalisé")
        assertTrue(BubbleStyles.isOwn(boutons().single()))
        toucher("Noir")
        assertEquals(BubbleLook.FILL_BLACK, boutons().single().fill)
        toucher("Style commun", liste); toucher("Clair")
        assertEquals(BubbleLook.FILL_LIGHT, FloatingButtonSettings.commonStyle(ctx).fill)
        assertEquals("le sien ne bouge pas", BubbleLook.FILL_BLACK, boutons().single().fill)
        element(0); toucher("Commun")
        assertEquals(BubbleLook.FILL_LIGHT, FloatingButtonSettings.styled(ctx, boutons().single()).fill)
    }

    @Test
    fun `dupliquer et supprimer`() {
        FloatingButtonSettings.add(ctx, "OPEN_APP")
        ouvrir()
        toucher("Dupliquer")
        assertEquals(2, boutons().size)
        toucher("Supprimer")
        assertEquals(1, boutons().size)
        toucher("Supprimer")
        assertTrue(boutons().isEmpty() && dansPanneau("Aucun bouton ni barre"))
        capture(a, "10_vide")
    }

    @Test
    fun `afficher dans, propre a chaque element`() {
        for ((paquet, nom) in listOf("com.allgo.app.androidauto" to "AA", "com.waze" to "Waze")) {
            val info = android.content.pm.ApplicationInfo().apply { packageName = paquet; nonLocalizedLabel = nom; name = nom }
            shadowOf(ctx.packageManager).installPackage(android.content.pm.PackageInfo().apply { packageName = paquet; applicationInfo = info })
        }
        FloatingButtonSettings.add(ctx, "OPEN_APP"); barre4()
        ouvrir()
        assertTrue(dansPanneau("Afficher dans : partout  ▾"))
        val b = FloatingButtonSettings.bars(ctx).single()
        FloatingButtonSettings.updateBar(ctx, b.copy(showIn = ShowIn(only = true, apps = listOf("com.allgo.app.androidauto"))))
        element(1)
        assertTrue(textes(panneau).toString(), dansPanneau("Afficher dans : Android Auto  ▾"))
        capture(a, "11_afficher_dans")
        toucher("Dupliquer")
        assertEquals(2, FloatingButtonSettings.bars(ctx).count { it.showIn?.only == true })
        element(0)
        assertTrue(dansPanneau("Afficher dans : partout  ▾"))
    }

    /** Longue liste : les réglages restent sous les yeux quand on touche un élément du bas. */
    @Test
    fun `sans limite de boutons, les reglages suivent le defilement`() {
        repeat(12) { FloatingButtonSettings.add(ctx, "OPEN_APP") }
        ouvrir()
        val vue = generateSequence(page.parent) { it.parent }.first { it is ScrollView } as ScrollView
        fun haut(v: View) = IntArray(2).also { v.getLocationOnScreen(it) }[1]
        assertTrue("la liste dépasse l'écran", page.height > vue.height)
        toucher("+ Bouton", liste)
        assertTrue("la liste des raccourcis s'ouvre, sans refus", org.robolectric.shadows.ShadowDialog.getLatestDialog().isShowing)
        org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss()
        vue.scrollTo(0, 400); idle()
        element(11)
        val h = haut(panneau) - haut(vue)
        assertTrue("panneau à $h px du haut", h in 0..40)
        capture(a, "12_longue_liste")
        // Il ne sort jamais de la page, même tout en bas.
        vue.scrollTo(0, 10_000); idle()
        assertTrue(haut(panneau) + panneau.height <= haut(page) + page.height)
        vue.scrollTo(0, 0); idle()
        assertEquals(0f, panneau.translationY)
    }

    /** Aucun libellé de bouton coupé, dans aucune langue. */
    @Test
    fun `les textes tiennent dans les douze langues`() {
        FloatingButtonSettings.add(ctx, "OPEN_APP"); energie(); barre4(); barreInfo()
        val coupes = mutableListOf<String>()
        for (l in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs", "ru", "uk")) {
            LocaleHelper.setLanguage(ctx, l)
            ouvrir()
            fun verifier(ou: String) = tous(page).filterIsInstance<MaterialButton>().filter { it.isShown }.forEach { b ->
                val t = b.layout ?: return@forEach
                if ((0 until t.lineCount).any { t.getEllipsisCount(it) > 0 }) coupes += "$l/$ou : ${b.text}"
            }
            val loc = LocaleHelper.applyLocale(ctx)
            for (i in 0..3) for (o in listOf(R.string.floating_field_content, R.string.floating_tab_size, R.string.floating_tab_style)) {
                element(i); toucher(loc.getString(o)); verifier("$i/${loc.getString(o)}")
                if (l == "de" && i == 1) capture(a, "de_$o")
                if (l in listOf("en", "ru") && i == 3 && o == R.string.floating_field_content) capture(a, "13_barre_info_$l")
            }
            toucher(loc.getString(R.string.floating_options), liste); verifier("options")
        }
        assertEquals(emptyList<String>(), coupes)
    }

    // ── « Raccourci » ou « Information » dès la création (2026-12-24) ──

    /** Touche [texte] dans la fenêtre ouverte ; [nom] : sa capture. */
    private fun dansFenetre(texte: String, nom: String? = null) {
        idle()
        val v = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        if (nom != null) System.getenv("CAPTURE_DIR")?.let { d ->
            v.measure(View.MeasureSpec.makeMeasureSpec(if (nom.endsWith("1")) 1040 else 1632, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(660, View.MeasureSpec.AT_MOST))
            v.layout(0, 0, v.measuredWidth, v.measuredHeight); idle()
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
            File(d, "$nom.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        var t: View? = tous(v).filterIsInstance<TextView>().firstOrNull { it.text.toString().substringBefore('\n') == texte }
            ?: throw AssertionError("« $texte » absent de ${textes(v)}")
        while (t != null && !t.hasOnClickListeners()) t = t.parent as? View
        t!!.performClick(); idle()
    }
    private fun titreFenetre() = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        .findViewById<TextView>(R.id.choice_title).text.toString()

    @Test
    fun `une barre qui commence par une information`() {
        ouvrir()
        toucher("+ Barre", liste)
        assertEquals("Nouvelle barre", titreFenetre())
        dansFenetre("Information", "14_choix_1")
        dansFenetre("Volume", "14_choix_2")
        val i = FloatingButtonSettings.bars(ctx).single().items!!.single()
        assertEquals("VOLUME", i.info)
        assertTrue(textes(panneau).toString(), dansPanneau("Volume  ▾") && dansPanneau("Rien  ▾"))
        capture(a, "15_nouvelle_barre")
    }

    @Test
    fun `un bouton cree avec une information, puis change en titre`() {
        ouvrir()
        toucher("+ Bouton", liste)
        assertEquals("Nouveau bouton", titreFenetre())
        dansFenetre("Information", "16_choix_bouton_1")
        dansFenetre("Volume")
        var b = boutons().single()
        assertEquals("VOLUME", b.info)
        assertEquals("rien au toucher", false, b.tapAction)
        assertTrue(textes(panneau).toString(), dansPanneau("Volume  ▾") && dansPanneau("Libellé + valeur  ▾") && dansPanneau("Rien  ▾"))
        capture(a, "17_nouveau_bouton_info")
        // Un titre annonce un raccourci : il se choisit d'abord ; annulé, rien ne change.
        toucher("Titre")
        org.robolectric.shadows.ShadowDialog.getLatestDialog().cancel(); idle()
        assertEquals("VOLUME", boutons().single().info)
        toucher("Titre")
        dansFenetre("Ouvrir MG4Control")
        b = boutons().single()
        assertNull(b.info)
        assertEquals("OPEN_APP", b.action)
        assertNull("le raccourci choisi part au toucher", b.tapAction)
        // Les deux ensemble ensuite : l'information garde le raccourci, comme avant.
        toucher("Information"); dansFenetre("Batterie")
        assertEquals("OPEN_APP", boutons().single().action)
        assertTrue(dansPanneau("Ouvrir MG4Control  ▾"))
    }

    @Test
    fun `un bouton cree avec un raccourci, comme avant`() {
        ouvrir()
        toucher("+ Bouton", liste)
        dansFenetre("Raccourci")
        dansFenetre("Ouvrir MG4Control")
        val b = boutons().single()
        assertEquals("OPEN_APP", b.action)
        assertEquals("Ouvrir MG4Control", b.actionLabel)
        assertNull(b.info); assertNull(b.tapAction)
        assertEquals("un bouton d'avant se relit à l'identique", b, com.google.gson.Gson().fromJson(com.google.gson.Gson().toJson(b), b.javaClass))
    }
}
