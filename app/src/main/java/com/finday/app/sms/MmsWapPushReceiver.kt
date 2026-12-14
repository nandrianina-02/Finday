package com.finday.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SubscriptionManager
import com.finday.app.app
import com.finday.app.core.log.Journal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Avis de MMS (WAP push), réservé à l'application SMS par défaut. L'avis est
 * rangé dans la base puis téléchargé selon le réglage (CDC 8) ; sans
 * téléchargement automatique, la discussion propose de le faire.
 */
class MmsWapPushReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val data = intent.getByteArrayExtra("data") ?: return
        val subId = intent.getIntExtra("subscription", intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, -1))
        val c = context.app
        val enCours = goAsync()
        c.scope.launch(Dispatchers.IO) {
            try {
                val (id, thread) = c.mms.onNotification(data, subId) ?: return@launch
                Journal.event("mms-avis", "reçu")
                val de = c.sms.addressesOf(thread).firstOrNull().orEmpty()
                if (c.blocks.isBlocked(de)) {
                    c.sms.setSpam(listOf(thread), true)
                    return@launch
                }
                // Avec téléchargement automatique, on notifie une fois le MMS arrivé.
                if (!(c.mms.shouldAutoDownload() && c.mms.download(id))) {
                    c.messageNotifier.notifyIncoming(thread, de)
                }
            } catch (e: Exception) {
                // SQLiteException, ou SecurityException si le rôle SMS a été retiré entre-temps.
                Journal.error("mms-avis", e)
            } finally {
                enCours.finish()
            }
        }
    }
}
