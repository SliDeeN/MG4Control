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

/** MG4Radio (1.6.6-beta.6, 2026-12-25) et MG4Dash (2026-12-29) posent aussi une pochette sur le combiné, MG4Play (2026-12-31) une carte et une pochette : même demande que MG4Link. */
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
    fun `la page musique est demandee, puis rendue, aux quatre`() {
        for (hidden in listOf(true, false)) assertEquals(
            listOf("com.allgo.app.androidauto", "com.allgo.carplay.service", "com.saicmotor.radio", "app.mg4dash").map { listOf("com.allgo.app.androidauto.CLUSTER_YIELD", it, hidden, "media") },
            envoyees(hidden, "media"))
    }

    @Test
    fun `la navigation, a MG4Link et a MG4Play`() {
        for (hidden in listOf(true, false)) assertEquals(
            listOf("com.allgo.app.androidauto", "com.allgo.carplay.service").map { listOf("com.allgo.app.androidauto.CLUSTER_YIELD", it, hidden, "navigation") },
            envoyees(hidden, "navigation"))
    }
}
