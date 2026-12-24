package com.finday.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.finday.app.core.ui.Actions
import com.finday.app.data.sms.SendResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Actions des notifications de messages : répondre, marquer comme lu, copier le code (CDC 13). */
class MessageActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val c = context.app
        val fil = intent.getLongExtra(MessageNotifier.EXTRA_THREAD, 0L)
        when (intent.action) {
            MessageNotifier.ACTION_COPY_CODE -> {
                // Copie immédiate sur le fil principal ; le code reste marqué sensible (CDC 17).
                intent.getStringExtra(MessageNotifier.EXTRA_CODE)?.let { Actions.copy(context, it, sensitive = true) }
            }
            MessageNotifier.ACTION_REPLY -> {
                val texte = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(MessageNotifier.KEY_REPLY)?.toString()?.trim()
                val adresse = intent.getStringExtra(MessageNotifier.EXTRA_ADDRESS)
                if (texte.isNullOrEmpty() || adresse.isNullOrBlank()) return
                val enCours = goAsync()
                c.scope.launch(Dispatchers.IO) {
                    try {
                        val resultat = c.smsSender.send(listOf(adresse), texte, c.prefs.current().smsSubscriptionId)
                        // La notification de la conversation est retirée dans tous les cas : sa saisie resterait
                        // sinon en attente. Un refus est signalé à sa place plutôt que de passer inaperçu.
                        c.messageNotifier.cancel(fil)
                        if (resultat == SendResult.Queued) {
                            if (fil > 0) c.sms.markRead(fil)
                        } else {
                            c.messageNotifier.notifySendFailedFil(fil)
                        }
                    } catch (e: Exception) {
                        Journal.error("reponse-notification", e)
                    } finally {
                        enCours.finish()
                    }
                }
            }
            MessageNotifier.ACTION_MARK_READ -> {
                val enCours = goAsync()
                c.scope.launch(Dispatchers.IO) {
                    try {
                        if (fil > 0) c.sms.markRead(fil)
                        c.messageNotifier.cancel(fil)
                    } catch (e: Exception) {
                        // Rôle SMS retiré entre-temps (SecurityException) : la notification reste, rien ne plante.
                        Journal.error("lu-notification", e)
                    } finally {
                        enCours.finish()
                    }
                }
            }
        }
    }
}
