package com.finday.app.data.backup

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.finday.app.Channels
import com.finday.app.MainActivity
import com.finday.app.NotificationIds
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.system.Perms
import java.util.concurrent.TimeUnit

/**
 * Rappel de sauvegarde périodique facultatif (CDC 16.1). Il ne fait que
 * comparer une date et afficher une notification : aucun envoi réseau, et
 * la sauvegarde elle-même reste un geste de l'utilisateur.
 */
class BackupReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val s = ctx.app.prefs.current()
        if (s.backupReminderDays <= 0) return Result.success()
        val echeance = s.lastBackupAt + TimeUnit.DAYS.toMillis(s.backupReminderDays.toLong())
        if (System.currentTimeMillis() < echeance) return Result.success()
        if (!Perms.granted(ctx, Perms.NOTIFICATIONS) || !NotificationManagerCompat.from(ctx).areNotificationsEnabled()) {
            return Result.success()
        }
        val ouvrir = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val texte = if (s.lastBackupAt == 0L) ctx.getString(R.string.backup_reminder_never) else ctx.getString(R.string.backup_reminder_text, s.backupReminderDays)
        val notif = NotificationCompat.Builder(ctx, Channels.BACKUP)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(ctx.getString(R.string.backup_reminder_title))
            .setContentText(texte)
            .setContentIntent(ouvrir)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(NotificationIds.BACKUP, notif) }
        return Result.success()
    }

    companion object {
        private const val NOM = "rappel-sauvegarde"

        /** Planifie ou annule le rappel selon le réglage ; un seul travail à la fois. */
        fun schedule(context: Context, days: Int) {
            val wm = WorkManager.getInstance(context)
            if (days <= 0) {
                wm.cancelUniqueWork(NOM)
                return
            }
            val requete = PeriodicWorkRequestBuilder<BackupReminderWorker>(1, TimeUnit.DAYS).build()
            wm.enqueueUniquePeriodicWork(NOM, ExistingPeriodicWorkPolicy.UPDATE, requete)
        }
    }
}
