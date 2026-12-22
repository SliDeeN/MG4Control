package com.mg4.control.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.model.DriveMode
import com.mg4.control.model.DrivingProfile
import com.mg4.control.model.FloatingPlace
import com.mg4.control.model.RegenLevel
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
