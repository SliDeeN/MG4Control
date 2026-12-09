package com.mg4.control.service

import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.hardware.TyreProbe
import com.mg4.control.hardware.TyreProbe.Roue
import com.mg4.control.model.TyrePressure.PressureUnit
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.util.LocaleHelper
import com.mg4.control.util.TextSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Le pop-up Pression des pneus (2026-11-20) se gonfle, se peint (unités, codes d'état, sans
 * valeur) et tient dans sa carte dans les langues aux textes les plus longs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TyrePopupLayoutTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    private fun localise(langue: String, echelle: Float = 1f): Context =
        app.createConfigurationContext(Configuration(app.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(langue))
            fontScale = echelle
        })

    /** Relevé SWI133 du 2026-11-20, avec une alerte à l'arrière gauche et un 6 seul à l'avant gauche. */
    private fun releve(arriereDroit: TyreProbe.Pneu = TyreProbe.Pneu(256, 16, 0)) = TyreProbe.Pneus(
        roues = mapOf(
            Roue.AVANT_GAUCHE to TyreProbe.Pneu(252, 16, 6),
            Roue.AVANT_DROITE to TyreProbe.Pneu(248, 16, 0),
            Roue.ARRIERE_GAUCHE to TyreProbe.Pneu(198, 16, 3),
            Roue.ARRIERE_DROITE to arriereDroit,
        ),
        uniteCombine = 0,
    )

    private fun prepare(loc: Context) = TyrePopupOverlay.preparer(ContextThemeWrapper(loc, R.style.Theme_MG4Control), loc)

    @Test
    fun `values, units and car codes are painted`() {
        val loc = localise("fr")
        val (_, v) = prepare(loc)
        // Sans relevé : pas de valeur partout.
        v.cartes.values.forEach {
            assertEquals("–", it.valeur.text.toString())
            assertEquals(loc.getString(R.string.tyre_state_none), it.etat.text.toString())
        }

        TyrePopupOverlay.peindre(v, releve(), PressureUnit.BAR)
        assertEquals("2,5", v.cartes.getValue(Roue.AVANT_GAUCHE).valeur.text.toString())
        assertEquals("2,6", v.cartes.getValue(Roue.ARRIERE_DROITE).valeur.text.toString())
        assertEquals("bar", v.cartes.getValue(Roue.ARRIERE_DROITE).unite.text.toString())
        assertEquals("16 °C", v.cartes.getValue(Roue.AVANT_DROITE).temp.text.toString())
        assertEquals(loc.getString(R.string.tyre_state_normal), v.cartes.getValue(Roue.AVANT_DROITE).etat.text.toString())
        val ag = v.cartes.getValue(Roue.ARRIERE_GAUCHE)
        assertEquals(loc.getString(R.string.tyre_state_alert, 3), ag.etat.text.toString())
        val avg = v.cartes.getValue(Roue.AVANT_GAUCHE)
        assertEquals(loc.getString(R.string.tyre_state_code, 6), avg.etat.text.toString())

        TyrePopupOverlay.peindre(v, releve(), PressureUnit.PSI)
        assertEquals("37", avg.valeur.text.toString())
        assertEquals("PSI", avg.unite.text.toString())
        TyrePopupOverlay.peindre(v, releve(), PressureUnit.KPA)
        assertEquals("252", avg.valeur.text.toString())

        // 6 sur les deux pneus de l'essieu : alerte. Pneu sans valeur : le dit.
        val essieu = TyreProbe.Pneus(releve().roues + (Roue.AVANT_DROITE to TyreProbe.Pneu(248, 16, 6)), 0)
        TyrePopupOverlay.peindre(v, essieu, PressureUnit.BAR)
        assertEquals(loc.getString(R.string.tyre_state_alert, 6), avg.etat.text.toString())
        TyrePopupOverlay.peindre(v, releve(TyreProbe.Pneu(null, null, null)), PressureUnit.BAR)
        val ad = v.cartes.getValue(Roue.ARRIERE_DROITE)
        assertEquals("–", ad.valeur.text.toString())
        assertEquals("– °C", ad.temp.text.toString())
    }

    @Test
    fun `everything faces the car`() {
        val (_, v) = prepare(localise("fr"))
        val gauche = v.cartes.getValue(Roue.AVANT_GAUCHE)
        val droite = v.cartes.getValue(Roue.AVANT_DROITE)
        assertEquals(0, gauche.rangee.indexOfChild(gauche.temp))
        assertEquals(droite.rangee.childCount - 1, droite.rangee.indexOfChild(droite.temp))
        assertEquals(android.view.Gravity.END, gauche.nom.gravity and android.view.Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK)
    }

    @Test
    fun `the shortcut keeps its identifier`() {
        assertEquals(55, ShortcutAction.TYRE_POPUP.id)
        assertEquals(ShortcutAction.TYRE_POPUP, ShortcutAction.fromId(55))
    }

    private fun pneus(vararg p: TyreProbe.Pneu) = TyreProbe.Pneus(Roue.entries.zip(p.toList()).toMap(), 0)
    private val ok = TyreProbe.Pneu(250, 16, 0)
    private val bas = TyreProbe.Pneu(198, 16, 3)
    private val six = TyreProbe.Pneu(252, 16, 6)
    private val rien = TyreProbe.Pneu(null, null, null)

    /** Variante A (2026-11-29) : une seule phrase en bas, la plus importante, avec les pneus concernés. */
    @Test
    fun `the bottom line tells the most important thing`() {
        val loc = localise("fr")
        val (_, v) = prepare(loc)
        val orange = v.themed.getColor(R.color.dash_warn)
        val gris = v.themed.getColor(R.color.text_secondary)
        fun t(id: Int) = loc.getString(id)
        fun voir(p: TyreProbe.Pneus?, texte: String, couleur: Int, icone: Boolean = true) {
            TyrePopupOverlay.peindre(v, p, PressureUnit.BAR)
            assertEquals(texte, v.pied.text.toString())
            assertEquals(texte, couleur, v.pied.currentTextColor)
            assertEquals(texte, icone, v.pied.compoundDrawables[0] != null)
        }
        val ag = t(R.string.win_front_left); val ad = t(R.string.win_front_right)
        val rg = t(R.string.win_rear_left); val rd = t(R.string.win_rear_right)
        voir(null, t(R.string.tyre_popup_hint), gris, icone = false)
        voir(pneus(ok, ok, bas, ok), "$rg · " + t(R.string.tyre_why_alert), orange)
        voir(pneus(bas, ok, bas, ok), "$ag, $rg · " + t(R.string.tyre_why_alert), orange)
        voir(pneus(six, six, ok, ok), "$ag, $ad · " + t(R.string.tyre_why_axle), orange)
        voir(pneus(six, six, ok, bas), "$rd · " + t(R.string.tyre_why_alert), orange)
        voir(pneus(six, ok, ok, rien), "$ag · " + t(R.string.tyre_why_lone_six), gris)
        voir(pneus(ok, ok, rien, ok), "$rg · " + t(R.string.tyre_why_none), gris)
        // Tout redevient normal : le rappel sur la pression à chaud revient, sans pictogramme.
        voir(pneus(ok, ok, ok, ok), t(R.string.tyre_popup_hint), gris, icone = false)
    }

    /**
     * Dans la fenêtre de la voiture (Android 9, 1920 × 720, échelle réelle), les trois tailles de texte et
     * les dix langues : rien n'est coupé, ni dans les cartes ni en bas. On compare la hauteur du TEXTE à
     * celle de sa vue : une LinearLayout trop pleine rétrécit sa dernière ligne, qui « finit » quand même
     * dans la carte — le test d'avant ne voyait pas la phrase coupée.
     */
    @Test
    @Config(sdk = [28], qualifiers = "w1920dp-h720dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `nothing is cut in any language or text size`() {
        val cas = listOf(pneus(ok, ok, ok, ok), pneus(ok, ok, bas, ok), pneus(bas, bas, bas, ok), pneus(bas, bas, bas, bas),
            pneus(six, six, ok, ok), pneus(six, six, six, six), pneus(six, ok, six, ok), pneus(ok, ok, rien, ok), pneus(rien, rien, rien, rien))
        val mal = mutableListOf<String>()
        for (taille in TextSize.entries) for (langue in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs", "ru", "uk")) {
            TextSize.set(app, taille)
            LocaleHelper.setLanguage(app, langue)
            val k = OverlayKit.contextes(app, 760f, 470f)
            assertEquals(langue, k.localized.resources.configuration.locales[0].language)
            val (vue, v) = TyrePopupOverlay.preparer(k.themed, k.localized)
            for ((n, p) in cas.withIndex()) {
                TyrePopupOverlay.peindre(v, p, PressureUnit.KPA)
                vue.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
                vue.layout(0, 0, 1920, 720)
                val ou = "${taille.name} $langue cas $n"
                fun entier(nom: String, t: TextView) {
                    val l = t.layout ?: return
                    if (l.height > t.height - t.compoundPaddingTop - t.compoundPaddingBottom) mal += "$ou : $nom coupé (${l.height} px pour ${t.height}) « ${t.text} »"
                    if ((0 until l.lineCount).any { l.getEllipsisCount(it) > 0 }) mal += "$ou : $nom avec « … » « ${t.text} »"
                }
                entier("bas", v.pied)
                v.cartes.forEach { (r, c) ->
                    for ((nom, t) in listOf("nom" to c.nom, "pression" to c.valeur, "unité" to c.unite, "température" to c.temp, "pastille" to c.etat)) entier("$r $nom", t)
                    val carte = c.racine as ViewGroup
                    val large = carte.width - carte.paddingStart - carte.paddingEnd
                    if (carte.getChildAt(0).top < carte.paddingTop || c.etat.bottom > carte.height - carte.paddingBottom) mal += "$ou : $r déborde de sa carte"
                    if (c.rangee.width > large || c.temp.right > c.rangee.width) mal += "$ou : $r pression + température débordent (${c.rangee.width} px pour $large)"
                    if (c.etat.width > large) mal += "$ou : $r pastille trop large"
                }
            }
        }
        TextSize.set(app, TextSize.STANDARD)
        assertTrue(mal.size.toString() + " défauts\n" + mal.take(20).joinToString("\n"), mal.isEmpty())
    }

    /** Capture pour comparer à la maquette : `CAPTURE_DIR=… gradlew test…`. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `capture when asked`() {
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        for ((langue, unite) in listOf("fr" to PressureUnit.BAR, "it" to PressureUnit.KPA)) {
            val loc = localise(langue)
            val (vue, v) = prepare(loc)
            TyrePopupOverlay.peindre(v, releve(), unite)
            vue.measure(View.MeasureSpec.makeMeasureSpec(820, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY))
            vue.layout(0, 0, vue.measuredWidth, vue.measuredHeight)
            val b = android.graphics.Bitmap.createBitmap(vue.measuredWidth, vue.measuredHeight, android.graphics.Bitmap.Config.ARGB_8888)
            vue.draw(android.graphics.Canvas(b))
            java.io.File(dossier, "tyre_popup_$langue.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
