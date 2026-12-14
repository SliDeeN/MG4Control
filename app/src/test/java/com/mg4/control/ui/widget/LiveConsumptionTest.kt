package com.mg4.control.ui.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.model.BubbleInfo
import com.mg4.control.model.ClusterBlock
import com.mg4.control.model.ClusterInfo
import com.mg4.control.model.ClusterLayout
import com.mg4.control.model.ClusterModule
import com.mg4.control.model.DistanceUnit
import com.mg4.control.model.RuleSignal
import com.mg4.control.ui.AndroidRuleWords
import com.mg4.control.util.LocaleHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale

/** « Consommation en direct » et « Puissance en direct » dans les cases de l'écran conducteur (2026-12-14). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveConsumptionTest {

    private val app: Context = ApplicationProvider.getApplicationContext()
    private val fr = Locale.FRANCE
    private val conso = ClusterBlock(ClusterInfo.LIVE_CONSUMPTION)

    @After fun francais() = LocaleHelper.setLanguage(app, "fr")

    private fun lu(b: ClusterBlock, kw: Float?, kmh: Float?, d: DistanceUnit = DistanceUnit.KM) =
        ClusterInfo.liveConsumption(b, kw, kmh, d, fr)

    @Test
    fun `les deux valeurs en direct sont en tête du choix`() {
        assertEquals(listOf(ClusterInfo.POWER, ClusterInfo.LIVE_CONSUMPTION), ClusterInfo.choices().take(2))
        assertTrue(ClusterInfo.known(ClusterInfo.LIVE_CONSUMPTION))
    }

    @Test
    fun `même calcul que la jauge, dans l unité de la case`() {
        assertEquals("18,0" to "kWh/100 km", lu(conso, 18f, 100f))
        assertEquals("180" to "Wh/km", lu(conso.copy(unit = "wh_km"), 18f, 100f))
        // Miles : le réglage général, ou celui de la case.
        assertEquals("29,0" to "kWh/100 mi", lu(conso, 18f, 100f, DistanceUnit.MILES))
        assertEquals("18,0" to "kWh/100 km", lu(conso.copy(distance = "km"), 18f, 100f, DistanceUnit.MILES))
    }

    @Test
    fun `négative en récupération, jamais de moins zéro`() {
        assertEquals("-41,7" to "kWh/100 km", lu(conso, -25f, 60f))
        assertEquals("-417" to "Wh/km", lu(conso.copy(unit = "wh_km"), -25f, 60f))
        assertEquals("0,0" to "kWh/100 km", lu(conso, -0.01f, 100f))
    }

    @Test
    fun `un tiret à l arrêt ou sans relevé`() {
        val rien = BubbleInfo.UNKNOWN to null
        assertEquals(rien, lu(conso, 1.4f, 0f))
        assertEquals(rien, lu(conso, -8f, 4.9f))
        assertEquals(rien, lu(conso, null, 80f))
        assertEquals(rien, lu(conso, 12f, null))
    }

    @Test
    fun `dans les bulles - à côté de la puissance, relue chaque seconde, une seule fois au combiné`() {
        val bulles = BubbleInfo.choices()
        val rang = bulles.indexOf(ClusterInfo.LIVE_CONSUMPTION)
        assertEquals(RuleSignal.BATTERY_POWER.name, bulles[rang - 1])
        assertEquals(ClusterInfo.TRIP_AVERAGE, bulles[rang + 1])
        assertEquals(bulles.size, bulles.distinct().size)
        assertTrue(BubbleInfo.fast(ClusterInfo.LIVE_CONSUMPTION))
        assertEquals(1, ClusterInfo.choices().count { it == ClusterInfo.LIVE_CONSUMPTION })
    }

    @Test
    fun `la puissance d une bulle est lissée une fois par relevé, et repart à neuf après un trou`() {
        val l = com.mg4.control.model.LivePower()
        assertEquals(20f, l.add(20f, 1_000L)!!, 0f)
        assertEquals(30f, l.add(40f, 2_000L)!!, 0f)
        // Une deuxième bulle au même relevé : la même valeur, sans lisser deux fois.
        assertEquals(30f, l.add(44f, 2_050L)!!, 0f)
        // Illisible, puis un long trou : jamais une ancienne valeur.
        assertEquals(null, l.add(null, 3_000L))
        assertEquals(-12f, l.add(-12f, 4_000L)!!, 0f)
        assertEquals(50f, l.add(50f, 60_000L)!!, 0f)
    }

    private fun blocs(langue: String, kw: Float, kmh: Float, d: ClusterLayout): List<ClusterGaugeView.Bloc?> {
        LocaleHelper.setLanguage(app, langue)
        val loc = LocaleHelper.applyLocale(app)
        val lu = ClusterBlocks.Lecture(ClusterInfo.Trip(168f, 47.5f, 8.6f, 900f, kw), kmh, null, null, null)
        return ClusterBlocks.build(loc, d, lu, DistanceUnit.KM, AndroidRuleWords(loc), loc.resources.configuration.locales[0])
    }

    @Test
    fun `en récupération, la case prend sa couleur, sauf couleur choisie`() {
        val d = ClusterLayout(slots = listOf(conso, conso.copy(color = 0xFF00FF00.toInt())), regenColor = 0xFF112233.toInt())
        assertEquals(listOf(null, 0xFF00FF00.toInt()), blocs("fr", 18f, 100f, d).take(2).map { it?.couleur })
        assertEquals(listOf(0xFF112233.toInt(), 0xFF00FF00.toInt()), blocs("fr", -25f, 60f, d).take(2).map { it?.couleur })
        // À l'arrêt, le tiret n'a pas la couleur de la récupération.
        assertEquals(null, blocs("fr", -2f, 0f, d)[0]?.couleur)
    }

    @Test
    fun `capture when asked`() {
        val dossier = File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        val jauge = ClusterLayout(slots = listOf(ClusterBlock(RuleSignal.SPEED.name), ClusterBlock(ClusterInfo.POWER), conso,
            ClusterBlock(ClusterInfo.TRIP_AVERAGE)))
        val infos = ClusterLayout(slots = listOf(ClusterBlock(ClusterInfo.TRIP_AVERAGE), ClusterBlock(RuleSignal.SPEED.name), null, null,
            ClusterBlock(ClusterInfo.POWER, wide = true), null, conso.copy(wide = true), null, null, null), noGauge = true)
        val b = Bitmap.createBitmap(1590, 1060, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); c.drawColor(0xFF404040.toInt()); c.scale(2f, 2f)
        for ((y, m) in listOf(ClusterModule.POWER to jauge, ClusterModule.INFOS to infos).withIndex())
            for ((x, v) in listOf(Triple("fr", 18f, 100f), Triple("fr", -25f, 60f), Triple("de", 1.4f, 0f)).withIndex()) {
                val bl = blocs(v.first, v.second, v.third, m.second)
                val vue = ClusterGaugeView(LocaleHelper.applyLocale(app))
                val s = View.MeasureSpec.makeMeasureSpec(260, View.MeasureSpec.EXACTLY)
                vue.measure(s, s); vue.layout(0, 0, 260, 260)
                vue.montrer(ClusterGaugeView.Contenu(module = m.first, kw = v.second, kmh = v.third, pastille = null, moyenneWhKm = 168f,
                    recupWh = 900f, disposition = m.second, blocs = bl), 0L)
                val i = Bitmap.createBitmap(260, 260, Bitmap.Config.ARGB_8888); Canvas(i).also { it.drawColor(0xFF000000.toInt()); vue.draw(it) }
                c.drawBitmap(i, x * 265f, y * 265f, null)
            }
        File(dossier, "conso_direct.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
