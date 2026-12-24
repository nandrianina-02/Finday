package com.finday.app.data.sms

import com.finday.app.core.log.Journal
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.Telephony
import com.finday.app.core.db.Draft
import com.finday.app.core.db.FindayDatabase
import com.finday.app.core.db.SenderCategory
import com.finday.app.core.db.ThreadMeta
import com.finday.app.core.prefs.Preferences
import com.finday.app.core.security.Vault
import com.finday.app.core.system.Perms
import com.finday.app.core.system.Roles
import com.finday.app.core.system.Foreground
import com.finday.app.core.util.Categorizer
import com.finday.app.core.util.Category
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.core.util.changes
import com.finday.app.core.util.int
import com.finday.app.core.util.long
import com.finday.app.core.util.safeQuery
import com.finday.app.core.util.str
import com.finday.app.data.block.BlockRepository
import com.finday.app.data.contacts.ContactIndex
import com.finday.app.data.contacts.ContactsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/** Boîte d'un message : reçu, envoyé, en cours d'envoi, échoué (CDC 7). */
enum class Box { RECEIVED, SENT, SENDING, FAILED, DRAFT }

/**
 * Accusé de remise, seulement s'il est réellement fourni par l'opérateur
 * (CDC 9) : NONE quand l'information n'existe pas, jamais supposée.
 */
enum class Delivery { NONE, PENDING, DELIVERED, FAILED }

data class MmsPart(val id: Long, val contentType: String, val text: String?, val uri: Uri) {
    val isImage get() = contentType.startsWith("image/")
    val isVideo get() = contentType.startsWith("video/")
    val isAudio get() = contentType.startsWith("audio/")
    val isVcard get() = contentType.contains("vcard", ignoreCase = true)
}

data class Message(
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val box: Box,
    val delivery: Delivery,
    val read: Boolean,
    val subscriptionId: Int,
    val isMms: Boolean = false,
    val parts: List<MmsPart> = emptyList(),
    val subject: String? = null,
    /** Avis de MMS pas encore téléchargé (CDC 8) : le contenu reste sur le serveur de l'opérateur. */
    val mmsPending: Boolean = false,
    val mmsSize: Long = 0L,
    /** Expiration de l'avis côté opérateur, en millisecondes ; 0 si inconnue. */
    val mmsExpiry: Long = 0L,
    /** Message passé par Internet (Finday ou UniChat) et non par le réseau mobile. */
    val viaInternet: Boolean = false,
    /** Identifiant du message Internet ; null pour un SMS ou un MMS. */
    val internetId: String? = null,
    /** Nom de l'auteur, pour les messages reçus d'un groupe Internet ; null ailleurs. */
    val author: String? = null,
    /** Message Internet sortant dont le correspondant a accusé la lecture (jamais renseigné pour un SMS, CDC 9). */
    val seen: Boolean = false,
    /** Dates (ms) des accusés de remise et de lecture d'un message Internet sortant ; 0 si inconnues. */
    val deliveredAt: Long = 0L,
    val readAt: Long = 0L,
    /** Message Internet lu dans la base d'un compte déconnecté ou ancien (lecture seule) : son libellé, vide s'il est inconnu ; null sinon. */
    val compteArchive: String? = null,
) {
    /** Clé stable pour les listes : un SMS, un MMS et un message Internet peuvent partager un identifiant. */
    val key: String get() = if (viaInternet) "i$internetId" else (if (isMms) "m" else "s") + id
    val isOutgoing: Boolean get() = box != Box.RECEIVED
    val uri: Uri get() = ContentUris.withAppendedId(if (isMms) Telephony.Mms.CONTENT_URI else Telephony.Sms.CONTENT_URI, id)
}

data class Conversation(
    val threadId: Long,
    val addresses: List<String>,
    /** Nom du contact, sinon numéro mis en forme ou nom de l'expéditeur. */
    val title: String,
    val contactId: Long?,
    val photoUri: String?,
    val snippet: String,
    val date: Long,
    val unread: Int,
    val messageCount: Int,
    val pinned: Boolean,
    val archived: Boolean,
    val spam: Boolean,
    val category: Category,
    /** Expéditeur absent du répertoire (CDC 6 : proposer l'ajout). */
    val isUnknown: Boolean,
    val hasError: Boolean,
    val hasAttachment: Boolean,
    val draft: String?,
    /** Notifications coupées jusqu'à cette date (ms) ; Long.MAX_VALUE = toujours. */
    val muteUntil: Long = 0L,
    /** Conversation privée : cachée de la liste principale. */
    val hidden: Boolean = false,
    /** Date d'épinglage (ms), 0 si elle n'est pas épinglée : la synchronisation web la publie pour trier pareil. */
    val pinnedAt: Long = 0L,
    /**
     * Sens et accusé du dernier message : la liste montre un pictogramme d'état devant
     * l'aperçu quand il vient de l'utilisateur, au lieu d'un préfixe « Vous : ».
     */
    val lastBox: Box = Box.RECEIVED,
    val lastDelivery: Delivery = Delivery.NONE,
) {
    val muted: Boolean get() = muteUntil > System.currentTimeMillis()
    val address: String get() = addresses.firstOrNull().orEmpty()
    val isGroup: Boolean get() = addresses.size > 1
    val canReply: Boolean get() = addresses.any { PhoneNumbers.isDialable(it) }
}

/** Message important tel qu'affiché : copie déchiffrée de son texte. */
data class StarredItem(
    val key: String,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val outgoing: Boolean,
)

