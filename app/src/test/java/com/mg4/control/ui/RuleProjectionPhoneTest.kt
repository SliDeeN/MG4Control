package com.mg4.control.ui

import android.bluetooth.BluetoothAdapter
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
import com.mg4.control.model.RuleCondition
import com.mg4.control.model.RuleOp
import com.mg4.control.model.RuleSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** Issue #320 : dans l'éditeur, l'entrée « Android Auto / CarPlay » propose aussi un téléphone précis. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class RuleProjectionPhoneTest {

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val mac = "94:45:60:7D:9C:6A"
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun s(id: Int) = ctx.getString(id)

    @Before
    fun telephone() {
        shadowOf(ctx as android.app.Application).grantPermissions(android.Manifest.permission.BLUETOOTH, android.Manifest.permission.BLUETOOTH_CONNECT)
        val a = BluetoothAdapter.getDefaultAdapter()
        val t = a.getRemoteDevice(mac)
        shadowOf(t).setName("Téléphone d’Alex")
        shadowOf(a).setBondedDevices(setOf(t))
    }

    private fun vues(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { vues(v.getChildAt(it)) } else emptyList()

    private fun textes(v: View) = vues(v).filterIsInstance<TextView>().map { it.text.toString() }

    private fun fenetre(): View {
        idle()
        val v = ShadowDialog.getLatestDialog().window!!.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1920, 720)
        idle()
        return v
    }

    private fun toucher(racine: View, texte: String) {
        var v: View? = vues(racine).filterIsInstance<TextView>().firstOrNull { it.text.toString().substringBefore('\n') == texte }
            ?: throw AssertionError("« $texte » absent de ${textes(racine)}")
        while (v != null && !v.hasOnClickListeners()) v = v.parent as? View
        v!!.performClick()
        idle()
    }

    private fun editeur(r: CustomRule): CustomRuleEditFragment {
        val c = Robolectric.buildActivity(FragmentActivity::class.java)
        c.get().setTheme(R.style.Theme_MG4Control)
        c.setup()
        val f = CustomRuleEditFragment().apply {
            arguments = Bundle().apply { putString(CustomRuleEditFragment.ARG_NEW_RULE, Gson().toJson(r)) }
        }
        c.get().supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
        idle()
        return f
    }

    private fun avec(op: RuleOp, sig: RuleSignal = RuleSignal.PROJECTION_PHONE) = CustomRule(id = "r320", name = "Départ",
        condition = RuleCondition(RuleCondition.Type.ALL, children = listOf(
            RuleCondition(RuleCondition.Type.COMPARE, signal = sig, op = op, text = mac.takeIf { sig == RuleSignal.PROJECTION_PHONE }))))

    @Test
    fun `a new condition can name the phone`() {
        val f = editeur(CustomRule(id = "r320", name = "Départ"))
        toucher(f.requireView(), "+  " + s(R.string.rule_add_condition))
        toucher(fenetre(), s(R.string.rule_cat_connections))
        val grande = fenetre()
        assertEquals("une seule entrée", 1, textes(grande).count { it.startsWith("Android Auto / CarPlay") })
        toucher(grande, "Android Auto / CarPlay")
        val choix = fenetre()
        val t = textes(choix)
        for (id in listOf(R.string.segment_yes, R.string.segment_no, R.string.rule_projection_with, R.string.rule_projection_without))
            assertTrue("${s(id)} dans $t", s(id) in t)
        capture(choix, "320_choix")
        toucher(choix, s(R.string.rule_projection_with))
        toucher(fenetre(), "Téléphone d’Alex")
        assertTrue("${textes(f.requireView())}", "Android Auto / CarPlay = Téléphone d’Alex" in textes(f.requireView()))
        f.requireView().let { v ->
            v.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, 1920, 720)
            capture(v, "320_editeur")
        }
    }

    @Test
    fun `an existing phone condition opens on the same entry and can go back to any phone`() {
        val f = editeur(avec(RuleOp.NOT_EQUALS))
        toucher(f.requireView(), "Android Auto / CarPlay ≠ Téléphone d’Alex")
        toucher(fenetre(), "Android Auto / CarPlay")
        toucher(fenetre(), s(R.string.segment_yes))
        assertTrue("${textes(f.requireView())}", ctx.getString(R.string.rule_yes_fmt, "Android Auto / CarPlay") in textes(f.requireView()))
    }

    @Test
    fun `a trigger can follow one phone`() {
        val f = editeur(CustomRule(id = "r320", name = "Départ"))
        toucher(f.requireView(), "+  " + s(R.string.rule_add_trigger))
        toucher(fenetre(), s(R.string.rule_cat_connections))
        toucher(fenetre(), "Android Auto / CarPlay")
        val t = textes(fenetre())
        assertTrue("$t", s(R.string.rule_trg_phone) in t && s(R.string.rule_trg_phone_off) in t)
        toucher(fenetre(), s(R.string.rule_trg_phone))
        assertTrue("Téléphone d’Alex" in textes(fenetre()))
    }

    private fun capture(v: View, nom: String) {
        val dossier = java.io.File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        val b = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF101418.toInt())
        v.draw(android.graphics.Canvas(b))
        java.io.File(dossier, "$nom.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
