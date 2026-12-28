package com.mg4.control.service

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.mg4.control.debug.AppLogger
import com.mg4.control.model.DashcamContract
import com.mg4.control.model.DashcamEventBoard
import com.mg4.control.model.DashcamEventReport
import com.mg4.control.model.PreClimateEnd
import com.mg4.control.model.DashcamEvents
import com.mg4.control.model.DashcamRecState
import com.mg4.control.model.RecClock
import com.mg4.control.util.DashcamApp

/**
 * Enregistrement continu de l'appli caméra pendant la surveillance (issue #180, 2026-11-08).
 *
 * START part dès « Démarrer », STOP à toutes les fins (durée, déverrouillage, batterie, voiture
 * qui roule, Arrêter, Annuler). L'état renvoyé par l'appli (`RECORDING_STATE`) ne sert qu'à
 * l'AFFICHAGE (« REC » de l'écran rouge) : c'est une diffusion ouverte, n'importe quelle appli
 * pourrait en envoyer une fausse — elle ne décide jamais d'un arrêt ni d'une extinction.
 * Un échec (pas de clé, caméra occupée) ne change rien à la surveillance et n'affiche rien
 * (sa décision) : le journal `MG4_DASHCAM` le garde.
 *
 * Tout se passe sur le fil principal (inscriptions et rappels).
 */
object DashcamRemote {

    const val TAG = "MG4_DASHCAM"

    /** Après STOP, le temps d'entendre le « stopped » final pour le journal. */
    private const val ECOUTE_APRES_STOP_MS = 20_000L
    /** Entre le STOP et le START d'une relance (mode camping). */
    private const val RELANCE_MS = 3_000L
    /** L'appli répond au test de clé en 8 s au plus. */
    private const val DELAI_TEST_USB_MS = 10_000L

    private val principal = Handler(Looper.getMainLooper())

    private var appContext: Context? = null
    private var commandes: DashcamContract.Commands? = null
    private var requete: String? = null
    private var recepteurEtat: BroadcastReceiver? = null
    private var desinscription: Runnable? = null
    /** Une séance pilotée est en cours (START envoyé, STOP pas encore). */
    private var actif = false
    private val horloge = RecClock()

    /**
     * Événements de l'application caméra (2026-12-03) : compteur et dernier événement de la séance.
     * Gardés à la relance du camping (une nouvelle requête, la même nuit) ; remis à zéro au départ.
     */
    private val evenements = DashcamEventBoard()
    /** L'application qui filme la séance, pour le bouton « Ouvrir … » du bilan. */
    private var appNom: String? = null
    private var appPaquet: String? = null

    /** Prévenu (fil principal) à chaque état reçu : l'écran de surveillance se repeint. */
    var ecouteur: (() -> Unit)? = null

    /** Ce que l'écran affiche : « REC 00:12:34 », ou en pause. `null` = rien à afficher. */
    data class Rec(val enPause: Boolean, val duree: String)

    fun rec(): Rec? {
        if (!actif || !horloge.visible) return null
        return Rec(horloge.state == DashcamRecState.PAUSED, RecClock.format(horloge.elapsedMs(SystemClock.elapsedRealtime())))
    }

    /** Le bilan de la séance qui vient de finir (fenêtre [KeeperEventsPopup]). Fil principal. */
    fun bilan(camping: Boolean, startMinute: Int, endMinute: Int, fin: PreClimateEnd): DashcamEventReport =
        DashcamEventReport(camping, startMinute, endMinute, fin, evenements.count, evenements.history, appNom, appPaquet)

    /** Les événements de la séance pilotée en cours ; `null` hors séance ou tant qu'il n'y en a aucun. */
    fun evenements(): DashcamEventBoard? = evenements.takeIf { actif && it.count > 0 }

    /**
     * Un `SURVEILLANCE_EVENT` reçu. Retenu seulement s'il porte la requête du START en cours (le
     * récepteur est ouvert à toutes les applications) et n'est pas périmé. Fil principal.
     */
    internal fun recevoirEvenement(extras: (String) -> Any?, nowElapsed: Long, nowWall: Long, minuteDuJour: Int) {
        val e = DashcamEvents.parse(extras)
        if (e == null) {
            AppLogger.w(TAG, "événement illisible (protocole ${extras("protocol")}, type ${extras("type")}) — ignoré")
            return
        }
        if (!actif || !DashcamEvents.accepts(e, requete, nowElapsed, nowWall)) {
            AppLogger.w(TAG, "événement ${e.type.name.lowercase()} ignoré : requête ${e.requestId.ifEmpty { "absente" }}" +
                " (attendue ${requete ?: "aucune"}), âge ${e.elapsedMs?.let { "${(nowElapsed - it) / 1000} s" } ?: "?"}")
            return
        }
        if (!evenements.add(e, nowElapsed, minuteDuJour)) return
        AppLogger.i(TAG, "événement ${e.type.name.lowercase()} : côté ${e.side.name.lowercase()}, niveau ${e.level.name.lowercase()}, " +
            "score ${e.score ?: "?"}, distance ${e.distanceM?.let { "$it m" } ?: "?"}, plein débit ${e.fullRateS} s " +
            "(${evenements.count} depuis le départ)")
        ecouteur?.invoke()
    }

