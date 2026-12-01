package com.finday.app.data.contacts

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import com.finday.app.core.system.Perms
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.core.util.changes
import com.finday.app.core.util.int
import com.finday.app.core.util.long
import com.finday.app.core.util.safeQuery
import com.finday.app.core.util.str
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import com.finday.app.core.system.Foreground
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import java.io.OutputStream

data class ContactPhone(
    val number: String,
    /** Type ContactsContract (mobile, domicile, travail...). */
    val type: Int,
    val label: String?,
    val isPrimary: Boolean = false,
)

data class Labeled(val value: String, val type: Int, val label: String?)

/** Contact tel qu'affiché dans les listes. */
data class Contact(
    val id: Long,
    val lookupKey: String,
    val name: String,
    val photoUri: String?,
    val starred: Boolean,
    val phones: List<ContactPhone>,
) {
    val primaryNumber: String? get() = (phones.firstOrNull { it.isPrimary } ?: phones.firstOrNull())?.number
}

data class ContactDetail(
    val id: Long,
    val lookupKey: String,
    val name: String,
    val givenName: String,
    val familyName: String,
    val photoUri: String?,
    val starred: Boolean,
    val organization: String?,
    val jobTitle: String?,
    val phones: List<ContactPhone>,
    val emails: List<Labeled>,
    val addresses: List<Labeled>,
    val note: String?,
    val rawContactIds: List<Long>,
    /** Comptes d'origine (Google, SIM, appareil) : la synchronisation reste gérée par Android (CDC 16). */
    val accounts: List<String>,
)

/** Données saisies dans l'éditeur de contact. */
data class ContactDraft(
    val givenName: String = "",
    val familyName: String = "",
    val organization: String = "",
    val jobTitle: String = "",
    val phones: List<ContactPhone> = emptyList(),
    val emails: List<Labeled> = emptyList(),
    val addresses: List<Labeled> = emptyList(),
    val note: String = "",
)

/**
 * Index des numéros du répertoire, pour nommer en une passe toutes les
 * conversations et lignes du journal d'appels sans une requête par ligne.
 */
class ContactIndex(private val byKey: Map<String, Contact>) {
    fun find(address: String?): Contact? {
        val k = PhoneNumbers.key(address)
        return if (k.isEmpty()) null else byKey[k]
    }

    val isEmpty: Boolean get() = byKey.isEmpty()

    companion object {
        val EMPTY = ContactIndex(emptyMap())
    }
}

class ContactsRepository(private val context: Context, scope: CoroutineScope) {

    private val resolver = context.contentResolver

    fun canRead() = Perms.granted(context, Perms.CONTACTS_READ)
    fun canWrite() = Perms.granted(context, Perms.CONTACTS)

    /** Tous les contacts visibles, triés par nom, avec leurs numéros. */
    val contacts: StateFlow<List<Contact>?> = combine(resolver.changes(Contacts.CONTENT_URI), Foreground.tick) { _, _ -> loadAll() }
        .flowOn(Dispatchers.IO)
        .stateIn(scope, SharingStarted.Eagerly, null)

