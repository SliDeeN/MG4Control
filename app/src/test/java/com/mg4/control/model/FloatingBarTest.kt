package com.mg4.control.model

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Issue #328 (2026-12-22) : barres flottantes à plusieurs icônes, et place retenue par application. */
class FloatingBarTest {

    private fun icone(id: String) = FloatingButton(id = id, action = "HVAC_POPUP", iconContent = true)
    private fun barre(n: Int, vertical: Boolean? = null, taille: Int? = null, ecart: Int? = null) =
        FloatingBar(id = "b", items = (1..n).map { icone("i$it") }, vertical = vertical, sizeDp = taille, gapDp = ecart)

    private val aa = "com.allgo.aa"
    private val launcher = "com.saic.launcher"

    // ── Place par application ──

    @Test
    fun `sans place retenue, la derniere place sert partout`() {
        assertEquals(FloatingPlace(0.3f, 0.1f), FloatingPlaces.of(FloatingPlace(0.3f, 0.1f), null, aa))
        assertEquals(FloatingPlace(0.3f, 0.1f), FloatingPlaces.of(FloatingPlace(0.3f, 0.1f), mapOf(launcher to FloatingPlace(0f, 0f)), null))
    }

    @Test
    fun `chaque application garde la sienne, les autres prennent la derniere`() {
        var places = FloatingPlaces.moved(null, aa, FloatingPlace(0.9f, 0.1f))
        places = FloatingPlaces.moved(places, launcher, FloatingPlace(0.1f, 0.1f))
        assertEquals(FloatingPlace(0.9f, 0.1f), FloatingPlaces.of(FloatingPlace(0.1f, 0.1f), places, aa))
        assertEquals(FloatingPlace(0.1f, 0.1f), FloatingPlaces.of(FloatingPlace(0.1f, 0.1f), places, launcher))
        assertEquals(FloatingPlace(0.1f, 0.1f), FloatingPlaces.of(FloatingPlace(0.1f, 0.1f), places, "com.waze"))
    }

    @Test
    fun `application inconnue au lacher, rien de retenu`() {
        assertNull(FloatingPlaces.moved(null, null, FloatingPlace(0.5f, 0.5f)))
    }

    @Test
    fun `entrer dans la barre du haut et en sortir`() {
        // Entre au-dessus du milieu de la barre (36 px), n'en sort que sous elle : pas de va-et-vient.
        assertFalse(FloatingButtons.inBarWhileMoving(20f, 36, inBar = false))
        assertTrue(FloatingButtons.inBarWhileMoving(17f, 36, inBar = false))
        assertTrue(FloatingButtons.inBarWhileMoving(30f, 36, inBar = true))
        assertFalse(FloatingButtons.inBarWhileMoving(37f, 36, inBar = true))
    }

    @Test
    fun `une bulle a une place, dans la barre ou sur l ecran`() {
        val haut = FloatingPlace(0.4f, 0.02f, top = true)
        val b = FloatingPlaces.at(icone("a"), haut)
        assertEquals(true, b.topBar)
        assertEquals(haut, FloatingPlaces.last(b))
        assertNull(FloatingPlaces.at(b, FloatingPlace(0.4f, 0.5f)).topBar)
        val barre = FloatingPlaces.at(barre(2), haut)
        assertEquals(haut, FloatingPlaces.last(barre))
    }

    @Test
    fun `largeur disponible, menu affiche ou masque`() {
        assertEquals("menu affiché", 1760, FloatingButtons.usableWidth(1760, 1760, 1920))
        assertEquals("plein écran", 1920, FloatingButtons.usableWidth(1920, 1760, 1920))
        // Mesure absente ou impossible : la taille annoncée par Android.
        for (faux in listOf(0, 900, 2_500)) assertEquals(1760, FloatingButtons.usableWidth(faux, 1760, 1920))
    }

    // ── Taille et place à l'écran ──

    @Test
    fun `reglages par defaut et bornes`() {
        assertEquals(60, FloatingBars.size(barre(1)))
        assertEquals(32, FloatingBars.gap(barre(1)))
        assertEquals(44, FloatingBars.size(barre(1, taille = 10)))
        assertEquals(96, FloatingBars.size(barre(1, taille = 200)))
        assertEquals(12, FloatingBars.gap(barre(1, ecart = 0)))
        assertEquals(64, FloatingBars.gap(barre(1, ecart = 99)))
    }

