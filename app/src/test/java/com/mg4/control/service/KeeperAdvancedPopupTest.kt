package com.mg4.control.service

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
import com.mg4.control.model.KeeperMode
import com.mg4.control.util.PreClimateSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Refonte du Garde-voiture, point 2 (2026-12-09) : « Avancés » par mode et roue dentée dans la fenêtre de lancement. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
class KeeperAdvancedPopupTest {

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val prefs get() = ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE)

    @Before fun vider() { prefs.edit().clear().commit() }

    @After fun fermer() {
        PreClimatePopupOverlay.fermer("fin du test")
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun ouvrir(): View {
        val m = PreClimatePopupOverlay::class.java.getDeclaredMethod("ouvrir", Context::class.java,
            com.mg4.control.hardware.MG4Hardware.ClimateState::class.java)
        m.isAccessible = true
        m.invoke(PreClimatePopupOverlay, ctx, null)
        shadowOf(Looper.getMainLooper()).idle()
        val f = PreClimatePopupOverlay::class.java.getDeclaredField("vue").apply { isAccessible = true }
        return f.get(PreClimatePopupOverlay) as View
    }

    private fun capturer(v: View, nom: String) {
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        fun png(vue: View, l: Int, h: Int, fichier: String) {
            val b = Bitmap.createBitmap(l, h, Bitmap.Config.ARGB_8888)
            b.eraseColor(0xFF101214.toInt())
            vue.draw(Canvas(b))
            File(dossier, fichier).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // La carte telle qu'elle est posée (440 dp de haut, le milieu défile)…
        val carte = (v as ViewGroup).getChildAt(0)
        png(carte, carte.width, carte.height, nom)
        // … puis tout le milieu déroulé, pour voir chaque ligne.
        val milieu = v.findViewById<ScrollView>(R.id.preclim_scroll).getChildAt(0)
        milieu.measure(View.MeasureSpec.makeMeasureSpec(milieu.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        milieu.layout(0, 0, milieu.width, milieu.measuredHeight)
        png(milieu, milieu.width, milieu.measuredHeight, nom.replace(".png", "_tout.png"))
        mesurer(v)
    }

    private fun mesurer(v: View) {
        v.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1920, 720)
    }

    private fun lignes(g: LinearLayout) = (0 until g.childCount).map { g.getChildAt(it) }

    @Test
    fun `pré-climatisation - Avancés coupé comme avant, coché ajoute délai, batterie, écran et la clim`() {
        val v = ouvrir()
        mesurer(v)
        assertEquals(View.GONE, v.findViewById<View>(R.id.preclim_adv_prog).visibility)
        assertEquals(View.GONE, v.findViewById<View>(R.id.preclim_adv_clim).visibility)
        capturer(v, "keeper_adv_preclim_simple.png")
        v.findViewById<TextView>(R.id.preclim_advanced).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        mesurer(v)
        val prog = v.findViewById<LinearLayout>(R.id.preclim_adv_prog)
        assertEquals(View.VISIBLE, prog.visibility)
        assertEquals(3, lignes(prog).size)
        assertEquals(View.VISIBLE, v.findViewById<View>(R.id.preclim_adv_clim).visibility)
        assertTrue(PreClimateSettings.keeper(ctx, KeeperMode.WARM).advanced)
        // + du délai : enregistré pour la pré-climatisation seulement.
        val avant = PreClimateSettings.keeper(ctx, KeeperMode.WARM).delayS
        lignes(prog)[0].findViewById<View>(R.id.stepper_plus).performClick()
        assertTrue(PreClimateSettings.keeper(ctx, KeeperMode.WARM).delayS > avant)
        assertEquals(avant, PreClimateSettings.keeper(ctx, KeeperMode.DOG).delayS)
        capturer(v, "keeper_adv_preclim.png")
    }

    @Test
    fun `mode chien et surveillance - leurs lignes Avancés`() {
        prefs.edit().putBoolean("preclim_dog", true).putBoolean("keeper_dog_advanced", true).commit()
        var v = ouvrir()
        mesurer(v)
        assertEquals(2, lignes(v.findViewById(R.id.preclim_adv_prog)).size)
        assertEquals(View.VISIBLE, v.findViewById<View>(R.id.preclim_adv_clim).visibility)
        capturer(v, "keeper_adv_dog.png")
        PreClimatePopupOverlay.fermer("suite")
        shadowOf(Looper.getMainLooper()).idle()

        prefs.edit().putBoolean("preclim_dog", false).putBoolean("preclim_surveillance", true).putBoolean("keeper_watch_advanced", true).commit()
        v = ouvrir()
        mesurer(v)
        assertEquals(3, lignes(v.findViewById(R.id.preclim_adv_prog)).size)
        assertEquals(View.GONE, v.findViewById<View>(R.id.preclim_adv_clim).visibility)
        val surv = v.findViewById<LinearLayout>(R.id.preclim_adv_surv)
        assertEquals(View.VISIBLE, surv.visibility)
        // Sans appli caméra pilotable : l'alerte dissuasive seule.
        assertEquals(1, lignes(surv).size)
        capturer(v, "keeper_adv_surv.png")
    }

    @Test
    fun `camping - Avancés montre le message, le sens de l'air, les options et la recirculation`() {
        val v = ouvrir()
        v.findViewById<View>(R.id.preclim_camp_toggle).performClick()
        v.findViewById<View>(R.id.preclim_camp_warn_ok).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        mesurer(v)
        val bloc = v.findViewById<LinearLayout>(R.id.preclim_camping)
        val clim = v.findViewById<LinearLayout>(R.id.preclim_camp_climate)
        val visibles = { (lignes(bloc) + lignes(clim)).count { it.visibility == View.VISIBLE } }
        val simple = visibles()
        capturer(v, "keeper_adv_camp_simple.png")
        v.findViewById<TextView>(R.id.preclim_advanced).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        mesurer(v)
        assertEquals(simple + 4, visibles())
        assertTrue(PreClimateSettings.campingAdvanced(ctx))
        capturer(v, "keeper_adv_camp.png")
    }

    @Test
    fun `roue dentée - la fenêtre se ferme et MG4Control s'ouvre sur la page Garde-voiture`() {
        val v = ouvrir()
        v.findViewById<View>(R.id.preclim_settings).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(PreClimatePopupOverlay::class.java.getDeclaredField("vue").apply { isAccessible = true }.get(PreClimatePopupOverlay))
        val i = shadowOf(ctx as android.app.Application).nextStartedActivity
        assertNotNull(i)
        assertEquals(MainActivity::class.java.name, i.component?.className)
        assertEquals(MainActivity.PAGE_CAR_KEEPER, i.getStringExtra(MainActivity.EXTRA_OPEN_PAGE))
    }
}