    val index: StateFlow<ContactIndex> = contacts
        .map { list ->
            val m = HashMap<String, Contact>()
            list.orEmpty().forEach { c -> c.phones.forEach { p -> m.putIfAbsent(PhoneNumbers.key(p.number), c) } }
            ContactIndex(m)
        }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, ContactIndex.EMPTY)

    private fun loadAll(): List<Contact>? {
        if (!canRead()) return null
        val phones = HashMap<Long, MutableList<ContactPhone>>()
        resolver.safeQuery(
            CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                CommonDataKinds.Phone.CONTACT_ID, CommonDataKinds.Phone.NUMBER,
                CommonDataKinds.Phone.TYPE, CommonDataKinds.Phone.LABEL, CommonDataKinds.Phone.IS_SUPER_PRIMARY,
            ),
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.long(CommonDataKinds.Phone.CONTACT_ID)
                val num = c.str(CommonDataKinds.Phone.NUMBER) ?: continue
                val list = phones.getOrPut(id) { mutableListOf() }
                // Un même numéro apparaît une fois par compte synchronisé : on dédoublonne.
                if (list.none { PhoneNumbers.same(it.number, num) }) {
                    list += ContactPhone(
                        num, c.int(CommonDataKinds.Phone.TYPE), c.str(CommonDataKinds.Phone.LABEL),
                        c.int(CommonDataKinds.Phone.IS_SUPER_PRIMARY) == 1,
                    )
                }
            }
        }
        val out = ArrayList<Contact>()
        resolver.safeQuery(
            Contacts.CONTENT_URI,
            arrayOf(Contacts._ID, Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME_PRIMARY, Contacts.PHOTO_THUMBNAIL_URI, Contacts.STARRED),
            null, null,
            "${Contacts.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.long(Contacts._ID)
                val name = c.str(Contacts.DISPLAY_NAME_PRIMARY)?.takeIf { it.isNotBlank() } ?: continue
                out += Contact(
                    id = id,
                    lookupKey = c.str(Contacts.LOOKUP_KEY).orEmpty(),
                    name = name,
                    photoUri = c.str(Contacts.PHOTO_THUMBNAIL_URI),
                    starred = c.int(Contacts.STARRED) == 1,
                    phones = phones[id].orEmpty(),
                )
            }
        }
        return out
    }

    /** Fiche complète d'un contact ; null s'il a été supprimé entre-temps (CDC 11). */
    suspend fun detail(id: Long): ContactDetail? = withContext(Dispatchers.IO) {
        if (!canRead()) return@withContext null
        var lookup = ""
        var name = ""
        var photo: String? = null
        var starred = false
        resolver.safeQuery(
            ContentUris.withAppendedId(Contacts.CONTENT_URI, id),
            arrayOf(Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME_PRIMARY, Contacts.PHOTO_URI, Contacts.STARRED),
        )?.use { c ->
            if (!c.moveToFirst()) return@withContext null
            lookup = c.str(Contacts.LOOKUP_KEY).orEmpty()
            name = c.str(Contacts.DISPLAY_NAME_PRIMARY).orEmpty()
            photo = c.str(Contacts.PHOTO_URI)
            starred = c.int(Contacts.STARRED) == 1
        } ?: return@withContext null

        var given = ""
        var family = ""
        var org: String? = null
        var title: String? = null
        var note: String? = null
        val phones = mutableListOf<ContactPhone>()
        val emails = mutableListOf<Labeled>()
        val addresses = mutableListOf<Labeled>()
        val raws = linkedSetOf<Long>()
        resolver.safeQuery(
            Data.CONTENT_URI,
            arrayOf(Data.RAW_CONTACT_ID, Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3, Data.DATA4, Data.DATA5, Data.IS_SUPER_PRIMARY),
            "${Data.CONTACT_ID} = ?", arrayOf(id.toString()), null,
        )?.use { c ->
            while (c.moveToNext()) {
                raws += c.long(Data.RAW_CONTACT_ID)
                val d1 = c.str(Data.DATA1)
                when (c.str(Data.MIMETYPE)) {
                    CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE -> {
                        given = c.str(CommonDataKinds.StructuredName.GIVEN_NAME).orEmpty()
                        family = c.str(CommonDataKinds.StructuredName.FAMILY_NAME).orEmpty()
                    }
                    CommonDataKinds.Phone.CONTENT_ITEM_TYPE -> if (d1 != null && phones.none { PhoneNumbers.same(it.number, d1) }) {
                        phones += ContactPhone(d1, c.int(Data.DATA2), c.str(Data.DATA3), c.int(Data.IS_SUPER_PRIMARY) == 1)
                    }
                    CommonDataKinds.Email.CONTENT_ITEM_TYPE -> if (d1 != null && emails.none { it.value.equals(d1, true) }) {
                        emails += Labeled(d1, c.int(Data.DATA2), c.str(Data.DATA3))
                    }
                    CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE -> if (!d1.isNullOrBlank()) {
                        addresses += Labeled(d1, c.int(Data.DATA2), c.str(Data.DATA3))
                    }
                    CommonDataKinds.Organization.CONTENT_ITEM_TYPE -> {
                        org = d1?.takeIf { it.isNotBlank() } ?: org
                        title = c.str(Data.DATA4)?.takeIf { it.isNotBlank() } ?: title
                    }
                    CommonDataKinds.Note.CONTENT_ITEM_TYPE -> note = d1?.takeIf { it.isNotBlank() } ?: note
                }
            }
        }
        val accounts = mutableListOf<String>()
        if (raws.isNotEmpty()) {
            resolver.safeQuery(
                RawContacts.CONTENT_URI,
                arrayOf(RawContacts.ACCOUNT_NAME, RawContacts.ACCOUNT_TYPE),
                "${RawContacts._ID} IN (${raws.joinToString(",")})", null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val n = c.str(RawContacts.ACCOUNT_NAME) ?: c.str(RawContacts.ACCOUNT_TYPE)
                    if (n != null && n !in accounts) accounts += n
                }
            }
        }
        ContactDetail(id, lookup, name, given, family, photo, starred, org, title, phones, emails, addresses, note, raws.toList(), accounts)
    }

    suspend fun setStarred(id: Long, starred: Boolean) = withContext(Dispatchers.IO) {
        runCatching {
            val values = android.content.ContentValues().apply { put(Contacts.STARRED, if (starred) 1 else 0) }
            resolver.update(ContentUris.withAppendedId(Contacts.CONTENT_URI, id), values, null, null)
        }.isSuccess
    }

    suspend fun delete(ids: Collection<Long>) = withContext(Dispatchers.IO) {
        ids.sumOf { id ->
            runCatching { resolver.delete(ContentUris.withAppendedId(Contacts.CONTENT_URI, id), null, null) }.getOrDefault(0)
        }
    }

    /**
     * Crée un contact (rawContactId null) ou réécrit les champs édités du
     * premier contact brut. Retourne l'identifiant du contact agrégé.
     */
    suspend fun save(draft: ContactDraft, rawContactId: Long?): Long? = withContext(Dispatchers.IO) {
        val ops = ArrayList<ContentProviderOperation>()
        val backRef = rawContactId == null
        if (backRef) {
            // Contact local à l'appareil : Finday ne choisit pas de compte de synchronisation à la place de l'utilisateur.
            ops += ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                .withValue(RawContacts.ACCOUNT_TYPE, null)
                .withValue(RawContacts.ACCOUNT_NAME, null)
                .build()
        } else {
            val types = listOf(
                CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE, CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
                CommonDataKinds.Email.CONTENT_ITEM_TYPE, CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE,
                CommonDataKinds.Organization.CONTENT_ITEM_TYPE, CommonDataKinds.Note.CONTENT_ITEM_TYPE,
            )
            ops += ContentProviderOperation.newDelete(Data.CONTENT_URI)
                .withSelection(
                    "${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} IN (${types.joinToString(",") { "?" }})",
                    arrayOf(rawContactId.toString()) + types,
                )
                .build()
        }
        fun insert(mime: String): ContentProviderOperation.Builder {
            val b = ContentProviderOperation.newInsert(Data.CONTENT_URI).withValue(Data.MIMETYPE, mime)
            return if (backRef) b.withValueBackReference(Data.RAW_CONTACT_ID, 0) else b.withValue(Data.RAW_CONTACT_ID, rawContactId)
        }
        ops += insert(CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
            .withValue(CommonDataKinds.StructuredName.GIVEN_NAME, draft.givenName.trim())
            .withValue(CommonDataKinds.StructuredName.FAMILY_NAME, draft.familyName.trim())
            .build()
        draft.phones.filter { it.number.isNotBlank() }.forEach {
            ops += insert(CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                .withValue(CommonDataKinds.Phone.NUMBER, it.number.trim())
                .withValue(CommonDataKinds.Phone.TYPE, it.type)
                .withValue(CommonDataKinds.Phone.LABEL, it.label)
                .build()
        }
        draft.emails.filter { it.value.isNotBlank() }.forEach {
            ops += insert(CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                .withValue(CommonDataKinds.Email.ADDRESS, it.value.trim())
                .withValue(CommonDataKinds.Email.TYPE, it.type)
                .withValue(CommonDataKinds.Email.LABEL, it.label)
                .build()
        }
        draft.addresses.filter { it.value.isNotBlank() }.forEach {
            ops += insert(CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE)
                .withValue(CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS, it.value.trim())
                .withValue(CommonDataKinds.StructuredPostal.TYPE, it.type)
                .withValue(CommonDataKinds.StructuredPostal.LABEL, it.label)
                .build()
        }
        if (draft.organization.isNotBlank() || draft.jobTitle.isNotBlank()) {
            ops += insert(CommonDataKinds.Organization.CONTENT_ITEM_TYPE)
                .withValue(CommonDataKinds.Organization.COMPANY, draft.organization.trim())
                .withValue(CommonDataKinds.Organization.TITLE, draft.jobTitle.trim())
                .build()
        }
        if (draft.note.isNotBlank()) {
            ops += insert(CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                .withValue(CommonDataKinds.Note.NOTE, draft.note.trim())
                .build()
        }
        val results = runCatching { resolver.applyBatch(ContactsContract.AUTHORITY, ops) }.getOrNull() ?: return@withContext null
        val raw = rawContactId ?: results.firstOrNull()?.uri?.let { ContentUris.parseId(it) } ?: return@withContext null
        contactIdOfRaw(raw)
    }

    private fun contactIdOfRaw(raw: Long): Long? =
        resolver.safeQuery(
            ContentUris.withAppendedId(RawContacts.CONTENT_URI, raw), arrayOf(RawContacts.CONTACT_ID),
        )?.use { c -> if (c.moveToFirst()) c.long(RawContacts.CONTACT_ID) else null }

    /** Recherche rapide d'un numéro hors index (appel entrant, notification). */
    suspend fun lookup(number: String?): Contact? = withContext(Dispatchers.IO) {
        if (number.isNullOrBlank() || !canRead()) return@withContext null
        index.value.find(number)?.let { return@withContext it }
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        resolver.safeQuery(
            uri,
            arrayOf(ContactsContract.PhoneLookup._ID, ContactsContract.PhoneLookup.LOOKUP_KEY, ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI, ContactsContract.PhoneLookup.STARRED),
        )?.use { c ->
            if (!c.moveToFirst()) return@use null
            Contact(
                c.long(ContactsContract.PhoneLookup._ID),
                c.str(ContactsContract.PhoneLookup.LOOKUP_KEY).orEmpty(),
                c.str(ContactsContract.PhoneLookup.DISPLAY_NAME).orEmpty(),
                c.str(ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI),
                c.int(ContactsContract.PhoneLookup.STARRED) == 1,
                listOf(ContactPhone(number, 0, null)),
            )
        }
    }

    /** Recherche par nom, numéro ou e-mail (CDC 10). */
    suspend fun search(query: String): List<Contact> = withContext(Dispatchers.Default) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val all = contacts.value.orEmpty()
        val digits = q.filter { it.isDigit() }
        val byNameOrNumber = all.filter { c ->
            c.name.contains(q, ignoreCase = true) ||
                (digits.length >= 2 && c.phones.any { it.number.filter(Char::isDigit).contains(digits) })
        }
        if (byNameOrNumber.size >= 30 || !q.contains('@') && !q.any { it.isLetter() }) return@withContext byNameOrNumber
        val byEmail = withContext(Dispatchers.IO) {
            val ids = mutableSetOf<Long>()
            resolver.safeQuery(
                Uri.withAppendedPath(CommonDataKinds.Email.CONTENT_FILTER_URI, Uri.encode(q)),
                arrayOf(CommonDataKinds.Email.CONTACT_ID),
            )?.use { c -> while (c.moveToNext()) ids += c.long(CommonDataKinds.Email.CONTACT_ID) }
            ids
        }
        (byNameOrNumber + all.filter { it.id in byEmail && it !in byNameOrNumber })
    }

    /** Fiche vCard d'un contact, pour le partage (CDC 11). */
    fun vcardUri(lookupKey: String): Uri = Uri.withAppendedPath(Contacts.CONTENT_VCARD_URI, lookupKey)

    /** Export VCF de plusieurs contacts vers un fichier choisi par l'utilisateur (CDC 10). */
    suspend fun exportVcf(lookupKeys: List<String>, out: OutputStream): Boolean = withContext(Dispatchers.IO) {
        if (lookupKeys.isEmpty()) return@withContext false
        runCatching {
            // Par paquets : une URI trop longue est refusée par le fournisseur.
            lookupKeys.chunked(200).forEach { paquet ->
                val uri = Uri.withAppendedPath(Contacts.CONTENT_MULTI_VCARD_URI, Uri.encode(paquet.joinToString(":")))
                resolver.openAssetFileDescriptor(uri, "r")?.use { fd ->
                    fd.createInputStream().use { it.copyTo(out) }
                }
            }
            out.flush()
            true
        }.getOrDefault(false)
    }

    /** Fusion contrôlée de doublons : Android agrège les contacts bruts (CDC 10). */
    suspend fun merge(contactIds: List<Long>): Boolean = withContext(Dispatchers.IO) {
        val raws = contactIds.flatMap { id ->
            resolver.safeQuery(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID), "${RawContacts.CONTACT_ID} = ?", arrayOf(id.toString()), null)
                ?.use { c -> buildList { while (c.moveToNext()) add(c.long(RawContacts._ID)) } }.orEmpty()
        }
        if (raws.size < 2) return@withContext false
        val first = raws.first()
        val ops = ArrayList<ContentProviderOperation>()
        raws.drop(1).forEach { other ->
            ops += ContentProviderOperation.newUpdate(ContactsContract.AggregationExceptions.CONTENT_URI)
                .withValue(ContactsContract.AggregationExceptions.TYPE, ContactsContract.AggregationExceptions.TYPE_KEEP_TOGETHER)
                .withValue(ContactsContract.AggregationExceptions.RAW_CONTACT_ID1, first)
                .withValue(ContactsContract.AggregationExceptions.RAW_CONTACT_ID2, other)
                .build()
        }
        runCatching { resolver.applyBatch(ContactsContract.AUTHORITY, ops) }.isSuccess
    }

    /** Groupes de doublons probables : même numéro ou même nom (CDC 10). */
    fun duplicates(): List<List<Contact>> {
        val all = contacts.value.orEmpty()
        val groups = mutableListOf<List<Contact>>()
        val vus = mutableSetOf<Long>()
        val parNumero = HashMap<String, MutableList<Contact>>()
        all.forEach { c -> c.phones.map { PhoneNumbers.key(it.number) }.distinct().forEach { k -> if (k.length >= 7) parNumero.getOrPut(k) { mutableListOf() } += c } }
        parNumero.values.filter { it.size > 1 }.forEach { g ->
            val distincts = g.distinctBy { it.id }
            if (distincts.size > 1 && distincts.none { it.id in vus }) {
                groups += distincts; vus += distincts.map { it.id }
            }
        }
        all.groupBy { it.name.trim().lowercase() }.values.filter { it.size > 1 }.forEach { g ->
            val reste = g.filter { it.id !in vus }
            if (reste.size > 1) {
                groups += reste; vus += reste.map { it.id }
            }
        }
        return groups
    }

    fun typeLabel(type: Int, label: String?): String =
        CommonDataKinds.Phone.getTypeLabel(context.resources, type, label).toString()

    fun emailTypeLabel(type: Int, label: String?): String =
        CommonDataKinds.Email.getTypeLabel(context.resources, type, label).toString()

    fun addressTypeLabel(type: Int, label: String?): String =
        CommonDataKinds.StructuredPostal.getTypeLabel(context.resources, type, label).toString()

    /** Contacts favoris, accessibles depuis le clavier (CDC 4). */
    fun favorites(): Flow<List<Contact>> = contacts.map { list -> list.orEmpty().filter { it.starred } }
}
