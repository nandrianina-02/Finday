package com.finday.app.appels

import android.content.Context
import android.net.Uri
import android.telecom.DisconnectCause
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallControlResult
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallEndpointCompat
import androidx.core.telecom.CallsManager
import com.finday.app.core.log.Journal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Déclare l'appel Internet à Android par Core-Telecom (lot 2). Un appel
 * « autogéré » donne à Finday le droit de sonner et d'ouvrir son écran
 * application fermée, et Android sait qu'une communication est en cours : un
 * appel téléphonique qui arrive n'écrase pas l'audio sans prévenir.
 *
 * Les appels autogérés ne sont pas montrés à l'application Téléphone par défaut
 * (donc pas à `FindayInCallService`) : l'écran d'un appel Internet reste
 * [AppelActivity]. Si Android refuse la déclaration, l'appel continue sans elle :
 * le service de premier plan suffit à le tenir en vie.
 *
 * Lot 3 : quand l'appel est déclaré, Android propose les sorties audio (points
 * de terminaison : écouteur, haut-parleur, casque, Bluetooth) et c'est lui qui
 * route le son ; sinon [AudioAppel] s'en charge. L'appel déclare aussi qu'il
 * peut être mis en attente : un appel téléphonique qui arrive le suspend au
 * lieu de le couper.
 */
class TelecomAppel(
    private val contexte: Context,
    /** Android (casque Bluetooth, voiture) répond à l'appel. */
    private val surReponse: () -> Unit,
    /** Android met fin à l'appel (autre appel prioritaire, casque). */
    private val surFin: () -> Unit,
    /** Android met l'appel en attente (vrai) ou le reprend (faux). */
    private val surAttente: (Boolean) -> Unit = {},
    /** Les sorties audio proposées ou la sortie courante ont changé. */
    private val surSorties: () -> Unit = {},
) {
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val gestion by lazy { CallsManager(contexte.applicationContext) }
    private var enregistre = false

    @Volatile
    private var controle: CallControlScope? = null
    private var tache: Job? = null
    private var fin: CompletableDeferred<Unit>? = null

    @Volatile
    private var dispo: List<CallEndpointCompat> = emptyList()
    @Volatile
    private var courant: CallEndpointCompat? = null

    /** Vrai tant qu'Android a accepté l'appel : le son est alors routé par lui. */
    val declare: Boolean get() = controle != null

    /** Sorties proposées par Android pour cet appel. */
    fun sortiesDisponibles(): Set<TypeSortie> = dispo.mapNotNull { typeSortie(it.type) }.toSet()

    fun sortieCourante(): TypeSortie? = courant?.let { typeSortie(it.type) }

    /** Demande à Android de router le son vers [sortie]. Faux si elle n'est pas proposée ou si Android refuse. */
    suspend fun choisirSortie(sortie: TypeSortie): Boolean {
        val c = controle ?: return false
        val cible = dispo.firstOrNull { typeSortie(it.type) == sortie } ?: return false
        return runCatching { c.requestEndpointChange(cible) is CallControlResult.Success }.getOrDefault(false)
    }

    private fun typeSortie(type: Int): TypeSortie? = when (type) {
        CallEndpointCompat.TYPE_EARPIECE -> TypeSortie.ECOUTEUR
        CallEndpointCompat.TYPE_SPEAKER -> TypeSortie.HAUT_PARLEUR
        CallEndpointCompat.TYPE_WIRED_HEADSET -> TypeSortie.CASQUE_FILAIRE
        CallEndpointCompat.TYPE_BLUETOOTH -> TypeSortie.BLUETOOTH
        else -> null
    }

    /** Déclare un appel ; sans effet sur l'appel lui-même si Android le refuse. */
    fun declarer(id: String, nom: String, entrant: Boolean) {
        liberer()
        val termine = CompletableDeferred<Unit>()
        fin = termine
        tache = portee.launch {
            // Portée de CET appel : la fin d'une déclaration précédente ne doit pas effacer celle du suivant.
            var celleCi: CallControlScope? = null
            try {
                if (!enregistre) {
                    gestion.registerAppWithTelecom(CallsManager.CAPABILITY_BASELINE)
                    enregistre = true
                }
                val attributs = CallAttributesCompat(
                    nom,
                    // Adresse sans donnée personnelle : seul l'identifiant de l'appel y figure.
                    Uri.fromParts("sip", "$id@finday", null),
                    if (entrant) CallAttributesCompat.DIRECTION_INCOMING else CallAttributesCompat.DIRECTION_OUTGOING,
                    CallAttributesCompat.CALL_TYPE_AUDIO_CALL,
                    // Mise en attente permise : un appel téléphonique entrant suspend celui-ci au lieu de le couper.
                    CallAttributesCompat.SUPPORTS_SET_INACTIVE,
                )
                gestion.addCall(
                    attributs,
                    { surReponse() },
                    { surFin() },
                    { surAttente(false) },
                    { surAttente(true) },
                ) {
                    celleCi = this
                    controle = this
                    launch { availableEndpoints.collect { dispo = it; surSorties() } }
                    launch { currentCallEndpoint.collect { courant = it; surSorties() } }
                    // Le bloc n'est pas suspendu : un enfant garde l'appel ouvert jusqu'à ce que Finday le termine ou que le système le coupe.
                    launch { termine.await() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Journal.event("appel_internet_telecom", "refuse")
            } finally {
                // Un nouvel appel a pu être déclaré pendant que celui-ci se terminait : on ne
                // remet à zéro que ce qui lui appartient, sinon le suivant perdait son routage audio.
                if (controle === celleCi) {
                    controle = null
                    dispo = emptyList()
                    courant = null
                }
            }
        }
    }

    /** L'appel entrant est accepté par la personne : Android le passe en cours. */
    fun repondu() {
        portee.launch { runCatching { controle?.answer(CallAttributesCompat.CALL_TYPE_AUDIO_CALL) } }
    }

    /** La voix est établie : l'appel sortant devient actif pour Android. */
    fun actif() {
        portee.launch { runCatching { controle?.setActive() } }
    }

    /** Informe Android que l'appel est en attente (vrai) ou repris (faux), quand c'est Finday qui le décide. */
    fun attente(enAttente: Boolean) {
        portee.launch { runCatching { if (enAttente) controle?.setInactive() else controle?.setActive() } }
    }

    /** Termine l'appel côté Android, quelle qu'en soit l'issue. */
    fun terminer() {
        val c = controle
        val f = fin
        fin = null
        tache = null
        portee.launch {
            runCatching { c?.disconnect(DisconnectCause(DisconnectCause.LOCAL)) }
            f?.complete(Unit)
        }
    }

    /** Abandonne une déclaration restée ouverte (nouvel appel avant la fin de la précédente). */
    private fun liberer() {
        fin?.complete(Unit)
        fin = null
        tache = null
    }
}
