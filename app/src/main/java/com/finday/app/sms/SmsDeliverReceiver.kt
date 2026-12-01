package com.finday.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SubscriptionManager
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.finday.app.data.block.BlockRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Réception des SMS, réservée à l'application SMS par défaut (CDC 2, 7) :
 * Finday enregistre le message dans la base du système puis le notifie. Les
 * parties d'un SMS long arrivent ensemble et sont recollées ici.
 */
class SmsDeliverReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val parties = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }
            .getOrNull()?.filterNotNull().orEmpty()
        if (parties.isEmpty()) return
        var sim = intent.getIntExtra("subscription", -1)
        if (sim < 0) sim = intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, -1)
        val c = context.app
        val enCours = goAsync()
        c.scope.launch(Dispatchers.IO) {
            try {
                parties.groupBy { it.displayOriginatingAddress ?: it.originatingAddress.orEmpty() }
                    .forEach { (adresse, morceaux) ->
                        val corps = morceaux.joinToString("") { it.displayMessageBody ?: it.messageBody.orEmpty() }
                        val uri = c.sms.insertIncoming(adresse, corps, System.currentTimeMillis(), morceaux.first().timestampMillis, sim)
                        // Le journal note l'événement, jamais l'expéditeur ni le contenu (CDC 17).
                        Journal.event("sms-recu", if (uri != null) "enregistré" else "non enregistré")
                        val fil = uri?.let { c.sms.threadIdOf(it) }?.takeIf { it > 0 } ?: c.sms.threadIdFor(listOf(adresse))
                        val reglages = c.prefs.current()
                        when {
                            // Numéro bloqué : rangé dans les spams, sans notification (CDC 6).
                            c.blocks.isBlocked(adresse) -> if (fil > 0) c.sms.setSpam(listOf(fil), true)
                            reglages.spamFilter && c.contacts.lookup(adresse) == null &&
                                BlockRepository.matchesSpam(corps, c.db.spamWords().all().map { it.word }) -> Unit
                            else -> c.messageNotifier.notifyIncoming(fil, adresse)
                        }
                    }
            } catch (e: Exception) {
                Journal.error("sms-recu", e)
            } finally {
                enCours.finish()
            }
        }
    }
}
