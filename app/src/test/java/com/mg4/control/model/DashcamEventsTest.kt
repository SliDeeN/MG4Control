package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Événements de l'application caméra pendant la surveillance (2026-12-03, proposition du développeur
 * de Rivela 360, complétée par nos demandes : `reply_package`, `elapsed_ms`, `request_id` exigé).
 */
class DashcamEventsTest {

    private fun extras(vararg p: Pair<String, Any?>): (String) -> Any? = mapOf(*p)::get

    private val complet = extras(
        "protocol" to 1, "event_id" to "e1", "type" to "person", "side" to "left", "level" to "medium",
        "score" to 82, "distance_m" to 2.3f, "time_ms" to 1_700_000_000_000L, "elapsed_ms" to 50_000L,
        "full_rate_s" to 30, "request_id" to "mg4c-1",
    )

    // ── Lecture ──────────────────────────────────────────────────────────────

    @Test
    fun `un evenement complet se lit`() {
        val e = DashcamEvents.parse(complet)!!
        assertEquals("e1", e.id)
        assertEquals(DashcamEventType.PERSON, e.type)
        assertEquals(DashcamEventSide.LEFT, e.side)
        assertEquals(DashcamEventLevel.MEDIUM, e.level)
        assertEquals(2.3f, e.distanceM!!, 0.001f)
        assertEquals(50_000L, e.elapsedMs)
        assertEquals(30, e.fullRateS)
        assertEquals("mg4c-1", e.requestId)
    }

    @Test
    fun `les valeurs envoyees en texte se lisent aussi`() {
        val e = DashcamEvents.parse(extras("protocol" to "1", "event_id" to "e2", "type" to "Vehicle", "side" to "REAR",
            "level" to "high", "distance_m" to "5.0", "elapsed_ms" to "1000", "full_rate_s" to "20", "request_id" to "r"))!!
        assertEquals(DashcamEventType.VEHICLE, e.type)
        assertEquals(DashcamEventSide.REAR, e.side)
        assertEquals(5f, e.distanceM!!, 0.001f)
        assertEquals(1000L, e.elapsedMs)
        assertEquals(20, e.fullRateS)
    }

    @Test
    fun `distance inconnue, cote inconnu ou absent`() {
        val e = DashcamEvents.parse(extras("protocol" to 1, "event_id" to "e", "type" to "impact", "level" to "high",
            "distance_m" to -1f, "request_id" to "r"))!!
        assertNull(e.distanceM)
        assertEquals(DashcamEventSide.UNKNOWN, e.side)
        assertNull(e.elapsedMs)
    }

    @Test
    fun `type inconnu, protocole futur ou sans identifiant, ignore`() {
        assertNull(DashcamEvents.parse(extras("protocol" to 1, "event_id" to "e", "type" to "dragon", "request_id" to "r")))
        assertNull(DashcamEvents.parse(extras("protocol" to 2, "event_id" to "e", "type" to "person", "request_id" to "r")))
        assertNull(DashcamEvents.parse(extras("protocol" to 1, "type" to "person", "request_id" to "r")))
    }

    @Test
    fun `niveau inconnu vaut faible`() {
        val e = DashcamEvents.parse(extras("protocol" to 1, "event_id" to "e", "type" to "movement", "level" to "?", "request_id" to "r"))!!
        assertEquals(DashcamEventLevel.LOW, e.level)
    }

    // ── Acceptation ──────────────────────────────────────────────────────────

    @Test
    fun `la requete doit etre celle du START en cours`() {
        val e = DashcamEvents.parse(complet)!!
        assertTrue(DashcamEvents.accepts(e, "mg4c-1", nowElapsed = 60_000, nowWall = 1_700_000_010_000L))
        assertFalse(DashcamEvents.accepts(e, "mg4c-2", nowElapsed = 60_000, nowWall = 1_700_000_010_000L))
        assertFalse(DashcamEvents.accepts(e, null, nowElapsed = 60_000, nowWall = 1_700_000_010_000L))
        assertFalse(DashcamEvents.accepts(e.copy(requestId = ""), "", nowElapsed = 60_000, nowWall = 1_700_000_010_000L))
    }

