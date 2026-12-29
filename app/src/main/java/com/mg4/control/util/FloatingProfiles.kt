package com.mg4.control.util

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import com.mg4.control.debug.AppLogger
import com.mg4.control.model.DrivingProfile
import com.mg4.control.model.FloatingBar
import com.mg4.control.model.FloatingButton
import com.mg4.control.model.FloatingButtons
import com.mg4.control.model.FloatingSet
import com.mg4.control.model.FloatingSets
import com.mg4.control.model.ShowIn
import com.mg4.control.profile.ActiveProfile
import com.mg4.control.profile.ProfileManager
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Boutons flottants par profil (2026-10-24, proposition B) : quel profil a ses bulles à l'écran,
 * et l'enregistrement de ses bulles dans le profil.
 *
 * L'écran montre les bulles du profil en cours — sauf pendant que la page des boutons flottants
 * est ouverte : il montre alors celles du profil qu'elle règle ([editingId]), pour les placer.
 *
 * Une frappe dans le titre, un curseur de taille ou une bulle déplacée produisent des dizaines
 * d'enregistrements ; réécrire à chaque fois tous les profils (et leur sauvegarde) ferait ramer
 * l'écran. Les bulles sont donc gardées en mémoire puis écrites en une fois, [ECRITURE_MS] après
 * le dernier changement, hors du fil principal ; les lectures voient tout de suite la nouvelle
 * version.
 */
object FloatingProfiles {

    private const val TAG = "MG4_FLOAT"
    /** Même fichier que les autres réglages. */
    private const val PREFS = "mg4_settings"
    private const val KEY_MIGRATED = "floating_per_profile_migrated"
    private const val ECRITURE_MS = 300L

    /** Profil que règle la page des boutons flottants tant qu'elle est à l'écran ; `null` sinon. */
    @Volatile var editingId: String? = null

    /** Bulles enregistrées, pas encore écrites dans leur profil (par identifiant de profil). */
    private val enAttente = ConcurrentHashMap<String, List<FloatingButton>>()
    /** Barres enregistrées, pas encore écrites (issue #328). */
    private val barresEnAttente = ConcurrentHashMap<String, List<FloatingBar>>()
    private val ecrivain: Handler by lazy { Handler(HandlerThread("mg4-float-save").also { it.start() }.looper) }
    @Volatile private var appli: Context? = null
    /** Écritures dans les profils : une lecture commencée avant l'une d'elles est à refaire ([lire]). */
    @Volatile private var ecritures = 0
    private val ecrire = Runnable { flush() }

    /** Profil dont les bulles sont à l'écran ([FloatingSets.target]) ; `null` sans aucun profil. */
    fun target(ctx: Context): DrivingProfile? = FloatingSets.target(
        ProfileManager(ctx).getAll(), editingId, ActiveProfile.id(ctx), ProfileManager.defaultIdOf(ctx))

    /**
     * Le profil visé, puis ce qu'il a : deux temps, entre lesquels l'écrivain peut enregistrer et vider l'attente.
     * On rendrait la liste d'AVANT, et le changement suivant effacerait le dernier bouton ajouté (2026-12-29).
     */
    private fun <T> lire(ctx: Context, quoi: (DrivingProfile) -> T): T? {
        while (true) {
            val avant = ecritures
            val lu = target(ctx)?.let(quoi)
            if (avant == ecritures) return lu
        }
    }

    /** Bulles du profil visé, ou `null` sans aucun profil : les réglages communs valent alors. */
    fun buttons(ctx: Context): List<FloatingButton>? = lire(ctx, ::buttonsOf)

    /** Bulles de [profile], celles pas encore écrites comprises. */
    fun buttonsOf(profile: DrivingProfile): List<FloatingButton> =
        enAttente[profile.id] ?: FloatingSets.buttonsOf(profile)

    /** Barres du profil visé, ou `null` sans aucun profil. */
    fun bars(ctx: Context): List<FloatingBar>? = lire(ctx, ::barsOf)

    /** Barres de [profile], celles pas encore écrites comprises. */
    fun barsOf(profile: DrivingProfile): List<FloatingBar> = barresEnAttente[profile.id] ?: FloatingSets.barsOf(profile)

    /** Tout ce que [profile] peut lancer : ses bulles et les icônes de ses barres. */
    fun allButtonsOf(profile: DrivingProfile): List<FloatingButton> =
        buttonsOf(profile) + barsOf(profile).flatMap { it.items.orEmpty() }

    fun isEnabled(ctx: Context): Boolean? = target(ctx)?.let(FloatingSets::enabledOf)

    /** [list] pour le profil visé, écrite un instant plus tard. `false` sans aucun profil. */
    fun save(ctx: Context, list: List<FloatingButton>): Boolean {
        val id = target(ctx)?.id ?: return false
        enAttente[id] = list
        ecrireBientot(ctx)
        return true
    }

    /** [list] pour le profil visé, écrite un instant plus tard. `false` sans aucun profil. */
    fun saveBars(ctx: Context, list: List<FloatingBar>): Boolean {
        val id = target(ctx)?.id ?: return false
        barresEnAttente[id] = list
        ecrireBientot(ctx)
        return true
    }

