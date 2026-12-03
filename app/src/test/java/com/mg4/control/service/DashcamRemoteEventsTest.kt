package com.mg4.control.service

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.model.DashcamContract
import com.mg4.control.model.DashcamEventBoard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Réception des événements de l'application caméra par une vraie diffusion (2026-12-03) : même
 * récepteur que `RECORDING_STATE`, action `<préfixe>.action.SURVEILLANCE_EVENT`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DashcamRemoteEventsTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val prefixe = "com.mg4mod.view360.action."
    private fun champ(nom: String) = DashcamRemote.javaClass.getDeclaredField(nom).apply { isAccessible = true }
    private fun methode(nom: String, vararg types: Class<*>) = DashcamRemote.javaClass.getDeclaredMethod(nom, *types).apply { isAccessible = true }
    private val tableau get() = champ("evenements").get(DashcamRemote) as DashcamEventBoard

    @Before
    fun ecouter() {
        champ("actif").setBoolean(DashcamRemote, true)
        champ("requete").set(DashcamRemote, "mg4c-42")
        champ("appContext").set(DashcamRemote, ctx)
        val c = DashcamContract.Commands("com.mg4mod.view360", prefixe, "S", "T", null, null)
        methode("ecouter", Context::class.java, DashcamContract.Commands::class.java).invoke(DashcamRemote, ctx, c)
    }

    @After
    fun arreter() {
        methode("arreterEcoute").invoke(DashcamRemote)
        champ("actif").setBoolean(DashcamRemote, false)
        tableau.reset()
    }

    private fun diffuser(i: Intent) {
        ctx.sendBroadcast(i.setPackage(ctx.packageName))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun evenement(id: String, requete: String = "mg4c-42") = Intent(prefixe + "SURVEILLANCE_EVENT")
        .putExtra("protocol", 1).putExtra("event_id", id).putExtra("type", "person").putExtra("side", "left")
        .putExtra("level", "medium").putExtra("score", 80).putExtra("distance_m", 2.3f)
        .putExtra("time_ms", System.currentTimeMillis()).putExtra("elapsed_ms", SystemClock.elapsedRealtime())
        .putExtra("full_rate_s", 30).putExtra("request_id", requete)

    @Test
    fun `un evenement diffuse est compte et devient la pastille`() {
        diffuser(evenement("e1"))
        assertEquals(1, DashcamRemote.evenements()!!.count)
        assertEquals("e1", DashcamRemote.evenements()!!.last!!.event.id)
    }

    @Test
    fun `un intrus ou un doublon ne compte pas`() {
        diffuser(evenement("x", requete = "autre"))
        assertNull(DashcamRemote.evenements())
        diffuser(evenement("e1"))
        diffuser(evenement("e1"))
        assertEquals(1, DashcamRemote.evenements()!!.count)
    }

    @Test
    fun `l'etat de l'application rattrape le compteur`() {
        diffuser(evenement("e1"))
        diffuser(Intent(prefixe + "RECORDING_STATE").putExtra("state", "started").putExtra("request_id", "mg4c-42")
            .putExtra("events_supported", true).putExtra("event_count", 4))
        assertEquals(4, DashcamRemote.evenements()!!.count)
        // L'état d'une autre requête ne compte pas.
        diffuser(Intent(prefixe + "RECORDING_STATE").putExtra("state", "started").putExtra("request_id", "vieux")
            .putExtra("events_supported", true).putExtra("event_count", 9))
        assertEquals(4, DashcamRemote.evenements()!!.count)
    }

    @Test
    fun `hors seance, rien n'est montre`() {
        diffuser(evenement("e1"))
        champ("actif").setBoolean(DashcamRemote, false)
        assertNull(DashcamRemote.evenements())
    }
}