    @Test
    fun `plus de 60 s, ignore - d'apres l'horloge depuis le demarrage`() {
        val e = DashcamEvents.parse(complet)!!
        assertTrue(DashcamEvents.accepts(e, "mg4c-1", nowElapsed = 110_000, nowWall = 0))
        assertFalse(DashcamEvents.accepts(e, "mg4c-1", nowElapsed = 110_001, nowWall = 0))
        // L'horloge murale qui saute au réveil ne compte pas quand elapsed_ms est là.
        assertTrue(DashcamEvents.accepts(e, "mg4c-1", nowElapsed = 51_000, nowWall = 1_500_000_000_000L))
    }

    @Test
    fun `sans elapsed_ms, l'heure murale decide`() {
        val e = DashcamEvents.parse(complet)!!.copy(elapsedMs = null)
        assertTrue(DashcamEvents.accepts(e, "mg4c-1", nowElapsed = 0, nowWall = 1_700_000_059_000L))
        assertFalse(DashcamEvents.accepts(e, "mg4c-1", nowElapsed = 0, nowWall = 1_700_000_061_000L))
    }

    @Test
    fun `sans aucune heure, accepte`() {
        val e = DashcamEvents.parse(complet)!!.copy(elapsedMs = null, timeMs = null)
        assertTrue(DashcamEvents.accepts(e, "mg4c-1", nowElapsed = 0, nowWall = 0))
    }

    // ── Tableau : compteur, dernier événement, mise en évidence ──────────────

    private fun ev(id: String, type: DashcamEventType = DashcamEventType.PERSON, level: DashcamEventLevel = DashcamEventLevel.MEDIUM,
                   fullRate: Int = 30) =
        DashcamEvent(id, type, DashcamEventSide.LEFT, level, null, null, null, fullRate, "r")

    @Test
    fun `compteur, dernier evenement et doublon`() {
        val b = DashcamEventBoard()
        assertTrue(b.add(ev("a"), nowMs = 1_000, minuteOfDay = 600))
        assertTrue(b.add(ev("b"), nowMs = 2_000, minuteOfDay = 601))
        assertFalse(b.add(ev("b"), nowMs = 3_000, minuteOfDay = 601))
        assertEquals(2, b.count)
        assertEquals("b", b.last!!.event.id)
        assertEquals(601, b.last!!.minuteOfDay)
    }

    @Test
    fun `mise en evidence pendant full_rate_s, 30 s au plus, 30 s si inconnu`() {
        val b = DashcamEventBoard()
        b.add(ev("a", fullRate = 10), nowMs = 0, minuteOfDay = 0)
        assertTrue(b.highlighted(9_999))
        assertFalse(b.highlighted(10_000))
        b.add(ev("b", fullRate = 120), nowMs = 20_000, minuteOfDay = 0)
        assertTrue(b.highlighted(49_999))
        assertFalse(b.highlighted(50_000))
        b.add(ev("c", fullRate = -1), nowMs = 100_000, minuteOfDay = 0)
        assertTrue(b.highlighted(129_999))
    }

    @Test
    fun `un evenement plus faible ne remplace pas un plus fort encore en evidence`() {
        val b = DashcamEventBoard()
        b.add(ev("choc", DashcamEventType.IMPACT, DashcamEventLevel.HIGH), nowMs = 0, minuteOfDay = 0)
        b.add(ev("mvt", DashcamEventType.MOVEMENT, DashcamEventLevel.LOW), nowMs = 5_000, minuteOfDay = 0)
        assertEquals("choc", b.last!!.event.id)
        assertEquals(2, b.count)
        // Fini la mise en évidence : le suivant prend la place.
        b.add(ev("mvt2", DashcamEventType.MOVEMENT, DashcamEventLevel.LOW), nowMs = 31_000, minuteOfDay = 0)
        assertEquals("mvt2", b.last!!.event.id)
    }

    @Test
    fun `le choc fait clignoter le cadre 3 s`() {
        val b = DashcamEventBoard()
        b.add(ev("p"), nowMs = 0, minuteOfDay = 0)
        assertFalse(b.flashing(100))
        b.add(ev("c", DashcamEventType.IMPACT, DashcamEventLevel.HIGH), nowMs = 1_000, minuteOfDay = 0)
        assertTrue(b.flashing(3_999))
        assertFalse(b.flashing(4_000))
    }

