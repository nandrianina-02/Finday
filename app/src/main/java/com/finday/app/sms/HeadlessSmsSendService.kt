package com.finday.app.sms

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.telephony.TelephonyManager
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.finday.app.core.system.Roles
import com.finday.app.data.sms.SendResult
import kotlinx.coroutines.launch

/**
 * Réponse par SMS depuis l'écran d'appel entrant d'Android (« Répondre par
 * message »). Exigé de toute application SMS par défaut (CDC 2, 4 bis).
 */
class HeadlessSmsSendService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == TelephonyManager.ACTION_RESPOND_VIA_MESSAGE) {
            val texte = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
            val dest = intent.data?.schemeSpecificPart?.substringBefore('?')
                ?.split(',', ';')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            if (!texte.isNullOrEmpty() && dest.isNotEmpty()) {
                val c = app
                c.scope.launch {
                    // La personne a quitté l'écran d'appel en croyant sa réponse partie : un refus
                    // (autorisation retirée, réseau absent) doit le lui dire plutôt que se perdre (CDC 7).
                    val resultat: SendResult? = try {
                        c.smsSender.send(dest, texte, c.prefs.current().smsSubscriptionId)
                    } catch (e: Exception) {
                        Journal.error("reponse-appel", e)
                        null
                    }
                    try {
                        if (resultat != SendResult.Queued) {
                            // Avec le rôle, un échec de transmission laisse le message échoué dans sa
                            // conversation : l'avis l'ouvre. Sinon rien n'a été écrit, et on ne crée pas
                            // une conversation vide pour autant : l'avis ouvre la liste.
                            val range = resultat is SendResult.Failed && Roles.isDefaultSms(this@HeadlessSmsSendService)
                            c.messageNotifier.notifySendFailedFil(if (range) c.sms.threadIdFor(dest) else 0L)
                        }
                    } catch (e: Exception) {
                        Journal.error("reponse-appel", e)
                    } finally {
                        stopSelf(startId)
                    }
                }
                return START_NOT_STICKY
            }
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }
}
