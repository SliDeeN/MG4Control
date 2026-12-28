package com.mg4.control.ui

import android.content.Context
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.model.CampingConfig
import com.mg4.control.model.ClimateSnapshot
import com.mg4.control.model.DashcamEventSide
import com.mg4.control.model.PreClimateMode
import com.mg4.control.model.PreClimatePlan
import com.mg4.control.model.PreClimateRequest
import com.mg4.control.service.DashcamRemote
import com.mg4.control.service.PreClimate
import com.mg4.control.ui.widget.KeeperEventIconView
import com.mg4.control.util.LocaleHelper
import com.mg4.control.util.TextSize
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Événements de l'application caméra sur l'écran du Garde-voiture (2026-12-03, variante B) : la pastille
 * sous le message, le compteur sous l'état, et rien de coupé dans les dix langues et les trois tailles.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeeperEventScreenTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private fun champ(o: Any, nom: String) = o.javaClass.getDeclaredField(nom).apply { isAccessible = true }

    @Before
    fun preparer() {
        ctx.getSharedPreferences("mg4_settings", 0).edit().putString("theme_mode", "dark").commit()
        seance("r1")
    }

    @After
    fun rendre() {
        champ(PreClimate, "etat").set(null, null)
        champ(DashcamRemote, "actif").setBoolean(DashcamRemote, false)
        (champ(DashcamRemote, "evenements").get(DashcamRemote) as com.mg4.control.model.DashcamEventBoard).reset()
        TextSize.set(ctx, TextSize.STANDARD)
        LocaleHelper.setLanguage(ctx, "fr")
    }

    /** Une séance pilotée en cours, de requête [id]. */
    private fun seance(id: String) {
        champ(DashcamRemote, "actif").setBoolean(DashcamRemote, true)
        champ(DashcamRemote, "requete").set(DashcamRemote, id)
    }

    private fun evenement(type: String, side: String = "unknown", level: String = "medium", distance: Float = -1f,
                          request: String = "r1", id: String = "$type-$side") {
        val m = mapOf<String, Any>("protocol" to 1, "event_id" to id, "type" to type, "side" to side, "level" to level,
            "distance_m" to distance, "elapsed_ms" to SystemClock.elapsedRealtime(), "full_rate_s" to 30, "request_id" to request)
        DashcamRemote.recevoirEvenement(m::get, SystemClock.elapsedRealtime(), System.currentTimeMillis(), 22 * 60 + 14)
    }

    private fun demande(surv: Boolean = true, camp: CampingConfig? = null) =
        PreClimateRequest(PreClimateMode.NOW, 120, 450, 15, 3, 10, 22, 4, false, surv, camp)

    private fun etat(r: PreClimateRequest): PreClimate.Etat {
        val maintenant = SystemClock.elapsedRealtime()
        val depart = maintenant - 12 * 60_000
        val cycles = PreClimatePlan.cycles(r, depart, 400.0)
        return PreClimate.Etat(PreClimate.Phase.ACTIVE, r, depart, 400.0, depart, cycles, listOf(450 to 465),
            PreClimatePlan.step(cycles, depart, maintenant), PreClimate.LockState.LOCKED, 78f, 80f, 12f, 30,
            ClimateSnapshot(true, 21, 3, false, true, 0, 1), powerW = 40, temperatureRange = 16..30)
    }

    private fun <T> ouvrir(r: PreClimateRequest = demande(), voir: (PreClimateActivity, ViewGroup) -> T): T {
        champ(PreClimate, "etat").set(null, etat(r))
        val c = Robolectric.buildActivity(PreClimateActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idle()
        val racine = c.get().findViewById<ViewGroup>(R.id.preclim_screen)
        racine.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        racine.layout(0, 0, 1920, 720)
        return try { voir(c.get(), racine) } finally { c.pause().stop().destroy() }
    }

    private fun pastille(r: ViewGroup) = r.findViewById<View>(R.id.keeper_event)
    private fun texte(r: ViewGroup) = r.findViewById<TextView>(R.id.keeper_event_text).text.toString()
    private fun compteur(r: ViewGroup) = r.findViewById<TextView>(R.id.keeper_event_count)
    private fun icone(r: ViewGroup) = r.findViewById<KeeperEventIconView>(R.id.keeper_event_icon)

    @Test
    fun `sans evenement, ni pastille ni compteur`() = ouvrir { _, r ->
        assertEquals(View.GONE, pastille(r).visibility)
        assertEquals(View.GONE, compteur(r).visibility)
    }

    @Test
    fun `une personne a gauche - pastille, mini voiture et compteur`() {
        evenement("person", "left", distance = 2.3f)
        ouvrir { _, r ->
            assertEquals(View.VISIBLE, pastille(r).visibility)
            assertEquals("Personne · côté gauche · ~2 m · 22:14", texte(r))
            assertEquals(DashcamEventSide.LEFT, icone(r).cote)
            assertTrue("le côté respire pendant la vidéo pleine cadence", icone(r).pulse)
            assertEquals("1 événement depuis le départ", compteur(r).text.toString())
        }
    }

    @Test
    fun `le compteur suit, la pastille montre le dernier`() {
        evenement("person", "left")
        evenement("vehicle", "rear", distance = 5f)
        evenement("movement", "front", level = "medium")
        ouvrir { _, r ->
            assertEquals("Mouvement · avant · 22:14", texte(r))
            assertEquals("3 événements depuis le départ", compteur(r).text.toString())
        }
    }

    @Test
    fun `un evenement d'une autre requete ou d'une autre application est ignore`() {
        evenement("impact", request = "intrus")
        evenement("person", "left", request = "")
        ouvrir { _, r -> assertEquals(View.GONE, pastille(r).visibility) }
    }

    @Test
    fun `le choc dit sa force et fait clignoter le cadre rouge`() {
        evenement("impact", level = "high")
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
        ouvrir { _, r ->
            assertEquals("Choc · fort · 22:14", texte(r))
            assertEquals(DashcamEventSide.UNKNOWN, icone(r).cote)
            val cadre = r.findViewById<View>(R.id.keeper_red_frame)
            // Les animations avancent image par image (comme KeeperButtonsFadeTest).
            repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20)) }
            assertTrue("clignotement lancé (alpha ${cadre.alpha})", cadre.alpha < 1f)
        }
    }

    @Test
    fun `camping qui filme - la pastille aussi, sans enregistrement rien`() {
        evenement("person", "right")
        ouvrir(demande(surv = false, camp = CampingConfig(msgCamera = true))) { _, r ->
            assertEquals(View.VISIBLE, pastille(r).visibility)
            assertEquals("Personne · côté droit · 22:14", texte(r))
        }
        champ(DashcamRemote, "actif").setBoolean(DashcamRemote, false)
        ouvrir(demande(surv = false, camp = CampingConfig(msgCamera = true))) { _, r ->
            assertEquals(View.GONE, pastille(r).visibility)
            assertEquals(View.GONE, compteur(r).visibility)
        }
    }

    @Test
    fun `la pre-climatisation n'en montre jamais`() {
        evenement("person", "left")
        ouvrir(demande(surv = false)) { _, r -> assertEquals(View.GONE, pastille(r).visibility) }
    }

    private fun rect(v: View, racine: ViewGroup) = Rect(0, 0, v.width, v.height).also { racine.offsetDescendantRectToMyCoords(v, it) }

    @Test
    fun `rien n'est coupe ni ne chevauche, dans toutes les langues et tailles`() {
        val ecrans = listOf(demande(), demande(surv = false, camp = CampingConfig(msgCamera = true, msgEcall = true)))
        for (langue in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs")) for (taille in TextSize.entries) for (r0 in ecrans) {
            LocaleHelper.setLanguage(ctx, langue)
            TextSize.set(ctx, taille)
            (champ(DashcamRemote, "evenements").get(DashcamRemote) as com.mg4.control.model.DashcamEventBoard).reset()
            evenement("vehicle", "right", distance = 12f, id = "a")
            evenement("vehicle", "right", distance = 12f, id = "b")
            ouvrir(r0) { _, r ->
                val nom = "$langue ${taille.key} ${if (r0.camping != null) "camping" else "surveillance"}"
                val t = r.findViewById<TextView>(R.id.keeper_event_text)
                val l = t.layout
                assertTrue("$nom : pastille coupée « ${t.text} »", l != null && (0 until l.lineCount).all { l.getEllipsisCount(it) == 0 })
                val bas = listOf(R.id.keeper_rec, R.id.keeper_lock, R.id.keeper_threshold, R.id.keeper_unlock)
                    .map { r.findViewById<View>(it) }.filter { it.isShown }.minOf { rect(it, r).top }
                val c = compteur(r)
                assertTrue("$nom : compteur affiché", c.isShown)
                assertTrue("$nom : le compteur (${rect(c, r).bottom}) touche le bas de l'écran ($bas)", rect(c, r).bottom <= bas)
                val titre = rect(r.findViewById(R.id.keeper_title), r)
                assertTrue("$nom : le titre (${titre.top}) sort par le haut", titre.top >= rect(r.findViewById(R.id.keeper_mode), r).bottom)
                assertTrue("$nom : la pastille déborde de la colonne de texte",
                    rect(pastille(r), r).right <= rect(r.findViewById<View>(R.id.keeper_message).parent as View, r).right)
            }
        }
    }

    /** Capture pour comparer à la maquette : `CAPTURE_DIR=… gradlew test…`. */
    @Test
    fun `capture when asked`() {
        val dossier = java.io.File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        for ((nom, ajout) in listOf<Pair<String, () -> Unit>>(
            "personne" to { evenement("person", "left", distance = 2.3f) },
            "vehicule" to { evenement("vehicle", "rear", distance = 5f) },
            "choc" to { evenement("impact", level = "high") },
            "alerte_personne" to { evenement("person", "left", distance = 1f) },
        )) {
            (champ(DashcamRemote, "evenements").get(DashcamRemote) as com.mg4.control.model.DashcamEventBoard).reset()
            evenement("movement", "front", id = "avant1")
            evenement("movement", "front", id = "avant2")
            ajout()
            ouvrir { _, r ->
                val b = android.graphics.Bitmap.createBitmap(1920, 720, android.graphics.Bitmap.Config.ARGB_8888)
                r.draw(android.graphics.Canvas(b))
                java.io.File(dossier, "surv_event_$nom.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    // ── Alerte dissuasive (2026-12-03, variante B) ───────────────────────────

    private fun alerte(r: ViewGroup) = r.findViewById<View>(R.id.keeper_alert)

    @Test
    fun `une personne tout pres - l'ecran passe en alerte, a pleine luminosite`() {
        evenement("person", "left", distance = 1f)
        ouvrir { a, r ->
            assertEquals(View.VISIBLE, alerte(r).visibility)
            assertEquals("ENREGISTREMENT VIDÉO EN COURS", r.findViewById<TextView>(R.id.keeper_alert_title).text.toString())
            assertEquals("Veuillez vous éloigner du véhicule", r.findViewById<TextView>(R.id.keeper_alert_sub).text.toString())
            assertEquals("Personne · côté gauche · ~1 m · 22:14", r.findViewById<TextView>(R.id.keeper_alert_event).text.toString())
            assertEquals("Retour à l'écran normal dans 30 s", r.findViewById<TextView>(R.id.keeper_alert_back).text.toString())
            assertEquals(1f, a.window.attributes.screenBrightness, 0.001f)
            assertEquals(View.GONE, r.findViewById<View>(R.id.preclim_dim).visibility)
        }
    }

    @Test
    fun `un toucher ferme l'alerte, sans rien declencher d'autre`() {
        evenement("impact", level = "high")
        ouvrir { a, r ->
            assertEquals(View.VISIBLE, alerte(r).visibility)
            val stop = r.findViewById<View>(R.id.keeper_stop)
            val p = IntArray(2).also { stop.getLocationInWindow(it) }
            val t = SystemClock.uptimeMillis()
            for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                val m = android.view.MotionEvent.obtain(t, t, action, p[0] + 5f, p[1] + 5f, 0)
                a.dispatchTouchEvent(m)
                m.recycle()
            }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(View.GONE, alerte(r).visibility)
            assertEquals("aucune confirmation d'arrêt", null, org.robolectric.shadows.ShadowDialog.getLatestDialog())
            assertTrue(a.window.attributes.screenBrightness < 1f)
        }
    }

    @Test
    fun `pas d'alerte pour un vehicule, une personne loin, en camping, ou reglage coupe`() {
        evenement("vehicle", "rear", distance = 1f)
        evenement("person", "right", distance = 6f, level = "high")
        ouvrir { _, r -> assertEquals(View.GONE, alerte(r).visibility) }
        evenement("person", "left", distance = 1f, id = "pres")
        ouvrir(demande(surv = false, camp = CampingConfig(msgCamera = true))) { _, r -> assertEquals(View.GONE, alerte(r).visibility) }
        com.mg4.control.util.PreClimateSettings.setDeterrentAlert(ctx, false)
        try {
            ouvrir { _, r -> assertEquals(View.GONE, alerte(r).visibility) }
        } finally {
            com.mg4.control.util.PreClimateSettings.setDeterrentAlert(ctx, true)
        }
    }

    @Test
    fun `l'alerte tient dans toutes les langues et tailles`() {
        for (langue in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs")) for (taille in TextSize.entries) {
            LocaleHelper.setLanguage(ctx, langue)
            TextSize.set(ctx, taille)
            (champ(DashcamRemote, "evenements").get(DashcamRemote) as com.mg4.control.model.DashcamEventBoard).reset()
            evenement("person", "right", distance = 1.6f, id = "p$langue${taille.key}")
            ouvrir { _, r ->
                for (id in listOf(R.id.keeper_alert_title, R.id.keeper_alert_sub, R.id.keeper_alert_event, R.id.keeper_alert_back)) {
                    val t = r.findViewById<TextView>(id)
                    val l = t.layout
                    assertTrue("$langue ${taille.key} : « ${t.text} » coupé",
                        l != null && (0 until l.lineCount).all { l.getEllipsisCount(it) == 0 } && l.height <= t.height)
                    assertTrue("$langue ${taille.key} : « ${t.text} » sort de l'écran", rect(t, r).right <= 1920 && rect(t, r).left >= 0)
                }
            }
        }
    }
}
