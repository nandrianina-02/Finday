package com.finday.app.sms

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.finday.app.Channels
import com.finday.app.MainActivity
import com.finday.app.NotificationIds
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.theme.CouleurNotification
import com.finday.app.core.util.Otp
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.sms.Box
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Notifications de messages (CDC 13) : une par conversation, au style
 * « messagerie » d'Android, avec réponse directe, marquage comme lu et copie
 * du code à usage unique. Le texte n'apparaît ni sur l'écran verrouillé ni
 * dans l'aperçu si l'utilisateur l'a choisi (CDC 17).
 */
class MessageNotifier(private val context: Context) {

    private val nm = NotificationManagerCompat.from(context)

    private fun canPost(): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            nm.areNotificationsEnabled()

    private fun couleur(): Int = CouleurNotification.argb(context)

    private fun ouvrir(threadId: Long): PendingIntent =
        PendingIntent.getActivity(
            context,
            requestCode(threadId, 0),
            MainActivity.threadIntent(context, threadId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun action(action: String, threadId: Long, k: Int, mutable: Boolean, extras: Intent.() -> Unit = {}): PendingIntent {
        val i = Intent(context, MessageActionReceiver::class.java)
            .setAction(action)
            .putExtra(EXTRA_THREAD, threadId)
            .apply(extras)
        val drapeau = if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, requestCode(threadId, k), i, PendingIntent.FLAG_UPDATE_CURRENT or drapeau)
    }

    /** Version publique, sans contenu, affichée sur l'écran verrouillé. */
    private fun versionPublique(channel: String) =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(couleur())
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.msg_notif_new_message))
            .build()

    /**
     * Notifie les messages non lus d'une conversation. Rien n'est affiché si
     * l'utilisateur est déjà en train de la lire.
     */
    @SuppressLint("MissingPermission")
    suspend fun notifyIncoming(threadId: Long, address: String) {
        if (threadId > 0 && threadId == activeThreadId) return
        if (!canPost()) return
        val c = context.app
        val reglages = c.prefs.current()
        // Conversation privée : ni nom ni contenu dans la notification ;
        // conversation en sourdine : notification silencieuse.
        val prive = threadId > 0 && c.sms.isHidden(threadId)
        val sourdine = threadId > 0 && c.sms.isMuted(threadId)
        val contact = if (prive) null else c.contacts.lookup(address)
        val nom = if (prive) context.getString(R.string.app_name) else contact?.name ?: PhoneNumbers.pretty(address)
        val nonLus = withContext(Dispatchers.IO) {
            if (threadId > 0) c.sms.loadMessages(threadId, 12).orEmpty() else emptyList()
        }.filter { it.box == Box.RECEIVED && !it.read }.take(6).reversed()
        val dernier = nonLus.lastOrNull()
        val code = Otp.extract(dernier?.body)
        val masque = context.getString(R.string.msg_notif_new_message)
        val mms = context.getString(R.string.msg_preview_attachment)

        val expediteur = Person.Builder().setName(nom).setKey(PhoneNumbers.key(address)).build()
        val moi = Person.Builder().setName(context.getString(R.string.msg_notif_me)).build()
        val style = NotificationCompat.MessagingStyle(moi)
        if (nonLus.isEmpty()) {
            style.addMessage(masque, System.currentTimeMillis(), expediteur)
        } else {
            nonLus.forEach { m ->
                val texte = when {
                    prive || !reglages.notificationPreview -> masque
                    m.body.isBlank() -> mms
                    else -> m.body
                }
                style.addMessage(texte, m.date, expediteur)
            }
        }

        val canalPropre = canalConversation(threadId)
        val canal = when {
            code != null && !prive -> Channels.CODES
            canalPropre != null && !prive -> canalPropre
            else -> Channels.MESSAGES
        }
        val b = NotificationCompat.Builder(context, canal)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(couleur())
            .setStyle(style)
            .setContentTitle(nom)
            .setContentText(if (reglages.notificationPreview && !prive) dernier?.body ?: masque else masque)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(ouvrir(threadId))
            .setWhen(dernier?.date ?: System.currentTimeMillis())
            .setShowWhen(true)
            .setNumber(nonLus.size)
            .setVisibility(if (reglages.showOnLockScreen) NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(versionPublique(canal))
            .setSilent(sourdine)

        if (PhoneNumbers.isDialable(address) && !prive) {
            val saisie = RemoteInput.Builder(KEY_REPLY)
                .setLabel(context.getString(R.string.msg_notif_reply_hint))
                .build()
            val repondre = action(ACTION_REPLY, threadId, 1, mutable = true) { putExtra(EXTRA_ADDRESS, address) }
            b.addAction(
                NotificationCompat.Action.Builder(0, context.getString(R.string.msg_notif_reply), repondre)
                    .addRemoteInput(saisie)
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                    .setShowsUserInterface(false)
                    .setAllowGeneratedReplies(true)
                    .build(),
            )
        }
        if (threadId > 0) {
            b.addAction(
                NotificationCompat.Action.Builder(0, context.getString(R.string.msg_mark_read), action(ACTION_MARK_READ, threadId, 2, mutable = false))
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                    .setShowsUserInterface(false)
                    .build(),
            )
        }
        if (code != null && reglages.otpInNotification && !prive) {
            b.addAction(
                NotificationCompat.Action.Builder(
                    0,
                    context.getString(R.string.msg_copy_code),
                    action(ACTION_COPY_CODE, threadId, 3, mutable = false) { putExtra(EXTRA_CODE, code) },
                ).setShowsUserInterface(false).build(),
            )
        }
        nm.notify(NotificationIds.conversation(threadId), b.build())
    }

    /** Échec d'envoi signalé par Android ou l'opérateur (CDC 7). */
    fun notifySendFailed(uri: Uri) {
        if (!canPost()) return
        notifySendFailedFil(runCatching { context.app.sms.threadIdOf(uri) }.getOrDefault(0L))
    }

    /**
     * Même avis quand seule la conversation est connue : réponse écrite depuis une
     * notification que l'envoi a refusée (autorisation retirée, réseau absent). Sans
     * lui, la réponse disparaissait sans que rien ne le dise (CDC 7).
     */
    @SuppressLint("MissingPermission")
    fun notifySendFailedFil(threadId: Long) {
        if (!canPost()) return
        if (threadId > 0 && threadId == activeThreadId) return
        val n = NotificationCompat.Builder(context, Channels.SENDING)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(couleur())
            .setContentTitle(context.getString(R.string.msg_notif_failed_title))
            .setContentText(context.getString(R.string.msg_notif_failed_text))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setAutoCancel(true)
            .setContentIntent(ouvrir(threadId))
            .build()
        nm.notify(NotificationIds.SEND_FAILED, n)
    }

    /**
     * MMS dont le téléchargement a échoué : la discussion permet de réessayer
     * (CDC 8). On rappelle que les MMS passent par les données mobiles.
     */
    @SuppressLint("MissingPermission")
    suspend fun notifyMmsFailed(notificationId: Long) {
        if (!canPost()) return
        val c = context.app
        val thread = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.query(
                    Uri.parse("content://mms/$notificationId"), arrayOf("thread_id"), null, null, null,
                )?.use { if (it.moveToFirst()) it.getLong(0) else 0L }
            }.getOrNull() ?: 0L
        }
        val address = if (thread > 0) c.sms.addressesOf(thread).firstOrNull() else null
        val nom = address?.let { a -> c.contacts.lookup(a)?.name ?: PhoneNumbers.pretty(a) }
        val texte = context.getString(
            if (c.mms.mobileDataEnabled()) R.string.msg_mms_failed_text else R.string.msg_mms_failed_no_data,
        )
        val n = NotificationCompat.Builder(context, Channels.MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(couleur())
            .setContentTitle(if (nom != null) context.getString(R.string.msg_mms_failed_from, nom) else context.getString(R.string.msg_mms_failed_title))
            .setContentText(texte)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texte))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setAutoCancel(true)
            .setContentIntent(ouvrir(thread))
            .build()
        nm.notify(NOTIFICATION_MMS, n)
    }

    /** Canal propre à une conversation (Android 11 et suivants), s'il a été créé. */
    private fun canalConversation(threadId: Long): String? {
        if (Build.VERSION.SDK_INT < 30 || threadId <= 0) return null
        val id = CHANNEL_PREFIX + threadId
        return id.takeIf { nm.getNotificationChannel(it) != null }
    }

    /**
     * Réglage du son d'une conversation. Sur Android 11 et suivants, Finday
     * crée un canal propre à la conversation, rattaché au canal Messages :
     * l'utilisateur y choisit sa sonnerie dans les réglages d'Android. Avant
     * Android 11, le réglage commun du canal Messages est ouvert.
     */
    fun conversationSoundIntent(threadId: Long, name: String): Intent {
        val canal = if (Build.VERSION.SDK_INT >= 30 && threadId > 0) {
            val id = CHANNEL_PREFIX + threadId
            if (nm.getNotificationChannel(id) == null) {
                val parent = nm.getNotificationChannel(Channels.MESSAGES)
                val nouveau = android.app.NotificationChannel(id, name, android.app.NotificationManager.IMPORTANCE_HIGH).apply {
                    setConversationId(Channels.MESSAGES, threadId.toString())
                    parent?.let { p ->
                        setSound(p.sound, p.audioAttributes)
                        enableVibration(p.shouldVibrate())
                    }
                }
                nm.createNotificationChannel(nouveau)
            }
            id
        } else {
            Channels.MESSAGES
        }
        return Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, canal)
            .apply {
                if (Build.VERSION.SDK_INT >= 30 && threadId > 0) {
                    putExtra(android.provider.Settings.EXTRA_CONVERSATION_ID, threadId.toString())
                }
            }
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun cancel(threadId: Long) {
        nm.cancel(NotificationIds.conversation(threadId))
        // Conversation ouverte ou marquée lue : le compteur du widget baisse (CDC 19).
        // Petit délai pour laisser la base enregistrer la lecture.
        com.finday.app.widget.FindayWidget.refresh(context, 1_500)
    }

    companion object {
        private const val CHANNEL_PREFIX = "conversation_"

        const val ACTION_REPLY = "com.finday.app.action.REPLY"
        const val ACTION_MARK_READ = "com.finday.app.action.MARK_READ"
        const val ACTION_COPY_CODE = "com.finday.app.action.COPY_CODE"
        const val EXTRA_THREAD = "thread_id"
        const val EXTRA_ADDRESS = "address"
        const val EXTRA_CODE = "code"
        const val KEY_REPLY = "reponse"
        private const val NOTIFICATION_MMS = NotificationIds.MMS_FAILED

        /** Conversation affichée à l'écran : ses messages ne sont pas notifiés. */
        @Volatile
        var activeThreadId: Long = 0L

        private fun requestCode(threadId: Long, k: Int): Int = ((threadId % 100_000L) * 4 + k).toInt()
    }
}