    @Test
    fun `longueur, icones possibles et refus quand ca ne rentre pas`() {
        // 4 × 60 + 3 × 32 + 2 × 14
        assertEquals(364, FloatingBars.lengthDp(barre(4)))
        assertEquals(88, FloatingBars.thicknessDp(barre(4)))
        val l = 1820; val h = 684
        for (b in listOf(barre(4), barre(4, vertical = true), barre(4, taille = 96, ecart = 64))) {
            val n = FloatingBars.maxItems(b, l, h)
            assertTrue(FloatingBars.fits(b.copy(items = (1..n).map { icone("$it") }), l, h))
            assertFalse(FloatingBars.fits(b.copy(items = (1..n + 1).map { icone("$it") }), l, h))
        }
        // En vertical, la hauteur commande.
        assertEquals(7, FloatingBars.maxItems(barre(1, vertical = true), l, h))
    }

    // ── Toucher ──

    @Test
    fun `l ecart entre deux icones ne declenche rien`() {
        val b = barre(3)
        assertNull(FloatingBars.hit(b, 10f, 40f))
        assertEquals(0, FloatingBars.hit(b, 14f, 40f))
        assertEquals(0, FloatingBars.hit(b, 73f, 40f))
        assertNull(FloatingBars.hit(b, 90f, 40f))
        assertEquals(1, FloatingBars.hit(b, 106f, 40f))
        assertEquals(2, FloatingBars.hit(b, 220f, 40f))
        assertNull(FloatingBars.hit(b, 262f, 40f))
        assertNull(FloatingBars.hit(b, 40f, 5f))
        // En vertical, les deux axes sont échangés.
        assertEquals(1, FloatingBars.hit(b.copy(vertical = true), 40f, 106f))
        assertNull(FloatingBars.hit(b.copy(vertical = true), 40f, 90f))
    }

    // ── Icônes ──

    @Test
    fun `deplacer et retirer une icone`() {
        val b = barre(3)
        assertEquals(listOf("i2", "i1", "i3"), FloatingBars.move(b, 1, -1).items!!.map { it.id })
        assertEquals(listOf("i1", "i3", "i2"), FloatingBars.move(b, 1, 1).items!!.map { it.id })
        assertEquals(b, FloatingBars.move(b, 0, -1))
        assertEquals(b, FloatingBars.move(b, 2, 1))
        assertEquals(listOf("i1", "i3"), FloatingBars.without(b, 1)!!.items!!.map { it.id })
        assertNull("une barre garde au moins une icône", FloatingBars.without(barre(1), 0))
    }

    @Test
    fun `l allure de la barre se lit comme celle d une bulle`() {
        val b = barre(2).copy(color = 0xFF00FF00.toInt(), opacity = 40, fill = BubbleLook.FILL_BLACK, border = false, dimIdle = true)
        val a = FloatingBars.look(b)
        assertEquals(0xFF00FF00.toInt(), a.color)
        assertEquals(40, BubbleLook.opacity(a))
        assertEquals(BubbleLook.FILL_BLACK, BubbleLook.fill(a))
        assertFalse(BubbleLook.border(a))
        assertTrue(BubbleLook.dims(a))
    }

    // ── Profils ──

    private fun profil(floating: FloatingSet? = null) =
        DrivingProfile(id = "p", name = "p", driveMode = DriveMode.NORMAL, regenLevel = RegenLevel.MEDIUM, floating = floating)

    @Test
    fun `un jeu d avant la fonction se relit sans barre ni place`() {
        val json = """{"buttons":[{"id":"a","action":"HVAC_POPUP","actionLabel":"","size":50,"textSp":16,"x":0.3,"y":0.5}]}"""
        val p = profil(Gson().fromJson(json, FloatingSet::class.java))
        assertTrue(FloatingSets.barsOf(p).isEmpty())
        assertNull(FloatingSets.buttonsOf(p).single().places)
    }

