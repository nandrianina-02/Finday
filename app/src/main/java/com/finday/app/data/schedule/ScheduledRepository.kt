package com.finday.app.data.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.finday.app.core.db.FindayDatabase
import com.finday.app.core.db.ScheduledMessage
import com.finday.app.core.log.Journal
import com.finday.app.core.security.Vault
import com.finday.app.data.sms.SendResult
import com.finday.app.data.sms.SmsSender
import com.finday.app.sms.ScheduledSendReceiver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Message programmé tel qu'affiché : texte déchiffré. */
data class Scheduled(
    val id: Long,
    val threadId: Long,
    val addresses: List<String>,
    val text: String,
    val subscriptionId: Int,
    val at: Long,
    val failed: Boolean,
)

/**
 * Envoi programmé des SMS. Le message attend sur le téléphone ; une alarme
 * exacte d'Android réveille Finday à l'heure choisie, même en veille. Rien
 * ne dépend de l'opérateur : c'est Finday qui envoie au moment voulu
 * (CDC 9 : on ne promet pas un service de programmation du réseau).
 */
class ScheduledRepository(
    private val context: Context,
    private val db: FindayDatabase,
    private val sender: SmsSender,
) {
    private val alarmes = context.getSystemService(AlarmManager::class.java)

    private companion object {
        /** Un seul envoi programmé à la fois dans le processus. */
        val verrou = Mutex()
    }

    fun observe(): Flow<List<Scheduled>> = db.scheduled().observeOpen().map { l -> l.mapNotNull(::lire) }

    fun observeThread(threadId: Long): Flow<List<Scheduled>> = observe().map { l -> l.filter { it.threadId == threadId } }

    private fun lire(m: ScheduledMessage): Scheduled? {
        val texte = Vault.decrypt(m.cipherText) ?: return null
        return Scheduled(m.id, m.threadId, m.addresses.split('|').filter { it.isNotBlank() }, texte, m.subscriptionId, m.at, m.state == "failed")
    }

    /**
     * Android 12 et suivants demandent l'autorisation « Alarmes et rappels »
     * pour une heure exacte. Sans elle, l'envoi reste programmé mais peut
     * partir avec quelques minutes de retard.
     */
    fun canBeExact(): Boolean = Build.VERSION.SDK_INT < 31 || alarmes?.canScheduleExactAlarms() == true

    fun exactAlarmSettingsIntent(): Intent? =
        if (Build.VERSION.SDK_INT >= 31) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:${context.packageName}"))
        } else {
            null
        }

    suspend fun schedule(threadId: Long, addresses: List<String>, text: String, subscriptionId: Int, at: Long): Long {
        val id = db.scheduled().insert(
            ScheduledMessage(
                threadId = threadId,
                addresses = addresses.joinToString("|"),
                cipherText = Vault.encrypt(text),
                subscriptionId = subscriptionId,
                at = at,
                createdAt = System.currentTimeMillis(),
            ),
        )
        armer(id, at)
        return id
    }

    suspend fun update(id: Long, text: String, at: Long) {
        val m = db.scheduled().get(id) ?: return
        db.scheduled().upsert(m.copy(cipherText = Vault.encrypt(text), at = at, state = "pending"))
        armer(id, at)
    }

    suspend fun cancel(id: Long) {
        alarmes?.cancel(intention(id))
        db.scheduled().delete(id)
    }

    /** Envoi immédiat d'un message programmé (bouton « Envoyer maintenant »). */
    suspend fun sendNow(id: Long): Boolean {
        alarmes?.cancel(intention(id))
        return envoyer(id)
    }

    /**
     * Appelé par l'alarme. Retourne vrai si l'envoi a été confié au réseau, ou
     * s'il l'est déjà par un autre chemin : seul un échec réel doit être signalé.
     */
    suspend fun envoyer(id: Long): Boolean = verrou.withLock { envoyerSousVerrou(id) }

    /**
     * L'alarme et un changement d'heure (rearmAll) peuvent arriver ensemble : la
     * lecture, l'envoi et la suppression n'étaient ni verrouillés ni atomiques, et
     * le SMS partait deux fois. Le verrou sérialise les envois du processus, et
     * la réservation en base ([com.finday.app.core.db.ScheduledDao.reserver])
     * garantit qu'une entrée n'est prise qu'une fois.
     */
    private suspend fun envoyerSousVerrou(id: Long): Boolean {
        val m = db.scheduled().get(id) ?: return false
        if (m.state == "sent") return true
        if (db.scheduled().reserver(id) == 0) return true
        val s = lire(m) ?: run {
            db.scheduled().setState(id, "failed")
            return false
        }
        val ok = runCatching { sender.send(s.addresses, s.text, s.subscriptionId) }.getOrNull() == SendResult.Queued
        if (ok) db.scheduled().delete(id) else db.scheduled().setState(id, "failed")
        Journal.event("envoi-programme", if (ok) "envoyé" else "échec")
        return ok
    }

    /** Après un redémarrage, les alarmes sont perdues : on les repose, et l'on envoie ce qui est en retard. */
    suspend fun rearmAll() = verrou.withLock {
        // Sous le verrou, aucun envoi de ce processus n'est en cours : une entrée
        // encore réservée vient d'un processus mort en plein envoi. On ne sait pas
        // si le SMS est parti : il est montré en échec plutôt que renvoyé.
        db.scheduled().envoisInterrompus()
        val maintenant = System.currentTimeMillis()
        db.scheduled().pending().forEach { m ->
            if (m.at <= maintenant) envoyerSousVerrou(m.id) else armer(m.id, m.at)
        }
    }

    private fun intention(id: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context, (id % 1_000_000).toInt() + 200_000,
            Intent(context, ScheduledSendReceiver::class.java)
                .setAction(ScheduledSendReceiver.ACTION)
                .putExtra(ScheduledSendReceiver.EXTRA_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun armer(id: Long, at: Long) {
        val am = alarmes ?: return
        val pi = intention(id)
        runCatching {
            if (canBeExact()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }.onFailure {
            // Autorisation retirée entre-temps : alarme approximative plutôt que rien.
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
        }
    }
}
