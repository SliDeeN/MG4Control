package com.mg4.control.ui

import android.content.Context
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.R
import com.mg4.control.model.CampingConfig
import com.mg4.control.model.CampingScreen
import com.mg4.control.model.ClimateSnapshot
import com.mg4.control.model.DashcamRecState
import com.mg4.control.model.PreClimateMode
import com.mg4.control.model.PreClimatePlan
import com.mg4.control.model.PreClimateRequest
import com.mg4.control.model.PreClimateTrend
import com.mg4.control.model.RecClock
import com.mg4.control.service.DashcamRemote
import com.mg4.control.service.PreClimate
import com.mg4.control.ui.widget.KeeperAirView
import com.mg4.control.ui.widget.KeeperNightView
import com.mg4.control.ui.widget.KeeperPhoto
import com.mg4.control.ui.widget.KeeperWatchView
import com.mg4.control.util.LocaleHelper
import com.mg4.control.util.TextSize
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * Écran du Garde-voiture (refonte du 2026-11-29) : tous les modes, les dix langues et les trois tailles
 * de texte — aucun texte coupé, aucun chevauchement — et les informations que chaque mode doit donner.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeeperSceneLayoutTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    private fun champ(o: Any, nom: String) = o.javaClass.getDeclaredField(nom).apply { isAccessible = true }

    private fun poser(e: PreClimate.Etat?) = champ(PreClimate, "etat").set(null, e)

    private fun filmer(oui: Boolean) {
        champ(DashcamRemote, "actif").setBoolean(DashcamRemote, oui)
        val horloge = champ(DashcamRemote, "horloge").get(DashcamRemote) as RecClock
        if (oui) horloge.onState(DashcamRecState.STARTED, SystemClock.elapsedRealtime()) else horloge.reset()
    }

    @After
    fun rendre() {
        poser(null)
        filmer(false)
    }

    private fun demande(mode: PreClimateMode = PreClimateMode.NOW, chien: Boolean = false, surv: Boolean = false,
                        camp: CampingConfig? = null, survClim: Boolean = false) =
        PreClimateRequest(mode, 120, 450, 15, 3, 10, 22, camp?.fan ?: 4, chien, surv, camp, survClimate = survClim)

    private fun etat(r: PreClimateRequest, attente: Boolean = false, verrou: PreClimate.LockState = PreClimate.LockState.LOCKED,
                     dehors: Float? = 12f, watts: Int? = 2100,
                     energie: com.mg4.control.model.KeeperEnergy.Totals? = com.mg4.control.model.KeeperEnergy.Totals(12.4f, 1850)): PreClimate.Etat {
        val maintenant = SystemClock.elapsedRealtime()
        val depart = maintenant - 12 * 60_000
        val cycles = if (r.mode == PreClimateMode.NOW) PreClimatePlan.cycles(r, depart, 400.0) else (0 until 3).map { i ->
            val s = (if (attente) maintenant + 600_000 else maintenant - 120_000) + i * 25 * 60_000L
            PreClimatePlan.Cycle(s, s + 15 * 60_000)
        }
        return PreClimate.Etat(PreClimate.Phase.ACTIVE, r, depart, 400.0, depart, cycles, listOf(450 to 465, 475 to 490, 500 to 515),
            PreClimatePlan.step(cycles, depart, maintenant), verrou, 78f, 80f, dehors, 30,
            ClimateSnapshot(true, 21, 3, false, true, 0, 1), powerW = watts, energy = energie, temperatureRange = 16..30)
    }

    private fun camping(ecran: CampingScreen = CampingScreen.FULL, cam: Boolean = false, ecall: Boolean = false, auto: Boolean = false) =
        demande(camp = CampingConfig(screen = ecran, msgCamera = cam, msgEcall = ecall, auto = auto))

    private fun cas() = linkedMapOf(
        "maintenant" to etat(demande()),
        "verrou en échec" to etat(demande(), verrou = PreClimate.LockState.FAILED),
        "cycle en marche" to etat(demande(PreClimateMode.AT_TIME)),
        "attente, verrou en échec" to etat(demande(PreClimateMode.AT_TIME), attente = true, verrou = PreClimate.LockState.FAILED),
        "attente" to etat(demande(PreClimateMode.AT_TIME), attente = true),
        "chien" to etat(demande(chien = true)),
        "surveillance" to etat(demande(surv = true)),
        "surveillance, verrou en échec" to etat(demande(surv = true), verrou = PreClimate.LockState.FAILED),
        "surveillance, clim allumée" to etat(demande(surv = true, survClim = true)),
        "surveillance, clim allumée, verrou en échec" to etat(demande(surv = true, survClim = true), verrou = PreClimate.LockState.FAILED),
        "camping nuit" to etat(camping()),
        "camping caméra" to etat(camping(cam = true)),
        "camping eCall" to etat(camping(ecall = true)),
        "camping caméra + eCall" to etat(camping(cam = true, ecall = true)),
        "camping caméra, verrou en échec" to etat(camping(cam = true), verrou = PreClimate.LockState.FAILED),
        "camping sans message" to etat(camping(auto = true)),
    )

    private fun <T> ouvrir(e: PreClimate.Etat, rec: Boolean = false, voir: (PreClimateActivity, ViewGroup) -> T): T {
        filmer(rec)
        poser(e)
        val c = Robolectric.buildActivity(PreClimateActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idle()
        val racine = c.get().findViewById<ViewGroup>(R.id.preclim_screen)
        racine.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        racine.layout(0, 0, 1920, 720)
        return try { voir(c.get(), racine) } finally { c.pause().stop().destroy() }
    }

    private fun regler(theme: String = "dark", taille: TextSize = TextSize.STANDARD, langue: String = "fr") {
        ctx.getSharedPreferences("mg4_settings", 0).edit().putString("theme_mode", theme).commit()
        TextSize.set(ctx, taille)
        LocaleHelper.setLanguage(ctx, langue)
    }

    private fun tout(v: View): List<View> =
        listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { tout(g.getChildAt(it)) } } ?: emptyList())

    private fun rect(v: View, racine: ViewGroup) = Rect(0, 0, v.width, v.height).also { racine.offsetDescendantRectToMyCoords(v, it) }

    private fun nom(v: View) = runCatching { v.resources.getResourceEntryName(v.id) }.getOrDefault(v.javaClass.simpleName)

    private fun texte(racine: ViewGroup, id: Int) = racine.findViewById<TextView>(id).let { if (it.isShown) it.text.toString() else "" }

    @Test
    fun `rien n'est coupe ni ne se chevauche`() {
        val defauts = StringBuilder()
        for (taille in TextSize.entries) for (langue in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs", "ru", "uk")) {
            regler(taille = taille, langue = langue)
            for (rec in listOf(false, true)) for ((cas, e) in cas()) {
                if (rec && e.req.camping == null && !e.req.surveillance) continue
                ouvrir(e, rec) { _, racine ->
                    val scene = racine.findViewById<ViewGroup>(R.id.keeper_scene)
                    val vues = tout(scene).filter { it.isShown && it.visibility == View.VISIBLE && (it !is ViewGroup) &&
                        (it is TextView && it.text.isNotEmpty() || it is ImageView) }
                    // La police de la voiture peut différer un peu de celle d'ici : il doit rester de la marge.
                    val colonne = racine.findViewById<View>(R.id.keeper_title).parent as ViewGroup
                    val enfants = (0 until colonne.childCount).map { colonne.getChildAt(it) }.filter { it.visibility == View.VISIBLE }
                    val marge = (colonne.height - (enfants.last().bottom - enfants.first().top)) / racine.resources.displayMetrics.density
                    if (marge < 8f) defauts.append("${taille.name} $langue « $cas » rec=$rec : marge de $marge dp\n")
                    vues.forEachIndexed { i, t ->
                        val r = rect(t, racine)
                        val id = "${taille.name} $langue « $cas » rec=$rec : ${nom(t)}"
                        if (t is TextView) {
                            if (t.width <= 0 || t.height <= 0) defauts.append("$id écrasé\n")
                            t.layout?.let { l ->
                                val place = t.height - t.compoundPaddingTop - t.compoundPaddingBottom
                                if (l.height > place + 1) defauts.append("$id coupé (${l.height} > $place) [${t.text}]\n")
                                for (k in 0 until l.lineCount - 1) {
                                    val fin = l.getLineEnd(k)
                                    if (t.text[fin - 1].isLetter() && t.text[fin].isLetter()) defauts.append("$id mot coupé [${t.text}]\n")
                                }
                                if ((0 until l.lineCount).any { l.getEllipsisCount(it) > 0 }) defauts.append("$id avec « … » [${t.text}]\n")
                                if (t.maxLines in 1..9 && l.lineCount > t.maxLines) defauts.append("$id sur ${l.lineCount} lignes [${t.text}]\n")
                            }
                        }
                        for (u in vues.drop(i + 1)) {
                            val commun = Rect(r)
                            if (commun.intersect(rect(u, racine)) && commun.width() > 1 && commun.height() > 1)
                                defauts.append("$id chevauche ${nom(u)} $commun\n")
                        }
                        var p = t.parent as View
                        while (true) {
                            if (!rect(p, racine).contains(r)) { defauts.append("$id $r déborde de ${nom(p)} ${rect(p, racine)}\n"); break }
                            if (p === scene) break
                            p = p.parent as View
                        }
                    }
                }
            }
        }
        assertEquals("", defauts.lines().take(40).joinToString("\n"))
    }

    @Test
    fun `chaque mode donne ses informations`() {
        regler()
        fun lire(cas: String, vararg attendus: String) = ouvrir(cas().getValue(cas)) { _, racine ->
            val lus = tout(racine.findViewById(R.id.keeper_scene)).filterIsInstance<TextView>().filter { it.isShown }
                .joinToString(" | ") { it.text }
            for (a in attendus) assertTrue("$cas : « $a » absent de $lus", lus.contains(a))
            lus
        }
        val partout = arrayOf("Batterie 78,0 %", "moy. 1", "kWh", "Arrêt sous 30 %", "Portes verrouillées", "Déverrouillez pour arrêter")
        lire("maintenant", *partout, "Ventilation 4 · A/C", "Extérieur 12 °C", "Restant 1 h 48", "arrêt à 08:40")
        lire("cycle en marche", *partout, "Cycle 1 / 3", "Restant 13 min", "jusqu’à 07:45")
        lire("attente", *partout, "Clim dans 10 min", "à 07:30")
        lire("chien", *partout, "Pas d’inquiétude", "réglée sur", "Dehors, il fait 12 °C", "Clim en marche depuis 06:40")
        val coupee = lire("surveillance", *partout, "SURVEILLANCE CAMÉRA", "filmé en continu, à 360°", "arrêt à 08:40", "Clim coupée pendant la surveillance")
        assertTrue(coupee, !coupee.contains("22 °C"))
        val allumee = lire("surveillance, clim allumée", *partout, "SURVEILLANCE CAMÉRA", "filmé en continu, à 360°", "Clim en marche : 22 °C")
        assertTrue(allumee, !allumee.contains("Clim coupée"))
        lire("camping caméra + eCall", *partout, "Surveillance vidéo active", "filmé en continu, à 360°", "eCall actif", "En marche depuis 12 min")
        lire("camping nuit", *partout, "Bonne nuit.", "Ventilation 2 · A/C", "Extérieur 12 °C", "Sans limite de durée")
        lire("camping sans message", *partout, "Ventilation AUTO")
        // Portes non verrouillées : le retour n'est pas guetté, on ne promet pas que déverrouiller arrête.
        val echec = lire("verrou en échec", "Portes non verrouillées")
        assertTrue(echec, !echec.contains("Déverrouillez"))
    }

    @Test
    fun `en mode chien le grand chiffre est la consigne, l'exterieur est loin et petit`() {
        regler()
        ouvrir(cas().getValue("chien")) { _, racine ->
            assertEquals("22 °C", texte(racine, R.id.keeper_degrees))
            assertEquals("Température de consigne", texte(racine, R.id.keeper_setpoint))
            assertEquals("", texte(racine, R.id.keeper_outside))
            assertTrue(texte(racine, R.id.keeper_status).endsWith("\nDehors, il fait 12 °C"))
        }
        // Illisible : rien, plutôt que « Dehors, il fait – ».
        ouvrir(etat(demande(chien = true), dehors = null)) { _, racine ->
            assertTrue(!texte(racine, R.id.keeper_status).contains("Dehors"))
        }
    }

    @Test
    fun `les boutons sont a la meme hauteur avec ou sans REC`() {
        regler()
        fun bas(cas: String, rec: Boolean) = ouvrir(cas().getValue(cas), rec) { _, r -> rect(r.findViewById(R.id.keeper_stop), r).bottom }
        assertEquals(1, setOf(bas("maintenant", false), bas("surveillance", false), bas("surveillance", true),
            bas("camping caméra", true), bas("verrou en échec", false)).size)
    }

    @Test
    fun `l'air s'anime seulement quand la clim tourne`() {
        regler()
        fun anime(cas: String) = ouvrir(cas().getValue(cas)) { _, r -> r.findViewById<KeeperAirView>(R.id.keeper_air).actif }
        for (c in listOf("maintenant", "cycle en marche", "chien")) assertTrue(c, anime(c))
        for (c in listOf("attente", "surveillance", "camping nuit", "camping caméra", "camping eCall", "camping sans message")) assertTrue(c, !anime(c))
    }

    @Test
    fun `orange au-dessus de l'exterieur, bleu en dessous, blanc sans clim`() {
        regler()
        fun voir(e: PreClimate.Etat) = ouvrir(e) { a, r ->
            val air = r.findViewById<KeeperAirView>(R.id.keeper_air)
            val c = r.findViewById<TextView>(R.id.keeper_degrees).currentTextColor
            air.tendance to mapOf(a.getColor(R.color.keeper_heat) to "orange", a.getColor(R.color.keeper_cool) to "bleu",
                a.getColor(R.color.keeper_ink) to "blanc")[c]
        }
        assertEquals(PreClimateTrend.HEATING to "orange", voir(etat(demande(), dehors = 4f)))
        assertEquals(PreClimateTrend.COOLING to "bleu", voir(etat(demande(), dehors = 36f)))
        assertEquals("extérieur illisible", PreClimateTrend.HOLDING to "bleu", voir(etat(demande(), dehors = null)))
        assertEquals("blanc", voir(cas().getValue("attente")).second)
        assertEquals("blanc", voir(cas().getValue("camping caméra")).second)
    }

    @Test
    fun `la lanterne et les etoiles sont sur tous les ecrans du camping, et eux seuls`() {
        regler()
        fun nuit(cas: String) = ouvrir(cas().getValue(cas)) { _, r -> r.findViewById<KeeperNightView>(R.id.keeper_night).actif }
        for (c in cas().keys) assertEquals(c, c.startsWith("camping"), nuit(c))
    }

    @Test
    fun `la photo du camping et sa lanterne ont le meme cadrage`() {
        regler()
        ouvrir(cas().getValue("camping nuit")) { _, racine ->
            val photo = racine.findViewById<ImageView>(R.id.keeper_photo)
            val nuit = racine.findViewById<KeeperNightView>(R.id.keeper_night)
            assertEquals(rect(photo, racine), rect(nuit, racine))
            assertEquals(photo.translationX, nuit.translationX, 0f)
            val c = KeeperNightView.cadrage(nuit.width, nuit.height)
            // La lanterne (150, 349) de la photo tombe au même endroit par la matrice de l'image.
            val k = photo.drawable.intrinsicWidth / KeeperPhoto.LARGEUR
            val p = floatArrayOf(150f * k, 349f * k)
            photo.imageMatrix.mapPoints(p)
            assertEquals(c.dx + 150f * c.k, p[0], 1f)
            assertEquals(c.dy + 349f * c.k, p[1], 1f)
            // La photo couvre toute la vue.
            assertTrue(c.dx <= 0f && c.dy <= 0f && c.dy + KeeperPhoto.HAUTEUR * c.k >= nuit.height - 1f)
        }
    }

    @Test
    fun `les ondes et les feux sont en surveillance, et la seulement`() {
        regler()
        fun veille(cas: String) = ouvrir(cas().getValue(cas)) { _, r -> r.findViewById<KeeperWatchView>(R.id.keeper_watch_fx).actif }
        for (c in cas().keys) assertEquals(c, c.startsWith("surveillance"), veille(c))
    }

    @Test
    fun `les ondes et les feux sont cales sur la photo de surveillance`() {
        regler()
        ouvrir(cas().getValue("surveillance")) { _, racine ->
            val photo = racine.findViewById<ImageView>(R.id.keeper_photo)
            val fx = racine.findViewById<KeeperWatchView>(R.id.keeper_watch_fx)
            assertEquals(rect(photo, racine), rect(fx, racine))
            assertEquals(photo.translationX, fx.translationX, 0f)
            val c = KeeperPhoto.centree(fx.width, fx.height)
            val k = photo.drawable.intrinsicWidth / KeeperPhoto.LARGEUR
            val p = floatArrayOf(502f * k, 253f * k)
            photo.imageMatrix.mapPoints(p)
            assertEquals(c.x(502f), p[0], 1f)
            assertEquals(c.y(253f), p[1], 1f)
        }
    }

    @Test
    fun `en surveillance l'effet suit le voile quand il est demande`() {
        regler()
        val prefs = ctx.getSharedPreferences("mg4_settings", 0)
        for (suit in listOf(false, true)) {
            prefs.edit().putBoolean("preclim_surv_follows_screen", suit).commit()
            ouvrir(cas().getValue("surveillance")) { activite, racine ->
                champ(activite, "eveilJusqua").setLong(activite, 0L)
                PreClimate.ecouteur!!.invoke(PreClimate.etat!!)
                assertEquals(!suit, racine.findViewById<KeeperWatchView>(R.id.keeper_watch_fx).actif)
            }
        }
        prefs.edit().remove("preclim_surv_follows_screen").commit()
    }

    @Test
    fun `les feux respirent sans clignoter`() {
        val fx = KeeperWatchView(ctx)
        val forces = List(2_000) { fx.avancer(0.04f); fx.feux() }
        assertTrue(forces.all { it in 0.1f..1f } && forces.max() - forces.min() > 0.8f)
        assertTrue(forces.zipWithNext().all { (a, b) -> kotlin.math.abs(a - b) < 0.06f })
    }

    @Test
    fun `avec une image importee, les particules de la clim remplacent les autres effets`() {
        regler()
        val m = com.mg4.control.model.KeeperMode.entries
        val b = android.graphics.Bitmap.createBitmap(1440, 1080, android.graphics.Bitmap.Config.ARGB_8888)
        m.forEach { com.mg4.control.util.KeeperImageStore.enregistrer(ctx, it, com.mg4.control.util.KeeperImageStore.Lue(b, "x.jpg"),
            com.mg4.control.model.KeeperFraming(dim = 30)) }
        try {
            for ((c, e) in cas()) ouvrir(e) { _, r ->
                fun actif(id: Int) = r.findViewById<com.mg4.control.ui.widget.KeeperEffectView>(id).actif
                assertTrue("$c : lanterne", !actif(R.id.keeper_night))
                assertTrue("$c : ondes", !actif(R.id.keeper_watch_fx))
                // Les lucioles : partout où la clim tourne, avertissement du camping compris.
                assertEquals("$c : particules", !c.startsWith("surveillance") && !c.startsWith("attente"), actif(R.id.keeper_air))
                assertEquals("$c : cadre rouge", c.startsWith("surveillance"), r.findViewById<View>(R.id.keeper_red_frame).isShown)
                val photo = r.findViewById<ImageView>(R.id.keeper_photo)
                assertEquals("$c : photo décalée", 0f, photo.translationX, 0f)
                assertTrue("$c : assombrie", photo.colorFilter != null)
                // L'image remplit sa place.
                val coins = android.graphics.RectF(0f, 0f, photo.drawable.intrinsicWidth.toFloat(), photo.drawable.intrinsicHeight.toFloat())
                photo.imageMatrix.mapRect(coins)
                assertTrue("$c : $coins", coins.left <= 0.5f && coins.top <= 0.5f && coins.right >= photo.width - 0.5f && coins.bottom >= photo.height - 0.5f)
            }
            // Camping : la consigne prend la couleur des particules, même sur l'avertissement.
            ouvrir(cas().getValue("camping caméra")) { a, r ->
                assertEquals(a.getColor(R.color.keeper_heat), r.findViewById<TextView>(R.id.keeper_degrees).currentTextColor)
            }
        } finally {
            m.forEach { com.mg4.control.util.KeeperImageStore.retablir(ctx, it) }
        }
    }

    @Test
    fun `une image importee illisible laisse celle d'origine et ses animations`() {
        regler()
        val camp = com.mg4.control.model.KeeperMode.CAMP
        val b = android.graphics.Bitmap.createBitmap(1440, 720, android.graphics.Bitmap.Config.ARGB_8888)
        com.mg4.control.util.KeeperImageStore.enregistrer(ctx, camp, com.mg4.control.util.KeeperImageStore.Lue(b, "x.jpg"), com.mg4.control.model.KeeperFraming())
        com.mg4.control.util.KeeperImageStore.image(ctx, camp)!!.fichier.writeText("abîmée")
        try {
            ouvrir(cas().getValue("camping nuit")) { _, r ->
                PreClimate.ecouteur!!.invoke(PreClimate.etat!!)
                assertTrue(r.findViewById<KeeperNightView>(R.id.keeper_night).actif)
                assertTrue(r.findViewById<ImageView>(R.id.keeper_photo).let { it.drawable != null && it.colorFilter == null })
            }
        } finally {
            com.mg4.control.util.KeeperImageStore.retablir(ctx, camp)
        }
    }

    @Test
    fun `la flamme vacille sans jamais s'eteindre`() {
        val nuit = KeeperNightView(ctx)
        val forces = List(2_000) { nuit.avancer(0.04f); nuit.flamme() }
        assertTrue(forces.all { it in 0.15f..1f })
        assertTrue(forces.max() - forces.min() > 0.3f)
        // Pas d'éclair : au plus un dixième d'une image à l'autre.
        assertTrue(forces.zipWithNext().all { (a, b) -> kotlin.math.abs(a - b) < 0.1f })
    }

    @Test
    fun `l'air s'arrete sous le voile et repart au toucher`() {
        regler()
        ouvrir(cas().getValue("maintenant")) { activite, racine ->
            val air = racine.findViewById<KeeperAirView>(R.id.keeper_air)
            champ(activite, "eveilJusqua").setLong(activite, 0L)
            PreClimate.ecouteur!!.invoke(PreClimate.etat!!)
            assertTrue(!air.actif)
            activite.eveiller()
            PreClimate.ecouteur!!.invoke(PreClimate.etat!!)
            assertTrue(air.actif)
        }
    }

    @Test
    fun `l'air chaud monte, l'air froid descend, et tous restent dans l'ecran`() {
        for ((t, sens) in listOf(PreClimateTrend.HEATING to -1, PreClimateTrend.COOLING to 1)) {
            val air = KeeperAirView(ctx).apply { tendance = t; intensite = 1f }
            val avant = air.particules.map { it.y }
            air.avancer(0.04f)
            air.particules.forEachIndexed { i, p ->
                val pas = p.y - avant[i]
                // Passée par un bord, elle revient de l'autre côté.
                assertTrue("$t", pas * sens > 0 || kotlin.math.abs(pas) > 0.5f)
            }
            repeat(5_000) { air.avancer(0.06f) }
            assertTrue(air.particules.all { it.y in -KeeperAirView.BORD - 0.01f..1f + KeeperAirView.BORD + 0.01f })
        }
    }

    @Test
    fun `a la fin, l'ecran se ferme sans rien afficher`() {
        regler()
        val ecrans = listOf("maintenant", "chien", "surveillance", "camping nuit")
        // Un écran par fin, à tour de rôle : chaque photo ouverte pèse en mémoire.
        for ((i, fin) in com.mg4.control.model.PreClimateEnd.entries.withIndex()) {
            val cas = ecrans[i % ecrans.size]
            ouvrir(cas().getValue(cas)) { activite, racine ->
                org.robolectric.shadows.ShadowToast.reset()
                PreClimate.ecouteur!!.invoke(PreClimate.etat!!.copy(phase = PreClimate.Phase.ENDED, end = fin))
                assertTrue("$cas $fin", activite.isFinishing)
                assertEquals("$cas $fin", View.INVISIBLE, racine.visibility)
                // Seule l'annulation du décompte se dit, d'un toast.
                assertEquals("$cas $fin", fin == com.mg4.control.model.PreClimateEnd.CANCELLED,
                    org.robolectric.shadows.ShadowToast.getLatestToast() != null)
            }
        }
    }

    @Test
    fun `apres une minute, la moyenne et le total suivent la puissance`() {
        regler()
        ouvrir(etat(demande(), watts = 2100, energie = com.mg4.control.model.KeeperEnergy.Totals(6.94f, 860))) { _, racine ->
            assertTrue(texte(racine, R.id.keeper_telemetry), texte(racine, R.id.keeper_telemetry)
                .startsWith("Batterie 78,0 %  ·  2\u202f100 W  ·  moy. 860 W  ·  6,9 kWh  ·  "))
        }
        // Une décimale (2026-12-09, sa demande) : 78,46 se lit 78,5 %, jamais tronqué.
        ouvrir(etat(demande(), watts = 2100).copy(soc = 78.46f)) { _, racine ->
            assertTrue(texte(racine, R.id.keeper_telemetry), texte(racine, R.id.keeper_telemetry).startsWith("Batterie 78,5 %  ·  "))
        }
        ouvrir(etat(demande(), watts = 2100, energie = null)) { _, racine ->
            assertTrue(texte(racine, R.id.keeper_telemetry).contains("Consommation"))
            assertTrue(!texte(racine, R.id.keeper_telemetry).contains("kWh"))
        }
    }

    @Test
    fun `la consommation disparait tant qu'elle est illisible`() {
        regler()
        ouvrir(etat(demande(), watts = null, dehors = null, energie = null)) { _, racine ->
            assertTrue(!texte(racine, R.id.keeper_telemetry).contains("Consommation"))
            assertEquals("Extérieur –", texte(racine, R.id.keeper_outside))
        }
    }

    @Test
    fun `le cadre rouge est en surveillance seulement`() {
        regler()
        fun rouge(cas: String) = ouvrir(cas().getValue(cas)) { _, r -> r.findViewById<View>(R.id.keeper_red_frame).isShown }
        for (c in cas().keys) assertEquals(c, c.startsWith("surveillance"), rouge(c))
    }

    @Test
    fun `l'ecran reste sombre en theme clair`() {
        regler(theme = "light")
        ouvrir(cas().getValue("maintenant")) { activite, racine ->
            assertEquals(activite.getColor(R.color.keeper_ink), racine.findViewById<TextView>(R.id.keeper_title).currentTextColor)
            // Les fenêtres aussi, et à la taille de l'écran.
            racine.findViewById<View>(R.id.keeper_action).performClick()
            val valeur = ShadowDialog.getLatestDialog().findViewById<TextView>(R.id.keeper_temp_value)
            assertEquals(0xFFF1F5FC.toInt(), valeur.currentTextColor)
            assertEquals(racine.findViewById<TextView>(R.id.keeper_title).textSize * 46 / 40, valeur.textSize, 1f)
        }
    }

    @Test
    fun `la consigne se regle avec les boutons et garde son unite`() {
        regler()
        ouvrir(cas().getValue("maintenant")) { _, racine ->
            racine.findViewById<View>(R.id.keeper_action).performClick()
            val d = ShadowDialog.getLatestDialog()
            val valeur = d.findViewById<TextView>(R.id.keeper_temp_value)
            assertEquals("22 °C", valeur.text.toString())
            d.findViewById<View>(R.id.keeper_temp_plus).performClick()
            assertEquals("23 °C", valeur.text.toString())
            repeat(20) { d.findViewById<View>(R.id.keeper_temp_minus).performClick() }
            // Bornée à 16, la borne basse de la clim : la position LO (issue #325).
            assertEquals("bornée à la borne basse", "LOW", valeur.text.toString())
            d.findViewById<View>(R.id.keeper_temp_plus).performClick()
            assertEquals("17 °C", valeur.text.toString())
            d.findViewById<View>(R.id.keeper_temp_cancel).performClick()
            assertTrue(!d.isShowing)
        }
    }

    @Test
    fun `en camping la consigne se regle aussi, et l'ecran s'eteint toujours`() {
        regler()
        ouvrir(cas().getValue("camping nuit")) { _, racine ->
            assertEquals("Température", texte(racine, R.id.keeper_action))
            assertEquals("Éteindre l’écran", texte(racine, R.id.keeper_sleep))
            racine.findViewById<View>(R.id.keeper_action).performClick()
            val d = ShadowDialog.getLatestDialog()
            assertEquals("22 °C", d.findViewById<TextView>(R.id.keeper_temp_value).text.toString())
            d.findViewById<View>(R.id.keeper_temp_cancel).performClick()
            racine.findViewById<View>(R.id.keeper_sleep).performClick()
            val voile = racine.findViewById<View>(R.id.preclim_dim)
            assertEquals(View.VISIBLE, voile.visibility)
            assertEquals("noir complet", 1f, voile.alpha, 0.001f)
        }
        for (c in cas().keys) ouvrir(cas().getValue(c)) { _, racine ->
            assertEquals(c, !c.startsWith("surveillance") || c.contains("clim allumée"), racine.findViewById<View>(R.id.keeper_action).isShown)
            assertEquals(c, c.startsWith("camping"), racine.findViewById<View>(R.id.keeper_sleep).isShown)
        }
    }

    @Test
    fun `en camping, les quatre boutons laissent le seuil de batterie sur une ligne`() {
        for (taille in TextSize.entries) for (langue in listOf("fr", "en", "de", "es", "it", "pt", "tr", "pl", "nb", "cs", "ru", "uk")) {
            regler(taille = taille, langue = langue)
            ouvrir(cas().getValue("camping caméra + eCall"), rec = true) { _, racine ->
                assertEquals("$langue ${taille.name}", 1, racine.findViewById<TextView>(R.id.keeper_threshold).lineCount)
            }
        }
    }

    @Test
    fun `les cycles disent ou ils en sont`() {
        regler()
        ouvrir(cas().getValue("cycle en marche")) { _, racine ->
            racine.findViewById<View>(R.id.keeper_cycles).performClick()
            val t = ShadowDialog.getLatestDialog().findViewById<TextView>(R.id.confirm_dialog_message).text.toString()
            assertTrue(t, t.contains("07:45 · en cours") && t.contains("08:10 · à venir"))
        }
    }

    @Test
    fun `l'ecran ne s'attenue pas tant qu'une fenetre est ouverte`() {
        regler()
        ouvrir(cas().getValue("maintenant")) { activite, racine ->
            val voile = racine.findViewById<View>(R.id.preclim_dim)
            champ(activite, "eveilJusqua").setLong(activite, 0L)
            racine.findViewById<View>(R.id.keeper_stop).performClick()
            PreClimate.ecouteur!!.invoke(PreClimate.etat!!)
            assertEquals(View.GONE, voile.visibility)
            ShadowDialog.getLatestDialog().dismiss()
            shadowOf(Looper.getMainLooper()).idle()
            PreClimate.ecouteur!!.invoke(PreClimate.etat!!)
            assertEquals("encore 10 s après la fermeture", View.GONE, voile.visibility)
            champ(activite, "eveilJusqua").setLong(activite, 0L)
            PreClimate.ecouteur!!.invoke(PreClimate.etat!!)
            assertEquals(View.VISIBLE, voile.visibility)
        }
    }

    /** Captures de l'énergie du programme (2026-12-03) : `CAPTURE_DIR=… gradlew test…`. */
    @Test
    fun `capture energie when asked`() {
        val dossier = java.io.File(System.getenv("CAPTURE_DIR") ?: return).also { it.mkdirs() }
        regler()
        val cas = linkedMapOf(
            "surveillance" to etat(demande(surv = true), watts = 40, energie = com.mg4.control.model.KeeperEnergy.Totals(0.1f, 52)),
            "chien" to etat(demande(chien = true), watts = 1850, energie = com.mg4.control.model.KeeperEnergy.Totals(1.2f, 1420)),
            "maintenant" to etat(demande(), watts = 2100, energie = com.mg4.control.model.KeeperEnergy.Totals(0.4f, 2030)),
        )
        for ((nom, e) in cas) ouvrir(e) { _, racine ->
            val b = android.graphics.Bitmap.createBitmap(1920, 720, android.graphics.Bitmap.Config.ARGB_8888)
            racine.draw(android.graphics.Canvas(b))
            java.io.File(dossier, "keeper_energy_$nom.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
