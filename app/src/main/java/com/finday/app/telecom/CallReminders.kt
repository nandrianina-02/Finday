package com.finday.app.telecom

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.finday.app.app
import com.finday.app.core.db.CallReminder
import com.finday.app.core.log.Journal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/**
 * « Me rappeler de rappeler » : une alarme posée sur un numéro, qui affiche à
 * l'heure choisie un avis « Rappeler X » avec Appeler et Plus tard. Même
 * mécanique que l'envoi programmé : alarme exacte quand Android l'autorise,
 * sinon approximative, et alarmes reposées après un redémarrage.
 */
object CallReminders {

    fun observe(context: Context): Flow<List<CallReminder>> = context.app.db.callReminders().observeAll()

    suspend fun schedule(context: Context, number: String, at: Long): Long = withContext(Dispatchers.IO) {
        val id = context.app.db.callReminders().insert(CallReminder(number = number, at = at, createdAt = System.currentTimeMillis()))
        armer(context, id, at)
        Journal.event("rappel-appel", "programmé")
        id
    }

    suspend fun cancel(context: Context, id: Long) = withContext(Dispatchers.IO) {
        context.getSystemService(AlarmManager::class.java)?.cancel(intention(context, id))
        context.app.db.callReminders().delete(id)
    }

    /** Après un redémarrage : les rappels passés sont affichés tout de suite, les autres reposés. */
    suspend fun rearmAll(context: Context) = withContext(Dispatchers.IO) {
        val maintenant = System.currentTimeMillis()
        context.app.db.callReminders().all().forEach { r ->
            armer(context, r.id, maxOf(r.at, maintenant + 5_000))
        }
    }

    internal fun intention(context: Context, id: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context, (id % 1_000_000).toInt() + 400_000,
            Intent(context, CallReminderReceiver::class.java)
                .setAction(CallReminderReceiver.ACTION_FIRE)
                .putExtra(CallReminderReceiver.EXTRA_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun armer(context: Context, id: Long, at: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = intention(context, id)
        val exacte = context.app.scheduled.canBeExact()
        runCatching {
            if (exacte) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }.onFailure {
            // Autorisation retirée entre-temps : une alarme approximative plutôt que rien.
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
        }
    }
}
