package com.finday.app.telecom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.TelecomManager
import com.finday.app.app

/**
 * Avis d'appels manqués (CDC 4 bis, 13). Telecom le confie à l'application
 * Téléphone par défaut quand elle déclare ce récepteur ; sinon il affiche le
 * sien. Ainsi l'utilisateur ne reçoit jamais deux avis pour le même appel.
 * Récepteur séparé de [CallActionReceiver] : il doit être exporté pour le
 * système, alors que les actions Refuser et Raccrocher ne doivent pas l'être.
 */
class MissedCallsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION) return
        val container = context.app
        val count = intent.getIntExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 0)
        if (count <= 0) {
            container.callNotifier.cancelMissed()
            return
        }
        val number = intent.getStringExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER)
        val name = container.contacts.index.value.find(number)?.name
        container.callNotifier.notifyMissed(number, name, count)
    }
}
