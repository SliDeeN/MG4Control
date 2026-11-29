package com.mg4.control.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeeperImagesTest {

    @Test fun `une image est prise, trop petite, trop lourde ou illisible`() {
        val mo = 1024L * 1024L
        assertEquals(KeeperImages.Verdict.OK, KeeperImages.verdict("image/jpeg", 960, 480, mo))
        assertEquals(KeeperImages.Verdict.OK, KeeperImages.verdict("image/webp", 4032, 3024, 20 * mo))
        assertEquals(KeeperImages.Verdict.TOO_SMALL, KeeperImages.verdict("image/png", 959, 720, mo))
        assertEquals(KeeperImages.Verdict.TOO_SMALL, KeeperImages.verdict("image/png", 1440, 479, mo))
        assertEquals(KeeperImages.Verdict.TOO_HEAVY, KeeperImages.verdict("image/jpeg", 4032, 3024, 20 * mo + 1))
        for (m in listOf("image/gif", "image/heif", "image/heic", null))
            assertEquals("$m", KeeperImages.Verdict.UNREADABLE, KeeperImages.verdict(m, 1440, 720, mo))
        assertEquals(KeeperImages.Verdict.UNREADABLE, KeeperImages.verdict("image/jpeg", -1, -1, mo))
    }

    @Test fun `le decodage reduit sans jamais passer sous la taille utile`() {
        assertEquals(1, KeeperImages.sampleSize(1440, 720))
        assertEquals(1, KeeperImages.sampleSize(3839, 2000))
        assertEquals(2, KeeperImages.sampleSize(4032, 3024))
        assertEquals(4, KeeperImages.sampleSize(8064, 6048))
        assertEquals(1440 to 720, KeeperImages.keptSize(1440, 720))
        assertEquals(2200 to 1650, KeeperImages.keptSize(4000, 3000))
        assertEquals(1650 to 2200, KeeperImages.keptSize(3000, 4000))
    }

    @Test fun `l'image remplit toujours sa place, quel que soit le cadrage`() {
        val (vw, vh) = 1421 to 720
        for ((iw, ih) in listOf(1440 to 720, 4032 to 3024, 3024 to 4032, 960 to 480, 3000 to 600))
            for (zoom in listOf(100, 137, 250)) for (x in listOf(0, 50, 100)) for (y in listOf(0, 33, 100)) {
                val p = KeeperImages.place(iw, ih, vw, vh, KeeperFraming(zoom, x, y))
                assertTrue("$iw×$ih $zoom $x $y : $p", p.dx <= 0.5f && p.dy <= 0.5f &&
                    p.dx + iw * p.k >= vw - 0.5f && p.dy + ih * p.k >= vh - 0.5f)
            }
    }

    @Test fun `centree par defaut, et des reglages abimes sont bornes`() {
        val p = KeeperImages.place(1000, 1000, 1000, 500, KeeperFraming())
        assertEquals(-250f, p.dy, 0.01f)
        assertEquals(KeeperFraming(250, 0, 100, 70), KeeperFraming(999, -5, 400, 90).borne())
        assertEquals(KeeperFraming(100, 50, 50, 0), KeeperFraming(0, 50, 50, -1).borne())
    }

    @Test fun `le doigt deplace l'image d'autant, jusqu'a son bord`() {
        // 1000 × 1000 dans 1000 × 500 : 500 px dépassent en hauteur, rien en largeur.
        val (x, y) = KeeperImages.drag(1000, 1000, 1000, 500, 100, 50f, 50f, pxX = 80f, pxY = 50f)
        assertEquals("rien ne dépasse en largeur", 50f, x, 0f)
        assertEquals(40f, y, 0.01f)
        val avant = KeeperImages.place(1000, 1000, 1000, 500, KeeperFraming(100, 50, 50)).dy
        val apres = KeeperImages.place(1000, 1000, 1000, 500, KeeperFraming(100, 50, 40)).dy
        assertEquals("l'image suit le doigt", 50f, apres - avant, 0.01f)
        assertEquals(0f, KeeperImages.drag(1000, 1000, 1000, 500, 100, 50f, 50f, 0f, 9_999f).second, 0f)
        assertEquals(100f, KeeperImages.drag(1000, 1000, 1000, 500, 100, 50f, 50f, 0f, -9_999f).second, 0f)
    }

    @Test fun `le mode de l'ecran suit la demande`() {
        val r = PreClimateRequest(PreClimateMode.NOW, 60, 0, 15, 1, 5, 21, 4)
        assertEquals(KeeperMode.WARM, KeeperMode.of(r))
        assertEquals(KeeperMode.DOG, KeeperMode.of(r.copy(dog = true)))
        assertEquals(KeeperMode.WATCH, KeeperMode.of(r.copy(dog = true, surveillance = true)))
        assertEquals(KeeperMode.CAMP, KeeperMode.of(r.copy(camping = CampingConfig())))
    }
}
