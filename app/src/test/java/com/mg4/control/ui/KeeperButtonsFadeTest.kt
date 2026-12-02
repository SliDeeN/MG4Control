package com.mg4.control.ui

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.model.CampingConfig
import com.mg4.control.model.CampingScreen
import com.mg4.control.model.ClimateSnapshot
import com.mg4.control.model.PreClimateMode
import com.mg4.control.model.PreClimatePlan
import com.mg4.control.model.PreClimateRequest
import com.mg4.control.service.PreClimate
import com.mg4.control.util.LocaleHelper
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
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

/**
 * Écrans du Garde-voiture (2026-11-30, sa demande) : les boutons s'effacent en fondu après 10 s et reviennent, en
 * fondu aussi, quand on touche l'écran. Ce toucher-là ne déclenche rien d'autre.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class KeeperButtonsFadeTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    private fun poser(e: PreClimate.Etat?) =
        PreClimate.javaClass.getDeclaredField("etat").apply { isAccessible = true }.set(PreClimate, e)

    @After
    fun rendre() {
        poser(null)
        ShadowDialog.reset()
    }

    private fun demande(chien: Boolean = true, surv: Boolean = false, camp: CampingConfig? = null, mode: PreClimateMode = PreClimateMode.NOW) =
        PreClimateRequest(mode, 120, 450, 15, 3, 10, 22, 4, chien, surv, camp)

    private fun etat(r: PreClimateRequest, phase: PreClimate.Phase = PreClimate.Phase.ACTIVE): PreClimate.Etat {
        val mn = SystemClock.elapsedRealtime()
        val cycles = PreClimatePlan.cycles(r, mn, 400.0)
        return PreClimate.Etat(phase, r, mn, 400.0, mn + 5_000, cycles, listOf(450 to 465),
            if (phase == PreClimate.Phase.ACTIVE) PreClimatePlan.step(cycles, mn, mn) else null,
            PreClimate.LockState.LOCKED, 78f, 80f, 12f, 30, ClimateSnapshot(true, 21, 3, false, true, 0, 1), temperatureRange = 16..30)
    }

    private inner class Ecran(e: PreClimate.Etat) {
        val c: org.robolectric.android.controller.ActivityController<PreClimateActivity>
        val a: PreClimateActivity get() = c.get()
        val rangee: View get() = a.findViewById(R.id.keeper_buttons)

        init {
            // Les animations avancent image par image, au lieu de sauter à la fin.
            ShadowChoreographer.setPaused(true)
            ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
            LocaleHelper.setLanguage(ctx, "fr")
            TextSize.set(ctx, TextSize.STANDARD)
            poser(e)
            c = Robolectric.buildActivity(PreClimateActivity::class.java).setup()
            shadowOf(Looper.getMainLooper()).idle()
            val v = a.window.decorView
            v.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, 1920, 720)
        }

        /** Par petits pas : d'un seul bond, les animations n'auraient qu'une image. */
        fun avancer(ms: Long) {
            for (i in 0 until ms step 20) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        }

        /** Le temps passe, avec le relevé de chaque seconde. */
        fun passer(ms: Long) {
            var reste = ms
            while (reste > 0) {
                val pas = minOf(1_000L, reste)
                avancer(pas)
                PreClimate.ecouteur?.invoke(PreClimate.etat!!)
                reste -= pas
            }
        }

        fun passage(e: PreClimate.Etat) { poser(e); PreClimate.ecouteur!!.invoke(e) }

        fun toucher(x: Float, y: Float) {
            val t = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val m = MotionEvent.obtain(t, t, action, x, y, 0)
                a.dispatchTouchEvent(m)
                m.recycle()
            }
        }

        fun toucher(id: Int) {
            val v = a.findViewById<View>(id)
            val r = android.graphics.Rect(0, 0, v.width, v.height)
            (a.window.decorView as android.view.ViewGroup).offsetDescendantRectToMyCoords(v, r)
            toucher(r.exactCenterX(), r.exactCenterY())
            // Le clic attend l'image suivante.
            avancer(100)
        }

        val effaces get() = rangee.alpha == 0f && rangee.visibility == View.INVISIBLE
        val visibles get() = rangee.alpha == 1f && rangee.visibility == View.VISIBLE

        fun fermer() = c.pause().stop().destroy()
    }

    private fun avec(e: PreClimate.Etat = etat(demande()), suite: Ecran.() -> Unit) {
        val ecran = Ecran(e)
        try { ecran.suite() } finally { ecran.fermer() }
    }

    @Test
    fun `ils s'effacent apres 10 s, pas avant`() = avec {
        passer(9_000)
        assertTrue(visibles)
        passer(4_000)
        assertTrue(effaces)
    }

    @Test
    fun `ils s'effacent et reviennent en fondu`() = avec {
        passer(9_000)
        val vus = mutableListOf<Float>()
        repeat(60) { passer(50); vus += rangee.alpha }
        val entre = vus.filter { it > 0.02f && it < 0.98f }
        assertTrue("transparences au départ : $entre", entre.size >= 8)
        assertEquals("jamais de retour en arrière", vus.sortedDescending(), vus)
        assertTrue(effaces)
        toucher(960f, 300f)
        vus.clear()
        repeat(12) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(40)); vus += rangee.alpha }
        assertTrue("transparences au retour : $vus", vus.count { it > 0.02f && it < 0.98f } >= 3)
        assertEquals(vus.sorted(), vus)
        assertTrue(visibles)
    }

    @Test
    fun `le toucher qui les ramene ne declenche rien, meme sur Arreter`() = avec {
        passer(13_000)
        assertTrue(effaces)
        toucher(R.id.keeper_stop)
        assertNull("aucune confirmation", ShadowDialog.getLatestDialog())
        toucher(R.id.keeper_hide)
        assertTrue("« Masquer », visible maintenant, agit", a.isFinishing)
    }

    @Test
    fun `pendant le fondu de depart aussi, le premier toucher ne fait que les ramener`() = avec {
        passer(9_000)
        for (i in 1..60) if (rangee.alpha == 1f) passer(50)
        assertTrue("fondu en cours : ${rangee.alpha}", rangee.alpha > 0f && rangee.alpha < 1f)
        toucher(R.id.keeper_stop)
        assertNull(ShadowDialog.getLatestDialog())
        passer(1_000)
        assertTrue(visibles)
        toucher(R.id.keeper_stop)
        assertNotNull("visibles, ils répondent", ShadowDialog.getLatestDialog())
    }

    @Test
    fun `chaque toucher relance les 10 s`() = avec {
        passer(8_000)
        toucher(960f, 300f)
        passer(8_000)
        assertTrue(visibles)
        passer(5_000)
        assertTrue(effaces)
        toucher(960f, 300f)
        passer(8_000)
        assertTrue(visibles)
        passer(5_000)
        assertTrue(effaces)
    }

    @Test
    fun `ils restent tant qu'une fenetre est ouverte, puis 10 s encore`() = avec {
        a.findViewById<View>(R.id.keeper_action).performClick()
        val d = ShadowDialog.getLatestDialog()
        passer(30_000)
        assertTrue(d.isShowing && visibles)
        d.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        passer(8_000)
        assertTrue(visibles)
        passer(5_000)
        assertTrue(effaces)
    }

    @Test
    fun `les 10 s partent de l'ecran du chien, pas du decompte`() {
        val r = demande()
        avec(etat(r, PreClimate.Phase.COUNTDOWN)) {
            passer(60_000)
            passage(etat(r))
            assertTrue(visibles)
            passer(9_000)
            assertTrue(visibles)
            passer(4_000)
            assertTrue(effaces)
        }
    }

    @Test
    fun `le rappel de l'ecran les ramene`() = avec {
        passer(13_000)
        assertTrue(effaces)
        a.eveiller()
        passer(1_000)
        assertTrue(visibles)
    }

    @Test
    fun `seuls les boutons s'effacent`() = avec {
        passer(13_000)
        for (id in listOf(R.id.keeper_title, R.id.keeper_message, R.id.keeper_degrees, R.id.keeper_status, R.id.keeper_lock,
            R.id.keeper_threshold, R.id.keeper_unlock, R.id.keeper_telemetry)) {
            val v = a.findViewById<View>(id)
            assertTrue(v.resources.getResourceEntryName(id), v.isShown && v.alpha == 1f)
        }
        for (id in listOf(R.id.keeper_action, R.id.keeper_hide, R.id.keeper_stop, R.id.keeper_cycles, R.id.keeper_sleep))
            assertEquals(rangee, a.findViewById<View>(id).parent)
    }

    /** Les quatre écrans ; le camping en Plein écran, en Atténué et en Éteint. */
    private fun ecrans() = linkedMapOf(
        "pré-clim" to demande(chien = false),
        "chien" to demande(),
        "surveillance" to demande(chien = false, surv = true),
        "camping plein" to demande(chien = false, camp = CampingConfig(screen = CampingScreen.FULL)),
        "camping atténué" to demande(chien = false, camp = CampingConfig(screen = CampingScreen.DIM)),
        "camping éteint" to demande(chien = false, camp = CampingConfig(screen = CampingScreen.OFF)),
    )

    @Test
    fun `sur tous les ecrans, ils s'effacent et un toucher ne fait que les ramener`() {
        for ((nom, r) in ecrans()) avec(etat(r)) {
            ShadowDialog.reset()
            passer(9_000)
            assertTrue(nom, visibles)
            passer(4_000)
            assertTrue(nom, effaces)
            toucher(R.id.keeper_stop)
            assertNull("$nom : aucune confirmation", ShadowDialog.getLatestDialog())
            passer(1_000)
            assertTrue(nom, visibles)
            assertEquals("$nom : écran rallumé", View.GONE, a.findViewById<View>(R.id.preclim_dim).visibility)
            toucher(R.id.keeper_stop)
            assertNotNull("$nom : visibles, ils répondent", ShadowDialog.getLatestDialog())
        }
    }

    @Test
    fun `sur tous les ecrans, les 10 s partent de l'ecran et non du decompte`() {
        for ((nom, r) in ecrans()) avec(etat(r, PreClimate.Phase.COUNTDOWN)) {
            passer(60_000)
            passage(etat(r))
            assertTrue(nom, visibles)
            passer(9_000)
            assertTrue(nom, visibles)
            passer(4_000)
            assertTrue(nom, effaces)
        }
    }

    @Test
    fun `camping, l'ecran eteint a la main ne laisse passer aucun toucher vers un bouton`() =
        avec(etat(ecrans().getValue("camping plein"))) {
            passer(2_000)
            toucher(R.id.keeper_sleep)
            val voile = a.findViewById<View>(R.id.preclim_dim)
            assertEquals("noir", View.VISIBLE, voile.visibility)
            // Les boutons sont encore là, sous le noir.
            toucher(R.id.keeper_stop)
            assertNull(ShadowDialog.getLatestDialog())
            assertEquals("rallumé", View.GONE, voile.visibility)
            assertFalse(a.isFinishing)
            toucher(R.id.keeper_stop)
            assertNotNull(ShadowDialog.getLatestDialog())
        }

    @Test
    fun `l'attenuation de l'ecran garde son propre depart`() =
        avec(etat(ecrans().getValue("camping atténué"), PreClimate.Phase.COUNTDOWN)) {
            passer(60_000)
            passage(etat(ecrans().getValue("camping atténué")))
            assertEquals("atténué dès le début, comme avant", View.VISIBLE, a.findViewById<View>(R.id.preclim_dim).visibility)
        }
}
