package com.mg4.control.ui

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.button.MaterialButton
import com.google.gson.Gson
import com.mg4.control.MainActivity
import com.mg4.control.R
import com.mg4.control.model.DriveMode
import com.mg4.control.model.DrivingProfile
import com.mg4.control.model.FloatingBars
import com.mg4.control.model.FloatingButton
import com.mg4.control.model.RegenLevel
import com.mg4.control.profile.ProfileManager
import com.mg4.control.service.FloatingButtonsOverlay
import com.mg4.control.util.FirmwareInfo
import com.mg4.control.util.FloatingButtonSettings
import com.mg4.control.util.FloatingProfiles
import com.mg4.control.util.LocaleHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.Duration
import java.util.Random

/**
 * Non-régression de la page « Boutons flottants » (2026-12-28) : quelqu'un y touche à tout, au hasard
 * (graines fixes). Après chaque geste, rien n'est perdu, en double ni changé ailleurs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-night-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FloatingPageSimulationTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val gson = Gson()

    @Before fun vider() {
        FloatingProfiles.flush(ctx)
        FloatingProfiles.editingId = null
        for (f in listOf("mg4_settings", "mg4_profiles", "mg4_shortcuts")) ctx.getSharedPreferences(f, Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE).edit()
            .putBoolean("auto_check_update", false).putBoolean("restore_prompt_dismissed", true).commit()
        FirmwareInfo.forceGeneration(ctx, FirmwareInfo.Gen.SWI133)
        LocaleHelper.setLanguage(ctx, "fr")
    }

    @After fun ranger() {
        FloatingProfiles.flush(ctx)
        FloatingProfiles.editingId = null
        FloatingButtonsOverlay.surPlace = null
        FloatingButtonsOverlay.surInfo = null
    }

    private fun idle(ms: Long = 300) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun tous(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v; if (v is ViewGroup) for (i in 0 until v.childCount) tous(v.getChildAt(i), out); return out
    }

    private lateinit var a: MainActivity
    private val liste get() = a.findViewById<LinearLayout>(R.id.floating_list)
    private val panneau get() = a.findViewById<LinearLayout>(R.id.floating_edit)
    private fun ouvrir() {
        a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); idle()
        a.findViewById<View>(R.id.btn_nav_shortcuts).performClick(); idle()
        a.findViewById<View>(R.id.btn_sc_sub_floating).performClick(); idle()
    }
    private fun toucher(texte: String, ou: View = panneau): Boolean =
        tous(ou).filterIsInstance<MaterialButton>().firstOrNull { it.text.toString() == texte && it.isEnabled }?.let { it.performClick(); idle(); true } ?: false
    private fun toucherDesc(r: Int): Boolean =
        tous(panneau).firstOrNull { it.contentDescription == ctx.getString(r) && it.isEnabled }?.let { it.performClick(); idle(); true } ?: false

    /** Touche une ligne au hasard de la fenêtre ouverte ; plusieurs étapes au besoin. */
    private fun choisirDansFenetre(texte: String): Boolean {
        val d = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing } ?: return false
        var t: View? = tous(d.window!!.decorView).filterIsInstance<TextView>().firstOrNull { it.text.toString().substringBefore('\n') == texte }
        while (t != null && !t.hasOnClickListeners()) t = t.parent as? View
        t?.performClick(); idle()
        return t != null
    }
    private fun fermer() { ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.dismiss(); idle() }

    private val raccourcis = listOf("Ouvrir MG4Control", "Pop-up Réglages rapides")
    private val infos = listOf("Volume", "Batterie", "Heure", "Vitesse")

    private fun boutons() = FloatingButtonSettings.buttons(ctx)
    private fun barres() = FloatingButtonSettings.bars(ctx)
    private fun elements(): List<FloatingButton> = boutons() + barres().flatMap { it.items!! }
    private fun profil(id: String) = ProfileManager(ctx).getById(id)!!

    @Test
    fun `toucher a tout dans la page ne perd rien`() {
        val rates = mutableListOf<String>()
        val vus = sortedMapOf<String, Int>()
        for (graine in 1..4 * (System.getenv("SIMU_FOIS")?.toIntOrNull() ?: 1)) {
            vider()
            val h = Random(graine.toLong())
            for (n in listOf("Quotidien", "Route")) ProfileManager(ctx).save(DrivingProfile(id = n, name = n, driveMode = DriveMode.NORMAL, regenLevel = RegenLevel.MEDIUM))
            FloatingProfiles.editingId = "Route"
            FloatingButtonSettings.add(ctx, "OPEN_APP"); FloatingButtonSettings.addBar(ctx, "HVAC_POPUP").let { FloatingButtonSettings.updateBar(ctx, it.copy(items = it.items!! + FloatingButtonSettings.barInfo("SOC"))) }
            FloatingProfiles.flush(ctx); FloatingProfiles.editingId = null
            ouvrir()
            fun choisirProfil(p: String) { tous(a.findViewById<View>(R.id.floating_page)).filterIsInstance<TextView>().first { it.text.startsWith(p) }.performClick(); idle() }
            // La page donne leur nom aux raccourcis du profil ouvert : une première fois avant de comparer.
            choisirProfil("Route"); choisirProfil("Quotidien"); FloatingProfiles.flush(ctx)
            val autre = gson.toJson(profil("Route").floating)
            repeat(40) { tour ->
                val avantN = elements().size
                val ordre = FloatingButtonSettings.order(ctx)
                val avantB = boutons().associateBy { it.id }; val avantR = barres().associateBy { it.id }
                var attenduN: Int? = avantN
                var nouvelElement = false
                val geste = when (h.nextInt(12)) {
                    0, 1, 2 -> "ajouter".also {
                        toucher("+ Ajouter", liste)
                        if (h.nextBoolean()) { choisirDansFenetre("Raccourci"); choisirDansFenetre(raccourcis[h.nextInt(2)]) } else { choisirDansFenetre("Information"); choisirDansFenetre(infos[h.nextInt(4)]) }
                        fermer(); attenduN = avantN + 1; nouvelElement = true }
                    3, 4 -> "élément".also {
                        if (ordre.isEmpty()) return@also
                        if (toucherDesc(R.string.floating_bar_icon_add) && ShadowDialog.getLatestDialog()?.isShowing == true) {
                            if (h.nextBoolean()) { choisirDansFenetre("Raccourci"); choisirDansFenetre(raccourcis[h.nextInt(2)]) } else { choisirDansFenetre("Information"); choisirDansFenetre(infos[h.nextInt(4)]) }
                            fermer(); attenduN = null }
                    }
                    5 -> "retirer un élément".also { if (toucherDesc(R.string.floating_bar_icon_remove)) attenduN = avantN - 1 }
                    6 -> "dupliquer".also { if (toucher("Dupliquer")) attenduN = null }
                    7 -> "supprimer".also { if (h.nextBoolean() && toucher("Supprimer")) attenduN = null }
                    8 -> "sens".also { toucher(if (h.nextBoolean()) "Vertical" else "Horizontal") }
                    9 -> "style".also { toucher("Style"); toucher(if (h.nextBoolean()) "Personnalisé" else "Commun"); toucher("Contenu") }
                    10 -> "avancer".also { toucherDesc(if (h.nextBoolean()) R.string.floating_bar_icon_after else R.string.floating_bar_icon_before) }
                    else -> "aller-retour de profil".also {
                        for (p in listOf("Route", "Quotidien")) choisirProfil(p) }
                }
                vus[geste] = (vus[geste] ?: 0) + 1
                idle(500)
                fun rate(m: String) { rates += "graine $graine, geste $tour ($geste) : $m" }
                val n = elements().size
                if (attenduN != null && n != attenduN) rate("$avantN éléments puis $n, attendu $attenduN")
                val ids = FloatingButtonSettings.order(ctx)
                if (ids.toSet().size != ids.size) rate("identifiants en double")
                if (elements().map { it.id }.let { it.size != it.toSet().size }) rate("éléments en double")
                if (barres().any { it.items!!.size < 2 }) rate("barre d'un seul élément")
                barres().forEach { b -> FloatingButtonsOverlay.zoneDp(ctx).let { z -> if (!FloatingBars.fits(b, z.x, z.y, com.mg4.control.service.BarCells.widths(ctx))) rate("barre plus grande que l'écran") } }
                if (nouvelElement && ids.last() in ordre) rate("le nouveau n'est pas à la fin")
                // L'ordre des autres ne change pas, et eux non plus : un geste ne touche qu'un élément.
                val restes = ordre.filter { it in ids }
                if (ids.filter { it in ordre } != restes) rate("ordre changé")
                val changes = restes.count { id -> boutons().firstOrNull { it.id == id }?.copy(pos = null) != avantB[id]?.copy(pos = null) || barres().firstOrNull { it.id == id }?.copy(pos = null) != avantR[id]?.copy(pos = null) }
                if (changes > 1) rate("$changes éléments changés d'un coup")
                // Ce que montre la page : une case par élément, plus « + Ajouter », le trait, Style et Options.
                if (liste.childCount != ids.size + 4) rate("${liste.childCount - 4} cases pour ${ids.size}")
                FloatingProfiles.flush(ctx)
                val ecrit = profil("Quotidien").floating
                if (ecrit?.buttons.orEmpty() != boutons() || ecrit?.bars.orEmpty() != barres()) rate("le profil n'a pas ce que montre la page")
                if (gson.toJson(profil("Route").floating) != autre) rate("l'autre profil a changé")
            }
            // À l'écran : tout ce qui est réglé.
            FloatingButtonsOverlay.refresh(ctx); idle()
            val o = FloatingButtonsOverlay::class.java
            fun poses(n: String) = (o.getDeclaredField(n).apply { isAccessible = true }.get(FloatingButtonsOverlay) as Map<*, *>).keys.toList()
            if (poses("bulles") != boutons().map { it.id } || poses("barres") != barres().map { it.id }) rates += "graine $graine : l'écran ne montre pas tout"
            a.finish(); idle()
        }
        assertEquals("tous les gestes ont servi : $vus", 9, vus.size)
        assertEquals("${rates.size} raté(s)\n" + rates.take(12).joinToString("\n"), 0, rates.size)
    }
}
