package com.finday.app.appels

import android.content.Context
import android.net.Uri
import android.telecom.DisconnectCause
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallControlScope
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
 * L'audio reste géré par [AudioAppel] ; le choix du Bluetooth et du
 * haut-parleur par les points de terminaison Core-Telecom est prévu au lot 3.
 */
class TelecomAppel(
    private val contexte: Context,
    /** Android (casque Bluetooth, voiture) répond à l'appel. */
    private val surReponse: () -> Unit,
    /** Android met fin à l'appel (autre appel prioritaire, casque). */
    private val surFin: () -> Unit,
) {
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val gestion by lazy { CallsManager(contexte.applicationContext) }
    private var enregistre = false

    @Volatile
    private var controle: CallControlScope? = null
    private var tache: Job? = null
    private var fin: CompletableDeferred<Unit>? = null

    /** Déclare un appel ; sans effet sur l'appel lui-même si Android le refuse. */
    fun declarer(id: String, nom: String, entrant: Boolean) {
        liberer()
        val termine = CompletableDeferred<Unit>()
        fin = termine
        tache = portee.launch {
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
                    // Pas de mise en attente : un autre appel prioritaire met fin à celui-ci.
                    0,
                )
                gestion.addCall(
                    attributs,
                    { surReponse() },
                    { surFin() },
                    { },
                    { },
                ) {
                    controle = this
                    // Le bloc n'est pas suspendu : un enfant garde l'appel ouvert jusqu'à ce que Finday le termine ou que le système le coupe.
                    launch { termine.await() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Journal.event("appel_internet_telecom", "refuse")
            } finally {
                controle = null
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
