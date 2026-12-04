package com.mg4.control.service

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.model.DashcamEvent
import com.mg4.control.model.DashcamEventBoard
import com.mg4.control.model.DashcamEventLevel
import com.mg4.control.model.DashcamEventReport
import com.mg4.control.model.DashcamEventSide
import com.mg4.control.model.DashcamEventType
import com.mg4.control.model.KeeperKind
import com.mg4.control.model.KeeperSessionEnergy
import com.mg4.control.model.PreClimateEnd
import com.mg4.control.util.LocaleHelper
import com.mg4.control.util.TextSize
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Bilan des événements caméra à la fin du Garde-voiture (2026-12-03) : contenu, ouverture seulement s'il
 * y a eu un événement, et rien de coupé dans les dix langues et les trois tailles de texte.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w1920dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeeperEventsPopupTest {

    private val app get() = ApplicationProvider.getApplicationContext<Context>()
    private fun champ(nom: String) = DashcamRemote.javaClass.getDeclaredField(nom).apply { isAccessible = true }
    private val tableau get() = champ("evenements").get(DashcamRemote) as DashcamEventBoard

    @org.junit.Before
    fun francais() {
        LocaleHelper.setLanguage(app, "fr")
        TextSize.set(app, TextSize.STANDARD)
    }

    @After
    fun rendre() {
        KeeperEventsPopup.fermer("fin du test")
        tableau.reset()
        TextSize.set(app, TextSize.STANDARD)
        LocaleHelper.setLanguage(app, "fr")
    }

    private fun ev(id: String, type: DashcamEventType, side: DashcamEventSide, level: DashcamEventLevel, distance: Float?, rate: Int = 30) =
        DashcamEvent(id, type, side, level, null, distance, null, rate, "r")

    /** Du plus récent au plus ancien, comme le tableau les rend. */
    private val evenements = listOf(
        DashcamEventBoard.Last(ev("c", DashcamEventType.IMPACT, DashcamEventSide.UNKNOWN, DashcamEventLevel.HIGH, null), 23 * 60 + 2),
        DashcamEventBoard.Last(ev("p", DashcamEventType.PERSON, DashcamEventSide.LEFT, DashcamEventLevel.MEDIUM, 2.3f), 22 * 60 + 58),
        DashcamEventBoard.Last(ev("v", DashcamEventType.VEHICLE, DashcamEventSide.REAR, DashcamEventLevel.MEDIUM, 5f), 22 * 60 + 31),
        DashcamEventBoard.Last(ev("m", DashcamEventType.MOVEMENT, DashcamEventSide.FRONT, DashcamEventLevel.LOW, null, 20), 22 * 60 + 14),
        DashcamEventBoard.Last(ev("p2", DashcamEventType.PERSON, DashcamEventSide.RIGHT, DashcamEventLevel.MEDIUM, 12f), 21 * 60 + 52),
    )

    private fun bilan(camping: Boolean = false, count: Int = 5, fin: PreClimateEnd = PreClimateEnd.UNLOCKED, nom: String? = "Rivela 360",
                      energie: KeeperSessionEnergy? = null) =
        DashcamEventReport(camping, 21 * 60 + 40, 23 * 60 + 12, fin, count, evenements, nom, "com.mg4mod.view360", energy = energie)

    private val conso = KeeperSessionEnergy(8.06f, 860, 92.4f, 81.2f, 565)

    /** Programme sans caméra : ni événement ni application à ouvrir. */
    private fun sansEvenement(kind: KeeperKind, fin: PreClimateEnd = PreClimateEnd.UNLOCKED) =
        DashcamEventReport(false, 14 * 60 + 5, 15 * 60 + 30, fin, 0, emptyList(), null, null, kind, KeeperSessionEnergy(2.04f, 1420, 80.3f, 77.1f, 85))

    private fun peint(r: DashcamEventReport): Pair<View, KeeperEventsPopup.Vues> {
        val k = OverlayKit.contextes(app, 760f, 470f)
        val (vue, v) = KeeperEventsPopup.preparer(k.themed, k.localized)
        KeeperEventsPopup.peindre(v, r)
        vue.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        vue.layout(0, 0, 1920, 720)
        return vue to v
    }

    private fun textes(g: View): List<TextView> = when (g) {
        is TextView -> listOf(g)
        is ViewGroup -> (0 until g.childCount).flatMap { textes(g.getChildAt(it)) }
        else -> emptyList()
    }

    @Test
    fun `contenu - titre, sous-titre, familles, lignes, bouton`() {
        val (_, v) = peint(bilan())
        assertEquals("Pendant votre absence", v.titre.text.toString())
        assertTrue(v.sousTitre.text.toString(), v.sousTitre.text.startsWith("Surveillance · "))
        assertTrue(v.sousTitre.text.toString(), v.sousTitre.text.endsWith("arrêtée au déverrouillage"))
        assertEquals(listOf("1 choc", "2 personnes", "2 véhicules ou mouvements"),
            (0 until v.compte.childCount).map { (v.compte.getChildAt(it) as TextView).text.toString() })
        val lignes = textes(v.liste).filter { it.tag == "evenement" }.map { it.text.toString() }
        assertEquals(listOf("●  Choc · fort", "●  Personne · côté gauche · ~2 m", "●  Véhicule · arrière · ~5 m",
            "●  Mouvement · avant", "●  Personne · côté droit · ~12 m"), lignes)
        assertTrue(textes(v.liste).any { it.text.toString() == "Vidéo pleine cadence : 20 s" })
        assertEquals("Ouvrir Rivela 360", v.ouvrir.text.toString())
        assertEquals(View.VISIBLE, v.ouvrir.visibility)
    }

    @Test
    fun `camping - titre de la nuit, et les evenements non detailles sont annonces`() {
        val (_, v) = peint(bilan(camping = true, count = 62))
        assertEquals("Pendant la nuit", v.titre.text.toString())
        assertTrue(v.sousTitre.text.startsWith("Mode camping · "))
        assertTrue(textes(v.liste).any { it.text.toString() == "+ 57 autres événements, non détaillés" })
    }

    @Test
    fun `sans nom d'application, un libelle generique`() {
        val (_, v) = peint(bilan(nom = null))
        assertEquals("Ouvrir l'application caméra", v.ouvrir.text.toString())
    }

    @Test
    fun `la fenetre s'ouvre a la fin seulement s'il y a eu un evenement`() {
        KeeperEventsPopup.apresSeance(app, false, 1300, 1392, PreClimateEnd.UNLOCKED)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("aucun événement", KeeperEventsPopup.isShowing())

        tableau.add(ev("e1", DashcamEventType.PERSON, DashcamEventSide.LEFT, DashcamEventLevel.MEDIUM, 2f), SystemClock.elapsedRealtime(), 1300)
        KeeperEventsPopup.apresSeance(app, false, 1300, 1392, PreClimateEnd.CANCELLED)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("décompte annulé", KeeperEventsPopup.isShowing())

        KeeperEventsPopup.apresSeance(app, false, 1300, 1392, PreClimateEnd.UNLOCKED)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(KeeperEventsPopup.isShowing())
        KeeperEventsPopup.fermer("OK")
        assertFalse(KeeperEventsPopup.isShowing())
    }

    private fun valeur(case: View) = case.findViewById<TextView>(com.mg4.control.R.id.keeper_kpi_value).text.toString()

    @Test
    fun `evenements a gauche, consommation a droite`() {
        val (_, v) = peint(bilan(camping = true, energie = conso))
        assertEquals(View.VISIBLE, v.colonneEvenements.visibility)
        assertEquals(View.VISIBLE, v.colonneEnergie.visibility)
        assertEquals("8,1 kWh", valeur(v.kwh))
        assertEquals("860 W", valeur(v.moyenne))
        // Variante B (2026-12-04) : la baisse en grand, le détail dessous, une décimale, rien de coupé.
        assertEquals("−11,2 %", valeur(v.batterie))
        val detail = v.batterie.findViewById<TextView>(com.mg4.control.R.id.keeper_kpi_sub)
        assertEquals(View.VISIBLE, detail.visibility)
        assertEquals("92,4 → 81,2 %", detail.text.toString())
        for (t in listOf(v.batterie.findViewById<TextView>(com.mg4.control.R.id.keeper_kpi_value), detail))
            t.layout?.let { assertEquals("« ${t.text} » coupé", 0, it.getEllipsisCount(0)) }
        assertEquals("pas de détail sous la durée", View.INVISIBLE,
            v.duree.findViewById<TextView>(com.mg4.control.R.id.keeper_kpi_sub).visibility)
        assertEquals("9 h 25", valeur(v.duree))
        assertEquals("Pendant la nuit", v.titre.text.toString())
    }

    @Test
    fun `sans evenement, la consommation seule et le programme dans le titre`() {
        val (_, v) = peint(sansEvenement(KeeperKind.DOG))
        assertEquals(View.GONE, v.colonneEvenements.visibility)
        assertEquals(View.VISIBLE, v.colonneEnergie.visibility)
        assertEquals("Fin du mode chien", v.titre.text.toString())
        assertTrue(v.sousTitre.text.toString(), v.sousTitre.text.endsWith("arrêt au déverrouillage"))
        assertEquals(View.GONE, v.ouvrir.visibility)
        assertEquals("1 h 25", valeur(v.duree))
        assertEquals("Fin de la pré-climatisation", peint(sansEvenement(KeeperKind.PRECLIM)).second.titre.text.toString())
    }

    @Test
    fun `sans mesure, la consommation disparait`() {
        val (_, v) = peint(bilan())
        assertEquals(View.GONE, v.colonneEnergie.visibility)
    }

    @Test
    fun `a la fin d'un programme sans camera, la consommation seule, les evenements d avant restent de cote`() {
        tableau.add(ev("vieux", DashcamEventType.IMPACT, DashcamEventSide.UNKNOWN, DashcamEventLevel.HIGH, null), SystemClock.elapsedRealtime(), 1300)
        KeeperEventsPopup.apresSeance(app, false, 1300, 1392, PreClimateEnd.UNLOCKED, KeeperKind.PRECLIM, null, filmed = false)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("ni événement ni mesure", KeeperEventsPopup.isShowing())
        KeeperEventsPopup.apresSeance(app, false, 1300, 1392, PreClimateEnd.UNLOCKED, KeeperKind.PRECLIM,
            KeeperSessionEnergy(0.5f, 900, 80f, 79f, 33), filmed = false)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(KeeperEventsPopup.isShowing())
        KeeperEventsPopup.fermer("OK")
        KeeperEventsPopup.apresSeance(app, false, 1300, 1392, PreClimateEnd.CANCELLED, KeeperKind.PRECLIM,
            KeeperSessionEnergy(0.5f, 900, 80f, 79f, 33), filmed = false)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("décompte annulé", KeeperEventsPopup.isShowing())
    }

    @Test
    fun `rien n'est coupe dans toutes les langues et tailles`() {
        val mal = mutableListOf<String>()
        for (taille in TextSize.entries) for (langue in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs"))
            for (r in listOf(bilan(), bilan(camping = true, count = 62, fin = PreClimateEnd.DRIVING, energie = conso),
                sansEvenement(KeeperKind.PRECLIM, PreClimateEnd.STOPPED), sansEvenement(KeeperKind.CAMPING))) {
                TextSize.set(app, taille)
                LocaleHelper.setLanguage(app, langue)
                val (vue, v) = peint(r)
                val ou = "${taille.name} $langue ${r.kind} ${r.count}"
                for (t in textes(vue).filter { it.isShown }) {
                    val l = t.layout ?: continue
                    if ((0 until l.lineCount).any { l.getEllipsisCount(it) > 0 }) mal += "$ou : « … » dans « ${t.text} »"
                    if (l.height > t.height - t.compoundPaddingTop - t.compoundPaddingBottom) mal += "$ou : coupé « ${t.text} » (${l.height} pour ${t.height})"
                }
                val chips = v.compte
                if (chips.childCount > 0 && chips.getChildAt(chips.childCount - 1).right > chips.width) mal += "$ou : pastilles trop larges"
                if (v.carte.bottom > 720 || v.carte.right > 1920) mal += "$ou : carte hors de l'écran"
            }
        assertTrue(mal.size.toString() + " défauts\n" + mal.take(20).joinToString("\n"), mal.isEmpty())
    }

    /** Capture pour comparer à la maquette : `CAPTURE_DIR=… gradlew test…`. */
    @Test
    fun `capture when asked`() {
        val dossier = java.io.File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        for ((nom, r) in listOf("absence" to bilan(energie = KeeperSessionEnergy(0.12f, 52, 84.3f, 83.9f, 92)),
            "nuit" to bilan(camping = true, count = 62, energie = conso), "chien" to sansEvenement(KeeperKind.DOG),
            "preclim" to sansEvenement(KeeperKind.PRECLIM, PreClimateEnd.DONE))) {
            val (vue, _) = peint(r)
            val b = android.graphics.Bitmap.createBitmap(1920, 720, android.graphics.Bitmap.Config.ARGB_8888)
            vue.draw(android.graphics.Canvas(b))
            java.io.File(dossier, "keeper_events_$nom.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
