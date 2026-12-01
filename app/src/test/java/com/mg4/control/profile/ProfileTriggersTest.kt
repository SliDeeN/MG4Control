package com.mg4.control.profile

import com.mg4.control.hardware.MG4Hardware.CarIgnitionItem.ACCESSORY
import com.mg4.control.hardware.MG4Hardware.CarIgnitionItem.CRANK
import com.mg4.control.hardware.MG4Hardware.CarIgnitionItem.OFF
import com.mg4.control.hardware.MG4Hardware.CarIgnitionItem.RUN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Quand le profil s'applique tout seul (2026-12-01, sa demande). Les suites d'événements sont celles
 * des journaux de voiture : RUN arrive au contact, AVANT le vrai READY ; sur SWI133, CRANK puis un
 * second RUN précèdent le READY de moins d'une seconde.
 */
class ProfileTriggersTest {

    private var moment = ProfileMoment.BOTH
    private var profilClim = false
    private var readyLu: Boolean? = false
    private val faits = mutableListOf<String>()
    private val enAttente = mutableListOf<Pair<Long, () -> Unit>>()

    private val t = ProfileTriggers(
        moment = { moment },
        anyProfileWritesClimate = { profilClim },
        readyKnown = { readyLu != null },
        later = { ms, action -> enAttente += ms to action },
        apply = { faits += "profil $it" },
        climate = { faits += "clim $it" },
    )

    /** Exécute tout ce qui attend jusqu'à [ms] compris, dans l'ordre. */
    private fun passer(ms: Long = 1_000) {
        val dus = enAttente.filter { it.first <= ms }.sortedBy { it.first }
        enAttente.removeAll(dus)
        dus.forEach { it.second() }
    }

    private fun contact(vararg etats: Int) = etats.forEach { t.onIgnition(it); passer() }
    private fun ready(oui: Boolean, premiere: Boolean = false) {
        readyLu = oui
        t.onReady(oui, premiere)
        passer()
    }

    private val profils get() = faits.filter { it.startsWith("profil") }

    // ── Démarrage et READY : exactement comme avant ──────────────────────────

    @Test
    fun `par defaut, demarrage et chaque RUN, jamais le READY lui-meme`() {
        assertTrue(t.atServiceStart())
        contact(RUN)
        ready(false, premiere = true)
        contact(CRANK, RUN)
        ready(true)
        assertEquals(listOf("profil IGNITION_RUN", "clim IGNITION_RUN", "profil IGNITION_RUN", "clim IGNITION_RUN"), faits)
    }

    @Test
    fun `par defaut, deja en READY au demarrage, rien de plus qu'avant`() {
        contact(RUN)
        ready(true, premiere = true)
        assertEquals(listOf("profil IGNITION_RUN"), profils)
    }

    // ── READY uniquement ─────────────────────────────────────────────────────

    @Test
    fun `READY seul, rien avant le vrai READY`() {
        moment = ProfileMoment.READY
        assertFalse(t.atServiceStart())
        ready(false, premiere = true)
        contact(RUN, CRANK, RUN)
        assertTrue(profils.isEmpty())
        ready(true)
        assertEquals(listOf("profil READY"), profils)
    }

    @Test
    fun `READY seul, voiture deja en READY a la premiere lecture`() {
        moment = ProfileMoment.READY
        ready(true, premiere = true)
        contact(RUN)
        assertEquals(listOf("profil READY"), profils)
    }

    @Test
    fun `READY seul, reapplique a chaque READY du trajet`() {
        moment = ProfileMoment.READY
        ready(true); ready(false); contact(CRANK, RUN); ready(true)
        assertEquals(listOf("profil READY", "profil READY"), profils)
    }

    @Test
    fun `READY seul, une sortie de READY n'applique rien`() {
        moment = ProfileMoment.READY
        ready(false)
        assertTrue(faits.isEmpty())
    }

