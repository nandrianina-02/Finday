package com.finday.app.sms

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.finday.app.Channels
import com.finday.app.MainActivity
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.finday.app.core.theme.CouleurNotification
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Heure d'un message programmé atteinte : Finday l'envoie (envoi programmé). */
class ScheduledSendReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val id = intent.getLongExtra(EXTRA_ID, 0L)
        if (id <= 0) return
        val c = context.app
        val enCours = goAsync()
        c.scope.launch(Dispatchers.IO) {
            var fil: Long? = null
            try {
                val message = c.db.scheduled().get(id)
                fil = message?.threadId
                val ok = c.scheduled.envoyer(id)
                // L'envoi quitte la liste des programmés : Finday sur le web doit le voir, même application fermée.
                com.finday.app.sync.MoteurSync.declencher(context)
                // Un envoi programmé qui échoue doit se voir : l'utilisateur n'est pas devant l'écran.
                if (!ok && fil != null) notifierEchec(context, fil)
            } catch (e: Exception) {
                // Base illisible ou rôle SMS retiré depuis la programmation : l'échec se voit quand même.
                Journal.error("envoi-programme", e)
                fil?.let { runCatching { notifierEchec(context, it) } }
            } finally {
                enCours.finish()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun notifierEchec(context: Context, threadId: Long) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val ouvrir = PendingIntent.getActivity(
            context, (threadId % 100_000).toInt() + 300_000,
            MainActivity.threadIntent(context, threadId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, Channels.SENDING)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(CouleurNotification.argb(context))
            .setContentTitle(context.getString(R.string.msg_scheduled_failed_title))
            .setContentText(context.getString(R.string.msg_scheduled_failed_text))
            .setAutoCancel(true)
            .setContentIntent(ouvrir)
            .build()
        NotificationManagerCompat.from(context).notify(com.finday.app.NotificationIds.SEND_FAILED, n)
    }

    companion object {
        const val ACTION = "com.finday.app.SCHEDULED_SEND"
        const val EXTRA_ID = "id"
    }
}

/**
 * Après un redémarrage, une mise à jour de Finday ou un changement d'heure,
 * les alarmes des messages programmés sont reposées.
 */
class ScheduleRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val c = context.app
        val enCours = goAsync()
        c.scope.launch(Dispatchers.IO) {
            try {
                c.scheduled.rearmAll()
                // Les rappels « Me rappeler de rappeler » suivent la même règle.
                com.finday.app.telecom.CallReminders.rearmAll(context)
            } catch (e: Exception) {
                Journal.error("envoi-programme-alarmes", e)
            } finally {
                enCours.finish()
            }
        }
    }
}
