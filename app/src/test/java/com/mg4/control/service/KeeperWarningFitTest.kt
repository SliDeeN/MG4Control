package com.mg4.control.service

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Issue #339 : avec un très grand texte (« Très grand » et la police d'Android agrandie en plus),
 * l'avertissement du camping dépassait l'écran et perdait ses deux boutons. Le texte défile
 * désormais ; les boutons restent toujours entiers, comme ceux du rappel avant le départ.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1778dp-h720dp-night-mdpi")
class KeeperWarningFitTest {

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val prefs get() = ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE)
    private val main get() = shadowOf(Looper.getMainLooper())

    @Before fun vider() { prefs.edit().clear().commit() }

    @After fun fermer() {
        PreClimatePopupOverlay.fermer("fin du test")
        main.idle()
        police(1f)
    }

    @Suppress("DEPRECATION")
    private fun police(echelle: Float) {
        val r = Resources.getSystem()
        r.updateConfiguration(Configuration(r.configuration).apply { fontScale = echelle }, r.displayMetrics)
    }

    private fun ouvrir(langue: String, taille: String, police: Float): View {
        PreClimatePopupOverlay.fermer("suite")
        main.idle()
        police(police)
        prefs.edit().clear().putString("language", langue).putString("text_size", taille).commit()
        PreClimatePopupOverlay::class.java.getDeclaredMethod("ouvrir", Context::class.java,
            com.mg4.control.hardware.MG4Hardware.ClimateState::class.java)
            .apply { isAccessible = true }.invoke(PreClimatePopupOverlay, ctx, null)
        main.idle()
        val v = PreClimatePopupOverlay::class.java.getDeclaredField("vue")
            .apply { isAccessible = true }.get(PreClimatePopupOverlay) as View
        poser(v)
        v.findViewById<View>(R.id.preclim_camp_toggle).performClick()
        main.idle()
        poser(v)
        return v
    }

    /** La place réellement laissée au pop-up sur SWI133 (journal d'une voiture). */
    private fun poser(v: View) {
        repeat(2) {
            v.measure(View.MeasureSpec.makeMeasureSpec(1778, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, 1778, 640)
            main.idle()
        }
    }

    private fun montrerRappel(v: View): ViewGroup {
        v.findViewById<View>(R.id.preclim_camp_warn_layer).visibility = View.GONE
        return v.findViewById<ViewGroup>(R.id.preclim_unlock_layer).also { it.visibility = View.VISIBLE; poser(v) }
    }

    private fun entier(v: View, bouton: Int): Boolean {
        val b = v.findViewById<View>(bouton)
        val r = Rect()
        return b.height > 0 && b.getGlobalVisibleRect(r) && r.height() == b.height && r.width() == b.width
    }

    private fun capturer(v: View, nom: String) {
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        val b = Bitmap.createBitmap(1778, 640, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File(dossier, nom).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val langues = listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs", "ru", "uk")

    @Test
    fun `les boutons restent entiers dans les douze langues, même avec la police d'Android agrandie`() {
        val coupes = mutableListOf<String>()
        for (police in listOf(1f, 1.3f)) for (l in langues) {
            val v = ouvrir(l, "xlarge", police)
            assertEquals(View.VISIBLE, v.findViewById<View>(R.id.preclim_camp_warn_layer).visibility)
            if (l == "fr" || l == "en") capturer(v, "camping_${police}_$l.png")
            if (!entier(v, R.id.preclim_camp_warn_ok) || !entier(v, R.id.preclim_camp_warn_cancel)) coupes += "camping $l ×$police"
            montrerRappel(v)
            if (l == "fr" || l == "de") capturer(v, "rappel_${police}_$l.png")
            if (!entier(v, R.id.preclim_unlock_ok) || !entier(v, R.id.preclim_unlock_never)) coupes += "rappel $l ×$police"
        }
        assertEquals(emptyList<String>(), coupes)
    }

    @Test
    fun `un texte trop long défile jusqu'à sa dernière ligne`() {
        val v = ouvrir("fr", "xlarge", 1.3f)
        verifierDefilement(v.findViewById(R.id.preclim_camp_warn_scroll))
        montrerRappel(v)
        verifierDefilement(v.findViewById(R.id.preclim_unlock_scroll))
    }

    private fun verifierDefilement(s: ScrollView) {
        val texte = s.getChildAt(0)
        assertTrue("rien à défiler", texte.height > s.height)
        s.scrollTo(0, Int.MAX_VALUE / 2)
        assertEquals(texte.height, s.scrollY + s.height)
    }

    @Test
    fun `un texte qui tient ne défile pas`() {
        for (l in langues) {
            val v = ouvrir(l, "standard", 1f)
            val camp = v.findViewById<ScrollView>(R.id.preclim_camp_warn_scroll)
            assertEquals(l, camp.getChildAt(0).height, camp.height)
            montrerRappel(v)
            val rappel = v.findViewById<ScrollView>(R.id.preclim_unlock_scroll)
            assertEquals(l, rappel.getChildAt(0).height, rappel.height)
        }
    }
}
