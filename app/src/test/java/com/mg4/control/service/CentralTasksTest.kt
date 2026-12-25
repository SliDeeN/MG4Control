package com.mg4.control.service

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentName
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Les tâches de l'écran central, sans l'application du combiné (démarrage à froid, 2026-12-25). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CentralTasksTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()

    @Suppress("DEPRECATION")
    private fun taches(vararg paquets: String?) = shadowOf(ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager)
        .setTasks(paquets.mapIndexed { i, p ->
            ActivityManager.RunningTaskInfo().apply { id = i + 1; topActivity = p?.let { ComponentName(it, "$it.Main") } }
        })

    @Test
    fun `l application du combine n est jamais devant`() {
        taches("com.saicmotor.hmi.clusterprojection", "accueil", "musique")
        assertEquals("accueil", CentralTasks.front(ctx))
        assertEquals(listOf(2 to "accueil", 3 to "musique"), CentralTasks.recent(ctx))
    }

    @Test
    fun `sinon la plus recente`() {
        taches("musique", "com.saicmotor.hmi.clusterprojection", "accueil")
        assertEquals("musique", CentralTasks.front(ctx))
        assertEquals("où revenir : jamais le combiné", listOf(1 to "musique", 3 to "accueil"), CentralTasks.recent(ctx))
    }

    @Test
    fun `rien de lisible`() {
        taches()
        assertNull(CentralTasks.front(ctx))
        taches("com.saicmotor.hmi.clusterprojection")
        assertNull(CentralTasks.front(ctx))
        // Une tâche sans activité en tête : inconnue, comme avant, plutôt que la suivante.
        taches(null, "accueil")
        assertNull(CentralTasks.front(ctx))
    }
}
