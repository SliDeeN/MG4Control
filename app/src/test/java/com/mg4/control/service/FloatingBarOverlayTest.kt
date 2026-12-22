package com.mg4.control.service

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.model.FloatingBar
import com.mg4.control.model.FloatingPlace
import com.mg4.control.util.FloatingButtonSettings
import com.mg4.control.util.FloatingProfiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowWindowManagerImpl
import java.time.Duration

/** Issue #328 (2026-12-22) : la barre à l'écran — toucher, écart sans action, place par application. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class FloatingBarOverlayTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val lecteur get() = FloatingButtonsOverlay::class.java.getDeclaredMethod("getLecteur")
        .apply { isAccessible = true }.invoke(FloatingButtonsOverlay) as Handler

    @Before fun vider() {
        FloatingProfiles.editingId = null
        for (f in listOf("mg4_settings", "mg4_profiles")) ctx.getSharedPreferences(f, Context.MODE_PRIVATE).edit().clear().commit()
        FloatingButtonSettings.setHideInReverse(ctx, false)
    }

    @After fun retirer() {
        ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE).edit().clear().commit()
        poser()
    }

    private fun attendre(ms: Long = 0) {
        // Les deux fils se répondent : quelques allers-retours.
        repeat(3) {
            shadowOf(lecteur.looper).idleFor(Duration.ofMillis(if (it == 0) ms else 0))
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun poser() { FloatingButtonsOverlay.refresh(ctx); attendre() }

    @Suppress("DEPRECATION")
    private fun premierPlan(paquet: String) {
        val t = ActivityManager.RunningTaskInfo().apply { topActivity = ComponentName(paquet, "$paquet.Main") }
        shadowOf(ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).setTasks(listOf(t))
    }

    private fun fenetres(): List<View> {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return Shadow.extract<ShadowWindowManagerImpl>(wm).views
    }

    private fun params(v: View) = v.layoutParams as WindowManager.LayoutParams

    /** Vue posée et mise en page : Robolectric n'affiche pas la fenêtre lui-même. */
    private fun fenetre(titre: String): View = fenetres().last { params(it).title.toString() == titre }.also {
        it.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        it.layout(0, 0, it.measuredWidth, it.measuredHeight)
    }

    private fun toucher(v: View, action: Int, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(t, t, action, x, y, 0)
        v.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun appuiCourt(v: View, x: Float, y: Float) {
        while (shadowOf(ctx).nextStartedService != null) Unit
        toucher(v, MotionEvent.ACTION_DOWN, x, y)
        toucher(v, MotionEvent.ACTION_UP, x, y)
    }

    private fun glisser(v: View, dx: Float, dy: Float) {
        toucher(v, MotionEvent.ACTION_DOWN, 20f, 20f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        toucher(v, MotionEvent.ACTION_MOVE, 20f + dx, 20f + dy)
        toucher(v, MotionEvent.ACTION_UP, 20f + dx, 20f + dy)
        attendre()
    }

    private fun barre(): FloatingBar {
        val b = FloatingButtonSettings.addBar(ctx, "HVAC_POPUP")
        return b.copy(items = b.items!! + FloatingButtonSettings.barIcon("QUICK_SETTINGS"), x = 0.5f, y = 0.5f)
            .also { FloatingButtonSettings.updateBar(ctx, it) }
    }

    @Test
    fun `chaque icone lance la sienne, l ecart ne lance rien`() {
        val b = barre()
        poser()
        val v = fenetre(BARRE)
        assertEquals(180, v.width)
        assertEquals(88, v.height)
        appuiCourt(v, 40f, 44f)
        val i = shadowOf(ctx).nextStartedService
        assertEquals("HVAC_POPUP", i.getStringExtra(MG4ControlService.EXTRA_ADV_ACTION))
        assertEquals("floating:${b.items!![0].id}", i.getStringExtra(MG4ControlService.EXTRA_ADV_SLOT))
        appuiCourt(v, 90f, 44f)
        assertNull(shadowOf(ctx).nextStartedService)
        appuiCourt(v, 130f, 44f)
        assertEquals("QUICK_SETTINGS", shadowOf(ctx).nextStartedService.getStringExtra(MG4ControlService.EXTRA_ADV_ACTION))
    }

    @Test
    fun `la barre retrouve sa place dans chaque application`() {
        barre()
        premierPlan("app.un")
        poser()
        val v = fenetre(BARRE)
        glisser(v, -300f, -200f)
        val un = params(v).x to params(v).y
        assertNull("un déplacement ne lance rien", shadowOf(ctx).nextStartedService?.getStringExtra(MG4ControlService.EXTRA_ADV_ACTION))

        premierPlan("app.deux"); attendre(1_100)
        assertEquals("jamais déplacée ici : la dernière place", un, params(v).x to params(v).y)
        glisser(v, 500f, 300f)
        val deux = params(v).x to params(v).y
        assertTrue(deux != un)

        premierPlan("app.un"); attendre(1_100)
        assertEquals(un, params(v).x to params(v).y)
        premierPlan("app.trois"); attendre(1_100)
        assertEquals(deux, params(v).x to params(v).y)

        // Retenues dans les réglages, et reprises à la pose suivante.
        val lue = FloatingButtonSettings.bars(ctx).single()
        assertEquals(setOf("app.un", "app.deux"), lue.places!!.keys)
        premierPlan("app.un")
        poser()
        assertEquals(un, fenetre(BARRE).let { params(it).x to params(it).y })
    }

    @Test
    fun `une bulle aussi retrouve sa place`() {
        val b = FloatingButtonSettings.add(ctx, "HVAC_POPUP")!!
        FloatingButtonSettings.update(ctx, b.copy(x = 0.5f, y = 0.5f, places = mapOf("app.un" to FloatingPlace(0.2f, 0.2f))))
        premierPlan("app.un")
        poser()
        val v = fenetre(BULLE)
        val un = params(v).x
        premierPlan("app.deux"); attendre(1_100)
        assertTrue(params(v).x > un + 400)
        premierPlan("app.un"); attendre(1_100)
        assertEquals(un, params(v).x)
    }

    @Test
    fun `masquee dans les applications choisies, comme les bulles`() {
        barre()
        FloatingButtonSettings.setHideInAppsOn(ctx, true)
        FloatingButtonSettings.setHideApps(ctx, setOf("app.un"))
        premierPlan("app.un")
        poser()
        val v = fenetre(BARRE)
        assertEquals(View.GONE, v.visibility)
        premierPlan("app.deux"); attendre(1_100)
        assertEquals(View.VISIBLE, v.visibility)
        assertNotNull(v)
    }

    private companion object {
        const val BARRE = "MG4Control barre flottante"
        const val BULLE = "MG4Control bouton flottant"
    }
}