    @Test
    fun `l'etat de l'application rattrape le compteur, jamais vers le bas`() {
        val b = DashcamEventBoard()
        b.add(ev("a"), nowMs = 0, minuteOfDay = 0)
        b.catchUp(5)
        assertEquals(5, b.count)
        b.catchUp(2)
        assertEquals(5, b.count)
        b.reset()
        assertEquals(0, b.count)
        assertNull(b.last)
    }

    // ── Texte de la pastille ─────────────────────────────────────────────────

    private val mots: (String) -> String = { it }

    @Test
    fun `texte - type, cote, distance, heure`() {
        val e = DashcamEvent("e", DashcamEventType.PERSON, DashcamEventSide.LEFT, DashcamEventLevel.MEDIUM, 80, 2.3f, null, 30, "r")
        assertEquals("person · side_left · ~2 · 22:14", DashcamEvents.label(e, mots, { "~$it" }, "22:14"))
    }

    @Test
    fun `texte - le choc donne sa force, pas de cote inconnu ni de distance inconnue`() {
        val e = DashcamEvent("e", DashcamEventType.IMPACT, DashcamEventSide.UNKNOWN, DashcamEventLevel.HIGH, -1, null, null, 30, "r")
        assertEquals("impact · level_high · 22:16", DashcamEvents.label(e, mots, { "~$it" }, "22:16"))
    }

    @Test
    fun `texte - distance arrondie au metre, 1 m au moins`() {
        val e = DashcamEvent("e", DashcamEventType.VEHICLE, DashcamEventSide.REAR, DashcamEventLevel.LOW, null, 0.4f, null, 30, "r")
        assertEquals("vehicle · side_rear · ~1 · 8:00", DashcamEvents.label(e, mots, { "~$it" }, "8:00"))
    }

    @Test
    fun `chaque type a sa couleur, le choc en rouge`() {
        assertNotNull(DashcamEvents.colorKey(DashcamEventType.PERSON))
        assertEquals("impact", DashcamEvents.colorKey(DashcamEventType.IMPACT))
        assertEquals(DashcamEvents.colorKey(DashcamEventType.VEHICLE), DashcamEvents.colorKey(DashcamEventType.MOVEMENT))
    }

    // ── Bilan de fin (2026-12-03) ────────────────────────────────────────────

    @Test
    fun `l'historique garde tout, du plus recent au plus ancien, 50 au plus`() {
        val b = DashcamEventBoard()
        b.add(ev("choc", DashcamEventType.IMPACT, DashcamEventLevel.HIGH), nowMs = 0, minuteOfDay = 600)
        b.add(ev("mvt", DashcamEventType.MOVEMENT, DashcamEventLevel.LOW), nowMs = 1_000, minuteOfDay = 601)
        assertEquals(listOf("mvt", "choc"), b.history.map { it.event.id })
        for (i in 0 until 60) b.add(ev("e$i"), nowMs = 100_000L + i, minuteOfDay = 700)
        assertEquals(50, b.history.size)
        assertEquals("e59", b.history.first().event.id)
        assertEquals(62, b.count)
        b.reset()
        assertTrue(b.history.isEmpty())
    }

    private fun bilan(count: Int, vararg types: DashcamEventType, fin: PreClimateEnd = PreClimateEnd.UNLOCKED) =
        DashcamEventReport(camping = false, startMinute = 21 * 60 + 40, endMinute = 23 * 60 + 12, end = fin, count = count,
            events = types.mapIndexed { i, t -> DashcamEventBoard.Last(ev("e$i", t), 22 * 60) }, appName = "Rivela 360",
            appPackage = "com.mg4mod.view360")

    @Test
    fun `le bilan compte par famille et dit ce qui n'est pas detaille`() {
        val r = bilan(7, DashcamEventType.IMPACT, DashcamEventType.PERSON, DashcamEventType.PERSON,
            DashcamEventType.VEHICLE, DashcamEventType.MOVEMENT)
        assertEquals(1, r.impacts)
        assertEquals(2, r.persons)
        assertEquals(2, r.motions)
        assertEquals(2, r.hidden)
    }

