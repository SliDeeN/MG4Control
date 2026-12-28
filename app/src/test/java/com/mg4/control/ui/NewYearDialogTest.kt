package com.mg4.control.ui

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.ui.widget.FireworksView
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.Duration
import java.time.LocalDate

/** La fenêtre de bonne année : une seule fois, à l'arrêt, et jamais par-dessus une autre. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class NewYearDialogTest {

    class Ecran : AppCompatActivity() {
        override fun onCreate(b: android.os.Bundle?) { setTheme(R.style.Theme_MG4Control); super.onCreate(b) }
        override fun onResume() { super.onResume(); NewYearDialog.offer(this) }
    }

    private val today = NewYearDialog.today
    private val readSpeed = NewYearDialog.readSpeed
    @Volatile private var kmh: Float? = 0f
    @Volatile private var lectures = 0
    private lateinit var ecran: ActivityController<Ecran>

    @Before fun preparer() {
        NewYearDialog.today = { LocalDate.of(2027, 1, 1) }
        NewYearDialog.readSpeed = { lectures++; kmh }
    }

    @After fun ranger() {
        if (::ecran.isInitialized) runCatching { ecran.pause().stop().destroy() }
        shadowOf(Looper.getMainLooper()).idle()
        NewYearDialog.today = today
        NewYearDialog.readSpeed = readSpeed
    }

    private fun ouvrir() { ecran = Robolectric.buildActivity(Ecran::class.java).setup().windowFocusChanged(true) }
    private val vues get() = ecran.get().getSharedPreferences("mg4_settings", Context.MODE_PRIVATE).getInt(NewYearDialog.KEY_SEEN, 0)

    /** Le temps passe ; les lectures de vitesse, sur un autre fil, ont le temps de répondre. */
    private fun passer(ms: Long) {
        var reste = ms
        while (reste > 0) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(minOf(250, reste)))
            reste -= 250
            Thread.sleep(4)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun spectacle(): FireworksView {
        fun chercher(v: View): FireworksView? = v as? FireworksView
            ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { chercher(g.getChildAt(it)) } }
        return chercher(ShadowDialog.getLatestDialog().window!!.decorView)!!
    }

    private fun toucher() {
        spectacle().performClick()
        passer(800)
    }

    @Test
    fun `a l arret en janvier, un toucher la ferme et elle ne revient plus`() {
        ouvrir(); passer(1_000)
        assertTrue(NewYearDialog.isShown)
        toucher()
        assertFalse(NewYearDialog.isShown)
        assertEquals(2027, vues)
        ecran.pause().resume(); passer(1_500)
        assertFalse(NewYearDialog.isShown)
    }

    @Test
    fun `en janvier 2028, l edition 2028, une seule fois, meme si 2027 a ete vue`() {
        NewYearDialog.today = { LocalDate.of(2028, 1, 3) }
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("mg4_settings", Context.MODE_PRIVATE)
            .edit().putInt(NewYearDialog.KEY_SEEN, 2027).commit()
        ouvrir(); passer(1_000)
        assertTrue(NewYearDialog.isShown)
        assertEquals(2028, spectacle().show.year)
        assertTrue(spectacle().contentDescription.toString(), "2028" in spectacle().contentDescription)
        toucher()
        assertEquals(2028, vues)
        ecran.pause().resume(); passer(1_500)
        assertFalse(NewYearDialog.isShown)
    }

    @Test
    fun `en janvier 2027, toujours l edition 2027`() {
        ouvrir(); passer(1_000)
        assertEquals(2027, spectacle().show.year)
        assertTrue("2027" in spectacle().contentDescription)
    }

    @Test
    fun `en decembre, rien, et la vitesse n est meme pas lue`() {
        NewYearDialog.today = { LocalDate.of(2026, 12, 31) }
        ouvrir(); passer(2_000)
        assertFalse(NewYearDialog.isShown)
        assertEquals(0, lectures)
    }

    @Test
    fun `en roulant, remise a la prochaine ouverture`() {
        kmh = 50f
        ouvrir(); passer(2_000)
        assertFalse(NewYearDialog.isShown)
        assertEquals(0, vues)
        kmh = 0f
        ecran.pause().resume(); passer(1_000)
        assertTrue(NewYearDialog.isShown)
    }

    @Test
    fun `liaison avec la voiture pas encore prete - la vitesse est relue`() {
        kmh = null
        ouvrir(); passer(1_200)
        assertFalse(NewYearDialog.isShown)
        kmh = 0f
        passer(1_000)
        assertTrue(NewYearDialog.isShown)
    }

    @Test
    fun `la voiture part tout de suite - fermee, et reproposee`() {
        ouvrir(); passer(1_000)
        assertTrue(NewYearDialog.isShown)
        kmh = 12f
        passer(2_000)
        assertFalse(NewYearDialog.isShown)
        assertEquals(0, vues)
    }

    @Test
    fun `se ferme seule au bout de vingt secondes`() {
        ouvrir(); passer(1_000)
        passer(17_000)
        assertTrue(NewYearDialog.isShown)
        passer(4_000)
        assertFalse(NewYearDialog.isShown)
        assertEquals(2027, vues)
    }

    @Test
    fun `application quittee - fermee avec elle`() {
        ouvrir(); passer(1_000)
        ecran.pause().stop(); passer(300)
        assertFalse(NewYearDialog.isShown)
        assertEquals("vue moins de quatre secondes", 0, vues)
    }

    @Test
    fun `une autre fenetre passe avant`() {
        ouvrir()
        shadowOf(Looper.getMainLooper()).idle()
        ecran.windowFocusChanged(false); passer(1_500)
        assertFalse(NewYearDialog.isShown)
        assertEquals(0, vues)
    }

    @Test
    fun `l essai du diagnostic marche hors janvier et ne compte pas`() {
        NewYearDialog.today = { LocalDate.of(2026, 12, 26) }
        ouvrir(); passer(500)
        NewYearDialog.show(ecran.get(), trial = true); passer(1_000)
        assertEquals("l'essai montre la dernière", 2028, spectacle().show.year)
        // Le décor se prépare sur son fil, en temps réel ; puis les images défilent.
        val limite = System.nanoTime() + 5_000_000_000L
        while (spectacle().budget.frames < 5 && System.nanoTime() < limite) { Thread.sleep(20); passer(250) }
        assertTrue("images dessinées : ${spectacle().budget.frames}", spectacle().budget.frames >= 5)
        assertTrue(NewYearDialog.isShown)
        toucher()
        assertFalse(NewYearDialog.isShown)
        assertEquals(0, vues)
    }
}
