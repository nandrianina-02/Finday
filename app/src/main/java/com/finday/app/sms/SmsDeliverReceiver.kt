package com.finday.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import android.provider.Telephony
import android.telephony.SubscriptionManager
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.block.BlockRepository
import com.finday.app.sync.MoteurSync
import com.finday.app.unichat.CodesVerification
import com.finday.app.unichat.EtatCompte
import com.finday.app.widget.FindayWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Réception des SMS, réservée à l'application SMS par défaut (CDC 2, 7) :
 * Finday enregistre le message dans la base du système puis le notifie. Les
 * parties d'un SMS long arrivent ensemble et sont recollées ici.
 *
 * Ce récepteur fonctionne aussi avant le premier déverrouillage qui suit un
 * redémarrage (CDC 19) : le message est alors enregistré et signalé sans
 * contenu, voir [LockedReception].
 */
class SmsDeliverReceiver : BroadcastReceiver() {

    /**
     * Écran de vérification fermé : le code reçu est vérifié tout de suite.
     * L'activation en un geste lit le code elle-même ; l'écran ouvert aussi,
     * et [CodesVerification.consommer] empêche un double envoi.
     */
    private fun verifierEnArrierePlan(context: Context, code: String) {
        val c = context.app
        // L'activation en un geste et l'écran de saisie visible prennent le code eux-mêmes.
        if (c.activation.enCours.value || CodesVerification.ecranVisible) return
        val etat = c.internet.etat.value
        if (etat !is EtatCompte.NumeroEnVerification && etat !is EtatCompte.CodeEnvoye) return
        if (!CodesVerification.consommer(code)) return
        c.scope.launch {
            runCatching {
                if (etat is EtatCompte.NumeroEnVerification) c.internet.verifierNumero(code) else c.internet.verifierCode(code)
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val parties = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }
            .getOrNull()?.filterNotNull().orEmpty()
        if (parties.isEmpty()) return
        var sim = intent.getIntExtra("subscription", -1)
        if (sim < 0) sim = intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, -1)
        val c = context.app
        val messages = parties.groupBy { it.displayOriginatingAddress ?: it.originatingAddress.orEmpty() }
            .map { (adresse, morceaux) ->
                Triple(adresse, morceaux.joinToString("") { it.displayMessageBody ?: it.messageBody.orEmpty() }, morceaux.first().timestampMillis)
            }
        val deverrouille = context.getSystemService(UserManager::class.java)?.isUserUnlocked != false
        val enCours = goAsync()
        c.scope.launch(Dispatchers.IO) {
            try {
                if (!deverrouille) {
                    LockedReception.receive(context, messages, sim)
                    return@launch
                }
                messages.forEach { (adresse, corps, envoi) ->
                    // Un essai par message : des SMS de plusieurs expéditeurs peuvent arriver dans le même
                    // intent, et le système ne range pas lui-même un SMS remis par SMS_DELIVER. Une erreur
                    // sur l'un (base, répertoire, notification) ne doit pas faire perdre les suivants.
                    try {
                        val uri = c.sms.insertIncoming(adresse, corps, System.currentTimeMillis(), envoi, sim)
                        // Le journal note l'événement, jamais l'expéditeur ni le contenu (CDC 17).
                        Journal.event("sms-recu", if (uri != null) "enregistré" else "non enregistré")
                        // Code de vérification du compte Internet : transmis dès la réception, sans attendre
                        // que la personne ouvre le message. Jamais journalisé (CDC 17).
                        CodesVerification.signaler(corps)?.let { code -> verifierEnArrierePlan(context, code) }
                        val fil = uri?.let { c.sms.threadIdOf(it) }?.takeIf { it > 0 } ?: c.sms.threadIdFor(listOf(adresse))
                        val reglages = c.prefs.current()
                        when {
                            // Numéro bloqué : rangé dans les spams, sans notification (CDC 6).
                            c.blocks.isBlocked(adresse) -> if (fil > 0) c.sms.setSpam(listOf(fil), true)
                            // Numéro absent du répertoire, si l'utilisateur l'a demandé (CDC 6) :
                            // jamais pour un service (expéditeur alphanumérique ou numéro court),
                            // et seulement si le répertoire est lisible, sinon tout serait inconnu.
                            reglages.unknownSmsToSpam && PhoneNumbers.isDialable(adresse) && !PhoneNumbers.isShortCode(adresse) &&
                                c.contacts.canRead() && c.contacts.lookup(adresse) == null -> if (fil > 0) c.sms.setSpam(listOf(fil), true)
                            reglages.spamFilter && c.contacts.lookup(adresse) == null &&
                                BlockRepository.matchesSpam(corps, c.db.spamWords().all().map { it.word }) -> Unit
                            else -> c.messageNotifier.notifyIncoming(fil, adresse)
                        }
                    } catch (e: Exception) {
                        Journal.error("sms-recu", e)
                    }
                }
                FindayWidget.refreshNow(context)
                // Finday fermée, les observateurs de la synchronisation web ne tournent pas : on la réveille ici.
                MoteurSync.declencher(context)
            } catch (e: Exception) {
                if (deverrouille) Journal.error("sms-recu", e)
            } finally {
                enCours.finish()
            }
        }
    }
}
