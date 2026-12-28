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

    /** Le panneau (gauche ou droite) qui porte [v]. */
    private fun colonne(racine: View, v: View): String {
        var p: View? = v
        while (p != null) {
            if (p === racine.findViewById<View>(R.id.preclim_modes).parent) return "gauche"
            if (p === racine.findViewById<View>(R.id.preclim_clim_caption).parent) return "droite"
            p = p.parent as? View
        }
        return "nulle part"
    }

    private fun etape(v: View) { shadowOf(Looper.getMainLooper()).idle(); mesurer(v) }

    @Test
    fun `surveillance en Avancés - la surveillance à gauche, la clim au choix à droite`() {
        prefs.edit().putBoolean("preclim_surveillance", true).commit()
        val v = ouvrir()
        mesurer(v)
        fun vue(id: Int) = v.findViewById<View>(id)
        // Simple : comme avant, tout à droite, clim coupée, pas de choix.
        assertEquals("droite", colonne(v, vue(R.id.preclim_surv_cam_banner)))
        assertTrue(!vue(R.id.preclim_surv_power).isShown)
        assertTrue(vue(R.id.preclim_surv_off_title).isShown)
        assertTrue(!vue(R.id.preclim_row_temp).isShown)
        capturer(v, "surv_clim_simple.png")

        vue(R.id.preclim_advanced).performClick(); etape(v)
        assertEquals("gauche", colonne(v, vue(R.id.preclim_adv_surv)))
        assertEquals("gauche", colonne(v, vue(R.id.preclim_surv_cam_banner)))
        assertEquals("droite", colonne(v, vue(R.id.preclim_surv_warning)))
        assertTrue(vue(R.id.preclim_surv_power).isShown)
        assertTrue(!vue(R.id.preclim_surv_off_title).isShown)
        assertTrue(vue(R.id.preclim_surv_off_text).isShown)
        assertTrue(!vue(R.id.preclim_row_temp).isShown)
        capturer(v, "surv_clim_coupee.png")

        // « Allumée » : les réglages de la clim, retenus pour la surveillance seule.
        val segments = (lignes(v.findViewById(R.id.preclim_surv_power))[0] as ViewGroup).getChildAt(1) as ViewGroup
        segments.getChildAt(1).performClick(); etape(v)
        assertTrue(PreClimateSettings.keeper(ctx, KeeperMode.WATCH).climateOn)
        assertTrue(!PreClimateSettings.keeper(ctx, KeeperMode.DOG).climateOn)
        for (id in listOf(R.id.preclim_row_temp, R.id.preclim_row_fan, R.id.preclim_adv_clim, R.id.preclim_surv_warning)) assertTrue(vue(id).isShown)
        assertTrue(!vue(R.id.preclim_surv_off_text).isShown)
        assertTrue(v.findViewById<TextView>(R.id.preclim_plan).text.toString().contains("clim à 21 °C"))
        capturer(v, "surv_clim_allumee.png")

        // « Avancés » décoché : clim coupée, même réglée sur « Allumée », et la caméra revient à droite.
        vue(R.id.preclim_advanced).performClick(); etape(v)
        assertTrue(!vue(R.id.preclim_row_temp).isShown)
        assertTrue(vue(R.id.preclim_surv_off_title).isShown)
        assertEquals("droite", colonne(v, vue(R.id.preclim_surv_cam_banner)))
        assertTrue(v.findViewById<TextView>(R.id.preclim_plan).text.toString().contains("clim coupée"))
    }

    @Test
    fun `Maintenant ou À une heure - en pré-climatisation seulement`() {
        val v = ouvrir()
        mesurer(v)
        fun choix() = v.findViewById<View>(R.id.preclim_modes).isShown
        fun titre() = v.findViewById<TextView>(R.id.preclim_title_text).text.toString()
        assertTrue(choix())
        assertEquals("Pré-climatisation", titre())
        for (id in listOf(R.id.preclim_dog_toggle, R.id.preclim_surv_toggle)) {
            v.findViewById<View>(id).performClick(); etape(v)
            assertTrue(!choix())
            assertEquals(if (id == R.id.preclim_dog_toggle) "Mode chien" else "Surveillance", titre())
            capturer(v, "onglets_${v.resources.getResourceEntryName(id)}.png")
        }
        // Le mode quitté, le choix revient ; « À une heure », même avec le mode chien encore retenu, aussi.
        v.findViewById<View>(R.id.preclim_surv_toggle).performClick(); etape(v)
        assertTrue(choix())
        v.findViewById<ViewGroup>(R.id.preclim_modes).getChildAt(1).performClick(); etape(v)
        assertTrue(choix())
        assertTrue(v.findViewById<View>(R.id.preclim_at).isShown)
    }

    @Test
    fun `surveillance en Avancés - chaque langue tient sur ses lignes`() {
        prefs.edit().putBoolean("preclim_surveillance", true).putBoolean("keeper_watch_advanced", true)
            .putBoolean("keeper_watch_climate_on", true).putBoolean("preclim_surv_without_camera", true).commit()
        val defauts = StringBuilder()
        for (langue in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs", "ru", "uk")) for (clim in listOf(true, false)) {
            prefs.edit().putBoolean("keeper_watch_climate_on", clim).commit()
            com.mg4.control.util.LocaleHelper.setLanguage(ctx, langue)
            val v = ouvrir()
            mesurer(v)
            fun textes(x: View): List<TextView> = if (x is ViewGroup) (0 until x.childCount).flatMap { textes(x.getChildAt(it)) } else listOfNotNull(x as? TextView)
            val vues = listOf(R.id.preclim_surv_power, R.id.preclim_surv_cam_banner, R.id.preclim_adv_surv).flatMap { textes(v.findViewById(it)) } +
                v.findViewById<TextView>(R.id.preclim_plan)
            vues.filter { it.isShown }.forEach { t ->
                val l = t.layout
                if ((0 until l.lineCount).any { l.getEllipsisCount(it) > 0 } || l.height > t.height - t.paddingTop - t.paddingBottom + 1)
                    defauts.append("$langue (clim $clim) coupé : ${t.text}\n")
            }
            if (clim && langue in listOf("de", "ru")) capturer(v, "surv_clim_$langue.png")
            PreClimatePopupOverlay.fermer("langue suivante")
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals("", defauts.toString())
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

    /** Une application caméra pilotable pour la fenêtre ouverte, et ses lignes « Avancés » refaites. */
    private fun cameraPilotable() {
        val o = PreClimatePopupOverlay::class.java
        o.getDeclaredField("camera").apply { isAccessible = true }.set(PreClimatePopupOverlay,
            com.mg4.control.util.DashcamApp.Detection.Pilotable(
                com.mg4.control.model.DashcamContract.Commands("p", "p.action.", "S", "T", null, null), "Caméra"))
        o.getDeclaredField("lignesDe").apply { isAccessible = true }.set(PreClimatePopupOverlay, null)
    }

    @Test
    fun `pré-climatisation en Avancés - la ligne Vidéo avec une application caméra`() {
        val v = ouvrir()
        cameraPilotable()
        v.findViewById<TextView>(R.id.preclim_advanced).performClick(); etape(v)
        val prog = v.findViewById<LinearLayout>(R.id.preclim_adv_prog)
        // Délai, batterie, écran, puis la vidéo.
        assertEquals(4, lignes(prog).size)
        assertTrue(!PreClimateSettings.keeper(ctx, KeeperMode.WARM).record)
        val video = lignes(prog)[3] as ViewGroup
        fun cases(g: View): List<View> = if (g is ViewGroup) (0 until g.childCount).flatMap { cases(g.getChildAt(it)) } else listOf(g)
        cases(video).filterIsInstance<TextView>().first { it.text.toString() == "Oui" }.performClick(); etape(v)
        assertTrue(PreClimateSettings.keeper(ctx, KeeperMode.WARM).record)
        assertTrue(PreClimateSettings.keeper(ctx, KeeperMode.WARM).records(KeeperMode.WARM))
        assertTrue(!PreClimateSettings.keeper(ctx, KeeperMode.DOG).record)
        capturer(v, "keeper_adv_preclim_video.png")
    }

    @Test
    fun `Démarrer reste bleu en passant par la surveillance`() {
        prefs.edit().putBoolean("preclim_surv_without_camera", true).commit()
        val v = ouvrir()
        val bouton = v.findViewById<TextView>(R.id.preclim_start)
        val bleu = ctx.getColor(R.color.dash_accent)
        fun couleur() = (bouton.background as android.graphics.drawable.GradientDrawable).color?.defaultColor
        fun verifier(quand: String) = assertEquals(quand, bleu, couleur())
        mesurer(v); verifier("pré-climatisation")
        v.findViewById<View>(R.id.preclim_surv_toggle).performClick(); etape(v); verifier("surveillance")
        capturer(v, "keeper_start_surveillance.png")
        v.findViewById<View>(R.id.preclim_surv_toggle).performClick(); etape(v); verifier("retour à la pré-climatisation")
        v.findViewById<View>(R.id.preclim_dog_toggle).performClick(); etape(v); verifier("mode chien")
    }
}
