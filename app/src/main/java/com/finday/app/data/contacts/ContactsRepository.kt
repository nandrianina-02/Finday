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
    /** Date d'anniversaire brute (« AAAA-MM-JJ » ou « --MM-JJ »), null si absente. */
    val birthday: String? = null,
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
    /** Date d'anniversaire au format Android, vide si aucune. */
    val birthday: String = "",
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
        var anniversaire: String? = null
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
                    CommonDataKinds.Event.CONTENT_ITEM_TYPE -> if (c.int(Data.DATA2) == CommonDataKinds.Event.TYPE_BIRTHDAY && !d1.isNullOrBlank()) {
                        anniversaire = anniversaire ?: d1
                    }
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
        ContactDetail(id, lookup, name, given, family, photo, starred, org, title, phones, emails, addresses, note, raws.toList(), accounts, anniversaire)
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
            // Seul l'anniversaire est réécrit : les autres dates (fête, mariage) restent intactes.
            ops += ContentProviderOperation.newDelete(Data.CONTENT_URI)
                .withSelection(
                    "${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ? AND ${CommonDataKinds.Event.TYPE} = ?",
                    arrayOf(rawContactId.toString(), CommonDataKinds.Event.CONTENT_ITEM_TYPE, CommonDataKinds.Event.TYPE_BIRTHDAY.toString()),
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
        if (draft.birthday.isNotBlank()) {
            ops += insert(CommonDataKinds.Event.CONTENT_ITEM_TYPE)
                .withValue(CommonDataKinds.Event.START_DATE, draft.birthday.trim())
                .withValue(CommonDataKinds.Event.TYPE, CommonDataKinds.Event.TYPE_BIRTHDAY)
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

    /**
     * Le numéro est-il dans le répertoire ? Contrairement à [lookup], distingue
     * « inconnu » (false) de « impossible à savoir » (null : lecture des contacts
     * refusée ou fournisseur indisponible). Les décisions qui pénalisent un
     * inconnu (suppression, refus d'appel, rangement en spam) ne doivent rien
     * faire dans ce second cas, sinon tous les proches deviennent des inconnus.
     */
    suspend fun estConnu(number: String?): Boolean? = withContext(Dispatchers.IO) {
        if (number.isNullOrBlank() || !canRead()) return@withContext null
        if (index.value.find(number) != null) return@withContext true
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        resolver.safeQuery(uri, arrayOf(ContactsContract.PhoneLookup._ID))?.use { c -> c.moveToFirst() }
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

    /**
     * Anniversaires de tous les contacts visibles. Les noms et photos viennent
     * de la liste déjà chargée, pour ne pas multiplier les requêtes.
     */
    suspend fun birthdays(): List<com.finday.app.data.birthdays.Birthday> = withContext(Dispatchers.IO) {
        if (!canRead()) return@withContext emptyList()
        val parId = (contacts.value ?: loadAll()).orEmpty().associateBy { it.id }
        val vus = HashSet<Long>()
        resolver.safeQuery(
            Data.CONTENT_URI,
            arrayOf(Data.CONTACT_ID, CommonDataKinds.Event.START_DATE),
            "${Data.MIMETYPE} = ? AND ${CommonDataKinds.Event.TYPE} = ?",
            arrayOf(CommonDataKinds.Event.CONTENT_ITEM_TYPE, CommonDataKinds.Event.TYPE_BIRTHDAY.toString()),
            null,
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.long(Data.CONTACT_ID)
                    val contact = parId[id] ?: continue
                    val date = com.finday.app.data.birthdays.BirthDate.parse(c.str(CommonDataKinds.Event.START_DATE)) ?: continue
                    // Un contact synchronisé par plusieurs comptes peut porter la date plusieurs fois.
                    if (!vus.add(id)) continue
                    add(com.finday.app.data.birthdays.Birthday(id, contact.name, contact.photoUri, contact.primaryNumber, date))
                }
            }
        }.orEmpty()
    }

    /**
     * Fiche « Moi » du téléphone (ContactsContract.Profile), pour « Mon QR
     * code ». Null si l'utilisateur ne l'a jamais remplie.
     */
    suspend fun profile(): ContactDetail? = withContext(Dispatchers.IO) {
        if (!canRead()) return@withContext null
        val (pid, nom) = resolver.safeQuery(
            ContactsContract.Profile.CONTENT_URI,
            arrayOf(Contacts._ID, Contacts.DISPLAY_NAME_PRIMARY),
        )?.use { c -> if (c.moveToFirst()) c.long(Contacts._ID) to c.str(Contacts.DISPLAY_NAME_PRIMARY).orEmpty() else null }
            ?: return@withContext null
        val phones = mutableListOf<ContactPhone>()
        val emails = mutableListOf<Labeled>()
        resolver.safeQuery(
            Uri.withAppendedPath(ContactsContract.Profile.CONTENT_URI, Contacts.Data.CONTENT_DIRECTORY),
            arrayOf(Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3),
        )?.use { c ->
            while (c.moveToNext()) {
                val d1 = c.str(Data.DATA1) ?: continue
                when (c.str(Data.MIMETYPE)) {
                    CommonDataKinds.Phone.CONTENT_ITEM_TYPE -> if (phones.none { PhoneNumbers.same(it.number, d1) }) {
                        phones += ContactPhone(d1, c.int(Data.DATA2), c.str(Data.DATA3))
                    }
                    CommonDataKinds.Email.CONTENT_ITEM_TYPE -> emails += Labeled(d1, c.int(Data.DATA2), c.str(Data.DATA3))
                }
            }
        }
        if (nom.isBlank() && phones.isEmpty()) return@withContext null
        ContactDetail(pid, "", nom, "", "", null, false, null, null, phones, emails, emptyList(), null, emptyList(), emptyList())
    }

    /** Contacts favoris, accessibles depuis le clavier (CDC 4). */
    fun favorites(): Flow<List<Contact>> = contacts.map { list -> list.orEmpty().filter { it.starred } }

    // --- Photo du contact (CDC 10) ---

    /** Contacts bruts qui composent un contact agrégé. */
    suspend fun rawContactIds(contactId: Long): List<Long> = withContext(Dispatchers.IO) {
        resolver.safeQuery(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID), "${RawContacts.CONTACT_ID} = ?", arrayOf(contactId.toString()), null)
            ?.use { c -> buildList { while (c.moveToNext()) add(c.long(RawContacts._ID)) } }.orEmpty()
    }

    /**
     * Écrit la photo en pleine définition : le fournisseur en tire lui-même
     * la vignette. Passer par DisplayPhoto évite de stocker une image lourde
     * dans la table des données.
     */
    suspend fun setPhoto(rawContactId: Long, jpeg: ByteArray): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.withAppendedPath(
                ContentUris.withAppendedId(RawContacts.CONTENT_URI, rawContactId),
                RawContacts.DisplayPhoto.CONTENT_DIRECTORY,
            )
            resolver.openAssetFileDescriptor(uri, "rw")?.use { fd ->
                fd.createOutputStream().use { it.write(jpeg) }
            } != null
        }.getOrDefault(false)
    }

    /** Retire la photo de tous les contacts bruts du contact, sinon une autre resterait affichée. */
    suspend fun removePhoto(contactId: Long): Boolean = withContext(Dispatchers.IO) {
        val raws = rawContactIds(contactId)
        if (raws.isEmpty()) return@withContext false
        runCatching {
            resolver.delete(
                Data.CONTENT_URI,
                "${Data.RAW_CONTACT_ID} IN (${raws.joinToString(",")}) AND ${Data.MIMETYPE} = ?",
                arrayOf(CommonDataKinds.Photo.CONTENT_ITEM_TYPE),
            ) >= 0
        }.getOrDefault(false)
    }

    // --- Groupes de contacts (CDC 10, V1.5) ---

    /**
     * Groupes créés par l'utilisateur. Les groupes système (« Mes contacts »,
     * « Favoris » de Google) sont écartés : ils doublent des notions déjà
     * présentes dans Finday.
     */
    suspend fun groups(): List<ContactGroup> = withContext(Dispatchers.IO) {
        if (!canRead()) return@withContext emptyList()
        resolver.safeQuery(
            ContactsContract.Groups.CONTENT_SUMMARY_URI,
            arrayOf(
                ContactsContract.Groups._ID, ContactsContract.Groups.TITLE, ContactsContract.Groups.ACCOUNT_NAME,
                ContactsContract.Groups.ACCOUNT_TYPE, ContactsContract.Groups.SUMMARY_COUNT, ContactsContract.Groups.GROUP_IS_READ_ONLY,
            ),
            "${ContactsContract.Groups.DELETED} = 0 AND (${ContactsContract.Groups.SYSTEM_ID} IS NULL OR ${ContactsContract.Groups.SYSTEM_ID} = '')" +
                " AND ${ContactsContract.Groups.AUTO_ADD} = 0",
            null,
            "${ContactsContract.Groups.TITLE} COLLATE LOCALIZED ASC",
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val titre = c.str(ContactsContract.Groups.TITLE)?.takeIf { it.isNotBlank() } ?: continue
                    add(
                        ContactGroup(
                            id = c.long(ContactsContract.Groups._ID),
                            title = titre,
                            accountName = c.str(ContactsContract.Groups.ACCOUNT_NAME),
                            accountType = c.str(ContactsContract.Groups.ACCOUNT_TYPE),
                            memberCount = c.int(ContactsContract.Groups.SUMMARY_COUNT),
                            readOnly = c.int(ContactsContract.Groups.GROUP_IS_READ_ONLY) == 1,
                        ),
                    )
                }
            }
        }.orEmpty()
    }

    /** Identifiants des contacts membres d'un groupe. */
    suspend fun memberIds(groupId: Long): Set<Long> = withContext(Dispatchers.IO) {
        resolver.safeQuery(
            Data.CONTENT_URI, arrayOf(Data.CONTACT_ID),
            "${Data.MIMETYPE} = ? AND ${CommonDataKinds.GroupMembership.GROUP_ROW_ID} = ?",
            arrayOf(CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE, groupId.toString()), null,
        )?.use { c -> buildSet { while (c.moveToNext()) add(c.long(Data.CONTACT_ID)) } }.orEmpty()
    }

    /** Groupes dont fait partie un contact, pour sa fiche. */
    suspend fun groupsOf(contactId: Long): List<ContactGroup> {
        val ids = withContext(Dispatchers.IO) {
            resolver.safeQuery(
                Data.CONTENT_URI, arrayOf(CommonDataKinds.GroupMembership.GROUP_ROW_ID),
                "${Data.CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?",
                arrayOf(contactId.toString(), CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE), null,
            )?.use { c -> buildSet { while (c.moveToNext()) add(c.long(CommonDataKinds.GroupMembership.GROUP_ROW_ID)) } }.orEmpty()
        }
        if (ids.isEmpty()) return emptyList()
        return groups().filter { it.id in ids }
    }

    /** Comptes (type, nom) des contacts bruts d'un contact ; null pour un contact local à l'appareil. */
    private fun rawAccounts(contactId: Long): List<Triple<Long, String?, String?>> =
        resolver.safeQuery(
            RawContacts.CONTENT_URI,
            arrayOf(RawContacts._ID, RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME),
            "${RawContacts.CONTACT_ID} = ? AND ${RawContacts.DELETED} = 0", arrayOf(contactId.toString()), null,
        )?.use { c ->
            buildList { while (c.moveToNext()) add(Triple(c.long(RawContacts._ID), c.str(RawContacts.ACCOUNT_TYPE), c.str(RawContacts.ACCOUNT_NAME))) }
        }.orEmpty()

    /**
     * Crée un groupe. Un groupe appartient à un compte Android : on prend
     * celui du premier membre choisi, sinon celui d'un groupe existant. Sans
     * compte qui accepte les groupes, la création échoue et l'écran le dit
     * (CDC 22) au lieu de faire semblant.
     */
    suspend fun createGroup(title: String, firstMembers: Collection<Long>): GroupResult = withContext(Dispatchers.IO) {
        val compte = firstMembers.asSequence()
            .flatMap { rawAccounts(it).asSequence() }
            .firstOrNull { !it.second.isNullOrBlank() }
            ?.let { it.second to it.third }
            ?: groups().firstOrNull { !it.accountType.isNullOrBlank() }?.let { it.accountType to it.accountName }
        val uri = runCatching {
            resolver.insert(ContactsContract.Groups.CONTENT_URI, android.content.ContentValues().apply {
                put(ContactsContract.Groups.TITLE, title.trim())
                put(ContactsContract.Groups.GROUP_VISIBLE, 1)
                put(ContactsContract.Groups.ACCOUNT_TYPE, compte?.first)
                put(ContactsContract.Groups.ACCOUNT_NAME, compte?.second)
            })
        }.getOrNull()
        val id = uri?.let { runCatching { ContentUris.parseId(it) }.getOrNull() }
        if (id == null || id <= 0) return@withContext GroupResult.Unsupported
        val refus = if (firstMembers.isEmpty()) 0 else addMembers(id, firstMembers)
        GroupResult.Created(id, refus)
    }

    suspend fun renameGroup(groupId: Long, title: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            resolver.update(
                ContentUris.withAppendedId(ContactsContract.Groups.CONTENT_URI, groupId),
                android.content.ContentValues().apply { put(ContactsContract.Groups.TITLE, title.trim()) },
                null, null,
            ) > 0
        }.getOrDefault(false)
    }

    /** Supprime le groupe ; ses contacts restent dans le répertoire. */
    suspend fun deleteGroup(groupId: Long): Boolean = withContext(Dispatchers.IO) {
        runCatching { resolver.delete(ContentUris.withAppendedId(ContactsContract.Groups.CONTENT_URI, groupId), null, null) > 0 }
            .getOrDefault(false)
    }

    /**
     * Ajoute des contacts au groupe. L'appartenance s'écrit sur un contact
     * brut du même compte que le groupe ; un contact qui n'a pas de fiche
     * dans ce compte ne peut pas y entrer. Retourne le nombre de refus.
     */
    suspend fun addMembers(groupId: Long, contactIds: Collection<Long>): Int = withContext(Dispatchers.IO) {
        val groupe = resolver.safeQuery(
            ContentUris.withAppendedId(ContactsContract.Groups.CONTENT_URI, groupId),
            arrayOf(ContactsContract.Groups.ACCOUNT_TYPE, ContactsContract.Groups.ACCOUNT_NAME),
        )?.use { c -> if (c.moveToFirst()) c.str(ContactsContract.Groups.ACCOUNT_TYPE) to c.str(ContactsContract.Groups.ACCOUNT_NAME) else null }
            ?: return@withContext contactIds.size
        val deja = memberIds(groupId)
        val ops = ArrayList<ContentProviderOperation>()
        var refus = 0
        contactIds.filter { it !in deja }.forEach { id ->
            val raw = rawAccounts(id).firstOrNull { it.second.orEmpty() == groupe.first.orEmpty() && it.third.orEmpty() == groupe.second.orEmpty() }
            if (raw == null) {
                refus++
            } else {
                ops += ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValue(Data.RAW_CONTACT_ID, raw.first)
                    .withValue(Data.MIMETYPE, CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE)
                    .withValue(CommonDataKinds.GroupMembership.GROUP_ROW_ID, groupId)
                    .build()
            }
        }
        if (ops.isNotEmpty() && runCatching { resolver.applyBatch(ContactsContract.AUTHORITY, ops) }.isFailure) {
            refus += ops.size
        }
        refus
    }

    suspend fun removeMembers(groupId: Long, contactIds: Collection<Long>): Boolean = withContext(Dispatchers.IO) {
        val raws = contactIds.flatMap { rawContactIds(it) }
        if (raws.isEmpty()) return@withContext false
        runCatching {
            resolver.delete(
                Data.CONTENT_URI,
                "${Data.RAW_CONTACT_ID} IN (${raws.joinToString(",")}) AND ${Data.MIMETYPE} = ? AND ${CommonDataKinds.GroupMembership.GROUP_ROW_ID} = ?",
                arrayOf(CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE, groupId.toString()),
            ) > 0
        }.getOrDefault(false)
    }
}

/** Groupe de contacts d'un compte Android (CDC 10). */
data class ContactGroup(
    val id: Long,
    val title: String,
    val accountName: String?,
    val accountType: String?,
    val memberCount: Int,
    val readOnly: Boolean,
)

sealed interface GroupResult {
    /** [refused] : contacts qui n'ont pas pu entrer, faute de fiche dans le compte du groupe. */
    data class Created(val id: Long, val refused: Int) : GroupResult
    data object Unsupported : GroupResult
}
