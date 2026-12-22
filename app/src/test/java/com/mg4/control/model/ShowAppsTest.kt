package com.mg4.control.model

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** « Afficher dans » d'un bouton ou d'une barre flottante (2026-12-22). */
class ShowAppsTest {

    private val aa = "com.allgo.app.androidauto"
    private val liste = listOf(aa, "com.waze", "com.abrp")

    @Test fun `everywhere by default, and when the app in front is unknown`() {
        assertTrue(ShowApps.visible(null, aa))
        assertTrue(ShowApps.visible(null, null))
        assertTrue(ShowApps.visible(ShowIn(only = true, apps = listOf(aa)), null))
        assertNull(Gson().fromJson("""{"id":"a","action":"X"}""", FloatingButton::class.java).showIn)
    }

    @Test fun `unticked apps hide it, and an app installed later shows it`() {
        val r = ShowApps.rule(ticked = setOf(aa, "com.abrp"), candidates = liste, only = false)
        assertTrue(ShowApps.visible(r, aa))
        assertFalse(ShowApps.visible(r, "com.waze"))
        assertTrue(ShowApps.visible(r, "com.installee.apres"))
        assertEquals(setOf(aa, "com.abrp"), ShowApps.ticked(r, liste))
    }

    @Test fun `after untick all, only the ticked apps count, even for an app installed later`() {
        val r = ShowApps.rule(ticked = setOf(aa), candidates = liste, only = true)
        assertTrue(ShowApps.visible(r, aa))
        assertFalse(ShowApps.visible(r, "com.waze"))
        assertFalse(ShowApps.visible(r, "com.installee.apres"))
        assertEquals(setOf(aa), ShowApps.ticked(r, liste))
    }

    @Test fun `everything ticked is everywhere, nothing ticked is nowhere`() {
        assertNull(ShowApps.rule(liste.toSet(), liste, only = false))
        assertNull(ShowApps.rule(liste.toSet(), liste, only = true))
        for (only in listOf(true, false)) {
            val r = ShowApps.rule(emptySet(), liste, only)
            assertFalse(ShowApps.visible(r, aa))
            assertFalse("tout décoché une à une : nulle part aussi", ShowApps.visible(r, "com.installee.apres"))
        }
    }

    @Test fun `projections, MG4Control, the home screen, then installed apps by name`() {
        val l = ShowApps.candidates(
            projections = listOf(aa to "Android Auto", "com.allgo.carplay.service" to "CarPlay"),
            home = listOf("com.saic.launcher" to "Accueil"),
            launchable = listOf("com.waze" to "Waze", "com.mg4.control" to "MG4Control", "com.abrp" to "ABRP",
                "com.waze" to "Waze", aa to "AA", "com.saic.launcher" to "Launcher"),
            self = "com.mg4.control")
        assertEquals(listOf("Android Auto", "CarPlay", "MG4Control", "Accueil", "ABRP", "Waze"), l.map { it.second })
    }

    @Test fun `the summary names what is short to name`() {
        fun resume(ticked: Set<String>) = ShowApps.summary(ticked, liste.map { it to it.substringAfterLast('.') },
            everywhere = "partout", nowhere = "nulle part", except = { "partout sauf $it" }, count = { "applications : $it" })
        assertEquals("partout", resume(liste.toSet()))
        assertEquals("nulle part", resume(emptySet()))
        assertEquals("androidauto", resume(setOf(aa)))
        assertEquals("partout sauf waze", resume(setOf(aa, "com.abrp")))
        val dix = (1..10).map { "p$it" to "n$it" }
        fun long(n: Int) = ShowApps.summary((1..n).map { "p$it" }.toSet(), dix, "partout", "nulle part", { "sauf $it" }, { "applications : $it" })
        assertEquals("n1, n2", long(2))
        assertEquals("applications : 5", long(5))
        assertEquals("sauf n9, n10", long(8))
    }
}
