package com.mg4.control.util

import com.mg4.control.model.BubbleColors
import com.mg4.control.model.BubbleStyle
import com.mg4.control.model.BubbleStyles
import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.mg4.control.model.FloatingBar
import com.mg4.control.model.FloatingBars
import com.mg4.control.model.FloatingButton
import com.mg4.control.model.FloatingButtons
import com.mg4.control.model.FloatingMerge
import java.util.UUID

/**
 * Boutons flottants (2026-10-23) : interrupteur d'affichage (activé, la liste est vide au départ),
 * masquage en marche arrière (activé : la caméra de recul ne doit jamais être cachée) et les
 * boutons eux-mêmes, en JSON.
 *
 * Depuis le 2026-10-24, l'interrupteur et les boutons appartiennent à chaque profil
 * ([FloatingProfiles]) : les fonctions ci-dessous lisent et écrivent ceux du profil dont les bulles
 * sont à l'écran. Les clés communes ne valent plus que tant qu'il n'existe aucun profil. Le
 * masquage en marche arrière et la zone clim restent communs.
 */
object FloatingButtonSettings {

    /** Même fichier que les autres réglages. */
    private const val PREFS = "mg4_settings"
    private const val KEY_ENABLED = "floating_enabled"
    private const val KEY_COLOR = "floating_color"
    /** Le reste du style commun, en JSON (2026-12-22) ; sa couleur garde sa clé d'avant, [KEY_COLOR]. */
    private const val KEY_STYLE = "floating_style"
    private const val KEY_HIDE_REVERSE = "floating_hide_reverse"
    private const val KEY_BUTTONS = "floating_buttons"
    /** Barres communes (issue #328) : seulement tant qu'il n'existe aucun profil. */
    private const val KEY_BARS = "floating_bars"
    /**
     * Zone clim pendant Android Auto / CarPlay (2026-10-24). DÉSACTIVÉE par défaut depuis le
     * 2026-10-30 (sa demande) : seul un « ON » mis par l'utilisateur l'active.
     */
    private const val KEY_HVAC_ZONE = "floating_hvac_zone"
    /** Issue #261, option retirée le 2026-12-22 : lue une dernière fois par [oldHideApps]. */
    private const val KEY_HIDE_APPS_ON = "floating_hide_apps_on"
    private const val KEY_HIDE_APPS = "floating_hide_apps"

