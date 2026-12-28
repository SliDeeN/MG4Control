package com.mg4.control.service

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.model.BubbleInfo
import com.mg4.control.model.FloatingBar
import com.mg4.control.model.FloatingBars
import com.mg4.control.model.FloatingButton
import com.mg4.control.model.FloatingButtons
import com.mg4.control.model.FloatingMerge
import com.mg4.control.model.FloatingPlace
import com.mg4.control.model.ShowIn
import com.mg4.control.util.FloatingButtonSettings
import com.mg4.control.util.FloatingProfiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowWindowManagerImpl
import java.time.Duration
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Non-régression des boutons et barres flottants (2026-12-28) : des usages tirés au hasard (graines
 * fixes), sur l'écran de la voiture, menu à gauche ou à droite. Chaque test rassemble tous ses ratés.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FloatingSimulationTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val overlay = FloatingButtonsOverlay
    private fun champ(n: String) = FloatingButtonsOverlay::class.java.getDeclaredField(n).apply { isAccessible = true }
    private val lecteur get() = FloatingButtonsOverlay::class.java.getDeclaredMethod("getLecteur")
        .apply { isAccessible = true }.invoke(overlay) as Handler
    private val lireCadre = overlay.lireCadre
    private val rates = mutableListOf<String>()

    private val noire get() = ProjectionHvacZone.barreSysteme(ctx)
    private val gauche get() = Rect(160, noire, 1920, 720)
    private val droite get() = Rect(0, noire, 1760, 720)
    private val plein = Rect(0, 0, 1920, 720)

    @Before fun vider() {
        FloatingProfiles.flush(ctx)
        FloatingProfiles.editingId = null
        for (f in listOf("mg4_settings", "mg4_profiles")) ctx.getSharedPreferences(f, Context.MODE_PRIVATE).edit().clear().commit()
        FloatingButtonSettings.setHideInReverse(ctx, false)
        redemarrer()
    }

    /** Ce que l'objet a en mémoire disparaît avec l'application. */
    private fun redemarrer() {
        champ("dernierCadre").set(overlay, null)
        champ("menuADroite").setBoolean(overlay, false)
        champ("coteVu").setBoolean(overlay, false)
        champ("appliDevant").set(overlay, null)
        (champ("cadres").get(overlay) as MutableMap<*, *>).clear()
    }

    @After fun retirer() {
        overlay.lireCadre = lireCadre
        ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE).edit().clear().commit()
        poser()
    }

    private fun verifierRates(total: Int) = assertEquals("${rates.size} raté(s) sur $total\n" + rates.take(12).joinToString("\n"), 0, rates.size)

    /** Android annonce 1760 px, sans le menu : à gauche ou à droite, la largeur est la même. */
    private fun menuDe(cadre: Rect) {
        val config = android.content.res.Resources::class.java.getMethod("getDisplayAdjustments").invoke(ctx.resources)
            .let { it.javaClass.getMethod("getConfiguration").invoke(it) }
        val f = config.javaClass.getField("windowConfiguration").get(config)
        f.javaClass.getMethod("setAppBounds", Rect::class.java).invoke(f, Rect(cadre.left, 0, cadre.right, 720))
        laisser(cadre)
    }
    private fun laisser(cadre: Rect) { overlay.lireCadre = { Rect(cadre) } }

    private fun attendre(ms: Long = 0) {
        shadowOf(lecteur.looper).idle()
        repeat(3) {
            shadowOf(lecteur.looper).idleFor(Duration.ofMillis(if (it == 0) ms else 0))
            shadowOf(Looper.getMainLooper()).idle()
        }
        if (ms > 0) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
    }
    private fun poser() { FloatingButtonsOverlay.refresh(ctx); attendre(); attendre(1_100) }

    @Suppress("DEPRECATION")
    private fun devant(paquet: String) {
        shadowOf(lecteur.looper).idle()
        shadowOf(ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager)
            .setTasks(listOf(ActivityManager.RunningTaskInfo().apply { topActivity = ComponentName(paquet, "$paquet.Main") }))
    }

    private fun params(v: View) = v.layoutParams as WindowManager.LayoutParams
    private fun fenetres(): List<View> = Shadow.extract<ShadowWindowManagerImpl>(ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).views
        .filter { params(it).title.toString().let { t -> t.startsWith(BARRE) || t.startsWith(BULLE) || t == "MG4Control déplacement" } }
        .onEach { mettreEnPage(it) }
    private fun mettreEnPage(v: View) {
        v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }
    /** Où la fenêtre se voit, sur l'écran réel. */
    private fun ou(v: View): Rect { mettreEnPage(v); return params(v).let { p ->
        val x = if (p.gravity and Gravity.RIGHT == Gravity.RIGHT) 1920 - p.x - v.measuredWidth else p.x
        Rect(x, p.y, x + v.measuredWidth, p.y + v.measuredHeight) } }

    private fun toucher(v: View, action: Int, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        MotionEvent.obtain(t, t, action, x, y, 0).let { v.dispatchTouchEvent(it); it.recycle() }
    }
    private fun glisser(v: View, dx: Float, dy: Float) {
        toucher(v, MotionEvent.ACTION_DOWN, 20f, 20f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        for (i in 1..4) toucher(v, MotionEvent.ACTION_MOVE, 20f + dx * i / 4, 20f + dy * i / 4)
        toucher(v, MotionEvent.ACTION_UP, 20f + dx, 20f + dy)
        attendre()
    }

    private val actions = listOf("HVAC_POPUP", "QUICK_SETTINGS", "VEHICLE_POWER_OFF", "DRIVE_MODE_CYCLE")
    private fun bouton(h: Random): FloatingButton = FloatingButtonSettings.add(ctx, actions[h.nextInt(actions.size)]).let {
        it.copy(actionLabel = "Raccourci ${h.nextInt(1000)}", size = h.nextInt(101), textSp = 12 + h.nextInt(16),
            x = 0.05f + 0.9f * h.nextFloat(), y = 0.05f + 0.9f * h.nextFloat(), iconContent = if (h.nextBoolean()) true else null)
            .also { b -> FloatingButtonSettings.update(ctx, b) } }
    private fun barre(h: Random): FloatingBar {
        val b = FloatingButtonSettings.addBar(ctx, "HVAC_POPUP")
        val plus = (0..h.nextInt(3)).map { i -> if (h.nextInt(3) == 0) FloatingButtonSettings.barInfo(listOf("TIME", "SOC", "SPEED")[i % 3])
            else FloatingButtonSettings.barIcon(actions[1 + i % 3]) }
        return b.copy(items = b.items!! + plus, vertical = if (h.nextInt(3) == 0) true else null, sizeDp = 44 + h.nextInt(40), gapDp = 12 + h.nextInt(40),
            x = 0.05f + 0.9f * h.nextFloat(), y = 0.05f + 0.9f * h.nextFloat()).also { FloatingButtonSettings.updateBar(ctx, it) }
    }

    // ── La mise à jour depuis la version publique ──

    /** Un bouton posé avant la 2.7.2 n'a pas de place par application : il reste où la 2.7.1 le mettait. */
    private fun commeAvant(menu: Rect) {
        for (graine in 1..graines(40)) {
            vider(); menuDe(menu)
            val b = bouton(Random(graine.toLong()))
            devant("launcher"); poser()
            val r = ou(fenetres().single())
            // 2.7.1 : dans ce que laissent le menu et la barre noire, que son écran commence là ou non.
            val (x, y) = FloatingButtons.topLeft(b.x, b.y, r.width(), r.height(), 1760, 720)
            val attendu = menu.left + x to (menu.top + y).coerceAtMost(720 - r.height())
            if (abs(attendu.first - r.left) > 1 || abs(attendu.second - r.top) > 1) rates += "graine $graine : 2.7.1 $attendu, ici ${r.left to r.top}"
        }
        verifierRates(graines(40))
    }
    @Test fun `boutons de la 2_7_1, menu a gauche, meme place`() = commeAvant(gauche)
    @Test fun `boutons de la 2_7_1, menu a droite, meme place`() = commeAvant(droite)

    // ── Déplacer ──

    /** Lâché quelque part dans une application, il y est retrouvé : retour, menu, redémarrage. */
    private fun deplacements(menu: Rect) {
        for (graine in 1..graines(40)) {
            val h = Random(graine.toLong())
            vider(); menuDe(menu)
            val ici = { fenetres().single() }
            if (h.nextBoolean()) bouton(h) else barre(h)
            val cadres = mapOf("a" to menu, "b" to if (h.nextBoolean()) plein else menu, "c" to menu)
            devant("a"); poser()
            val laches = HashMap<String, Rect>()
            for (p in listOf("a", "b", "c", "a", "b")) {
                laisser(cadres.getValue(p)); devant(p); attendre(1_100); attendre(1_100)
                if (h.nextInt(4) > 0 || p !in laches) {
                    val avant = ou(ici())
                    val dx = -1000f + 2000f * h.nextFloat(); val dy = -500f + 1000f * h.nextFloat()
                    glisser(ici(), dx, dy); attendre(700)
                    val r = ou(ici())
                    laches[p] = r
                    val c = cadres.getValue(p)
                    if (r.left < c.left && params(ici()).type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY || r.right > maxOf(c.right, r.width()) && params(ici()).type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY || r.top < 0 || r.bottom > 720)
                        rates += "graine $graine, $p : hors de l'écran $r dans $c"
                    // Il suit le doigt : son centre, arrêté aux bords.
                    val cx = (avant.exactCenterX() + dx).coerceIn(c.left + r.width() / 2f, maxOf(c.right - r.width() / 2f, c.left + r.width() / 2f))
                    if (params(ici()).type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY && abs(cx - r.exactCenterX()) > 2f)
                        rates += "graine $graine, $p : centre $cx voulu, ${r.exactCenterX()}"
                } else if (!pareil(laches[p]!!, ou(ici()))) rates += "graine $graine, retour dans $p : ${laches[p]} puis ${ou(ici())}"
            }
            // Un tour complet, puis un redémarrage de l'application, dans chacune.
            for (tour in listOf("tour", "redémarrage")) for (p in laches.keys.sorted()) {
                laisser(cadres.getValue(p)); devant(p)
                if (tour == "redémarrage") { FloatingButtonSettings.setEnabled(ctx, false); poser(); redemarrer(); FloatingButtonSettings.setEnabled(ctx, true); poser(); attendre(1_100) }
                else { attendre(1_100); attendre(1_100) }
                if (!pareil(laches[p]!!, ou(ici()))) rates += "graine $graine, $tour dans $p : ${laches[p]} puis ${ou(ici())}"
                if (ici().visibility != View.VISIBLE) rates += "graine $graine, $tour dans $p : caché"
            }
        }
        verifierRates(graines(40))
    }
    private fun pareil(a: Rect, b: Rect) = abs(a.left - b.left) <= 2 && abs(a.top - b.top) <= 2 && abs(a.width() - b.width()) <= 1
    @Test fun `lache puis retrouve partout, menu a gauche`() = deplacements(gauche)
    @Test fun `lache puis retrouve partout, menu a droite`() = deplacements(droite)

    // ── Toucher ──

    /** Chaque point d'une barre lance ce qu'on y voit, et rien d'autre. */
    @Test fun `chaque point d une barre lance ce qui s y voit`() {
        menuDe(gauche)
        var points = 0
        for (graine in 1..graines(40)) {
            vider()
            val b = barre(Random(graine.toLong()))
            devant("a"); poser()
            val v = fenetres().single() as FloatingBarView
            for (x in 0 until v.width step 7) for (y in 0 until v.height step 9) {
                points++
                val vu = (0 until v.childCount).firstOrNull { i -> v.getChildAt(i).let { (if (b.vertical == true) x >= FloatingBars.PAD && x < v.width - FloatingBars.PAD else x >= it.left && x < it.right) && y >= it.top && y < it.bottom } }
                val lance = v.rangEn(x.toFloat(), y.toFloat())
                // Debout, toute la largeur de la ligne répond pour son élément : on compare la ligne.
                // À un pixel près au bord d'une case : elles sont arrondies.
                if (vu != lance && listOf(-1, 1).none { d -> v.rangEn(x + d.toFloat(), y.toFloat()) == vu || v.rangEn(x.toFloat(), y + d.toFloat()) == vu })
                    rates += "graine $graine ($x, $y) : on voit $vu, on lance $lance"
            }
            // Et le vrai appui, au milieu de chaque élément.
            b.items!!.forEachIndexed { i, e ->
                while (shadowOf(ctx).nextStartedService != null) Unit
                val c = v.getChildAt(i)
                toucher(v, MotionEvent.ACTION_DOWN, c.left + c.width / 2f, c.top + c.height / 2f)
                toucher(v, MotionEvent.ACTION_UP, c.left + c.width / 2f, c.top + c.height / 2f)
                val slot = shadowOf(ctx).nextStartedService?.getStringExtra(MG4ControlService.EXTRA_ADV_SLOT)
                val voulu = if (BubbleInfo.isInfo(e)) null else "floating:${e.id}"
                if (slot != voulu) rates += "graine $graine, élément $i : $slot au lieu de $voulu"
            }
            for (i in 0 until v.childCount) v.getChildAt(i).let { if (it.left < 0 || it.top < 0 || it.right > v.width || it.bottom > v.height) rates += "graine $graine : élément $i déborde" }
        }
        assertTrue(points > 10_000)
        verifierRates(points)
    }

    // ── Informations ──

    /** La valeur arrive après la pose : le bouton doit rester centré là où il a été lâché. */
    @Test fun `une information reste a sa place quand sa valeur arrive`() {
        menuDe(gauche)
        val maj = FloatingButtonsOverlay::class.java.getDeclaredMethod("montrerInfo", String::class.java, String::class.java, java.lang.Boolean::class.java).apply { isAccessible = true }
        for (x in listOf(0.04f, 0.3f, 0.5f, 0.97f)) for (style in listOf("value", "label", "icon")) for (haut in listOf(false, true)) {
            vider()
            val b = FloatingButtonSettings.addInfo(ctx, "PROFILE").copy(infoStyle = style, size = 0, textSp = 24, x = x, y = 0.5f, topBar = if (haut) true else null)
            FloatingButtonSettings.update(ctx, b)
            devant("a"); poser()
            val v = fenetres().single()
            maj.invoke(overlay, b.id, "—", null)
            val court = ou(v)
            maj.invoke(overlay, b.id, "Autoroute avec les enfants", null)
            val long = ou(v)
            val cadre = if (haut) plein else gauche
            val centre = (cadre.left + x * cadre.width()).coerceIn(cadre.left + long.width() / 2f, cadre.right - long.width() / 2f)
            if (abs(long.exactCenterX() - centre) > 2f) rates += "x=$x $style haut=$haut : ${court.left}..${court.right} puis ${long.left}..${long.right}, centre voulu $centre"
            if (long.left < cadre.left || long.right > cadre.right) rates += "x=$x $style haut=$haut : sort de l'écran, ${long.left}..${long.right}"
        }
        verifierRates(24)
    }

    /** La valeur montrée un instant après un appui, plus large que le titre : centrée aussi, puis tout revient. */
    @Test fun `la valeur montree apres un appui ne sort pas de l ecran`() {
        menuDe(gauche)
        val b = FloatingButtonSettings.add(ctx, "DRIVE_MODE_CYCLE").copy(actionLabel = "Mode", size = 0, textSp = 24, x = 0.01f, y = 0.5f)
        FloatingButtonSettings.update(ctx, b)
        devant("a"); poser()
        val v = fenetres().single()
        val avant = ou(v)
        val bulle = (champ("bulles").get(overlay) as Map<*, *>)[b.id]!!
        FloatingButtonsOverlay::class.java.getDeclaredMethod("eclair", bulle.javaClass, String::class.java).apply { isAccessible = true }.invoke(overlay, bulle, "Personnalisé, sport et confort")
        val pendant = ou(v)
        assertTrue("plus large : $avant puis $pendant", pendant.width() > avant.width() + 50)
        assertTrue("$pendant passe sous le menu", pendant.left >= gauche.left)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(3_000))
        assertEquals(avant, ou(v))
    }

    // ── Bouton ↔ barre ──

    /** Un bouton de la barre du haut (option de la 2.7.1) à qui on ajoute un élément : la barre reste en haut. */
    @Test fun `un bouton de la barre du haut qui devient une barre reste en haut`() {
        menuDe(gauche)
        val b = FloatingButtonSettings.add(ctx, "HVAC_POPUP").copy(x = 0.3f, y = 0.5f, topBar = true)
        FloatingButtonSettings.update(ctx, b)
        devant("a"); poser()
        val avant = ou(fenetres().single())
        FloatingButtonSettings.buttonToBar(ctx, FloatingMerge.toBar(b, FloatingButtonSettings.barIcon("QUICK_SETTINGS")))
        poser()
        val r = ou(fenetres().single())
        assertEquals(avant.exactCenterX(), r.exactCenterX(), 2f)
        assertTrue("elle touche la barre du haut : $r", r.top < noire)
    }

    // ── Enchaînements d'écrans, boutons et barres mêlés ──

    private fun enchainements(menu: Rect) {
        for (graine in System.getenv("SIMU_GRAINE")?.toIntOrNull()?.let { g -> List(60) { g } } ?: (1..graines(30)).toList()) {
            val h = Random(100L + graine)
            vider(); menuDe(menu)
            val paquets = listOf("a", "b", "c", "d")
            val cadres = paquets.associateWith { if (h.nextBoolean()) plein else menu }
            fun place() = (0.12f + 0.76f * h.nextFloat()).let { x -> if (h.nextInt(3) == 0) FloatingPlace(x, 0.05f, true) else FloatingPlace(x, 0.2f + 0.6f * h.nextFloat()) }
            fun places() = paquets.filter { h.nextBoolean() }.associateWith { place() }.ifEmpty { null }
            fun regle() = when (h.nextInt(3)) { 0 -> null; 1 -> ShowIn(only = true, apps = paquets.filter { h.nextBoolean() }); else -> ShowIn(apps = paquets.filter { h.nextBoolean() }) }
            repeat(2) { bouton(h).let { b -> FloatingButtonSettings.update(ctx, b.copy(places = places(), showIn = regle(), dimIdle = if (h.nextBoolean()) true else null, ownStyle = true)) } }
            repeat(2) { barre(h).let { b -> FloatingButtonSettings.updateBar(ctx, b.copy(places = places(), showIn = regle())) } }
            // La voiture démarre sur l'accueil, menu affiché.
            devant("launcher"); laisser(menu); poser()
            var dernier = "launcher"
            repeat(8) {
                dernier = paquets[h.nextInt(4)]
                devant(dernier)
                val retard = 100L * h.nextInt(6); val reste = 100L * (1 + h.nextInt(12))
                fun passer(ms: Long) { var t = 0L; while (t < ms) { shadowOf(lecteur.looper).idleFor(Duration.ofMillis(100)); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)); t += 100; fenetres() } }
                passer(retard); laisser(cadres.getValue(dernier)); passer(reste)
            }
            attendre(1_100); attendre(1_100); attendre(1_100)
            val c = cadres.getValue(dernier)
            fun verifier(id: String, titre: String, p: FloatingPlace, places: Map<String, FloatingPlace>?, regle: ShowIn?, v: View?) {
                val vu = regle == null || (dernier in regle.apps.orEmpty()) == (regle.only == true)
                if (v == null) { rates += "graine $graine, $titre $id : pas de fenêtre"; return }
                if ((v.visibility == View.VISIBLE) != vu) { rates += "graine $graine, $titre dans $dernier : visible=${v.visibility == View.VISIBLE}, attendu $vu"; return }
                if (!vu) return
                val r = ou(v)
                val cc = if (p.top == true) plein else if (places == null) menu else c
                val cx = (cc.left + p.x * cc.width()).coerceIn(cc.left + r.width() / 2f, maxOf(cc.left + r.width() / 2f, cc.right - r.width() / 2f))
                if (abs(cx - r.exactCenterX()) > 2f) rates += "graine $graine, $titre dans $dernier (${if (c == plein) "plein" else "menu"}, haut=${p.top}, places=${places?.keys}) : centre ${r.exactCenterX()}, attendu $cx"
                if (v.alpha < 0.3f) rates += "graine $graine, $titre dans $dernier : presque invisible (${v.alpha})"
            }
            @Suppress("UNCHECKED_CAST") val poses = (champ("bulles").get(overlay) as Map<String, Any>) + (champ("barres").get(overlay) as Map<String, Any>)
            fun vue(id: String) = poses[id]?.let { f -> f.javaClass.getMethod("getVue").apply { isAccessible = true }.invoke(f) as View }
            FloatingButtonSettings.buttons(ctx).forEach { b -> verifier(b.id, "bouton", b.places?.get(dernier) ?: FloatingPlace(b.x, b.y, b.topBar), b.places, b.showIn, vue(b.id)) }
            FloatingButtonSettings.bars(ctx).forEach { b -> verifier(b.id, "barre", b.places?.get(dernier) ?: FloatingPlace(b.x, b.y, b.topBar), b.places, b.showIn, vue(b.id)) }
            if (fenetres().size != 4) rates += "graine $graine : ${fenetres().size} fenêtres pour 4 éléments"
        }
        verifierRates(graines(120))
    }
    @Test fun `boutons et barres, enchainements d ecrans, menu a gauche`() = enchainements(gauche)
    @Test fun `boutons et barres, enchainements d ecrans, menu a droite`() = enchainements(droite)

    /**
     * L'écran rame : deux relectures de l'application se suivent, avant la fin du fondu. Une barre qui
     * changeait de couche restait effacée, et retenait toutes les autres (trouvé le 2026-12-28).
     */
    @Test fun `deux relectures d affilee pendant le fondu ne font rien disparaitre`() {
        menuDe(gauche)
        val h = Random(3)
        val a = barre(h).let { b -> b.copy(places = mapOf("a" to FloatingPlace(0.3f, 0.5f), "b" to FloatingPlace(0.3f, 0.05f, true)), showIn = ShowIn(only = true, apps = listOf("a"))) }
        FloatingButtonSettings.updateBar(ctx, a)
        FloatingButtonSettings.update(ctx, bouton(h).copy(places = mapOf("a" to FloatingPlace(0.7f, 0.5f), "b" to FloatingPlace(0.2f, 0.5f))))
        devant("a"); poser()
        fun visibles() = fenetres().count { it.visibility == View.VISIBLE && it.alpha > 0.3f }
        assertEquals(2, visibles())
        val lue = FloatingButtonsOverlay::class.java.getDeclaredMethod("applicationLue", String::class.java).apply { isAccessible = true }
        devant("b")
        repeat(2) { lue.invoke(overlay, "b") }
        attendre(1_100); attendre(1_100)
        assertEquals("le bouton, dans b", 1, visibles())
        devant("a"); attendre(1_100); attendre(1_100)
        assertEquals("les deux, de retour dans a", 2, visibles())
    }

    // ── Ce qui doit tout cacher ──

    @Test fun `marche arriere, mode garage et interrupteur cachent tout, puis tout revient`() {
        menuDe(gauche)
        val h = Random(7)
        repeat(3) { bouton(h); barre(h) }
        devant("a"); poser()
        fun visibles() = fenetres().count { it.visibility == View.VISIBLE }
        assertEquals(6, visibles())
        val places = fenetres().map { ou(it) }
        fun arriere(oui: Boolean) { champ("marcheArriere").setBoolean(overlay, oui); FloatingButtonsOverlay::class.java.getDeclaredMethod("appliquerVisibilite").apply { isAccessible = true }.invoke(overlay) }
        arriere(true); assertEquals("marche arrière", 0, visibles())
        devant("b"); attendre(1_100); assertEquals("même en changeant d'application", 0, visibles())
        arriere(false); assertEquals(6, visibles())
        com.mg4.control.util.GarageMode.setOn(ctx, true); poser(); assertEquals("mode garage", 0, visibles())
        com.mg4.control.util.GarageMode.setOn(ctx, false); poser(); assertEquals(6, visibles())
        FloatingButtonSettings.setEnabled(ctx, false); poser(); assertEquals("interrupteur", 0, visibles())
        FloatingButtonSettings.setEnabled(ctx, true); poser(); assertEquals(6, visibles())
        assertEquals(places, fenetres().map { ou(it) })
    }

    /** Plus de tirages pour une recherche poussée : SIMU_FOIS=10. */
    private fun graines(n: Int) = n * (System.getenv("SIMU_FOIS")?.toIntOrNull() ?: 1)

    private companion object {
        const val BARRE = "MG4Control barre flottante"
        const val BULLE = "MG4Control bouton flottant"
    }
}
