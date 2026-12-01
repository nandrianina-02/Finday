package com.finday.app.data.block

import android.content.ContentValues
import android.content.Context
import android.provider.BlockedNumberContract
import android.provider.BlockedNumberContract.BlockedNumbers
import com.finday.app.core.db.FindayDatabase
import com.finday.app.core.db.LocalBlock
import com.finday.app.core.db.SpamWord
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.core.util.changes
import com.finday.app.core.util.long
import com.finday.app.core.util.safeQuery
import com.finday.app.core.util.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

data class BlockedNumber(
    val display: String,
    val key: String,
    /** Bloqué par Android (appels et SMS filtrés par le système) ou seulement par Finday. */
    val system: Boolean,
    val systemId: Long? = null,
)

/**
 * Numéros bloqués et filtre anti-spam local (CDC 5, 6). Le blocage système
 * n'est accessible qu'à l'application SMS ou Téléphone par défaut ; sinon
 * Finday tient sa propre liste et masque les conversations concernées.
 */
class BlockRepository(private val context: Context, private val db: FindayDatabase) {

    private val resolver = context.contentResolver

    fun canUseSystem(): Boolean =
        runCatching { BlockedNumberContract.canCurrentUserBlockNumbers(context) }.getOrDefault(false)

    private fun systemList(): List<BlockedNumber> {
        if (!canUseSystem()) return emptyList()
        return resolver.safeQuery(
            BlockedNumbers.CONTENT_URI,
            arrayOf(BlockedNumbers.COLUMN_ID, BlockedNumbers.COLUMN_ORIGINAL_NUMBER),
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val n = c.str(BlockedNumbers.COLUMN_ORIGINAL_NUMBER) ?: continue
                    add(BlockedNumber(n, PhoneNumbers.key(n), true, c.long(BlockedNumbers.COLUMN_ID)))
                }
            }
        }.orEmpty()
    }

    fun observe(): Flow<List<BlockedNumber>> =
        combine(
            resolver.changes(BlockedNumbers.CONTENT_URI).map { systemList() },
            db.localBlocks().observeAll(),
        ) { sys, local ->
            sys + local.filter { l -> sys.none { it.key == l.addressKey } }
                .map { BlockedNumber(it.display, it.addressKey, false) }
        }.flowOn(Dispatchers.IO)

    /** Clés de tous les numéros bloqués, pour filtrer les listes. */
    fun observeKeys(): Flow<Set<String>> = observe().map { l -> l.map { it.key }.toSet() }

    suspend fun isBlocked(address: String?): Boolean = withContext(Dispatchers.IO) {
        if (address.isNullOrBlank()) return@withContext false
        val key = PhoneNumbers.key(address)
        if (db.localBlocks().all().any { it.addressKey == key }) return@withContext true
        if (canUseSystem()) runCatching { BlockedNumberContract.isBlocked(context, address) }.getOrDefault(false) else false
    }

    suspend fun block(address: String) = withContext(Dispatchers.IO) {
        val systeme = canUseSystem() && PhoneNumbers.isDialable(address) && runCatching {
            resolver.insert(BlockedNumbers.CONTENT_URI, ContentValues().apply {
                put(BlockedNumbers.COLUMN_ORIGINAL_NUMBER, address)
            }) != null
        }.getOrDefault(false)
        // Les expéditeurs alphanumériques ne sont pas acceptés par le blocage
        // système : ils restent filtrés par Finday.
        if (!systeme) {
            db.localBlocks().upsert(LocalBlock(PhoneNumbers.key(address), address, System.currentTimeMillis()))
        }
    }

    suspend fun unblock(address: String) = withContext(Dispatchers.IO) {
        val key = PhoneNumbers.key(address)
        db.localBlocks().delete(key)
        if (canUseSystem()) {
            runCatching { BlockedNumberContract.unblock(context, address) }
            systemList().filter { it.key == key }.forEach { b ->
                runCatching {
                    resolver.delete(BlockedNumbers.CONTENT_URI, "${BlockedNumbers.COLUMN_ID} = ?", arrayOf(b.systemId.toString()))
                }
            }
        }
    }

    // Mots du filtre anti-spam (CDC 6) : comparaison locale, sans envoi.
    fun observeSpamWords(): Flow<List<String>> = db.spamWords().observeAll().map { l -> l.map { it.word } }

    suspend fun addSpamWord(word: String) {
        val w = word.trim().lowercase()
        if (w.length >= 2) db.spamWords().insert(SpamWord(w))
    }

    suspend fun removeSpamWord(word: String) = db.spamWords().delete(word)

    companion object {
        fun matchesSpam(body: String?, words: Collection<String>): Boolean {
            if (body.isNullOrBlank() || words.isEmpty()) return false
            val b = body.lowercase()
            return words.any { b.contains(it) }
        }
    }
}