    /**
     * Début de l'enregistrement : demandé seulement si l'appli se pilote. Le réglage (vidéo de la
     * surveillance, du chien en « Avancés », du camping) est lu par l'appelant dans la fenêtre de
     * lancement (2026-12-09) ; [camping] et [chien] ne servent plus qu'au journal et à la relance.
     */
    fun demarrer(context: Context, surveillanceMin: Int, lockSeconds: Int, camping: Boolean = false, relance: Boolean = false,
                 chien: Boolean = false, preclim: Boolean = false) {
        val app = context.applicationContext
        val mode = when { camping -> "camping"; chien -> "mode chien"; preclim -> "pré-climatisation"; else -> "surveillance" }
        // L'appelant a déjà lu le réglage du mode (2026-12-09) : vidéo de la surveillance, du chien en avancé, du camping.
        principal.post {
            val d = DashcamApp.detecter(app)
            if (d !is DashcamApp.Detection.Pilotable) {
                AppLogger.i(TAG, "$mode : pas d'appli caméra pilotable (${d.javaClass.simpleName}) — rien n'est filmé par MG4Control")
                return@post
            }
            val c = d.commandes
            arreterEcoute()
            appContext = app
            commandes = c
            horloge.reset()
            if (!relance) evenements.reset()
            appNom = d.nom
            appPaquet = c.packageName
            val id = "mg4c-${SystemClock.elapsedRealtime()}"
            requete = id
            ecouter(app, c)
            val minutes = DashcamContract.maxMinutes(surveillanceMin, lockSeconds)
            val ok = envoyer(app, Intent(c.action(DashcamContract.START))
                .setComponent(ComponentName(c.packageName, c.startClass))
                .putExtra("max_minutes", minutes.toString())
                .putExtra("request_id", id)
                // Événements (2026-12-03) : l'application nous les adresse à ce paquet — la version
                // offline a le sien.
                .putExtra("reply_package", app.packageName))
            actif = ok
            AppLogger.i(TAG, "START envoyé à ${d.nom} (${c.packageName}) : $minutes min, requête $id → ${if (ok) "ok" else "échec"}")
            ecouteur?.invoke()
        }
    }

    /** Fin de la surveillance, quelle qu'en soit la raison. Sans effet si rien n'a été lancé. */
    fun arreter(raison: String) {
        principal.post {
            val app = appContext
            val c = commandes
            if (!actif || app == null || c == null) return@post
            actif = false
            val ok = envoyer(app, Intent(c.action(DashcamContract.STOP))
                .setComponent(ComponentName(c.packageName, c.stopClass))
                .putExtra("request_id", requete.orEmpty()))
            AppLogger.i(TAG, "STOP envoyé ($raison) après ${RecClock.format(horloge.elapsedMs(SystemClock.elapsedRealtime()))} filmées → ${if (ok) "ok" else "échec"}")
            ecouteur?.invoke()
            // On écoute encore un peu le « stopped » final, pour le journal seulement.
            val fin = Runnable { arreterEcoute() }
            desinscription = fin
            principal.postDelayed(fin, ECOUTE_APRES_STOP_MS)
        }
    }

    /**
     * Mode camping (2026-11-24) : l'appli caméra plafonne un enregistrement à 120 min — STOP, puis
     * un nouveau START [RELANCE_MS] plus tard (un nouveau fichier ; quelques secondes sans image).
     */
    fun relancer(context: Context, minutes: Int, camping: Boolean = false) {
        val app = context.applicationContext
        arreter("relance")
        principal.postDelayed({ demarrer(app, minutes, 0, camping, relance = true) }, RELANCE_MS)
    }

