package com.finday.app.telecom

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.finday.app.Channels
import com.finday.app.MainActivity
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.ui.Actions
import com.finday.app.core.util.PhoneNumbers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Rappels d'appel : alarme atteinte (avis « Rappeler X »), Appeler, Plus tard
 * (une heure), et « Me rappeler dans 1 h » depuis l'avis d'appel manqué.
 */
class CallReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val c = context.app
        val enCours = goAsync()
        c.scope.launch(Dispatchers.IO) {
            try {
                when (intent.action) {
                    ACTION_FIRE -> {
                        val id = intent.getLongExtra(EXTRA_ID, 0L)
                        val r = c.db.callReminders().get(id) ?: return@launch
                        c.db.callReminders().delete(id)
                        afficher(context, r.id, r.number)
                    }
                    ACTION_CALL -> {
                        val numero = intent.getStringExtra(EXTRA_NUMBER) ?: return@launch
                        NotificationManagerCompat.from(context).cancel(idAvis(intent.getLongExtra(EXTRA_ID, 0L)))
                        Actions.placeCall(context, numero)
                    }
                    ACTION_SNOOZE, ACTION_REMIND_LATER -> {
                        val numero = intent.getStringExtra(EXTRA_NUMBER) ?: return@launch
                        if (intent.action == ACTION_SNOOZE) {
                            NotificationManagerCompat.from(context).cancel(idAvis(intent.getLongExtra(EXTRA_ID, 0L)))
                        } else {
                            c.callNotifier.cancelMissed()
                        }
                        CallReminders.schedule(context, numero, System.currentTimeMillis() + UNE_HEURE)
                    }
                }
            } finally {
                enCours.finish()
            }
        }
    }

    private fun idAvis(id: Long): Int = com.finday.app.NotificationIds.callReminder(id)

    private fun afficher(context: Context, id: Long, numero: String) {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        val nom = context.app.contacts.index.value.find(numero)?.name ?: PhoneNumbers.pretty(numero)
        fun action(a: String, code: Int): PendingIntent = PendingIntent.getBroadcast(
            context, code,
            Intent(context, CallReminderReceiver::class.java).setAction(a).putExtra(EXTRA_ID, id).putExtra(EXTRA_NUMBER, numero),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, Channels.MISSED_CALLS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.call_reminder_notif_title, nom))
            .setContentText(context.getString(R.string.call_reminder_notif_text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context, (id % 10_000).toInt() + 70_000, MainActivity.callsIntent(context),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .addAction(0, context.getString(R.string.common_call), action(ACTION_CALL, (id % 10_000).toInt() + 80_000))
            .addAction(0, context.getString(R.string.call_reminder_snooze), action(ACTION_SNOOZE, (id % 10_000).toInt() + 90_000))
            .build()
        runCatching { nm.notify(idAvis(id), n) }
    }

    companion object {
        const val ACTION_FIRE = "com.finday.app.reminder.FIRE"
        const val ACTION_CALL = "com.finday.app.reminder.CALL"
        const val ACTION_SNOOZE = "com.finday.app.reminder.SNOOZE"
        const val ACTION_REMIND_LATER = "com.finday.app.reminder.LATER"
        const val EXTRA_ID = "id"
        const val EXTRA_NUMBER = "number"
        private const val UNE_HEURE = 60 * 60 * 1000L
    }
}