/** Dates par requête pour retrouver les derniers messages : sous la limite d'expression de SQLite. */
private const val LOT_DATES = 400

private data class RawThread(
    val id: Long,
    val date: Long,
    val count: Int,
    val recipientIds: List<Long>,
    val snippet: String,
    val read: Boolean,
    val error: Boolean,
    val attachment: Boolean,
)

class SmsRepository(
    private val context: Context,
    private val db: FindayDatabase,
    private val contacts: ContactsRepository,
    private val blocks: BlockRepository,
    private val prefs: Preferences,
    scope: CoroutineScope,
) {
    private val resolver = context.contentResolver

    fun canRead() = Perms.granted(context, Perms.SMS_READ)
    fun isDefault() = Roles.isDefaultSms(context)

    private val threadsUri: Uri = Uri.parse("content://mms-sms/conversations?simple=true")
    private val canonicalUri: Uri = Uri.parse("content://mms-sms/canonical-addresses")

    private data class Locales(
        val metas: Map<Long, ThreadMeta>,
        val categories: Map<String, Category>,
        val drafts: Map<String, String>,
        val blocked: Set<String>,
        val spamWords: List<String>,
    )

    private val locales: Flow<Locales> = combine(
        db.threadMeta().observeAll(),
        db.senderCategories().observeAll(),
        db.drafts().observeAll(),
        blocks.observeKeys(),
        blocks.observeSpamWords(),
    ) { metas, cats, drafts, blocked, words ->
        Locales(
            metas.associateBy { it.threadId },
            cats.mapNotNull { c -> Category.of(c.category)?.let { c.addressKey to it } }.toMap(),
            drafts.mapNotNull { d -> Vault.decrypt(d.cipherText)?.takeIf { it.isNotBlank() }?.let { d.key to it } }.toMap(),
            blocked,
            words,
        )
    }

    /**
     * Toutes les conversations, les épinglées d'abord puis par date (CDC 6).
     * Null tant que l'accès aux SMS n'est pas accordé.
     */
    val conversations: StateFlow<List<Conversation>?> = combine(
        combine(resolver.changes(Telephony.MmsSms.CONTENT_URI, Telephony.Sms.CONTENT_URI), Foreground.tick) { _, _ -> },
        contacts.index,
        locales,
        prefs.settings,
    ) { _, index, loc, settings ->
        loadConversations(index, loc, settings.autoCategories, settings.spamFilter)
    }
        .flowOn(Dispatchers.IO)
        .stateIn(scope, SharingStarted.WhileSubscribed(10_000), null)

    /**
     * Adresses des conversations à un seul correspondant, sans le reste du chargement
     * (non-lus, échecs, catégories, brouillons). La découverte des comptes Internet
     * n'a besoin que de cela et tourne aussi sans écran ouvert : s'abonner à
     * [conversations] maintiendrait le chargement complet à chaque SMS reçu (CDC 19).
     * Null tant que l'accès aux SMS n'est pas accordé.
     */
    val adressesIndividuelles: Flow<Set<String>?> =
        combine(resolver.changes(Telephony.MmsSms.CONTENT_URI, Telephony.Sms.CONTENT_URI), Foreground.tick) { _, _ -> }
            .map { lireAdressesIndividuelles() }
            .flowOn(Dispatchers.IO)

    private fun lireAdressesIndividuelles(): Set<String>? {
        if (!canRead()) return null
        val canon = canonicalAddresses()
        return rawThreads().mapNotNullTo(HashSet()) { t ->
            t.recipientIds.mapNotNull { canon[it] }.filter { it.isNotBlank() }.singleOrNull()
        }
    }

    /** Total de messages non lus hors archives et spam, pour la pastille de l'onglet. */
    val unreadTotal: Flow<Int> = conversations.map { l ->
        l.orEmpty().filter { !it.archived && !it.spam && !it.hidden }.sumOf { it.unread }
    }

    private fun canonicalAddresses(): Map<Long, String> =
        resolver.safeQuery(canonicalUri, arrayOf("_id", "address"))?.use { c ->
            buildMap { while (c.moveToNext()) put(c.long("_id"), c.str("address").orEmpty()) }
        }.orEmpty()

    private fun rawThreads(selection: String? = null, args: Array<String>? = null): List<RawThread> =
        resolver.safeQuery(
            threadsUri,
            arrayOf("_id", "date", "message_count", "recipient_ids", "snippet", "read", "error", "has_attachment"),
            selection, args, "date DESC",
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val count = c.int("message_count")
                    if (count == 0) continue
                    add(
                        RawThread(
                            id = c.long("_id"),
                            date = c.long("date"),
                            count = count,
                            recipientIds = c.str("recipient_ids").orEmpty().split(' ').mapNotNull { it.toLongOrNull() },
                            snippet = c.str("snippet").orEmpty(),
                            read = c.int("read", 1) == 1,
                            error = c.int("error") != 0,
                            attachment = c.int("has_attachment") == 1,
                        ),
                    )
                }
            }
        }.orEmpty()

    private fun unreadCounts(): Map<Long, Int> {
        val m = HashMap<Long, Int>()
        resolver.safeQuery(
            Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms.THREAD_ID),
            "${Telephony.Sms.READ} = 0 AND ${Telephony.Sms.TYPE} = ${Telephony.Sms.MESSAGE_TYPE_INBOX}", null, null,
        )?.use { c -> while (c.moveToNext()) m.merge(c.long(Telephony.Sms.THREAD_ID), 1) { a, b -> a + b } }
        resolver.safeQuery(
            Telephony.Mms.CONTENT_URI, arrayOf(Telephony.Mms.THREAD_ID),
            "${Telephony.Mms.READ} = 0 AND ${Telephony.Mms.MESSAGE_BOX} = ${Telephony.Mms.MESSAGE_BOX_INBOX}", null, null,
        )?.use { c -> while (c.moveToNext()) m.merge(c.long(Telephony.Mms.THREAD_ID), 1) { a, b -> a + b } }
        return m
    }

    /** Date (ms) du plus récent message échoué de chaque fil, SMS et MMS : voir EtatConversation. */
    private fun datesDernierEchec(): Map<Long, Long> {
        val m = HashMap<Long, Long>()
        resolver.safeQuery(
            Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms.THREAD_ID, Telephony.Sms.DATE),
            "${Telephony.Sms.TYPE} = ${Telephony.Sms.MESSAGE_TYPE_FAILED}", null, null,
        )?.use { c -> while (c.moveToNext()) m.merge(c.long(Telephony.Sms.THREAD_ID), c.long(Telephony.Sms.DATE)) { a, b -> maxOf(a, b) } }
        resolver.safeQuery(
            Telephony.Mms.CONTENT_URI, arrayOf(Telephony.Mms.THREAD_ID, Telephony.Mms.DATE),
            "${Telephony.Mms.MESSAGE_BOX} = ${Telephony.Mms.MESSAGE_BOX_FAILED}", null, null,
        )?.use { c -> while (c.moveToNext()) m.merge(c.long(Telephony.Mms.THREAD_ID), c.long(Telephony.Mms.DATE) * 1000L) { a, b -> maxOf(a, b) } }
        return m
    }

    /**
     * Sens et accusé du dernier message de chaque fil. La date d'un fil est celle de son
     * message le plus récent : une seule requête par lot de dates retrouve ces messages,
     * au lieu d'une requête par conversation (CDC 19 : la liste se recharge à chaque SMS).
     * Un fil dont le dernier message n'est pas retrouvé (date décalée) reste « reçu » :
     * aucun pictogramme plutôt qu'un état faux.
     */
    @Volatile
    private var etatsJournalises = false

    private fun derniersEtats(fils: List<RawThread>): Map<Long, Pair<Box, Delivery>> {
        if (fils.isEmpty()) return emptyMap()
        val vue = derniersParConversations()
        val m = HashMap(vue)
        // Repli pour les fils que la vue des conversations n'a pas rendus (fournisseur de constructeur incomplet).
        val manquants = fils.filter { it.id !in m }
        if (manquants.isNotEmpty()) derniersParFil(manquants).forEach { (fil, etat) -> m.putIfAbsent(fil, etat) }
        // Diagnostic sans contenu : combien de fils chaque méthode a su lire, une fois par lancement.
        if (!etatsJournalises) {
            etatsJournalises = true
            Journal.event("etat_dernier", "fils=${fils.size} vue=${vue.size} repli=${m.size - vue.size} sortants=${m.values.count { it.first != Box.RECEIVED }}")
        }
        return m
    }

    /**
     * Dernier message de chaque fil, en une requête : la vue « conversations »
     * d'Android rend une ligne par fil, celle de son message le plus récent.
     * Rapprocher la date du fil de celle d'un SMS ne suffit pas : sur bien des
     * téléphones, la date du fil n'est pas exactement celle du dernier message
     * (elle est arrondie, ou reprise à l'envoi), et l'état n'apparaissait alors
     * sur aucune conversation SMS.
     */
    private fun derniersParConversations(): Map<Long, Pair<Box, Delivery>> {
        val m = HashMap<Long, Pair<Box, Delivery>>()
        runCatching {
            resolver.safeQuery(
                Telephony.MmsSms.CONTENT_CONVERSATIONS_URI,
                arrayOf(
                    Telephony.Sms.THREAD_ID, Telephony.MmsSms.TYPE_DISCRIMINATOR_COLUMN,
                    Telephony.Sms.TYPE, Telephony.Sms.STATUS, Telephony.Mms.MESSAGE_BOX,
                ),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val fil = c.long(Telephony.Sms.THREAD_ID, -1L)
                    if (fil < 0) continue
                    val genre = c.str(Telephony.MmsSms.TYPE_DISCRIMINATOR_COLUMN)
                    val type = c.int(Telephony.Sms.TYPE, -1)
                    val estSms = genre == "sms" || (genre == null && type > 0)
                    m[fil] = if (estSms) {
                        if (type == Telephony.Sms.MESSAGE_TYPE_DRAFT || type < 0) continue
                        etatSms(type, c.int(Telephony.Sms.STATUS, Telephony.Sms.STATUS_NONE))
                    } else {
                        boiteMms(c.int(Telephony.Mms.MESSAGE_BOX)) to Delivery.NONE
                    }
                }
            }
        }
        return m
    }

    private fun etatSms(type: Int, status: Int): Pair<Box, Delivery> = box(type) to when {
        type != Telephony.Sms.MESSAGE_TYPE_SENT -> Delivery.NONE
        status == Telephony.Sms.STATUS_COMPLETE -> Delivery.DELIVERED
        status == Telephony.Sms.STATUS_PENDING -> Delivery.PENDING
        status == Telephony.Sms.STATUS_FAILED -> Delivery.FAILED
        else -> Delivery.NONE
    }

    private fun boiteMms(boite: Int): Box = when (boite) {
        Telephony.Mms.MESSAGE_BOX_SENT -> Box.SENT
        Telephony.Mms.MESSAGE_BOX_OUTBOX -> Box.SENDING
        Telephony.Mms.MESSAGE_BOX_FAILED -> Box.FAILED
        else -> Box.RECEIVED
    }

    /**
     * Repli exact pour les fils que la vue des conversations n'a pas rendus : le
     * message le plus récent de chaque fil, SMS et MMS comparés (dates MMS en
     * secondes). Plus coûteux, il ne porte que sur ces fils-là.
     */
    private fun derniersParFil(fils: List<RawThread>): Map<Long, Pair<Box, Delivery>> {
        val m = HashMap<Long, Pair<Box, Delivery>>()
        val dates = HashMap<Long, Long>()
        fils.map { it.id }.chunked(LOT_DATES).forEach { lot ->
            // Des nombres seulement : les écrire dans la sélection ne permet aucune injection.
            val liste = lot.joinToString(",")
            resolver.safeQuery(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.THREAD_ID, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.STATUS),
                "${Telephony.Sms.THREAD_ID} IN ($liste) AND ${Telephony.Sms.TYPE} != ${Telephony.Sms.MESSAGE_TYPE_DRAFT}",
                null, "${Telephony.Sms.DATE} DESC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val fil = c.long(Telephony.Sms.THREAD_ID)
                    if (fil in m) continue
                    dates[fil] = c.long(Telephony.Sms.DATE)
                    m[fil] = etatSms(c.int(Telephony.Sms.TYPE), c.int(Telephony.Sms.STATUS, Telephony.Sms.STATUS_NONE))
                }
            }
            val vusMms = HashSet<Long>()
            resolver.safeQuery(
                Telephony.Mms.CONTENT_URI,
                arrayOf(Telephony.Mms.THREAD_ID, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX),
                "${Telephony.Mms.THREAD_ID} IN ($liste) AND ${Telephony.Mms.MESSAGE_BOX} != ${Telephony.Mms.MESSAGE_BOX_DRAFTS}",
                null, "${Telephony.Mms.DATE} DESC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val fil = c.long(Telephony.Mms.THREAD_ID)
                    if (!vusMms.add(fil)) continue
                    if (c.long(Telephony.Mms.DATE) * 1000L > (dates[fil] ?: -1L)) {
                        m[fil] = boiteMms(c.int(Telephony.Mms.MESSAGE_BOX)) to Delivery.NONE
                    }
                }
            }
        }
        return m
    }

    private fun loadConversations(index: ContactIndex, loc: Locales, autoCat: Boolean, spamFilter: Boolean): List<Conversation>? {
        if (!canRead()) return null
        val canon = canonicalAddresses()
        val unread = unreadCounts()
        val echecs = datesDernierEchec()
        val fils = rawThreads()
        val derniers = derniersEtats(fils)
        return fils.map { t ->
            val addresses = t.recipientIds.mapNotNull { canon[it] }.filter { it.isNotBlank() }
            val first = addresses.firstOrNull().orEmpty()
            val contact = if (addresses.size == 1) index.find(first) else null
            val title = when {
                addresses.size > 1 -> addresses.joinToString(", ") { a -> index.find(a)?.name?.substringBefore(' ') ?: PhoneNumbers.pretty(a) }
                contact != null -> contact.name
                first.isNotBlank() -> PhoneNumbers.pretty(first)
                else -> ""
            }
            val key = PhoneNumbers.key(first)
            val meta = loc.metas[t.id]
            val category = when {
                addresses.size > 1 -> Category.PERSONAL
                loc.categories[key] != null -> loc.categories.getValue(key)
                !autoCat -> Category.PERSONAL
                else -> Categorizer.categorize(first, t.snippet, contact != null)
            }
            val spam = (meta?.spam == true) ||
                (addresses.size == 1 && key in loc.blocked) ||
                (spamFilter && contact == null && BlockRepository.matchesSpam(t.snippet, loc.spamWords))
            Conversation(
                threadId = t.id,
                addresses = addresses,
                title = title,
                contactId = contact?.id,
                photoUri = contact?.photoUri,
                snippet = t.snippet,
                date = t.date,
                unread = unread[t.id] ?: if (t.read) 0 else 1,
                messageCount = t.count,
                pinned = meta?.pinned == true,
                pinnedAt = if (meta?.pinned == true) meta.pinnedAt else 0L,
                archived = meta?.archived == true,
                muteUntil = meta?.muteUntil ?: 0L,
                hidden = meta?.hidden == true,
                spam = spam,
                category = category,
                isUnknown = contact == null && addresses.size == 1 && PhoneNumbers.isDialable(first),
                // La colonne « error » du fil ne retombe jamais : seul le dernier message compte.
                hasError = EtatConversation.enEchec(t.date, echecs[t.id]),
                hasAttachment = t.attachment,
                draft = loc.drafts[t.id.toString()],
                lastBox = derniers[t.id]?.first ?: Box.RECEIVED,
                lastDelivery = derniers[t.id]?.second ?: Delivery.NONE,
            )
        }.sortedWith(
            compareByDescending<Conversation> { it.pinned }
                .thenByDescending { if (it.pinned) loc.metas[it.threadId]?.pinnedAt ?: 0L else 0L }
                .thenByDescending { it.date },
        )
    }

    /** Adresses d'une conversation, même si elle n'est pas dans la liste chargée. */
    suspend fun addressesOf(threadId: Long): List<String> = withContext(Dispatchers.IO) {
        conversations.value?.firstOrNull { it.threadId == threadId }?.let { return@withContext it.addresses }
        val canon = canonicalAddresses()
        rawThreads("_id = ?", arrayOf(threadId.toString())).firstOrNull()
            ?.recipientIds?.mapNotNull { canon[it] }.orEmpty()
    }

    /** Conversation existante avec ces destinataires, ou nouvelle (vide) créée par Android. */
    suspend fun threadIdFor(addresses: Collection<String>): Long = withContext(Dispatchers.IO) {
        runCatching { Telephony.Threads.getOrCreateThreadId(context, addresses.toSet()) }.getOrDefault(0L)
    }

    /**
     * Messages d'une conversation, du plus récent au plus ancien, limités à
     * [limit] pour ouvrir vite les très longues conversations (CDC 20).
     */
    fun observeMessages(threadId: Long, limit: Int): Flow<List<Message>?> =
        combine(resolver.changes(Telephony.MmsSms.CONTENT_URI, Telephony.Sms.CONTENT_URI), Foreground.tick) { _, _ -> loadMessages(threadId, limit) }
            .flowOn(Dispatchers.IO)

    private fun box(type: Int): Box = when (type) {
        Telephony.Sms.MESSAGE_TYPE_INBOX -> Box.RECEIVED
        Telephony.Sms.MESSAGE_TYPE_SENT -> Box.SENT
        Telephony.Sms.MESSAGE_TYPE_OUTBOX, Telephony.Sms.MESSAGE_TYPE_QUEUED -> Box.SENDING
        Telephony.Sms.MESSAGE_TYPE_FAILED -> Box.FAILED
        Telephony.Sms.MESSAGE_TYPE_DRAFT -> Box.DRAFT
        else -> Box.RECEIVED
    }

    /**
     * [since] : date plancher en millisecondes (0 : tout). La synchronisation web
     * s'en sert pour ne lire que douze mois (CDC 20 : ne pas charger l'historique entier).
     */
    fun loadMessages(threadId: Long, limit: Int, since: Long = 0L): List<Message>? {
        if (!canRead()) return null
        val out = ArrayList<Message>()
        resolver.safeQuery(
            Telephony.Sms.CONTENT_URI,
            arrayOf(
                Telephony.Sms._ID, Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY,
                Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.READ, Telephony.Sms.STATUS,
                Telephony.Sms.SUBSCRIPTION_ID,
            ),
            "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.DATE} >= ?", arrayOf(threadId.toString(), since.toString()), "${Telephony.Sms.DATE} DESC",
        )?.use { c ->
            var n = 0
            while (n < limit && c.moveToNext()) {
                n++
                val type = c.int(Telephony.Sms.TYPE)
                if (type == Telephony.Sms.MESSAGE_TYPE_DRAFT) continue
                val status = c.int(Telephony.Sms.STATUS, Telephony.Sms.STATUS_NONE)
                out += Message(
                    id = c.long(Telephony.Sms._ID),
                    threadId = threadId,
                    address = c.str(Telephony.Sms.ADDRESS).orEmpty(),
                    body = c.str(Telephony.Sms.BODY).orEmpty(),
                    date = c.long(Telephony.Sms.DATE),
                    box = box(type),
                    delivery = when {
                        type != Telephony.Sms.MESSAGE_TYPE_SENT -> Delivery.NONE
                        status == Telephony.Sms.STATUS_COMPLETE -> Delivery.DELIVERED
                        status == Telephony.Sms.STATUS_PENDING -> Delivery.PENDING
                        status == Telephony.Sms.STATUS_FAILED -> Delivery.FAILED
                        else -> Delivery.NONE
                    },
                    read = c.int(Telephony.Sms.READ, 1) == 1,
                    subscriptionId = c.int(Telephony.Sms.SUBSCRIPTION_ID, -1),
                )
            }
        }
        out += loadMms(threadId, limit, since)
        out.sortByDescending { it.date }
        return if (out.size > limit) out.subList(0, limit).toList() else out
    }

    private fun loadMms(threadId: Long, limit: Int, since: Long = 0L): List<Message> {
        val out = ArrayList<Message>()
        resolver.safeQuery(
            Telephony.Mms.CONTENT_URI,
            arrayOf(
                Telephony.Mms._ID, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX, Telephony.Mms.READ, Telephony.Mms.SUBSCRIPTION_ID,
                Telephony.Mms.SUBJECT, Telephony.Mms.MESSAGE_TYPE, Telephony.Mms.MESSAGE_SIZE, Telephony.Mms.EXPIRY,
            ),
            // Les dates MMS sont en secondes.
            "${Telephony.Mms.THREAD_ID} = ? AND ${Telephony.Mms.DATE} >= ?", arrayOf(threadId.toString(), (since / 1000L).toString()), "${Telephony.Mms.DATE} DESC",
        )?.use { c ->
            var n = 0
            while (n < limit && c.moveToNext()) {
                n++
                val id = c.long(Telephony.Mms._ID)
                val avis = c.int(Telephony.Mms.MESSAGE_TYPE) == 0x82
                val parts = if (avis) emptyList() else mmsParts(id)
                val boxMms = c.int(Telephony.Mms.MESSAGE_BOX)
                out += Message(
                    id = id,
                    threadId = threadId,
                    address = (if (boxMms == Telephony.Mms.MESSAGE_BOX_INBOX) mmsSender(id) else mmsRecipient(id)).orEmpty(),
                    body = parts.filter { it.contentType == "text/plain" }.joinToString("\n") { it.text.orEmpty() },
                    // Les dates MMS sont en secondes, celles des SMS en millisecondes.
                    date = c.long(Telephony.Mms.DATE) * 1000L,
                    box = when (boxMms) {
                        Telephony.Mms.MESSAGE_BOX_INBOX -> Box.RECEIVED
                        Telephony.Mms.MESSAGE_BOX_SENT -> Box.SENT
                        Telephony.Mms.MESSAGE_BOX_OUTBOX -> Box.SENDING
                        Telephony.Mms.MESSAGE_BOX_FAILED -> Box.FAILED
                        else -> Box.RECEIVED
                    },
                    delivery = Delivery.NONE,
                    read = c.int(Telephony.Mms.READ, 1) == 1,
                    subscriptionId = c.int(Telephony.Mms.SUBSCRIPTION_ID, -1),
                    isMms = true,
                    parts = parts.filter { it.contentType != "application/smil" && it.contentType != "text/plain" },
                    subject = c.str(Telephony.Mms.SUBJECT)?.takeIf { it.isNotBlank() },
                    mmsPending = avis,
                    mmsSize = c.long(Telephony.Mms.MESSAGE_SIZE),
                    mmsExpiry = c.long(Telephony.Mms.EXPIRY) * 1000L,
                )
            }
        }
        return out
    }

    private fun mmsParts(mmsId: Long): List<MmsPart> =
        resolver.safeQuery(
            Uri.parse("content://mms/part"), arrayOf("_id", "ct", "text"),
            "mid = ?", arrayOf(mmsId.toString()), null,
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.long("_id")
                    add(MmsPart(id, c.str("ct").orEmpty(), c.str("text"), Uri.parse("content://mms/part/$id")))
                }
            }
        }.orEmpty()

    private fun mmsSender(mmsId: Long): String? =
        resolver.safeQuery(Uri.parse("content://mms/$mmsId/addr"), arrayOf("address", "type"), "type = 137", null, null)
            ?.use { c -> if (c.moveToFirst()) c.str("address") else null }

    private fun mmsRecipient(mmsId: Long): String? =
        resolver.safeQuery(Uri.parse("content://mms/$mmsId/addr"), arrayOf("address", "type"), "type = 151", null, null)
            ?.use { c -> if (c.moveToFirst()) c.str("address") else null }

    /** Recherche dans le texte des SMS accessibles (CDC 12). */
    suspend fun search(query: String, limit: Int = 60): List<Message> = withContext(Dispatchers.IO) {
        if (!canRead() || query.isBlank()) return@withContext emptyList()
        resolver.safeQuery(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms._ID, Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE),
            "${Telephony.Sms.BODY} LIKE ? ESCAPE '\\'",
            arrayOf("%" + query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"),
            "${Telephony.Sms.DATE} DESC",
        )?.use { c ->
            buildList {
                while (size < limit && c.moveToNext()) {
                    add(
                        Message(
                            id = c.long(Telephony.Sms._ID), threadId = c.long(Telephony.Sms.THREAD_ID),
                            address = c.str(Telephony.Sms.ADDRESS).orEmpty(), body = c.str(Telephony.Sms.BODY).orEmpty(),
                            date = c.long(Telephony.Sms.DATE), box = box(c.int(Telephony.Sms.TYPE)),
                            delivery = Delivery.NONE, read = true, subscriptionId = -1,
                        ),
                    )
                }
            }
        }.orEmpty()
    }

    /** Messages échangés avec ces numéros, pour l'historique unifié (CDC 11). */
    suspend fun forNumbers(numbers: Collection<String>, limit: Int = 300): List<Message> = withContext(Dispatchers.IO) {
        if (!canRead()) return@withContext emptyList()
        val keys = numbers.map { PhoneNumbers.key(it) }.filter { it.length >= 3 }.distinct()
        if (keys.isEmpty()) return@withContext emptyList()
        resolver.safeQuery(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms._ID, Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE),
            keys.joinToString(" OR ") { "${Telephony.Sms.ADDRESS} LIKE ?" },
            keys.map { "%$it" }.toTypedArray(),
            "${Telephony.Sms.DATE} DESC",
        )?.use { c ->
            buildList {
                while (size < limit && c.moveToNext()) {
                    val addr = c.str(Telephony.Sms.ADDRESS).orEmpty()
                    if (PhoneNumbers.key(addr) !in keys) continue
                    add(
                        Message(
                            id = c.long(Telephony.Sms._ID), threadId = c.long(Telephony.Sms.THREAD_ID),
                            address = addr, body = c.str(Telephony.Sms.BODY).orEmpty(),
                            date = c.long(Telephony.Sms.DATE), box = box(c.int(Telephony.Sms.TYPE)),
                            delivery = Delivery.NONE, read = true, subscriptionId = -1,
                        ),
                    )
                }
            }
        }.orEmpty()
    }

    // --- Écritures : réservées à l'application SMS par défaut (CDC 2). ---

    suspend fun markRead(threadId: Long) = withContext(Dispatchers.IO) {
        if (!isDefault()) return@withContext
        runCatching {
            val v = ContentValues().apply { put(Telephony.Sms.READ, 1); put(Telephony.Sms.SEEN, 1) }
            resolver.update(Telephony.Sms.CONTENT_URI, v, "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0", arrayOf(threadId.toString()))
            val vm = ContentValues().apply { put(Telephony.Mms.READ, 1); put(Telephony.Mms.SEEN, 1) }
            resolver.update(Telephony.Mms.CONTENT_URI, vm, "${Telephony.Mms.THREAD_ID} = ? AND ${Telephony.Mms.READ} = 0", arrayOf(threadId.toString()))
        }
    }

    /**
     * Remet en non lu le dernier message reçu d'une conversation, pour y
     * revenir plus tard (balayage « Marquer non lu »).
     */
    suspend fun markUnread(threadId: Long) = withContext(Dispatchers.IO) {
        if (!isDefault()) return@withContext
        runCatching {
            // Le dernier reçu peut être un MMS (photo, message de groupe) : on compare les deux bases,
            // sinon c'est un SMS plus ancien qui repassait en non lu. La date des MMS est en secondes.
            val sms = resolver.safeQuery(
                Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms._ID, Telephony.Sms.DATE),
                "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.TYPE} = ${Telephony.Sms.MESSAGE_TYPE_INBOX}",
                arrayOf(threadId.toString()), "${Telephony.Sms.DATE} DESC",
            )?.use { c -> if (c.moveToFirst()) c.long(Telephony.Sms._ID) to c.long(Telephony.Sms.DATE) else null }
            val mms = resolver.safeQuery(
                Telephony.Mms.CONTENT_URI, arrayOf(Telephony.Mms._ID, Telephony.Mms.DATE),
                "${Telephony.Mms.THREAD_ID} = ? AND ${Telephony.Mms.MESSAGE_BOX} = ${Telephony.Mms.MESSAGE_BOX_INBOX}",
                arrayOf(threadId.toString()), "${Telephony.Mms.DATE} DESC",
            )?.use { c -> if (c.moveToFirst()) c.long(Telephony.Mms._ID) to c.long(Telephony.Mms.DATE) * 1000L else null }
            if (mms != null && (sms == null || mms.second > sms.second)) {
                resolver.update(
                    ContentUris.withAppendedId(Telephony.Mms.CONTENT_URI, mms.first),
                    ContentValues().apply { put(Telephony.Mms.READ, 0) }, null, null,
                )
            } else if (sms != null) {
                resolver.update(
                    ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, sms.first),
                    ContentValues().apply { put(Telephony.Sms.READ, 0) }, null, null,
                )
            }
            Unit
        }
    }

    suspend fun markAllRead() = withContext(Dispatchers.IO) {
        if (!isDefault()) return@withContext
        runCatching {
            val v = ContentValues().apply { put(Telephony.Sms.READ, 1); put(Telephony.Sms.SEEN, 1) }
            resolver.update(Telephony.Sms.CONTENT_URI, v, "${Telephony.Sms.READ} = 0", null)
            val vm = ContentValues().apply { put(Telephony.Mms.READ, 1); put(Telephony.Mms.SEEN, 1) }
            resolver.update(Telephony.Mms.CONTENT_URI, vm, "${Telephony.Mms.READ} = 0", null)
        }
    }

    /** Suppression définitive de conversations (CDC 6). */
    suspend fun deleteThreads(ids: Collection<Long>): Int = withContext(Dispatchers.IO) {
        if (!isDefault()) return@withContext 0
        val n = ids.sumOf { id ->
            runCatching { resolver.delete(ContentUris.withAppendedId(Telephony.Threads.CONTENT_URI, id), null, null) }.getOrDefault(0)
        }
        db.threadMeta().delete(ids.toList())
        ids.forEach { db.drafts().delete(it.toString()) }
        n
    }

    /**
     * Supprime des messages désignés par leur clé de liste (« s » + identifiant SMS,
     * « m » + identifiant MMS), seulement s'ils appartiennent à l'un de ces fils : une
     * commande du web ne doit pas pouvoir effacer un message d'une autre conversation.
     * Rend le nombre de messages supprimés.
     */
    suspend fun deleteMessagesByKey(threadIds: Collection<Long>, keys: Collection<String>): Int = withContext(Dispatchers.IO) {
        if (!isDefault() || threadIds.isEmpty()) return@withContext 0
        val fils = threadIds.joinToString(",")
        var supprimes = 0
        for (key in keys) {
            val id = key.drop(1).toLongOrNull() ?: continue
            val (uri, colonne) = when (key.firstOrNull()) {
                's' -> Telephony.Sms.CONTENT_URI to Telephony.Sms.THREAD_ID
                'm' -> Telephony.Mms.CONTENT_URI to Telephony.Mms.THREAD_ID
                else -> continue
            }
            supprimes += runCatching {
                resolver.delete(ContentUris.withAppendedId(uri, id), "$colonne IN ($fils)", null)
            }.getOrDefault(0)
        }
        supprimes
    }

    suspend fun deleteMessage(message: Message): Boolean = withContext(Dispatchers.IO) {
        isDefault() && runCatching { resolver.delete(message.uri, null, null) > 0 }.getOrDefault(false)
    }

    /** Enregistre un SMS reçu dans la base système ; retourne son URI. */
    fun insertIncoming(address: String, body: String, date: Long, dateSent: Long, subscriptionId: Int): Uri? =
        runCatching {
            resolver.insert(Telephony.Sms.Inbox.CONTENT_URI, ContentValues().apply {
                put(Telephony.Sms.ADDRESS, address)
                put(Telephony.Sms.BODY, body)
                put(Telephony.Sms.DATE, date)
                put(Telephony.Sms.DATE_SENT, dateSent)
                put(Telephony.Sms.READ, 0)
                put(Telephony.Sms.SEEN, 0)
                put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
                if (subscriptionId >= 0) put(Telephony.Sms.SUBSCRIPTION_ID, subscriptionId)
            })
        }.getOrNull()

    /** Enregistre un SMS sortant en « boîte d'envoi » avant l'envoi réel. */
    fun insertOutgoing(address: String, body: String, subscriptionId: Int): Uri? =
        runCatching {
            resolver.insert(Telephony.Sms.CONTENT_URI, ContentValues().apply {
                put(Telephony.Sms.ADDRESS, address)
                put(Telephony.Sms.BODY, body)
                put(Telephony.Sms.DATE, System.currentTimeMillis())
                put(Telephony.Sms.READ, 1)
                put(Telephony.Sms.SEEN, 1)
                put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_OUTBOX)
                put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_NONE)
                if (subscriptionId >= 0) put(Telephony.Sms.SUBSCRIPTION_ID, subscriptionId)
            })
        }.getOrNull()

    fun updateMessage(uri: Uri, values: ContentValues) {
        runCatching { resolver.update(uri, values, null, null) }
    }

    fun threadIdOf(uri: Uri): Long =
        resolver.safeQuery(uri, arrayOf(Telephony.Sms.THREAD_ID))?.use { c -> if (c.moveToFirst()) c.long(Telephony.Sms.THREAD_ID) else 0L } ?: 0L

    /** Insertion brute pour la restauration d'une sauvegarde (CDC 16.1). */
    fun insertRaw(values: ContentValues): Boolean =
        runCatching { resolver.insert(Telephony.Sms.CONTENT_URI, values) != null }.getOrDefault(false)

    // --- Données propres à Finday ---

    private suspend fun meta(threadId: Long) = db.threadMeta().get(threadId) ?: ThreadMeta(threadId)

    suspend fun setPinned(ids: Collection<Long>, pinned: Boolean) = ids.forEach {
        db.threadMeta().upsert(meta(it).copy(pinned = pinned, pinnedAt = if (pinned) System.currentTimeMillis() else 0L))
    }

    suspend fun setArchived(ids: Collection<Long>, archived: Boolean) = ids.forEach {
        db.threadMeta().upsert(meta(it).copy(archived = archived))
    }

    suspend fun setSpam(ids: Collection<Long>, spam: Boolean) = ids.forEach {
        db.threadMeta().upsert(meta(it).copy(spam = spam))
    }

    /** Sourdine jusqu'à [until] (ms) ; 0 la lève, Long.MAX_VALUE la rend permanente. */
    suspend fun setMuted(ids: Collection<Long>, until: Long) = ids.forEach {
        db.threadMeta().upsert(meta(it).copy(muteUntil = until))
    }

    /** Conversations privées : cachées de la liste, visibles après authentification. */
    suspend fun setHidden(ids: Collection<Long>, hidden: Boolean) = ids.forEach {
        db.threadMeta().upsert(meta(it).copy(hidden = hidden))
    }

    /** Épinglage, archives, sourdine, indésirables, conversations privées : la synchronisation web suit ces changements. */
    fun observeThreadSettings(): Flow<List<ThreadMeta>> = db.threadMeta().observeAll()

    suspend fun isMuted(threadId: Long): Boolean = (db.threadMeta().get(threadId)?.muteUntil ?: 0L) > System.currentTimeMillis()

    suspend fun isHidden(threadId: Long): Boolean = db.threadMeta().get(threadId)?.hidden == true

    /** Correction de la catégorie d'un expéditeur par l'utilisateur (CDC 6). */
    suspend fun setCategory(address: String, category: Category) =
        db.senderCategories().upsert(SenderCategory(PhoneNumbers.key(address), category.key))

    suspend fun resetCategories() = db.senderCategories().clear()

    // --- Messages importants ---

    /** Clés des messages marqués importants, pour l'étoile des bulles. */
    fun observeStarredKeys(): Flow<Set<String>> = db.starred().observeKeys().map { it.toSet() }

    /** Messages importants déchiffrés, du plus récemment marqué au plus ancien. */
    fun observeStarred(): Flow<List<StarredItem>> = db.starred().observeAll().map { l ->
        l.mapNotNull { e ->
            Vault.decrypt(e.cipherText)?.let { StarredItem(e.key, e.threadId, e.address, it, e.date, e.outgoing) }
        }
    }

    suspend fun setStarred(message: Message, starred: Boolean) {
        if (starred) {
            db.starred().upsert(
                com.finday.app.core.db.StarredMessage(
                    key = message.key,
                    threadId = message.threadId,
                    address = message.address,
                    cipherText = Vault.encrypt(message.body),
                    date = message.date,
                    outgoing = message.isOutgoing,
                    starredAt = System.currentTimeMillis(),
                ),
            )
        } else {
            db.starred().delete(message.key)
        }
    }

    suspend fun unstar(key: String) = db.starred().delete(key)

    /** Brouillons conservés pendant la navigation (CDC 7), chiffrés (CDC 17). */
    suspend fun saveDraft(key: String, text: String) {
        if (text.isBlank()) db.drafts().delete(key)
        else db.drafts().upsert(Draft(key, Vault.encrypt(text), System.currentTimeMillis()))
    }

    suspend fun draft(key: String): String? = db.drafts().get(key)?.let { Vault.decrypt(it.cipherText) }

    suspend fun deleteDraft(key: String) = db.drafts().delete(key)
}
