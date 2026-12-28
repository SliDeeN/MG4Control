package com.mg4.control.service

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.hardware.EnergyReader
import com.mg4.control.hardware.MG4Hardware
import com.mg4.control.model.ChargeControl
import com.mg4.control.model.ChargeLimit
import com.mg4.control.model.ChargeLimitSupport
import com.mg4.control.model.ChargePoint
import com.mg4.control.model.ChargeType
import com.mg4.control.model.HvacPopup
import com.mg4.control.model.V2l
import com.mg4.control.model.V2l.Phase
import com.mg4.control.model.V2l.Reason
import com.mg4.control.ui.widget.ChargeLimitSliderView
import com.mg4.control.util.TextSize
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * V2L dans le pop-up de charge (2026-12-28) : chaque état se peint et tient dans les 12 langues et les trois
 * tailles de texte ; le pop-up redevient celui de la charge ensuite ; et, sur une fausse voiture, il s'ouvre au
 * branchement, écrit les bonnes valeurs et se ferme au débranchement. Captures en anglais si CAPTURE_DIR.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w1920dp-h720dp-night-mdpi")
class V2lPopupTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val langues = listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs", "ru", "uk")
    private val zoom = HvacPopup.echelle(1920, 720, 1f, 1140f, 400f)

    private fun contexte(langue: String, taille: Float = 1f): Context =
        app.createConfigurationContext(Configuration(app.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(langue)); fontScale = taille; densityDpi = (160 * zoom).toInt()
        })

    private fun v2l(phase: Phase, started: Boolean = phase != Phase.CONNECTED, stop: Int? = 40, reason: Reason? = null,
                    minutes: Int? = if (phase == Phase.RUNNING) 965 else null, control: Int? = if (phase == Phase.RUNNING) 1 else 2,
                    pending: Boolean = false, refused: Int? = null) = V2l.State(
        phase = phase, started = started, stopPct = stop, stopPending = pending, stopRefused = refused, control = control,
        controlPending = false, controlRefused = null, reason = reason, minutesLeft = minutes, rangeKeptKm = 164,
        usedPct = if (started) 4.4f else null)

    /** Deux heures et quart : un chargeur, un réfrigérateur qui démarre, une bouilloire. */
    private fun etat(s: V2l.State, soc: Float = 71.6f): ChargeMonitor.Etat {
        val bruit = java.util.Random(7)
        return ChargeMonitor.vide().copy(
        finie = s.phase == Phase.STOPPED || s.phase == Phase.DONE, soc = soc, kw = 1.24f, kwMax = if (s.started) 1.9f else null,
        energieKwh = if (s.started) 2.8f else 0f, dureeMin = if (s.started) 134 else 0, restantMin = s.minutesLeft, autonomieKm = 293,
        debutHorlogeMs = if (s.started) 1_798_560_720_000L else null, horlogeMs = 1_798_560_720_000L + 134 * 60_000L,
        ecouleMs = if (s.started) 134 * 60_000L else 0L, branchee = true, sansCharge = !s.started, verrou = 1,
        points = if (!s.started) emptyList() else (0..268).map { i ->
            // Un fond qui bouge à peine, un appareil qui s'enclenche de temps en temps, une bouilloire.
            val base = if (i < 3) .2f + i * .1f else .95f + .02f * bruit.nextFloat() + if (i / 34 % 2 == 1) .28f else 0f
            ChargePoint(i * 30_000L, if (i in 118..127) 1.9f else base, 76f - 4.4f * i / 268f)
        }, v2l = s)
    }

    /** Seize heures plus tard : le seuil de 40 % est atteint. */
    private fun fini() = etat(v2l(Phase.DONE).copy(usedPct = 36f), soc = 40f).let { e ->
        e.copy(energieKwh = 22.6f, dureeMin = 1098, ecouleMs = 1098 * 60_000L, autonomieKm = 164,
            points = (0..366).map { i -> ChargePoint(i * 180_000L, if (i in 16..18 || i in 236..239) 1.9f else .95f + if (i / 9 % 2 == 1) .28f else 0f, 76f - 36f * i / 366f) })
    }

    private val etats = mapOf(
        "branché" to etat(v2l(Phase.CONNECTED)),
        "seuil trop haut" to etat(v2l(Phase.CONNECTED, stop = 80)),
        "en cours" to etat(v2l(Phase.RUNNING)),
        "en cours, plusieurs jours" to etat(v2l(Phase.RUNNING, minutes = 4000)),
        "en cours, seuil au-dessus" to etat(v2l(Phase.RUNNING, stop = 80)),
        "envoi" to etat(v2l(Phase.RUNNING, pending = true)),
        "refusé" to etat(v2l(Phase.RUNNING, refused = 60)),
        "terminé" to fini(),
        "illisible" to etat(v2l(Phase.CONNECTED, stop = null)),
    ) + Reason.entries.map { "arrêt $it" to etat(v2l(Phase.STOPPED, reason = it)) }

    private fun poser(v: View) {
        v.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1920, 720)
    }

    private fun preparer(loc: Context, e: ChargeMonitor.Etat, a9: Boolean = false, code: Int? = null) =
        ChargePopupOverlay.preparer(ContextThemeWrapper(loc, R.style.Theme_MG4Control), loc, e, a9 = a9, codeBatterie = code)

    private fun TextView.coupe(): Boolean = layout != null && (0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 }

    @Test
    fun `chaque etat tient, dans toutes les langues et les trois tailles de texte`() {
        val defauts = mutableListOf<String>()
        for (taille in TextSize.entries) for (langue in langues) for ((nom, e) in etats) {
            val loc = contexte(langue, taille.scale)
            val (vue, _) = preparer(loc, e)
            poser(vue)
            val d = loc.resources.displayMetrics.density
            val cas = "$langue ${taille.name} $nom"
            val colonne = vue.findViewById<ViewGroup>(R.id.charge_left)
            val visibles = (0 until colonne.childCount).map { colonne.getChildAt(it) }.filter { it.visibility == View.VISIBLE }
            val ressort = visibles.single { (it.layoutParams as LinearLayout.LayoutParams).weight > 0f }
            val marge = (colonne.height - colonne.paddingBottom - visibles.last().bottom + ressort.height) / d
            if (marge < 5f) defauts += "$cas : marge de $marge dp"
            for (id in listOf(R.id.charge_title, R.id.charge_hint, R.id.charge_control, R.id.charge_port_lock, R.id.charge_end_title, R.id.charge_end_left))
                vue.findViewById<TextView>(id).let { if (it.visibility == View.VISIBLE && it.coupe()) defauts += "$cas : « ${it.text} » coupé" }
            for (r in listOf(R.id.row_power, R.id.row_energy, R.id.row_range, R.id.row_cost, R.id.row_duration))
                vue.findViewById<View>(r).findViewById<TextView>(R.id.row_label).let { if (it.coupe()) defauts += "$cas : « ${it.text} » coupé" }
        }
        assertTrue(defauts.joinToString("\n"), defauts.isEmpty())
    }

    @Test
    fun `le V2L montre ce que donne la voiture, puis le pop-up redevient celui de la charge`() {
        val loc = contexte("en")
        for ((a9, code) in listOf(false to null, true to ChargeLimitSupport.CODE_LFP)) {
            val (vue, vues) = preparer(loc, etats.getValue("en cours"), a9, code)
            fun texte(id: Int) = vue.findViewById<TextView>(id).text.toString()
            assertEquals("V2L in progress", texte(R.id.charge_title))
            assertEquals("V2L", texte(R.id.charge_pill))
            assertEquals("Stop V2L", texte(R.id.charge_control))
            assertEquals("V2L will stop at 40 %. Drag to change it.", texte(R.id.charge_hint))
            assertTrue(texte(R.id.charge_end_left), texte(R.id.charge_end_left).endsWith("left · down to 40 %"))
            assertEquals("Range kept", vues.cout.libelle.text.toString())
            assertEquals("at 40 %", vues.cout.sous.text.toString())
            assertTrue("même en LFP, le seuil se règle", vues.curseur.reglable)
            assertEquals(V2l.CRANS, vues.curseur.crans)
            assertEquals(View.GONE, vue.findViewById<View>(R.id.charge_current).visibility)
            vues.cout.vue.performClick()
            assertEquals("pas d'éditeur de prix en V2L", View.GONE, vue.findViewById<View>(R.id.charge_price_editor).visibility)

            // La charge d'après : rien du V2L ne reste.
            val charge = ChargeMonitor.vide().copy(enCharge = true, type = ChargeType.AC, soc = 60f, limitePct = 80, sansCharge = false, kw = 7f)
            ChargePopupOverlay::class.java.declaredMethods.first { it.name == "peindre" && it.parameterCount == 2 }
                .apply { isAccessible = true }.invoke(ChargePopupOverlay, vues, charge)
            val (neuf, vuesNeuves) = preparer(loc, charge, a9, code)
            for (id in listOf(R.id.charge_title, R.id.charge_pill, R.id.charge_hint, R.id.charge_control, R.id.charge_legend_power, R.id.charge_idle_text, R.id.charge_idle_hint)) {
                assertEquals(neuf.findViewById<View>(id).visibility, vue.findViewById<View>(id).visibility)
                if (neuf.findViewById<View>(id).visibility != View.VISIBLE) continue
                assertEquals(neuf.findViewById<TextView>(id).text.toString(), texte(id))
                assertEquals(neuf.findViewById<TextView>(id).currentTextColor, vue.findViewById<TextView>(id).currentTextColor)
            }
            assertEquals(vuesNeuves.cout.libelle.text.toString(), vues.cout.libelle.text.toString())
            assertEquals(vuesNeuves.cout.crayon.visibility, vues.cout.crayon.visibility)
            assertEquals(vuesNeuves.curseur.reglable, vues.curseur.reglable)
            assertEquals(ChargeLimit.CRANS, vues.curseur.crans)
            assertNull(vues.curseur.accent)
            assertEquals(neuf.findViewById<View>(R.id.charge_current).visibility, vue.findViewById<View>(R.id.charge_current).visibility)
            assertEquals(neuf.findViewById<View>(R.id.charge_lfp_note).visibility, vue.findViewById<View>(R.id.charge_lfp_note).visibility)
        }
    }

    @Test
    fun `terminee au seuil - le dit, et n annonce plus un arret a venir`() {
        val (vue, _) = preparer(contexte("en"), etats.getValue("terminé"))
        assertEquals("40 % reached. Choose a lower level to restart.", vue.findViewById<TextView>(R.id.charge_hint).text.toString())
        val (haut, vues) = preparer(contexte("en"), etats.getValue("seuil trop haut"))
        assertEquals("80 % is above the current level: V2L can’t start.", haut.findViewById<TextView>(R.id.charge_hint).text.toString())
        assertEquals("pas d'autonomie gardée au-dessus du niveau", "–", vues.cout.valeur.text.toString())
    }

    // ── Sur une fausse voiture ───────────────────────────────────────────────

    class Voiture {
        val int = ConcurrentHashMap<Int, Int>()
        val ecrits = java.util.Collections.synchronizedList(mutableListOf<Pair<Int, Int>>())
        @Suppress("UNUSED_PARAMETER")
        fun getIntProperty(prop: Int, zone: Int): Int = int[prop] ?: throw IllegalStateException("absente")
        @Suppress("UNUSED_PARAMETER")
        fun getFloatProperty(prop: Int, zone: Int): Float = when (prop) {
            0x2160f404 -> 71.6f; 0x2160f406 -> 400f; 0x2160f407 -> 3f; else -> throw IllegalStateException("absente") }
        @Suppress("UNUSED_PARAMETER")
        fun setIntProperty(prop: Int, zone: Int, v: Int) { ecrits += prop to v; int[prop] = v }
    }

    private fun champ(nom: String, v: Any?) = MG4Hardware::class.java.getDeclaredField(nom).apply { isAccessible = true }.set(null, v)

    @After fun ranger() {
        app.getSharedPreferences("mg4_settings", 0).edit().putBoolean("charge_popup_enabled", false).commit()
        ChargePopupOverlay.fermer("fin du test")
        ChargeMonitor.refresh(app)
        attendre { ChargeMonitor.etat == null }
        champ(CPM, null)
    }

    private fun attendre(vrai: () -> Boolean) {
        val fin = System.nanoTime() + 5_000_000_000L
        while (!vrai() && System.nanoTime() < fin) { Thread.sleep(10); shadowOf(Looper.getMainLooper()).idle() }
        assertTrue("attendu : ${ChargeMonitor.etat?.v2l}", vrai())
    }

    @Test
    fun `du branchement au debranchement`() {
        val car = Voiture().apply { int[0x2140f409] = 11; int[0x2140f42f] = 3; int[0x2140f430] = 2; int[0x2140f413] = 1 }
        champ(CPM, car)
        assertEquals(false, EnergyReader.charging())
        app.getSharedPreferences("mg4_settings", 0).edit().putBoolean("charge_popup_enabled", true).commit()
        ChargeMonitor.refresh(app)
        attendre { ChargePopupOverlay.isShowing() && ChargeMonitor.etat?.v2l?.phase == Phase.CONNECTED }
        assertEquals(40, ChargeMonitor.etat!!.v2l!!.stopPct)

        ChargeMonitor.demanderSeuilV2l(60)
        attendre { car.ecrits.contains(0x2140f42f to 5) }
        ChargeMonitor.demanderControleV2l(ChargeControl.START)
        attendre { car.ecrits.contains(0x2140f430 to 1) }

        car.int[0x2140f409] = 13
        ChargeMonitor.accelerer()
        attendre { ChargeMonitor.etat?.v2l?.phase == Phase.RUNNING }
        assertTrue(ChargeMonitor.v2lEnMarche)
        assertFalse(ChargeMonitor.etat!!.enCharge)
        assertEquals(1.2f, ChargeMonitor.etat!!.kw!!, .01f)
        assertEquals("rien d'autre n'est écrit", listOf(0x2140f42f to 5, 0x2140f430 to 1), car.ecrits.toList())

        car.int[0x2140f409] = 0
        ChargeMonitor.accelerer()
        attendre { !ChargePopupOverlay.isShowing() && ChargeMonitor.etat?.v2l == null }
        assertFalse(ChargeMonitor.v2lEnMarche)
    }

    // ── Captures ─────────────────────────────────────────────────────────────

    @Test
    fun `captures en anglais`() {
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        for ((fichier, nom) in listOf("v2l_1_connected" to "branché", "v2l_2_in_progress" to "en cours", "v2l_3_finished" to "terminé",
            "v2l_4_overload" to "arrêt OVERLOAD", "v2l_5_level_too_high" to "seuil trop haut")) {
            val (vue, _) = preparer(contexte("en"), etats.getValue(nom))
            poser(vue)
            vue.findViewById<ChargeLimitSliderView>(R.id.charge_slider).invalidate()
            val b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888)
            Canvas(b).apply { drawColor(app.getColor(R.color.dash_bg)); vue.draw(this) }
            File(dossier, "$fichier.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private companion object { const val CPM = "sCarPropertyManager" }
}
