package com.finday.app.telecom

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.finday.app.Channels
import com.finday.app.MainActivity
import com.finday.app.NotificationIds
import com.finday.app.R
import com.finday.app.core.util.PhoneNumbers

/**
 * Notifications liées aux appels (CDC 4 bis, 13) : appel entrant en plein
 * écran, appel en cours, appels manqués. Chacune sur son propre canal.
 */
class CallNotifier(private val context: Context) {

    private companion object {
        const val NOTIFICATION_REFUSED = NotificationIds.CALL_REFUSED
    }

    private val nm = NotificationManagerCompat.from(context)

    private fun activityIntent(answer: Boolean = false): PendingIntent {
        val i = Intent(context, InCallActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        if (answer) i.action = InCallActivity.ACTION_ANSWER
        return PendingIntent.getActivity(
            context, if (answer) 31 else 30, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun broadcast(action: String, code: Int, number: String? = null): PendingIntent =
        PendingIntent.getBroadcast(
            context, code,
            Intent(context, CallActionReceiver::class.java).setAction(action).apply {
                if (number != null) putExtra(CallActionReceiver.EXTRA_NUMBER, number)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun label(name: String?, number: String, hidden: Boolean): String = when {
        hidden -> context.getString(R.string.common_private_number)
        !name.isNullOrBlank() -> name
        else -> PhoneNumbers.pretty(number)
    }

    @SuppressLint("MissingPermission")
    private fun post(id: Int, n: Notification) {
        if (!nm.areNotificationsEnabled()) return
        runCatching { nm.notify(id, n) }
    }

    /**
     * Appel entrant : la notification porte l'intention plein écran. Android
     * l'ouvre directement sur l'écran verrouillé ou éteint, et l'affiche en
     * bandeau quand le téléphone est utilisé (CDC 4 bis).
     */
    fun notifyIncoming(info: CallInfo, name: String?) {
        val titre = label(name, info.number, info.isHidden)
        val numero = info.number.takeIf { !info.isHidden }
        val photo = numero?.let { com.finday.app.core.appel.IconeAppel.pour(context, listOf(com.finday.app.core.appel.PhotosAppel.cleTelephone(it)), it) }
        val personne = com.finday.app.core.appel.IconeAppel.personne(titre, photo)
        val plein = activityIntent()
        val n = NotificationCompat.Builder(context, Channels.INCOMING_CALLS)
            .setLargeIcon(photo)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(titre)
            .setContentText(context.getString(R.string.call_incoming))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(plein)
            .setFullScreenIntent(plein, true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setStyle(
                NotificationCompat.CallStyle.forIncomingCall(
                    personne,
                    broadcast(CallActionReceiver.ACTION_DECLINE, 32),
                    activityIntent(answer = true),
                ),
            )
            .build()
        post(NotificationIds.INCOMING_CALL, n)
    }

    /**
     * Appel en cours : notification ordinaire (pas de CallStyle, qui exige un
     * service au premier plan ou une intention plein écran sur Android 12+),
     * avec chronomètre et bouton Raccrocher.
     */
    fun notifyOngoing(info: CallInfo, name: String?) {
        nm.cancel(NotificationIds.INCOMING_CALL)
        val titre = label(name, info.number, info.isHidden)
        val texte = when {
            info.isHolding -> context.getString(R.string.call_on_hold)
            info.isDialing -> context.getString(R.string.call_dialing)
            else -> context.getString(R.string.call_ongoing_notification)
        }
        val b = NotificationCompat.Builder(context, Channels.ONGOING_CALLS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(titre)
            .setContentText(texte)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(activityIntent())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(0, context.getString(R.string.call_hangup), broadcast(CallActionReceiver.ACTION_HANGUP, 33))
        if (info.connectTime > 0 && info.isActive) {
            b.setUsesChronometer(true).setWhen(info.connectTime).setShowWhen(true)
        }
        post(NotificationIds.ONGOING_CALL, b.build())
    }

    fun cancelCall() {
        nm.cancel(NotificationIds.INCOMING_CALL)
        nm.cancel(NotificationIds.ONGOING_CALL)
    }

    /**
     * Appels manqués (CDC 4 bis) : une seule notification qui se met à jour,
     * avec Rappeler et Message pour le dernier numéro. Le message ouvre
     * directement Finday (pas de relais par un récepteur, interdit depuis
     * Android 12 pour lancer une activité).
     */
    fun notifyMissed(number: String?, name: String?, count: Int) {
        com.finday.app.widget.FindayWidget.refresh(context, 500)
        val n = count.coerceAtLeast(1)
        val qui = if (number.isNullOrBlank()) context.getString(R.string.common_private_number) else name ?: PhoneNumbers.pretty(number)
        val b = NotificationCompat.Builder(context, Channels.MISSED_CALLS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (n == 1) context.getString(R.string.call_missed_one) else context.getString(R.string.call_missed_many, n))
            .setContentText(if (n == 1) qui else context.getString(R.string.call_missed_last, qui))
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setAutoCancel(true)
            .setNumber(n)
            .setContentIntent(
                PendingIntent.getActivity(
                    context, 34, MainActivity.callsIntent(context),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        if (!number.isNullOrBlank() && PhoneNumbers.isDialable(number)) {
            b.addAction(0, context.getString(R.string.call_callback), broadcast(CallActionReceiver.ACTION_CALLBACK, 35, number))
            val sms = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
                .setClass(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            b.addAction(
                0, context.getString(R.string.common_message),
                PendingIntent.getActivity(context, 36, sms, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
            // « Me rappeler de rappeler » directement depuis l'avis (dans une heure).
            b.addAction(
                0, context.getString(R.string.call_remind_in_hour_short),
                PendingIntent.getBroadcast(
                    context, 39,
                    Intent(context, CallReminderReceiver::class.java)
                        .setAction(CallReminderReceiver.ACTION_REMIND_LATER)
                        .putExtra(CallReminderReceiver.EXTRA_NUMBER, number),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        }
        post(NotificationIds.MISSED_CALLS, b.build())
    }

    /** Derniers appels refusés d'office, pour un avis regroupé. */
    private val refusRecents = ArrayDeque<String>()

    /**
     * Appel refusé par le blocage avancé : un seul avis discret qui se met à
     * jour (canal des appels manqués, sans son). Il n'existe que si un
     * blocage est activé : couper le réglage supprime aussi l'avis.
     */
    fun notifyRefused(label: String) {
        refusRecents.addFirst(label)
        while (refusRecents.size > 5) refusRecents.removeLast()
        val n = refusRecents.size
        val style = NotificationCompat.InboxStyle()
        refusRecents.forEach { style.addLine(it) }
        val b = NotificationCompat.Builder(context, Channels.MISSED_CALLS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.call_refused_title))
            .setContentText(if (n == 1) label else context.getString(R.string.call_refused_count, n))
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setSilent(true)
            .setAutoCancel(true)
            .setNumber(n)
            .setDeleteIntent(broadcast(CallActionReceiver.ACTION_CLEAR_REFUSED, 37))
            .setContentIntent(
                PendingIntent.getActivity(
                    context, 38, MainActivity.callsIntent(context),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        post(NOTIFICATION_REFUSED, b.build())
    }

    fun clearRefused() {
        refusRecents.clear()
        nm.cancel(NOTIFICATION_REFUSED)
    }

    fun cancelMissed() {
        nm.cancel(NotificationIds.MISSED_CALLS)
        // Journal consulté : le widget retire les appels manqués (CDC 19).
        com.finday.app.widget.FindayWidget.refresh(context, 1_500)
    }
}
