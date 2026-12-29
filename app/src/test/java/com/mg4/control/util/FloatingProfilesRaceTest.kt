package com.mg4.control.util

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.model.DriveMode
import com.mg4.control.model.DrivingProfile
import com.mg4.control.model.FloatingBar
import com.mg4.control.model.FloatingButton
import com.mg4.control.model.RegenLevel
import com.mg4.control.profile.ProfileManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Boutons et barres lus pendant que l'écrivain les enregistre dans leur profil (2026-12-29) : profil lu avant l'écriture,
 * attente regardée après, la lecture rendait la liste d'AVANT, et le changement suivant effaçait le dernier ajout. Vu
 * une fois sur une machine chargée ; ici l'écriture tombe à coup sûr au milieu de la lecture.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class FloatingProfilesRaceTest {

    private val app get() = ApplicationProvider.getApplicationContext<Context>()

    /** Enregistre tout ce qui attend au [quand]-ième accès aux réglages. */
    private inner class Interrompu(private val quand: Int) : ContextWrapper(app) {
        var acces = 0
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String?, mode: Int) =
            super.getSharedPreferences(name, mode).also { if (++acces == quand) FloatingProfiles.flush(app) }
    }

    @After fun ranger() { FloatingProfiles.flush(app); FloatingProfiles.editingId = null }

    @Test
    fun `une ecriture au milieu d'une lecture ne rend pas la liste d'avant`() {
        ProfileManager(app).save(DrivingProfile(id = "p", name = "p", driveMode = DriveMode.NORMAL, regenLevel = RegenLevel.MEDIUM))
        FloatingProfiles.editingId = "p"
        val temoin = Interrompu(0).also { FloatingProfiles.buttons(it) }.acces
        assertTrue("la lecture passe par les réglages", temoin >= 2)
        for (k in 1..temoin) {
            FloatingProfiles.save(app, listOf(FloatingButton(id = "b$k", action = "OPEN_APP")))
            assertEquals("bouton, écriture à l'accès $k", listOf("b$k"), FloatingProfiles.buttons(Interrompu(k))?.map { it.id })
            FloatingProfiles.saveBars(app, listOf(FloatingBar(id = "r$k")))
            assertEquals("barre, écriture à l'accès $k", listOf("r$k"), FloatingProfiles.bars(Interrompu(k))?.map { it.id })
        }
    }
}
