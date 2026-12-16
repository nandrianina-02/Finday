package com.finday.app.data.block

import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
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
import com.finday.app.core.log.Journal
import com.finday.app.core.system.Deverrouillage
import kotlinx.coroutines.delay
import kotlin.coroutines.cancellation.CancellationException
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
    /** Règle de préfixe (« bloquer tous les numéros commençant par… »), propre à Finday. */
    val prefix: Boolean = false,
)

/**
 * Numéros bloqués et filtre anti-spam local (CDC 5, 6). Le blocage système
 * n'est accessible qu'à l'application SMS ou Téléphone par défaut ; sinon
 * Finday tient sa propre liste et masque les conversations concernées.
 */
class BlockRepository(private val context: Context, private val db: FindayDatabase) {

    private val resolver = context.contentResolver

    /**
     * Copie en mémoire des blocages propres à Finday. Le service d'appel doit
     * décider avant la sonnerie, sans attendre une lecture de la base. Null tant
     * qu'elle n'a pas été lue : une liste vide ne veut pas dire « rien de bloqué »
     * quand la base était encore illisible (processus lancé avant le premier
     * déverrouillage par un SMS, CDC 19).
     */
    @Volatile
    private var cache: List<LocalBlock>? = null

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { suivreBlocages() }
    }

    /**
     * Abonnement à la table des blocages, repris après un échec. Avant le premier
     * déverrouillage, Room ne peut pas ouvrir la base : on attend le déverrouillage
     * puis on relit, au lieu de garder une copie vide pour toute la vie du processus.
     */
    private suspend fun suivreBlocages() {
        var attente = 1_000L
        while (true) {
            try {
                db.localBlocks().observeAll().collect { cache = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Journal.error("blocage_liste", e)
            }
            Deverrouillage.attendre(context)
            // Une base qui reste illisible une fois déverrouillé (disque plein,
            // fichier abîmé) ne doit pas faire tourner la boucle à vide.
            delay(attente)
            attente = (attente * 2).coerceAtMost(60_000L)
        }
    }

    /** Blocages propres à Finday : la copie en mémoire si elle est prête, sinon une lecture directe. */
    private suspend fun blocagesLocaux(): List<LocalBlock>? =
        cache ?: withContext(Dispatchers.IO) {
            runCatching { db.localBlocks().all() }.getOrNull()?.also { if (cache == null) cache = it }
        }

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
                .map { BlockedNumber(it.display, it.addressKey, false, prefix = it.addressKey.startsWith(PREFIX)) }
        }.flowOn(Dispatchers.IO)

    /**
     * Instantané des blocages, système et propres à Finday, pour tester beaucoup
     * d'adresses d'un coup : la synchronisation web marque les conversations
     * bloquées sans une requête par conversation.
     */
    suspend fun snapshot(): (String) -> Boolean = withContext(Dispatchers.IO) {
        val systeme = systemList().map { it.key }.toSet()
        val locaux = blocagesLocaux().orEmpty()
        val test: (String) -> Boolean = { adresse -> PhoneNumbers.key(adresse) in systeme || correspond(adresse, locaux) }
        test
    }

    /** Clés de tous les numéros bloqués, pour filtrer les listes. */
    fun observeKeys(): Flow<Set<String>> = observe().map { l -> l.map { it.key }.toSet() }

    suspend fun isBlocked(address: String?): Boolean = withContext(Dispatchers.IO) {
        if (address.isNullOrBlank()) return@withContext false
        if (correspond(address, db.localBlocks().all())) return@withContext true
        if (canUseSystem()) runCatching { BlockedNumberContract.isBlocked(context, address) }.getOrDefault(false) else false
    }

    /**
     * Décision pour un appel entrant : numéro bloqué par Finday ou préfixe
     * bloqué. Le blocage système, lui, est déjà appliqué par Android avant que
     * l'appel n'arrive à Finday. Sans suspension quand la copie en mémoire est
     * prête ; sinon une lecture de la base (démarrage à froid).
     */
    suspend fun estBloqueParFinday(address: String?): Boolean {
        if (address.isNullOrBlank()) return false
        return correspond(address, blocagesLocaux().orEmpty())
    }

    /** Bloque tous les numéros commençant par [prefix] (« +225 », « 0261 »…). */
    suspend fun blockPrefix(prefix: String): Boolean = withContext(Dispatchers.IO) {
        val p = cleanPrefix(prefix)
        if (p.count { it.isDigit() } < 2) return@withContext false
        db.localBlocks().upsert(LocalBlock(PREFIX + p, p, System.currentTimeMillis()))
        true
    }

    /** Retire une entrée de la liste, numéro ou préfixe. */
    suspend fun unblockEntry(b: BlockedNumber) {
        if (b.prefix) withContext(Dispatchers.IO) { db.localBlocks().delete(b.key) } else unblock(b.display)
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
        /** Clé d'une règle de préfixe dans la table des blocages locaux. */
        const val PREFIX = "p:"

        fun cleanPrefix(prefix: String): String = prefix.trim().filter { it.isDigit() || it == '+' }

        /**
         * Le numéro commence-t-il par le préfixe ? On compare les écritures
         * nationale et internationale : « 034 » bloque aussi « +261 34… ».
         */
        fun matchesPrefix(number: String, prefix: String): Boolean {
            val p = cleanPrefix(prefix)
            if (p.isEmpty()) return false
            val brut = number.trim().filter { it.isDigit() || it == '+' }
            val formes = buildSet {
                add(brut)
                add(brut.removePrefix("+"))
                if (brut.startsWith("00")) add("+" + brut.drop(2))
                com.finday.app.core.util.Operators.national(number)?.let { n ->
                    add(n)
                    add("+261" + n.drop(1))
                    add("261" + n.drop(1))
                }
            }
            val sansPlus = p.removePrefix("+")
            return formes.any { it.startsWith(p) || (p.startsWith("+") && it.startsWith(sansPlus) && !it.startsWith("0")) }
        }

        /** Le numéro figure-t-il dans les blocages locaux, en entier ou par préfixe ? */
        fun correspond(address: String, blocages: List<LocalBlock>): Boolean {
            val key = PhoneNumbers.key(address)
            return blocages.any { b ->
                if (b.addressKey.startsWith(PREFIX)) matchesPrefix(address, b.addressKey.removePrefix(PREFIX)) else b.addressKey == key
            }
        }

        fun matchesSpam(body: String?, words: Collection<String>): Boolean {
            if (body.isNullOrBlank() || words.isEmpty()) return false
            val b = body.lowercase()
            return words.any { b.contains(it) }
        }
    }
}
