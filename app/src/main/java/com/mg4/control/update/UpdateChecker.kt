package com.mg4.control.update

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.mg4.control.debug.AppLogger
import com.mg4.control.model.AppLanguage
import com.mg4.control.util.LocaleHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Vérifie si une version plus récente est disponible.
 * Stratégie : GitHub en priorité, GitLab en fallback si GitHub est inaccessible
 * (timeout, erreur réseau, rate-limit, repo privé, etc.).
 */
object UpdateChecker {

    private const val TAG = "MG4_UPDATE"

    private const val GITHUB_API_URL =
        "https://api.github.com/repos/SliDeeN/MG4Control/releases/latest"

    /**
     * Canal beta : la LISTE des releases, pre-releases comprises.
     *
     * `/releases/latest` les exclut par definition cote GitHub — c'est la raison pour laquelle
     * les builds de test n'etaient jamais proposes. La liste est deja triee par date de creation
     * decroissante ; on prend malgre tout la plus recente PAR COMPARAISON DE VERSION, parce qu'une
     * correction publiee apres coup sur une ancienne branche casserait l'ordre chronologique.
     */
    private const val GITHUB_BETA_URL =
        "https://api.github.com/repos/SliDeeN/MG4Control/releases?per_page=20"

    /** Interrupteur « canal beta » — Reglages avances. Defaut false. */
    const val PREFS_SETTINGS = "mg4_settings"
    const val KEY_BETA_CHANNEL = "update_channel_beta"

    fun isBetaChannel(context: Context): Boolean =
        context.getSharedPreferences(PREFS_SETTINGS, Context.MODE_PRIVATE)
            .getBoolean(KEY_BETA_CHANNEL, false)

    private const val GITLAB_API_URL =
        "https://gitlab.com/api/v4/projects/SliDeeN%2Fmg4control/releases/permalink/latest"

    /**
     * Interrogations de GitHub avant de se rabattre sur GitLab, et délai entre elles.
     *
     * Ce n'est pas de la paranoïa : l'API GitHub renvoie régulièrement une erreur passagère, et
     * jusqu'ici un seul échec suffisait à conclure. Le popup véhicule en souffrait bien plus que
     * le dialogue de l'application, qui lui retente à chaque ouverture.
     */
    private const val GITHUB_ESSAIS    = 3
    private const val GITHUB_RETRY_MS  = 10_000L

    private const val PREFS_SKIP       = "mg4_update_skip"
    private const val KEY_SKIP_VERSION = "skip_version"

    // -------------------------------------------------------------------------
    // Données brutes extraites depuis GitHub ou GitLab
    // -------------------------------------------------------------------------

    private data class RawRelease(
        val tagName: String,
        val apkUrl: String,
        val sizeBytes: Long,        // 0 = inconnue
        val releaseNotes: String,   // texte brut : la langue se choisit dans check()
        val source: String          // "GitHub" ou "GitLab" — pour les logs
    )

    /** Un `.apk` d'une release : [label] pour reconnaître le flavor, [size] en octets (0 = inconnue). */
    @VisibleForTesting
    internal data class Apk(val label: String, val url: String, val size: Long)

    // -------------------------------------------------------------------------
    // Point d'entrée public
    // -------------------------------------------------------------------------

