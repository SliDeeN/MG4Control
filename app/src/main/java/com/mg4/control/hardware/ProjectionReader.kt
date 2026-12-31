package com.mg4.control.hardware

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel
import com.mg4.control.debug.AppLogger
import com.mg4.control.model.ProjectionKind
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Téléphone en projection (Android Auto / CarPlay), en **lecture seule** (2026-10-23).
 *
 * Même voie que les lanceurs d'origine, sur les 6 firmwares : le service AllGo
 * `com.allgo.rui/.RemoteUIService` (exporté, sans permission, uid système comme nous), interface
 * `com.allgo.rui.IRemoteUIService`, `getActiveRemoteDevice()` = transaction 15. AllGo pose
 * l'appareil au début de la session et l'efface à sa fin ou à son échec : `null` = aucune session.
 * Sur SWI133, le lanceur passe par une enveloppe SAIC (`com.saicmotor.projection`) qui relaie la
 * même question au même service — inutile pour nous.
 *
 * On ne s'abonne à rien (`register`) : une question à l'appui suffit, et le lanceur garde seul ses
 * rappels. La liaison est gardée une fois faite, comme celle du lanceur.
 */
object ProjectionReader {

    private const val TAG = "MG4_PROJ"
    private const val DESCRIPTEUR = "com.allgo.rui.IRemoteUIService"
    private const val TX_APPAREIL_ACTIF = 15
    /** Première liaison : le service tourne déjà, elle répond en quelques millisecondes. */
    private const val LIAISON_MS = 2000L
    private val SERVICE = ComponentName("com.allgo.rui", "com.allgo.rui.RemoteUIService")

    /**
     * Appareil en session, d'après `com.allgo.rui.RemoteDevice` : statut de session, nom, UUID,
     * adresse BT, type, transport, connu, activé — dans cet ordre (SWI69 comme SWI133). Le nom du
     * téléphone est lu mais pas gardé : il n'a rien à faire dans le journal ; on retient seulement
     * s'il est transmis.
     */
    data class Appareil(
        val type: Int, val transport: Int, val session: Int,
        /** Issue #320 : adresse Bluetooth donnée par AllGo, `null` si vide. */
        val adresse: String? = null,
        val nomPresent: Boolean = false,
        val uuid: String? = null,
    ) {
        val kind: ProjectionKind? get() = ProjectionKind.fromType(type)
    }

    /** Dernière session écrite au journal ([journaliser]). */
    @Volatile private var dernierJournal: Appareil? = null
    @Volatile private var journalPose = false

    /** Une ligne seulement quand la session change : début, fin ou autre téléphone. */
    internal fun nouvelle(avant: Appareil?, apres: Appareil?): Boolean = avant != apres

    /**
     * Issue #320 : ce qu'AllGo sait du téléphone, et si son adresse est celle d'un téléphone appairé
     * ([appaires]) et déjà relié en Bluetooth à la voiture ([relies]). Adresse en clair, comme les
     * lignes `[BT] Appareil connecté`, pour les comparer d'un coup d'œil.
     */
    internal fun decrire(a: Appareil?, appaires: Set<String>, relies: Set<String>): String {
        if (a == null) return "AllGo : aucune session"
        val nom = a.kind?.label ?: "type ${a.type}"
        val adresse = a.adresse?.let { ad ->
            val connu = appaires.any { it.equals(ad, ignoreCase = true) }
            val relie = relies.any { it.equals(ad, ignoreCase = true) }
            "adresse BT $ad (appairé : ${if (connu) "oui" else "non"}, relié en Bluetooth à la voiture : ${if (relie) "oui" else "non"})"
        } ?: "adresse BT absente"
        return "AllGo : session $nom · transport ${a.transport} · statut ${a.session} · $adresse · " +
            "nom transmis : ${if (a.nomPresent) "oui" else "non"} · UUID ${a.uuid ?: "absent"}"
    }

