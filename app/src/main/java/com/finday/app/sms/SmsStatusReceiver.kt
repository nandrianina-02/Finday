package com.finday.app.sms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SmsMessage
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.finday.app.sync.MoteurSync

/**
 * Retours d'envoi et de remise d'un SMS (CDC 7, 9). Un message découpé en
 * plusieurs parties est marqué échoué dès qu'une partie échoue, et envoyé
 * quand la dernière partie l'est.
 */
class SmsStatusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val uri = intent.data ?: return
        val container = context.app
        val part = intent.getIntExtra(EXTRA_PART, 0)
        val total = intent.getIntExtra(EXTRA_TOTAL, 1)
        when (intent.action) {
            ACTION_SENT -> {
                if (resultCode == Activity.RESULT_OK) {
                    if (part == total - 1) {
                        container.sms.updateMessage(uri, ContentValues().apply {
                            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT)
                        })
                    }
                } else {
                    Journal.event("envoi-sms", "échec code $resultCode")
                    container.smsSender.markFailed(uri, resultCode)
                    container.messageNotifier.notifySendFailed(uri)
                }
            }
            ACTION_DELIVERED -> {
                // Le statut est dans le PDU de rapport fourni par l'opérateur ;
                // sans PDU, on ne prétend rien (CDC 9).
                val pdu = intent.getByteArrayExtra("pdu") ?: return
                val format = intent.getStringExtra("format")
                val status = runCatching { SmsMessage.createFromPdu(pdu, format).status }.getOrNull() ?: return
                val valeur = when {
                    status == Telephony.Sms.STATUS_COMPLETE -> Telephony.Sms.STATUS_COMPLETE
                    status >= Telephony.Sms.STATUS_FAILED -> Telephony.Sms.STATUS_FAILED
                    status >= Telephony.Sms.STATUS_PENDING -> Telephony.Sms.STATUS_PENDING
                    else -> Telephony.Sms.STATUS_COMPLETE
                }
                if (part == total - 1 || valeur == Telephony.Sms.STATUS_FAILED) {
                    container.sms.updateMessage(uri, ContentValues().apply { put(Telephony.Sms.STATUS, valeur) })
                }
            }
        }
        // Envoyé, échoué ou remis : le web montre cet état sous la bulle, il doit l'apprendre même Finday fermée.
        MoteurSync.declencher(context)
    }

    companion object {
        const val ACTION_SENT = "com.finday.app.SMS_SENT"
        const val ACTION_DELIVERED = "com.finday.app.SMS_DELIVERED"
        const val EXTRA_PART = "part"
        const val EXTRA_TOTAL = "total"
    }
}
