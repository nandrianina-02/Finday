package com.finday.app.data.birthdays

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.finday.app.MainActivity
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.system.Perms
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * Rappel quotidien des anniversaires (CDC V2, personnalisation) : vers 8 h,
 * une notification par contact dont c'est l'anniversaire, avec Appeler et
 * Écrire. Tout se fait sur le téléphone, sans réseau.
 */
class BirthdayWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val c = ctx.app
        if (!c.prefs.current().birthdayReminders) return Result.success()
        if (!Perms.granted(ctx, Perms.CONTACTS_READ) || !Perms.granted(ctx, Perms.NOTIFICATIONS)) return Result.success()
        val aujourdhui = LocalDate.now()
        c.contacts.birthdays()
            .filter { it.date.daysUntil(aujourdhui) == 0 }
            .forEach { notifier(ctx, it, aujourdhui) }
        return Result.success()
    }

    @SuppressLint("MissingPermission")
    private fun notifier(ctx: Context, b: Birthday, aujourdhui: LocalDate) {
        creerCanal(ctx)
        val code = (b.contactId % 100_000).toInt()
        fun activite(i: Intent, k: Int) = PendingIntent.getActivity(
            ctx, 500_000 + code * 3 + k,
            i.setClass(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val age = b.date.ageAtNext(aujourdhui)
        val texte = if (age != null) ctx.getString(R.string.contact_birthday_notif_age, age) else ctx.getString(R.string.contact_birthday_notif_text)
        val n = NotificationCompat.Builder(ctx, CANAL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(ctx, R.color.finday_bleu))
            .setContentTitle(ctx.getString(R.string.contact_birthday_notif_title, b.name))
            .setContentText(texte)
            .setAutoCancel(true)
            .setContentIntent(activite(Intent(MainActivity.ACTION_OPEN_CONTACTS), 0))
        val numero = b.number
        if (!numero.isNullOrBlank()) {
            // Ouvre le clavier ou la conversation déjà remplis : rien ne part sans un geste de l'utilisateur.
            n.addAction(0, ctx.getString(R.string.common_call), activite(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", numero, null)), 1))
            n.addAction(0, ctx.getString(R.string.contact_birthday_write), activite(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", numero, null)), 2))
        }
        runCatching { NotificationManagerCompat.from(ctx).notify(NOTIF_BASE + code, n.build()) }
    }

    companion object {
        private const val NOM = "anniversaires"
        private const val CANAL = "anniversaires"
        private const val NOTIF_BASE = 30_000

        /**
         * Canal propre aux anniversaires, créé à la première notification :
         * l'utilisateur peut le couper dans Android sans toucher aux messages.
         */
        private fun creerCanal(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CANAL) != null) return
            nm.createNotificationChannel(
                NotificationChannel(CANAL, ctx.getString(R.string.contact_birthday_channel), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }

        /**
         * Planifie le rappel quotidien, premier passage au prochain 8 h. Sans
         * effet s'il est déjà planifié : on peut l'appeler à chaque démarrage.
         */
        fun schedule(context: Context) {
            val maintenant = LocalDateTime.now()
            var prochain = maintenant.toLocalDate().atTime(LocalTime.of(8, 0))
            if (!prochain.isAfter(maintenant)) prochain = prochain.plusDays(1)
            val delai = Duration.between(maintenant, prochain).toMinutes().coerceAtLeast(1)
            val demande = PeriodicWorkRequestBuilder<BirthdayWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(delai, TimeUnit.MINUTES)
                .build()
            runCatching {
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(NOM, ExistingPeriodicWorkPolicy.KEEP, demande)
            }
        }
    }
}
