package com.finday.app.sms

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.telephony.TelephonyManager
import com.finday.app.app
import com.finday.app.core.log.Journal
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
                    try {
                        c.smsSender.send(dest, texte, c.prefs.current().smsSubscriptionId)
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
