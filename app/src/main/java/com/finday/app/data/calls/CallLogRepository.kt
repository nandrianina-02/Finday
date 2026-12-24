package com.finday.app.data.calls

import android.content.ContentValues
import android.content.Context
import android.provider.CallLog
import com.finday.app.core.system.Perms
import com.finday.app.core.system.Foreground
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.core.util.changes
import com.finday.app.core.util.int
import com.finday.app.core.util.long
import com.finday.app.core.util.safeQuery
import com.finday.app.core.util.str
import com.finday.app.data.contacts.ContactsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Type d'appel du journal (CDC 5). */
enum class CallType {
    INCOMING, OUTGOING, MISSED, REJECTED, BLOCKED, VOICEMAIL, OTHER;

    companion object {
        fun of(t: Int): CallType = when (t) {
            CallLog.Calls.INCOMING_TYPE, CallLog.Calls.ANSWERED_EXTERNALLY_TYPE -> INCOMING
            CallLog.Calls.OUTGOING_TYPE -> OUTGOING
            CallLog.Calls.MISSED_TYPE -> MISSED
            CallLog.Calls.REJECTED_TYPE -> REJECTED
            CallLog.Calls.BLOCKED_TYPE -> BLOCKED
            CallLog.Calls.VOICEMAIL_TYPE -> VOICEMAIL
            else -> OTHER
        }
    }
}

data class CallEntry(
    val id: Long,
    val number: String,
    /** Nom du répertoire, sinon celui mis en cache par le système, sinon null. */
    val name: String?,
    val contactId: Long?,
    val photoUri: String?,
    val type: CallType,
    val date: Long,
    val durationSeconds: Long,
    /** Manqué et pas encore consulté (CDC 5). */
    val isNew: Boolean,
    val accountId: String?,
    /** Numéro masqué ou inconnu fourni par le réseau. */
    val isHidden: Boolean,
)

/** Appels consécutifs du même numéro regroupés : « Maman (3) » (CDC 5). */
data class CallGroup(val entries: List<CallEntry>) {
    val first: CallEntry get() = entries.first()
    val count: Int get() = entries.size
    val hasNewMissed: Boolean get() = entries.any { it.isNew && it.type == CallType.MISSED }
}