    fun check(
        context: Context,
        onUpdateAvailable: (UpdateInfo) -> Unit,
        onNoUpdate: (() -> Unit)? = null,
        onError: (() -> Unit)? = null
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val currentVersion = context.packageManager
                    .getPackageInfo(context.packageName, 0).versionName
                    ?: return@launch

                val skippedVersion = context
                    .getSharedPreferences(PREFS_SKIP, Context.MODE_PRIVATE)
                    .getString(KEY_SKIP_VERSION, null)

                // Essai GitHub → fallback GitLab. Le canal beta ne concerne que GitHub :
                // les builds de test ne sont pas publies sur GitLab.
                val beta = isBetaChannel(context)
                // Tracer le canal AVANT la requete : sans cette ligne, un log qui montre une
                // release stable ne permet pas de distinguer « interrupteur beta non coche »
                // de « aucune beta publiee », et il faut relire le code pour trancher.
                AppLogger.i(TAG, "Canal ${if (beta) "BETA (pre-releases incluses)" else "STABLE"}" +
                    " — version installee $currentVersion")
                // GitHub répond mal assez souvent pour qu'un seul essai raté ne doive pas
                // conclure à « pas de mise à jour ». Trois tentatives espacées, PUIS le repli
                // GitLab — qui reste le dernier recours et non un substitut au premier échec,
                // les pré-releases n'y étant pas publiées.
                var release: RawRelease? = null
                for (essai in 1..GITHUB_ESSAIS) {
                    release = fetchFromGitHub(beta)
                    if (release != null) {
                        if (essai > 1) AppLogger.i(TAG, "GitHub a répondu au ${essai}e essai")
                        break
                    }
                    if (essai < GITHUB_ESSAIS) {
                        AppLogger.w(TAG, "GitHub muet (essai $essai/$GITHUB_ESSAIS) — " +
                            "nouvel essai dans ${GITHUB_RETRY_MS / 1000} s")
                        delay(GITHUB_RETRY_MS)
                    }
                }
                val rel = release
                    ?: fetchFromGitLab()
                    ?: run {
                        AppLogger.w(TAG, "GitHub ($GITHUB_ESSAIS essais) et GitLab inaccessibles")
                        withContext(Dispatchers.Main) { onError?.invoke() }
                        return@launch
                    }

                AppLogger.i(TAG, "Release récupérée depuis ${rel.source} : ${rel.tagName}")

                val versionName = rel.tagName.trimStart('v')

                if (isNewer(versionName, currentVersion)) {
                    if (versionName == skippedVersion) {
                        AppLogger.i(TAG, "Mise à jour $versionName ignorée (utilisateur)")
                        withContext(Dispatchers.Main) { onNoUpdate?.invoke() }
                        return@launch
                    }
                    val info = UpdateInfo(
                        versionName, rel.tagName, rel.apkUrl,
                        cleanNotes(rel.releaseNotes, LocaleHelper.getLanguage(context)),
                        rel.sizeBytes
                    )
                    withContext(Dispatchers.Main) { onUpdateAvailable(info) }
                } else {
                    AppLogger.i(TAG, "Version actuelle ($currentVersion) à jour — pas de mise à jour")
                    withContext(Dispatchers.Main) { onNoUpdate?.invoke() }
                }

            } catch (_: Exception) {
                withContext(Dispatchers.Main) { onError?.invoke() }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Requête GitHub
    // -------------------------------------------------------------------------

    private fun fetchFromGitHub(beta: Boolean = false): RawRelease? {
        return try {
            val url = if (beta) GITHUB_BETA_URL else GITHUB_API_URL
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                setRequestProperty("Accept", "application/vnd.github.v3+json")
                setRequestProperty("User-Agent", "MG4Control-Android")
                connectTimeout = 10_000
                readTimeout    = 10_000
            }
            if (conn.responseCode != 200) {
                AppLogger.w(TAG, "GitHub réponse ${conn.responseCode} → fallback GitLab")
                conn.disconnect()
                return null
            }
            val payload = conn.inputStream.bufferedReader().readText()
            conn.disconnect()

            // Canal beta : la reponse est un TABLEAU de releases. On garde la plus haute au sens
            // de la comparaison de versions, brouillons exclus.
            val json = if (beta) {
                val arr = org.json.JSONArray(payload)
                var best: JSONObject? = null
                for (i in 0 until arr.length()) {
                    val r = arr.getJSONObject(i)
                    if (r.optBoolean("draft", false)) continue
                    val t = r.optString("tag_name").trimStart('v')
                    if (best == null || isNewer(t, best!!.optString("tag_name").trimStart('v'))) best = r
                }
                best ?: return null
            } else {
                JSONObject(payload)
            }

            val tagName = json.getString("tag_name")
            val notes   = json.optString("body", "")
            val assets  = json.optJSONArray("assets") ?: return null
            val apk = selectApk(githubApks(assets)) ?: run {
                AppLogger.w(TAG, "GitHub : aucun asset .apk trouvé → fallback GitLab")
                return null
            }
            // L'URL vient d'un JSON distant : elle n'est pas de confiance tant qu'elle
            // n'a pas été confrontée à la liste d'origines autorisées.
            if (!ApkUrlPolicy.isAllowedLogged(apk.url, "GitHub")) return null
            RawRelease(tagName, apk.url, apk.size, notes, "GitHub")

        } catch (e: Exception) {
            AppLogger.w(TAG, "GitHub inaccessible : ${e.message} → fallback GitLab")
            null
        }
    }

