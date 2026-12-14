package com.finday.app.data.sms

import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import com.finday.app.core.log.Journal
import com.finday.app.core.system.Perms
import com.finday.app.core.system.Roles
import com.finday.app.sms.SmsStatusReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/** Résultat de l'envoi immédiat (avant l'accusé de l'opérateur). */
sealed interface SendResult {
    data object Queued : SendResult
    data object NoPermission : SendResult
    data object NoRecipient : SendResult
    data class Failed(val reason: String) : SendResult
}

/**
 * Envoi de SMS par le réseau mobile (CDC 7), découpés en plusieurs parties
 * si besoin. L'état réel (envoyé, échoué, remis) est reporté par
 * [SmsStatusReceiver] à partir des retours d'Android et de l'opérateur.
 */
class SmsSender(private val context: Context, private val sms: SmsRepository) {

    private val requetes = AtomicInteger((System.currentTimeMillis() % 100_000).toInt())

    private fun manager(subscriptionId: Int): SmsManager {
        val base = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java) else null
        return when {
            subscriptionId < 0 -> base ?: @Suppress("DEPRECATION") SmsManager.getDefault()
            Build.VERSION.SDK_INT >= 31 && base != null -> base.createForSubscriptionId(subscriptionId)
            else -> @Suppress("DEPRECATION") SmsManager.getSmsManagerForSubscriptionId(subscriptionId)
        }
    }

    /** Nombre de SMS que coûtera ce texte, pour l'afficher sous le champ de saisie. */
    fun segmentCount(text: String): Int =
        if (text.isEmpty()) 0 else runCatching { manager(-1).divideMessage(text).size }.getOrDefault(1)

    /**
     * Envoie [text] à chaque destinataire. Plusieurs destinataires reçoivent
     * chacun un SMS individuel : il n'existe pas de groupe en SMS (CDC 7).
     */
    suspend fun send(addresses: List<String>, text: String, subscriptionId: Int): SendResult = withContext(Dispatchers.IO) {
        val dest = addresses.map { it.trim() }.filter { it.isNotEmpty() }
        if (dest.isEmpty() || text.isBlank()) return@withContext SendResult.NoRecipient
        if (!Perms.granted(context, android.Manifest.permission.SEND_SMS)) return@withContext SendResult.NoPermission
        var erreur: String? = null
        dest.forEach { address ->
            // L'application par défaut écrit elle-même le message dans la base ;
            // pour une autre application, Android s'en charge.
            val uri = if (Roles.isDefaultSms(context)) sms.insertOutgoing(address, text, subscriptionId) else null
            runCatching { transmit(address, text, subscriptionId, uri) }.onFailure {
                Journal.error("envoi-sms", it)
                erreur = it.javaClass.simpleName
                uri?.let { u -> markFailed(u, -1) }
            }
        }
        erreur?.let { SendResult.Failed(it) } ?: SendResult.Queued
    }

    /** Nouvel essai d'un message échoué (CDC 7) : même ligne, remise en boîte d'envoi. */
    suspend fun retry(message: Message): SendResult = withContext(Dispatchers.IO) {
        if (message.isMms) return@withContext SendResult.Failed("mms")
        if (!Perms.granted(context, android.Manifest.permission.SEND_SMS)) return@withContext SendResult.NoPermission
        val uri = message.uri
        sms.updateMessage(uri, ContentValues().apply {
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_OUTBOX)
            put(Telephony.Sms.DATE, System.currentTimeMillis())
            put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_NONE)
        })
        runCatching { transmit(message.address, message.body, message.subscriptionId, uri) }
            .fold({ SendResult.Queued }, {
                markFailed(uri, -1)
                SendResult.Failed(it.javaClass.simpleName)
            })
    }

    private fun transmit(address: String, text: String, subscriptionId: Int, uri: Uri?) {
        val sm = manager(subscriptionId)
        val parts = sm.divideMessage(text)
        val total = parts.size
        val sent = ArrayList<PendingIntent>(total)
        val delivered = ArrayList<PendingIntent>(total)
        // Identifie cet essai : les retours tardifs d'un essai précédent du même message ne s'y mêlent pas.
        val essai = System.currentTimeMillis()
        for (i in 0 until total) {
            sent += statusIntent(SmsStatusReceiver.ACTION_SENT, uri, i, total, essai)
            delivered += statusIntent(SmsStatusReceiver.ACTION_DELIVERED, uri, i, total, essai)
        }
        if (total > 1) {
            sm.sendMultipartTextMessage(address, null, parts, sent, delivered)
        } else {
            sm.sendTextMessage(address, null, text, sent.first(), delivered.first())
        }
    }

    private fun statusIntent(action: String, uri: Uri?, part: Int, total: Int, essai: Long): PendingIntent {
        val i = Intent(context, SmsStatusReceiver::class.java)
            .setAction(action)
            .putExtra(SmsStatusReceiver.EXTRA_PART, part)
            .putExtra(SmsStatusReceiver.EXTRA_TOTAL, total)
            .putExtra(SmsStatusReceiver.EXTRA_ESSAI, essai)
        uri?.let { i.data = it }
        return PendingIntent.getBroadcast(
            context, requetes.incrementAndGet(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
    }

    fun markFailed(uri: Uri, errorCode: Int) {
        sms.updateMessage(uri, ContentValues().apply {
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_FAILED)
            put(Telephony.Sms.ERROR_CODE, errorCode)
        })
    }
}
