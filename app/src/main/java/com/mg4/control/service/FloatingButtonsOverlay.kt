package com.mg4.control.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import com.mg4.control.debug.AppLogger
import com.mg4.control.hardware.MG4Hardware
import com.mg4.control.R
import com.mg4.control.model.BubbleHideApps
import com.mg4.control.model.BubbleIcon
import com.mg4.control.model.BubbleInfo
import com.mg4.control.model.BubbleLook
import com.mg4.control.model.RuleSignal
import com.mg4.control.model.FloatingBar
import com.mg4.control.model.FloatingBars
import com.mg4.control.model.FloatingButton
import com.mg4.control.model.FloatingButtonStyle
import com.mg4.control.model.FloatingButtons
import com.mg4.control.model.FloatingKind
import com.mg4.control.model.FloatingPlace
import com.mg4.control.model.FloatingPlaces
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.util.FloatingButtonSettings
import com.mg4.control.util.GarageMode
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Boutons de raccourci flottants (2026-10-23) : une fenêtre `TYPE_APPLICATION_OVERLAY` par bulle,
 * par-dessus toutes les applications (sous la barre d'état et le rail, comme les pop-ups).
 *
 * Appui COURT : le raccourci, relayé au service par le même intent que les raccourcis avancés —
 * un seul chemin d'exécution ; la bulle s'enfonce sous le doigt et un halo en sort au relâchement
 * ([FloatingHalo], variante D du 2026-10-23). Appui LONG ([APPUI_LONG_MS]) : la bulle se soulève (bordure orange)
 * et suit le doigt ; relâchée, sa place est enregistrée. Un glissé commencé avant l'appui long
 * n'est ni un appui ni un déplacement : c'est le doigt qui passait sur la carte.
 *
 * Style selon l'action (maquette A, 2026-10-24, [FloatingButtonStyle]) : une bascule a un fond
 * plein quand elle est activée, presque transparent quand elle est coupée — état relu toutes les
 * [FloatingButtonStyle.POLL_MS] et après chaque appui ; un cycle ou un réglage montre un instant
 * sa nouvelle valeur, relue sur la voiture ([FloatingButtonState]).
 *
 * Masquées en marche arrière si l'option est cochée (rapport relu toutes les [RAPPORT_MS]), et
 * en Mode Garage et pendant un programme du Garde-voiture. Thread principal, sauf les lectures
 * (fil mg4-float). Journal : [TAG].
 *
 * Bouton de la barre du haut (2026-10-24, [FloatingButtons.inTopBar]) : une fenêtre AU-DESSUS de la
 * barre noire — `TYPE_STATUS_BAR_SUB_PANEL` (2017), repli `TYPE_SYSTEM_ERROR` (2010), types déjà
 * acceptés pour la zone clim ([ProjectionHvacZone]) — à la hauteur de la barre, glissée de gauche à
 * droite seulement, jamais sur la languette de la clim ni sur un voisin
 * ([FloatingButtons.placeInTopBar]). Le type d'une fenêtre ne change pas une fois posée : c'est le
 * réglage du bouton qui le décide, à la pose. Les deux types refusés : posé juste sous la barre.
 *
 * Repère (corrigé le 2026-10-24 après essai) : la languette grise est centrée sur l'écran RÉEL,
 * rail compris, alors que la fenêtre d'une bulle commence après le rail quand il est affiché (au
 * bord quand il est caché, en Android Auto / CarPlay). Centrer sur la fenêtre décalait la zone
 * interdite vers la droite sur le launcher, vers la gauche en projection, et la bulle bougeait d'un
 * mode à l'autre. Tout se compte donc en px de l'écran réel ; l'origine de la fenêtre
 * ([Bulle.decalage]) est mesurée sur la vue posée, et relue toutes les [RECALAGE_MS] pour recaler
 * la bulle quand le rail apparaît ou disparaît.
 *
 * Décalages de quelques px (2026-11-21, discussion #252) : hors glissé, une bulle de la barre va
 * exactement à sa place enregistrée ([FloatingButtons.topBarExact]) — plus d'évitement des voisines
 * à la pose ni au recalage, qui faisait dépendre la place de l'ordre de pose et était enregistré.
 * L'origine de la fenêtre est commune à toutes les bulles de la barre ([decalageBarre]) et n'est
 * suivie qu'une fois mesurée deux fois de suite ([FloatingButtons.confirmTopOffset]).
 *
 * Barres et place par application (issue #328, 2026-12-22) : une barre ([FloatingBarView]) est une
 * seule fenêtre à plusieurs icônes ; un toucher entre deux icônes ne lance rien, un appui long
 * n'importe où la déplace. Au lâcher, la place d'une bulle ou d'une barre est retenue pour
 * l'application au premier plan ([FloatingPlaces]) ; celle-ci n'est surveillée que si une place en
 * dépend. Sans effet sur les bulles de la barre du haut.
 */
object FloatingButtonsOverlay {

    const val TAG = "MG4_FLOAT"

    private const val APPUI_LONG_MS = 500L
    private const val RAPPORT_MS = 700L
    private const val LARGEUR_MAX_DP = 360f
    /** Bulle sous le doigt (maquette D) : à peine enfoncée, le halo dit le reste. */
    private const val ENFONCEE = 0.95f
    private const val ENFONCE_MS = 80L
    private const val RELACHE_MS = 100L

    /**
     * Bulle : fond sombre presque opaque, bordure de sa couleur (orange pendant le déplacement).
     * La couleur est celle de la bulle, sinon la générale — bleu de la refonte par défaut
     * ([FloatingButtonSettings.colorOf], 2026-11-04).
     */
    // Fond, texte, bordure : BubbleLook (issue #230) ; sans réglage, le rendu d'avant (fond sombre 90 %).
    /** Contour du texte d'une bulle presque sans fond, pour qu'il se lise sur la carte. */
    private val CONTOUR_TEXTE = Color.argb(0xCC, 0, 0, 0)
    /** Fondu vers l'atténuation au repos. */
    private const val ATTENUATION_MS = 400L
    /** Seconde lecture de la valeur : si la voiture n'avait pas encore suivi à la première. */
    private const val VALEUR_RELUE_MS = 1_600L

    private val main = Handler(Looper.getMainLooper())
    private val lecteur: Handler by lazy { Handler(HandlerThread("mg4-float").also { it.start() }.looper) }

    @Volatile private var app: Context? = null
    private var fenetres: WindowManager? = null
    private val bulles = LinkedHashMap<String, Bulle>()
    private val barres = LinkedHashMap<String, Barre>()
    @Volatile private var marcheArriere = false
    /** Une application choisie (issue #261) est au premier plan : bulles masquées. */
    @Volatile private var appliMasquante = false
    /** Tour de surveillance de l'application au premier plan ; 0 = aucune. */
    @Volatile private var appliTour = 0
    private var numeroTour = 0
    private var dernierPremierPlan: String? = null
    private var derniereTaille: Point? = null
    /** Application au premier plan, pour la place des bulles et des barres (fil principal). */
    private var appliDevant: String? = null
    /** La page de réglage, prévenue quand une place vient d'être retenue. */
    var surPlace: (() -> Unit)? = null
    /** Tour de surveillance du rapport en cours ; 0 = aucune. Un nouveau tour fait taire l'ancien. */
    @Volatile private var rapportTour = 0
    private var dernierRapport: Int? = null
    /** Tour de relecture des bascules en cours ; 0 = aucune. */
    @Volatile private var etatTour = 0
    /** Bascules posées (id de la bulle, action), pour le fil de lecture. Écrit sur le fil principal. */
    @Volatile private var bascules: List<Pair<String, ShortcutAction>> = emptyList()

    /** Ce qu'une bulle et une barre ont en commun : une fenêtre, une place, un repos atténué. */
    private abstract class Flottante(val params: WindowManager.LayoutParams) {
        abstract val vue: View
        /** Les réglages d'apparence ([BubbleLook]). */
        abstract val allure: FloatingButton
        /** Dernière place utilisée ; `null` : barre du haut, sa place ne suit pas l'application. */
        abstract val derniere: FloatingPlace?
        abstract val places: Map<String, FloatingPlace>?
        var enDeplacement = false
        /** Atténuation au repos à venir, ou `null` ([reveiller]). */
        var attenuer: Runnable? = null
        /** Place appliquée, et la taille d'écran du moment. */
        var place: FloatingPlace? = null
        var taille: Point? = null
    }

    private class Barre(override val vue: FloatingBarView, params: WindowManager.LayoutParams, var barre: FloatingBar) : Flottante(params) {
        override val allure = FloatingBars.look(barre)
        override val derniere get() = FloatingPlace(barre.x, barre.y)
        override val places get() = barre.places
    }

    private class Bulle(override val vue: TextView, params: WindowManager.LayoutParams, var bouton: FloatingButton) : Flottante(params) {
        override val allure get() = bouton
        override val derniere get() = if (FloatingButtons.inTopBar(bouton)) null else FloatingPlace(bouton.x, bouton.y)
        override val places get() = if (FloatingButtons.inTopBar(bouton)) null else bouton.places
        /** Bascule : état lu, `null` tant qu'il est inconnu (ou pour une autre action). */
        var etat: Boolean? = null
        /** Fin de l'affichage d'une valeur en cours, ou `null`. */
        var eclair: Runnable? = null
        /** Barre du haut : bord gauche de la fenêtre sur l'écran réel (le rail, quand il est affiché). */
        var decalage = 0
        /** Bulle d'information : le dernier texte affiché (libellé et valeur), ou `null`. */
        var infoTexte: CharSequence? = null
    }

    /** Relecture de l'origine des fenêtres de la barre du haut (rail affiché ou caché). */
    private const val RECALAGE_MS = 500L
    private val recalage = object : Runnable {
        override fun run() {
            if (bulles.values.none { dansLaBarre(it) }) return
            recalerBarre()
            main.postDelayed(this, RECALAGE_MS)
        }
    }

    /**
     * Origine commune des fenêtres de la barre du haut (px de l'écran réel), `null` tant qu'aucune
     * bulle n'y a été posée ; [candidatBarre] : mesure différente en attente de confirmation.
     */
    private var decalageBarre: Int? = null
    private var candidatBarre: Int? = null
    /** Dernière mesure écartée (issue #266) : notée une fois au journal, pas toutes les 500 ms. */
    private var mesureIgnoree: Int? = null

    /** Au démarrage du service et à chaque changement de réglage. */
    fun refresh(context: Context) {
        app = context.applicationContext
        main.post { reconstruire() }
    }

    /**
     * Un profil vient d'être appliqué (2026-10-24) : ses bulles remplacent celles à l'écran — sans
     * rien reposer si ce sont les mêmes, pour qu'elles ne clignotent pas à chaque passage en READY.
     */
    fun suivreProfil(context: Context) {
        app = context.applicationContext
        main.post {
            val ctx = app ?: return@post
            val nouvelles = aPoser(ctx)
            val nouvellesBarres = barresAPoser(ctx)
            val change = nouvelles != bulles.values.map { it.bouton } || nouvellesBarres != barres.values.map { it.barre }
            AppLogger.i(TAG, "profil appliqué : bulles du profil ${com.mg4.control.util.FloatingProfiles.target(ctx)?.name}" +
                (com.mg4.control.util.FloatingProfiles.editingId?.let { " (page des boutons ouverte sur $it)" } ?: "") +
                " → ${nouvelles.size} bulle(s), ${nouvellesBarres.size} barre(s), ${if (change) "reposées" else "inchangées"}")
            if (change) reconstruire()
        }
    }

    /**
     * Bulles à poser : celles du profil à l'écran, si elles sont affichées — hors Mode Garage, et
     * hors Garde-voiture (2026-10-31, sa demande) : retirées du décompte à la fin du programme, sans
     * réglage, même écran de suivi masqué. [PreClimate] rappelle [refresh] au départ et à la fin.
     */
    private fun aPoser(ctx: Context): List<FloatingButton> = if (affichees(ctx)) FloatingButtonSettings.buttons(ctx) else emptyList()

    /** Barres à poser, aux mêmes conditions. */
    private fun barresAPoser(ctx: Context): List<FloatingBar> = if (affichees(ctx))
        FloatingButtonSettings.bars(ctx).filter { !it.items.isNullOrEmpty() } else emptyList()

    private fun affichees(ctx: Context): Boolean =
        FloatingButtonSettings.isEnabled(ctx) && !GarageMode.isOn(ctx) && !PreClimate.actif()

    private fun flottantes(): List<Flottante> = bulles.values + barres.values

    private fun reconstruire() {
        val ctx = app ?: return
        retirerTout()
        val boutons = aPoser(ctx)
        val nouvellesBarres = barresAPoser(ctx)
        if (boutons.isEmpty() && nouvellesBarres.isEmpty()) {
            appliTour = 0
            appliMasquante = false
            rapportTour = 0
            etatTour = 0
            infoTour = 0
            bascules = emptyList()
            infosPosees = emptyList()
            return
        }
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        fenetres = wm
        // Lue tout de suite si une place en dépend : la bulle est posée au bon endroit du premier coup.
        if (boutons.any { !it.places.isNullOrEmpty() } || nouvellesBarres.any { !it.places.isNullOrEmpty() })
            premierPlan(ctx)?.let { appliDevant = it }
        boutons.forEach { poser(ctx, wm, it) }
        nouvellesBarres.forEach { poserBarre(ctx, wm, it) }
        if (bulles.values.any { dansLaBarre(it) }) main.postDelayed(recalage, RECALAGE_MS)
        val surveiller = FloatingButtonSettings.hideInReverse(ctx)
        if (!surveiller) marcheArriere = false
        surveillerApplis(ctx)
        appliquerVisibilite()
        if (surveiller) {
            val tour = rapportTour + 1
            rapportTour = tour
            lecteur.post { dernierRapport = null; lireRapport(tour) }
        } else {
            rapportTour = 0
        }
        // Une bulle d'information se colore selon SA valeur (oui / non), pas selon son action.
        bascules = (boutons + nouvellesBarres.flatMap { it.items.orEmpty() }).filter { !BubbleInfo.isInfo(it) }.mapNotNull { b ->
            action(b)?.takeIf { FloatingButtonStyle.kind(it) == FloatingKind.TOGGLE }?.let { b.id to it }
        }
        mots = com.mg4.control.ui.AndroidRuleWords(ctx)
        infosPosees = boutons.filter { BubbleInfo.isInfo(it) }.map { it.id to it }
        if (infosPosees.isNotEmpty()) {
            val tour = infoTour + 1
            infoTour = tour
            lecteur.post { lireInfos(tour, 0) }
        } else {
            infoTour = 0
        }
        if (bascules.isNotEmpty()) {
            val tour = etatTour + 1
            etatTour = tour
            lecteur.post { lireBascules(tour) }
        } else {
            etatTour = 0
        }
        AppLogger.i(TAG, "${bulles.size} bouton(s) et ${barres.size} barre(s) posé(s)" + if (surveiller) ", masqués en marche arrière" else "")
    }

    private fun action(b: FloatingButton): ShortcutAction? = ShortcutAction.entries.firstOrNull { it.name == b.action }

    /** Ce qu'affiche la bulle : son titre, ou pour une bulle d'information sa dernière valeur. */
    private fun titre(bulle: Bulle): CharSequence =
        if (BubbleInfo.isInfo(bulle.bouton)) bulle.infoTexte ?: texteInfo(bulle.vue.context, bulle.bouton, BubbleInfo.UNKNOWN)
        else FloatingButtons.title(bulle.bouton, bulle.bouton.actionLabel)

    /** Relit les bascules posées, puis recommence tant que le tour est le bon (fil mg4-float). */
    private fun lireBascules(tour: Int) {
        if (etatTour != tour) return
        if (!marcheArriere) relire(bascules)
        lecteur.postDelayed({ lireBascules(tour) }, FloatingButtonStyle.POLL_MS)
    }

    /** Fil mg4-float : l'état de la clim est lu au plus une fois pour toutes les bulles. */
    private fun relire(cibles: List<Pair<String, ShortcutAction>>) {
        var clim: MG4Hardware.ClimateState? = null
        var climLue = false
        val lus = cibles.map { (id, a) ->
            id to FloatingButtonState.bascule(a) {
                if (!climLue) {
                    climLue = true
                    clim = runCatching { MG4Hardware.getClimateState() }.getOrNull()
                }
                clim
            }
        }
        main.post {
            lus.forEach { (id, etat) ->
                bulles[id]?.let { teinter(it, etat) } ?: barres.values.firstOrNull { it.vue.porte(id) }?.vue?.etat(id, etat)
            }
        }
    }

    /** Nouvel état d'une bascule : seul le fond change, ni la taille ni le titre. */
    private fun teinter(bulle: Bulle, etat: Boolean?) {
        if (bulle.etat == etat) return
        bulle.etat = etat
        habiller(bulle.vue, bulle.bouton, bulle.enDeplacement, etat)
    }

    /** Après un appui court : relit la bascule (deux fois), ou montre la nouvelle valeur. */
    private fun apresAppui(ctx: Context, bulle: Bulle) {
        val id = bulle.bouton.id
        // Bulle d'information : la valeur relue peu après (l'action a pu la changer) ; pas d'éclair,
        // c'est la valeur elle-même qui s'affiche.
        if (BubbleInfo.isInfo(bulle.bouton)) {
            val b = bulle.bouton
            listOf(FloatingButtonStyle.READBACK_MS, VALEUR_RELUE_MS).forEach { delai ->
                lecteur.postDelayed({
                    val (texte, etat) = lireInfo(ctx, b)
                    main.post { bulles[id]?.let { majInfo(it, texte, etat) } }
                }, delai)
            }
            return
        }
        val a = action(bulle.bouton) ?: return
        when (FloatingButtonStyle.kind(a)) {
            FloatingKind.TOGGLE -> relireBientot(id, a)
            FloatingKind.VALUE -> {
                // Deux lectures : la seconde corrige la première si la voiture n'avait pas encore suivi.
                listOf(FloatingButtonStyle.READBACK_MS, VALEUR_RELUE_MS).forEach { delai ->
                    lecteur.postDelayed({
                        val v = FloatingButtonState.valeur(ctx, a) ?: return@postDelayed
                        main.post { bulles[id]?.takeIf { it.vue.text.toString() != v }?.let { eclair(it, v) } }
                    }, delai)
                }
            }
            FloatingKind.NONE -> {}
        }
    }

    /** Bascule relue deux fois après un appui : certaines commandes mettent du temps à se refléter. */
    private fun relireBientot(id: String, a: ShortcutAction) {
        lecteur.postDelayed({ relire(listOf(id to a)) }, FloatingButtonStyle.READBACK_MS)
        lecteur.postDelayed({ relire(listOf(id to a)) }, FloatingButtonStyle.READBACK_LATE_MS)
    }

    /** La valeur, en bleu, à la place du titre pendant [FloatingButtonStyle.FLASH_MS]. */
    private fun eclair(bulle: Bulle, texte: String) {
        if (bulle.enDeplacement) return
        bulle.eclair?.let(main::removeCallbacks)
        val vue = bulle.vue
        // Largeur gardée : la fenêtre suit son contenu, une valeur plus courte la ferait rétrécir.
        vue.minWidth = maxOf(vue.width, vue.minWidth)
        vue.text = texte
        vue.setTextColor(FloatingButtonSettings.colorOf(vue.context, bulle.bouton))
        val fin = Runnable {
            bulle.eclair = null
            peindre(vue, bulle.bouton, titre(bulle), deplacement = false, etat = bulle.etat)
        }
        bulle.eclair = fin
        main.postDelayed(fin, FloatingButtonStyle.FLASH_MS)
    }

    private fun retirerTout() {
        val wm = fenetres
        bulles.values.forEach { b -> b.eclair?.let(main::removeCallbacks) }
        flottantes().forEach { f ->
            f.attenuer?.let(main::removeCallbacks)
            runCatching { wm?.removeViewImmediate(f.vue) }
        }
        bulles.clear()
        barres.clear()
        main.removeCallbacks(recalage)
    }

    /** Taille de l'écran disponible pour les fenêtres (sans la barre d'état ni le rail). */
    @Suppress("DEPRECATION")
    private fun ecran(wm: WindowManager): Point = Point().also { wm.defaultDisplay.getSize(it) }

    /** Écran disponible en ce moment, en dp : ce qu'une barre flottante ne doit pas dépasser. */
    fun zoneDp(ctx: Context): Point {
        val t = ecran(ctx.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
        val d = ctx.resources.displayMetrics.density
        return Point((t.x / d).toInt(), (t.y / d).toInt())
    }

    /** Types essayés pour un bouton de la barre du haut, dans l'ordre (voir l'en-tête). */
    private val TYPES_BARRE = intArrayOf(2017, 2010)

    /** Taille réelle de l'écran, rail compris : le repère des boutons de la barre du haut. */
    @Suppress("DEPRECATION")
    private fun ecranReel(wm: WindowManager): Point = Point().also { wm.defaultDisplay.getRealSize(it) }

    /**
     * Ce qu'un bouton de la barre du haut ne doit pas recouvrir, en px de l'écran réel : la languette
     * de la clim (au centre de l'écran réel), le début de la barre que sa fenêtre n'atteint pas (le
     * rail affiché, [decalage]) et les autres boutons de la barre, [sauf] lui-même.
     */
    private fun bloquesHaut(ctx: Context, largeurEcran: Int, decalage: Int, sauf: String?): List<ClosedFloatingPointRange<Float>> {
        // Languette de la clim et début de la barre NE SONT PLUS réservés (issue #222, 2026-11-14, sa
        // décision) : une bulle se pose où on la lâche, à l'utilisateur de laisser la clim accessible.
        // Seules les autres bulles de la barre sont évitées, pour ne pas s'empiler.
        val liste = mutableListOf<ClosedFloatingPointRange<Float>>()
        bulles.values.filter { it.bouton.id != sauf && dansLaBarre(it) }
            .mapTo(liste) { (it.params.x + it.decalage).toFloat()..(it.params.x + it.decalage + it.vue.measuredWidth).toFloat() }
        return liste
    }

    /**
     * Position de fenêtre (`params.x`) d'un bouton de la barre de [largeur] px, voulu au bord gauche
     * [voulu] (px de l'écran réel), dans une fenêtre qui commence à [decalage].
     */
    private fun placeHaut(ctx: Context, voulu: Float, largeur: Int, largeurEcran: Int, decalage: Int, sauf: String?): Int =
        (FloatingButtons.placeInTopBar(voulu, largeur.toFloat(), largeurEcran.toFloat(),
            bloquesHaut(ctx, largeurEcran, decalage, sauf),
            FloatingButtons.TOP_GAP_DP * ctx.resources.displayMetrics.density) - decalage).roundToInt()

    /**
     * Mesure où les fenêtres de la barre commencent vraiment, sur une bulle au repos ; une origine
     * confirmée ([FloatingButtons.confirmTopOffset]) qui a changé (rail apparu ou disparu) remet
     * toutes les bulles de la barre à leur place enregistrée sur l'écran réel. Rien pendant un appui.
     */
    private fun recalerBarre() {
        val wm = fenetres ?: return
        val enHaut = bulles.values.filter { dansLaBarre(it) }
        if (enHaut.any { it.enDeplacement }) return
        val zone = ecran(wm).x
        val rail = (ecranReel(wm).x - zone).coerceAtLeast(0)
        // Témoin : de préférence une bulle loin des bords de sa zone, qu'Android n'a pas pu ramener
        // (issue #266) ; la plus à gauche d'entre elles.
        val prets = enHaut.filter { it.vue.isAttachedToWindow && it.vue.scaleX == 1f && it.vue.width > 0 }
        val temoin = prets.filter { it.params.x > 0 && it.params.x + it.vue.width < zone }.minByOrNull { it.params.x }
            ?: prets.firstOrNull() ?: return
        val loc = IntArray(2).also { temoin.vue.getLocationOnScreen(it) }
        val mesure = loc[0] - temoin.params.x
        // Ni 0 ni la largeur du menu : une fenêtre ramenée par Android, pas l'origine de la barre.
        if (!FloatingButtons.plausibleTopOffset(mesure, rail)) {
            if (mesure != mesureIgnoree) {
                mesureIgnoree = mesure
                AppLogger.w(TAG, "barre du haut : origine mesurée $mesure px sur « ${temoin.vue.text} » (fenêtre à ${loc[0]} px, " +
                    "demandée à ${temoin.params.x} px, menu $rail px) — ignorée, bulle ramenée par Android")
            }
            candidatBarre = null
            return
        }
        mesureIgnoree = null
        val (retenu, candidat) = FloatingButtons.confirmTopOffset(decalageBarre, candidatBarre, mesure)
        candidatBarre = candidat
        if (retenu == null || retenu == decalageBarre && enHaut.all { it.decalage == retenu }) return
        decalageBarre = retenu
        val largeurEcran = ecranReel(wm).x
        enHaut.forEach { bulle ->
            bulle.decalage = retenu
            val x = placeExacte(bulle.bouton.x, bulle.vue.width, largeurEcran, retenu)
            if (x == bulle.params.x) return@forEach
            bulle.params.x = x
            runCatching { wm.updateViewLayout(bulle.vue, bulle.params) }
        }
        AppLogger.i(TAG, "barre du haut recalée : fenêtres à $retenu px du bord de l'écran " +
            "(rail ${if (retenu > 0) "affiché" else "caché"}), ${enHaut.size} bulle(s) remise(s) à leur place")
    }

    /** `params.x` d'une bulle de la barre de [largeur] px dont le centre enregistré est [cx] (proportion). */
    private fun placeExacte(cx: Float, largeur: Int, largeurEcran: Int, decalage: Int): Int =
        (FloatingButtons.topBarExact(cx * largeurEcran - largeur / 2f, largeur.toFloat(), largeurEcran.toFloat()) - decalage).roundToInt()

    @SuppressLint("ClickableViewAccessibility")
    private fun poser(ctx: Context, wm: WindowManager, b: FloatingButton) {
        val vue = TextView(ctx)
        peindre(vue, b, if (BubbleInfo.isInfo(b)) texteInfo(ctx, b, BubbleInfo.UNKNOWN) else FloatingButtons.title(b, b.actionLabel),
            deplacement = false)
        vue.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val taille = ecran(wm)
        if (FloatingButtons.inTopBar(b) && poserEnHaut(ctx, wm, b, vue)) return
        val place = FloatingPlaces.of(b.x, b.y, b.places.takeIf { !FloatingButtons.inTopBar(b) }, appliDevant)
        val params = fenetre(vue, place, taille, "MG4Control bouton flottant")
        val bulle = Bulle(vue, params, b).also { it.place = place; it.taille = taille }
        vue.setOnTouchListener(toucher(ctx, bulle))
        try {
            wm.addView(vue, params)
            bulles[b.id] = bulle
            reveiller(bulle)
        } catch (e: Exception) {
            AppLogger.e(TAG, "bouton « ${vue.text} » non posé : ${e.javaClass.simpleName} ${e.message}")
        }
    }

    /** Fenêtre d'une bulle ou d'une barre déjà mesurée, centrée en [place] et gardée dans l'écran. */
    private fun fenetre(vue: View, place: FloatingPlace, taille: Point, titre: String): WindowManager.LayoutParams {
        val (x, y) = FloatingButtons.topLeft(place.x, place.y, vue.measuredWidth, vue.measuredHeight, taille.x, taille.y)
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
            title = titre
        }
    }

    // ── Barres flottantes (issue #328, 2026-12-22) ───────────────────────────

    @SuppressLint("ClickableViewAccessibility")
    private fun poserBarre(ctx: Context, wm: WindowManager, b: FloatingBar) {
        val vue = FloatingBarView(ctx, b)
        vue.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val taille = ecran(wm)
        val place = FloatingPlaces.of(b.x, b.y, b.places, appliDevant)
        val params = fenetre(vue, place, taille, "MG4Control barre flottante")
        val barre = Barre(vue, params, b).also { it.place = place; it.taille = taille }
        vue.setOnTouchListener(toucherBarre(ctx, barre))
        try {
            wm.addView(vue, params)
            barres[b.id] = barre
            reveiller(barre)
        } catch (e: Exception) {
            AppLogger.e(TAG, "barre de ${b.items.orEmpty().size} icône(s) non posée : ${e.javaClass.simpleName} ${e.message}")
        }
    }

    /**
     * Appui court sur une icône = son raccourci, entre deux icônes = rien ; appui long n'importe où =
     * déplacer la barre ; glissé précoce = rien. L'icône retenue est celle touchée au départ.
     */
    private fun toucherBarre(ctx: Context, barre: Barre): View.OnTouchListener {
        val seuil = ViewConfiguration.get(ctx).scaledTouchSlop
        var departX = 0f
        var departY = 0f
        var fenetreX = 0
        var fenetreY = 0
        var rang: Int? = null
        var annule = false
        fun icone(): View? = rang?.let { barre.vue.getChildAt(it) }
        val appuiLong = Runnable {
            barre.enDeplacement = true
            icone()?.let { it.animate().cancel(); it.scaleX = 1f; it.scaleY = 1f }
            barre.vue.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            barre.vue.enDeplacement = true
        }
        fun lacher() {
            barre.enDeplacement = false
            barre.vue.enDeplacement = false
            enregistrerPlace(ctx, barre)
        }
        return View.OnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    departX = ev.rawX
                    departY = ev.rawY
                    fenetreX = barre.params.x
                    fenetreY = barre.params.y
                    rang = barre.vue.rangEn(ev.x, ev.y)
                    annule = false
                    nette(barre)
                    icone()?.animate()?.scaleX(ENFONCEE)?.scaleY(ENFONCEE)?.setDuration(ENFONCE_MS)?.start()
                    main.postDelayed(appuiLong, APPUI_LONG_MS)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - departX
                    val dy = ev.rawY - departY
                    if (barre.enDeplacement) {
                        val wm = fenetres ?: return@OnTouchListener true
                        glisser(wm, barre, fenetreX + dx, fenetreY + dy)
                    } else if (!annule && hypot(dx, dy) > seuil) {
                        annule = true
                        main.removeCallbacks(appuiLong)
                        icone()?.let(::relacher)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(appuiLong)
                    if (barre.enDeplacement) lacher()
                    else {
                        icone()?.let(::relacher)
                        val i = rang
                        if (i != null && !annule && ev.actionMasked == MotionEvent.ACTION_UP) lancerIcone(ctx, barre, i)
                    }
                    reveiller(barre)
                }
            }
            true
        }
    }

    private fun lancerIcone(ctx: Context, barre: Barre, rang: Int) {
        val b = barre.barre.items?.getOrNull(rang) ?: return
        val vue = barre.vue.getChildAt(rang)
        fenetres?.let { wm ->
            FloatingHalo.jouer(ctx, wm, barre.params.x + vue.left, barre.params.y + vue.top, vue.width, vue.height, ecran(wm),
                FloatingButtonSettings.colorOf(ctx, barre.allure))
        }
        declencher(ctx, b)
        action(b)?.takeIf { FloatingButtonStyle.kind(it) == FloatingKind.TOGGLE }?.let { relireBientot(b.id, it) }
    }

    /** Bulle ou barre sous le doigt : au plus près de ([x], [y]) px, entière dans l'écran. */
    private fun glisser(wm: WindowManager, f: Flottante, x: Float, y: Float) {
        val taille = ecran(wm)
        f.params.x = x.roundToInt().coerceIn(0, (taille.x - f.vue.width).coerceAtLeast(0))
        f.params.y = y.roundToInt().coerceIn(0, (taille.y - f.vue.height).coerceAtLeast(0))
        runCatching { wm.updateViewLayout(f.vue, f.params) }
    }

    /** Atténuée au repos : nette dès le toucher. */
    private fun nette(f: Flottante) {
        f.attenuer?.let(main::removeCallbacks)
        f.attenuer = null
        f.vue.animate().cancel()
        f.vue.alpha = 1f
    }

    // ── Place par application (issue #328) ───────────────────────────────────

    /** Paquet de l'application au premier plan ; `null` si illisible. */
    private fun premierPlan(ctx: Context): String? = runCatching {
        @Suppress("DEPRECATION")
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager)
            .getRunningTasks(1).firstOrNull()?.topActivity?.packageName
    }.getOrNull()

    /**
     * Surveille l'application au premier plan si quelque chose en dépend : des applications où se
     * masquer (issue #261), ou une place qui change de l'une à l'autre. Sinon, aucune relecture.
     */
    private fun surveillerApplis(ctx: Context) {
        val choisies = FloatingButtonSettings.hideApps(ctx)
        val masquage = BubbleHideApps.surveiller(FloatingButtonSettings.isHideInAppsOn(ctx), choisies)
        if (!masquage) appliMasquante = false
        val suivre = flottantes().any { f -> f.derniere?.let { FloatingPlaces.varies(it.x, it.y, f.places) } == true }
        if (masquage || suivre) {
            val tour = ++numeroTour
            appliTour = tour
            lecteur.post {
                dernierPremierPlan = null
                derniereTaille = null
                lirePremierPlan(ctx, tour, if (masquage) choisies else emptySet())
            }
        } else {
            appliTour = 0
        }
    }

    /**
     * Chaque bulle et chaque barre à sa place dans l'application au premier plan. Une place retenue
     * est aussi recalculée si l'écran disponible a changé (menu affiché ou caché) entre-temps.
     */
    private fun replacer() {
        val wm = fenetres ?: return
        val taille = ecran(wm)
        flottantes().forEach { f ->
            val derniere = f.derniere ?: return@forEach
            if (f.enDeplacement) return@forEach
            val place = FloatingPlaces.of(derniere.x, derniere.y, f.places, appliDevant)
            if (place == f.place && (f.places.isNullOrEmpty() || f.taille == taille)) return@forEach
            f.place = place
            f.taille = taille
            val l = f.vue.width.takeIf { it > 0 } ?: f.vue.measuredWidth
            val h = f.vue.height.takeIf { it > 0 } ?: f.vue.measuredHeight
            val (x, y) = FloatingButtons.topLeft(place.x, place.y, l, h, taille.x, taille.y)
            if (x == f.params.x && y == f.params.y) return@forEach
            f.params.x = x
            f.params.y = y
            runCatching { wm.updateViewLayout(f.vue, f.params) }
        }
    }

    /**
     * Bouton de la barre du haut : au-dessus de la barre, centré dans sa hauteur, à sa place ou à
     * la première place libre ([FloatingButtons.TOP_AUTO]), alors enregistrée. `false` si les deux
     * types de fenêtre sont refusés : l'appelant le pose comme les autres, juste sous la barre.
     */
    private fun poserEnHaut(ctx: Context, wm: WindowManager, b: FloatingButton, vue: TextView): Boolean {
        val d = ctx.resources.displayMetrics.density
        val barre = ProjectionHvacZone.barreSysteme(ctx)
        val largeur = vue.measuredWidth
        val largeurEcran = ecranReel(wm).x
        // Origine de la fenêtre : la dernière confirmée, sinon supposée après le rail (launcher).
        // Mesurée une fois posée ([recalerBarre]).
        val decalage = decalageBarre ?: (largeurEcran - ecran(wm).x).coerceAtLeast(0).also { decalageBarre = it }
        val auto = b.x < 0f
        val voulu = if (auto) 0f else b.x * largeurEcran - largeur / 2f
        // Place enregistrée telle quelle ; seule une bulle neuve cherche la première place libre.
        val x = if (auto) placeHaut(ctx, voulu, largeur, largeurEcran, decalage, b.id)
            else placeExacte(b.x, largeur, largeurEcran, decalage)
        val y = ((barre - vue.measuredHeight) / 2).coerceAtLeast(0)
        for (type in TYPES_BARRE) {
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                this.x = x
                this.y = y
                title = "MG4Control bouton flottant (barre du haut)"
            }
            val bulle = Bulle(vue, params, b).also { it.decalage = decalage }
            vue.setOnTouchListener(toucher(ctx, bulle))
            val ok = runCatching { wm.addView(vue, params) }
                .onFailure { AppLogger.w(TAG, "« ${vue.text} » refusé dans la barre en type $type : ${it.javaClass.simpleName} ${it.message}") }
                .isSuccess
            if (!ok) continue
            bulles[b.id] = bulle
            reveiller(bulle)
            // Seule une bulle neuve enregistre sa place à la pose (avant le 2026-11-21, toute place
            // poussée par une voisine remplaçait celle choisie : les décalages s'accumulaient).
            if (auto) {
                bulle.bouton = b.copy(x = ((x + decalage + largeur / 2f) / largeurEcran.coerceAtLeast(1)).coerceIn(0f, 1f))
                FloatingButtonSettings.update(ctx, bulle.bouton)
            }
            // L'origine supposée est vérifiée par la relecture ([recalage], toutes les 500 ms) : deux
            // mesures prises dans le même passage ne vaudraient pas confirmation.
            val ecart = if (auto) 0 else x + decalage - voulu.roundToInt()
            AppLogger.i(TAG, "« ${vue.text} » posé dans la barre du haut (type $type, x=$x px, fenêtre à $decalage px, " +
                "barre ${barre} px, ${(barre / d).roundToInt()} dp)" +
                if (ecart != 0) " — ${ecart} px de sa place enregistrée (ramenée dans l'écran)" else "")
            return true
        }
        return false
    }

    /** Appui court = raccourci ; appui long = déplacer ; glissé précoce = rien (le doigt passait). */
    private fun toucher(ctx: Context, bulle: Bulle): View.OnTouchListener {
        val seuil = ViewConfiguration.get(ctx).scaledTouchSlop
        var departX = 0f
        var departY = 0f
        var fenetreX = 0
        var fenetreY = 0
        var deplacement = false
        var annule = false
        val appuiLong = Runnable {
            deplacement = true
            bulle.enDeplacement = true
            // L'enfoncement s'arrête là : peindre() pose l'agrandissement du déplacement.
            bulle.vue.animate().cancel()
            bulle.eclair?.let(main::removeCallbacks)
            bulle.eclair = null
            bulle.vue.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            peindre(bulle.vue, bulle.bouton, titre(bulle), deplacement = true, etat = bulle.etat)
        }
        return View.OnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    departX = ev.rawX
                    departY = ev.rawY
                    fenetreX = bulle.params.x
                    fenetreY = bulle.params.y
                    deplacement = false
                    annule = false
                    // Atténuée au repos : nette dès le toucher, et l'action part quand même (issue #230).
                    nette(bulle)
                    bulle.vue.animate().scaleX(ENFONCEE).scaleY(ENFONCEE).setDuration(ENFONCE_MS).start()
                    main.postDelayed(appuiLong, APPUI_LONG_MS)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - departX
                    val dy = ev.rawY - departY
                    if (deplacement) {
                        val wm = fenetres ?: return@OnTouchListener true
                        if (dansLaBarre(bulle)) {
                            // De gauche à droite seulement, en sautant la languette et les voisins.
                            bulle.params.x = placeHaut(ctx, fenetreX + bulle.decalage + dx, bulle.vue.width,
                                ecranReel(wm).x, bulle.decalage, bulle.bouton.id)
                            runCatching { wm.updateViewLayout(bulle.vue, bulle.params) }
                        } else glisser(wm, bulle, fenetreX + dx, fenetreY + dy)
                    } else if (!annule && hypot(dx, dy) > seuil) {
                        annule = true
                        main.removeCallbacks(appuiLong)
                        relacher(bulle.vue)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(appuiLong)
                    when {
                        deplacement -> {
                            deplacement = false
                            bulle.enDeplacement = false
                            peindre(bulle.vue, bulle.bouton, titre(bulle), deplacement = false, etat = bulle.etat)
                            enregistrerPlace(ctx, bulle)
                        }
                        // Bulle d'information « au toucher : rien » (issue #236) : seul l'appui long agit.
                        !annule && !BubbleInfo.tapRuns(bulle.bouton) -> relacher(bulle.vue)
                        !annule -> {
                            relacher(bulle.vue)
                            halo(ctx, bulle)
                            declencher(ctx, bulle.bouton)
                            apresAppui(ctx, bulle)
                        }
                    }
                    reveiller(bulle)
                }
                MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(appuiLong)
                    if (deplacement) {
                        deplacement = false
                        bulle.enDeplacement = false
                        peindre(bulle.vue, bulle.bouton, titre(bulle), deplacement = false, etat = bulle.etat)
                        enregistrerPlace(ctx, bulle)
                    } else {
                        relacher(bulle.vue)
                    }
                    reveiller(bulle)
                }
            }
            true
        }
    }

    private fun relacher(vue: View) {
        vue.animate().scaleX(1f).scaleY(1f).setDuration(RELACHE_MS).start()
    }

    /** Halo autour de la bulle, à sa place et à sa taille d'origine (l'enfoncement ne compte pas). */
    private fun halo(ctx: Context, bulle: Bulle) {
        val wm = fenetres ?: return
        if (dansLaBarre(bulle)) {
            // Même couche et même repère que la bulle : sa fenêtre, de la fin du rail au bord droit,
            // barre comprise.
            val reel = ecranReel(wm)
            val e = Point(reel.x - bulle.decalage, reel.y)
            FloatingHalo.jouer(ctx, wm, bulle.params.x, bulle.params.y, bulle.vue.width, bulle.vue.height, e,
                FloatingButtonSettings.colorOf(ctx, bulle.bouton), type = bulle.params.type, pleinEcran = true)
        } else {
            FloatingHalo.jouer(ctx, wm, bulle.params.x, bulle.params.y, bulle.vue.width, bulle.vue.height, ecran(wm),
                FloatingButtonSettings.colorOf(ctx, bulle.bouton))
        }
    }

    /** Bulle posée au-dessus de la barre du haut (et non repliée dessous, faute de type accepté). */
    private fun dansLaBarre(bulle: Bulle): Boolean =
        FloatingButtons.inTopBar(bulle.bouton) && bulle.params.type != WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    /**
     * Place d'une bulle ou d'une barre lâchée : la dernière utilisée, et celle de l'application au
     * premier plan (issue #328) — relue ici, la surveillance pouvant avoir une seconde de retard.
     */
    private fun enregistrerPlace(ctx: Context, f: Flottante) {
        val wm = fenetres ?: return
        val taille = ecran(wm)
        val (cx, cy) = FloatingButtons.centre(f.params.x, f.params.y, f.vue.width, f.vue.height, taille.x, taille.y)
        val place = FloatingPlace(cx, cy)
        val nom = if (f is Bulle) "« ${f.vue.text} »" else "barre"
        val ou = "(${"%.2f".format(java.util.Locale.US, cx)}, ${"%.2f".format(java.util.Locale.US, cy)})"
        if (f is Bulle && f.derniere == null) {
            // Dans la barre, seule la place de gauche à droite compte, sur l'écran réel.
            f.bouton = if (dansLaBarre(f)) {
                val largeurEcran = ecranReel(wm).x.coerceAtLeast(1)
                f.bouton.copy(x = ((f.params.x + f.decalage + f.vue.width / 2f) / largeurEcran).coerceIn(0f, 1f))
            } else f.bouton.copy(x = cx, y = cy)
            FloatingButtonSettings.update(ctx, f.bouton)
            AppLogger.i(TAG, "$nom déplacé en $ou")
            return
        }
        val appli = premierPlan(ctx) ?: appliDevant
        appliDevant = appli
        f.place = place
        f.taille = taille
        when (f) {
            is Bulle -> {
                f.bouton = f.bouton.copy(x = cx, y = cy, places = FloatingPlaces.moved(f.places, appli, place))
                FloatingButtonSettings.update(ctx, f.bouton)
            }
            is Barre -> {
                f.barre = f.barre.copy(x = cx, y = cy, places = FloatingPlaces.moved(f.places, appli, place))
                FloatingButtonSettings.updateBar(ctx, f.barre)
            }
        }
        AppLogger.i(TAG, "$nom déplacé en $ou, retenu pour $appli")
        if (appliTour == 0) surveillerApplis(ctx)
        surPlace?.invoke()
    }

    /** Le raccourci, par le chemin des raccourcis avancés ; clé de bascule propre à la bulle. */
    private fun declencher(ctx: Context, b: FloatingButton) {
        AppLogger.i(TAG, "appui sur « ${FloatingButtons.title(b, b.actionLabel)} » → ${b.action}")
        val i = Intent(ctx, MG4ControlService::class.java).apply {
            action = MG4ControlService.ACTION_ADV_SHORTCUT
            putExtra(MG4ControlService.EXTRA_ADV_ACTION, b.action)
            putExtra(MG4ControlService.EXTRA_ADV_SLOT, "floating:${b.id}")
            b.customId?.let { putExtra(MG4ControlService.EXTRA_ADV_CUSTOM, it) }
        }
        runCatching { ctx.startForegroundService(i) }
            .onFailure { AppLogger.w(TAG, "relais impossible : ${it.message}") }
    }

    /**
     * Habille [vue] en bulle de [b] titrée [titre] : hauteur et largeur minimales selon la taille,
     * texte sur deux lignes au plus. [etat] : celui d'une bascule (`null` = inconnu ou autre action).
     * Sert aussi aux pastilles de la page de réglage.
     */
    fun peindre(vue: TextView, b: FloatingButton, titre: CharSequence, deplacement: Boolean, etat: Boolean? = null) {
        val densite = vue.resources.displayMetrics.density
        val enHaut = FloatingButtons.inTopBar(b)
        // Dans la barre du haut : sa hauteur, moins une petite marge, et une seule ligne.
        val hauteur = if (enHaut)
            (ProjectionHvacZone.barreSysteme(vue.context) - 2 * FloatingButtons.TOP_INSET_DP * densite).roundToInt().coerceAtLeast(1)
        else (FloatingButtons.heightDp(b.size) * densite).roundToInt()
        vue.text = titre
        vue.setTextSize(TypedValue.COMPLEX_UNIT_SP, FloatingButtons.textFor(b).toFloat())
        vue.setTypeface(null, if (b.bold == true) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        vue.gravity = Gravity.CENTER
        vue.maxLines = if (enHaut) 1 else 2
        vue.ellipsize = TextUtils.TruncateAt.END
        vue.includeFontPadding = false
        vue.minHeight = hauteur
        if (enHaut) vue.height = hauteur
        val fixe = BubbleLook.width(b)
        if (fixe != null) {
            // Largeur fixe (issue #222) : la même quelle que soit la valeur, texte coupé par « … ».
            vue.minWidth = (fixe * densite).roundToInt()
            vue.maxWidth = vue.minWidth
        } else {
            vue.minWidth = if (enHaut) (hauteur * 1.6f).roundToInt() else (FloatingButtons.minWidthDp(b.size) * densite).roundToInt()
            vue.maxWidth = (LARGEUR_MAX_DP * densite).roundToInt()
        }
        val marge = if (enHaut) (10 * densite).roundToInt() else (hauteur * 0.35f).roundToInt()
        val vertical = if (enHaut) 0 else (6 * densite).roundToInt()
        vue.setPadding(marge, vertical, marge, vertical)
        // Icône (2026-11-17) : bulle-icône, ou information « icône + valeur » (issue #236). Une
        // bulle-icône a une icône plus grande que le texte ; sans icône (appli disparue), son titre.
        val trouvee = com.mg4.control.ui.BubbleIcons.forBubble(vue.context, b)
        val icone = trouvee?.drawable
        val bulleIcone = BubbleIcon.isIcon(b) && icone != null
        icone?.let { d ->
            val cote = if (bulleIcone) (hauteur * if (enHaut) 0.7f else 0.55f).roundToInt()
                else (FloatingButtons.textFor(b) * vue.resources.displayMetrics.scaledDensity * 1.15f).roundToInt()
            d.setBounds(0, 0, cote, cote)
        }
        if (bulleIcone && !BubbleIcon.showsTitle(b)) vue.text = ""
        teinteIcone[vue] = trouvee?.tint ?: true
        // À gauche en absolu (2026-11-17) : une icône « relative » n'est résolue qu'une fois la vue
        // posée, et la mesure faite avant (placement de la bulle) l'ignorait.
        vue.setCompoundDrawables(icone, null, null, null)
        vue.compoundDrawablePadding = if (vue.text.isNullOrEmpty()) 0 else (6 * densite).roundToInt()
        // Android colle une icône posée à gauche contre la marge, même quand le texte est centré :
        // pour une bulle-icône, les marges sont calculées pour centrer l'ensemble icône + titre.
        if (bulleIcone && icone != null) {
            val texteL = if (vue.text.isNullOrEmpty()) 0 else vue.paint.measureText(vue.text.toString()).roundToInt()
            val contenu = icone.bounds.width() + vue.compoundDrawablePadding + texteL
            val largeur = maxOf(vue.minWidth, contenu + 2 * marge).coerceAtMost(maxOf(vue.maxWidth, contenu))
            val cote = ((largeur - contenu) / 2).coerceAtLeast(0)
            vue.setPadding(cote, vertical, cote, vertical)
        }
        habiller(vue, b, deplacement, etat)
        vue.scaleX = if (deplacement) 1.1f else 1f
        vue.scaleY = vue.scaleX
    }

    /** Icône d'appli posée sur une vue (pas de teinte) ; les vues disparues s'effacent seules. */
    private val teinteIcone = java.util.WeakHashMap<TextView, Boolean>()

    // ── Bulles d'information (issue #236, 2026-11-10) ───────────────────────────

    /** Mots des automatisations (noms des valeurs, unités, modes…), refaits à chaque pose. */
    @Volatile private var mots: com.mg4.control.ui.AndroidRuleWords? = null

    /** Libellé d'une bulle d'information : son titre saisi, sinon le nom de la valeur. */
    private fun libelleInfo(ctx: Context, b: FloatingButton): String =
        b.customTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: com.mg4.control.ui.widget.ClusterBlocks.nom(ctx, b.info, mots ?: com.mg4.control.ui.AndroidRuleWords(ctx))

    /**
     * Texte d'une bulle d'information pour la valeur [valeur] : la valeur seule, ou le libellé en
     * petit au-dessus (sur une ligne « libellé valeur » dans la barre du haut, faute de hauteur).
     */
    fun texteInfo(ctx: Context, b: FloatingButton, valeur: String): CharSequence {
        if (BubbleInfo.style(b) != BubbleInfo.STYLE_LABEL) return valeur
        val libelle = libelleInfo(ctx, b)
        val sep = if (FloatingButtons.inTopBar(b)) " " else "\n"
        return android.text.SpannableStringBuilder(libelle).apply {
            setSpan(android.text.style.RelativeSizeSpan(0.62f), 0, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append(sep).append(valeur)
        }
    }

    /** Valeur lue d'une information (fil mg4-float) ; le texte et l'état oui / non. */
    private fun lireInfo(ctx: Context, b: FloatingButton): Pair<String, Boolean?> {
        val cle = b.info
        val m = mots ?: com.mg4.control.ui.AndroidRuleWords(ctx).also { mots = it }
        val periode = com.mg4.control.model.TripPeriod.of(b.period)
        // Compteurs de trajet (2026-11-22) : comme une case de l'écran conducteur, sur la période choisie.
        if (cle in com.mg4.control.model.ClusterInfo.TRIP_KEYS) {
            val bloc = com.mg4.control.model.ClusterBlock(cle, unit = b.unit, net = b.net)
            val v = com.mg4.control.model.ClusterInfo.tripValue(bloc, TripMeter.trip(periode, null),
                com.mg4.control.util.DistanceSetting.unit(ctx), ctx.resources.configuration.locales[0],
                com.mg4.control.stats.TripCostPrice.get(ctx))
                ?: return BubbleInfo.UNKNOWN to null
            val unite = com.mg4.control.ui.widget.ClusterBlocks.unite(ctx, v.second)
            return (if (unite.isNullOrEmpty() || v.first == BubbleInfo.UNKNOWN) v.first else "${v.first} $unite") to null
        }
        // Consommation en direct (2026-12-14) : le calcul de la jauge de l’écran conducteur ; des kW sous 5 km/h (2026-12-20).
        if (cle == com.mg4.control.model.ClusterInfo.LIVE_CONSUMPTION) {
            val kw = puissanceDirecte.add(runCatching { com.mg4.control.hardware.EnergyReader.dischargeKw() }.getOrNull(),
                android.os.SystemClock.elapsedRealtime())
            val kmh = runCatching { com.mg4.control.hardware.MG4Hardware.getVehicleSpeedKmh() }.getOrNull()?.takeIf { it in 0f..300f }
            val (texte, unite) = com.mg4.control.model.ClusterInfo.liveConsumption(
                com.mg4.control.model.ClusterBlock(cle, unit = b.unit), kw, kmh,
                com.mg4.control.util.DistanceSetting.unit(ctx), ctx.resources.configuration.locales[0])
            return (if (unite == null) texte else "$texte $unite") to null
        }
        if (cle == BubbleInfo.TIME) {
            val maintenant = System.currentTimeMillis()
            // Horloge d'usine au réveil (~2019) : pas d'heure plutôt qu'une heure fausse.
            if (!com.mg4.control.model.StatsTracker.clockPlausible(maintenant)) return BubbleInfo.UNKNOWN to null
            // Décalage de l'heure affichée (issue #311) : l'information seulement, jamais l'horloge.
            return android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(
                com.mg4.control.util.ClockOffsetSetting.shown(ctx, maintenant))) to null
        }
        val s = BubbleInfo.signal(cle) ?: return BubbleInfo.UNKNOWN to null
        val lu = if (s == RuleSignal.DRIVE_MINUTES && periode != com.mg4.control.model.TripPeriod.READY)
            TripMeter.totals(periode).minutes else com.mg4.control.automation.CustomRules.readSignal(ctx, s)
        // Temps depuis READY : en chronomètre, ou en minutes sans les secondes (issue #329).
        BubbleInfo.duration(s, lu, b.seconds)?.let { (texte, unite) -> return (if (unite == null) texte else "$texte $unite") to null }
        // Pression des pneus : dans l'unité choisie (bar, PSI, kPa).
        BubbleInfo.pressure(s, lu, com.mg4.control.util.TyreUnitSetting.unit(ctx), ctx.resources.configuration.locales[0])
            ?.let { (texte, unite) -> return "$texte $unite" to null }
        // Sièges chauffants : Arrêt / Faible / Moyen / Fort plutôt que 0–3 (2026-11-24).
        BubbleInfo.seatLevel(s, lu)?.let { n -> m.seatLevel(n)?.let { return it to BubbleInfo.toggleState(lu) } }
        // Vitesse et autonomie dans l'unité générale ; en Auto, relue dans la voiture (ce fil, binder).
        val converti = BubbleInfo.inDistanceUnit(s, lu, com.mg4.control.util.DistanceSetting.unitReading(ctx))
        val v = converti?.first ?: lu
        val unite = converti?.second ?: m.unit(s).ifEmpty { BubbleInfo.extraUnit(s) }
        return BubbleInfo.format(v, unite, ctx.getString(R.string.common_on), ctx.getString(R.string.common_off),
            { m.value(s, it) }, decimal = BubbleInfo.oneDecimal(s)) to BubbleInfo.toggleState(v)
    }

    /** Puissance lissée de la « Consommation en direct » (fil mg4-float seulement). */
    private val puissanceDirecte = com.mg4.control.model.LivePower()

    /** Tour de relecture des informations ; 0 = aucune. */
    @Volatile private var infoTour = 0
    /** Bulles d'information posées (id, clé), pour le fil de lecture. */
    @Volatile private var infosPosees: List<Pair<String, FloatingButton>> = emptyList()

    /** Fil mg4-float : chaque seconde ce qui bouge vite ([BubbleInfo.fast]), toutes les 5 s le reste. */
    private fun lireInfos(tour: Int, tic: Int) {
        if (infoTour != tour) return
        val ctx = app
        if (ctx != null && !marcheArriere) {
            val lus = infosPosees.filter { (_, b) -> tic % BubbleInfo.SLOW_EVERY == 0 || BubbleInfo.fast(b.info) }
                .map { (id, b) -> lireInfo(ctx, b).let { (texte, etat) -> Triple(id, texte, etat) } }
            if (lus.isNotEmpty()) main.post { lus.forEach { (id, texte, etat) -> bulles[id]?.let { majInfo(it, texte, etat) } } }
        }
        lecteur.postDelayed({ lireInfos(tour, tic + 1) }, BubbleInfo.TICK_MS)
    }

    /** Nouvelle valeur : le texte (sauf pendant un déplacement ou une valeur affichée), et la couleur d'un oui / non. */
    private fun majInfo(bulle: Bulle, valeur: String, etat: Boolean?) {
        val texte = texteInfo(bulle.vue.context, bulle.bouton, valeur)
        if (bulle.infoTexte?.toString() != texte.toString()) {
            bulle.infoTexte = texte
            if (!bulle.enDeplacement && bulle.eclair == null) bulle.vue.text = texte
        }
        teinter(bulle, etat)
    }

    /**
     * Fond, bordure et couleur du texte selon l'apparence de la bulle ([BubbleLook], issue #230) :
     * bascule activée = pleine, coupée = fond effacé ; presque sans fond, le texte prend un contour.
     */
    private fun habiller(vue: TextView, b: FloatingButton, deplacement: Boolean, etat: Boolean?) {
        val densite = vue.resources.displayMetrics.density
        val hauteur = (FloatingButtons.heightDp(b.size) * densite).roundToInt()
        val p = BubbleLook.paint(b, FloatingButtonSettings.colorOf(vue.context, b), etat, deplacement)
        vue.setTextColor(p.text)
        // Icône : un symbole prend la couleur du texte ; l'icône d'une appli garde ses couleurs.
        if (teinteIcone[vue] != false) vue.compoundDrawables[0]?.setTint(p.text)
        if (p.halo) vue.setShadowLayer(3 * densite, 0f, 0f, CONTOUR_TEXTE) else vue.setShadowLayer(0f, 0f, 0f, 0)
        vue.background = GradientDrawable().apply {
            cornerRadius = hauteur / 2f
            setColor(p.background)
            if (p.border != null) setStroke((2 * densite).roundToInt(), p.border)
        }
    }

    /**
     * Atténuation au repos (issue #230) : la bulle redevient nette, et repasse à [BubbleLook.DIM_ALPHA]
     * après [BubbleLook.DIM_AFTER_MS] sans toucher si elle est réglée ainsi. Le toucher qui la réveille
     * lance aussi son action (choix du 2026-11-09).
     */
    private fun reveiller(bulle: Flottante) {
        bulle.attenuer?.let(main::removeCallbacks)
        bulle.attenuer = null
        bulle.vue.alpha = 1f
        if (!BubbleLook.dims(bulle.allure)) return
        val r = Runnable {
            bulle.attenuer = null
            if (!bulle.enDeplacement) bulle.vue.animate().alpha(BubbleLook.DIM_ALPHA).setDuration(ATTENUATION_MS).start()
        }
        bulle.attenuer = r
        main.postDelayed(r, BubbleLook.DIM_AFTER_MS)
    }

    private fun appliquerVisibilite() {
        flottantes().forEach { it.vue.visibility = if (marcheArriere || appliMasquante) View.GONE else View.VISIBLE }
    }

    /**
     * Application au premier plan relue chaque seconde (fil mg4-float), tant qu'elle compte
     * ([surveillerApplis]) : masquage (issue #261) et place (issue #328) suivent sur le fil principal.
     */
    private fun lirePremierPlan(ctx: Context, tour: Int, choisies: Set<String>) {
        if (appliTour != tour) return
        val devant = premierPlan(ctx)
        val taille = fenetres?.let(::ecran)
        if (devant != dernierPremierPlan || taille != derniereTaille) {
            dernierPremierPlan = devant
            derniereTaille = taille
            val masquer = BubbleHideApps.masquer(true, choisies, devant)
            main.post {
                if (appliTour == tour && appliMasquante != masquer) {
                    appliMasquante = masquer
                    AppLogger.i(TAG, if (masquer) "$devant au premier plan → boutons masqués" else "boutons réaffichés ($devant au premier plan)")
                    appliquerVisibilite()
                }
                // Illisible : chacun reste où il est.
                if (appliTour == tour && devant != null) { appliDevant = devant; replacer() }
            }
        }
        lecteur.postDelayed({ lirePremierPlan(ctx, tour, choisies) }, BubbleHideApps.SONDE_MS)
    }

    /** Rapport relu tant que des bulles sont posées et l'option cochée (fil mg4-float). */
    private fun lireRapport(tour: Int) {
        run {
            if (rapportTour != tour) return
            val g = MG4Hardware.readGearRaw()
            if (g != null && g != dernierRapport) {
                dernierRapport = g
                val arriere = g == FloatingButtons.GEAR_REVERSE
                AppLogger.i(TAG, "rapport $g" + if (arriere) " (marche arrière) → boutons masqués" else "")
                main.post {
                    if (marcheArriere != arriere) {
                        marcheArriere = arriere
                        appliquerVisibilite()
                    }
                }
            }
            lecteur.postDelayed({ lireRapport(tour) }, RAPPORT_MS)
        }
    }
}
