package com.mg4.control.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.BuildConfig
import com.mg4.control.R
import com.mg4.control.model.CustomKind
import com.mg4.control.model.CustomShortcut
import com.mg4.control.service.CustomShortcutRunner
import com.mg4.control.util.CustomShortcutSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** Issue #303 : la fiche du webhook (jeton, valeur demandée) et la fenêtre de saisie à l'envoi. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
class WebhookAskUiTest {

    private val chauffage = CustomShortcut(id = "h", name = "Chauffage demain", kind = CustomKind.WEBHOOK.key,
        url = "https://maison.example/api/departure", method = "POST",
        body = """{"date":"{tomorrow}","time":"{value}"}""",
        ask = "time", askQuestion = "Heure de chauffage demain", lastValue = "06:45", token = "secret-123")

    private fun tous(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v; if (v is ViewGroup) for (i in 0 until v.childCount) tous(v.getChildAt(i), out); return out
    }

    private fun activite() = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        .also { it.setTheme(R.style.Theme_MG4Control) }

    private fun capturer(fenetre: android.app.Dialog, largeur: Int, nom: String) {
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        val decor = fenetre.window!!.decorView
        decor.measure(View.MeasureSpec.makeMeasureSpec(largeur, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
        val b = Bitmap.createBitmap(decor.measuredWidth, decor.measuredHeight, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF101214.toInt())
        decor.draw(Canvas(b))
        File(dossier, nom).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `la fiche montre le jeton et la valeur demandée, et les enregistre`() {
        // Version offline : pas de webhook.
        assumeFalse(BuildConfig.OFFLINE)
        val a = activite()
        CustomShortcutSettings.save(a, chauffage)
        CustomShortcutDialog.ouvrir(a, chauffage) {}
        shadowOf(Looper.getMainLooper()).idle()
        val d = ShadowDialog.getLatestDialog()
        assertEquals("secret-123", d.findViewById<EditText>(R.id.cs_token).text.toString())
        assertEquals("Heure de chauffage demain", d.findViewById<EditText>(R.id.cs_ask_question).text.toString())
        val details = d.findViewById<View>(R.id.cs_ask_details)
        assertEquals(View.VISIBLE, details.visibility)
        val cases = d.findViewById<LinearLayout>(R.id.cs_ask)
        assertEquals(listOf("Aucune", "Heure", "Nombre", "Texte"),
            (0 until cases.childCount).map { (cases.getChildAt(it) as TextView).text.toString() })
        capturer(d, 860, "issue303_webhook_editor.png")

        cases.getChildAt(0).performClick()
        assertEquals(View.GONE, details.visibility)
        cases.getChildAt(2).performClick()
        assertEquals(View.VISIBLE, details.visibility)
        d.findViewById<View>(R.id.cs_save).performClick()
        val c = CustomShortcutSettings.get(a, "h")!!
        assertEquals("number", c.ask)
        assertEquals("secret-123", c.token)
        assertEquals("06:45", c.lastValue)
    }

    @Test
    fun `issue 303 - avec Heure, Tester et Enregistrer restent dans l écran de la voiture`() {
        assumeFalse(BuildConfig.OFFLINE)
        val a = activite()
        CustomShortcutDialog.ouvrir(a, chauffage) {}
        shadowOf(Looper.getMainLooper()).idle()
        val d = ShadowDialog.getLatestDialog()
        // L'écran de la voiture : 720 dp de haut, moins encore avec la barre du haut et les marges.
        val decor = d.window!!.decorView
        for (haut in listOf(720, 560)) {
            decor.measure(View.MeasureSpec.makeMeasureSpec(860, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(haut, View.MeasureSpec.AT_MOST))
            decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
            for (id in listOf(R.id.cs_test, R.id.cs_cancel, R.id.cs_save)) {
                val b = d.findViewById<View>(id)
                val pos = IntArray(2).also { b.getLocationInWindow(it) }
                assertTrue("$haut : bouton hors de la fenêtre, bas ${pos[1] + b.height} > ${decor.measuredHeight}",
                    b.height > 0 && pos[1] + b.height <= decor.measuredHeight)
            }
        }
        System.getenv("CAPTURE_DIR")?.let { dossier ->
            val bm = Bitmap.createBitmap(decor.measuredWidth, decor.measuredHeight, Bitmap.Config.ARGB_8888)
            bm.eraseColor(0xFF101214.toInt())
            decor.draw(Canvas(bm))
            File(dossier, "issue303_webhook_editor_buttons.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun `l heure proposée est la dernière envoyée, les minutes avancent de 5, Envoyer rend la valeur`() {
        val a = activite()
        var envoyee: String? = null
        WebhookAskDialog.demander(a, chauffage) { envoyee = it }
        shadowOf(Looper.getMainLooper()).idle()
        val d = ShadowDialog.getLatestDialog()
        assertEquals("Chauffage demain", d.findViewById<TextView>(R.id.rule_value_title).text.toString())
        assertEquals("Heure de chauffage demain", d.findViewById<TextView>(R.id.rule_value_subtitle).text.toString())
        val ok = d.findViewById<TextView>(R.id.rule_value_ok)
        assertEquals("Envoyer", ok.text.toString())
        val horloge = d.findViewById<LinearLayout>(R.id.rule_value_body).getChildAt(0) as LinearLayout
        val minutes = horloge.getChildAt(2) as LinearLayout
        assertEquals("45", (minutes.getChildAt(1) as TextView).text.toString())
        minutes.getChildAt(2).performClick()
        assertEquals("50", (minutes.getChildAt(1) as TextView).text.toString())
        capturer(d, 760, "issue303_ask_time.png")
        assertNull(envoyee)
        ok.performClick()
        assertEquals("06:50", envoyee)
    }

    @Test
    fun `nombre - une virgule est refusée, la fenêtre reste ouverte`() {
        val a = activite()
        var envoyee: String? = null
        WebhookAskDialog.demander(a, chauffage.copy(ask = "number", lastValue = null)) { envoyee = it }
        shadowOf(Looper.getMainLooper()).idle()
        val d = ShadowDialog.getLatestDialog()
        val champ = tous(d.window!!.decorView).filterIsInstance<EditText>().single()
        assertEquals("0", champ.text.toString())
        champ.setText("2,5")
        d.findViewById<View>(R.id.rule_value_ok).performClick()
        assertNull(envoyee)
        assertTrue(d.isShowing)
        champ.setText("21.5")
        d.findViewById<View>(R.id.rule_value_ok).performClick()
        assertEquals("21.5", envoyee)
    }

    @Test
    fun `lancé par un bouton, le raccourci demande d abord la valeur, par-dessus l écran`() {
        // Version offline : pas de webhook.
        assumeFalse(BuildConfig.OFFLINE)
        val app = ApplicationProvider.getApplicationContext<Context>()
        CustomShortcutSettings.save(app, chauffage)
        CustomShortcutRunner.run(app, "h")
        shadowOf(Looper.getMainLooper()).idle()
        val d = ShadowDialog.getLatestDialog()
        assertEquals("Envoyer", d.findViewById<TextView>(R.id.rule_value_ok).text.toString())
        assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, d.window!!.attributes.type)
        // Annuler : rien n'est envoyé ni retenu.
        d.findViewById<View>(R.id.rule_value_cancel).performClick()
        assertEquals("06:45", CustomShortcutSettings.get(app, "h")!!.lastValue)
    }
}