    private fun ecouter(app: Context, c: DashcamContract.Commands) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.action == c.action(DashcamEvents.ACTION)) {
                    val extras = intent.extras ?: return
                    recevoirEvenement({ extras.get(it) }, SystemClock.elapsedRealtime(), System.currentTimeMillis(),
                        PreClimate.minuteDuJour().toInt())
                    return
                }
                val etat = DashcamRecState.parse(intent.getStringExtra("state"))
                val raison = intent.getStringExtra("reason").orEmpty()
                val libre = intent.getLongExtra("free_bytes", -1L)
                horloge.onState(etat, SystemClock.elapsedRealtime())
                AppLogger.i(TAG, "état : ${etat.name.lowercase()}${if (raison.isNotEmpty()) " ($raison)" else ""}, " +
                    "${intent.getStringExtra("storage_level") ?: "?"}, libre ${if (libre >= 0) "${libre / (1024 * 1024)} Mio" else "?"}, " +
                    "dossier ${intent.getStringExtra("directory").orEmpty().ifEmpty { "?" }}")
                // Événements manqués (redémarrage, diffusion perdue) : le compteur de l'application.
                if (intent.hasExtra("events_supported") && intent.getStringExtra("request_id").let { it == null || it == requete }) {
                    val n = intent.extras?.get("event_count").let { (it as? Number)?.toInt() ?: it?.toString()?.toIntOrNull() } ?: 0
                    evenements.catchUp(n)
                    AppLogger.i(TAG, "événements : pris en charge, $n depuis le START")
                }
                ecouteur?.invoke()
            }
        }
        runCatching {
            val filtre = IntentFilter(c.action(DashcamContract.STATE)).apply { addAction(c.action(DashcamEvents.ACTION)) }
            ContextCompat.registerReceiver(app, r, filtre, ContextCompat.RECEIVER_EXPORTED)
            recepteurEtat = r
        }.onFailure { AppLogger.w(TAG, "écoute de l'état impossible : ${it.javaClass.simpleName} ${it.message}") }
    }

    private fun arreterEcoute() {
        desinscription?.let { principal.removeCallbacks(it) }
        desinscription = null
        val r = recepteurEtat ?: return
        recepteurEtat = null
        runCatching { appContext?.unregisterReceiver(r) }
    }

    private fun envoyer(app: Context, intent: Intent): Boolean = runCatching { app.sendBroadcast(intent) }
        .onFailure { AppLogger.w(TAG, "envoi impossible : ${it.javaClass.simpleName} ${it.message}") }
        .isSuccess

    // ── Test de la clé USB ───────────────────────────────────────────────────

    /** Réponse de l'appli au test d'écriture. [status] : ok, no_medium, not_writable, out_of_space… */
    data class Usb(val status: String, val writable: Boolean, val freeBytes: Long, val totalBytes: Long)

    /**
     * Demande à l'appli de tester la clé (écriture, synchronisation, relecture). [rappel] reçoit
     * la réponse, ou `null` si l'appli ne sait pas le faire ou ne répond pas — fil principal.
     */
    fun testerUsb(context: Context, rappel: (Usb?) -> Unit) {
        val app = context.applicationContext
        principal.post {
            val c = (DashcamApp.detecter(app) as? DashcamApp.Detection.Pilotable)?.commandes
            val classe = c?.testUsbClass
            if (c == null || classe == null) { rappel(null); return@post }
            val id = "mg4c-usb-${SystemClock.elapsedRealtime()}"
            var fini = false
            lateinit var r: BroadcastReceiver
            val delai = Runnable {
                if (fini) return@Runnable
                fini = true
                runCatching { app.unregisterReceiver(r) }
                AppLogger.w(TAG, "test de la clé USB : pas de réponse")
                rappel(null)
            }
            r = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    // D'autres demandes (l'appli elle-même, un autre test) répondent sur la même action.
                    if (intent.getStringExtra("request_id") != id || fini) return
                    fini = true
                    principal.removeCallbacks(delai)
                    runCatching { app.unregisterReceiver(this) }
                    val u = Usb(intent.getStringExtra("status").orEmpty(), intent.getBooleanExtra("writable", false),
                        intent.getLongExtra("free_bytes", -1L), intent.getLongExtra("total_bytes", -1L))
                    AppLogger.i(TAG, "test de la clé USB : ${u.status}, écriture ${u.writable}, " +
                        "libre ${u.freeBytes / (1024 * 1024)} Mio sur ${u.totalBytes / (1024 * 1024)} Mio")
                    rappel(u)
                }
            }
            val inscrit = runCatching {
                ContextCompat.registerReceiver(app, r, IntentFilter(c.action(DashcamContract.USB_RESULT)), ContextCompat.RECEIVER_EXPORTED)
            }.isSuccess
            if (!inscrit) { rappel(null); return@post }
            principal.postDelayed(delai, DELAI_TEST_USB_MS)
            if (!envoyer(app, Intent(c.action(DashcamContract.TEST_USB))
                    .setComponent(ComponentName(c.packageName, classe)).putExtra("request_id", id))) {
                principal.removeCallbacks(delai)
                delai.run()
            }
        }
    }
}