    @Test
    fun `READY seul, jamais lisible, le profil part quand meme 30 s apres le contact`() {
        moment = ProfileMoment.READY
        readyLu = null
        contact(RUN)
        assertTrue(profils.isEmpty())
        passer(ProfileTriggers.READY_UNREADABLE_MS)
        assertEquals(listOf("profil READY illisible"), profils)
    }

    @Test
    fun `READY seul, lu entre-temps, pas de repli`() {
        moment = ProfileMoment.READY
        readyLu = null
        contact(RUN)
        readyLu = false
        passer(ProfileTriggers.READY_UNREADABLE_MS)
        assertTrue(profils.isEmpty())
    }

    // ── Démarrage uniquement ─────────────────────────────────────────────────

    @Test
    fun `demarrage seul, le RUN qui precede le READY est ignore`() {
        moment = ProfileMoment.START
        assertTrue(t.atServiceStart())
        contact(RUN)
        assertEquals(listOf("profil IGNITION_RUN"), profils)
        contact(CRANK, RUN)
        ready(true); ready(false)
        contact(CRANK, RUN)
        ready(true)
        assertEquals(1, profils.size)
    }

    @Test
    fun `demarrage seul, le reveil de la voiture l'applique de nouveau`() {
        moment = ProfileMoment.START
        contact(RUN, OFF, RUN)
        assertEquals(2, profils.size)
        contact(OFF, ACCESSORY, RUN)
        assertEquals(3, profils.size)
    }

    @Test
    fun `demarrage seul, reveil avec le pied deja sur le frein`() {
        moment = ProfileMoment.START
        contact(RUN, OFF, CRANK, RUN)
        assertEquals(2, profils.size)
    }

    @Test
    fun `demarrage seul, l'automatisation AC garde son RUN`() {
        moment = ProfileMoment.START
        contact(RUN, CRANK, RUN)
        assertEquals(listOf("clim IGNITION_RUN", "clim IGNITION_RUN"), faits.filter { it.startsWith("clim") })
    }

    // ── Automatisation A/C : le profil qui règle la clim passe toujours avant ─

    @Test
    fun `READY seul, aucun profil ne regle la clim, l'automatisation AC ne change pas`() {
        moment = ProfileMoment.READY
        assertTrue(t.climateAtServiceStart())
        contact(RUN)
        ready(true)
        assertEquals(listOf("clim IGNITION_RUN", "profil READY"), faits)
    }

    @Test
    fun `READY seul, un profil regle la clim, l'automatisation AC attend le profil`() {
        moment = ProfileMoment.READY
        profilClim = true
        assertFalse(t.climateAtServiceStart())
        contact(RUN)
        assertTrue(faits.isEmpty())
        ready(true)
        assertEquals(listOf("profil READY", "clim READY"), faits)
    }

    @Test
    fun `les autres choix laissent l'automatisation AC au demarrage`() {
        profilClim = true
        for (m in listOf(ProfileMoment.BOTH, ProfileMoment.START)) {
            moment = m
            assertTrue(t.climateAtServiceStart())
        }
    }

    @Test
    fun `READY illisible, l'automatisation AC suit le profil`() {
        moment = ProfileMoment.READY
        profilClim = true
        readyLu = null
        contact(RUN)
        passer(ProfileTriggers.READY_UNREADABLE_MS)
        assertEquals(listOf("profil READY illisible", "clim READY illisible"), faits)
    }

    // ── Valeurs enregistrées ─────────────────────────────────────────────────

    @Test
    fun `valeur absente ou inconnue, comme avant`() {
        assertEquals(ProfileMoment.BOTH, ProfileMoment.of(null))
        assertEquals(ProfileMoment.BOTH, ProfileMoment.of("autre"))
        for (m in ProfileMoment.entries) assertEquals(m, ProfileMoment.of(m.key))
    }

    @Test
    fun `l'oubli du choix manuel ne joue qu'avec le READY`() {
        assertTrue(ProfileMoment.BOTH.usesReady)
        assertTrue(ProfileMoment.READY.usesReady)
        assertFalse(ProfileMoment.START.usesReady)
    }
}
