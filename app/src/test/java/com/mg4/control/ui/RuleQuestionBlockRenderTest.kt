package com.mg4.control.ui

import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import com.google.gson.Gson
import com.mg4.control.R
import com.mg4.control.model.CustomRule
import com.mg4.control.model.RuleAction
import com.mg4.control.service.ProfileConfirmOverlay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowWindowManagerImpl

/**
 * Issue #301 : la question d'une automatisation s'affiche au milieu du bandeau, sans le
 * « Appliquer le profil ? » du bandeau de profil, et l'éditeur la montre en bloc à trois branches.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class RuleQuestionBlockRenderTest {

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun textes(v: View): List<String> =
        if (v is TextView) listOfNotNull(v.text?.toString()?.takeIf { v.visibility == View.VISIBLE && it.isNotEmpty() })
        else if (v is ViewGroup && v.visibility == View.VISIBLE) (0 until v.childCount).flatMap { textes(v.getChildAt(it)) }
        else emptyList()

    private fun bandeau(): View {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE)
        return Shadow.extract<ShadowWindowManagerImpl>(wm).views.last()
    }

    private var question = 0L

    @After
    fun fermer() {
        ProfileConfirmOverlay.closeQuestion(ctx, question)
        idle()
    }

    @Test
    fun `the question sits in the middle, without the profile wording`() {
        question = ProfileConfirmOverlay.showQuestion(ctx, "Vitres en quittant", "Fermer les vitres avant de verrouiller ?", 15) {}
        idle()
        val v = bandeau()
        val t = textes(v)
        assertFalse("pas de « Appliquer le profil ? » : $t", t.contains(ctx.getString(R.string.automation_confirm_question)))
        assertEquals("Fermer les vitres avant de verrouiller ?", v.findViewById<TextView>(R.id.confirm_profile).text.toString())
        assertEquals("Vitres en quittant", v.findViewById<TextView>(R.id.confirm_question).text.toString())
        assertEquals(View.GONE, v.findViewById<View>(R.id.confirm_trigger).visibility)
        capture(v, 0, 0, "issue301_bandeau")
    }

    @Test
    fun `a long question wraps on two lines inside the banner`() {
        val longue = "Voulez-vous fermer les vitres, couper la climatisation et allumer le chauffage des sièges avant de verrouiller la voiture ce soir ?"
        question = ProfileConfirmOverlay.showQuestion(ctx, "Départ du travail", longue, 15) {}
        idle()
        val v = bandeau()
        val libre = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        v.measure(libre, libre)
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val q = v.findViewById<TextView>(R.id.confirm_profile)
        assertEquals("deux lignes", 2, q.lineCount)
        val carte = (v as ViewGroup).getChildAt(0)
        assertTrue("la question tient dans la carte", q.bottom <= carte.height)
        capture(v, 0, 0, "issue301_bandeau_long")
    }

    @Test
    fun `the editor shows the three branches`() {
        val stop = RuleAction(RuleAction.Type.STOP)
        val regle = CustomRule(id = "r301", name = "Vitres en quittant", actions = listOf(
            RuleAction(RuleAction.Type.NOTIFY, text = "Au revoir"),
            RuleAction(RuleAction.Type.CONFIRM, text = "Fermer les vitres avant de verrouiller ?", seconds = 15,
                then = listOf(RuleAction(RuleAction.Type.NOTIFY, text = "Vitres fermées")), otherwise = listOf(stop), noAnswer = emptyList()),
            // Ancienne forme : montrée convertie (Non et sans réponse = Arrêter).
            RuleAction(RuleAction.Type.CONFIRM, text = "Clim ?", seconds = 20, value = "no"),
        ))
        val controle = Robolectric.buildActivity(FragmentActivity::class.java)
        val activite = controle.get()
        activite.setTheme(R.style.Theme_MG4Control)
        controle.setup()
        val f = CustomRuleEditFragment().apply {
            arguments = Bundle().apply { putString(CustomRuleEditFragment.ARG_NEW_RULE, Gson().toJson(regle)) }
        }
        activite.supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
        idle()
        val t = textes(f.requireView())
        assertEquals("deux blocs : $t", 2, t.count { it == ctx.getString(R.string.rule_confirm_if_yes) })
        assertEquals(2, t.count { it == ctx.getString(R.string.rule_confirm_if_no) })
        assertEquals(2, t.count { it == ctx.getString(R.string.rule_confirm_no_answer) })
        assertTrue("ancienne question convertie : Arrêter sous Non et sans réponse", t.count { it.contains("Arrêter") } >= 3)
        capture(f.requireView(), 1920, 1800, "issue301_editeur")
    }

    private fun capture(v: View, l: Int, h: Int, nom: String) {
        val dossier = java.io.File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        // 0 : taille naturelle (le bandeau est agrandi par OverlayKit, il dépasse ses 1108 dp de base).
        v.measure(if (l == 0) View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED) else View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY),
            if (h == 0) View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED) else View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val b = android.graphics.Bitmap.createBitmap(v.measuredWidth, v.measuredHeight, android.graphics.Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF101418.toInt())
        v.draw(android.graphics.Canvas(b))
        java.io.File(dossier, "$nom.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
