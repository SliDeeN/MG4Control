package com.mg4.control.ui

import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.view.View
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import com.google.gson.Gson
import com.mg4.control.R
import com.mg4.control.model.CustomRule
import com.mg4.control.model.RuleAction
import com.mg4.control.service.ProfileConfirmOverlay
import com.mg4.control.util.ThemeHelper
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowWindowManagerImpl

/** Captures de l'issue #301 en anglais et en thème sombre, pour la réponse au rapporteur : `CAPTURE_DIR=… gradlew test…`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "en-w1920dp-h720dp-night-mdpi")
class RuleQuestionBlockCaptureEnDarkTest {

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun `capture when asked`() {
        val dossier = java.io.File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE).edit().putString(ThemeHelper.PREF_THEME_MODE, "dark").commit()

        val id = ProfileConfirmOverlay.showQuestion(ctx, "Leaving the car", "Close all windows before locking?", 15) {}
        idle()
        val bandeau = Shadow.extract<ShadowWindowManagerImpl>(ctx.getSystemService(Context.WINDOW_SERVICE)).views.last()
        capture(bandeau, 0, 0, java.io.File(dossier, "issue301_banner_en_dark.png"), 0xFF1B1F24.toInt())
        ProfileConfirmOverlay.closeQuestion(ctx, id)
        idle()

        val regle = CustomRule(id = "r301", name = "Leaving the car", actions = listOf(
            RuleAction(RuleAction.Type.CONFIRM, text = "Close all windows before locking?", seconds = 15,
                then = listOf(RuleAction(RuleAction.Type.SHORTCUT, shortcut = "WINDOWS_CLOSE_ALL"),
                    RuleAction(RuleAction.Type.NOTIFY, text = "Windows closed")),
                otherwise = listOf(RuleAction(RuleAction.Type.NOTIFY, text = "Windows left as they are")),
                noAnswer = listOf(RuleAction(RuleAction.Type.STOP))),
            RuleAction(RuleAction.Type.NOTIFY, text = "See you soon"),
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
        capture(activite.window.decorView, 1920, 1500, java.io.File(dossier, "issue301_editor_en_dark.png"), 0)
    }

    private fun capture(v: View, l: Int, h: Int, fichier: java.io.File, fond: Int) {
        val libre = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        v.measure(if (l == 0) libre else View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY),
            if (h == 0) libre else View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val b = android.graphics.Bitmap.createBitmap(v.measuredWidth, v.measuredHeight, android.graphics.Bitmap.Config.ARGB_8888)
        if (fond != 0) b.eraseColor(fond)
        v.draw(android.graphics.Canvas(b))
        fichier.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
