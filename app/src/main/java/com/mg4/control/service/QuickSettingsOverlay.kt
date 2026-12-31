package com.mg4.control.service

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.mg4.control.MainActivity
import com.mg4.control.R
import com.mg4.control.accessibility.JoystickFocus
import com.mg4.control.debug.AppLogger
import com.mg4.control.hardware.MG4Hardware
import com.mg4.control.model.QuickEntry
import com.mg4.control.model.QuickSettings
import com.mg4.control.model.QuickTile
import com.mg4.control.util.PopupDelay
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Pop-up Réglages rapides (issue #197, maquette C du 2026-11-05) : les tuiles choisies dans
 * Raccourcis › Réglages rapides, avec leur valeur lue sur la voiture. Variante B (2026-11-06) : une
 * tuile à deux valeurs proposées bascule d'un toucher ; au-delà, ses valeurs s'ouvrent dans une
 * bulle collée à la tuile (au-dessus, ou dessous faute de place). Écrire relit la tuile. Se ferme seule après le
 * délai commun des pop-ups ([PopupDelay]), remis à zéro à chaque toucher ; un second appui du
 * raccourci, la croix ou un toucher à côté la referment.
 *
 * « Choisir les tuiles » (tant qu'il reste de la place) et un appui long sur une tuile ouvrent la
 * page de réglage dans MG4Control. Fil principal, sauf les lectures et écritures (file [vehicule]).
 *
 * Issue #326 (2026-12-18) : une case peut lancer un raccourci perso. Un toucher le lance, la tuile
 * dit « Lancé » un instant ([LANCE_MS]) et la fenêtre reste ouverte, délai relancé, comme pour les
 * réglages.
 */
object QuickSettingsOverlay {

    private const val TAG = "MG4_QUICK"
    /** Carte de base, agrandie comme le pop-up HVAC pour prendre la même part de l'écran. */
    private const val LARGEUR_DP = 1108f
    private const val HAUTEUR_DP = 392f
    private const val MARGE_FENETRE_DP = 12f
    private const val TICK_MS = 250L
    /** Après une écriture, la voiture met un instant à rendre la nouvelle valeur. */
    private const val RELECTURE_MS = 1_200L
    /** Au-delà, la voiture « roule » pour les réglages refusés en route. */
    private const val EN_ROUTE_KMH = 3f
    /** « Lancé » sur la tuile d'un raccourci perso, après un toucher. */
    private const val LANCE_MS = 1_200L

    private val handler = Handler(Looper.getMainLooper())
    private val vehicule = Executors.newSingleThreadExecutor { r -> Thread(r, "mg4-quick") }

    private var vue: View? = null
    private var gestionnaire: WindowManager? = null
    private var ctxApp: Context? = null
    private var themed: Context? = null
    private var tuiles: List<QuickEntry> = emptyList()
    /** Raccourci perso lancé à l'instant : sa tuile dit « Lancé ». */
    private var lance: String? = null
    private val valeurs = HashMap<QuickTile, Int?>()
    private var choisie: QuickTile? = null
    private var enRoute = false
    private var delaiMs = PopupDelay.DEFAULT_SECONDS * 1_000L
    private var echeance = 0L
    private var ouvertureEnCours = false
    private var grille: LinearLayout? = null
    /** Carte + bulle des valeurs, posée par-dessus la carte. */
    private var cadre: FrameLayout? = null
    private var bulle: View? = null
    private var decompte: TextView? = null
    private var croix: View? = null
    private var tick: Runnable? = null
    /** Joystick droit : focus sur la croix et les tuiles, ou sur les valeurs de la bulle ouverte. */
    private var navigation: OverlayNavigation? = null
    /** Dernière case de la grille au joystick (ligne 0 = la croix), gardée d'un dessin à l'autre. */
    private var posGrille = JoystickFocus.Position(1, 0)

    fun isShowing(): Boolean = vue != null

    /**
     * Joystick droit (2026-11-06) : flèches = case suivante, clic = toucher. Bulle ouverte :
     * gauche / droite parcourent ses valeurs, clic applique, haut / bas la referment.
     */
    fun naviguer(commande: JoystickFocus.Commande) {
        handler.post {
            if (vue == null) return@post
            relancerDelai()
            if (bulle != null && (commande == JoystickFocus.Commande.HAUT || commande == JoystickFocus.Commande.BAS)) {
                choisie = null
                peindre()
                return@post
            }
            val nav = navigation ?: return@post
            nav.recevoir(commande)
            if (bulle == null && navigation === nav) posGrille = nav.position
        }
    }

    /** Appui long, au joystick, de la touche qui l'a ouvert : le referme. */
    fun fermerParRaccourci() {
        handler.post {
            if (vue == null) return@post
            AppLogger.i(TAG, "Réglages rapides — appui long du joystick sur son raccourci → fermeture")
            fermer()
        }
    }

    /** Raccourci : ouvre le pop-up, ou le referme s'il est déjà à l'écran. */
    fun toggle(context: Context) {
        val app = context.applicationContext
        handler.post {
            if (vue != null) {
                AppLogger.i(TAG, "Réglages rapides — second appui du raccourci → fermeture")
                fermer()
                return@post
            }
            if (ouvertureEnCours) return@post
            ouvertureEnCours = true
            val liste = QuickTiles.entries(app)
            vehicule.execute {
                val lus = liste.filterIsInstance<QuickEntry.Reglage>().associate { it.tile to QuickTiles.lire(it.tile) }
                val roule = (MG4Hardware.getVehicleSpeedKmh() ?: 0f) > EN_ROUTE_KMH
                handler.post {
                    ouvertureEnCours = false
                    ouvrir(app, liste, lus, roule)
                }
            }
        }
    }

    private fun ouvrir(app: Context, liste: List<QuickEntry>, lus: Map<QuickTile, Int?>, roule: Boolean) {
        fermer()
        val c = OverlayKit.contextes(app, LARGEUR_DP, HAUTEUR_DP)
        ctxApp = app
        themed = c.themed
        tuiles = liste
        valeurs.clear(); valeurs.putAll(lus)
        choisie = null
        lance = null
        posGrille = JoystickFocus.Position(1, 0)
        enRoute = roule
        delaiMs = PopupDelay.millis(app)
        val racine = try {
            construire(c.themed).also {
                OverlayKit.tenirDansLaFenetre(it, (MARGE_FENETRE_DP * c.mesures.density).roundToInt(), "Réglages rapides")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Réglages rapides non affichés — mise en page : ${e.javaClass.simpleName} ${e.message}")
            return
        }
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.CENTER }
        try {
            wm.addView(racine, params)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Réglages rapides non affichés — fenêtre : ${e.javaClass.simpleName} ${e.message}")
            return
        }
        vue = racine
        gestionnaire = wm
        AppLogger.i(TAG, "Réglages rapides affichés : " + liste.joinToString { e ->
            when (e) { is QuickEntry.Reglage -> "${e.tile.name}=${lus[e.tile] ?: "?"}"; is QuickEntry.Perso -> "perso ${e.id}" } } +
            (if (roule) " (en roulant)" else "") + " — échelle ×${String.format(Locale.US, "%.2f", c.echelle)}")
        relancerDelai()
        val t = object : Runnable {
            override fun run() {
                if (vue == null) return
                val reste = echeance - SystemClock.uptimeMillis()
                if (reste <= 0) {
                    AppLogger.i(TAG, "Réglages rapides — délai écoulé → fermeture")
                    fermer()
                    return
                }
                decompte?.text = ctxApp?.let { com.mg4.control.util.LocaleHelper.applyLocale(it) }
                    ?.getString(R.string.quick_closes_in, ((reste + 999) / 1_000).toInt())
                handler.postDelayed(this, TICK_MS)
            }
        }
        tick = t
        handler.post(t)
    }

    private fun relancerDelai() {
        echeance = SystemClock.uptimeMillis() + delaiMs
    }

    // ── Vues ──────────────────────────────────────────────────────────────────

    private fun dp(ctx: Context, v: Float) = OverlayKit.dp(ctx, v)

    private fun construire(ctx: Context): View {
        val racine = FrameLayout(ctx).apply {
            setBackgroundColor(Color.argb(110, 0, 0, 0))
            setOnClickListener { fermer() }
        }
        val carte = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_rounded)
            setPadding(dp(ctx, 20f), dp(ctx, 18f), dp(ctx, 20f), dp(ctx, 20f))
            isClickable = true
            // Toucher à côté des tuiles referme la bulle.
            setOnClickListener { relancerDelai(); if (choisie != null) { choisie = null; peindre() } }
        }
        // En-tête aux tailles du pop-up de charge (retour 2026-11-06) : picto 26 dp, titre 20 sp,
        // décompte en pastille 14 sp, croix 44 dp.
        val tete = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        tete.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_cat_adjust)
            imageTintList = ColorStateList.valueOf(ctx.getColor(R.color.dash_accent))
        }, LinearLayout.LayoutParams(dp(ctx, 26f), dp(ctx, 26f)).also { it.marginStart = dp(ctx, 4f) })
        tete.addView(texte(ctx, ctx.getString(R.string.quick_title), 20f, R.color.text_primary, gras = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).also { it.marginStart = dp(ctx, 10f) })
        decompte = texte(ctx, "", 14f, R.color.dash_accent, gras = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(ctx, 14f), 0, dp(ctx, 14f), 0)
            setBackgroundResource(R.drawable.bg_dialog_pill_accent)
        }
        tete.addView(decompte, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(ctx, 30f)))
        croix = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_hvac_close)
            scaleType = ImageView.ScaleType.CENTER
            imageTintList = ColorStateList.valueOf(ctx.getColor(R.color.text_secondary))
            contentDescription = ctx.getString(R.string.nav_close)
            setOnClickListener { fermer() }
        }
        tete.addView(croix, LinearLayout.LayoutParams(dp(ctx, 44f), dp(ctx, 44f)).also { it.marginStart = dp(ctx, 8f) })
        carte.addView(tete, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 44f)))

        grille = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        carte.addView(grille, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .also { it.topMargin = dp(ctx, 16f) })
        val c = FrameLayout(ctx).apply { clipChildren = false }
        c.addView(carte, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        cadre = c
        peindre()
        racine.addView(c, FrameLayout.LayoutParams(dp(ctx, LARGEUR_DP), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        return racine
    }

    private fun texte(ctx: Context, t: String, sp: Float, @androidx.annotation.ColorRes couleur: Int, gras: Boolean = false) = TextView(ctx).apply {
        text = t
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(ctx.getColor(couleur))
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        if (gras) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun bloquee(t: QuickTile) = enRoute && QuickTiles.aLArret(t)

    /** Redessine la grille et la bulle des valeurs. */
    private fun peindre() {
        val ctx = themed ?: return
        val g = grille ?: return
        g.removeAllViews()
        var vueChoisie: View? = null
        val lignesJoystick = mutableListOf<List<View>>()
        croix?.let { lignesJoystick += listOf(it) }
        val cases: List<QuickEntry?> = tuiles + (if (tuiles.size < QuickSettings.MAX_TILES) listOf(null) else emptyList())
        cases.chunked(4).forEachIndexed { i, ligne ->
            val rangee = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
            repeat(4) { col ->
                val e = ligne.getOrNull(col)
                val t = (e as? QuickEntry.Reglage)?.tile
                val cellule: View = when {
                    col >= ligne.size -> View(ctx).apply { visibility = View.INVISIBLE }
                    e == null -> QuickTileViews.ajout(ctx) { ouvrirPage() }
                    e is QuickEntry.Perso -> QuickTileViews.action(ctx, ctxApp?.let { QuickTiles.nomPerso(it, e.id) } ?: "—",
                        lance = lance == e.id).apply {
                        setOnClickListener { relancerDelai(); lancer(e.id) }
                        setOnLongClickListener { ouvrirPage(); true }
                    }
                    t == null -> View(ctx).apply { visibility = View.INVISIBLE }
                    else -> QuickTileViews.tuile(ctx, t, valeurLibelle(ctx, t), choisie = t == choisie, grisee = bloquee(t),
                        style = QuickTileViews.style(ctx, t, valeurs[t])).apply {
                        setOnClickListener {
                            relancerDelai()
                            if (bloquee(t)) {
                                Toast.makeText(ctx, R.string.quick_refused_driving, Toast.LENGTH_SHORT).show()
                                return@setOnClickListener
                            }
                            val proposees = QuickTiles.proposees(ctx, t)
                            if (proposees.size == 2) {
                                // Deux valeurs : bascule directe, sans bulle.
                                choisie = null
                                ecrire(t, QuickSettings.nextOfTwo(proposees.map { it.valeur }, valeurs[t]))
                            } else {
                                choisie = if (choisie == t) null else t
                                peindre()
                            }
                        }
                        setOnLongClickListener { ouvrirPage(); true }
                        if (t == choisie) vueChoisie = this
                    }
                }
                rangee.addView(cellule, LinearLayout.LayoutParams(0, dp(ctx, 104f), 1f).also { if (col > 0) it.marginStart = dp(ctx, 10f) })
            }
            g.addView(rangee, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .also { if (i > 0) it.topMargin = dp(ctx, 10f) })
            lignesJoystick += (0 until ligne.size).map { rangee.getChildAt(it) }
        }
        val boutonsBulle = peindreBulle(ctx, vueChoisie)
        navigation = if (boutonsBulle != null) {
            val actuelle = choisie?.let { t -> QuickTiles.proposees(ctx, t).indexOfFirst { it.valeur == valeurs[t] } } ?: 0
            OverlayNavigation(ctx, listOf(boutonsBulle.first), JoystickFocus.Position(0, actuelle.coerceAtLeast(0)), { relancerDelai() })
        } else {
            val l = posGrille.ligne.coerceIn(0, lignesJoystick.lastIndex)
            posGrille = JoystickFocus.Position(l, posGrille.colonne.coerceIn(0, lignesJoystick[l].lastIndex))
            OverlayNavigation(ctx, lignesJoystick, posGrille, { relancerDelai() })
        }
        navigation?.afficher()
    }

    private fun valeurLibelle(ctx: Context, t: QuickTile): String {
        val v = valeurs[t] ?: return "—"
        return QuickTiles.options(t).firstOrNull { it.valeur == v }?.let { QuickTiles.libelle(ctx, t, it) } ?: "—"
    }

    /** La bulle des valeurs de la tuile choisie, centrée sur elle, au-dessus (ou dessous si pas de place). */
    private fun peindreBulle(ctx: Context, tuile: View?): Pair<List<View>, View>? {
        val c = cadre ?: return null
        bulle?.let { c.removeView(it) }
        bulle = null
        val t = choisie ?: return null
        if (tuile == null) return null
        val actuelle = valeurs[t]
        val b = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 10f), dp(ctx, 10f), dp(ctx, 10f), dp(ctx, 10f))
            OverlayKit.fond(this, ctx.getColor(R.color.dash_card), ctx.getColor(R.color.dash_accent), dp(ctx, 2f), dp(ctx, 18f).toFloat())
            elevation = dp(ctx, 8f).toFloat()
            isClickable = true
            visibility = View.INVISIBLE
        }
        QuickTiles.proposees(ctx, t).forEachIndexed { i, o ->
            val on = o.valeur == actuelle
            b.addView(texte(ctx, QuickTiles.libelle(ctx, t, o), 19f, if (on) R.color.dash_on_accent else R.color.text_primary, gras = on).apply {
                gravity = Gravity.CENTER
                setPadding(dp(ctx, 22f), 0, dp(ctx, 22f), 0)
                if (on) OverlayKit.fond(this, ctx.getColor(R.color.dash_accent), rayon = dp(ctx, 14f).toFloat())
                else OverlayKit.fond(this, ctx.getColor(R.color.dash_btn), ctx.getColor(R.color.dash_border), dp(ctx, 1f), dp(ctx, 14f).toFloat())
                setOnClickListener {
                    relancerDelai()
                    choisie = null
                    if (on) peindre() else ecrire(t, o.valeur)
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(ctx, 60f)).also { if (i > 0) it.marginStart = dp(ctx, 8f) })
        }
        c.addView(b, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        bulle = b
        val boutons = (0 until b.childCount).map { b.getChildAt(it) }
        // Placée une fois mesurée : position de la tuile dans le cadre.
        c.post {
            if (bulle !== b || !tuile.isAttachedToWindow) return@post
            val pc = IntArray(2).also { c.getLocationInWindow(it) }
            val pt = IntArray(2).also { tuile.getLocationInWindow(it) }
            val x = pt[0] - pc[0]
            val y = pt[1] - pc[1]
            val ecart = dp(ctx, 8f)
            val bord = dp(ctx, MARGE_FENETRE_DP)
            b.translationX = (x + tuile.width / 2 - b.width / 2).coerceIn(bord, maxOf(bord, c.width - b.width - bord)).toFloat()
            val dessus = y - b.height - ecart
            b.translationY = (if (dessus >= 0) dessus else y + tuile.height + ecart).toFloat()
            b.visibility = View.VISIBLE
        }
        return boutons to b
    }

    // ── Raccourcis perso (issue #326) ─────────────────────────────────────────

    /** Lance le raccourci perso [id], comme une bulle ou un bouton du volant ; la tuile dit « Lancé » un instant. */
    private fun lancer(id: String) {
        val app = ctxApp ?: return
        AppLogger.i(TAG, "Réglages rapides — raccourci perso $id")
        CustomShortcutRunner.run(app, id)
        lance = id
        choisie = null
        peindre()
        handler.postDelayed({
            if (vue == null || lance != id) return@postDelayed
            lance = null
            peindre()
        }, LANCE_MS)
    }

    // ── Voiture ───────────────────────────────────────────────────────────────

    private fun ecrire(t: QuickTile, v: Int) {
        val avant = valeurs[t]
        valeurs[t] = v
        peindre()
        AppLogger.i(TAG, "Réglages rapides — ${t.name} : ${avant ?: "?"} → $v")
        vehicule.execute {
            val ok = QuickTiles.ecrire(t, v)
            val refus = if (ok) 0 else QuickTiles.refus(t)
            handler.post {
                if (!ok) themed?.let { Toast.makeText(it, refus, if (refus == R.string.quick_write_failed) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show() }
                // Écran éteint : la fenêtre n'a plus à attendre derrière.
                if (ok && t == QuickTile.SCREEN && v == 0) return@post fermer()
                handler.postDelayed({
                    relire(t)
                    // Le mode décide si la voiture propose le son et la vibration (issue #345).
                    if (t == QuickTile.ELK_MODE) tuiles.mapNotNull { (it as? QuickEntry.Reglage)?.tile }
                        .filter { it == QuickTile.LANE_SOUND || it == QuickTile.LANE_VIBRATION }.forEach { relire(it) }
                }, RELECTURE_MS)
            }
        }
    }

    /** Remet la tuile sur ce que la voiture a retenu. */
    private fun relire(t: QuickTile) {
        if (vue == null) return
        vehicule.execute {
            val lu = QuickTiles.lire(t)
            handler.post {
                if (vue == null) return@post
                if (lu != valeurs[t]) AppLogger.i(TAG, "Réglages rapides — ${t.name} relu : $lu")
                valeurs[t] = lu
                peindre()
            }
        }
    }

    /** La page Raccourcis › Réglages rapides, dans MG4Control. */
    private fun ouvrirPage() {
        val app = ctxApp ?: return
        AppLogger.i(TAG, "Réglages rapides — ouverture de la page de réglage")
        runCatching {
            app.startActivity(Intent(app, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_PAGE, MainActivity.PAGE_QUICK_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }.onFailure { AppLogger.w(TAG, "Lancement de MG4Control échoué : ${it.message}") }
        fermer()
    }

    private fun fermer() {
        tick?.let { handler.removeCallbacks(it) }
        tick = null
        grille = null
        cadre = null
        navigation = null
        croix = null
        bulle = null
        decompte = null
        val v = vue ?: return
        vue = null
        runCatching { gestionnaire?.removeView(v) }
        gestionnaire = null
        // Rien de la fenêtre n'est gardé une fois fermée (contextes compris).
        themed = null
        ctxApp = null
        AppLogger.i(TAG, "Réglages rapides fermés")
    }
}

/**
 * Une tuile des Réglages rapides — dans le pop-up et dans l'aperçu de la page de réglage : son
 * nom (avec le pictogramme de sa catégorie) et sa valeur en gros.
 */
object QuickTileViews {

    private fun dp(ctx: Context, v: Float) = OverlayKit.dp(ctx, v)

    /**
     * Allure d'une tuile (2026-11-06) : [OUI] = réglage Oui / Non sur Oui (accent) ; [BASCULE] = deux
     * valeurs choisies, un toucher passe à l'autre (sarcelle et « ⇄ », quelle que soit la valeur).
     */
    enum class Style { NORMAL, OUI, BASCULE }

    /** L'allure de [t] d'après ses valeurs proposées et sa valeur lue [v]. */
    fun style(ctx: Context, t: QuickTile, v: Int?): Style {
        val toutes = QuickTiles.options(t)
        val ouiNon = toutes.size == 2 && toutes.any { it.libelle == R.string.segment_yes }
        return when {
            ouiNon -> if (v == 1) Style.OUI else Style.NORMAL
            QuickTiles.proposees(ctx, t).size == 2 -> Style.BASCULE
            else -> Style.NORMAL
        }
    }

    fun tuile(ctx: Context, t: QuickTile, valeur: String, choisie: Boolean = false, grisee: Boolean = false,
              style: Style = Style.NORMAL): View =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 14f), dp(ctx, 12f), dp(ctx, 14f), dp(ctx, 12f))
            val (fond, bord, texteValeur) = when {
                choisie -> Triple(R.color.dash_accent_dim, R.color.dash_accent, R.color.dash_accent)
                style == Style.OUI -> Triple(R.color.dash_accent_dim, R.color.dash_accent, R.color.dash_accent)
                style == Style.BASCULE -> Triple(R.color.quick_toggle_bg, R.color.quick_toggle_border, R.color.quick_toggle_text)
                else -> Triple(R.color.dash_btn, R.color.dash_border, R.color.text_primary)
            }
            val texteNom = if (style == Style.BASCULE && !choisie) R.color.quick_toggle_text else R.color.text_secondary
            OverlayKit.fond(this, ctx.getColor(fond), ctx.getColor(bord),
                dp(ctx, if (choisie || style != Style.NORMAL) 2f else 1f), dp(ctx, 16f).toFloat())
            alpha = if (grisee) 0.45f else 1f
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(ctx).apply {
                    setImageResource(QuickTiles.cat(t).icone)
                    imageTintList = ColorStateList.valueOf(ctx.getColor(texteNom))
                }, LinearLayout.LayoutParams(dp(ctx, 20f), dp(ctx, 20f)))
                addView(TextView(ctx).apply {
                    text = ctx.getString(QuickTiles.nom(t))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    setTextColor(ctx.getColor(texteNom))
                    maxLines = 2   // un nom long passe à la ligne au lieu d'être coupé
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(dp(ctx, 8f), 0, 0, 0)
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                if (style == Style.BASCULE) addView(TextView(ctx).apply {
                    text = "⇄"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ctx.getColor(R.color.quick_toggle_text))
                    setPadding(dp(ctx, 6f), 0, 0, 0)
                })
            })
            addView(View(ctx), LinearLayout.LayoutParams(0, 0, 1f))
            addView(TextView(ctx).apply {
                text = valeur
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(ctx.getColor(texteValeur))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }

    /**
     * Case d'un raccourci perso (issue #326) : éclair, son nom, et « Lancer » — « Lancé » en accent
     * juste après un toucher ([lance]).
     */
    fun action(ctx: Context, nom: String, lance: Boolean = false): View =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 14f), dp(ctx, 12f), dp(ctx, 14f), dp(ctx, 12f))
            OverlayKit.fond(this, ctx.getColor(if (lance) R.color.dash_accent_dim else R.color.dash_btn),
                ctx.getColor(if (lance) R.color.dash_accent else R.color.dash_border), dp(ctx, if (lance) 2f else 1f), dp(ctx, 16f).toFloat())
            val couleurNom = if (lance) R.color.dash_accent else R.color.text_secondary
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(ctx).apply {
                    setImageResource(QuickTiles.Cat.PERSO.icone)
                    imageTintList = ColorStateList.valueOf(ctx.getColor(couleurNom))
                }, LinearLayout.LayoutParams(dp(ctx, 20f), dp(ctx, 20f)))
                addView(TextView(ctx).apply {
                    text = nom
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    setTextColor(ctx.getColor(couleurNom))
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(dp(ctx, 8f), 0, 0, 0)
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            })
            addView(View(ctx), LinearLayout.LayoutParams(0, 0, 1f))
            addView(TextView(ctx).apply {
                text = ctx.getString(if (lance) R.string.quick_action_done else R.string.quick_action_run)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(ctx.getColor(if (lance) R.color.dash_accent else R.color.text_primary))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }

    /** « + Choisir les tuiles » : ouvre la page de réglage. */
    fun ajout(ctx: Context, onClick: () -> Unit): View = TextView(ctx).apply {
        text = "+  " + ctx.getString(R.string.quick_choose_tiles)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        setTextColor(ctx.getColor(R.color.text_secondary))
        gravity = Gravity.CENTER
        OverlayKit.fond(this, Color.TRANSPARENT, ctx.getColor(R.color.dash_border), dp(ctx, 2f), dp(ctx, 16f).toFloat())
        setOnClickListener { onClick() }
    }
}