    /** Écrit la session au journal si elle a changé depuis la dernière ligne ; [force] : toujours (Diagnostic). */
    fun journaliser(ctx: Context, lecture: Lecture, force: Boolean = false) {
        val a = (lecture as? Lecture.Lue ?: return).appareil
        if (!force && journalPose && !nouvelle(dernierJournal, a)) return
        val debut = a != null && dernierJournal == null
        dernierJournal = a
        journalPose = true
        // Une session Android Auto ou CarPlay commence : MG4Link ou MG4Play (les paquets AllGo) écoute de nouveau
        // les demandes de l'écran conducteur ; la nôtre repart tout de suite (issue #327, 2026-12-20).
        if (debut) com.mg4.control.service.ClusterModuleOverlay.relancerMG4Link("session ${a?.kind?.label ?: "téléphone"}")
        val appaires = runCatching {
            com.mg4.control.bluetooth.BluetoothProfileManager.getBondedDevices(ctx).map { it.mac }.toSet()
        }.getOrDefault(emptySet())
        AppLogger.i(TAG, decrire(a, appaires, com.mg4.control.bluetooth.BluetoothProfileManager.getConnectedMacs()))
    }

    sealed class Lecture {
        /** AllGo a répondu ; [appareil] `null` = aucune session. */
        data class Lue(val appareil: Appareil?) : Lecture()
        /** Service introuvable ou muet : on ne sait pas. */
        object Injoignable : Lecture()
    }

    /**
     * Issue #320 : l'adresse du téléphone en projection, pour les automatisations. Vide sans session ;
     * `null` (on ne sait pas, rien ne part) si AllGo ne répond pas ou ne donne pas l'adresse.
     */
    internal fun telephones(lecture: Lecture): Set<String>? {
        val a = (lecture as? Lecture.Lue ?: return null).appareil ?: return emptySet()
        return a.adresse?.let { setOf(it.uppercase()) }
    }

    @Volatile private var binder: IBinder? = null
    @Volatile private var attente: CountDownLatch? = null

    private val connexion = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            binder = service
            attente?.countDown()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            binder = null
        }
    }

    /**
     * Hors du fil principal : liaison au premier appel, puis un appel binder. Chaque changement de
     * session est écrit au journal (issue #320).
     */
    fun appareilActif(ctx: Context): Lecture = lire(ctx).also { journaliser(ctx, it) }

    private fun lire(ctx: Context): Lecture {
        val b = lier(ctx) ?: return Lecture.Injoignable
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTEUR)
            b.transact(TX_APPAREIL_ACTIF, data, reply, 0)
            reply.readException()
            if (reply.readInt() == 0) return Lecture.Lue(null)
            val session = reply.readInt()
            val nom = reply.readString()
            val uuid = reply.readString()
            val adresse = reply.readString()
            val type = reply.readInt()
            val transport = reply.readInt()
            Lecture.Lue(Appareil(type, transport, session, adresse = adresse?.takeIf { it.isNotBlank() },
                nomPresent = !nom.isNullOrBlank(), uuid = uuid?.takeIf { it.isNotBlank() }))
        } catch (e: Exception) {
            AppLogger.w(TAG, "appareil actif illisible : ${e.javaClass.simpleName} ${e.message}")
            Lecture.Injoignable
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    @Synchronized
    private fun lier(ctx: Context): IBinder? {
        binder?.takeIf { it.isBinderAlive }?.let { return it }
        val latch = CountDownLatch(1)
        attente = latch
        val ok = runCatching {
            ctx.applicationContext.bindService(Intent().setComponent(SERVICE), connexion, Context.BIND_AUTO_CREATE)
        }.onFailure { AppLogger.w(TAG, "liaison à AllGo refusée : ${it.javaClass.simpleName} ${it.message}") }
            .getOrDefault(false)
        if (!ok) {
            AppLogger.w(TAG, "service AllGo ${SERVICE.flattenToShortString()} introuvable")
            return null
        }
        if (!latch.await(LIAISON_MS, TimeUnit.MILLISECONDS)) {
            AppLogger.w(TAG, "service AllGo : pas de réponse en $LIAISON_MS ms")
        }
        return binder
    }
}
