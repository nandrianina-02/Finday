package com.finday.app.sms

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.finday.app.Channels
import com.finday.app.MainActivity
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.theme.CouleurNotification
import com.finday.app.core.util.long
import com.finday.app.core.util.safeQuery
import com.finday.app.core.util.str
import com.finday.app.widget.FindayWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * SMS reçus avant le premier déverrouillage qui suit un redémarrage (CDC 19).
 *
 * À ce moment, seul le stockage « protégé par l'appareil » est lisible : la
 * base Telephony l'utilise, mais pas la base Room, les réglages ni le
 * répertoire de Finday. On enregistre donc le message dans Android, on note
 * son adresse interne (« content://sms/… », ni expéditeur ni texte) dans un
 * petit fichier de ce stockage protégé, et on poste une notification sans
 * expéditeur ni contenu (rien n'est lisible sur un téléphone verrouillé,
 * CDC 17). Au déverrouillage, [UnlockReceiver] relit ces messages, leur
 * applique les filtres de la réception normale ([FiltrageReception]) et
 * remplace l'avis générique par les notifications habituelles.
 */
object LockedReception {

    private const val FICHIER = "reception-verrouillee"
    /** Conversations notées par les versions précédentes, sans le message lui-même. */
    private const val CLE = "conversations"
    private const val CLE_MESSAGES = "messages"
    private const val NOTIFICATION_ID = com.finday.app.NotificationIds.LOCKED_RECEPTION

    private fun prefs(context: Context) =
        context.createDeviceProtectedStorageContext().getSharedPreferences(FICHIER, Context.MODE_PRIVATE)

    fun receive(context: Context, messages: List<Triple<String, String, Long>>, subscriptionId: Int) {
        val sms = context.app.sms
        val recus = mutableSetOf<String>()
        messages.forEach { (adresse, corps, envoi) ->
            sms.insertIncoming(adresse, corps, System.currentTimeMillis(), envoi, subscriptionId)?.let { recus += it.toString() }
        }
        synchronized(this) {
            val p = prefs(context)
            val avant = p.getStringSet(CLE_MESSAGES, emptySet()).orEmpty()
            // commit plutôt qu'apply : le processus peut s'arrêter juste après.
            p.edit().putStringSet(CLE_MESSAGES, avant + recus).commit()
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
            .setColor(CouleurNotification.argb(context))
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
     * Après le déverrouillage : les messages reçus pendant le verrouillage
     * passent par les mêmes filtres que la réception normale (CDC 6 : bloqué ou
     * inconnu rangé en spam, mots du filtre sans notification), puis les
     * conversations restantes sont notifiées à la place de l'avis générique.
     */
    suspend fun afterUnlock(context: Context) {
        val (fils, recus) = synchronized(this) {
            val p = prefs(context)
            val f = p.getStringSet(CLE, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }
            val m = p.getStringSet(CLE_MESSAGES, emptySet()).orEmpty().toList()
            if (f.isNotEmpty() || m.isNotEmpty()) p.edit().remove(CLE).remove(CLE_MESSAGES).commit()
            f to m
        }
        if (fils.isEmpty() && recus.isEmpty()) return
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        val c = context.app
        // Une notification par conversation, même si plusieurs messages y sont arrivés.
        val aNotifier = LinkedHashMap<Long, String>()
        val ranges = mutableSetOf<Long>()
        fun retenir(fil: Long, adresse: String, t: FiltrageReception.Traitement) {
            when (t) {
                FiltrageReception.Traitement.SPAM -> ranges += fil
                FiltrageReception.Traitement.SILENCE -> Unit
                FiltrageReception.Traitement.NOTIFIER -> aNotifier.putIfAbsent(fil, adresse)
            }
        }
        recus.sortedBy { Uri.parse(it).lastPathSegment?.toLongOrNull() ?: 0L }.forEach { texte ->
            val m = lire(context, Uri.parse(texte)) ?: return@forEach
            retenir(m.fil, m.adresse, FiltrageReception.decider(context, m.adresse, m.corps))
        }
        // Entrées d'une version précédente : la conversation seule, sans le texte du message.
        fils.filter { it !in aNotifier && it !in ranges }.forEach { fil ->
            val adresse = c.sms.addressesOf(fil).firstOrNull() ?: return@forEach
            retenir(fil, adresse, FiltrageReception.decider(context, adresse, null))
        }
        val spams = ranges.filter { it > 0 }
        if (spams.isNotEmpty()) c.sms.setSpam(spams, true)
        aNotifier.forEach { (fil, adresse) -> if (fil !in ranges) c.messageNotifier.notifyIncoming(fil, adresse) }
        FindayWidget.refreshNow(context)
    }

    private class Recu(val fil: Long, val adresse: String, val corps: String?)

    /** Relit un message reçu pendant le verrouillage ; null s'il a été supprimé entre-temps. */
    private fun lire(context: Context, uri: Uri): Recu? =
        context.contentResolver.safeQuery(uri, arrayOf(Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY))?.use { c ->
            if (!c.moveToFirst()) return@use null
            val adresse = c.str(Telephony.Sms.ADDRESS) ?: return@use null
            Recu(c.long(Telephony.Sms.THREAD_ID), adresse, c.str(Telephony.Sms.BODY))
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
