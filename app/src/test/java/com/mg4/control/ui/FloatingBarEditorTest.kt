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
        editeur = FloatingBarEditor(FloatingRows(c), { _, _, _, choix -> choix(prochaine.first, prochaine.second, null) },
            { FloatingButtonSettings.bars(app).firstOrNull() }) { repeindre, b ->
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
        toucherDesc(R.string.floating_bar_icon_remove)
        assertEquals(app.getString(R.string.floating_bar_last), ShadowToast.getTextOfLatestToast())
        assertEquals(1, seule().items!!.size)
        toucherDesc(R.string.floating_bar_icon_add)
        assertEquals(listOf("OPEN_APP", "QUICK_SETTINGS"), seule().items!!.map { it.action })
        // La nouvelle est choisie : on la recule d'un rang vers le début.
        toucherDesc(R.string.floating_bar_icon_before)
        assertEquals(listOf("QUICK_SETTINGS", "OPEN_APP"), seule().items!!.map { it.action })
        toucherDesc(R.string.floating_bar_icon_remove)
        assertEquals(listOf("OPEN_APP"), seule().items!!.map { it.action })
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
}
