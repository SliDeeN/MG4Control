package com.mg4.control.hardware

import android.app.Application
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.api.ExternalApi
import com.mg4.control.automation.RuleWrites
import com.mg4.control.model.BubbleInfo
import com.mg4.control.model.ClusterInfo
import com.mg4.control.model.FloatingButtonStyle
import com.mg4.control.model.FloatingKind
import com.mg4.control.model.QuickEntry
import com.mg4.control.model.QuickTile
import com.mg4.control.model.RuleKeys
import com.mg4.control.model.RuleSignal
import com.mg4.control.service.FloatingButtonState
import com.mg4.control.service.MG4ControlService
import com.mg4.control.service.QuickSettingsOverlay
import com.mg4.control.service.QuickTiles
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.ui.InfoIcons
import com.mg4.control.ui.ShortcutCatalog
import com.mg4.control.util.FirmwareInfo
import com.mg4.control.util.FirmwareInfo.Gen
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
import org.robolectric.shadows.ShadowToast
import java.io.File

/** Issue #345 : son et vibration du maintien de voie, partout où un réglage se choisit. Images si CAPTURE_DIR. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
class LaneWarningsEverywhereTest {

    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val connus = Gen.entries - Gen.UNKNOWN
    private val actions = listOf(ShortcutAction.SOUND_WARNING, ShortcutAction.LANE_VIBRATION_TOGGLE)
    private val tuiles = listOf(QuickTile.LANE_SOUND, QuickTile.LANE_VIBRATION)
    private val signaux = listOf(RuleSignal.LANE_SOUND, RuleSignal.LANE_VIBRATION)

    private fun champ(cible: Class<*>, nom: String, valeur: Any?) {
        cible.getDeclaredField(nom).apply { isAccessible = true }.set(null, valeur)
    }

    /** La voiture, sur Alerte, son et vibration allumés. */
    private fun voiture(gen: Gen, mode: Int = 2): ElkVsmResultTest.Vsm345WithMode {
        val on = if (gen in listOf(Gen.SWI69, Gen.SWI131, Gen.SWI132)) 1 else 2
        val vsm = ElkVsmResultTest.Vsm345WithMode(mode, on)
        champ(FirmwareInfo::class.java, "cached", gen)
        champ(MG4Hardware::class.java, "sVsm", if (gen == Gen.SWI133) null else vsm)
        champ(MG4Hardware::class.java, "sVsm133", if (gen == Gen.SWI133) vsm else null)
        return vsm
    }

    @After
    fun nettoyer() {
        if (QuickSettingsOverlay.isShowing()) QuickSettingsOverlay.toggle(app)
        shadowOf(Looper.getMainLooper()).idle()
        for (c in listOf("sVsm", "sVsm133")) champ(MG4Hardware::class.java, c, null)
        champ(FirmwareInfo::class.java, "cached", null)
    }

    private fun attendre(quoi: String, vrai: () -> Boolean) {
        val fin = System.nanoTime() + 5_000_000_000L
        while (!vrai() && System.nanoTime() < fin) { Thread.sleep(15); shadowOf(Looper.getMainLooper()).idle() }
        assertTrue(quoi, vrai())
    }

    @Test
    fun `proposes partout, sur chaque firmware connu`() {
        for (g in connus) {
            voiture(g)
            val raccourcis = ShortcutCatalog.items(app).map { it.action }
            for (a in actions) {
                assertTrue("$g ${a.name}", a in raccourcis)
                assertEquals("$g ${a.name}", FloatingKind.TOGGLE, FloatingButtonStyle.kind(a))
                assertTrue(a.onWheel)
            }
            for (t in tuiles) assertTrue("$g ${t.name}", QuickTiles.disponible(t))
            for (s in signaux) {
                assertTrue("$g bulle ${s.name}", s.name in BubbleInfo.choices { InfoIcons.readable(it) })
                assertTrue("$g combiné ${s.name}", s.name in ClusterInfo.choices(InfoIcons::readable))
            }
        }
        assertTrue(RuleKeys.LANE_SOUND in RuleKeys.ALL && RuleKeys.LANE_VIBRATION in RuleKeys.ALL)
        champ(FirmwareInfo::class.java, "cached", Gen.UNKNOWN)
        assertTrue(ShortcutCatalog.items(app).none { it.action in actions })
        assertTrue(tuiles.none { QuickTiles.disponible(it) })
    }

    @Test
    fun `tuile, bulle et automatisation - lisent et ecrivent la voiture`() {
        for (g in connus) {
            val vsm = voiture(g)
            val off = vsm.son - 1
            assertEquals("$g", listOf(1, 1), tuiles.map { QuickTiles.lire(it) })
            assertEquals("$g", listOf(true, true), actions.map { a -> FloatingButtonState.bascule(a) { null } })
            assertTrue("$g", QuickTiles.ecrire(QuickTile.LANE_SOUND, 0))
            assertTrue("$g", RuleWrites.set(app, RuleKeys.LANE_VIBRATION, "0"))
            assertEquals("$g", off to off, vsm.son to vsm.vib)
            assertEquals("$g", listOf(0, 0), tuiles.map { QuickTiles.lire(it) })
            assertTrue("$g", RuleWrites.set(app, RuleKeys.LANE_SOUND, "1"))
            assertTrue("$g", QuickTiles.ecrire(QuickTile.LANE_VIBRATION, 1))
            assertEquals("$g", off + 1 to off + 1, vsm.son to vsm.vib)
        }
    }

    @Test
    fun `pas proposes par la voiture - inconnus, et rien ne s ecrit`() {
        for ((g, mode) in listOf(Gen.SWI133 to 5, Gen.SWI133 to 3, Gen.SWI133 to 1, Gen.SWI68 to 1, Gen.SWI131 to 1)) {
            val vsm = voiture(g, mode)
            val avant = vsm.son to vsm.vib
            assertEquals("$g $mode", listOf(null, null), tuiles.map { QuickTiles.lire(it) })
            assertEquals("$g $mode", listOf(null, null), actions.map { a -> FloatingButtonState.bascule(a) { null } })
            for (t in tuiles) {
                assertFalse("$g $mode", QuickTiles.ecrire(t, 0))
                assertEquals(R.string.lane_warning_unavailable, QuickTiles.refus(t))
            }
            for (k in listOf(RuleKeys.LANE_SOUND, RuleKeys.LANE_VIBRATION)) assertFalse("$g $mode", RuleWrites.set(app, k, "0"))
            assertEquals("$g $mode", avant, vsm.son to vsm.vib)
        }
        voiture(Gen.SWI68)
        assertEquals(R.string.quick_write_failed, QuickTiles.refus(QuickTile.LANE_SOUND))
    }

    @Test
    fun `raccourci - bascule, ou dit pourquoi il ne peut pas`() {
        val service = Robolectric.buildService(MG4ControlService::class.java).get()
        val appuyer = MG4ControlService::class.java.declaredMethods.single { it.name == "executeReadToggle" }.apply { isAccessible = true }
        fun appui(a: ShortcutAction) {
            val fini = java.util.concurrent.atomic.AtomicBoolean()
            Thread { kotlinx.coroutines.runBlocking { kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn<Any?> { c -> appuyer.invoke(service, a, c) } }; fini.set(true) }.start()
            attendre(a.name) { fini.get() }
        }
        val vsm = voiture(Gen.SWI133)
        appui(ShortcutAction.LANE_VIBRATION_TOGGLE)
        assertEquals(2 to 1, vsm.son to vsm.vib)
        appui(ShortcutAction.SOUND_WARNING)
        assertEquals(1 to 1, vsm.son to vsm.vib)
        assertEquals(0, ShadowToast.shownToastCount())
        vsm.mode = 5
        for (a in actions) {
            ShadowToast.reset()
            appui(a)
            attendre("message") { ShadowToast.getTextOfLatestToast() == app.getString(R.string.lane_warning_unavailable) }
        }
        assertEquals(1 to 1, vsm.son to vsm.vib)
    }

    @Test
    fun `les autres applications ne peuvent pas les changer`() {
        assertTrue(actions.all { it.name in ExternalApi.BLOCKED_ACTIONS })
        assertEquals(63, ShortcutAction.LANE_VIBRATION_TOGGLE.id)
        assertEquals(ShortcutAction.LANE_VIBRATION_TOGGLE, ShortcutAction.fromId(63))
    }

    private fun tout(v: View): List<View> =
        listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { tout(g.getChildAt(it)) } } ?: emptyList())

    @Test
    fun `Reglages rapides - un toucher bascule la vibration`() {
        val vsm = voiture(Gen.SWI133)
        QuickTiles.saveEntries(app, (listOf(QuickTile.ELK_MODE) + tuiles).map { QuickEntry.Reglage(it) })
        QuickSettingsOverlay.toggle(app)
        attendre("ouverte") { QuickSettingsOverlay.isShowing() }
        val racine = QuickSettingsOverlay::class.java.getDeclaredField("vue").apply { isAccessible = true }.get(QuickSettingsOverlay) as View
        val nom = app.getString(R.string.shortcuts_action_lane_vibration)
        fun case() = tout(racine).filter { v -> v.hasOnClickListeners() && tout(v).filterIsInstance<TextView>().any { it.text.toString() == nom } }.minByOrNull { tout(it).size }!!
        attendre("lue") { tout(case()).filterIsInstance<TextView>().any { it.text == "Oui" } }
        System.getenv("CAPTURE_DIR")?.let { d ->
            racine.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
            racine.layout(0, 0, 1920, 720)
            val b = android.graphics.Bitmap.createBitmap(1920, 720, android.graphics.Bitmap.Config.ARGB_8888)
            racine.draw(android.graphics.Canvas(b))
            File(d, "voie_4_reglages_rapides.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            val i = android.graphics.Bitmap.createBitmap(420, 240, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF1B2230.toInt()) }
            val c = ContextThemeWrapper(app, R.style.Theme_MG4Control)
            for ((x, t) in listOf(10 to 220, 260 to 64, 350 to 32)) AppCompatResources.getDrawable(c, R.drawable.ic_sym_lane_vibration)!!
                .apply { setBounds(x, 10, x + t, 10 + t); draw(android.graphics.Canvas(i)) }
            File(d, "voie_5_icone.png").outputStream().use { i.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        case().performClick()
        attendre("coupée") { vsm.vib == 1 }
        assertEquals("le son reste", 2, vsm.son)
        // Le mode change dans la même fenêtre : les deux tuiles suivent, sans la rouvrir.
        QuickSettingsOverlay::class.java.getDeclaredMethod("ecrire", QuickTile::class.java, Int::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(QuickSettingsOverlay, QuickTile.ELK_MODE, 5)
        attendre("plus proposées") { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200))
            tout(racine).filterIsInstance<TextView>().none { it.text == "Oui" || it.text == "Non" } }
    }
}
