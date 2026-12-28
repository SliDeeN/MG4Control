package com.mg4.control.model

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bouton ↔ barre (2026-12-24) : rien ne se perd au passage, et ce qui ne change pas de type ne bouge pas. */
class FloatingMergeTest {

    private val aa = "com.allgo.aa"
    /** Un bouton dont tout est réglé. */
    private val regle = FloatingButton(id = "b", action = "OPEN_CUSTOM_APP", actionLabel = "Waze", customTitle = "GPS", size = 73, textSp = 22,
        x = 0.3f, y = 0.02f, topBar = true, bold = true, customId = "com.waze", color = 0xFF22C55E.toInt(), opacity = 40, fill = BubbleLook.FILL_BLACK,
        border = false, dimIdle = true, widthDp = 180, ownStyle = true, places = mapOf(aa to FloatingPlace(0.9f, 0.1f)),
        showIn = ShowIn(only = true, apps = listOf(aa)), pos = 2)
    private val plus = FloatingButton(id = "p", action = "HVAC_POPUP", actionLabel = "Pop-up HVAC", iconContent = true)

    private fun seul(b: FloatingBar, rang: Int) = FloatingMerge.toButton(b.copy(items = listOf(b.items!![rang])))!!

    @Test
    fun `aller et retour, le bouton est exactement le meme`() {
        val formes = listOf(regle, regle.copy(ownStyle = null, color = null, opacity = null, fill = null, border = null, dimIdle = null),
            regle.copy(info = "SOC"), regle.copy(info = "SOC", infoStyle = "icon", tapAction = false), regle.copy(info = "SOC", infoStyle = "value"),
            regle.copy(info = "TRIP_ENERGY", unit = "wh", net = true, period = "boot", action = "", tapAction = false),
            regle.copy(iconContent = true, icon = "sym:home"), regle.copy(iconContent = true, iconTitle = true, icon = "app:com.waze"),
            FloatingButton(id = "simple", action = "OPEN_APP"))
        for (b in formes) for (size in listOf(0, 1, 33, 50, 99, 100)) {
            val x = b.copy(size = size)
            assertEquals(x, seul(FloatingMerge.toBar(x, plus), 0))
            // Et par l'enregistrement, comme dans un profil.
            val relue = Gson().fromJson(Gson().toJson(FloatingMerge.toBar(x, plus)), FloatingBar::class.java)
            assertEquals(x, seul(relue, 0))
        }
    }

    @Test
    fun `la barre prend la place, le style et les applications du bouton`() {
        val b = FloatingMerge.toBar(regle, plus)
        assertEquals("b", b.id)
        assertEquals(listOf("b", "p"), b.items!!.map { it.id })
        assertEquals(FloatingPlaces.last(regle), FloatingPlaces.last(b))
        assertEquals(regle.places, b.places)
        assertEquals(regle.showIn, b.showIn)
        assertEquals(BubbleStyles.of(regle), BubbleStyles.of(b))
        assertEquals(BubbleStyles.isOwn(regle), BubbleStyles.isOwn(b))
        assertNull(b.vertical)
        assertNull("rien en double sur l'élément", b.items!![0].places ?: b.items!![0].showIn ?: b.items!![0].color)
    }

    @Test
    fun `celui qui reste devient le bouton, a la place de la barre`() {
        val b = FloatingMerge.toBar(regle, plus).copy(x = 0.7f, y = 0.6f, topBar = null)
        val r = seul(b, 1)
        assertEquals("b" to "HVAC_POPUP", r.id to r.action)
        assertEquals(0.7f to 0.6f, r.x to r.y)
        assertTrue("reste une icône, celle de son raccourci", BubbleIcon.isIcon(r) && r.icon == BubbleIcon.ACTION)
        val info = seul(b.copy(items = listOf(plus, FloatingButton(id = "i", action = "", info = "VOLUME", tapAction = false))), 1)
        assertEquals("comme dans la barre", BubbleInfo.STYLE_ICON, BubbleInfo.style(info))
        assertEquals(false, info.tapAction)
        // L'affichage choisi dans la barre suit aussi.
        assertEquals(BubbleInfo.STYLE_VALUE, BubbleInfo.style(seul(b.copy(items = listOf(plus, FloatingButton(id = "i", action = "", info = "SOC", infoStyle = "value"))), 1)))
        assertNull(FloatingMerge.toButton(b))
        assertNull(FloatingMerge.toButton(b.copy(items = null)))
    }

    @Test
    fun `tailles qui se repondent`() {
        assertEquals("par défaut des deux côtés", FloatingBars.SIZE_DEFAULT, FloatingMerge.barSize(FloatingButtons.SIZE_DEFAULT))
        assertNull(FloatingMerge.toBar(regle.copy(size = FloatingButtons.SIZE_DEFAULT), plus).sizeDp)
        assertEquals(FloatingButtons.SIZE_DEFAULT, FloatingMerge.buttonSize(FloatingBars.SIZE_DEFAULT))
        for (s in 0..100) assertTrue(FloatingMerge.barSize(s) in FloatingBars.SIZE_MIN..FloatingBars.SIZE_MAX)
        for (d in FloatingBars.SIZE_MIN..FloatingBars.SIZE_MAX) assertTrue(FloatingMerge.buttonSize(d) in 0..100)
        // La taille changée dans la barre l'emporte sur celle d'avant.
        assertEquals(100, seul(FloatingMerge.toBar(regle, plus).copy(sizeDp = 96), 0).size)
    }

    @Test
    fun `l ordre de la liste`() {
        val b = listOf("a", "b", "c").map { FloatingButton(id = it, action = "OPEN_APP") }
        val r = listOf(FloatingBar(id = "x", items = listOf(plus)))
        assertEquals("sans rang : les boutons, puis les barres", listOf("a", "b", "c", "x"), FloatingMerge.order(b, r))
        // « b » devient une barre : même place.
        val (b2, r2) = FloatingMerge.ranked(b.filter { it.id != "b" }, r + FloatingMerge.toBar(b[1], plus), listOf("a", "b", "c", "x"))
        assertEquals(listOf("a", "b", "c", "x"), FloatingMerge.order(b2, r2))
        // Un nouveau va à la fin, une copie à côté de l'original.
        assertEquals(listOf("a", "b", "c", "x", "neuf"), FloatingMerge.order(b2 + FloatingButton(id = "neuf", action = "OPEN_APP"), r2))
        assertEquals(listOf("a", "copie", "b", "c", "x"), FloatingMerge.order(listOf(b2[0], b2[0].copy(id = "copie"), b2[1]), r2))
    }
}
