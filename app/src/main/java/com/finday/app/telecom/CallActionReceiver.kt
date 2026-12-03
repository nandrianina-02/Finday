package com.finday.app.telecom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.finday.app.app
import com.finday.app.core.ui.Actions

/**
 * Actions des notifications d'appel (CDC 4 bis, 13). Répondre passe par
 * l'activité d'appel ; ici, seulement ce qui n'ouvre pas d'écran.
 */
class CallActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val container = context.app
        when (intent.action) {
            ACTION_DECLINE -> CallManager.reject()
            ACTION_HANGUP -> CallManager.hangup()
            ACTION_CLEAR_REFUSED -> container.callNotifier.clearRefused()
            ACTION_CALLBACK -> {
                container.callNotifier.cancelMissed()
                val number = intent.getStringExtra(EXTRA_NUMBER) ?: return
                Actions.placeCall(context, number)
            }
        }
    }

    companion object {
        const val ACTION_DECLINE = "com.finday.app.call.DECLINE"
        const val ACTION_HANGUP = "com.finday.app.call.HANGUP"
        const val ACTION_CALLBACK = "com.finday.app.call.CALLBACK"
        const val ACTION_CLEAR_REFUSED = "com.finday.app.call.CLEAR_REFUSED"
        const val EXTRA_NUMBER = "number"
    }
}
