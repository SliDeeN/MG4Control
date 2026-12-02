package com.mg4.control.automation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.hardware.MG4Hardware
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** « Garder l'A/C coupé » (#208) ne doit pas recouper un A/C que MG4Control vient de demander (2026-11-29). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AcKeepOffTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val coupe = MG4Hardware.EtatAc(power = true, ac = false, auto = false, degivrage = false)

    @After
    fun rendre() {
        AcKeepOff.acDemande()
        AcKeepOff.setOn(ctx, false)
    }

    @Test
    fun `une consigne ecrite A-C coupe prevoit de le recouper`() {
        AcKeepOff.setOn(ctx, true)
        AcKeepOff.avantConsigne(coupe)
        assertTrue(AcKeepOff.aRecouper)
    }

    @Test
    fun `demander l'A-C annule ce recoupage`() {
        AcKeepOff.setOn(ctx, true)
        AcKeepOff.avantConsigne(coupe)
        MG4Hardware.setClimateAc(true)
        assertFalse(AcKeepOff.aRecouper)
    }

    @Test
    fun `couper l'A-C ne l'annule pas`() {
        AcKeepOff.setOn(ctx, true)
        AcKeepOff.avantConsigne(coupe)
        MG4Hardware.setClimateAc(false)
        assertTrue(AcKeepOff.aRecouper)
    }
}
