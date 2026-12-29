package com.mg4.control.service

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.hardware.MG4Hardware
import com.mg4.control.model.ChargePoint
import com.mg4.control.model.ChargeSchedule
import com.mg4.control.model.ChargeType
import com.mg4.control.model.HvacPopup
import com.mg4.control.ui.widget.ChargeScheduleBarView
import com.mg4.control.util.TextSize
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Charge programmée dans le pop-up de charge (2026-12-29) : le bouton, l'attente, l'arrêt avant la limite et la petite
 * fenêtre, dans les 12 langues et les trois tailles de texte ; puis le parcours sur une fausse voiture — ouverture au
 * branchement, écriture, heure qui commence. Captures en anglais si CAPTURE_DIR.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w1920dp-h720dp-night-mdpi")
class ChargePlanPopupTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val langues = listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs", "ru", "uk")
    private val zoom = HvacPopup.echelle(1920, 720, 1f, 1140f, 400f)
    private val nuit = ChargeSchedule(on = true, keepGoing = false, start = 22 * 60 + 38, end = 6 * 60)
    private val fuseau = TimeZone.getDefault()

    @Before fun fuseau() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/Paris"))

    private fun contexte(langue: String, taille: Float = 1f): Context =
        app.createConfigurationContext(Configuration(app.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(langue)); fontScale = taille; densityDpi = (160 * zoom).toInt()
        })

    /** Le 29 décembre 2026 (le 30 pour les petites heures). */
    private fun a(h: Int, m: Int): Long = Calendar.getInstance().apply { clear(); set(2026, 11, if (h < 12) 30 else 29, h, m) }.timeInMillis

    private fun attente(p: ChargeSchedule = nuit) = ChargeMonitor.vide().copy(
        soc = 62.4f, limitePct = 80, autonomieKm = 262, branchee = true, courantCode = 4, controle = 2, verrou = 1, prixDefaut = .21f,
        type = ChargeType.AC, horlogeMs = a(20, 45), programme = p, attente = p.on)

    private fun charge(p: ChargeSchedule = nuit) = attente(p).copy(
        enCharge = true, sansCharge = false, attente = false, kw = 7.1f, kwMax = 7.3f, energieKwh = 12.4f, dureeMin = 105, restantMin = 98,
        autonomieGagneeKm = 78, prix = .21f, controle = 1, horlogeMs = a(0, 23), debutHorlogeMs = a(22, 38), ecouleMs = 105 * 60_000L,
        points = (0..210).map { ChargePoint(it * 30_000L, if (it < 3) 2f * it else 7.1f + .06f * kotlin.math.sin(it / 5f), 43f + 19.4f * it / 210) })

    private val etats = mapOf(
        "en attente" to attente(),
        "en attente, poursuite" to attente(nuit.copy(keepGoing = true)),
        "coupée" to attente(nuit.copy(on = false)),
        "envoi" to attente().copy(programmeEnAttente = true),
        "refusée" to attente().copy(programmeRefuse = true),
        "charge, finie avant l'heure" to charge(),
        "charge, arrêtée avant la limite" to charge(nuit.copy(end = 75)),
        "charge, poursuite" to charge(nuit.copy(keepGoing = true)),
    )

    private fun poser(v: View) {
        v.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1920, 720)
    }

    private fun preparer(loc: Context, e: ChargeMonitor.Etat, a9: Boolean = false, theme: Context = loc) =
        ChargePopupOverlay.preparer(ContextThemeWrapper(theme, R.style.Theme_MG4Control), loc, e, a9 = a9, codeBatterie = if (a9) 1 else null)

    private fun TextView.coupe(): Boolean = layout != null && (0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 }
    private fun View.texte(id: Int) = findViewById<TextView>(id).text.toString()
    private fun format24(oui: Boolean) = Settings.System.putString(app.contentResolver, Settings.System.TIME_12_24, if (oui) "24" else "12")

    @Test
    fun `chaque etat tient, dans toutes les langues et les trois tailles de texte`() {
        val defauts = mutableListOf<String>()
        for (h24 in listOf(true, false)) for (taille in TextSize.entries) for (langue in langues) for ((nom, e) in etats) {
            format24(h24)
            // 12 h : seulement là où la voiture peut l'afficher ainsi.
            if (!h24 && langue !in listOf("en", "es")) continue
            val loc = contexte(langue, taille.scale)
            val (vue, _) = preparer(loc, e)
            poser(vue)
            val d = loc.resources.displayMetrics.density
            val cas = "$langue ${taille.name} ${if (h24) "24 h" else "12 h"} $nom"
            val colonne = vue.findViewById<ViewGroup>(R.id.charge_left)
            val visibles = (0 until colonne.childCount).map { colonne.getChildAt(it) }.filter { it.visibility == View.VISIBLE }
            val ressort = visibles.single { (it.layoutParams as LinearLayout.LayoutParams).weight > 0f }
            val marge = (colonne.height - colonne.paddingBottom - visibles.last().bottom + ressort.height) / d
            if (marge < 5f) defauts += "$cas : marge de $marge dp"
            for (id in listOf(R.id.charge_title, R.id.charge_plan, R.id.charge_control, R.id.charge_port_lock, R.id.charge_end_title, R.id.charge_end_left, R.id.charge_idle_text, R.id.charge_idle_hint))
                vue.findViewById<TextView>(id).let { if (it.visibility == View.VISIBLE && it.coupe()) defauts += "$cas : « ${it.text} » coupé" }
            val croix = vue.findViewById<View>(R.id.charge_close)
            if (croix.right > (croix.parent as View).width) defauts += "$cas : barre du haut trop large"
        }
        assertTrue("${defauts.size}\n" + defauts.joinToString("\n"), defauts.isEmpty())
    }

    @Test
    fun `la fenetre tient, dans toutes les langues et les trois tailles de texte`() {
        val defauts = mutableListOf<String>()
        for (h24 in listOf(true, false)) for (taille in TextSize.entries) for (langue in langues) for (p in listOf(nuit, nuit.copy(keepGoing = true), nuit.copy(on = false))) {
            format24(h24)
            if (!h24 && langue !in listOf("en", "es")) continue
            val (vue, vues) = preparer(contexte(langue, taille.scale), attente(p))
            vues.fenetreProgramme.ouvrir(p)
            poser(vue)
            val cas = "$langue ${taille.name} h24=$h24 on=${p.on}"
            val carte = vue.findViewById<View>(R.id.plan_card)
            if (carte.top < 0 || carte.bottom > 720) defauts += "$cas : fenêtre de ${carte.height} px"
            fun voir(g: ViewGroup) { for (i in 0 until g.childCount) when (val c = g.getChildAt(i)) {
                is TextView -> if (c.coupe() || c.right > g.width) defauts += "$cas : « ${c.text} » coupé"
                is ViewGroup -> voir(c)
            } }
            voir(carte as ViewGroup)
        }
        assertTrue("${defauts.size}\n" + defauts.joinToString("\n"), defauts.isEmpty())
    }

    @Test
    fun `l'affichage principal suit la programmation`() {
        format24(true)
        val loc = contexte("en")
        fun vue(nom: String) = preparer(loc, etats.getValue(nom)).first
        vue("en attente").let {
            assertEquals("Waiting to charge", it.texte(R.id.charge_title))
            assertEquals("22:38 – 06:00", it.texte(R.id.charge_plan))
            assertEquals("Charging will start at 22:38", it.texte(R.id.charge_idle_text))
            assertEquals("and will stop by 06:00 at the latest", it.texte(R.id.charge_idle_hint))
            assertEquals("Starts at", it.texte(R.id.charge_end_title))
            assertEquals("22:38", it.texte(R.id.charge_end_time))
            assertEquals("in 1 h 53", it.texte(R.id.charge_end_left))
        }
        vue("en attente, poursuite").let {
            assertEquals("From 22:38", it.texte(R.id.charge_plan))
            assertEquals("and will go up to 80 %", it.texte(R.id.charge_idle_hint))
        }
        vue("coupée").let {
            assertEquals("Scheduled charging", it.texte(R.id.charge_plan))
            assertEquals("No charge in progress", it.texte(R.id.charge_title))
            assertEquals(loc.getString(R.string.charge_popup_idle), it.texte(R.id.charge_idle_text))
        }
        assertEquals("Estimated end", vue("charge, finie avant l'heure").texte(R.id.charge_end_title))
        assertEquals("Estimated end", vue("charge, poursuite").texte(R.id.charge_end_title))
        preparer(loc, etats.getValue("charge, arrêtée avant la limite")).let { (it, vues) ->
            assertEquals("Scheduled stop", it.texte(R.id.charge_end_title))
            assertEquals("01:15", it.texte(R.id.charge_end_time))
            assertEquals("in 52 min · before 80 %", it.texte(R.id.charge_end_left))
            assertEquals((105 + 52) * 60_000L, vues.courbe.donnees!!.arretMs)
        }
        assertEquals("la voiture ne la donne pas", View.GONE,
            preparer(loc, attente().copy(programme = null, attente = false)).first.findViewById<View>(R.id.charge_plan).visibility)
        assertEquals("A9 en LFP : au plein", "and will go up to 100 %",
            preparer(loc, etats.getValue("en attente, poursuite"), a9 = true).first.texte(R.id.charge_idle_hint))
    }

    /** Un doigt posé en [x0], glissé jusqu'en [x1] (en minutes sur la barre). */
    private fun glisser(barre: ChargeScheduleBarView, de: Int, a: Int) {
        val marge = ChargeScheduleBarView.MARGE_DP * barre.resources.displayMetrics.density
        fun x(m: Int) = marge + (barre.width - 2 * marge) * ChargeSchedule.position(m)
        val t = SystemClock.uptimeMillis()
        for ((action, xe) in listOf(MotionEvent.ACTION_DOWN to x(de), MotionEvent.ACTION_MOVE to x(a), MotionEvent.ACTION_UP to x(a)))
            MotionEvent.obtain(t, t, action, xe, 30f, 0).let { barre.dispatchTouchEvent(it); it.recycle() }
    }

    @Test
    fun `la fenetre au doigt - barre au quart d'heure, boutons a la minute, rien avant Valider`() {
        format24(true)
        val vue = android.view.LayoutInflater.from(ContextThemeWrapper(contexte("en"), R.style.Theme_MG4Control)).inflate(R.layout.overlay_charge_popup, null)
        val recues = mutableListOf<ChargeSchedule>()
        val f = ChargePlanWindow(vue, contexte("en")) { recues += it }
        f.ouvrir(nuit)
        poser(vue)
        val debut = vue.findViewById<View>(R.id.plan_start); val fin = vue.findViewById<View>(R.id.plan_end)
        val barre = vue.findViewById<ChargeScheduleBarView>(R.id.plan_bar)
        fun moins(v: View) = v.findViewById<View>(R.id.time_minus)
        fun plus(v: View) = v.findViewById<View>(R.id.time_plus)
        assertEquals("rien de choisi à l'ouverture", View.INVISIBLE, plus(debut).visibility)
        assertEquals("End, next day", fin.texte(R.id.time_label))

        debut.performClick()
        assertEquals(View.VISIBLE, plus(debut).visibility); assertEquals(View.INVISIBLE, plus(fin).visibility)
        plus(debut).performClick(); assertEquals("22:39", debut.texte(R.id.time_value))
        repeat(2) { moins(debut).performClick() }; assertEquals("22:37", debut.texte(R.id.time_value))

        glisser(barre, 6 * 60, 6 * 60); assertEquals("à peine touchée, elle garde son heure", "06:00", fin.texte(R.id.time_value))
        assertEquals("la poignée choisit son heure", View.VISIBLE, plus(fin).visibility)
        glisser(barre, 22 * 60 + 37, 22 * 60 + 37); assertEquals("22:37", debut.texte(R.id.time_value))
        glisser(barre, 6 * 60, 7 * 60 + 20); assertEquals("07:15", fin.texte(R.id.time_value))
        glisser(barre, 14 * 60, 16 * 60); assertEquals("loin des poignées : rien", "22:37", debut.texte(R.id.time_value))
        assertEquals("Every day, when plugged in · 8 h 38", vue.texte(R.id.plan_sub))

        val suite = vue.findViewById<ViewGroup>(R.id.plan_keep); val marche = vue.findViewById<ViewGroup>(R.id.plan_on)
        suite.getChildAt(1).performClick(); assertEquals("up to the charge limit", vue.texte(R.id.plan_keep_sub))
        assertTrue("rien n'est parti", recues.isEmpty())
        vue.findViewById<View>(R.id.plan_ok).performClick()
        assertEquals(listOf(ChargeSchedule(true, true, 22 * 60 + 37, 7 * 60 + 15)), recues)
        assertFalse(f.ouverte); assertEquals(View.GONE, vue.findViewById<View>(R.id.plan_backdrop).visibility)

        // Annulée, inchangée, ou coupée avant comme après : rien.
        f.ouvrir(nuit); debut.performClick(); plus(debut).performClick(); vue.findViewById<View>(R.id.plan_cancel).performClick()
        f.ouvrir(nuit); assertEquals("le brouillon annulé est oublié", "22:38", debut.texte(R.id.time_value)); vue.findViewById<View>(R.id.plan_ok).performClick()
        f.ouvrir(nuit.copy(on = false)); debut.performClick(); plus(debut).performClick()
        assertTrue("toucher une heure la remet en marche", marche.getChildAt(1).isSelected)
        marche.getChildAt(0).performClick(); vue.findViewById<View>(R.id.plan_ok).performClick()
        assertEquals(1, recues.size)
        // Coupée pour de bon.
        f.ouvrir(nuit.copy(keepGoing = true)); marche.getChildAt(0).performClick(); vue.findViewById<View>(R.id.plan_ok).performClick()
        assertEquals(ChargeSchedule.OFF, recues.last().control)
    }

    // ── Sur une fausse voiture ───────────────────────────────────────────────

    private fun champ(v: Any?) = MG4Hardware::class.java.getDeclaredField("sCarPropertyManager").apply { isAccessible = true }.set(null, v)
    private fun reglage(oui: Boolean) = app.getSharedPreferences("mg4_settings", 0).edit().putBoolean("charge_popup_enabled", oui).commit()

    @After fun ranger() {
        reglage(false)
        ChargePopupOverlay.fermer("fin du test")
        ChargeMonitor.refresh(app)
        attendre { ChargeMonitor.etat == null && !ChargePopupOverlay.isShowing() }
        champ(null)
        TimeZone.setDefault(fuseau)
    }

    private fun attendre(vrai: () -> Boolean) {
        val fin = System.nanoTime() + 5_000_000_000L
        while (!vrai() && System.nanoTime() < fin) { Thread.sleep(10); shadowOf(Looper.getMainLooper()).idle() }
        assertTrue("attendu : ${ChargeMonitor.etat}", vrai())
    }

    private fun voiture(statut: Int) = V2lPopupTest.Voiture().apply {
        int += mapOf(0x2140f409 to statut, 0x2140f43e to if (statut == 0) 0 else 2, 0x2140f43f to 0, 0x2140f40c to 5, 0x2140f412 to 2, 0x2140f413 to 1,
            0x2140f40d to 1, 0x2140f40e to 22, 0x2140f40f to 38, 0x2140f410 to 6, 0x2140f411 to 0)
    }

    /** Un relevé de plus, et le temps qu'il passe : la programmation n'est relue que toutes les 5 s. */
    private fun relever() { shadowOf(Looper.getMainLooper()).idle(); SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + 6_000); ChargeMonitor.accelerer() }

    @Test
    fun `branchee avant l'heure - le pop-up s'ouvre, se regle, puis la charge commence`() {
        val car = voiture(0)
        champ(car)
        reglage(true)
        ChargeMonitor.refresh(app)
        Thread.sleep(200); shadowOf(Looper.getMainLooper()).idle()
        assertFalse("débranchée : rien", ChargePopupOverlay.isShowing())

        car.int[0x2140f43e] = 2; car.int[0x2140f409] = 9
        relever()
        attendre { ChargePopupOverlay.isShowing() && ChargeMonitor.etat?.attente == true }
        assertEquals(nuit, ChargeMonitor.etat!!.programme)
        assertTrue(car.ecrits.isEmpty())

        ChargeMonitor.demanderProgrammation(ChargeSchedule(true, true, 23 * 60 + 5, 7 * 60))
        attendre { car.ecrits.size == 5 }
        assertEquals("les heures, puis l'interrupteur", listOf(0x2140f40e to 23, 0x2140f40f to 5, 0x2140f410 to 7, 0x2140f411 to 0, 0x2140f40d to 3), car.ecrits.toList())
        relever()
        attendre { ChargeMonitor.etat?.let { !it.programmeEnAttente && it.programme?.start == 23 * 60 + 5 } == true }

        car.int[0x2140f409] = 1; car.int[0x2140f412] = 1
        relever()
        attendre { ChargeMonitor.etat?.enCharge == true }
        assertFalse(ChargeMonitor.etat!!.attente)

        // Coupée : l'interrupteur seul.
        ChargeMonitor.demanderProgrammation(ChargeSchedule(false, false, 23 * 60 + 5, 7 * 60))
        attendre { car.ecrits.size == 6 }
        assertEquals(0x2140f40d to 2, car.ecrits.last())
    }

    @Test
    fun `deja branchee au reveil - le pop-up ne s'ouvre pas tout seul`() {
        champ(voiture(9))
        reglage(true)
        ChargeMonitor.refresh(app)
        Thread.sleep(300); relever(); Thread.sleep(300); shadowOf(Looper.getMainLooper()).idle()
        assertFalse(ChargePopupOverlay.isShowing())
        // Ouvert à la demande, il dit l'attente.
        ChargePopupOverlay.toggle(app)
        attendre { ChargePopupOverlay.isShowing() && ChargeMonitor.etat?.attente == true }
    }

    /** Demande du 2026-12-29 : « connexion en cours », puis « branchée, ne charge pas », sans rien de programmé. */
    @Test
    fun `branchee sans charge ni programmation - le pop-up s'ouvre, et ne revient pas une fois ferme`() {
        val car = voiture(0).apply { int[0x2140f40d] = 2 }
        champ(car)
        reglage(true)
        ChargeMonitor.refresh(app)
        Thread.sleep(200); shadowOf(Looper.getMainLooper()).idle()
        assertFalse("débranchée : rien", ChargePopupOverlay.isShowing())

        // Le statut seul : les signaux de prise sont encore à zéro.
        car.int[0x2140f409] = 5
        relever()
        attendre { ChargePopupOverlay.isShowing() && ChargeMonitor.etat?.connexion == true }
        assertEquals(true, ChargeMonitor.etat!!.branchee)
        car.int[0x2140f409] = 7
        relever()
        attendre { ChargeMonitor.etat?.connexion == false }
        assertTrue(ChargePopupOverlay.isShowing())
        assertFalse("rien de programmé", ChargeMonitor.etat!!.attente)

        ChargePopupOverlay.fermer("fermé à la main")
        attendre { !ChargePopupOverlay.isShowing() }
        relever(); Thread.sleep(200); shadowOf(Looper.getMainLooper()).idle()
        assertFalse("toujours branchée : il ne revient pas", ChargePopupOverlay.isShowing())
        car.int[0x2140f409] = 1
        relever()
        attendre { ChargeMonitor.etat?.enCharge == true }
        Thread.sleep(100); shadowOf(Looper.getMainLooper()).idle()
        assertFalse("la charge démarre juste après : pas une deuxième fois", ChargePopupOverlay.isShowing())

        // Débranchée, puis branchée de nouveau : il revient, sans la charge d'avant.
        car.int[0x2140f409] = 0
        relever(); Thread.sleep(200)
        car.int[0x2140f409] = 7
        relever()
        attendre { ChargePopupOverlay.isShowing() && ChargeMonitor.etat?.branchee == true }
        assertTrue("la charge du branchement d'avant n'est plus montrée", ChargeMonitor.etat!!.sansCharge)
    }

    // ── Captures ─────────────────────────────────────────────────────────────

    @Test
    fun `captures en anglais`() {
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        format24(false)
        fun capture(fichier: String, e: ChargeMonitor.Etat, fenetre: ChargeSchedule? = null, puis: (View) -> Unit = {}) {
            val (vue, vues) = preparer(contexte("en"), e)
            fenetre?.let { vues.fenetreProgramme.ouvrir(it) }
            puis(vue)
            poser(vue)
            val b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888)
            Canvas(b).apply { drawColor(app.getColor(R.color.dash_bg)); vue.draw(this) }
            File(dossier, "$fichier.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        capture("schedule_1_off", attente(nuit.copy(on = false)))
        capture("schedule_2_window", attente(), nuit)
        capture("schedule_3_window_minutes", attente(), nuit) { it.findViewById<View>(R.id.plan_start).performClick() }
        capture("schedule_4_window_keep_charging", attente(), nuit.copy(keepGoing = true))
        capture("schedule_5_window_off", attente(nuit.copy(on = false)), nuit.copy(on = false))
        capture("schedule_6_waiting", attente())
        capture("schedule_7_charging", charge())
        capture("schedule_8_stops_before_limit", charge(nuit.copy(end = 75)))
    }
}