    private fun ecrireBientot(ctx: Context) {
        appli = ctx.applicationContext
        ecrivain.removeCallbacks(ecrire)
        ecrivain.postDelayed(ecrire, ECRITURE_MS)
    }

    /** « Afficher les boutons flottants » du profil visé, écrit tout de suite. `false` sans aucun profil. */
    fun setEnabled(ctx: Context, on: Boolean): Boolean {
        val id = target(ctx)?.id ?: return false
        flush(ctx)
        ProfileManager(ctx).updateAll { if (it.id == id) FloatingSets.withEnabled(it, on) else it }
        return true
    }

    /** Écrit tout de suite ce qui attend. */
    fun flush(ctx: Context? = appli) {
        val c = ctx ?: return
        if (enAttente.isEmpty() && barresEnAttente.isEmpty()) return
        val lot = HashMap(enAttente)
        val lotBarres = HashMap(barresEnAttente)
        ProfileManager(c).updateAll { p ->
            val q = lot[p.id]?.let { FloatingSets.withButtons(p, it) } ?: p
            lotBarres[p.id]?.let { FloatingSets.withBars(q, it) } ?: q
        }
        ecritures++
        // Ne retire que ce qui a été écrit : un changement arrivé entre-temps reste à écrire.
        lot.forEach { (id, liste) -> enAttente.remove(id, liste) }
        lotBarres.forEach { (id, liste) -> barresEnAttente.remove(id, liste) }
    }

    /**
     * Les bulles et les barres de [fromId] remplacent celles de [toIds] (identifiants neufs). Retourne le nombre
     * de profils modifiés.
     */
    fun copyTo(ctx: Context, fromId: String, toIds: Collection<String>): Int {
        flush(ctx)
        val pm = ProfileManager(ctx)
        val source = pm.getById(fromId) ?: return 0
        val bulles = FloatingSets.buttonsOf(source)
        val barres = FloatingSets.barsOf(source)
        val neuf = { UUID.randomUUID().toString() }
        var copies = 0
        pm.updateAll { p ->
            if (p.id != fromId && p.id in toIds) {
                copies++
                FloatingSets.withBars(FloatingSets.withButtons(p, FloatingSets.copyOf(bulles, neuf)), FloatingSets.copyOfBars(barres, neuf))
            } else p
        }
        return copies
    }

    /**
     * « Afficher dans » (2026-12-22) remplace l'option commune « Masquer les boutons dans… » : ses
     * applications sont décochées sur chaque bouton et chaque barre, rien ne change à l'écran. À chaque
     * démarrage : sans l'ancienne option (ou une sauvegarde qui la ramène), rien à faire.
     *
     * L'ancienne option n'est effacée qu'une fois tout écrit ([ecrire], remplacé en test) : interrompue,
     * la reprise est refaite au démarrage suivant, sans toucher à ce qui a déjà sa règle. `false` si elle
     * a échoué.
     */
    fun migrateHideApps(ctx: Context, ecrire: (ShowIn) -> Unit = { appliquerPartout(ctx, it) }): Boolean = runCatching {
        val masquees = FloatingButtonSettings.oldHideApps(ctx) ?: return true
        if (masquees.isNotEmpty()) {
            ecrire(ShowIn(apps = masquees.sorted()))
            AppLogger.i(TAG, "option « masquer dans des applications » reprise sur chaque bouton et barre : ${masquees.sorted()}")
        }
        FloatingButtonSettings.forgetHideApps(ctx)
    }.onFailure { AppLogger.w(TAG, "reprise des applications masquées, à refaire — ${it.message}") }.isSuccess

    /** [regle] à chaque bouton et chaque barre qui n'en a pas, de tous les profils et des communs. */
    private fun appliquerPartout(ctx: Context, regle: ShowIn) {
        fun bulle(b: FloatingButton) = if (b.showIn == null) b.copy(showIn = regle) else b
        fun barre(b: FloatingBar) = if (b.showIn == null) b.copy(showIn = regle) else b
        flush(ctx)
        ProfileManager(ctx).updateAll { p ->
            p.floating?.let { f -> p.copy(floating = f.copy(buttons = f.buttons?.map(::bulle), bars = f.bars?.map(::barre))) } ?: p
        }
        FloatingButtonSettings.changeLegacy(ctx, ::bulle, ::barre)
    }

    /**
     * Une fois, à la mise à jour qui l'introduit : chaque profil existant reçoit les bulles et
     * l'interrupteur communs d'avant, pour que rien ne change à l'écran. Un profil créé ensuite n'a
     * aucune bulle.
     */
    fun migrateIfNeeded(ctx: Context) {
        runCatching {
            val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getBoolean(KEY_MIGRATED, false)) return
            val communes = FloatingSet(
                enabled = FloatingButtonSettings.legacyEnabled(ctx),
                buttons = FloatingButtonSettings.legacyButtons(ctx),
            )
            val repris = ProfileManager(ctx).updateAll { if (it.floating == null) it.copy(floating = communes) else it }
            prefs.edit().putBoolean(KEY_MIGRATED, true).apply()
            if (repris) AppLogger.i(TAG, "boutons flottants par profil : ${communes.buttons.orEmpty().size} bulle(s) " +
                "commune(s) reprise(s) par les profils existants")
        }.onFailure { AppLogger.w(TAG, "boutons flottants par profil : reprise des bulles communes — ${it.message}") }
    }
}