    private val gson = Gson()
    private val type = object : TypeToken<List<FloatingButton>>() {}.type
    private val typeBarres = object : TypeToken<List<FloatingBar>>() {}.type

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context): Boolean = FloatingProfiles.isEnabled(ctx) ?: legacyEnabled(ctx)
    fun setEnabled(ctx: Context, on: Boolean) {
        if (!FloatingProfiles.setEnabled(ctx, on)) prefs(ctx).edit().putBoolean(KEY_ENABLED, on).apply()
    }

    /** Dernier style lu, avec son texte : relu à chaque repeinte d'une bulle. */
    @Volatile private var styleLu: Pair<String?, BubbleStyle> = null to BubbleStyle()

    /** Style commun, pour tous les profils ([BubbleStyles]) ; sans réglage, l'allure d'origine. */
    fun commonStyle(ctx: Context): BubbleStyle {
        val p = prefs(ctx)
        val json = p.getString(KEY_STYLE, null)
        if (styleLu.first != json) styleLu = json to
            (runCatching { gson.fromJson(json, BubbleStyle::class.java) }.getOrNull() ?: BubbleStyle())
        return styleLu.second.copy(color = if (p.contains(KEY_COLOR)) p.getInt(KEY_COLOR, BubbleColors.DEFAULT) else null)
    }

    fun setCommonStyle(ctx: Context, s: BubbleStyle) {
        val c = s.color
        prefs(ctx).edit().apply {
            if (c == null) remove(KEY_COLOR) else putInt(KEY_COLOR, c)
            putString(KEY_STYLE, gson.toJson(s.copy(color = null)))
        }.apply()
    }

    /** [b] avec les réglages qui s'appliquent à elle : les siens ou le style commun, couleur comprise. */
    fun styled(ctx: Context, b: FloatingButton): FloatingButton =
        BubbleStyles.resolve(b, commonStyle(ctx)).let { if (it.color == null) it.copy(color = BubbleColors.DEFAULT) else it }

    /** La couleur d'une bulle : la sienne, sinon la commune. */
    fun colorOf(ctx: Context, b: FloatingButton): Int = styled(ctx, b).color ?: BubbleColors.DEFAULT

    fun hideInReverse(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_HIDE_REVERSE, true)
    fun setHideInReverse(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(KEY_HIDE_REVERSE, on).apply()

    fun isHvacZoneEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_HVAC_ZONE, false)
    fun setHvacZoneEnabled(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(KEY_HVAC_ZONE, on).apply()

    /**
     * L'ancienne option « Masquer les boutons dans… » (issue #261), commune à tous : ses applications,
     * aucune si elle était coupée ; `null` si elle n'existe pas ou plus ([forgetHideApps]).
     */
    fun oldHideApps(ctx: Context): Set<String>? {
        val p = prefs(ctx)
        if (!p.contains(KEY_HIDE_APPS_ON) && !p.contains(KEY_HIDE_APPS)) return null
        return if (p.getBoolean(KEY_HIDE_APPS_ON, false)) p.getStringSet(KEY_HIDE_APPS, null)?.toSet().orEmpty() else emptySet()
    }

    /** L'ancienne option, reprise sur chaque bouton et chaque barre : elle ne le sera plus. */
    fun forgetHideApps(ctx: Context) { prefs(ctx).edit().remove(KEY_HIDE_APPS_ON).remove(KEY_HIDE_APPS).commit() }

    /** Les bulles et les barres communes (sans aucun profil), changées une à une. */
    fun changeLegacy(ctx: Context, bulle: (FloatingButton) -> FloatingButton, barre: (FloatingBar) -> FloatingBar) {
        val b = legacyButtons(ctx)
        val r = legacyBars(ctx)
        if (b.isEmpty() && r.isEmpty()) return
        prefs(ctx).edit().putString(KEY_BUTTONS, gson.toJson(b.map(bulle))).putString(KEY_BARS, gson.toJson(r.map(barre))).commit()
    }

    fun buttons(ctx: Context): List<FloatingButton> = FloatingProfiles.buttons(ctx) ?: legacyButtons(ctx)

    fun save(ctx: Context, list: List<FloatingButton>) {
        if (!FloatingProfiles.save(ctx, list))
            prefs(ctx).edit().putString(KEY_BUTTONS, gson.toJson(list)).apply()
    }

    /** L'interrupteur commun d'avant les profils (ou sans aucun profil). */
    fun legacyEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ENABLED, true)

    /** Les bulles communes d'avant les profils (ou sans aucun profil). */
    fun legacyButtons(ctx: Context): List<FloatingButton> = try {
        prefs(ctx).getString(KEY_BUTTONS, null)?.let { gson.fromJson<List<FloatingButton>>(it, type) }
            ?.filterNotNull() ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    /** Nouveau bouton pour [action], posé sous les précédents. */
    fun add(ctx: Context, action: String): FloatingButton =
        add(ctx, FloatingButton(id = UUID.randomUUID().toString(), action = action))

    /** Nouveau bouton pour l'information [cle] ; au toucher, rien, comme dans une barre (2026-12-24). */
    fun addInfo(ctx: Context, cle: String): FloatingButton =
        add(ctx, FloatingButton(id = UUID.randomUUID().toString(), action = "", info = cle, tapAction = false))

    private fun add(ctx: Context, nouveau: FloatingButton): FloatingButton {
        val list = buttons(ctx)
        val (x, y) = FloatingButtons.defaultPosition(list.size)
        return nouveau.copy(x = x, y = y).also { save(ctx, list + it) }
    }

    fun update(ctx: Context, b: FloatingButton) = save(ctx, buttons(ctx).map { if (it.id == b.id) b else it })

    /** Copie de [id], juste après lui dans la liste et à la première place libre à l'écran ; `null` si [id] n'existe plus. */
    fun duplicate(ctx: Context, id: String): FloatingButton? {
        val list = buttons(ctx)
        val i = list.indexOfFirst { it.id == id }
        val b = list.getOrNull(i) ?: return null
        val copie = b.copy(id = UUID.randomUUID().toString(), places = null).let {
            if (FloatingButtons.inTopBar(b)) it.copy(x = FloatingButtons.TOP_AUTO)
            else FloatingButtons.freeNear(b.x, b.y, 0.14f, 0.13f, list.filter { o -> !FloatingButtons.inTopBar(o) }.map { o -> o.x to o.y })
                .let { (x, y) -> it.copy(x = x, y = y) }
        }
        save(ctx, list.take(i + 1) + copie + list.drop(i + 1))
        return copie
    }

    fun remove(ctx: Context, id: String) = save(ctx, buttons(ctx).filter { it.id != id })

    /**
     * Toutes les bulles reprennent leur place d'origine, en colonne sur la droite, celles de la barre
     * du haut comprises ; les barres flottantes aussi, et les places retenues par application sont
     * oubliées (issue #328).
     */
    fun resetPositions(ctx: Context) {
        save(ctx, buttons(ctx).mapIndexed { i, b ->
            val (x, y) = FloatingButtons.defaultPosition(i)
            b.copy(x = x, y = y, topBar = null, places = null)
        })
        val barres = bars(ctx)
        if (barres.isNotEmpty()) saveBars(ctx, barres.mapIndexed { i, b ->
            val p = FloatingBars.defaultPosition(i, FloatingBars.vertical(b))
            b.copy(x = p.x, y = p.y, topBar = null, places = null)
        })
    }

    // ── Barres flottantes (issue #328, 2026-12-22) ───────────────────────────

    fun bars(ctx: Context): List<FloatingBar> = FloatingProfiles.bars(ctx) ?: legacyBars(ctx)

    /** Les barres communes, sans aucun profil. */
    fun legacyBars(ctx: Context): List<FloatingBar> = try {
        prefs(ctx).getString(KEY_BARS, null)?.let { gson.fromJson<List<FloatingBar>>(it, typeBarres) }?.filterNotNull().orEmpty()
    } catch (_: Exception) {
        emptyList()
    }

    fun saveBars(ctx: Context, list: List<FloatingBar>) {
        if (!FloatingProfiles.saveBars(ctx, list)) prefs(ctx).edit().putString(KEY_BARS, gson.toJson(list)).apply()
    }

    /** Une icône de barre pour [action]. */
    fun barIcon(action: String): FloatingButton =
        FloatingButton(id = UUID.randomUUID().toString(), action = action, iconContent = true)

    /** Un élément de barre pour l'information [cle] ; au toucher, rien (sa décision, 2026-12-24). */
    fun barInfo(cle: String): FloatingButton =
        FloatingButton(id = UUID.randomUUID().toString(), action = "", info = cle, tapAction = false)

    /** Nouvelle barre, avec une première icône pour [action]. */
    fun addBar(ctx: Context, action: String): FloatingBar = addBar(ctx, barIcon(action))

    fun addBar(ctx: Context, premier: FloatingButton): FloatingBar {
        val liste = bars(ctx)
        val p = FloatingBars.defaultPosition(liste.size, vertical = false)
        val b = FloatingBar(id = UUID.randomUUID().toString(), items = listOf(premier), x = p.x, y = p.y)
        saveBars(ctx, liste + b)
        return b
    }

    fun duplicateBar(ctx: Context, id: String): FloatingBar? {
        val list = bars(ctx)
        val i = list.indexOfFirst { it.id == id }
        val b = list.getOrNull(i) ?: return null
        val copie = b.copy(id = UUID.randomUUID().toString(), places = null, topBar = null,
            items = b.items?.map { it.copy(id = UUID.randomUUID().toString()) }).let {
            // Une barre couchée se décale en hauteur, une barre debout de côté.
            if (FloatingBars.vertical(b)) FloatingButtons.freeNear(b.y, b.x, 0.4f, 0.08f, list.map { o -> o.y to o.x }).let { (y, x) -> it.copy(x = x, y = y) }
            else FloatingButtons.freeNear(b.x, b.y, 0.4f, 0.15f, list.map { o -> o.x to o.y }).let { (x, y) -> it.copy(x = x, y = y) }
        }
        saveBars(ctx, list.take(i + 1) + copie + list.drop(i + 1))
        return copie
    }

    // ── Bouton ↔ barre (2026-12-24, [FloatingMerge]) ─────────────────────────

    /** Identifiants des boutons et des barres, dans l'ordre de la page. */
    fun order(ctx: Context): List<String> = FloatingMerge.order(buttons(ctx), bars(ctx))

    /**
     * Le bouton du même identifiant devient [b]. Chacun garde sa place dans la liste. La barre est
     * enregistrée d'abord : interrompu entre les deux, un élément serait en double, jamais perdu.
     */
    fun buttonToBar(ctx: Context, b: FloatingBar) {
        val (boutons, barres) = FloatingMerge.ranked(buttons(ctx).filter { it.id != b.id }, bars(ctx) + b, order(ctx))
        saveBars(ctx, barres)
        save(ctx, boutons)
    }

    /** La barre du même identifiant redevient [b]. */
    fun barToButton(ctx: Context, b: FloatingButton) {
        val (boutons, barres) = FloatingMerge.ranked(buttons(ctx) + b, bars(ctx).filter { it.id != b.id }, order(ctx))
        save(ctx, boutons)
        saveBars(ctx, barres)
    }

    /** Les barres d'un seul élément (possibles avant la fusion) deviennent des boutons. `true` s'il y en avait. */
    fun mergeSingles(ctx: Context): Boolean =
        bars(ctx).mapNotNull(FloatingMerge::toButton).onEach { barToButton(ctx, it) }.isNotEmpty()

    fun updateBar(ctx: Context, b: FloatingBar) = saveBars(ctx, bars(ctx).map { if (it.id == b.id) b else it })

    fun removeBar(ctx: Context, id: String) = saveBars(ctx, bars(ctx).filter { it.id != id })
}
