package com.mg4.control.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.model.DriveMode
import com.mg4.control.model.DrivingProfile
import com.mg4.control.model.FloatingPlace
import com.mg4.control.model.RegenLevel
import com.mg4.control.model.ShowIn
import com.mg4.control.profile.ProfileManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Issue #328 : enregistrement des barres, avec ou sans profil. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class FloatingBarStoreTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    @Before fun vider() {
        FloatingProfiles.flush(ctx)
        FloatingProfiles.editingId = null
        for (f in listOf("mg4_settings", "mg4_profiles")) ctx.getSharedPreferences(f, Context.MODE_PRIVATE).edit().clear().commit()
    }
    @After fun fin() = vider()

    private fun profil(id: String) = DrivingProfile(id = id, name = id, driveMode = DriveMode.NORMAL, regenLevel = RegenLevel.MEDIUM)

    @Test
    fun `sans profil, les barres communes`() {
        val b = FloatingButtonSettings.addBar(ctx, "HVAC_POPUP")
        assertEquals(listOf(b), FloatingButtonSettings.bars(ctx))
        assertTrue(b.items!!.single().iconContent == true)
        FloatingButtonSettings.removeBar(ctx, b.id)
        assertTrue(FloatingButtonSettings.bars(ctx).isEmpty())
    }

    @Test
    fun `chaque profil a les siennes, copiees avec ses bulles`() {
        val pm = ProfileManager(ctx)
        pm.save(profil("a")); pm.save(profil("b"))
        FloatingProfiles.editingId = "a"
        val bulle = FloatingButtonSettings.add(ctx, "AA_CARPLAY")!!
        val barre = FloatingButtonSettings.addBar(ctx, "HVAC_POPUP")
        FloatingButtonSettings.updateBar(ctx, barre.copy(vertical = true))
        FloatingProfiles.editingId = "b"
        assertTrue(FloatingButtonSettings.bars(ctx).isEmpty())
        FloatingProfiles.copyTo(ctx, "a", listOf("b"))
        assertEquals(true, FloatingButtonSettings.bars(ctx).single().vertical)
        assertEquals(1, FloatingButtonSettings.buttons(ctx).size)
        // Les deux ont été écrits dans le profil, pas seulement gardés en mémoire.
        val a = ProfileManager(ctx).getById("a")!!
        assertEquals(bulle.id, a.floating!!.buttons!!.single().id)
        assertEquals(barre.id, a.floating!!.bars!!.single().id)
        assertEquals(2, FloatingProfiles.allButtonsOf(a).size)
    }

    /** L'ancienne option « Masquer les boutons dans… », commune à tous : reprise sur chaque élément. */
    @Test
    fun `les applications masquees d avant sont decochees partout, une seule fois`() {
        val pm = ProfileManager(ctx)
        pm.save(profil("a")); pm.save(profil("b"))
        for (p in listOf("a", "b")) {
            FloatingProfiles.editingId = p
            FloatingButtonSettings.add(ctx, "AA_CARPLAY")
            FloatingButtonSettings.addBar(ctx, "HVAC_POPUP")
        }
        val propre = ShowIn(only = true, apps = listOf("com.waze"))
        FloatingButtonSettings.update(ctx, FloatingButtonSettings.buttons(ctx).single().copy(showIn = propre))
        FloatingProfiles.flush(ctx)
        val prefs = ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE)
        fun regles() = listOf("a", "b").map { ProfileManager(ctx).getById(it)!!.floating!! }
            .map { it.buttons!!.single().showIn to it.bars!!.single().showIn }

        // Option coupée : la liste ne valait rien, elle est oubliée.
        prefs.edit().putBoolean("floating_hide_apps_on", false).putStringSet("floating_hide_apps", setOf("com.abrp")).commit()
        FloatingProfiles.migrateHideApps(ctx)
        assertEquals(listOf(null to null, propre to null), regles())
        assertFalse(prefs.contains("floating_hide_apps"))

        prefs.edit().putBoolean("floating_hide_apps_on", true).putStringSet("floating_hide_apps", setOf("com.abrp", "app.aa")).commit()
        FloatingProfiles.migrateHideApps(ctx)
        val reprise = ShowIn(apps = listOf("app.aa", "com.abrp"))
        assertEquals(listOf(reprise to reprise, propre to reprise), regles())
        assertFalse(prefs.contains("floating_hide_apps_on") || prefs.contains("floating_hide_apps"))
    }

    @Test
    fun `sans profil, les elements communs les reprennent aussi`() {
        FloatingButtonSettings.add(ctx, "AA_CARPLAY")
        FloatingButtonSettings.addBar(ctx, "HVAC_POPUP")
        ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE).edit()
            .putBoolean("floating_hide_apps_on", true).putStringSet("floating_hide_apps", setOf("app.aa")).commit()
        FloatingProfiles.migrateHideApps(ctx)
        assertEquals(ShowIn(apps = listOf("app.aa")), FloatingButtonSettings.buttons(ctx).single().showIn)
        assertEquals(ShowIn(apps = listOf("app.aa")), FloatingButtonSettings.bars(ctx).single().showIn)
    }

    @Test
    fun `reinitialiser oublie les places retenues`() {
        val places = mapOf("com.allgo.aa" to FloatingPlace(0.1f, 0.1f))
        val bulle = FloatingButtonSettings.add(ctx, "AA_CARPLAY")!!
        FloatingButtonSettings.update(ctx, bulle.copy(x = 0.1f, places = places))
        val barre = FloatingButtonSettings.addBar(ctx, "HVAC_POPUP")
        FloatingButtonSettings.updateBar(ctx, barre.copy(x = 0.1f, y = 0.1f, places = places))
        FloatingButtonSettings.resetPositions(ctx)
        assertNull(FloatingButtonSettings.buttons(ctx).single().places)
        // Une bulle de la barre du haut revient sur l'écran, avec les autres.
        FloatingButtonSettings.update(ctx, FloatingButtonSettings.buttons(ctx).single().copy(topBar = true, x = 0.1f))
        FloatingButtonSettings.resetPositions(ctx)
        assertNull(FloatingButtonSettings.buttons(ctx).single().topBar)
        assertEquals(0.92f, FloatingButtonSettings.buttons(ctx).single().x)
        val b = FloatingButtonSettings.bars(ctx).single()
        assertNull(b.places)
        assertFalse(b.x == 0.1f && b.y == 0.1f)
    }
}