class CallLogRepository(
    private val context: Context,
    private val contacts: ContactsRepository,
) {
    private val resolver = context.contentResolver

    fun canRead() = Perms.granted(context, Perms.CALL_LOG_READ)
    fun canWrite() = Perms.granted(context, Perms.CALL_LOG)

    private val projection = arrayOf(
        CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE,
        CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.NEW, CallLog.Calls.IS_READ,
        CallLog.Calls.PHONE_ACCOUNT_ID, CallLog.Calls.NUMBER_PRESENTATION,
    )

    /**
     * Journal le plus récent d'abord. La limite est passée par le paramètre
     * d'URI reconnu par le fournisseur : le chargement reste progressif sur
     * les historiques volumineux (CDC 20).
     */
    fun observe(limit: Int = 500): Flow<List<CallEntry>?> =
        combine(resolver.changes(CallLog.Calls.CONTENT_URI), contacts.index, Foreground.tick) { _, _, _ -> query(limit) }
            .flowOn(Dispatchers.IO)

    fun observeGroups(limit: Int = 500): Flow<List<CallGroup>?> = observe(limit).map { it?.let(::group) }

    /**
     * Nombre d'appels manqués non consultés, pour la pastille de l'onglet. Même règle que
     * [CallEntry.isNew] : un manqué déjà lu ailleurs (autre application, montre) n'est plus
     * mis en évidence dans la liste, il ne doit pas non plus compter dans la pastille.
     */
    fun observeNewMissed(): Flow<Int> = combine(resolver.changes(CallLog.Calls.CONTENT_URI), Foreground.tick) { _, _ -> }.map {
        if (!canRead()) 0 else resolver.safeQuery(
            CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls._ID),
            "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.NEW} = 1 AND (${CallLog.Calls.IS_READ} IS NULL OR ${CallLog.Calls.IS_READ} != 1)",
            arrayOf(CallLog.Calls.MISSED_TYPE.toString()), null,
        )?.use { it.count } ?: 0
    }.flowOn(Dispatchers.IO)

    fun query(limit: Int = 500, selection: String? = null, args: Array<String>? = null): List<CallEntry>? {
        if (!canRead()) return null
        val uri = CallLog.Calls.CONTENT_URI.buildUpon()
            .appendQueryParameter(CallLog.Calls.LIMIT_PARAM_KEY, limit.toString())
            .build()
        val index = contacts.index.value
        return resolver.safeQuery(uri, projection, selection, args, "${CallLog.Calls.DATE} DESC")?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val number = c.str(CallLog.Calls.NUMBER).orEmpty()
                    val contact = index.find(number)
                    val presentation = c.int(CallLog.Calls.NUMBER_PRESENTATION, CallLog.Calls.PRESENTATION_ALLOWED)
                    add(
                        CallEntry(
                            id = c.long(CallLog.Calls._ID),
                            number = number,
                            name = contact?.name ?: c.str(CallLog.Calls.CACHED_NAME)?.takeIf { it.isNotBlank() },
                            contactId = contact?.id,
                            photoUri = contact?.photoUri,
                            type = CallType.of(c.int(CallLog.Calls.TYPE)),
                            date = c.long(CallLog.Calls.DATE),
                            durationSeconds = c.long(CallLog.Calls.DURATION),
                            isNew = c.int(CallLog.Calls.NEW) == 1 && c.int(CallLog.Calls.IS_READ) != 1,
                            accountId = c.str(CallLog.Calls.PHONE_ACCOUNT_ID),
                            isHidden = presentation != CallLog.Calls.PRESENTATION_ALLOWED || number.isBlank(),
                        ),
                    )
                }
            }
        }
    }

    /** Appels d'un numéro (toutes variantes d'écriture), pour la fiche et l'historique unifié. */
    suspend fun forNumbers(numbers: Collection<String>, limit: Int = 300): List<CallEntry> = withContext(Dispatchers.IO) {
        val keys = numbers.map { PhoneNumbers.key(it) }.filter { it.length >= 3 }.distinct()
        if (keys.isEmpty()) return@withContext emptyList()
        val sel = keys.joinToString(" OR ") { "${CallLog.Calls.NUMBER} LIKE ?" }
        val args = keys.map { "%$it" }.toTypedArray()
        query(limit, sel, args).orEmpty().filter { e -> keys.contains(PhoneNumbers.key(e.number)) }
    }

    suspend fun recentNumbers(limit: Int = 40): List<CallEntry> = withContext(Dispatchers.IO) {
        query(limit * 3).orEmpty().distinctBy { PhoneNumbers.key(it.number) }.take(limit)
    }

    /** Suppression définitive (CDC 5). Demande WRITE_CALL_LOG. */
    suspend fun delete(ids: Collection<Long>): Int = withContext(Dispatchers.IO) {
        if (ids.isEmpty() || !canWrite()) return@withContext 0
        ids.chunked(400).sumOf { part ->
            runCatching {
                resolver.delete(CallLog.Calls.CONTENT_URI, "${CallLog.Calls._ID} IN (${part.joinToString(",")})", null)
            }.getOrDefault(0)
        }
    }

    suspend fun deleteAll(): Int = withContext(Dispatchers.IO) {
        if (!canWrite()) 0 else runCatching { resolver.delete(CallLog.Calls.CONTENT_URI, null, null) }.getOrDefault(0)
    }

    /** Les appels manqués consultés ne sont plus mis en évidence (CDC 5). */
    suspend fun markMissedSeen() = withContext(Dispatchers.IO) {
        if (!canWrite()) return@withContext
        runCatching {
            val v = ContentValues().apply {
                put(CallLog.Calls.NEW, 0)
                put(CallLog.Calls.IS_READ, 1)
            }
            resolver.update(
                CallLog.Calls.CONTENT_URI, v,
                "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.NEW} = 1",
                arrayOf(CallLog.Calls.MISSED_TYPE.toString()),
            )
        }
    }

    /** Insertion d'une entrée restaurée depuis une sauvegarde (CDC 16.1). */
    fun insertRaw(values: ContentValues): Boolean =
        runCatching { resolver.insert(CallLog.Calls.CONTENT_URI, values) != null }.getOrDefault(false)

    companion object {
        fun group(list: List<CallEntry>): List<CallGroup> {
            val out = mutableListOf<CallGroup>()
            var courant = mutableListOf<CallEntry>()
            for (e in list) {
                val prev = courant.lastOrNull()
                val memeGroupe = prev != null &&
                    PhoneNumbers.same(prev.number, e.number) &&
                    (prev.type == CallType.MISSED) == (e.type == CallType.MISSED) &&
                    com.finday.app.core.util.Dates.sameDay(prev.date, e.date)
                if (prev == null || memeGroupe) {
                    courant += e
                } else {
                    out += CallGroup(courant)
                    courant = mutableListOf(e)
                }
            }
            if (courant.isNotEmpty()) out += CallGroup(courant)
            return out
        }
    }
}
