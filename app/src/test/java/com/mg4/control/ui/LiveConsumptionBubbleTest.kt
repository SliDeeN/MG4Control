package com.mg4.control.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.mg4.control.R
import com.mg4.control.model.BubbleInfo
import com.mg4.control.model.ClusterInfo
import com.mg4.control.model.FloatingButton
import com.mg4.control.service.FloatingButtonsOverlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** « Consommation en direct » dans une bulle d'information (2026-12-14) : son réglage d'unité et son rendu. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
class LiveConsumptionBubbleTest {

    private val bulle = FloatingButton(id = "t", action = "ONE_PEDAL", actionLabel = "1 Pédale", info = ClusterInfo.LIVE_CONSUMPTION)

    /** La ligne « Détails » du bouton [b] ; `null` = rien à régler. */
    private fun details(b: FloatingButton): List<String>? {
        val ctx = ContextThemeWrapper(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>(), R.style.Theme_MG4Control)
        return FloatingButtonEditor(FloatingRows(ctx), { _, _, _, _ -> }) { _, _ -> }.details(b)?.map { (it as TextView).text.toString() }
    }

    @Test
    fun `une unité, sans période`() {
        assertEquals(listOf("kWh/100 km  ▾"), details(bulle))
        // Les compteurs de trajet ont les deux.
        assertEquals(2, details(bulle.copy(info = ClusterInfo.TRIP_AVERAGE))!!.size)
        assertEquals(3, details(bulle.copy(info = ClusterInfo.TRIP_ENERGY))!!.size)
        org.junit.Assert.assertNull(details(bulle.copy(info = "SOC")))
    }

    @Test
    fun `rendu des trois affichages`() {
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val ctx = ContextThemeWrapper(a, R.style.Theme_MG4Control)
        val ligne = LinearLayout(ctx).apply { setPadding(20, 20, 20, 20); setBackgroundColor(0xFF2A3340.toInt()) }
        for ((style, valeur) in listOf(null to "18,0 kWh/100 km", null to "-41,7 kWh/100 km", BubbleInfo.STYLE_VALUE to "180 Wh/km",
            BubbleInfo.STYLE_ICON to "18,0 kWh/100 km", null to BubbleInfo.UNKNOWN)) {
            val b = bulle.copy(infoStyle = style)
            val t = TextView(ctx)
            FloatingButtonsOverlay.peindre(t, b, FloatingButtonsOverlay.texteInfo(ctx, b, valeur), deplacement = false)
            if (style == BubbleInfo.STYLE_ICON) assertNotNull(t.compoundDrawables[0])
            if (style == null) assertEquals("Consommation en direct\n$valeur", t.text.toString())
            ligne.addView(t, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = 16 })
        }
        val dossier = File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        ligne.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        ligne.layout(0, 0, ligne.measuredWidth, ligne.measuredHeight)
        val b = Bitmap.createBitmap(ligne.width, ligne.height, Bitmap.Config.ARGB_8888); ligne.draw(Canvas(b))
        File(dossier, "conso_bulle.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