    @Test
    fun `la fenetre s'ouvre s'il y a eu un evenement, jamais pour une annulation`() {
        assertTrue(DashcamEventReport.shows(PreClimateEnd.UNLOCKED, 1))
        assertTrue(DashcamEventReport.shows(PreClimateEnd.DONE, 3))
        assertTrue(DashcamEventReport.shows(PreClimateEnd.DRIVING, 3))
        assertFalse(DashcamEventReport.shows(PreClimateEnd.UNLOCKED, 0))
        assertFalse(DashcamEventReport.shows(PreClimateEnd.CANCELLED, 3))
    }

    @Test
    fun `pas en roulant - attendre l'arret, vitesse illisible comptee comme a l'arret`() {
        assertTrue(DashcamEventReport.mustWait(40f))
        assertTrue(DashcamEventReport.mustWait(3.5f))
        assertFalse(DashcamEventReport.mustWait(3f))
        assertFalse(DashcamEventReport.mustWait(0f))
        assertFalse(DashcamEventReport.mustWait(null))
    }

    // ── Alerte dissuasive (2026-12-03) ───────────────────────────────────────

    private fun evx(type: DashcamEventType, distance: Float?, level: DashcamEventLevel = DashcamEventLevel.MEDIUM, id: String = "x", rate: Int = 30) =
        DashcamEvent(id, type, DashcamEventSide.LEFT, level, null, distance, null, rate, "r")

    @Test
    fun `l alerte - un choc ou une personne tout pres, jamais un vehicule ni un mouvement`() {
        assertTrue(DashcamEvents.isAlert(evx(DashcamEventType.IMPACT, null, DashcamEventLevel.LOW)))
        assertTrue(DashcamEvents.isAlert(evx(DashcamEventType.PERSON, 1.5f)))
        assertTrue(DashcamEvents.isAlert(evx(DashcamEventType.PERSON, 2f)))
        assertFalse(DashcamEvents.isAlert(evx(DashcamEventType.PERSON, 2.6f, DashcamEventLevel.HIGH)))
        assertTrue("distance inconnue, confiance forte", DashcamEvents.isAlert(evx(DashcamEventType.PERSON, null, DashcamEventLevel.HIGH)))
        assertFalse(DashcamEvents.isAlert(evx(DashcamEventType.PERSON, null, DashcamEventLevel.MEDIUM)))
        assertFalse(DashcamEvents.isAlert(evx(DashcamEventType.VEHICLE, 0.5f, DashcamEventLevel.HIGH)))
        assertFalse(DashcamEvents.isAlert(evx(DashcamEventType.MOVEMENT, 0.5f, DashcamEventLevel.HIGH)))
    }

    @Test
    fun `l'alerte dure full_rate_s, 30 s au plus, et se ferme d'un toucher`() {
        val b = DashcamEventBoard()
        b.add(evx(DashcamEventType.VEHICLE, 1f, id = "v"), nowMs = 0, minuteOfDay = 0)
        assertNull("pas d'alerte pour un véhicule", b.alert(100))
        b.add(evx(DashcamEventType.PERSON, 1f, id = "p", rate = 20), nowMs = 1_000, minuteOfDay = 0)
        assertEquals("p", b.alert(20_999)!!.event.id)
        assertEquals(10, b.alertSecondsLeft(11_000))
        assertNull(b.alert(21_000))
        b.add(evx(DashcamEventType.IMPACT, null, id = "c", rate = 90), nowMs = 30_000, minuteOfDay = 0)
        assertEquals("c", b.alert(59_999)!!.event.id)
        b.dismissAlert()
        assertNull(b.alert(31_000))
        // Un nouvel événement sérieux la relance.
        b.add(evx(DashcamEventType.PERSON, 0.8f, id = "p2"), nowMs = 40_000, minuteOfDay = 0)
        assertEquals("p2", b.alert(40_001)!!.event.id)
        b.reset()
        assertNull(b.alert(40_002))
    }
}
