package com.mg4.control.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.TextView
import com.mg4.control.R
import com.mg4.control.util.GarageMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** Raccourci de secours en mode Garage (2026-12-07, variante B) : MG4Control s'ouvre et propose d'en sortir. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
class GarageRescueDialogTest {

    private fun activite() = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        .also { it.setTheme(R.style.Theme_MG4Control) }

    private val secours = Intent().putExtra(GarageRescueDialog.EXTRA_RESCUE, true)

    @Test
    fun `mode Garage actif - la question s ouvre et Désactiver en sort`() {
        val a = activite()
        GarageMode.setOn(a, true)
        var coupe = 0
        assertTrue(GarageRescueDialog.proposer(a, secours) { coupe++ })
        shadowOf(Looper.getMainLooper()).idle()
        val d = ShadowDialog.getLatestDialog()
        assertEquals("Mode Garage actif", d.findViewById<TextView>(R.id.confirm_dialog_title).text.toString())
        val oui = d.findViewById<TextView>(R.id.confirm_dialog_yes)
        assertEquals("Désactiver", oui.text.toString())
        assertEquals("Garder", d.findViewById<TextView>(R.id.confirm_dialog_no).text.toString())
        // L'extra est consommé : une rotation ne reposerait pas la question.
        assertFalse(secours.hasExtra(GarageRescueDialog.EXTRA_RESCUE))

        System.getenv("CAPTURE_DIR")?.let { dossier ->
            val decor = d.window!!.decorView
            decor.measure(View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
            val b = Bitmap.createBitmap(decor.measuredWidth, decor.measuredHeight, Bitmap.Config.ARGB_8888)
            b.eraseColor(0xFF101214.toInt())
            decor.draw(Canvas(b))
            File(dossier, "garage_rescue_dialog.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

        oui.performClick()
        assertFalse(GarageMode.isOn(a))
        assertEquals(1, coupe)
    }

    @Test
    fun `Garder laisse le mode Garage`() {
        val a = activite()
        GarageMode.setOn(a, true)
        var coupe = 0
        GarageRescueDialog.proposer(a, secours) { coupe++ }
        shadowOf(Looper.getMainLooper()).idle()
        ShadowDialog.getLatestDialog().findViewById<View>(R.id.confirm_dialog_no).performClick()
        assertTrue(GarageMode.isOn(a))
        assertEquals(0, coupe)
    }

    @Test
    fun `mode Garage inactif ou ouverture ordinaire - aucune question`() {
        val a = activite()
        GarageMode.setOn(a, false)
        assertFalse(GarageRescueDialog.proposer(a, secours) {})
        GarageMode.setOn(a, true)
        assertFalse(GarageRescueDialog.proposer(a, Intent()) {})
        assertFalse(GarageRescueDialog.proposer(a, null) {})
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(ShadowDialog.getLatestDialog())
    }
}