    @Test
    fun `les barres survivent a l enregistrement, sans limite de nombre, et gardent les bulles`() {
        val huit = (1..8).map { barre(3).copy(id = "b$it", places = mapOf(aa to FloatingPlace(0.12f, 0.9f))) }
        val p = FloatingSets.withBars(FloatingSets.withButtons(profil(), listOf(icone("seule"))), huit)
        val relu = Gson().fromJson(Gson().toJson(p), DrivingProfile::class.java)
        assertEquals(huit, FloatingSets.barsOf(relu))
        assertEquals("seule", FloatingSets.buttonsOf(relu).single().id)
    }

    @Test
    fun `copiees vers un autre profil, barres et icones ont des identifiants neufs`() {
        var n = 0
        val source = barre(2)
        val copie = FloatingSets.copyOfBars(listOf(source)) { "neuf${n++}" }.single()
        assertNotEquals(source.id, copie.id)
        assertTrue(copie.items!!.none { c -> source.items!!.any { it.id == c.id } })
        assertEquals(source.items!!.map { it.action }, copie.items!!.map { it.action })
    }

    // ── Informations (2026-12-24) ──

    private fun info(id: String, style: String? = null) = FloatingButton(id = id, action = "", info = "SOC", infoStyle = style, tapAction = false)
    /** Une information large de 130 dp ; les raccourcis restent carrés, quoi que dise la mesure. */
    private val large: CellWidth = { _, _ -> 130 }
    private fun mixte(vertical: Boolean? = null) = FloatingBar(id = "b", items = listOf(icone("a"), info("i"), icone("z")), vertical = vertical)

    @Test
    fun `une information elargit la barre horizontale, et le toucher suit`() {
        val b = mixte()
        // 60 + 130 + 60 + 2 × 32 + 2 × 14
        assertEquals(342, FloatingBars.lengthDp(b, large))
        assertEquals(88, FloatingBars.thicknessDp(b, large))
        assertEquals(listOf(14, 106, 268), (0..2).map { FloatingBars.offsetDp(b, it, large) })
        assertEquals(0, FloatingBars.hit(b, 20f, 40f, large))
        assertNull("écart", FloatingBars.hit(b, 90f, 40f, large))
        assertEquals("bord droit de l'information", 1, FloatingBars.hit(b, 235f, 40f, large))
        assertNull(FloatingBars.hit(b, 237f, 40f, large))
        assertEquals(2, FloatingBars.hit(b, 270f, 40f, large))
    }

    @Test
    fun `a la verticale, elle elargit la barre sans l allonger`() {
        val b = mixte(vertical = true)
        assertEquals(FloatingBars.lengthDp(barre(3, vertical = true)), FloatingBars.lengthDp(b, large))
        assertEquals(158, FloatingBars.thicknessDp(b, large))
        assertEquals("toute la largeur répond", 1, FloatingBars.hit(b, 140f, 110f, large))
    }

    @Test
    fun `une valeur courte garde une case carree`() {
        assertEquals(60, FloatingBars.cellDp(mixte(), info("i")) { _, _ -> 24 })
    }

    @Test
    fun `la place restante compte la largeur des informations`() {
        val sans = FloatingBars.maxItems(barre(3), 1820, 684)
        assertEquals(sans - 1, FloatingBars.maxItems(mixte(), 1820, 684, large))
        assertTrue(FloatingBars.fits(mixte(), 358, 684, large))
        assertFalse(FloatingBars.fits(mixte(), 357, 684, large))
    }

    @Test
    fun `affichages d une information`() {
        assertEquals("icon", FloatingBars.infoStyle(mixte(), info("i")))
        assertEquals("un style de bulle retombe sur le défaut", "icon", FloatingBars.infoStyle(mixte(), info("i", "label")))
        assertEquals("stack", FloatingBars.infoStyle(mixte(), info("i", "stack")))
        assertEquals("value", FloatingBars.infoStyle(mixte(true), info("i", "value")))
        assertEquals("verticale : l'icône au-dessus", "stack", FloatingBars.infoStyle(mixte(true), info("i")))
        assertEquals("le réglage, lui, ne change pas", "icon", FloatingBars.chosenStyle(info("i")))
    }
}
