package com.mg4.control.service

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.mg4.control.model.FloatingBar
import com.mg4.control.model.FloatingPlace
import com.mg4.control.model.ShowIn
import com.mg4.control.util.FloatingButtonSettings
import com.mg4.control.util.FloatingProfiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowWindowManagerImpl
import java.time.Duration

/** Issue #328 (2026-12-22) : la barre à l'écran — toucher, écart sans action, place par application. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "fr-w1920dp-h720dp-mdpi")
class FloatingBarOverlayTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val lecteur get() = FloatingButtonsOverlay::class.java.getDeclaredMethod("getLecteur")
        .apply { isAccessible = true }.invoke(FloatingButtonsOverlay) as Handler

    private val lireCadre = FloatingButtonsOverlay.lireCadre

    @Before fun vider() {
        FloatingProfiles.editingId = null
        for (f in listOf("mg4_settings", "mg4_profiles")) ctx.getSharedPreferences(f, Context.MODE_PRIVATE).edit().clear().commit()
        FloatingButtonSettings.setHideInReverse(ctx, false)
        // L'objet garde ses dernières mesures d'un test à l'autre.
        FloatingButtonsOverlay::class.java.getDeclaredField("dernierCadre").apply { isAccessible = true }.set(FloatingButtonsOverlay, null)
        FloatingButtonsOverlay::class.java.getDeclaredField("menuADroite").apply { isAccessible = true }.setBoolean(FloatingButtonsOverlay, false)
        (FloatingButtonsOverlay::class.java.getDeclaredField("cadres").apply { isAccessible = true }.get(FloatingButtonsOverlay) as MutableMap<*, *>).clear()
    }

    @After fun retirer() {
        FloatingButtonsOverlay.lireCadre = lireCadre
        ctx.getSharedPreferences("mg4_settings", Context.MODE_PRIVATE).edit().clear().commit()
        poser()
    }

    /**
     * Le fil de lecture finit le relevé en cours : avancer l'horloge pendant celui-ci repousserait le
     * suivant au-delà de l'attente, et l'application qui arrive ne serait pas lue (échec 1 fois sur 3).
     */
    private fun finirLecture() = shadowOf(lecteur.looper).idle()

    private fun attendre(ms: Long = 0) {
        finirLecture()
        // Les deux fils se répondent : quelques allers-retours.
        repeat(3) {
            shadowOf(lecteur.looper).idleFor(Duration.ofMillis(if (it == 0) ms else 0))
            shadowOf(Looper.getMainLooper()).idle()
        }
        // Un changement d'écran prend un instant : effacée, puis montrée à sa place.
        if (ms > 0) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
    }

    /** Posées, et l'écran mesuré une première fois. */
    private fun poser() { FloatingButtonsOverlay.refresh(ctx); attendre(); attendre(1_100) }

    @Suppress("DEPRECATION")
    private fun premierPlan(vararg paquets: String) {
        finirLecture()
        val t = paquets.map { p -> ActivityManager.RunningTaskInfo().apply { topActivity = ComponentName(p, "$p.Main") } }
        shadowOf(ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).setTasks(t)
    }

    private fun fenetres(): List<View> {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return Shadow.extract<ShadowWindowManagerImpl>(wm).views
    }

    private fun params(v: View) = v.layoutParams as WindowManager.LayoutParams
    /** Bord gauche sur l'écran réel : la fenêtre est accrochée au bord que le menu ne touche pas. */
    private fun bord(v: View): Int = params(v).let { p ->
        if (p.gravity and android.view.Gravity.RIGHT == android.view.Gravity.RIGHT) 1920 - p.x - v.measuredWidth else p.x }

    /** Vue posée et mise en page : Robolectric n'affiche pas la fenêtre lui-même. */
    private fun fenetre(titre: String): View = fenetres().last { params(it).title.toString() == titre }.also {
        it.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        it.layout(0, 0, it.measuredWidth, it.measuredHeight)
    }

    private fun toucher(v: View, action: Int, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(t, t, action, x, y, 0)
        v.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun appuiCourt(v: View, x: Float, y: Float) {
        while (shadowOf(ctx).nextStartedService != null) Unit
        toucher(v, MotionEvent.ACTION_DOWN, x, y)
        toucher(v, MotionEvent.ACTION_UP, x, y)
    }

    private fun glisser(v: View, dx: Float, dy: Float) {
        toucher(v, MotionEvent.ACTION_DOWN, 20f, 20f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        toucher(v, MotionEvent.ACTION_MOVE, 20f + dx, 20f + dy)
        toucher(v, MotionEvent.ACTION_UP, 20f + dx, 20f + dy)
        attendre()
    }

    private fun barre(): FloatingBar {
        val b = FloatingButtonSettings.addBar(ctx, "HVAC_POPUP")
        return b.copy(items = b.items!! + FloatingButtonSettings.barIcon("QUICK_SETTINGS"), x = 0.5f, y = 0.5f)
            .also { FloatingButtonSettings.updateBar(ctx, it) }
    }

    @Test
    fun `chaque icone lance la sienne, l ecart ne lance rien`() {
        val b = barre()
        poser()
        val v = fenetre(BARRE)
        assertEquals(180, v.width)
        assertEquals(88, v.height)
        appuiCourt(v, 40f, 44f)
        val i = shadowOf(ctx).nextStartedService
        assertEquals("HVAC_POPUP", i.getStringExtra(MG4ControlService.EXTRA_ADV_ACTION))
        assertEquals("floating:${b.items!![0].id}", i.getStringExtra(MG4ControlService.EXTRA_ADV_SLOT))
        appuiCourt(v, 90f, 44f)
        assertNull(shadowOf(ctx).nextStartedService)
        appuiCourt(v, 130f, 44f)
        assertEquals("QUICK_SETTINGS", shadowOf(ctx).nextStartedService.getStringExtra(MG4ControlService.EXTRA_ADV_ACTION))
    }

    @Test
    fun `la barre retrouve sa place dans chaque application`() {
        barre()
        premierPlan("app.un")
        poser()
        val v = fenetre(BARRE)
        glisser(v, -300f, -200f)
        val un = bord(v) to params(v).y
        assertNull("un déplacement ne lance rien", shadowOf(ctx).nextStartedService?.getStringExtra(MG4ControlService.EXTRA_ADV_ACTION))

        premierPlan("app.deux"); attendre(1_100)
        assertEquals("jamais déplacée ici : la dernière place", un, bord(v) to params(v).y)
        glisser(v, 500f, 300f)
        val deux = bord(v) to params(v).y
        assertTrue(deux != un)

        premierPlan("app.un"); attendre(1_100)
        assertEquals(un, bord(v) to params(v).y)
        premierPlan("app.trois"); attendre(1_100)
        assertEquals(deux, bord(v) to params(v).y)

        // Retenues dans les réglages, et reprises à la pose suivante.
        val lue = FloatingButtonSettings.bars(ctx).single()
        assertEquals(setOf("app.un", "app.deux"), lue.places!!.keys)
        premierPlan("app.un")
        poser()
        assertEquals(un, fenetre(BARRE).let { bord(it) to params(it).y })
    }

    /** Android annonce 1760 px (sans le menu), l'application plein écran en laisse 1920. */
    @Suppress("DEPRECATION")
    private fun menuMasque() {
        val ecran = (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
        // La limite vient de `appBounds`, comme sur la voiture.
        val config = android.content.res.Resources::class.java.getMethod("getDisplayAdjustments").invoke(ctx.resources)
            .let { it.javaClass.getMethod("getConfiguration").invoke(it) }
        val fenetre = config.javaClass.getField("windowConfiguration").get(config)
        fenetre.javaClass.getMethod("setAppBounds", android.graphics.Rect::class.java).invoke(fenetre, android.graphics.Rect(160, 0, 1920, 720))
        val t = android.graphics.Point().also { ecran.getSize(it) }
        val r = android.graphics.Point().also { ecran.getRealSize(it) }
        assertEquals("simulation du menu", 1760 to 1920, t.x to r.x)
    }

    /** Ce qu'Android laisse aux fenêtres : Robolectric rend la taille annoncée, la voiture la vraie place. */
    private fun laisser(cadre: android.graphics.Rect) { FloatingButtonsOverlay.lireCadre = { cadre } }

    @Test
    fun `en plein ecran, la barre va jusqu au bord droit`() {
        menuMasque()
        barre()
        premierPlan("app.un")
        poser()
        val v = fenetre(BARRE)
        laisser(android.graphics.Rect(0, 0, 1920, 720))
        glisser(v, 2_000f, 0f)
        assertEquals(1920 - v.width, bord(v))
        // Et y revient : place retenue sur toute la largeur.
        premierPlan("app.deux"); attendre(1_100)
        glisser(v, -900f, 0f)
        premierPlan("app.un"); attendre(1_100)
        assertEquals(1920 - v.width, bord(v))
        // Le menu revient : toujours collée à droite, dans ce qui reste.
        laisser(android.graphics.Rect(160, 36, 1920, 720)); attendre(1_100)
        assertEquals(1920 - v.width, bord(v))
    }

    @Test
    fun `en plein ecran, une bulle va jusqu au bord droit`() {
        menuMasque()
        FloatingButtonSettings.add(ctx, "HVAC_POPUP")
        premierPlan("app.un")
        poser()
        val v = fenetre(BULLE)
        laisser(android.graphics.Rect(0, 0, 1920, 720))
        glisser(v, 2_000f, 0f)
        assertEquals(1920 - v.width, bord(v))
    }

    @Test
    fun `une bulle aussi retrouve sa place`() {
        val b = FloatingButtonSettings.add(ctx, "HVAC_POPUP")
        FloatingButtonSettings.update(ctx, b.copy(x = 0.5f, y = 0.5f, places = mapOf("app.un" to FloatingPlace(0.2f, 0.2f))))
        premierPlan("app.un")
        poser()
        val v = fenetre(BULLE)
        val un = bord(v)
        premierPlan("app.deux"); attendre(1_100)
        assertTrue(bord(v) > un + 400)
        premierPlan("app.un"); attendre(1_100)
        assertEquals(un, bord(v))
    }

    @Test
    fun `chacun dans ses applications`() {
        barre().let { FloatingButtonSettings.updateBar(ctx, it.copy(showIn = ShowIn(only = true, apps = listOf("app.un")))) }
        FloatingButtonSettings.add(ctx, "HVAC_POPUP").let { FloatingButtonSettings.update(ctx, it.copy(showIn = ShowIn(apps = listOf("app.un")))) }
        premierPlan("app.un")
        poser()
        fun vus() = fenetre(BARRE).visibility to fenetre(BULLE).visibility
        assertEquals("dès la pose", View.VISIBLE to View.GONE, vus())
        premierPlan("app.deux"); attendre(1_100)
        assertEquals(View.GONE to View.VISIBLE, vus())
        premierPlan("app.un"); attendre(1_100)
        assertEquals(View.VISIBLE to View.GONE, vus())
    }

    /**
     * Démarrage à froid (2026-12-25) : SystemUI lance l'application du combiné, sur l'autre écran, parfois
     * après l'accueil. Android la donne alors comme la plus récente ; l'écran central montre l'accueil.
     */
    @Test
    fun `l application du combine ne cache pas la barre de l accueil`() {
        barre().let { FloatingButtonSettings.updateBar(ctx, it.copy(showIn = ShowIn(only = true, apps = listOf("accueil")))) }
        premierPlan("com.android.settings")
        poser()
        assertEquals("accueil pas encore là", View.GONE, fenetre(BARRE).visibility)
        premierPlan("com.saicmotor.hmi.clusterprojection", "accueil", "com.android.settings"); attendre(1_100)
        assertEquals("arrivée ensuite", View.VISIBLE, fenetre(BARRE).visibility)
        poser()
        assertEquals("dès la pose", View.VISIBLE, fenetre(BARRE).visibility)
    }

    @Test
    fun `tous visibles sur la page de reglage, pour les placer`() {
        barre().let { FloatingButtonSettings.updateBar(ctx, it.copy(showIn = ShowIn(only = true, apps = listOf("app.un")))) }
        premierPlan(ctx.packageName)
        poser()
        assertEquals(View.GONE, fenetre(BARRE).visibility)
        try {
            FloatingButtonsOverlay.surPlace = {}; attendre()
            assertEquals(View.VISIBLE, fenetre(BARRE).visibility)
            // Page ouverte mais autre application devant : la règle vaut.
            premierPlan("app.deux"); attendre(1_100)
            assertEquals(View.GONE, fenetre(BARRE).visibility)
            premierPlan(ctx.packageName); attendre(1_100)
            FloatingButtonsOverlay.surPlace = null; attendre()
            assertEquals(View.GONE, fenetre(BARRE).visibility)
        } finally { FloatingButtonsOverlay.surPlace = null }
    }

    private fun menusAffiches() { menuMasque(); laisser(android.graphics.Rect(160, 36, 1920, 720)) }

    /** Un bouton créé avec l'ancienne option « Barre du haut » : rien ne change pour lui. */
    @Test
    fun `un bouton deja dans la barre du haut n y bouge pas`() {
        menusAffiches()
        val b = FloatingButtonSettings.add(ctx, "HVAC_POPUP").copy(actionLabel = "Clim", x = 0.3f, topBar = true, size = 80)
        FloatingButtonSettings.update(ctx, b)
        premierPlan("app.un")
        poser()
        val v = fenetre(BULLE_HAUT)
        fun etat() = listOf(params(v).type, v.height, params(v).y, bord(v))
        val attendu = listOf(2017, HAUTEUR_BARRE - 4, 2, Math.round(0.3f * 1920 - v.width / 2f))
        assertEquals(attendu, etat())
        premierPlan("app.deux"); attendre(3_000)
        assertEquals(attendu, etat())
        assertEquals(b, FloatingButtonSettings.buttons(ctx).single())
    }

    @Test
    fun `lache sur la barre noire, un bouton en prend la hauteur, et la rend en sortant`() {
        menusAffiches()
        val b = FloatingButtonSettings.add(ctx, "HVAC_POPUP").copy(actionLabel = "Clim", x = 0.5f, y = 0.5f)
        FloatingButtonSettings.update(ctx, b)
        premierPlan("app.un")
        poser()
        val avant = fenetre(BULLE)
        val (h, x, y) = Triple(avant.height, bord(avant), params(avant).y)
        val nombre = fenetres().size
        glisser(avant, 100f, -600f)
        val v = fenetre(BULLE_HAUT)
        assertEquals(listOf(2017, HAUTEUR_BARRE - 4, 2), listOf(params(v).type, v.height, params(v).y))
        assertEquals("ni copie ni ancienne fenêtre", nombre, fenetres().size)
        FloatingButtonSettings.buttons(ctx).single().let {
            assertEquals(true, it.topBar)
            assertEquals(true, it.places!!["app.un"]!!.top)
            assertEquals("sa taille est gardée", b.size, it.size)
        }
        // Un petit écart vers le bas ne l'en sort pas ; un vrai glissé, si.
        glisser(v, 50f, HAUTEUR_BARRE - 6f)
        assertEquals(HAUTEUR_BARRE - 4, fenetre(BULLE_HAUT).height)
        glisser(fenetre(BULLE_HAUT), 0f, 300f)
        val sorti = fenetre(BULLE)
        assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, params(sorti).type)
        assertEquals(h, sorti.height)
        assertNull(FloatingButtonSettings.buttons(ctx).single().topBar)
        assertTrue(bord(sorti) in x..x + 200 && params(sorti).y in 200..y + 100)
        assertEquals(nombre, fenetres().size)
    }

    @Test
    fun `dans la barre pour une application, sur l ecran pour une autre`() {
        menusAffiches()
        FloatingButtonSettings.update(ctx, FloatingButtonSettings.add(ctx, "HVAC_POPUP").copy(x = 0.5f, y = 0.5f,
            topBar = true, places = mapOf("app.un" to FloatingPlace(0.5f, 0.5f), "app.deux" to FloatingPlace(0.5f, 0.02f, top = true))))
        premierPlan("app.un")
        poser()
        fenetre(BULLE)
        premierPlan("app.deux"); attendre(1_100)
        assertEquals(HAUTEUR_BARRE - 4, fenetre(BULLE_HAUT).height)
        premierPlan("app.un"); attendre(1_100)
        assertTrue(fenetre(BULLE).height > HAUTEUR_BARRE)
        assertTrue(fenetres().none { params(it).title == BULLE_HAUT })
    }

    @Test
    fun `une barre flottante passe par-dessus la barre noire et garde sa taille`() {
        menusAffiches()
        barre()
        premierPlan("app.un")
        poser()
        glisser(fenetre(BARRE), 0f, -600f)
        val v = fenetre(BARRE_HAUT)
        assertEquals(listOf(2017, 0, 88), listOf(params(v).type, params(v).y, v.height))
        val x = bord(v)
        // Toucher et place retenue valent aussi là-haut.
        appuiCourt(v, 40f, 44f)
        assertEquals("HVAC_POPUP", shadowOf(ctx).nextStartedService.getStringExtra(MG4ControlService.EXTRA_ADV_ACTION))
        poser()
        assertEquals(x to 0, fenetre(BARRE_HAUT).let { bord(it) to params(it).y })
        glisser(fenetre(BARRE_HAUT), 0f, 300f)
        assertEquals(300, params(fenetre(BARRE)).y)
    }

    @Test
    fun `sans barre noire a l ecran, un bouton garde sa taille en haut`() {
        menuMasque(); laisser(android.graphics.Rect(0, 0, 1920, 720))
        FloatingButtonSettings.add(ctx, "HVAC_POPUP")
        premierPlan("app.un")
        poser()
        val h = fenetre(BULLE).height
        glisser(fenetre(BULLE), 0f, -600f)
        assertEquals(listOf(h, 0), fenetre(BULLE).let { listOf(it.height, params(it).y) })
    }

    @Test
    fun `boutons retires pendant un deplacement, rien ne reste a l ecran`() {
        menusAffiches()
        FloatingButtonSettings.add(ctx, "HVAC_POPUP")
        poser()
        val v = fenetre(BULLE)
        toucher(v, MotionEvent.ACTION_DOWN, 20f, 20f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        FloatingButtonSettings.setEnabled(ctx, false)
        poser()
        assertEquals(0, fenetres().size)
        // Retirés avant même l'appui long : rien n'apparaît ensuite.
        FloatingButtonSettings.setEnabled(ctx, true); poser()
        toucher(fenetre(BULLE), MotionEvent.ACTION_DOWN, 20f, 20f)
        FloatingButtonSettings.setEnabled(ctx, false); poser()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        assertEquals(0, fenetres().size)
    }

    // ── Passage d'une place à l'autre (2026-12-24, idée de nostr4duckus, #328) ──

    /** Ce que voit l'utilisateur, toutes les 20 ms pendant [ms] : la place de la barre, `null` si elle ne se voit pas. */
    private fun regarder(ms: Long): List<Int?> = (1..ms / 20).map {
        shadowOf(lecteur.looper).idleFor(Duration.ofMillis(10))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
        val v = fenetres().lastOrNull { w -> params(w).title.startsWith(BARRE) } ?: return@map null
        if (v.visibility == View.VISIBLE && v.alpha > 0.02f) bord(v) else null
    }

    /** Les places vues l'une après l'autre, `null` quand rien ne se voit. */
    private fun suite(vues: List<Int?>) = vues.filterIndexed { i, x -> i == 0 || x != vues[i - 1] }

    private fun deuxPlaces(vararg actions: String = arrayOf("OPEN_APP", "HVAC_POPUP"), deux: FloatingPlace = FloatingPlace(0.8f, 0.3f)): FloatingBar =
        barre().let { b -> b.copy(items = actions.map { FloatingButtonSettings.barIcon(it) },
            places = mapOf("app.un" to FloatingPlace(0.2f, 0.8f), "app.deux" to deux), x = 0.2f, y = 0.8f) }
            .also { FloatingButtonSettings.updateBar(ctx, it); premierPlan("app.un"); poser() }

    @Test
    fun `d une application a l autre, la barre s efface puis reparait a sa place`() {
        deuxPlaces()
        val v = fenetre(BARRE)
        val un = bord(v)
        premierPlan("app.deux")
        val vues = suite(regarder(2_000))
        val deux = bord(v)
        assertTrue(deux > un + 500)
        assertEquals("jamais un saut sous les yeux", listOf(un, null, deux), vues)
        assertEquals(1f, v.alpha, 0.01f)
    }

    @Test
    fun `un raccourci qui change d ecran l efface des l appui`() {
        deuxPlaces()
        val v = fenetre(BARRE)
        val un = bord(v)
        appuiCourt(v, 40f, 44f)
        assertEquals("OPEN_APP", shadowOf(ctx).nextStartedService.getStringExtra(MG4ControlService.EXTRA_ADV_ACTION))
        val avant = regarder(200)
        assertEquals("effacée avant que l'écran change", listOf(un, null), suite(listOf(un) + avant))
        // Effacée, elle ne se touche pas.
        appuiCourt(v, 130f, 44f)
        assertNull(shadowOf(ctx).nextStartedService)
        premierPlan("app.deux")
        val vues = regarder(700)
        assertEquals("revenue sans attendre la relecture de chaque seconde", listOf(null, bord(v)), suite(vues))
        assertTrue(bord(v) > un + 500)
    }

    @Test
    fun `l application ne s ouvre pas, la barre revient`() {
        deuxPlaces()
        val v = fenetre(BARRE)
        val un = bord(v)
        appuiCourt(v, 40f, 44f)
        assertEquals(listOf(un, null, un), suite(listOf(un) + regarder(3_500)))
        assertEquals(1f, v.alpha, 0.01f)
    }

    @Test
    fun `rien ne s efface si rien ne bouge`() {
        // Un raccourci qui ne change pas d'écran.
        deuxPlaces()
        var v = fenetre(BARRE)
        appuiCourt(v, 130f, 44f)
        assertEquals(listOf<Int?>(bord(v)), suite(regarder(1_500)))
        // La même place dans les deux applications.
        FloatingButtonSettings.bars(ctx).forEach { FloatingButtonSettings.removeBar(ctx, it.id) }
        deuxPlaces(deux = FloatingPlace(0.2f, 0.8f))
        v = fenetre(BARRE)
        val x = bord(v)
        appuiCourt(v, 40f, 44f)
        premierPlan("app.deux")
        assertEquals(listOf<Int?>(x), suite(regarder(2_500)))
    }

    @Test
    fun `le menu qui part apres l application ne la fait pas reparaitre deux fois`() {
        menusAffiches()
        deuxPlaces()
        val v = fenetre(BARRE)
        fun aller(paquet: String, cadre: android.graphics.Rect): List<Int?> {
            premierPlan(paquet)
            val debut = regarder(1_100)
            laisser(cadre)
            return suite(debut + regarder(1_900))
        }
        val plein = android.graphics.Rect(0, 0, 1920, 720)
        val menu = android.graphics.Rect(160, 36, 1920, 720)
        // La première fois, le menu de cette application n'est pas connu.
        aller("app.deux", plein)
        val deux = bord(v)
        aller("app.un", menu)
        val un = bord(v)
        assertEquals(listOf(un, null, deux), aller("app.deux", plein))
    }

    /** Bord gauche de [v] sur l'écran réel, là où Android la met quand les barres du système laissent [cadre]. */
    private fun bordReel(v: View, cadre: android.graphics.Rect): Int = params(v).let { p ->
        if (p.gravity and android.view.Gravity.RIGHT == android.view.Gravity.RIGHT) cadre.right - p.x - v.measuredWidth else cadre.left + p.x }
    private fun hautReel(v: View, cadre: android.graphics.Rect): Int = params(v).let { p ->
        if (p.flags and WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN != 0) p.y else cadre.top + p.y }

    /**
     * Retour d'essai en voiture (2026-12-24) : le menu apparaît ou disparaît AVANT que l'application soit
     * lue, et Android déplaçait la barre encore visible. À gauche d'habitude, à droite en conduite à droite.
     */
    @Test
    fun `le menu qui change ne deplace pas une barre encore visible`() {
        val plein = android.graphics.Rect(0, 0, 1920, 720)
        for (menu in listOf(android.graphics.Rect(160, 36, 1920, 720), android.graphics.Rect(0, 36, 1760, 720))) {
            vider()
            menusAffiches()
            laisser(menu)
            deuxPlaces()
            attendre(1_100)
            val v = fenetre(BARRE)
            for ((paquet, avant, apres) in listOf(Triple("app.deux", menu, plein), Triple("app.un", plein, menu))) {
                assertEquals("menu $menu, vers $paquet", bordReel(v, avant) to hautReel(v, avant), bordReel(v, apres) to hautReel(v, apres))
                premierPlan(paquet); laisser(apres); attendre(1_100)
            }
        }
    }

    /** La caméra de recul n'est jamais recouverte, et la barre revient nette ensuite. */
    @Test
    fun `marche arriere pendant le passage`() {
        deuxPlaces()
        val v = fenetre(BARRE)
        fun arriere(oui: Boolean) {
            val o = FloatingButtonsOverlay::class.java
            o.getDeclaredField("marcheArriere").apply { isAccessible = true }.setBoolean(FloatingButtonsOverlay, oui)
            o.getDeclaredMethod("appliquerVisibilite").apply { isAccessible = true }.invoke(FloatingButtonsOverlay)
        }
        appuiCourt(v, 40f, 44f)
        premierPlan("app.deux")
        regarder(200)
        arriere(true)
        assertEquals(listOf<Int?>(null), suite(regarder(2_500)))
        arriere(false)
        assertEquals(View.VISIBLE, v.visibility)
        assertEquals(1f, v.alpha, 0.01f)
        assertEquals(listOf<Int?>(bord(v)), suite(regarder(500)))
    }

    // ── Enchaînements rapides d'écrans (2026-12-22, bug vu en voiture) ──

    /** Une application : le menu et la barre noire y sont, ou elle prend tout l'écran. */
    private class Ecran(val paquet: String, plein: Boolean) {
        val cadre = if (plein) android.graphics.Rect(0, 0, 1920, 720) else android.graphics.Rect(160, 36, 1920, 720)
    }

    private fun dessus(v: View) = params(v).type != WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    /**
     * Le temps passe sur [e]. Le système met les fenêtres VISIBLES à jour ; une fenêtre cachée garde la
     * position de sa dernière mise en page, comme sur Android 9.
     */
    private var cadreSysteme = android.graphics.Rect()
    private val montrees = java.util.Collections.newSetFromMap(java.util.WeakHashMap<View, Boolean>())
    private fun passer(e: Ecran, ms: Long, retard: Long = 0) {
        premierPlan(e.paquet)
        var reste = ms
        while (reste > 0) {
            val pas = minOf(100L, reste).also { reste -= it }
            // Le menu et la barre noire suivent l'application avec un peu de retard.
            if (ms - reste > retard) { cadreSysteme = e.cadre; laisser(e.cadre) }
            shadowOf(lecteur.looper).idleFor(Duration.ofMillis(pas))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(pas))
            // Relevé dans la voiture : une fenêtre créée cachée a une taille nulle jusqu'à ce qu'on l'affiche.
            fenetres().forEach { v ->
                if (v.visibility == View.VISIBLE) {
                    montrees += v
                    v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
                } else if (v !in montrees) View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.EXACTLY).let { v.forceLayout(); v.measure(it, it) }
                else return@forEach
                v.layout(v.left, v.top, v.left + v.measuredWidth, v.top + v.measuredHeight)
            }
            fenetres().filter { it.visibility == View.VISIBLE }.forEach { v ->
                val infos = View::class.java.getDeclaredField("mAttachInfo").apply { isAccessible = true }.get(v) ?: return@forEach
                val champ = infos.javaClass.getDeclaredField("mWindowLeft").apply { isAccessible = true }
                // De quoi être lue là où le système la met, quoi que Robolectric ait déjà compté.
                val lue = IntArray(2).also { v.getLocationOnScreen(it) }[0]
                champ.setInt(infos, champ.getInt(infos) + (if (v.measuredWidth == 1) cadreSysteme.left else bord(v)) - lue)
            }
        }
    }

    /** Centre horizontal de la barre visible, en px de l'écran réel. */
    private fun centre(v: View) = bord(v) + v.measuredWidth / 2

    private fun attendu(p: FloatingPlace, e: Ecran) =
        if (p.top == true) Math.round(p.x * 1920) else e.cadre.left + Math.round(p.x * e.cadre.width())

    private fun verifierA(places: Map<String, FloatingPlace>, e: Ecran, quoi: String) {
        val vues = fenetres().filter { params(it).title.startsWith(BARRE) && it.visibility == View.VISIBLE }
        assertEquals("$quoi : une seule barre", 1, vues.size)
        val p = places.getValue(e.paquet)
        val haut = if (dessus(vues[0])) Math.round(p.y * 720 - vues[0].measuredHeight / 2f).coerceAtLeast(0) else (e.cadre.top + Math.round(p.y * 720 - vues[0].measuredHeight / 2f)).coerceAtMost(720 - vues[0].measuredHeight)
        assertEquals("$quoi, hauteur, dessus=${dessus(vues[0])}", haut.toFloat(), params(vues[0]).y.toFloat(), 1.5f)
        // À un pixel près : les places sont arrondies.
        assertEquals("$quoi, dessus=${dessus(vues[0])}", attendu(places.getValue(e.paquet), e).toFloat(), centre(vues[0]).toFloat(), 1.5f)
    }

    /** Des enchaînements tirés au hasard (graine fixe) : à l'arrivée, la barre visible est à sa place. */
    @Test
    fun `quel que soit l enchainement des ecrans, la barre arrive a sa place`() {
        val rates = mutableListOf<String>()
        for (graine in 1..60) {
            val h = java.util.Random(graine.toLong())
            vider()
            menusAffiches()
            val e = listOf("un", "deux", "trois", "quatre").map { Ecran("ecran.$it", h.nextBoolean()) }
            fun place() = (0.15f + 0.7f * h.nextFloat()).let { x -> if (h.nextBoolean()) FloatingPlace(x, 0.06f, true) else FloatingPlace(x, 0.5f) }
            val a = barre()
            val placesA = mapOf("ecran.un" to place(), "ecran.quatre" to place())
            fun poserBarre(b: FloatingBar, places: Map<String, FloatingPlace>, ou: List<String>) = places.values.last().let { d ->
                FloatingButtonSettings.updateBar(ctx, b.copy(x = d.x, y = d.y, topBar = d.top, places = places, showIn = ShowIn(only = true, apps = ou))) }
            poserBarre(a, placesA, listOf("ecran.un", "ecran.quatre"))
            val b = FloatingButtonSettings.duplicateBar(ctx, a.id)!!
            poserBarre(b, mapOf("ecran.deux" to place()), listOf("ecran.deux"))
            premierPlan(e[0].paquet); laisser(e[0].cadre); cadreSysteme = e[0].cadre
            poser()
            passer(e[0], 4_000)
            val delais = e.drop(1).map { 100L * (1 + h.nextInt(15)) }
            e.drop(1).forEachIndexed { i, x -> passer(x, delais[i], retard = 100L * h.nextInt(5)) }
            // L'écran posé, une relecture suffit : pas plus d'une seconde et demie.
            passer(e[3], 1_500)
            runCatching { verifierA(placesA, e[3], "graine $graine, plein=${e.map { it.cadre.left == 0 }}, delais=$delais, un=${placesA["ecran.un"]!!.top} quatre=${placesA["ecran.quatre"]!!.top}") }
                .onFailure { rates += it.message!! }
        }
        assertEquals("${rates.size} sur 60\n" + rates.joinToString("\n"), 0, rates.size)
    }

    private companion object {
        const val BARRE_HAUT = "MG4Control barre flottante (barre du haut)"
        const val BULLE_HAUT = "MG4Control bouton flottant (barre du haut)"
        val HAUTEUR_BARRE get() = ProjectionHvacZone.barreSysteme(ApplicationProvider.getApplicationContext())
        const val BARRE = "MG4Control barre flottante"
        const val BULLE = "MG4Control bouton flottant"
    }

    // ── Informations dans une barre (2026-12-24) ──

    private fun avecInfo(change: (com.mg4.control.model.FloatingButton) -> com.mg4.control.model.FloatingButton = { it }): FloatingBar {
        val b = barre()
        return b.copy(items = listOf(b.items!![0], change(FloatingButtonSettings.barInfo("TIME")), b.items!![1]))
            .also { FloatingButtonSettings.updateBar(ctx, it) }
    }

    private fun textes(v: View): List<String> = when (v) {
        is android.widget.TextView -> listOf(v.text.toString())
        is android.view.ViewGroup -> (0 until v.childCount).flatMap { textes(v.getChildAt(it)) }
        else -> emptyList()
    }

    @Test
    fun `la valeur s affiche et se relit, sans rien lancer au toucher`() {
        SystemClock.setCurrentTimeMillis(1_798_000_000_000L)
        val b = avecInfo()
        val recues = mutableListOf<Pair<String, String>>()
        FloatingButtonsOverlay.surInfo = { id, t -> recues += id to t }
        poser(); attendre(1_100)
        val v = fenetre(BARRE)
        val lue = textes(v).single()
        assertTrue("« $lue »", Regex("\\d{1,2}:\\d{2}.*").matches(lue))
        assertEquals("la page de réglage aussi", b.items!![1].id to lue, recues.last())
        FloatingButtonsOverlay.surInfo = null
        val milieu = v.width / 2f
        appuiCourt(v, milieu, 44f)
        assertNull(shadowOf(ctx).nextStartedService)
        // Les raccourcis de part et d'autre gardent leur place et leur action.
        appuiCourt(v, 40f, 44f)
        assertEquals("HVAC_POPUP", shadowOf(ctx).nextStartedService.getStringExtra(MG4ControlService.EXTRA_ADV_ACTION))
        appuiCourt(v, v.width - 40f, 44f)
        assertEquals("QUICK_SETTINGS", shadowOf(ctx).nextStartedService.getStringExtra(MG4ControlService.EXTRA_ADV_ACTION))
        // Déplacée, elle garde sa valeur et sa taille.
        val l = v.width
        glisser(v, 100f, -50f)
        assertEquals(lue, textes(fenetre(BARRE)).single())
        assertEquals(l, fenetre(BARRE).width)
    }

    @Test
    fun `au toucher, le raccourci choisi`() {
        avecInfo { it.copy(action = "OPEN_APP", tapAction = null) }
        poser()
        val v = fenetre(BARRE)
        appuiCourt(v, v.width / 2f, 44f)
        assertEquals("OPEN_APP", shadowOf(ctx).nextStartedService.getStringExtra(MG4ControlService.EXTRA_ADV_ACTION))
    }
}
