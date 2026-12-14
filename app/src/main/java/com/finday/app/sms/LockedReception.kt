package com.finday.app.sms

import android.Manifest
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
import com.finday.app.widget.FindayWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * SMS reçus avant le premier déverrouillage qui suit un redémarrage (CDC 19).
 *
 * À ce moment, seul le stockage « protégé par l'appareil » est lisible : la
 * base Telephony l'utilise, mais pas la base Room, les réglages ni le
 * répertoire de Finday. On enregistre donc le message dans Android, on note
 * sa conversation dans un petit fichier de ce stockage protégé, et on poste
 * une notification sans expéditeur ni contenu (rien n'est lisible sur un
 * téléphone verrouillé, CDC 17). Au déverrouillage, [UnlockReceiver] remplace
 * cette notification par les notifications habituelles.
 */
object LockedReception {

    private const val FICHIER = "reception-verrouillee"
    private const val CLE = "conversations"
    private const val NOTIFICATION_ID = com.finday.app.NotificationIds.LOCKED_RECEPTION

    private fun prefs(context: Context) =
        context.createDeviceProtectedStorageContext().getSharedPreferences(FICHIER, Context.MODE_PRIVATE)

    fun receive(context: Context, messages: List<Triple<String, String, Long>>, subscriptionId: Int) {
        val sms = context.app.sms
        val fils = mutableSetOf<String>()
        messages.forEach { (adresse, corps, envoi) ->
            val uri = sms.insertIncoming(adresse, corps, System.currentTimeMillis(), envoi, subscriptionId)
            val fil = uri?.let { runCatching { sms.threadIdOf(it) }.getOrDefault(0L) } ?: 0L
            if (fil > 0) fils += fil.toString()
        }
        synchronized(this) {
            val p = prefs(context)
            val avant = p.getStringSet(CLE, emptySet()).orEmpty()
            // commit plutôt qu'apply : le processus peut s'arrêter juste après.
            p.edit().putStringSet(CLE, avant + fils).commit()
        }
        notifyGeneric(context)
    }

    @SuppressLint("MissingPermission")
    private fun notifyGeneric(context: Context) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val ouvrir = PendingIntent.getActivity(
            context, NOTIFICATION_ID,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, Channels.MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.finday_bleu))
            .setContentTitle(context.getString(R.string.msg_notif_new_message))
            .setContentText(context.getString(R.string.locked_message_text))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(ouvrir)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n) }
    }

    /**
     * Après le déverrouillage : notifications complètes des conversations
     * reçues pendant le verrouillage, à la place de l'avis générique.
     */
    suspend fun afterUnlock(context: Context) {
        val fils = synchronized(this) {
            val p = prefs(context)
            val l = p.getStringSet(CLE, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }
            if (l.isNotEmpty()) p.edit().remove(CLE).commit()
            l
        }
        if (fils.isEmpty()) return
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        val c = context.app
        fils.forEach { fil ->
            val adresse = c.sms.addressesOf(fil).firstOrNull() ?: return@forEach
            if (!c.blocks.isBlocked(adresse)) c.messageNotifier.notifyIncoming(fil, adresse)
        }
        FindayWidget.refreshNow(context)
    }
}

/**
 * Fin du démarrage, diffusée par Android une fois le téléphone déverrouillé
 * pour la première fois (CDC 19). Met aussi le widget à jour : ses compteurs
 * étaient vides tant que le journal d'appels était inaccessible.
 */
class UnlockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val enCours = goAsync()
        context.app.scope.launch(Dispatchers.IO) {
            try {
                LockedReception.afterUnlock(context)
                FindayWidget.refreshNow(context)
            } catch (_: Exception) {
            } finally {
                enCours.finish()
            }
        }
    }
}
