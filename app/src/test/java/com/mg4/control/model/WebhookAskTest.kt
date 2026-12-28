package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Issue #303 : webhook qui demande une valeur à l'envoi, balises {value} {date} {tomorrow}, jeton Bearer. */
class WebhookAskTest {

    private val jour = LocalDate.of(2026, 12, 31)
    private val w = CustomShortcut(id = "w", name = "Chauffage demain", kind = CustomKind.WEBHOOK.key,
        url = "https://maison.example/api/departure", body = """{"date":"{tomorrow}","time":"{value}"}""")

    @Test
    fun `le corps de l issue 303 reçoit la date de demain et l heure choisie`() {
        assertEquals("""{"date":"2027-01-01","time":"07:30"}""",
            CustomShortcuts.fillBody(w.body, "07:30", jour))
    }

    @Test
    fun `date du jour, et valeur échappée dans un corps JSON`() {
        assertEquals("""{"d":"2026-12-31","t":"a \"b\" \\ c\nd"}""",
            CustomShortcuts.fillBody("""{"d":"{date}","t":"{value}"}""", "a \"b\" \\ c\nd", jour))
    }

    @Test
    fun `un corps texte reçoit la valeur telle quelle`() {
        assertEquals("""chauffer à "7h" le 2027-01-01""",
            CustomShortcuts.fillBody("""chauffer à {value} le {tomorrow}""", "\"7h\"", jour))
    }

    @Test
    fun `l adresse reçoit la valeur encodée`() {
        assertEquals("https://h/set?t=07%3A30&d=2026-12-31&j=2027-01-01",
            CustomShortcuts.fillUrl("https://h/set?t={value}&d={date}&j={tomorrow}", "07:30", jour))
        assertEquals("https://h/x?n=a+b%26c", CustomShortcuts.fillUrl("https://h/x?n={value}", "a b&c", jour))
    }

    @Test
    fun `sans valeur demandée, la balise value reste telle quelle`() {
        assertEquals("""{"v":"{value}","d":"2026-12-31"}""",
            CustomShortcuts.fillBody("""{"v":"{value}","d":"{date}"}""", null, jour))
        assertNull(CustomShortcuts.fillBody(null, "x", jour))
    }

    @Test
    fun `type de valeur demandée`() {
        assertNull(CustomShortcuts.askOf(w))
        assertEquals(WebhookAsk.TIME, CustomShortcuts.askOf(w.copy(ask = "time")))
        assertEquals(WebhookAsk.NUMBER, CustomShortcuts.askOf(w.copy(ask = "number")))
        assertEquals(WebhookAsk.TEXT, CustomShortcuts.askOf(w.copy(ask = "text")))
        assertNull(CustomShortcuts.askOf(w.copy(ask = "inconnu")))
        // Seul un webhook demande une valeur.
        assertNull(CustomShortcuts.askOf(w.copy(kind = CustomKind.LINK.key, ask = "time")))
    }

    @Test
    fun `valeur proposée - la dernière envoyée si elle convient, sinon une valeur par défaut`() {
        val h = w.copy(ask = "time")
        assertEquals("07:00", CustomShortcuts.initialValue(h))
        assertEquals("06:45", CustomShortcuts.initialValue(h.copy(lastValue = "06:45")))
        assertEquals("07:00", CustomShortcuts.initialValue(h.copy(lastValue = "25:00")))
        assertEquals("07:00", CustomShortcuts.initialValue(h.copy(lastValue = "abc")))
        val n = w.copy(ask = "number")
        assertEquals("0", CustomShortcuts.initialValue(n))
        assertEquals("21.5", CustomShortcuts.initialValue(n.copy(lastValue = "21.5")))
        assertEquals("0", CustomShortcuts.initialValue(n.copy(lastValue = "vingt")))
        assertEquals("", CustomShortcuts.initialValue(w.copy(ask = "text")))
        assertEquals("salut", CustomShortcuts.initialValue(w.copy(ask = "text", lastValue = "salut")))
    }

    @Test
    fun `heure et nombre valides`() {
        assertTrue(CustomShortcuts.valueValid(WebhookAsk.TIME, "00:00"))
        assertTrue(CustomShortcuts.valueValid(WebhookAsk.TIME, "23:55"))
        assertFalse(CustomShortcuts.valueValid(WebhookAsk.TIME, "7:00"))
        assertFalse(CustomShortcuts.valueValid(WebhookAsk.TIME, "24:00"))
        assertTrue(CustomShortcuts.valueValid(WebhookAsk.NUMBER, "-3"))
        assertTrue(CustomShortcuts.valueValid(WebhookAsk.NUMBER, "2.5"))
        assertFalse(CustomShortcuts.valueValid(WebhookAsk.NUMBER, "2,5"))
        assertFalse(CustomShortcuts.valueValid(WebhookAsk.NUMBER, ""))
        assertTrue(CustomShortcuts.valueValid(WebhookAsk.TEXT, "x"))
        assertFalse(CustomShortcuts.valueValid(WebhookAsk.TEXT, "  "))
    }

    @Test
    fun `jeton - en-tête Bearer, vide ignoré, retour à la ligne refusé`() {
        assertNull(CustomShortcuts.authorization(w))
        assertNull(CustomShortcuts.authorization(w.copy(token = "  ")))
        assertEquals("Bearer abc-123_XYZ", CustomShortcuts.authorization(w.copy(token = " abc-123_XYZ ")))
        assertNull(CustomShortcuts.problem(w.copy(token = "abc.def")) { false })
        assertEquals(CustomShortcuts.Problem.TOKEN, CustomShortcuts.problem(w.copy(token = "abc\r\nX-Evil: 1")) { false })
        assertEquals(CustomShortcuts.Problem.TOKEN, CustomShortcuts.problem(w.copy(token = "a b")) { false })
    }

    @Test
    fun `heure - pas de 5 minutes, sur la grille, en boucle`() {
        assertEquals(7 * 60 + 5, CustomShortcuts.stepMinutes(7 * 60, 1, 5))
        assertEquals(7 * 60 + 5, CustomShortcuts.stepMinutes(7 * 60 + 10, -1, 5))
        // Une heure hors grille (06:47) se range d'abord sur la grille.
        assertEquals(6 * 60 + 50, CustomShortcuts.stepMinutes(6 * 60 + 47, 1, 5))
        assertEquals(6 * 60 + 45, CustomShortcuts.stepMinutes(6 * 60 + 47, -1, 5))
        // Les minutes tournent sans toucher à l'heure.
        assertEquals(7 * 60, CustomShortcuts.stepMinutes(7 * 60 + 55, 1, 5))
        assertEquals(7 * 60 + 55, CustomShortcuts.stepMinutes(7 * 60, -1, 5))
    }
}
