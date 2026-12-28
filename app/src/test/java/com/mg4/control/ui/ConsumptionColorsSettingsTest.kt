package com.mg4.control.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.mg4.control.R
import com.mg4.control.model.ClusterHistory
import com.mg4.control.model.ConsumptionColors
import com.mg4.control.ui.widget.ConsumptionBarView
import com.mg4.control.util.ClusterHistoryStore
import com.mg4.control.util.ConsumptionColorSetting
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
import java.io.File

/** Couleurs de la consommation en direct (2026-12-20, maquette B) : leur carte dans Réglages › Écran conducteur. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
class ConsumptionColorsSettingsTest {

    private fun ouvrir(): Pair<FragmentActivity, SettingsFragment> {
        val c = Robolectric.buildActivity(FragmentActivity::class.java)
        c.get().setTheme(R.style.Theme_MG4Control)
        c.setup()
        val f = SettingsFragment()
        c.get().supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        return c.get() to f
    }

    /** La partie « couleurs » de la section avancée du combiné, de son titre au bas de son groupe. */
    private fun capturer(v: View, nom: String) {
        val dossier = System.getenv("CAPTURE_DIR") ?: return
        val titre = v.findViewById<View>(R.id.switch_cluster_conso_colors).parent as View
        val section = titre.parent as ViewGroup
        section.visibility = View.VISIBLE
        val l = 1400
        section.measure(View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        section.layout(0, 0, l, section.measuredHeight)
        val haut = titre.top - 10
        val bas = section.measuredHeight
        val b = Bitmap.createBitmap(l, bas - haut, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF141C27.toInt())
        val c = Canvas(b); c.translate(0f, -haut.toFloat()); section.draw(c)
        File(dossier, nom).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun glisser(barre: ConsumptionBarView, deWhKm: Int, aWhKm: Int) {
        barre.measure(View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        barre.layout(0, 0, 1200, barre.measuredHeight)
        fun x(w: Int) = 14f + (1200 - 28f) * w / ConsumptionColors.MAX
        val t = SystemClock.uptimeMillis()
        barre.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x(deWhKm), 50f, 0))
        barre.dispatchTouchEvent(MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_MOVE, x(aWhKm), 50f, 0))
        barre.dispatchTouchEvent(MotionEvent.obtain(t, t + 100, MotionEvent.ACTION_UP, x(aWhKm), 50f, 0))
    }

    @Test
    fun `desactivees par defaut, puis automatique sans assez de route, puis manuel au doigt`() {
        val (a, f) = ouvrir()
        val v = f.requireView()
        val groupe = v.findViewById<View>(R.id.group_cluster_conso_colors)
        assertEquals(View.GONE, groupe.visibility)
        capturer(v, "conso_couleurs_1_off.png")

        v.findViewById<android.widget.Switch>(R.id.switch_cluster_conso_colors).isChecked = true
        assertTrue(ConsumptionColorSetting.isOn(a))
        assertEquals(View.VISIBLE, groupe.visibility)
        val barre = v.findViewById<ConsumptionBarView>(R.id.bar_cluster_conso)
        val note = v.findViewById<TextView>(R.id.tv_cluster_conso_note)
        // Automatique par défaut ; pas d'historique : les seuils du mode Manuel, curseurs figés.
        assertTrue(ConsumptionColorSetting.isAuto(a))
        assertFalse(barre.modifiable)
        assertEquals(a.getString(R.string.cluster_conso_note_wait), note.text.toString())

        v.findViewById<View>(R.id.btn_cluster_conso_manual).performClick()
        assertFalse(ConsumptionColorSetting.isAuto(a))
        assertTrue(barre.modifiable)
        assertEquals(a.getString(R.string.cluster_conso_note_manual), note.text.toString())
        glisser(barre, 150, 120)
        assertEquals(ConsumptionColors.Seuils(120, 220), ConsumptionColorSetting.manual(a))
        glisser(barre, 220, 260)
        assertEquals(ConsumptionColors.Seuils(120, 260), ConsumptionColorSetting.manual(a))
        // Le curseur du bas ne passe pas celui du haut.
        glisser(barre, 120, 390)
        assertEquals(ConsumptionColors.Seuils(255, 260), ConsumptionColorSetting.manual(a))
        ConsumptionColorSetting.setManual(a, 150, 220)
        v.findViewById<View>(R.id.btn_cluster_conso_auto).performClick()
        v.findViewById<View>(R.id.btn_cluster_conso_manual).performClick()
        capturer(v, "conso_couleurs_3_manuel.png")
    }

    @Test
    fun `automatique - les seuils calcules sur l historique sont affiches`() {
        val (a0, _) = ouvrir()
        // 30 tranches de 100 à 390 Wh/km : tiers à 200 et 290 Wh/km.
        repeat(30) { ClusterHistoryStore.add(a0, ClusterHistory.Bin(0.2f, (100f + it * 10f) * 0.2f, 0f, 10f)) }
        ConsumptionColorSetting.setOn(a0, true)
        val (a, f) = ouvrir()
        val v = f.requireView()
        val barre = v.findViewById<ConsumptionBarView>(R.id.bar_cluster_conso)
        assertEquals(ConsumptionColors.Seuils(200, 290), barre.seuils)
        assertEquals(a.getString(R.string.cluster_conso_note_auto, "20,0", "29,0", "kWh/100 km"),
            v.findViewById<TextView>(R.id.tv_cluster_conso_note).text.toString())
        capturer(v, "conso_couleurs_2_auto.png")
    }

    @Test
    fun `boutons et libelles tiennent dans les 12 langues, en tres grand texte`() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        for (langue in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs", "ru", "uk")) {
            com.mg4.control.util.LocaleHelper.setLanguage(ctx, langue)
            com.mg4.control.util.TextSize.set(ctx, com.mg4.control.util.TextSize.XLARGE)
            val c = Robolectric.buildActivity(FragmentActivity::class.java)
            c.get().setTheme(R.style.Theme_MG4Control)
            c.setup()
            val lc = com.mg4.control.util.LocaleHelper.applyLocale(c.get())
            val page = android.view.LayoutInflater.from(androidx.appcompat.view.ContextThemeWrapper(lc, R.style.Theme_MG4Control))
                .inflate(R.layout.fragment_settings, android.widget.FrameLayout(c.get()), false)
            val groupe = page.findViewById<ViewGroup>(R.id.group_cluster_conso_colors).apply { visibility = View.VISIBLE }
            groupe.measure(View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
            groupe.layout(0, 0, 1400, groupe.measuredHeight)
            val textes = mutableListOf<TextView>()
            fun parcourir(g: View) { if (g is TextView) textes += g else if (g is ViewGroup) (0 until g.childCount).forEach { parcourir(g.getChildAt(it)) } }
            parcourir(groupe)
            for (t in textes.filter { it.text.isNotEmpty() && it.maxLines == 1 || it is com.google.android.material.button.MaterialButton }) {
                val texte = t.text.toString()
                assertTrue("$langue : « $texte » coupé", t.paint.measureText(texte) <= t.width - t.totalPaddingLeft - t.totalPaddingRight + 0.5f)
            }
        }
        com.mg4.control.util.TextSize.set(ctx, com.mg4.control.util.TextSize.STANDARD)
        com.mg4.control.util.LocaleHelper.setLanguage(ctx, "fr")
    }
}
