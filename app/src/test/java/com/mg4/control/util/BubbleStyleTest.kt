package com.mg4.control.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.model.BubbleColors
import com.mg4.control.model.BubbleLook
import com.mg4.control.model.BubbleStyle
import com.mg4.control.model.BubbleStyles
import com.mg4.control.model.FloatingBar
import com.mg4.control.model.FloatingBars
import com.mg4.control.model.FloatingButton
import com.mg4.control.model.FloatingButtons
import com.mg4.control.model.FloatingPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Style commun des boutons et barres flottants (2026-12-22) : qui le suit, et rien ne change à la mise à jour. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class BubbleStyleTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val b = FloatingButton(id = "a", action = "HVAC_POPUP")
    private val vert = 0xFF22C55E.toInt()
    private val rouge = 0xFFF43F5E.toInt()

    @Before fun vider() {
        FloatingProfiles.flush(ctx)
        FloatingProfiles.editingId = null
        for (f in listOf("mg4_settings", "mg4_profiles")) ctx.getSharedPreferences(f, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun rendu(x: FloatingButton) = FloatingButtonSettings.styled(ctx, x)
        .let { listOf(it.color, BubbleLook.opacity(it), BubbleLook.fill(it), BubbleLook.border(it), BubbleLook.dims(it)) }

    @Test
    fun `un bouton d avant, sans reglage, suit le style commun et garde son allure`() {
        assertFalse(BubbleStyles.isOwn(b))
        assertEquals(listOf(BubbleColors.DEFAULT, 90, BubbleLook.FILL_DARK, true, false), rendu(b))
        // L'ancienne « Couleur des bulles » devient la couleur commune.
        ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE).edit().putInt("floating_color", vert).commit()
        assertEquals(vert, rendu(b)[0])
        assertEquals(vert, FloatingButtonSettings.commonStyle(ctx).color)
        // La largeur fixe n'est pas du style : elle n'en fait pas un bouton personnalisé.
        assertFalse(BubbleStyles.isOwn(b.copy(widthDp = 120)))
    }

    @Test
    fun `un bouton d avant, regle, reste tel quel quand le style commun change`() {
        val regle = b.copy(opacity = 35)
        assertTrue(BubbleStyles.isOwn(regle))
        val avant = rendu(regle)
        FloatingButtonSettings.setCommonStyle(ctx, BubbleStyle(rouge, 100, BubbleLook.FILL_BLACK, false, true))
        assertEquals("sans couleur à lui, il suivait déjà la couleur générale", listOf(rouge) + avant.drop(1), rendu(regle))
        assertEquals(listOf(rouge, 100, BubbleLook.FILL_BLACK, false, true), rendu(b))
        assertEquals(listOf(rouge, 100, BubbleLook.FILL_BLACK, false, true), rendu(FloatingBars.look(FloatingBar(id = "x"))))
    }

    @Test
    fun `personnaliser part du style commun, y revenir l efface`() {
        FloatingButtonSettings.setCommonStyle(ctx, BubbleStyle(rouge, 50, BubbleLook.FILL_TINT, false, null))
        val perso = BubbleStyles.own(b, FloatingButtonSettings.commonStyle(ctx))
        assertTrue(BubbleStyles.isOwn(perso))
        assertEquals(rendu(b), rendu(perso))
        FloatingButtonSettings.setCommonStyle(ctx, BubbleStyle())
        assertEquals("il a désormais le sien", listOf(rouge, 50, BubbleLook.FILL_TINT, false, false), rendu(perso))
        val commun = BubbleStyles.common(perso)
        assertFalse(BubbleStyles.isOwn(commun))
        assertEquals(rendu(b), rendu(commun))
        // Personnalisé sans écart avec les valeurs d'origine : reste personnalisé.
        assertTrue(BubbleStyles.isOwn(BubbleStyles.own(b, BubbleStyle())))
        // Mêmes règles pour une barre.
        val barre = BubbleStyles.own(FloatingBar(id = "x"), BubbleStyle(vert))
        assertTrue(BubbleStyles.isOwn(barre))
        assertEquals(vert, rendu(FloatingBars.look(barre))[0])
        assertFalse(BubbleStyles.isOwn(BubbleStyles.common(barre)))
    }

    @Test
    fun `dupliquer un bouton, a cote de l original`() {
        val a = FloatingButtonSettings.add(ctx, "HVAC_POPUP")
        FloatingButtonSettings.add(ctx, "AA_CARPLAY")
        FloatingButtonSettings.update(ctx, a.copy(bold = true, y = 0.4f, places = mapOf("app" to FloatingPlace(0f, 0f))))
        val c = FloatingButtonSettings.duplicate(ctx, a.id)!!
        assertEquals(listOf(a.id, c.id), FloatingButtonSettings.buttons(ctx).take(2).map { it.id })
        assertNotEquals(a.id, c.id)
        assertEquals(true, c.bold)
        assertNull("ses places à elle", c.places)
        assertTrue("visible, pas posée sur l'original", c.y > 0.45f)
        // Dans la barre du haut : la première place libre.
        FloatingButtonSettings.update(ctx, c.copy(topBar = true, x = 0.5f))
        assertEquals(FloatingButtons.TOP_AUTO, FloatingButtonSettings.duplicate(ctx, c.id)!!.x)
        // Autant de copies qu'on veut, jamais posées l'une sur l'autre.
        repeat(10) { FloatingButtonSettings.duplicate(ctx, a.id) }
        val places = FloatingButtonSettings.buttons(ctx).filter { it.topBar != true }.map { it.x to it.y }
        assertEquals(12, places.size)
        for (i in places.indices) for (j in 0 until i) assertTrue("${places[i]} sur ${places[j]}",
            kotlin.math.abs(places[i].first - places[j].first) > 0.05f || kotlin.math.abs(places[i].second - places[j].second) > 0.05f)
        assertNull("bouton disparu", FloatingButtonSettings.duplicate(ctx, "inconnu"))
    }

    @Test
    fun `dupliquer une barre`() {
        val a = FloatingButtonSettings.addBar(ctx, "HVAC_POPUP")
        val c = FloatingButtonSettings.duplicateBar(ctx, a.id)!!
        assertEquals(listOf(a.id, c.id), FloatingButtonSettings.bars(ctx).map { it.id })
        assertNotEquals("icônes à elle", a.items!![0].id, c.items!![0].id)
        assertTrue(a.y != c.y && c.y in 0.05f..0.95f)
        val d = FloatingButtonSettings.duplicateBar(ctx, a.id)!!
        assertTrue("deux copies de la même barre", d.y != c.y && d.y != a.y)
    }
}
