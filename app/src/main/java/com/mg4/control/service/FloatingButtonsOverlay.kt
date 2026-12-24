package com.mg4.control.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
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
import com.mg4.control.model.ShowApps
import com.mg4.control.model.ShowIn
import com.mg4.control.shortcut.ShortcutAction
import com.mg4.control.model.CustomKind
import com.mg4.control.model.CustomShortcuts
import com.mg4.control.util.CustomShortcutSettings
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
 * L'origine de la fenêtre est commune à tout ce qui est dans la barre ([origineBarre]).
 *
 * Barres et place par application (issue #328, 2026-12-22) : une barre ([FloatingBarView]) est une
 * seule fenêtre à plusieurs icônes ; un toucher entre deux icônes ne lance rien, un appui long
 * n'importe où la déplace. Au lâcher, la place d'une bulle ou d'une barre est retenue pour
 * l'application au premier plan ([FloatingPlaces]) ; celle-ci n'est surveillée que si une place en
 * dépend.
 *
 * Placement libre (2026-12-22, sa demande) : plus d'option « Emplacement », c'est l'endroit où on
 * lâche qui décide. Une bulle lâchée sur la barre noire en prend la hauteur et la rend en sortant ;
 * une barre flottante passe par-dessus sans changer de taille. Le type d'une fenêtre ne change pas :
 * pendant le glissé, un double ([Glisse]) au-dessus de la barre noire remplace la fenêtre d'origine,
 * reposée au lâcher dans la bonne couche. Le menu de gauche, lui, reste au-dessus des bulles.
 *
 * D'une place à l'autre (2026-12-24, issue #328) : ce qui change de place s'efface, puis reparaît
 * directement à la nouvelle, une fois l'écran établi ([etablir]) — jamais un saut sous les yeux. Un
 * raccourci qui change d'écran efface dès l'appui ([avantChangement]) et fait guetter l'application, au
 * lieu d'attendre la relecture de chaque seconde.
 */
object FloatingButtonsOverlay {

    const val TAG = "MG4_FLOAT"

    private const val APPUI_LONG_MS = 500L
    private const val RAPPORT_MS = 700L
    /** Relevés du diagnostic après un changement d'écran ([suivreReleves]). */
    private val RELEVES_MS = longArrayOf(400L, 1_500L)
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

    /** Passage d'une place à l'autre : disparition et retour. */
    private const val EFFACE_MS = 120L
    private const val REVIENT_MS = 180L
    /** Relecture de l'écran et de l'application pendant ce passage. */
    private const val PAS_MS = 100L
    /** Écran établi : le menu et la barre noire n'ont plus changé depuis… ; attente au plus. */
    private const val ETABLI_MS = 400L
    private const val ETABLI_MAX_MS = 1_000L
    /** Après un raccourci qui change d'écran : au-delà, rien ne s'est ouvert. */
    private const val OUVERTURE_MAX_MS = 2_000L

    private val main = Handler(Looper.getMainLooper())
    private val lecteur: Handler by lazy { Handler(HandlerThread("mg4-float").also { it.start() }.looper) }

    @Volatile private var app: Context? = null
    private var fenetres: WindowManager? = null
    private val bulles = LinkedHashMap<String, Bulle>()
    private val barres = LinkedHashMap<String, Barre>()
    @Volatile private var marcheArriere = false
    /** Tour de surveillance de l'application au premier plan ; 0 = aucune. */
    @Volatile private var appliTour = 0
    private var numeroTour = 0
    /** Dernier écran disponible mesuré ([zone]), pour poser au bon endroit avant toute mesure. */
    private var derniereZone: Point? = null
    /** Application au premier plan, pour la place des bulles et des barres (fil principal). */
    private var appliDevant: String? = null
    /**
     * La page de réglage, prévenue quand une place vient d'être retenue ; `null` = pas à l'écran. Tant
     * qu'elle y est, tout s'affiche dans MG4Control, pour pouvoir le placer.
     */
    var surPlace: (() -> Unit)? = null
        set(v) { field = v; main.post { appliquerVisibilite() } }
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
        abstract val id: String
        /** Pour le journal. */
        abstract val nom: String
        /** Les réglages d'apparence ([BubbleLook]). */
        abstract val allure: FloatingButton
        /** Dernière place utilisée. */
        abstract val derniere: FloatingPlace
        abstract val places: Map<String, FloatingPlace>?
        /** Applications où elle s'affiche ; `null` = partout. */
        abstract val showIn: ShowIn?
        var enDeplacement = false
        /** Atténuation au repos à venir, ou `null` ([reveiller]). */
        var attenuer: Runnable? = null
        /** Place appliquée, et la taille d'écran du moment. */
        var place = FloatingPlace(0f, 0f)
        var taille: Point? = null
        /** Au-dessus de la barre du haut : bord gauche de la fenêtre sur l'écran réel (le rail affiché). */
        var decalage = 0
        /** Change de place : s'efface, puis [partie] (plus de fenêtre à l'écran) jusqu'à [revenir]. */
        var effacee = false
        var partie = false
    }

    private class Barre(override val vue: FloatingBarView, params: WindowManager.LayoutParams, var barre: FloatingBar) : Flottante(params) {
        override val id get() = barre.id
        override val nom get() = "barre de ${barre.items.orEmpty().size} élément(s)"
        override val allure get() = FloatingBars.look(barre)
        override val derniere get() = FloatingPlaces.last(barre)
        override val places get() = barre.places
        override val showIn get() = barre.showIn
    }

    private class Bulle(override val vue: TextView, params: WindowManager.LayoutParams, var bouton: FloatingButton) : Flottante(params) {
        override val id get() = bouton.id
        override val nom get() = "« ${vue.text} »"
        override val allure get() = bouton
        override val derniere get() = FloatingPlaces.last(bouton)
        override val places get() = bouton.places
        override val showIn get() = bouton.showIn
        /** La bulle telle qu'elle est posée : à la hauteur de la barre du haut si elle y est. */
        val montre get() = FloatingPlaces.at(bouton, place)
        /** Bascule : état lu, `null` tant qu'il est inconnu (ou pour une autre action). */
        var etat: Boolean? = null
        /** Fin de l'affichage d'une valeur en cours, ou `null`. */
        var eclair: Runnable? = null
        /** Bulle d'information : la dernière valeur lue, ou `null`. */
        var infoValeur: String? = null
    }

    /** Relecture de l'origine des fenêtres de la barre du haut (rail affiché ou caché). */
    private const val RECALAGE_MS = 500L
    private val recalage = object : Runnable {
        override fun run() {
            if (flottantes().none { dansLaBarre(it) }) return
            recalerBarre()
            main.postDelayed(this, RECALAGE_MS)
        }
    }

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
            retirerTemoin()
            appliTour = 0
            rapportTour = 0
            etatTour = 0
            infoTour = 0
            bascules = emptyList()
            infosPosees = emptyList()
            return
        }
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        fenetres = wm
        poserTemoin(ctx, wm)
        // Lue tout de suite si une place ou l'affichage en dépend : juste du premier coup.
        if (boutons.any { !it.places.isNullOrEmpty() || it.showIn != null } || nouvellesBarres.any { !it.places.isNullOrEmpty() || it.showIn != null })
            premierPlan(ctx)?.let { appliDevant = it }
        boutons.forEach { poser(ctx, wm, it) }
        nouvellesBarres.forEach { poserBarre(ctx, wm, it) }
        lancerRecalage()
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
        infosPosees = (boutons + nouvellesBarres.flatMap { it.items.orEmpty() }).filter { BubbleInfo.isInfo(it) }.map { it.id to it }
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
        texte(bulle.vue.context, bulle.montre, bulle.infoValeur)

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
            relireInfo(ctx, bulle.bouton)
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

    /** Information relue deux fois après un appui : son action a pu la changer. */
    private fun relireInfo(ctx: Context, b: FloatingButton) = listOf(FloatingButtonStyle.READBACK_MS, VALEUR_RELUE_MS).forEach { delai ->
        lecteur.postDelayed({
            val (texte, etat) = lireInfo(ctx, b)
            main.post { montrerInfo(b.id, texte, etat) }
        }, delai)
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
            peindre(vue, bulle.montre, titre(bulle), deplacement = false, etat = bulle.etat)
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
        // Un déplacement en cours : son double ne doit pas rester à l'écran.
        glisse?.let { g -> if (g.double) runCatching { wm?.removeViewImmediate(g.vue) } }
        glisse = null
        bulles.clear()
        barres.clear()
        attenteTour = 0
        main.removeCallbacks(etablissement)
        main.removeCallbacks(recalage)
    }

    /** Taille de l'écran disponible pour les fenêtres (sans la barre d'état ni le rail). */
    @Suppress("DEPRECATION")
    private fun ecran(wm: WindowManager): Point = Point().also { wm.defaultDisplay.getSize(it) }

    /** Ce qu'Android laisse à la fenêtre d'une vue posée, barres du système retirées (remplacé en test). */
    internal var lireCadre: (View) -> Rect = { v ->
        Rect().also { r ->
            v.getWindowVisibleDisplayFrame(r)
            // Coin de la fenêtre, posée en (0, 0) : la même origine, lue autrement.
            val coin = IntArray(2).also { v.getLocationOnScreen(it) }
            r.left = maxOf(r.left, coin[0])
            r.top = maxOf(r.top, coin[1])
        }
    }

    /**
     * Fenêtre témoin d'un pixel, invisible et sans toucher, posée en (0, 0) dans la couche des bulles :
     * ce qu'Android lui laisse dit si le menu et la barre noire sont affichés, même quand toutes les
     * bulles sont au-dessus de la barre.
     */
    private var temoin: View? = null

    private fun poserTemoin(ctx: Context, wm: WindowManager) {
        if (temoin != null) return
        val v = View(ctx)
        val params = WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "MG4Control repère"
        }
        runCatching { wm.addView(v, params) }.onSuccess { temoin = v }
            .onFailure { AppLogger.w(TAG, "repère non posé : ${it.javaClass.simpleName} ${it.message}") }
    }

    private fun retirerTemoin() {
        temoin?.let { v -> runCatching { fenetres?.removeViewImmediate(v) } }
        temoin = null
    }

    /**
     * Ce que laissent les barres du système EN CE MOMENT, en px de l'écran réel : le haut est le bas de
     * la barre noire, 0 si l'application à l'écran la masque. Sans mesure : tout est affiché.
     */
    private fun cadre(ctx: Context, wm: WindowManager): Rect {
        temoin?.takeIf { it.isAttachedToWindow }?.let { return lireCadre(it) }
        val reel = ecranReel(wm)
        return Rect((reel.x - ecran(wm).x).coerceAtLeast(0), ProjectionHvacZone.barreSysteme(ctx), reel.x, reel.y)
    }

    /**
     * Écran où une bulle ou une barre peut aller EN CE MOMENT (2026-12-22) : [ecran], élargi du menu
     * quand l'application à l'écran le masque ([temoin]) ; à défaut, la dernière mesure. Fil principal.
     */
    private fun zone(wm: WindowManager): Point {
        val taille = ecran(wm)
        val vue = temoin?.takeIf { it.isAttachedToWindow } ?: return derniereZone ?: taille
        val cadre = lireCadre(vue)
        val reel = ecranReel(wm).x
        val lue = Point(FloatingButtons.usableWidth(cadre.width(), taille.x, reel), taille.y)
        if (lue != derniereZone) {
            derniereZone = lue
            AppLogger.i(TAG, "place disponible pour les bulles : ${lue.x} px (annoncée ${taille.x}, écran $reel, mesurée ${cadre.toShortString()})")
        }
        return lue
    }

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
        // Celles masquées dans l'application à l'écran ne gênent personne.
        bulles.values.filter { it.bouton.id != sauf && dansLaBarre(it) && it.vue.visibility == View.VISIBLE }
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
     * Où commencent les fenêtres au-dessus de la barre noire : au bord de l'écran, ou après le rail
     * quand il est affiché. Lu sur la fenêtre [temoin], jamais cachée (2026-12-22) : mesuré avant sur
     * l'une des bulles, il restait faux quand elle était cachée dans l'application à l'écran — sa
     * position n'est plus tenue à jour. Ni 0 ni la largeur du rail : lecture écartée, `null`.
     */
    private fun origineBarre(ctx: Context, wm: WindowManager): Int? {
        val rail = (ecranReel(wm).x - ecran(wm).x).coerceAtLeast(0)
        val lue = cadre(ctx, wm).left
        if (FloatingButtons.plausibleTopOffset(lue, rail)) return lue
        if (lue != mesureIgnoree) {
            mesureIgnoree = lue
            AppLogger.w(TAG, "barre du haut : origine lue $lue px, ni 0 ni le menu ($rail px) — ignorée")
        }
        return null
    }

    /**
     * Rail apparu ou disparu : tout ce qui est au-dessus de la barre noire retourne à sa place
     * enregistrée sur l'écran réel, caché ou non. Rien pendant un déplacement.
     */
    private fun recalerBarre() {
        val wm = fenetres ?: return
        val ctx = app ?: return
        val enHaut = flottantes().filter { dansLaBarre(it) }
        if (enHaut.isEmpty() || enHaut.any { it.enDeplacement }) return
        val origine = origineBarre(ctx, wm) ?: return
        if (enHaut.all { it.decalage == origine }) return
        val largeurEcran = ecranReel(wm).x
        enHaut.forEach { f ->
            f.decalage = origine
            val (l, _) = taille(f.vue)
            val x = placeExacte(f.place.x, l, largeurEcran, origine)
            if (x == f.params.x) return@forEach
            f.params.x = x
            runCatching { wm.updateViewLayout(f.vue, f.params) }
        }
        AppLogger.i(TAG, "barre du haut recalée : fenêtres à $origine px du bord de l'écran " +
            "(rail ${if (origine > 0) "affiché" else "caché"}), ${enHaut.size} élément(s) remis à leur place")
    }

    /**
     * Taille d'une bulle ou d'une barre, en px. Cachée, elle est mesurée ici : Android donne une taille
     * NULLE à une fenêtre créée cachée, jusqu'à son premier affichage (relevé dans la voiture le
     * 2026-12-22). Sa place était calculée avec, et elle apparaissait décalée de la moitié de sa taille.
     */
    private fun taille(vue: View): Pair<Int, Int> {
        if (vue.visibility == View.VISIBLE && vue.width > 0) return vue.width to vue.height
        vue.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        return vue.measuredWidth to vue.measuredHeight
    }

    /** `params.x` d'une bulle de la barre de [largeur] px dont le centre enregistré est [cx] (proportion). */
    private fun placeExacte(cx: Float, largeur: Int, largeurEcran: Int, decalage: Int): Int =
        (FloatingButtons.topBarExact(cx * largeurEcran - largeur / 2f, largeur.toFloat(), largeurEcran.toFloat()) - decalage).roundToInt()

    private fun lancerRecalage() {
        main.removeCallbacks(recalage)
        if (flottantes().any { dansLaBarre(it) }) main.postDelayed(recalage, RECALAGE_MS)
    }

    /** Texte d'une bulle : son titre, ou pour une information sa [valeur] (`null` = pas encore lue). */
    private fun texte(ctx: Context, b: FloatingButton, valeur: String?): CharSequence =
        if (BubbleInfo.isInfo(b)) texteInfo(ctx, b, valeur ?: BubbleInfo.UNKNOWN) else FloatingButtons.title(b, b.actionLabel)

    /** Pose la bulle [b] à sa place du moment ; [avant] : celle qu'elle remplace, dont elle garde l'état. */
    private fun poser(ctx: Context, wm: WindowManager, b: FloatingButton, avant: Bulle? = null) {
        val place = FloatingPlaces.of(FloatingPlaces.last(b), b.places, appliDevant)
        val montre = FloatingPlaces.at(b, place)
        val vue = TextView(ctx)
        peindre(vue, montre, texte(ctx, montre, avant?.infoValeur), deplacement = false, etat = avant?.etat)
        val bulle = poserVue(ctx, wm, vue, place, b.places, "MG4Control bouton flottant") { params ->
            Bulle(vue, params, b).also { it.etat = avant?.etat; it.infoValeur = avant?.infoValeur; suivreEffacement(it, avant) }
        } as Bulle? ?: return
        bulles[b.id] = bulle
        // Seule une bulle neuve enregistre sa place à la pose (avant le 2026-11-21, toute place
        // poussée par une voisine remplaçait celle choisie : les décalages s'accumulaient).
        if (place.top == true && place.x < 0f && dansLaBarre(bulle)) {
            val x = (bulle.params.x + bulle.decalage + vue.measuredWidth / 2f) / ecranReel(wm).x.coerceAtLeast(1)
            bulle.place = place.copy(x = x.coerceIn(0f, 1f))
            bulle.bouton = FloatingPlaces.at(b, bulle.place)
            FloatingButtonSettings.update(ctx, bulle.bouton)
        }
    }

    private fun poserBarre(ctx: Context, wm: WindowManager, b: FloatingBar, avant: Barre? = null) {
        val place = FloatingPlaces.of(FloatingPlaces.last(b), b.places, appliDevant)
        val vue = FloatingBarView(ctx, b)
        avant?.let { vue.copierEtats(it.vue) }
        val barre = poserVue(ctx, wm, vue, place, b.places, "MG4Control barre flottante") { params -> Barre(vue, params, b).also { suivreEffacement(it, avant) } } as Barre? ?: return
        barres[b.id] = barre
    }

    /**
     * Fenêtre de [vue] en [place] : au-dessus de la barre noire si la place y est, avec les deux types
     * essayés dans l'ordre ; refusés tous les deux, ou place sur l'écran : dans la couche des bulles.
     * `null` si rien n'a pu être posé.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun poserVue(ctx: Context, wm: WindowManager, vue: View, place: FloatingPlace, places: Map<String, FloatingPlace>?,
                         titre: String, faire: (WindowManager.LayoutParams) -> Flottante): Flottante? {
        vue.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        // Sans place retenue, celle d'avant la fonction : mesurée sur la taille annoncée.
        val taille = if (places.isNullOrEmpty()) ecran(wm) else zone(wm)
        fun essayer(params: WindowManager.LayoutParams, decalage: Int): Flottante? {
            val f = faire(params).also { it.place = place; it.taille = taille; it.decalage = decalage }
            vue.setOnTouchListener(toucher(ctx, f))
            vue.visibility = if (cachee(f)) View.GONE else View.VISIBLE
            return runCatching { wm.addView(vue, params) }
                .onFailure { AppLogger.w(TAG, "${f.nom} : fenêtre de type ${params.type} refusée, ${it.javaClass.simpleName} ${it.message}") }
                .map { reveiller(f); f }.getOrNull()
        }
        if (place.top == true) {
            // Illisible : supposée après le rail (launcher), et revue ensuite ([recalerBarre]).
            val decalage = origineBarre(ctx, wm) ?: (ecranReel(wm).x - ecran(wm).x).coerceAtLeast(0)
            for (type in TYPES_BARRE) {
                val params = fenetreHaute(type, "$titre (barre du haut)")
                val f = essayer(params.apply {
                    val (px, py) = placeEnHaut(ctx, wm, vue, vue.measuredWidth, vue.measuredHeight, place, decalage)
                    x = px
                    y = py
                }, decalage) ?: continue
                AppLogger.i(TAG, "${f.nom} posé sur la barre du haut (type $type, x=${params.x} px, fenêtre à $decalage px, " +
                    "barre ${ProjectionHvacZone.barreSysteme(ctx)} px)")
                return f
            }
        }
        return essayer(fenetre(vue, place, taille, titre), 0)
            ?: null.also { AppLogger.e(TAG, "$titre : non posé") }
    }

    /**
     * Position de fenêtre au-dessus de la barre noire : une bulle, centrée dans la hauteur de la barre, à
     * sa place exacte ou à la première libre ([FloatingButtons.TOP_AUTO]) ; une barre flottante, à la
     * sienne sur l'écran réel.
     */
    private fun placeEnHaut(ctx: Context, wm: WindowManager, vue: View, l: Int, h: Int, place: FloatingPlace, decalage: Int): Pair<Int, Int> {
        val reel = ecranReel(wm)
        val x = if (place.x < 0f) placeHaut(ctx, 0f, l, reel.x, decalage, null) else placeExacte(place.x, l, reel.x, decalage)
        val y = if (vue is FloatingBarView) (place.y * reel.y - h / 2f).roundToInt().coerceIn(0, (reel.y - h).coerceAtLeast(0))
            else ((ProjectionHvacZone.barreSysteme(ctx) - h) / 2).coerceAtLeast(0)
        return x to y
    }

    /** Fenêtre au-dessus de la barre noire, dans le repère de l'écran réel (au rail près). */
    private fun fenetreHaute(type: Int, titre: String) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        type,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        title = titre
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

    /** Une bulle ou une barre change de couche (barre noire ↔ écran) : nouvelle fenêtre, même état. */
    private fun reposer(ctx: Context, wm: WindowManager, f: Flottante) {
        f.attenuer?.let(main::removeCallbacks)
        when (f) {
            is Bulle -> {
                f.eclair?.let(main::removeCallbacks)
                poser(ctx, wm, f.bouton, f)
                if (bulles[f.id] === f) bulles.remove(f.id)
            }
            is Barre -> {
                poserBarre(ctx, wm, f.barre, f)
                if (barres[f.id] === f) barres.remove(f.id)
            }
        }
        runCatching { wm.removeViewImmediate(f.vue) }
        lancerRecalage()
    }

    // ── Toucher et déplacement ───────────────────────────────────────────────

    /**
     * Déplacement en cours. [vue] est ce qu'on voit bouger : la fenêtre elle-même, ou son [double]
     * au-dessus de la barre noire — sa propre fenêtre passerait dessous. [x], [y], [l], [h] : px de
     * l'écran réel.
     */
    private class Glisse(
        val f: Flottante, val vue: View, val params: WindowManager.LayoutParams, val cadre: Rect,
        /** Centre et haut au départ. */
        val centreX: Float, val haut: Float,
        /** Une bulle peut entrer dans la barre noire : affichée, ou la bulle y était déjà. */
        val peutEntrer: Boolean,
    ) {
        val double get() = vue !== f.vue
        val parDessus get() = params.type != WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        /** Origine de la fenêtre sur l'écran réel. */
        var origineX = 0
        var origineY = 0
        var enBarre = false
        var x = 0
        var y = 0
        var l = 0
        var h = 0
    }

    private var glisse: Glisse? = null

    /**
     * Appui court = le raccourci (d'une barre : celui de l'icône touchée au départ, rien entre deux) ;
     * appui long = déplacer ; glissé précoce = rien, le doigt passait sur la carte.
     */
    private fun toucher(ctx: Context, f: Flottante): View.OnTouchListener {
        val seuil = ViewConfiguration.get(ctx).scaledTouchSlop
        var departX = 0f
        var departY = 0f
        var annule = false
        var rang: Int? = null
        /** Ce qui s'enfonce sous le doigt : la bulle, ou l'icône d'une barre. */
        fun touchee(): View? = if (f is Barre) rang?.let { f.vue.getChildAt(it) } else f.vue
        val appuiLong = Runnable {
            val wm = fenetres ?: return@Runnable
            // Retirée entre-temps (profil, réglage) : son lâcher n'arrivera jamais.
            if (flottantes().none { it === f }) return@Runnable
            touchee()?.let { it.animate().cancel(); it.scaleX = 1f; it.scaleY = 1f }
            if (f is Bulle) { f.eclair?.let(main::removeCallbacks); f.eclair = null }
            f.vue.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            f.enDeplacement = true
            glisse = commencer(ctx, wm, f).also { suivre(ctx, wm, it, 0f, 0f) }
        }
        return View.OnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // En train de partir : ce qui ne se voit plus ne lance rien, lâcher compris (Android
                    // l'envoie à la fenêtre même si l'appui est refusé).
                    if (f.effacee) { annule = true; rang = null; return@OnTouchListener true }
                    departX = ev.rawX
                    departY = ev.rawY
                    annule = false
                    rang = (f as? Barre)?.vue?.rangEn(ev.x, ev.y)
                    // Atténuée au repos : nette dès le toucher, et l'action part quand même (issue #230).
                    nette(f)
                    touchee()?.animate()?.scaleX(ENFONCEE)?.scaleY(ENFONCEE)?.setDuration(ENFONCE_MS)?.start()
                    main.postDelayed(appuiLong, APPUI_LONG_MS)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - departX
                    val dy = ev.rawY - departY
                    val g = glisse?.takeIf { it.f === f }
                    if (g != null) fenetres?.let { suivre(ctx, it, g, dx, dy) }
                    else if (!annule && hypot(dx, dy) > seuil) {
                        annule = true
                        main.removeCallbacks(appuiLong)
                        touchee()?.let(::relacher)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(appuiLong)
                    val g = glisse?.takeIf { it.f === f }
                    if (g != null) fenetres?.let { lacher(ctx, it, g) }
                    else {
                        touchee()?.let(::relacher)
                        if (!annule && ev.actionMasked == MotionEvent.ACTION_UP) lancer(ctx, f, rang)
                        reveiller(f)
                    }
                }
            }
            true
        }
    }

    /** Appui court : une bulle d'information « au toucher : rien » (issue #236) ne fait rien. */
    private fun lancer(ctx: Context, f: Flottante, rang: Int?) {
        if (f is Bulle && BubbleInfo.tapRuns(f.bouton)) {
            halo(ctx, f, f.vue)
            avantChangement(ctx, f.bouton)
            declencher(ctx, f.bouton)
            apresAppui(ctx, f)
        } else if (f is Barre && rang != null) {
            val b = f.barre.items?.getOrNull(rang) ?: return
            // Une information ne fait rien au toucher, sauf raccourci choisi (2026-12-24).
            if (!BubbleInfo.tapRuns(b)) return
            halo(ctx, f, f.vue.getChildAt(rang))
            avantChangement(ctx, b)
            declencher(ctx, b)
            if (BubbleInfo.isInfo(b)) return relireInfo(ctx, b)
            action(b)?.takeIf { FloatingButtonStyle.kind(it) == FloatingKind.TOGGLE }?.let { relireBientot(b.id, it) }
        }
    }

    private fun commencer(ctx: Context, wm: WindowManager, f: Flottante): Glisse {
        val cadre = cadre(ctx, wm)
        val dessus = dansLaBarre(f)
        val gauche = if (dessus) f.decalage else cadre.left
        val haut = if (dessus) 0 else cadre.top
        // Barre noire affichée et fenêtre sous elle : un double, dans la couche du dessus, prend la suite.
        val copie = if (dessus || cadre.top <= 0) null else doubler(ctx, wm, f)
        val g = Glisse(f, copie?.first ?: f.vue, copie?.second ?: f.params, cadre,
            centreX = f.params.x + gauche + f.vue.width / 2f, haut = (f.params.y + haut).toFloat(),
            peutEntrer = f is Bulle && (dessus || copie != null))
        g.origineX = gauche
        g.origineY = if (g.parDessus) 0 else cadre.top
        g.enBarre = f is Bulle && dessus
        peindreGlisse(g, deplacement = true)
        if (g.double) f.vue.alpha = 0f
        return g
    }

    /** Copie de [f] au-dessus de la barre noire, qui ne prend aucun toucher ; `null` si refusée. */
    private fun doubler(ctx: Context, wm: WindowManager, f: Flottante): Pair<View, WindowManager.LayoutParams>? {
        val vue = if (f is Barre) FloatingBarView(ctx, f.barre).also { it.copierEtats(f.vue) } else TextView(ctx)
        for (type in TYPES_BARRE) {
            val params = fenetreHaute(type, "MG4Control déplacement").apply {
                flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                x = f.params.x
                y = f.params.y
            }
            if (runCatching { wm.addView(vue, params) }.isSuccess) return vue to params
        }
        return null
    }

    /** L'allure de ce qui bouge, selon qu'il est ou non dans la barre noire, et sa taille. */
    private fun peindreGlisse(g: Glisse, deplacement: Boolean) {
        val f = g.f
        if (f is Bulle) {
            val b = f.bouton.copy(topBar = if (g.enBarre) true else null)
            peindre(g.vue as TextView, b, texte(g.vue.context, b, f.infoValeur), deplacement, f.etat)
        } else (g.vue as FloatingBarView).enDeplacement = deplacement
        g.vue.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        g.l = g.vue.measuredWidth
        g.h = g.vue.measuredHeight
    }

    /** Suit le doigt, à ([dx], [dy]) px du départ, sans sortir de l'écran ni passer sur le menu. */
    private fun suivre(ctx: Context, wm: WindowManager, g: Glisse, dx: Float, dy: Float) {
        val barre = ProjectionHvacZone.barreSysteme(ctx)
        val dans = g.peutEntrer && FloatingButtons.inBarWhileMoving(g.haut + dy, barre, g.enBarre)
        if (dans != g.enBarre) {
            g.enBarre = dans
            peindreGlisse(g, deplacement = true)
        }
        val voulu = g.centreX + dx - g.l / 2f
        if (dans) {
            // Dans la barre, les autres bulles sont évitées, pour ne pas s'empiler.
            g.x = placeHaut(ctx, voulu, g.l, ecranReel(wm).x, 0, g.f.id)
            g.y = ((barre - g.h) / 2).coerceAtLeast(0)
        } else {
            val droite = g.cadre.left + zone(wm).x - g.l
            // Une bulle s'arrête sous la barre noire (elle y entre d'un coup) ; une barre passe dessus.
            val plafond = if (g.f is Barre && g.parDessus) 0 else g.cadre.top
            g.x = voulu.roundToInt().coerceIn(g.cadre.left, droite.coerceAtLeast(g.cadre.left))
            g.y = (g.haut + dy).roundToInt().coerceIn(plafond, (ecranReel(wm).y - g.h).coerceAtLeast(plafond))
        }
        g.params.x = g.x - g.origineX
        g.params.y = g.y - g.origineY
        runCatching { wm.updateViewLayout(g.vue, g.params) }
    }

    /** Lâchée : sa place est retenue, et sa fenêtre remise dans la bonne couche si elle en change. */
    private fun lacher(ctx: Context, wm: WindowManager, g: Glisse) {
        val f = g.f
        f.enDeplacement = false
        val taille = zone(wm)
        val dessus = g.enBarre || f is Barre && g.y < g.cadre.top
        val place = if (dessus) {
            val reel = ecranReel(wm)
            FloatingButtons.centre(g.x, g.y, g.l, g.h, reel.x, reel.y).let { (cx, cy) -> FloatingPlace(cx, cy, top = true) }
        } else FloatingButtons.centre(g.x - g.cadre.left, g.y - g.cadre.top, g.l, g.h, taille.x, taille.y)
            .let { (cx, cy) -> FloatingPlace(cx, cy) }
        enregistrerPlace(ctx, f, place, taille)
        if (dessus == dansLaBarre(f)) {
            glisse = null
            if (!g.double) peindreGlisse(g, deplacement = false)
            else {
                f.params.x = g.x - g.cadre.left
                f.params.y = g.y - g.cadre.top
                if (f is Barre) f.vue.enDeplacement = false
                else if (f is Bulle) peindre(f.vue, f.montre, titre(f), deplacement = false, etat = f.etat)
            }
            runCatching { wm.updateViewLayout(f.vue, f.params) }
            if (g.double) runCatching { wm.removeViewImmediate(g.vue) }
            reveiller(f)
        } else main.post {
            // Après ce toucher : sa fenêtre ne peut pas être retirée pendant qu'elle le traite.
            if (glisse !== g) return@post
            glisse = null
            reposer(ctx, wm, f)
            if (g.double) runCatching { wm.removeViewImmediate(g.vue) }
        }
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
     * Surveille l'application au premier plan si quelque chose en dépend : un bouton ou une barre qui
     * ne s'affiche pas partout ([ShowApps]), ou une place retenue — elle suit l'application et le menu, affiché ou
     * masqué. Sinon, aucune relecture.
     */
    private fun surveillerApplis(ctx: Context) {
        if (flottantes().any { !it.places.isNullOrEmpty() || it.showIn != null }) {
            val tour = ++numeroTour
            appliTour = tour
            lecteur.post { lirePremierPlan(ctx, tour) }
        } else {
            appliTour = 0
        }
    }

    /**
     * Chaque bulle et chaque barre à sa place dans l'application au premier plan. Une place retenue
     * est aussi recalculée si l'écran disponible a changé (menu affiché ou caché) entre-temps. Ce qui se
     * voit s'efface d'abord, et sera mis à sa place une fois parti.
     */
    private fun replacer() {
        val wm = fenetres ?: return
        val ctx = app ?: return
        if (flottantes().all { it.places.isNullOrEmpty() }) return
        val taille = zone(wm)
        flottantes().forEach { f ->
            if (f.enDeplacement || glisse?.f === f || f.places.isNullOrEmpty()) return@forEach
            val place = FloatingPlaces.of(f.derniere, f.places, appliDevant)
            if (place == f.place && f.taille == taille) return@forEach
            val visible = f.vue.visibility == View.VISIBLE
            if ((place.top == true) != (f.place.top == true)) {
                if (visible) effacer(f) else reposer(ctx, wm, f)
                return@forEach
            }
            val (l, h) = taille(f.vue)
            val (x, y) = if (dansLaBarre(f)) placeEnHaut(ctx, wm, f.vue, l, h, place, f.decalage)
                else FloatingButtons.topLeft(place.x, place.y, l, h, taille.x, taille.y)
            val bouge = x != f.params.x || y != f.params.y
            if (bouge && visible) return@forEach effacer(f)
            f.place = place
            f.taille = taille
            if (!bouge) return@forEach
            f.params.x = x
            f.params.y = y
            runCatching { wm.updateViewLayout(f.vue, f.params) }
        }
    }

    // ── D'une place à l'autre ────────────────────────────────────────────────

    /** Guet de l'application qu'ouvre un raccourci ; 0 = aucun. */
    @Volatile private var attenteTour = 0
    /** Le menu et la barre noire tels qu'ils sont dans chaque application, une fois l'écran établi. */
    private val cadres = HashMap<String, Rect>()

    /** Ce raccourci ouvre une autre application, ou ramène à celle d'avant. */
    private fun changeEcran(ctx: Context, b: FloatingButton): Boolean = when (action(b)) {
        ShortcutAction.PROJECTION, ShortcutAction.OPEN_APP, ShortcutAction.OPEN_CUSTOM_APP, ShortcutAction.ANDROID_SETTINGS -> true
        ShortcutAction.CUSTOM -> CustomShortcutSettings.get(ctx, b.customId)?.let(CustomShortcuts::kindOf) in
            setOf(CustomKind.APP, CustomKind.APP_SHORTCUT, CustomKind.LINK)
        else -> false
    }

    /**
     * Appui sur un raccourci qui change d'écran : ce qui a une autre place ailleurs s'efface tout de
     * suite, et l'application est relue toutes les [PAS_MS] au lieu de chaque seconde. Rien ne s'ouvre :
     * tout revient.
     */
    private fun avantChangement(ctx: Context, b: FloatingButton) {
        if (!changeEcran(ctx, b)) return
        val mobiles = flottantes().filter { f -> !f.places.isNullOrEmpty() && (f.places.orEmpty().values + f.derniere).any { it != f.place } }
        if (mobiles.isEmpty()) return
        val depuis = premierPlan(ctx) ?: appliDevant
        mobiles.forEach(::effacer)
        val tour = ++numeroTour
        attenteTour = tour
        val limite = android.os.SystemClock.uptimeMillis() + OUVERTURE_MAX_MS
        lecteur.postDelayed({ guetter(ctx, tour, depuis, limite) }, PAS_MS)
    }

    /** Fil mg4-float. */
    private fun guetter(ctx: Context, tour: Int, depuis: String?, limite: Long) {
        if (attenteTour != tour) return
        val devant = premierPlan(ctx)
        val ouverte = devant != null && devant != depuis
        if (!ouverte && android.os.SystemClock.uptimeMillis() < limite) {
            lecteur.postDelayed({ guetter(ctx, tour, depuis, limite) }, PAS_MS)
            return
        }
        main.post {
            if (attenteTour != tour) return@post
            attenteTour = 0
            if (ouverte) applicationLue(devant!!) else etablir()
        }
    }

    private fun effacer(f: Flottante) {
        if (f.effacee || f.enDeplacement || glisse?.f === f) return
        f.effacee = true
        f.vue.animate().alpha(0f).setDuration(EFFACE_MS).start()
        main.postDelayed({ if (f.effacee) { f.partie = true; appliquerVisibilite() } }, EFFACE_MS)
    }

    /** Une fenêtre remplacée ([reposer]) : la nouvelle est aussi peu visible que l'ancienne. */
    private fun suivreEffacement(f: Flottante, avant: Flottante?) {
        f.effacee = avant?.effacee == true
        f.partie = avant?.partie == true
    }

    /** De retour, nette ou atténuée comme avant. */
    private fun revenir(f: Flottante) {
        f.effacee = false
        f.partie = false
        f.vue.animate().cancel()
        f.vue.scaleX = 1f
        f.vue.scaleY = 1f
        val nette = f.attenuer != null || !BubbleLook.dims(FloatingButtonSettings.styled(f.vue.context, f.allure))
        val alpha = if (nette) 1f else BubbleLook.DIM_ALPHA
        if (cachee(f)) { f.vue.alpha = alpha; return }
        f.vue.alpha = 0f
        f.vue.animate().alpha(alpha).setDuration(REVIENT_MS).start()
    }

    private var etablirDepuis = 0L
    private var cadreVu: Rect? = null
    private var cadreDepuis = 0L

    /** Attend que l'écran soit établi pour tout remettre en place ; relancé à chaque changement. */
    private fun etablir() {
        etablirDepuis = android.os.SystemClock.uptimeMillis()
        cadreVu = null
        main.removeCallbacks(etablissement)
        etablissement.run()
    }

    /**
     * Le menu de la voiture suit parfois l'application avec un peu de retard. Établi : le cadre déjà vu
     * dans cette application, ou pour une nouvelle, un cadre inchangé depuis [ETABLI_MS].
     */
    private val etablissement = object : Runnable {
        override fun run() {
            val ctx = app ?: return
            val wm = fenetres ?: return
            if (attenteTour != 0 || flottantes().none { it.effacee }) return
            val maintenant = android.os.SystemClock.uptimeMillis()
            val cadre = cadre(ctx, wm)
            if (cadre != cadreVu) { cadreVu = Rect(cadre); cadreDepuis = maintenant }
            val connu = cadres[appliDevant]
            val etabli = if (connu != null) cadre == connu else maintenant - cadreDepuis >= ETABLI_MS
            val duree = maintenant - etablirDepuis
            // Tout doit être parti avant de bouger.
            if (flottantes().any { it.effacee && !it.partie } || !etabli && duree < ETABLI_MAX_MS) {
                main.postDelayed(this, PAS_MS)
                return
            }
            appliDevant?.let { cadres[it] = Rect(cadre) }
            recalerBarre()
            replacer()
            val deRetour = flottantes().filter { it.partie }
            deRetour.forEach(::revenir)
            appliquerVisibilite()
            AppLogger.i(TAG, "${deRetour.size} élément(s) de retour à leur place dans $appliDevant, en $duree ms" + if (etabli) "" else " (écran encore changeant)")
            // Un autre élément vient de s'effacer à son tour.
            if (flottantes().any { it.effacee }) etablir()
        }
    }

    private fun relacher(vue: View) {
        vue.animate().scaleX(1f).scaleY(1f).setDuration(RELACHE_MS).start()
    }

    /** Halo autour de [vue], la bulle ou l'icône touchée d'une barre (l'enfoncement ne compte pas). */
    private fun halo(ctx: Context, f: Flottante, vue: View) {
        val wm = fenetres ?: return
        val x = f.params.x + if (vue === f.vue) 0 else vue.left
        val y = f.params.y + if (vue === f.vue) 0 else vue.top
        val couleur = FloatingButtonSettings.colorOf(ctx, f.allure)
        if (dansLaBarre(f)) {
            // Même couche et même repère que la bulle : sa fenêtre, de la fin du rail au bord droit,
            // barre comprise.
            val reel = ecranReel(wm)
            FloatingHalo.jouer(ctx, wm, x, y, vue.width, vue.height, Point(reel.x - f.decalage, reel.y), couleur,
                type = f.params.type, pleinEcran = true)
        } else FloatingHalo.jouer(ctx, wm, x, y, vue.width, vue.height, zone(wm), couleur)
    }

    /** Posée au-dessus de la barre noire du haut (et non repliée dessous, faute de type accepté). */
    private fun dansLaBarre(f: Flottante): Boolean = f.params.type != WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    /**
     * Place d'une bulle ou d'une barre lâchée : la dernière utilisée, et celle de l'application au
     * premier plan (issue #328) — relue ici, la surveillance pouvant avoir une seconde de retard.
     */
    private fun enregistrerPlace(ctx: Context, f: Flottante, place: FloatingPlace, taille: Point) {
        val appli = premierPlan(ctx) ?: appliDevant
        appliDevant = appli
        when (f) {
            is Bulle -> {
                f.bouton = FloatingPlaces.at(f.bouton, place).copy(places = FloatingPlaces.moved(f.places, appli, place))
                FloatingButtonSettings.update(ctx, f.bouton)
            }
            is Barre -> {
                f.barre = FloatingPlaces.at(f.barre, place).copy(places = FloatingPlaces.moved(f.places, appli, place))
                FloatingButtonSettings.updateBar(ctx, f.barre)
            }
        }
        f.place = place
        f.taille = taille
        AppLogger.i(TAG, "${f.nom} déplacé en (${"%.2f".format(java.util.Locale.US, place.x)}, ${"%.2f".format(java.util.Locale.US, place.y)})" +
            (if (place.top == true) ", sur la barre du haut" else "") + ", retenu pour $appli")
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

    /** Valeur lue d'une information (fil mg4-float) ; le texte ([InfoTexts]) et l'état oui / non. */
    private fun lireInfo(ctx: Context, b: FloatingButton): Pair<String, Boolean?> {
        val cle = b.info
        val periode = InfoTexts.period(b)
        // Compteurs de trajet (2026-11-22) : sur la période choisie.
        if (cle in com.mg4.control.model.ClusterInfo.TRIP_KEYS)
            return InfoTexts.trip(ctx, b, TripMeter.trip(periode, null), com.mg4.control.stats.TripCostPrice.get(ctx)) to null
        if (cle == com.mg4.control.model.ClusterInfo.LIVE_CONSUMPTION) {
            val kw = puissanceDirecte.add(runCatching { com.mg4.control.hardware.EnergyReader.dischargeKw() }.getOrNull(),
                android.os.SystemClock.elapsedRealtime())
            val kmh = runCatching { MG4Hardware.getVehicleSpeedKmh() }.getOrNull()?.takeIf { it in 0f..300f }
            return InfoTexts.live(ctx, b, kw, kmh) to null
        }
        if (cle == BubbleInfo.TIME) return InfoTexts.now(ctx) to null
        val s = BubbleInfo.signal(cle) ?: return BubbleInfo.UNKNOWN to null
        val lu = if (s == RuleSignal.DRIVE_MINUTES && periode != com.mg4.control.model.TripPeriod.READY)
            TripMeter.totals(periode).minutes else com.mg4.control.automation.CustomRules.readSignal(ctx, s)
        // Unité de distance : en Auto, relue dans la voiture (ce fil, binder).
        return InfoTexts.of(ctx, mots ?: com.mg4.control.ui.AndroidRuleWords(ctx).also { mots = it }, b, s, lu,
            com.mg4.control.util.DistanceSetting.unitReading(ctx))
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
            if (lus.isNotEmpty()) main.post { lus.forEach { (id, texte, etat) -> montrerInfo(id, texte, etat) } }
        }
        lecteur.postDelayed({ lireInfos(tour, tic + 1) }, BubbleInfo.TICK_MS)
    }

    /**
     * La page de réglage, prévenue de chaque valeur lue (identifiant, texte) ; `null` = pas
     * à l'écran. Fil principal.
     */
    var surInfo: ((String, String) -> Unit)? = null

    /** Nouvelle valeur de l'information [id], une bulle ou un élément de barre. Fil principal. */
    private fun montrerInfo(id: String, texte: String, etat: Boolean?) {
        surInfo?.invoke(id, texte)
        bulles[id]?.let { return majInfo(it, texte, etat) }
        val vue = barres.values.firstOrNull { it.vue.porte(id) }?.vue ?: return
        vue.info(id, texte, etat)
        (glisse?.vue as? FloatingBarView)?.takeIf { it !== vue && it.porte(id) }?.info(id, texte, etat)
    }

    /** Nouvelle valeur : le texte (sauf pendant un déplacement ou une valeur affichée), et la couleur d'un oui / non. */
    private fun majInfo(bulle: Bulle, valeur: String, etat: Boolean?) {
        if (bulle.infoValeur != valeur) {
            bulle.infoValeur = valeur
            if (!bulle.enDeplacement && bulle.eclair == null) bulle.vue.text = titre(bulle)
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
        val style = FloatingButtonSettings.styled(vue.context, b)
        val p = BubbleLook.paint(style, style.color ?: com.mg4.control.model.BubbleColors.DEFAULT, etat, deplacement)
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
        if (!bulle.effacee) bulle.vue.alpha = 1f
        if (!BubbleLook.dims(FloatingButtonSettings.styled(bulle.vue.context, bulle.allure))) return
        val r = Runnable {
            bulle.attenuer = null
            if (!bulle.enDeplacement && !bulle.effacee) bulle.vue.animate().alpha(BubbleLook.DIM_ALPHA).setDuration(ATTENUATION_MS).start()
        }
        bulle.attenuer = r
        main.postDelayed(r, BubbleLook.DIM_AFTER_MS)
    }

    /** Masquée : marche arrière, application où elle ne s'affiche pas, ou changement de place. Fil principal. */
    private fun cachee(f: Flottante): Boolean = f.partie || horsEcran(f)

    private fun horsEcran(f: Flottante): Boolean {
        val reglage = surPlace != null && appliDevant == f.vue.context.packageName
        return marcheArriere || !reglage && !ShowApps.visible(f.showIn, appliDevant)
    }

    private fun appliquerVisibilite() {
        fun poser(vue: View, f: Flottante) {
            val v = if (cachee(f)) View.GONE else View.VISIBLE
            if (vue.visibility == v) return
            vue.visibility = v
            if (!marcheArriere) AppLogger.i(TAG, "${f.nom} ${if (v == View.GONE) "masqué" else "affiché"} ($appliDevant au premier plan)")
        }
        flottantes().forEach { poser(it.vue, it) }
        // Le double d'un déplacement en cours aussi : la caméra de recul ne doit jamais être cachée.
        glisse?.let { if (it.double) poser(it.vue, it.f) }
    }

    /**
     * Application au premier plan relue chaque seconde (fil mg4-float), tant qu'elle compte
     * ([surveillerApplis]) : affichage ([ShowApps]) et place (issue #328) suivent sur le fil principal, à
     * chaque relecture — le menu peut se masquer après l'arrivée de l'application. Illisible : chacun
     * reste comme il est.
     */
    private fun lirePremierPlan(ctx: Context, tour: Int) {
        if (appliTour != tour) return
        val devant = premierPlan(ctx)
        if (devant != null) main.post { if (appliTour == tour) applicationLue(devant) }
        lecteur.postDelayed({ lirePremierPlan(ctx, tour) }, ShowApps.SONDE_MS)
    }

    /** L'application au premier plan vient d'être lue. Fil principal. */
    private fun applicationLue(devant: String) {
        val change = devant != appliDevant
        appliDevant = devant
        if (change) {
            attenteTour = 0
            // Ce qui apparaît dans cette application attend aussi que l'écran soit établi.
            flottantes().filter { !it.effacee && it.vue.visibility != View.VISIBLE && !horsEcran(it) }
                .forEach { it.effacee = true; it.partie = true }
        }
        val enCours = !change && flottantes().any { it.effacee }
        // Le rail d'abord : la place d'une barre qui réapparaît en dépend.
        recalerBarre()
        replacer()
        appliquerVisibilite()
        if (!enCours) {
            if (flottantes().any { it.effacee }) {
                // Le menu a changé dans la même application (plein écran…) : son cadre connu ne vaut plus.
                if (!change) cadres.remove(devant)
                etablir()
            }
            else fenetres?.let { wm -> app?.let { ctx -> cadres[devant] = Rect(cadre(ctx, wm)) } }
        }
        suivreReleves(change)
    }

    /** Dernière lecture brute de la fenêtre témoin, pour n'en noter que les changements. */
    private var dernierRepere: String? = null

    /**
     * Pour le diagnostic (2026-12-22, barre mal placée après des changements d'écran rapides) : à chaque
     * changement d'application ou du menu, où chaque élément est demandé et où il est vraiment — tout de
     * suite, puis une fois l'écran établi. Ne change rien au placement.
     */
    private fun suivreReleves(change: Boolean) {
        val repere = lireRepere()
        if (!change && repere == dernierRepere) return
        dernierRepere = repere
        val pour = appliDevant
        noterReleve("$pour, tout de suite")
        for (ms in RELEVES_MS) main.postDelayed({ if (appliDevant == pour) noterReleve("$pour, +$ms ms") }, ms)
    }

    /** Le cadre et le coin de la fenêtre témoin, tels que lus : ils devraient être d'accord. */
    private fun lireRepere(): String {
        val v = temoin?.takeIf { it.isAttachedToWindow } ?: return "absent"
        val cadre = Rect().also { v.getWindowVisibleDisplayFrame(it) }
        val coin = IntArray(2).also { v.getLocationOnScreen(it) }
        return "cadre ${cadre.toShortString()} coin ${coin[0]},${coin[1]}"
    }

    private fun noterReleve(quand: String) {
        val elements = flottantes().joinToString(" ; ") { f ->
            val coin = IntArray(2).also { f.vue.getLocationOnScreen(it) }
            val p = f.place
            "${if (f is Barre) "barre" else "bouton"} ${f.id.take(4)} ${if (f.vue.visibility == View.VISIBLE) "visible" else "caché"}" +
                "${if (dansLaBarre(f)) " dessus" else ""} demandé ${f.params.x},${f.params.y} réel ${coin[0]},${coin[1]}" +
                " taille ${f.vue.width}x${f.vue.height} place ${"%.3f".format(java.util.Locale.US, p.x)},${"%.3f".format(java.util.Locale.US, p.y)}" +
                "${if (p.top == true) " haut" else ""} décalage ${f.decalage} écran ${f.taille?.x}"
        }
        AppLogger.i(TAG, "relevé [$quand] repère ${lireRepere()} | $elements")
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
