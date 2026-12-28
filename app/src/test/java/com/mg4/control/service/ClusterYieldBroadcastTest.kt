package com.mg4.control.service

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.model.MG4LinkYield
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** MG4Radio pose aussi sa pochette sur le combiné (1.6.6-beta.6, 2026-12-25) : même demande que MG4Link. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ClusterYieldBroadcastTest {

    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    private fun envoyees(hidden: Boolean, page: String): List<List<Any?>> {
        val avant = shadowOf(app).broadcastIntents.size
        ClusterModuleOverlay.envoyerCession(app, MG4LinkYield.Envoi(hidden, page))
        return shadowOf(app).broadcastIntents.drop(avant)
            .map { listOf(it.action, it.`package`, it.getBooleanExtra("hidden", !hidden), it.getStringExtra("page")) }
    }

    @Test
    fun `la page musique est demandee, puis rendue, aux deux`() {
        for (hidden in listOf(true, false)) assertEquals(
            listOf("com.allgo.app.androidauto", "com.saicmotor.radio").map { listOf("com.allgo.app.androidauto.CLUSTER_YIELD", it, hidden, "media") },
            envoyees(hidden, "media"))
    }

    @Test
    fun `la navigation, a MG4Link seul`() {
        assertEquals(listOf(listOf("com.allgo.app.androidauto.CLUSTER_YIELD", "com.allgo.app.androidauto", true, "navigation")),
            envoyees(true, "navigation"))
    }
}
