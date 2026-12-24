package com.mg4.control.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.Slider
import com.mg4.control.R
import com.mg4.control.model.BubbleLook
import com.mg4.control.model.FloatingBar
import com.mg4.control.model.FloatingBars
import com.mg4.control.service.FloatingBarView
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.util.FloatingButtonSettings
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
import org.robolectric.shadows.ShadowToast
import java.io.File

/** Issue #328 : réglages d'une barre flottante, onglets Contenu et Taille. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FloatingBarEditorTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var boite: LinearLayout
    private lateinit var editeur: FloatingBarEditor
    private val valeurs = ValeursLues()
    /** Le bouton qu'est devenue la barre, quand il n'en reste qu'un élément. */
    private var seul: com.mg4.control.model.FloatingButton? = null
    private var prochaine = ShortcutAction.QUICK_SETTINGS to "Pop-up Réglages rapides"

    @Before fun vider() {
        for (f in listOf("mg4_settings", "mg4_profiles")) app.getSharedPreferences(f, Context.MODE_PRIVATE).edit().clear().commit()
        ShadowToast.reset()
        ouvrir("fr")
    }
    @After fun francais() = LocaleHelper.setLanguage(app, "fr")

    private fun ouvrir(langue: String) {
        LocaleHelper.setLanguage(app, langue)
        val a = Robolectric.buildActivity(FragmentActivity::class.java).also { it.get().setTheme(R.style.Theme_MG4Control) }.setup().get()
        val c = android.view.ContextThemeWrapper(LocaleHelper.applyLocale(a), R.style.Theme_MG4Control)
        boite = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(14, 14, 14, 14) }
        editeur = FloatingBarEditor(FloatingRows(c), { _, _, _, choix -> choix(prochaine.first, prochaine.second, null) }, valeurs,
            { FloatingButtonSettings.bars(app).firstOrNull() }, { seul = it }) { repeindre, b ->
            FloatingButtonSettings.updateBar(app, b)
            if (repeindre) peindre()
        }
    }

    private fun peindre() {
        boite.removeAllViews()
        val b = FloatingButtonSettings.bars(app).first()
        editeur.contenu(boite, b)
        editeur.taille(boite, b)
    }

    private fun tous(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v; if (v is ViewGroup) for (i in 0 until v.childCount) tous(v.getChildAt(i), out); return out
    }
    private fun textes() = tous(boite).filterIsInstance<TextView>().map { it.text.toString() }
    private fun toucher(texte: String) = tous(boite).filterIsInstance<MaterialButton>().first { it.text.toString() == texte }.performClick()
    private fun toucherDesc(r: Int) = tous(boite).first { it.contentDescription == app.getString(r) }.performClick()
    /** Touche [texte] dans la fenêtre ouverte (première ligne d'une tuile). */
    private fun dansFenetre(texte: String) {
        shadowOf(Looper.getMainLooper()).idle()
        val v = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(660, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1600, 660)
        shadowOf(Looper.getMainLooper()).idle()
        var t: View? = tous(v).filterIsInstance<TextView>().firstOrNull { it.text.toString().substringBefore('\n') == texte }
            ?: throw AssertionError("« $texte » absent de ${tous(v).filterIsInstance<TextView>().map { it.text.toString() }}")
        while (t != null && !t.hasOnClickListeners()) t = t.parent as? View
        t!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }
    private fun seule() = FloatingButtonSettings.bars(app).single()

    private fun image(v: View, nom: String, l: Int) {
        val dossier = File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        v.measure(View.MeasureSpec.makeMeasureSpec(l, if (l > 0) View.MeasureSpec.EXACTLY else View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val b = Bitmap.createBitmap(v.measuredWidth, v.measuredHeight, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF151E2C.toInt())
        v.draw(Canvas(b))
        File(dossier, "$nom.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun barre(vararg actions: Pair<ShortcutAction, String>): FloatingBar {
        val b = FloatingButtonSettings.addBar(app, actions[0].first.name)
        return b.copy(items = actions.map { (a, nom) -> FloatingButtonSettings.barIcon(a.name).copy(actionLabel = nom) })
            .also { FloatingButtonSettings.updateBar(app, it) }
    }
    private fun quatre() = barre(ShortcutAction.VEHICLE_POWER_OFF to "Éteindre la voiture", ShortcutAction.OPEN_APP to "Ouvrir MG4Control",
        ShortcutAction.PROJECTION to "Android Auto / CarPlay", ShortcutAction.QUICK_SETTINGS to "Pop-up Réglages rapides")

    /** Un curseur déplacé par l'utilisateur. */
    private fun glisser(s: Slider, v: Float) {
        s.value = v
        val m = generateSequence<Class<*>>(s.javaClass) { it.superclass }.firstNotNullOf { c ->
            c.declaredMethods.firstOrNull { it.name == "dispatchOnChangedFromUser" } }
        m.isAccessible = true
        m.invoke(s, 0)
    }

    @Test
    fun `ajouter, deplacer et retirer une icone`() {
        barre(ShortcutAction.OPEN_APP to "Ouvrir MG4Control")
        peindre()
        toucherDesc(R.string.floating_bar_icon_add)
        dansFenetre("Raccourci")
        assertEquals(listOf("OPEN_APP", "QUICK_SETTINGS"), seule().items!!.map { it.action })
        // La nouvelle est choisie : on la recule d'un rang vers le début.
        toucherDesc(R.string.floating_bar_icon_before)
        assertEquals(listOf("QUICK_SETTINGS", "OPEN_APP"), seule().items!!.map { it.action })
        // Il n'en reste qu'un : la barre redevient un bouton, à la page de l'enregistrer.
        toucherDesc(R.string.floating_bar_icon_remove)
        assertEquals("OPEN_APP", seul!!.action)
        assertEquals(seule().id, seul!!.id)
    }

    @Test
    fun `ce qui ne tient pas dans l ecran est refuse`() {
        val b = quatre()
        FloatingButtonSettings.updateBar(app, b.copy(items = (0 until 9).map { b.items!![it % 4].copy(id = "i$it") }))
        peindre()
        toucher("Vertical")
        assertNull(seule().vertical)
        assertEquals(app.getString(R.string.floating_bar_no_room), ShadowToast.getTextOfLatestToast())

        FloatingButtonSettings.updateBar(app, seule().copy(items = seule().items!!.take(6)))
        peindre()
        toucher("Vertical")
        assertEquals(true, seule().vertical)
        // Le curseur s'arrête à la plus grande taille qui tient.
        glisser(tous(boite).filterIsInstance<Slider>()[0], 96f)
        val n = seule()
        val z = com.mg4.control.service.FloatingButtonsOverlay.zoneDp(app)
        assertTrue(FloatingBars.size(n) in 61..95)
        assertTrue(FloatingBars.fits(n, z.x, z.y))
        assertTrue(!FloatingBars.fits(n.copy(sizeDp = FloatingBars.size(n) + 1), z.x, z.y))
    }

    @Test
    fun `la barre telle qu elle s affiche, avec le style commun ou le sien`() {
        val b = quatre()
        image(FloatingBarView(boite.context, b), "barre_horizontale", 0)
        val noire = b.copy(vertical = true, fill = BubbleLook.FILL_BLACK, opacity = 100, border = false)
        image(FloatingBarView(boite.context, noire).also { it.etat(b.items!![1].id, true) }, "barre_verticale", 0)
        shadowOf(Looper.getMainLooper()).idle()
    }

    // ── Informations (2026-12-24) ──

    private fun info(cle: String, style: String? = null) = FloatingButtonSettings.barInfo(cle).copy(infoStyle = style)

    @Test
    fun `ajouter une information, avec retour au choix`() {
        barre(ShortcutAction.OPEN_APP to "Ouvrir MG4Control")
        peindre()
        toucherDesc(R.string.floating_bar_icon_add)
        dansFenetre("Information")
        dansFenetre("‹  " + app.getString(R.string.dialog_back))
        dansFenetre("Information")
        dansFenetre("Temp. extérieure")
        val i = seule().items!!.last()
        assertEquals("OUTSIDE_TEMP", i.info)
        assertEquals("rien au toucher par défaut", false, i.tapAction)
        assertTrue(textes().toString(), textes().containsAll(listOf("Information", "Temp. extérieure  ▾", "Icône + valeur  ▾", "Au toucher", "Rien  ▾")))
        // La valeur lue s'écrit dans sa tuile, sans repeindre.
        valeurs.lue(i.id, "8,5 °C")
        assertTrue("8,5 °C" in textes())

        toucher("Icône + valeur  ▾"); dansFenetre("Icône au-dessus")
        assertEquals("stack", seule().items!!.last().infoStyle)
        toucher("Icône au-dessus  ▾"); dansFenetre("Icône + valeur")
        assertNull("le défaut ne s'enregistre pas", seule().items!!.last().infoStyle)
        toucher("Rien  ▾")
        seule().items!!.last().let { assertEquals("QUICK_SETTINGS", it.action); assertNull(it.tapAction) }
        assertTrue("Pop-up Réglages rapides  ▾" in textes())
    }

    /** Retour d'essai (2026-12-24) : à la verticale, « Icône + valeur » et « Icône au-dessus » étaient identiques. */
    @Test
    fun `a la verticale, un seul affichage avec icone`() {
        val b = quatre()
        FloatingButtonSettings.updateBar(app, b.copy(items = listOf(info("VOLUME"), b.items!![1]), vertical = true))
        peindre()
        toucher("Icône au-dessus  ▾")
        shadowOf(Looper.getMainLooper()).idle()
        val choix = tous(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView).filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue(choix.toString(), "Valeur" in choix && "Icône au-dessus" in choix && "Icône + valeur" !in choix)
        dansFenetre("Valeur")
        assertEquals("value", seule().items!![0].infoStyle)
        toucher("Valeur  ▾"); dansFenetre("Icône au-dessus")
        assertEquals("stack", seule().items!![0].infoStyle)
        // Jamais choisi : l'affichage suit le sens de la barre.
        FloatingButtonSettings.updateBar(app, b.copy(items = listOf(info("VOLUME"), b.items!![1]), vertical = true))
        peindre()
        toucher("Horizontal")
        assertTrue(textes().toString(), "Icône + valeur  ▾" in textes())
    }

    @Test
    fun `une information trop large est refusee, et rien d autre ne change`() {
        // Les réglages d'un compteur : sa période, son unité et son calcul, sur la même ligne.
        val b = quatre()
        FloatingButtonSettings.updateBar(app, b.copy(items = listOf(info("TRIP_ENERGY"))))
        peindre()
        assertTrue(textes().toString(), textes().containsAll(listOf("Depuis READY  ▾", "kWh  ▾", "Brute  ▾")))
        // De la place pour un raccourci de plus, pas pour une information.
        val z = com.mg4.control.service.FloatingButtonsOverlay.zoneDp(app)
        val n = FloatingBars.maxItems(FloatingBar(id = "x", items = listOf(b.items!![0])), z.x, z.y)
        FloatingButtonSettings.updateBar(app, b.copy(items = (1 until n).map { b.items!![it % 4].copy(id = "i$it") }))
        peindre()
        toucherDesc(R.string.floating_bar_icon_add); dansFenetre("Information"); dansFenetre("Odomètre")
        assertEquals(n - 1, seule().items!!.size)
        assertEquals(app.getString(R.string.floating_bar_no_room), ShadowToast.getTextOfLatestToast())
        assertEquals("le premier reste réglé", 0, editeur.rang)
    }

    @Test
    fun `la case garde sa largeur, et aucune valeur n en deborde`() {
        com.mg4.control.util.FirmwareInfo.forceGeneration(app, com.mg4.control.util.FirmwareInfo.Gen.SWI133)
        val valeurs = mapOf("SOC" to listOf("9 %", "100 %"), "OUTSIDE_TEMP" to listOf("8,0 °C", "-12,5 °C"), "SPEED" to listOf("0 km/h", "130 km/h"),
            "VOLUME" to listOf("9", "28"), "TIME" to listOf("00:00", "20:48"), "RANGE" to listOf("9 km", "488 km"),
            "TRIP_ENERGY" to listOf("0,00 kWh", "46,08 kWh"), "LIVE_CONSUMPTION" to listOf("0 kW", "-28,6 kWh/100 km"))
        for (vertical in listOf(null, true)) for (style in listOf(null, "stack", "value")) {
            val b = quatre().copy(items = valeurs.keys.map { info(it, style) }, vertical = vertical)
            val v = FloatingBarView(boite.context, b)
            fun mesurer() { v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED); v.layout(0, 0, v.measuredWidth, v.measuredHeight) }
            mesurer()
            val avant = v.width to v.height
            for (rang in 0..1) {
                b.items!!.forEach { v.info(it.id, valeurs.getValue(it.info!!)[rang], null) }
                mesurer()
                assertEquals(avant, v.width to v.height)
                for (i in 0 until v.childCount) {
                    val c = v.getChildAt(i) as ViewGroup
                    val t = (0 until c.childCount).map { c.getChildAt(it) }.filterIsInstance<TextView>().single()
                    assertEquals("${b.items!![i].info} $style « ${t.text} » entier", 0, t.layout.getEllipsisCount(0))
                    assertEquals("à sa taille normale : ${t.text}", 60 * (if (style == "stack" || vertical == true && style == null) 0.3f else 0.38f), t.textSize, 0.6f)
                    assertTrue("${t.text} dans sa case", t.left >= 0 && t.right <= c.width && t.top >= 0 && t.bottom <= c.height)
                }
            }
        }
    }

    @Test
    fun `barre mixte telle qu elle s affiche`() {
        val r = quatre().items!!
        for ((nom, style, vertical) in listOf(Triple("info_cote", null, null), Triple("info_dessus", "stack", null), Triple("info_valeur", "value", null), Triple("info_verticale", null, true))) {
            val b = FloatingBar(id = "b", items = listOf(r[1], info("OUTSIDE_TEMP", style), info("VOLUME", style), info("SOC", style), r[3]), vertical = vertical)
            val v = FloatingBarView(boite.context, b)
            listOf("8,5 °C", "12", "74 %").forEachIndexed { i, t -> v.info(b.items!![i + 1].id, t, null) }
            image(v, nom, 0)
        }
        // Un oui / non allumé est plein, comme une bascule.
        val clim = FloatingBar(id = "b", items = listOf(r[1], info("HVAC_ON"), info("PROFILE")))
        val v = FloatingBarView(boite.context, clim)
        v.info(clim.items!![1].id, app.getString(R.string.common_on), true)
        v.info(clim.items!![2].id, "Un nom de profil vraiment très long", null)
        image(v, "info_oui", 0)
        assertTrue(v.getChildAt(1).background != null)
        assertNull(v.getChildAt(2).background)
    }

    /** Un nom de profil très long ne prend pas toute la barre : il rétrécit, puis se coupe. */
    @Test
    fun `un nom tres long reste dans une case raisonnable`() {
        fun profil(nom: String) = com.mg4.control.profile.ProfileManager(app).save(com.mg4.control.model.DrivingProfile(id = "p", name = nom,
            driveMode = com.mg4.control.model.DriveMode.NORMAL, regenLevel = com.mg4.control.model.RegenLevel.MEDIUM))
        val b = quatre().copy(items = listOf(info("PROFILE")))
        fun montrer(nom: String): Pair<View, TextView> {
            profil(nom)
            val v = FloatingBarView(boite.context, b).also { it.info(b.items!![0].id, nom, null) }
            v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED); v.layout(0, 0, v.measuredWidth, v.measuredHeight)
            return v.getChildAt(0) to tous(v).filterIsInstance<TextView>().single()
        }
        val (court, texteCourt) = montrer("Quotidien")
        assertEquals(0, texteCourt.layout.getEllipsisCount(0))
        val (moyen, texteMoyen) = montrer("Quotidien en ville avec bébé")
        assertTrue("${court.width} < ${moyen.width}", court.width < moyen.width)
        assertEquals("entier, en plus petit", 0, texteMoyen.layout.getEllipsisCount(0))
        val (long, texteLong) = montrer("Quotidien en ville avec bébé et la régénération au plus fort")
        assertEquals("pas plus large que cinq icônes", 300, long.width, 2)
        assertTrue("coupé", texteLong.layout.getEllipsisCount(0) > 0)
        assertTrue(texteLong.right <= long.width)
    }

    private fun assertEquals(message: String, attendu: Int, lu: Int, marge: Int) =
        assertTrue("$message : $lu au lieu de $attendu", kotlin.math.abs(attendu - lu) <= marge)
}