    // -------------------------------------------------------------------------
    // Requête GitLab (fallback)
    // -------------------------------------------------------------------------

    private fun fetchFromGitLab(): RawRelease? {
        return try {
            val conn = (URL(GITLAB_API_URL).openConnection() as HttpURLConnection).apply {
                setRequestProperty("User-Agent", "MG4Control-Android")
                connectTimeout = 10_000
                readTimeout    = 10_000
            }
            if (conn.responseCode != 200) {
                AppLogger.w(TAG, "GitLab réponse ${conn.responseCode}")
                conn.disconnect()
                return null
            }
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            conn.disconnect()

            val tagName = json.getString("tag_name")
            val notes   = json.optString("description", "")

            // Structure GitLab : assets.links[] (contrairement à assets[] sur GitHub)
            // Le champ "name" est un libellé libre (ex: "MG4Control v1.2.0") — pas forcément
            // le nom de fichier. On vérifie donc aussi l'URL elle-même en fallback.
            val links  = json.optJSONObject("assets")?.optJSONArray("links") ?: return null
            val apks = mutableListOf<Apk>()
            for (i in 0 until links.length()) {
                val link      = links.getJSONObject(i)
                val linkName  = link.optString("name")
                val linkUrl   = link.optString("direct_asset_url").ifEmpty {
                    link.optString("url")
                }
                if (linkName.endsWith(".apk", ignoreCase = true)
                    || linkUrl.contains(".apk", ignoreCase = true)) {
                    // Le "name" GitLab est un libellé libre : on combine name + url pour
                    // que la détection du flavor "online" fonctionne dans les deux cas.
                    apks += Apk("$linkName $linkUrl", linkUrl, 0L)
                }
            }
            val apk = selectApk(apks) ?: run {
                AppLogger.w(TAG, "GitLab : aucun asset .apk trouvé dans les links")
                return null
            }
            if (!ApkUrlPolicy.isAllowedLogged(apk.url, "GitLab")) return null
            RawRelease(tagName, apk.url, tailleDistante(apk.url), notes, "GitLab")

        } catch (e: Exception) {
            AppLogger.w(TAG, "GitLab inaccessible : ${e.message}")
            null
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /** Les `.apk` d'une release GitHub, avec la taille exacte que GitHub donne pour chacun. */
    @VisibleForTesting
    internal fun githubApks(assets: org.json.JSONArray): List<Apk> = (0 until assets.length()).map(assets::getJSONObject)
        .filter { it.getString("name").endsWith(".apk", ignoreCase = true) }
        .map { Apk(it.getString("name"), it.getString("browser_download_url"), it.optLong("size", 0L)) }

    /** GitLab ne donne pas la taille : demandée au serveur, sans rien télécharger. 0 si refusée. */
    private fun tailleDistante(url: String): Long = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            setRequestProperty("User-Agent", "MG4Control-Android")
            connectTimeout = 5_000
            readTimeout    = 5_000
        }
        try {
            if (conn.responseCode == 200) conn.contentLengthLong.coerceAtLeast(0L) else 0L
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(0L)

    /**
     * Sélectionne l'APK à télécharger parmi les assets `.apk` d'une release.
     *
     * Règle de gestion (releases multi-flavor online/offline) :
     *  - 0 APK   → `null` (déclenche le fallback / l'erreur).
     *  - 1 APK   → on le prend (compat. anciennes releases mono-APK).
     *  - 2+ APK  → on prend celui dont le nom contient "online" (le flavor réseau,
     *              seul à gérer l'OTA). Si aucun ne matche, on prend le premier.
     */
    @VisibleForTesting
    internal fun selectApk(apks: List<Apk>): Apk? {
        if (apks.size <= 1) return apks.firstOrNull()

        val online = apks.firstOrNull { it.label.contains("online", ignoreCase = true) }
        if (online != null) {
            AppLogger.i(TAG, "${apks.size} APK trouvés → sélection 'online' : ${online.label}")
            return online
        }
        AppLogger.w(TAG, "${apks.size} APK trouvés mais aucun 'online' → premier par défaut : ${apks[0].label}")
        return apks[0]
    }

    /**
     * Sauvegarde la version [version] comme "à ne plus rappeler".
     */
    fun skipVersion(context: Context, version: String) {
        context.getSharedPreferences(PREFS_SKIP, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SKIP_VERSION, version)
            .apply()
    }

    /**
     * Retourne true si [remote] est une version supérieure à [current].
     *
     * Comparaison sur le seul cœur numérique : les suffixes de build ("2.6.4-offline",
     * "2.7.0-rc1") sont retirés avant comparaison. L'implémentation précédente utilisait
     * mapNotNull { toIntOrNull() }, qui SUPPRIMAIT le segment mal formé — "2.6.4-offline"
     * donnait [2, 6], donc toute release distante paraissait plus récente. Ce n'était
     * masqué que parce que le flavor offline n'a pas la permission INTERNET.
     *
     * Deux versions dont les cœurs numériques sont égaux ne sont jamais "plus récentes"
     * l'une que l'autre : "2.7.0-offline" == "2.7.0".
     */
    /**
     * Plafond de sécurité des notes de version. Elles voyagent dans un Intent (popup par-dessus
     * l'infodivertissement → activité), donc sous la limite d'une transaction binder ; dix mille
     * caractères, c'est cinq fois le changelog de la 2.6.7.
     *
     * L'ancien plafond, 400, coupait ce même changelog à la quatrième ligne, au milieu d'un mot :
     * le texte tenait alors dans la zone défilante, qui n'avait plus rien à faire défiler.
     */
    private const val MAX_NOTES_CHARS = 10_000

    /**
     * Début du bloc ajouté par `release.yml` sous le changelog : le tableau des deux variantes.
     * Utile sur GitHub pour choisir son APK, illisible dans le popup (Markdown brut) et inutile :
     * l'application sait déjà quelle variante télécharger.
     */
    private const val VARIANTS_BLOCK = "Two variants are provided"

    /** Même tableau, sans phrase d'introduction, sous les notes d'une beta (`beta.yml`). */
    private val VARIANTS_TABLE = Regex("(?m)^\\|\\s*Variant\\s*\\|")

    /**
     * Début de la section d'une langue dans les notes (issue #191, 2026-10-30) : un commentaire
     * HTML, invisible sur GitHub, suivi d'un bloc `<details>` replié. Tout ce qui précède la
     * première marque est la version anglaise.
     */
    private val LANG_MARK = Regex("<!--\\s*lang:([A-Za-z]{2})\\s*-->")

    /** Lignes de mise en forme HTML des sections repliées : sans contenu pour le popup. */
    private val HTML_LINE = Regex("^\\s*(?:(?:</?details>|<summary>.*?</summary>|<!--.*?-->)\\s*)+$")

    /**
     * Notes de version telles qu'on les montre : dans la langue [lang] si la release en a une
     * section (sinon en anglais), sans le bloc des variantes, sans les marques Markdown qu'un
     * TextView afficherait littéralement, et coupées proprement si elles sont démesurées —
     * jamais au milieu d'une ligne.
     */
    @VisibleForTesting
    internal fun cleanNotes(raw: String, lang: String = AppLanguage.FALLBACK): String {
        var text = raw.replace("\r", "")
        val fin = text.indexOf(VARIANTS_BLOCK)
        if (fin >= 0) text = text.substring(0, fin)
        VARIANTS_TABLE.find(text)?.let { text = text.substring(0, it.range.first) }
        text = notesForLanguage(text, lang)
        text = text.lines().filterNot { HTML_LINE.matches(it) }.joinToString("\n") { ligne ->
            ligne.replace(Regex("^#{1,6}\\s+"), "")
                .replace("**", "")
                .replace("`", "")
        }.trim()
        if (text.length <= MAX_NOTES_CHARS) return text
        val coupe = text.take(MAX_NOTES_CHARS)
        val derniereLigne = coupe.lastIndexOf('\n').takeIf { it > MAX_NOTES_CHARS / 2 } ?: coupe.length
        return coupe.substring(0, derniereLigne).trimEnd() + "\n…"
    }

    /**
     * La section de [lang], délimitée par sa marque et la suivante ; à défaut — langue absente,
     * section vide, anglais demandé, notes à l'ancienne sans marque — la partie anglaise.
     * Une marque `lang:en` explicite, si quelqu'un l'écrit, est respectée.
     */
    @VisibleForTesting
    internal fun notesForLanguage(text: String, lang: String): String {
        val marques = LANG_MARK.findAll(text).toList()
        if (marques.isEmpty()) return text
        fun section(code: String): String? {
            val i = marques.indexOfFirst { it.groupValues[1].equals(code, ignoreCase = true) }
            if (i < 0) return null
            val fin = marques.getOrNull(i + 1)?.range?.first ?: text.length
            return text.substring(marques[i].range.last + 1, fin)
                .takeIf { s -> s.lines().any { it.isNotBlank() && !HTML_LINE.matches(it) } }
        }
        return section(lang) ?: section("en") ?: text.substring(0, marques.first().range.first)
    }

    @VisibleForTesting
    internal fun isNewer(remote: String, current: String): Boolean {
        val r = segments(remote)
        val c = segments(current)
        for (i in 0 until maxOf(r.size, c.size)) {
            val rv = r.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (rv > cv) return true
            if (rv < cv) return false
        }
        // Numeros identiques : c'est le suffixe de pre-release qui departage.
        return preReleaseRank(preRelease(remote), preRelease(current)) > 0
    }

    /** Suffixe de pre-release : "2.6.6-beta2" -> "beta2" ; "" si version stable. */
    @VisibleForTesting
    internal fun preRelease(version: String): String =
        stripFlavor(version.trimStart('v', 'V').substringBefore('+')).substringAfter('-', "")

    /**
     * Suffixes de *flavor* (AGP `versionNameSuffix`), a ne pas confondre avec une pre-release.
     * Ils occupent la meme place syntaxique qu'un suffixe semver sans en etre un : "2.6.4-offline"
     * est la MEME version que "2.6.4" (T-907). Sans ce retrait, la regle "stable > pre-release"
     * ferait passer "2.6.4" pour posterieure a "2.6.4-offline".
     *
     * AGP ajoute ce suffixe en DERNIER, apres mg4.versionSuffix : "2.6.6-beta.2" + "-offline".
     */
    private val FLAVOR_SUFFIXES = listOf("-offline", "-online")

    private fun stripFlavor(version: String): String =
        FLAVOR_SUFFIXES.firstOrNull { version.endsWith(it, ignoreCase = true) }
            ?.let { version.dropLast(it.length) } ?: version

    /**
     * Compare deux suffixes de pre-release (regle semver §11).
     *
     * Une version SANS suffixe l'emporte sur une version qui en a un : `2.6.6` est posterieure a
     * `2.6.6-beta9`. C'est ce qui permet a la release stable de remplacer la derniere beta, et qui
     * empeche une beta d'ecraser la stable de meme numero.
     *
     * Entre deux suffixes, comparaison identifiant par identifiant : les identifiants purement
     * numeriques se comparent en nombres (`beta10` > `beta9`, ce qu'un tri lexical raterait).
     */
    @VisibleForTesting
    internal fun preReleaseRank(remote: String, current: String): Int {
        if (remote.isEmpty() && current.isEmpty()) return 0
        if (remote.isEmpty()) return 1      // stable > pre-release
        if (current.isEmpty()) return -1
        val ri = remote.split('.')
        val ci = current.split('.')
        for (i in 0 until maxOf(ri.size, ci.size)) {
            val a = ri.getOrNull(i) ?: return -1   // moins d'identifiants = anterieur
            val b = ci.getOrNull(i) ?: return 1
            val cmp = compareIdentifier(a, b)
            if (cmp != 0) return cmp
        }
        return 0
    }

    /** "beta2" vs "beta10" : on isole le prefixe alphabetique et le nombre final. */
    private fun compareIdentifier(a: String, b: String): Int {
        val alphaA = a.takeWhile { !it.isDigit() }
        val alphaB = b.takeWhile { !it.isDigit() }
        if (alphaA != alphaB) return alphaA.compareTo(alphaB)
        val numA = a.dropWhile { !it.isDigit() }.toLongOrNull() ?: -1L
        val numB = b.dropWhile { !it.isDigit() }.toLongOrNull() ?: -1L
        return numA.compareTo(numB)
    }

    /**
     * Cœur numérique d'une version : "v2.6.4-offline" → [2, 6, 4].
     *
     * Le préfixe "v" et tout ce qui suit le premier caractère non numérique d'un segment
     * sont ignorés. Un segment sans aucun chiffre vaut 0 — il n'est PAS supprimé, sinon
     * les segments suivants remonteraient d'un rang et fausseraient la comparaison.
     */
    @VisibleForTesting
    internal fun segments(version: String): List<Int> =
        version.trimStart('v', 'V')
            .substringBefore('+')
            .substringBefore('-')
            .split('.')
            .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

}
