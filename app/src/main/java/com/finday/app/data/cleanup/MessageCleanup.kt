package com.finday.app.data.cleanup

import android.content.ContentUris
import android.content.Context
import android.provider.Telephony
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.finday.app.core.system.Roles
import com.finday.app.core.util.Categorizer
import com.finday.app.core.util.Category
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.core.util.long
import com.finday.app.core.util.safeQuery
import com.finday.app.core.util.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Nettoyage automatique des messages jetables (CDC 6) : codes de
 * vérification passé quelques heures, promotions passé quelques jours. Activé
 * par l'utilisateur, jamais par défaut. Ne touche ni aux messages importants
 * ni aux conversations épinglées, ni aux messages des contacts.
 */
object MessageCleanup {

    private const val NOM = "nettoyage-messages"

    /** (Re)planifie le travail quotidien selon les réglages ; l'annule si tout est désactivé. */
    suspend fun reschedule(context: Context) {
        val s = context.app.prefs.current()
        val wm = WorkManager.getInstance(context)
        if (s.autoCleanOtpHours <= 0 && s.autoCleanPromoDays <= 0) {
            wm.cancelUniqueWork(NOM)
            return
        }
        val demande = PeriodicWorkRequestBuilder<MessageCleanupWorker>(1, TimeUnit.DAYS)
            .setConstraints(androidx.work.Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .build()
        wm.enqueueUniquePeriodicWork(NOM, ExistingPeriodicWorkPolicy.UPDATE, demande)
    }

    /** Supprime les messages concernés ; retourne leur nombre. */
    suspend fun run(context: Context): Int = withContext(Dispatchers.IO) {
        if (!Roles.isDefaultSms(context)) return@withContext 0
        val c = context.app
        val s = c.prefs.current()
        val maintenant = System.currentTimeMillis()
        val limiteCodes = if (s.autoCleanOtpHours > 0) maintenant - s.autoCleanOtpHours * 3_600_000L else null
        val limitePromos = if (s.autoCleanPromoDays > 0) maintenant - s.autoCleanPromoDays * 86_400_000L else null
        val plusRecente = listOfNotNull(limiteCodes, limitePromos).maxOrNull() ?: return@withContext 0
        // Sans répertoire lisible, chaque proche passerait pour un inconnu et ses
        // messages pour des promotions : on ne supprime rien plutôt que de se tromper.
        if (!c.contacts.canRead()) {
            Journal.event("nettoyage", "répertoire illisible, rien supprimé")
            return@withContext 0
        }

        val importants = c.db.starred().all().map { it.key }.toSet()
        val epinglees = c.db.threadMeta().all().filter { it.pinned }.map { it.threadId }.toSet()
        val corrections = c.db.senderCategories().all().associate { it.addressKey to Category.of(it.category) }
        val contacts = HashMap<String, Boolean>()
        val aSupprimer = mutableListOf<Long>()

        c.context.contentResolver.safeQuery(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms._ID, Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
            "${Telephony.Sms.TYPE} = ? AND ${Telephony.Sms.DATE} < ?",
            arrayOf(Telephony.Sms.MESSAGE_TYPE_INBOX.toString(), plusRecente.toString()),
            null,
        )?.use { cur ->
            while (cur.moveToNext()) {
                val id = cur.long(Telephony.Sms._ID)
                val thread = cur.long(Telephony.Sms.THREAD_ID)
                if ("s$id" in importants || thread in epinglees) continue
                val adresse = cur.str(Telephony.Sms.ADDRESS).orEmpty()
                val date = cur.long(Telephony.Sms.DATE)
                val cle = PhoneNumbers.key(adresse)
                // Recherche directe dans le répertoire : dans un travail en arrière-plan,
                // l'index des contacts n'est pas forcément encore chargé. Réponse
                // impossible (fournisseur indisponible) : le message est gardé.
                val estContact = contacts[cle] ?: c.contacts.estConnu(adresse)?.also { contacts[cle] = it } ?: continue
                val categorie = corrections[cle] ?: Categorizer.categorize(adresse, cur.str(Telephony.Sms.BODY), estContact)
                val perime = when (categorie) {
                    Category.CODES -> limiteCodes != null && date < limiteCodes
                    Category.PROMOTIONS -> limitePromos != null && date < limitePromos
                    else -> false
                }
                if (perime) aSupprimer += id
            }
        }
        var n = 0
        aSupprimer.forEach { id ->
            n += runCatching {
                c.context.contentResolver.delete(ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, id), null, null)
            }.getOrDefault(0)
        }
        // Événement sans contenu ni expéditeur (CDC 17).
        if (n > 0) Journal.event("nettoyage", "$n messages supprimés")
        n
    }
}

class MessageCleanupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { MessageCleanup.run(applicationContext) }
            .onFailure { Journal.error("nettoyage", it) }
        return Result.success()
    }
}
