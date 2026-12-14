package com.finday.app.data.backup

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.CallLog
import android.provider.Telephony
import com.finday.app.app
import com.finday.app.core.db.LocalBlock
import com.finday.app.core.db.QuickReply
import com.finday.app.core.db.SenderCategory
import com.finday.app.core.db.SpamWord
import com.finday.app.core.log.Journal
import com.finday.app.core.system.Perms
import com.finday.app.core.system.Roles
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.core.util.int
import com.finday.app.core.util.long
import com.finday.app.core.util.safeQuery
import com.finday.app.core.util.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.finday.app.data.mms.MmsType
import com.finday.app.data.mms.PduPart
import java.util.Base64

data class BackupOptions(
    val sms: Boolean = true,
    val calls: Boolean = true,
    val settings: Boolean = true,
    val mms: Boolean = true,
    val internet: Boolean = true,
)

enum class RestoreMode { MERGE, REPLACE }

/** Étape en cours, pour l'affichage de la progression. */
enum class BackupStep {
    READING_SMS, READING_MMS, READING_INTERNET, READING_CALLS, ENCRYPTING, WRITING, DECRYPTING,
    RESTORING_SMS, RESTORING_MMS, RESTORING_INTERNET, RESTORING_CALLS, RESTORING_SETTINGS,
}

data class BackupSummary(
    val encrypted: Boolean,
    /** Contenu connu seulement pour un fichier en clair ou après saisie du mot de passe. */
    val createdAt: Long? = null,
    val device: String? = null,
    val sms: Int? = null,
    val mms: Int? = null,
    val calls: Int? = null,
    val hasSettings: Boolean? = null,
    val internet: Int? = null,
)

data class ExportReport(
    val sms: Int,
    val calls: Int,
    val settings: Boolean,
    val callsSkipped: Boolean,
    val smsSkipped: Boolean,
    val mms: Int = 0,
    val internet: Int = 0,
)

data class RestoreReport(
    val smsAdded: Int = 0,
    val smsDuplicates: Int = 0,
    /** SMS non restaurés faute du rôle d'application SMS par défaut (CDC 2). */
    val smsNeedsRole: Boolean = false,
    val mmsAdded: Int = 0,
    val mmsDuplicates: Int = 0,
    val internetAdded: Int = 0,
    val internetDuplicates: Int = 0,
    val callsAdded: Int = 0,
    val callsDuplicates: Int = 0,
    val callsNeedPermission: Boolean = false,
    val settingsRestored: Boolean = false,
)

/**
 * Sauvegarde et restauration locales (CDC 16.1) : un fichier choisi par
 * l'utilisateur, jamais un envoi réseau. Les MMS y figurent avec leurs
 * pièces, encodées en base64 dans le même fichier.
 */
class BackupManager(private val context: Context) {

    private val container = context.app
    private val resolver = context.contentResolver

    suspend fun export(
        uri: Uri,
        options: BackupOptions,
        password: String?,
        onStep: (BackupStep) -> Unit,
    ): ExportReport = withContext(Dispatchers.IO) {
        val peutLireSms = Perms.granted(context, Perms.SMS_READ)
        val peutLireAppels = Perms.granted(context, Perms.CALL_LOG_READ)
        val sms = if (options.sms && peutLireSms) {
            withContext(Dispatchers.Main) { onStep(BackupStep.READING_SMS) }
            readSms()
        } else {
            emptyList()
        }
        val mms = if (options.mms && peutLireSms) {
            withContext(Dispatchers.Main) { onStep(BackupStep.READING_MMS) }
            readMms()
        } else {
            emptyList()
        }
        // Les messages Internet sont sur le téléphone, mais n'existent que pour le compte connecté.
        val internet = if (options.internet) {
            withContext(Dispatchers.Main) { onStep(BackupStep.READING_INTERNET) }
            container.internet.messagesPourSauvegarde()?.let { (compte, messages) -> BackupInternet(compte, messages) }
        } else {
            null
        }
        // Les discussions gardées de comptes déconnectés ou anciens font partie de ce que le téléphone conserve.
        val internetAnciens = if (options.internet) {
            container.internet.messagesAnciensPourSauvegarde().map { (compte, messages) -> BackupInternet(compte, messages) }
        } else {
            emptyList()
        }
        val appels = if (options.calls && peutLireAppels) {
            withContext(Dispatchers.Main) { onStep(BackupStep.READING_CALLS) }
            readCalls()
        } else {
            emptyList()
        }
        val fichier = BackupFile(
            createdAt = System.currentTimeMillis(),
            device = "${Build.MANUFACTURER} ${Build.MODEL}",
            sms = sms,
            mms = mms,
            internet = internet,
            internetAnciens = internetAnciens,
            calls = appels,
            settings = if (options.settings) container.prefs.exportMap() else emptyMap(),
            finday = if (options.settings) readFinday() else null,
        )
        withContext(Dispatchers.Main) { onStep(if (password.isNullOrEmpty()) BackupStep.WRITING else BackupStep.ENCRYPTING) }
        val octets = BackupCodec.encode(fichier, password)
        withContext(Dispatchers.Main) { onStep(BackupStep.WRITING) }
        resolver.openOutputStream(uri, "wt")?.use { it.write(octets) } ?: error("flux indisponible")
        container.prefs.setLastBackupAt(System.currentTimeMillis())
        Journal.event("sauvegarde", "export ${sms.size} sms, ${mms.size} mms, ${(internet?.messages?.size ?: 0) + internetAnciens.sumOf { it.messages.size }} internet, ${appels.size} appels")
        ExportReport(
            mms = mms.size,
            internet = (internet?.messages?.size ?: 0) + internetAnciens.sumOf { it.messages.size },
            sms = sms.size,
            calls = appels.size,
            settings = options.settings,
            callsSkipped = options.calls && !peutLireAppels,
            smsSkipped = options.sms && !peutLireSms,
        )
    }

    private fun readBytes(uri: Uri): ByteArray =
        resolver.openInputStream(uri)?.use { it.readBytes() } ?: throw BackupException.Corrupted()

    /** Premier regard sur un fichier : chiffré ou non, et son contenu s'il est lisible sans mot de passe. */
    suspend fun inspect(uri: Uri): BackupSummary = withContext(Dispatchers.IO) {
        val octets = readBytes(uri)
        if (BackupCodec.isEncrypted(octets)) {
            BackupSummary(encrypted = true)
        } else {
            summaryOf(BackupCodec.decode(octets, null), encrypted = false)
        }
    }

    private fun summaryOf(f: BackupFile, encrypted: Boolean) = BackupSummary(
        encrypted = encrypted,
        createdAt = f.createdAt,
        device = f.device,
        sms = f.sms.size,
        mms = f.mms.size,
        internet = (f.internet?.messages?.size ?: 0) + f.internetAnciens.sumOf { it.messages.size },
        calls = f.calls.size,
        hasSettings = f.settings.isNotEmpty() || f.finday != null,
    )

    suspend fun restore(
        uri: Uri,
        password: String?,
        mode: RestoreMode,
        options: BackupOptions,
        onStep: (BackupStep) -> Unit,
    ): RestoreReport = withContext(Dispatchers.IO) {
        withContext(Dispatchers.Main) { onStep(BackupStep.DECRYPTING) }
        val fichier = BackupCodec.decode(readBytes(uri), password)
        var rapport = RestoreReport()

        if (options.sms && fichier.sms.isNotEmpty()) {
            if (!Roles.isDefaultSms(context)) {
                rapport = rapport.copy(smsNeedsRole = true)
            } else {
                withContext(Dispatchers.Main) { onStep(BackupStep.RESTORING_SMS) }
                val (ajoutes, doublons) = restoreSms(fichier.sms, mode)
                rapport = rapport.copy(smsAdded = ajoutes, smsDuplicates = doublons)
            }
        }
        if (options.mms && fichier.mms.isNotEmpty()) {
            if (!Roles.isDefaultSms(context)) {
                rapport = rapport.copy(smsNeedsRole = true)
            } else {
                withContext(Dispatchers.Main) { onStep(BackupStep.RESTORING_MMS) }
                val (ajoutes, doublons) = restoreMms(fichier.mms, mode)
                rapport = rapport.copy(mmsAdded = ajoutes, mmsDuplicates = doublons)
            }
        }
        val sauvegardesInternet = listOfNotNull(fichier.internet) + fichier.internetAnciens
        if (options.internet && sauvegardesInternet.any { it.messages.isNotEmpty() }) {
            withContext(Dispatchers.Main) { onStep(BackupStep.RESTORING_INTERNET) }
            // Rangés dans la base du compte d'origine, connecté ou non : ils apparaissent à la connexion de ce compte,
            // ou en lecture seule parmi les discussions gardées s'il n'est pas connecté.
            var ajoutes = 0
            var doublons = 0
            for (s in sauvegardesInternet.filter { it.messages.isNotEmpty() }) {
                val (a, d) = container.internet.restaurerMessages(s.compte, s.messages, mode == RestoreMode.REPLACE)
                ajoutes += a
                doublons += d
            }
            rapport = rapport.copy(internetAdded = ajoutes, internetDuplicates = doublons)
        }
        if (options.calls && fichier.calls.isNotEmpty()) {
            if (!Perms.granted(context, Perms.CALL_LOG)) {
                rapport = rapport.copy(callsNeedPermission = true)
            } else {
                withContext(Dispatchers.Main) { onStep(BackupStep.RESTORING_CALLS) }
                val (ajoutes, doublons) = restoreCalls(fichier.calls, mode)
                rapport = rapport.copy(callsAdded = ajoutes, callsDuplicates = doublons)
            }
        }
        if (options.settings && (fichier.settings.isNotEmpty() || fichier.finday != null)) {
            withContext(Dispatchers.Main) { onStep(BackupStep.RESTORING_SETTINGS) }
            container.prefs.importMap(fichier.settings)
            fichier.finday?.let { restoreFinday(it, mode) }
            rapport = rapport.copy(settingsRestored = true)
        }
        Journal.event("sauvegarde", "restauration ${rapport.smsAdded} sms, ${rapport.callsAdded} appels")
        rapport
    }

    /**
     * Les discussions Internet seules, chiffrées par le code de restauration,
     * pour la sauvegarde en ligne : le même format que la sauvegarde locale
     * (sel tiré à chaque fois, PBKDF2, AES-GCM), qui reconnaît un mauvais code.
     * Rend les octets chiffrés et le nombre de messages qu'ils contiennent.
     */
    suspend fun exporterInternet(code: String): Pair<ByteArray, Int> = withContext(Dispatchers.IO) {
        val actuel = container.internet.messagesPourSauvegarde()?.let { (compte, messages) -> BackupInternet(compte, messages) }
        val anciens = container.internet.messagesAnciensPourSauvegarde().map { (compte, messages) -> BackupInternet(compte, messages) }
        val fichier = BackupFile(
            createdAt = System.currentTimeMillis(),
            device = "${Build.MANUFACTURER} ${Build.MODEL}",
            internet = actuel,
            internetAnciens = anciens,
        )
        val nombre = (actuel?.messages?.size ?: 0) + anciens.sumOf { it.messages.size }
        BackupCodec.encode(fichier, code) to nombre
    }

    /**
     * Range les discussions d'une sauvegarde en ligne. Toujours en fusion :
     * un message déjà présent n'est pas réécrit, si bien que relancer une
     * restauration interrompue ou déjà faite ne crée aucun doublon.
     * Rend (ajoutés, déjà présents) ; un mauvais code lève WrongPassword.
     */
    suspend fun restaurerInternet(octets: ByteArray, code: String): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val fichier = BackupCodec.decode(octets, code)
        var ajoutes = 0
        var doublons = 0
        for (s in (listOfNotNull(fichier.internet) + fichier.internetAnciens).filter { it.messages.isNotEmpty() }) {
            val (a, d) = container.internet.restaurerMessages(s.compte, s.messages, false)
            ajoutes += a
            doublons += d
        }
        Journal.event("sauvegarde-en-ligne", "restauration $ajoutes ajoutés, $doublons déjà présents")
        ajoutes to doublons
    }

    // --- Lecture ---

    private fun readSms(): List<BackupSms> =
        resolver.safeQuery(
            Telephony.Sms.CONTENT_URI,
            arrayOf(
                Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.DATE_SENT,
                Telephony.Sms.TYPE, Telephony.Sms.READ, Telephony.Sms.SUBSCRIPTION_ID,
            ),
            "${Telephony.Sms.TYPE} != ?", arrayOf(Telephony.Sms.MESSAGE_TYPE_DRAFT.toString()),
            "${Telephony.Sms.DATE} ASC",
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val adresse = c.str(Telephony.Sms.ADDRESS) ?: continue
                    add(
                        BackupSms(
                            address = adresse,
                            body = c.str(Telephony.Sms.BODY).orEmpty(),
                            date = c.long(Telephony.Sms.DATE),
                            dateSent = c.long(Telephony.Sms.DATE_SENT),
                            type = c.int(Telephony.Sms.TYPE),
                            read = c.int(Telephony.Sms.READ, 1) == 1,
                            subId = c.int(Telephony.Sms.SUBSCRIPTION_ID, -1),
                        ),
                    )
                }
            }
        }.orEmpty()

    /** Adresses d'un MMS avec leur rôle (expéditeur, destinataire, copie). */
    private fun mmsAddresses(id: Long): List<BackupMmsAddress> =
        resolver.safeQuery(Uri.parse("content://mms/$id/addr"), arrayOf("address", "type"))?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val a = c.str("address") ?: continue
                    add(BackupMmsAddress(a, c.int("type")))
                }
            }
        }.orEmpty()

    /** Premier interlocuteur : l'expéditeur d'un MMS reçu, le premier destinataire d'un envoi. */
    private fun premier(box: Int, adresses: List<BackupMmsAddress>): String {
        val role = if (box == Telephony.Mms.MESSAGE_BOX_INBOX) 137 else 151
        val a = adresses.firstOrNull { it.type == role }?.address ?: adresses.firstOrNull()?.address
        return PhoneNumbers.key(a)
    }

    /** Pièces d'un MMS ; les médias sont lus et encodés seulement si [withData]. */
    private fun mmsParts(id: Long, withData: Boolean): List<BackupMmsPart> =
        resolver.safeQuery(
            Uri.parse("content://mms/part"),
            arrayOf("_id", "ct", "name", "cl", "cid", "chset", "text"),
            "mid = ?", arrayOf(id.toString()), "_id ASC",
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val type = c.str("ct") ?: continue
                    val texte = c.str("text")
                    val estTexte = type.startsWith("text/plain") || type.contains("smil")
                    val donnees = if (!estTexte && withData) {
                        runCatching {
                            resolver.openInputStream(Uri.parse("content://mms/part/${c.long("_id")}"))?.use { it.readBytes() }
                        }.getOrNull()?.let { Base64.getEncoder().encodeToString(it) }
                    } else {
                        null
                    }
                    add(
                        BackupMmsPart(
                            contentType = type,
                            name = c.str("name"),
                            contentLocation = c.str("cl"),
                            contentId = c.str("cid"),
                            charset = c.int("chset"),
                            text = if (estTexte) texte.orEmpty() else null,
                            data = donnees,
                        ),
                    )
                }
            }
        }.orEmpty()

    /** MMS téléchargés et envoyés ; les avis non téléchargés n'ont pas de contenu à garder. */
    private fun readMms(): List<BackupMms> =
        resolver.safeQuery(
            Telephony.Mms.CONTENT_URI,
            arrayOf(Telephony.Mms._ID, Telephony.Mms.MESSAGE_BOX, Telephony.Mms.DATE, Telephony.Mms.READ, Telephony.Mms.SUBJECT, Telephony.Mms.MESSAGE_TYPE),
            "${Telephony.Mms.MESSAGE_TYPE} != ?", arrayOf(MmsType.NOTIFICATION_IND.toString()),
            "${Telephony.Mms.DATE} ASC",
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.long(Telephony.Mms._ID)
                    add(
                        BackupMms(
                            box = c.int(Telephony.Mms.MESSAGE_BOX),
                            date = c.long(Telephony.Mms.DATE) * 1000L,
                            read = c.int(Telephony.Mms.READ, 1) == 1,
                            subject = c.str(Telephony.Mms.SUBJECT)?.takeIf { it.isNotBlank() },
                            messageType = c.int(Telephony.Mms.MESSAGE_TYPE, MmsType.RETRIEVE_CONF),
                            addresses = mmsAddresses(id),
                            parts = mmsParts(id, withData = true),
                        ),
                    )
                }
            }
        }.orEmpty()

    private fun readCalls(): List<BackupCall> =
        resolver.safeQuery(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.TYPE),
            null, null, "${CallLog.Calls.DATE} ASC",
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        BackupCall(
                            number = c.str(CallLog.Calls.NUMBER).orEmpty(),
                            date = c.long(CallLog.Calls.DATE),
                            duration = c.long(CallLog.Calls.DURATION),
                            type = c.int(CallLog.Calls.TYPE),
                        ),
                    )
                }
            }
        }.orEmpty()

    private suspend fun readFinday(): BackupFinday {
        val db = container.db
        val metas = db.threadMeta().all()
        val epingles = mutableListOf<List<String>>()
        val archives = mutableListOf<List<String>>()
        metas.forEach { m ->
            if (!m.pinned && !m.archived) return@forEach
            val adresses = container.sms.addressesOf(m.threadId)
            if (adresses.isEmpty()) return@forEach
            if (m.pinned) epingles += adresses
            if (m.archived) archives += adresses
        }
        val styles = container.prefs.ownChatStyles().mapNotNull { (id, style) ->
            container.sms.addressesOf(id).takeIf { it.isNotEmpty() }?.let { BackupChatStyle(it, style) }
        }
        return BackupFinday(
            chatStyles = styles,
            quickReplies = db.quickReplies().all().map { BackupQuickReply(it.kind, it.text, it.position) },
            spamWords = db.spamWords().all().map { it.word },
            localBlocks = db.localBlocks().all().map { BackupBlock(it.addressKey, it.display, it.addedAt) },
            senderCategories = db.senderCategories().all().associate { it.addressKey to it.category },
            pinned = epingles,
            archived = archives,
        )
    }

    // --- Écriture ---

    private fun smsKey(address: String, date: Long, body: String) = "${PhoneNumbers.key(address)}|$date|${body.hashCode()}"

    private fun restoreSms(list: List<BackupSms>, mode: RestoreMode): Pair<Int, Int> {
        if (mode == RestoreMode.REPLACE) {
            runCatching { resolver.delete(Telephony.Sms.CONTENT_URI, null, null) }
        }
        val existants = HashSet<String>()
        if (mode == RestoreMode.MERGE) {
            resolver.safeQuery(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.DATE, Telephony.Sms.BODY),
            )?.use { c ->
                while (c.moveToNext()) {
                    existants += smsKey(c.str(Telephony.Sms.ADDRESS).orEmpty(), c.long(Telephony.Sms.DATE), c.str(Telephony.Sms.BODY).orEmpty())
                }
            }
        }
        var ajoutes = 0
        var doublons = 0
        list.forEach { s ->
            val cle = smsKey(s.address, s.date, s.body)
            if (!existants.add(cle)) {
                doublons++
                return@forEach
            }
            // L'identifiant de SIM n'est pas restauré : il change d'un appareil à l'autre.
            val v = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, s.address)
                put(Telephony.Sms.BODY, s.body)
                put(Telephony.Sms.DATE, s.date)
                put(Telephony.Sms.DATE_SENT, s.dateSent)
                put(Telephony.Sms.TYPE, s.type)
                put(Telephony.Sms.READ, if (s.read) 1 else 0)
                put(Telephony.Sms.SEEN, 1)
            }
            if (container.sms.insertRaw(v)) ajoutes++
        }
        return ajoutes to doublons
    }

    private fun restoreMms(list: List<BackupMms>, mode: RestoreMode): Pair<Int, Int> {
        if (mode == RestoreMode.REPLACE) {
            runCatching { resolver.delete(Telephony.Mms.CONTENT_URI, null, null) }
        }
        val existants = HashSet<String>()
        if (mode == RestoreMode.MERGE) {
            // Les MMS déjà présents, relus sans leurs médias : seule la clé de doublon compte.
            resolver.safeQuery(
                Telephony.Mms.CONTENT_URI,
                arrayOf(Telephony.Mms._ID, Telephony.Mms.MESSAGE_BOX, Telephony.Mms.DATE),
                "${Telephony.Mms.MESSAGE_TYPE} != ?", arrayOf(MmsType.NOTIFICATION_IND.toString()), null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.long(Telephony.Mms._ID)
                    val box = c.int(Telephony.Mms.MESSAGE_BOX)
                    val m = BackupMms(box = box, date = c.long(Telephony.Mms.DATE) * 1000L, parts = mmsParts(id, withData = false))
                    existants += m.dedupKey(premier(box, mmsAddresses(id)))
                }
            }
        }
        var ajoutes = 0
        var doublons = 0
        list.forEach { m ->
            if (!existants.add(m.dedupKey(premier(m.box, m.addresses)))) {
                doublons++
                return@forEach
            }
            val pieces = m.parts.mapNotNull { p ->
                val octets = when {
                    p.text != null -> p.text.toByteArray(Charsets.UTF_8)
                    p.data != null -> runCatching { Base64.getDecoder().decode(p.data) }.getOrNull()
                    else -> null
                } ?: return@mapNotNull null
                PduPart(p.contentType, octets, p.name, p.contentLocation, p.contentId, if (p.text != null && p.charset == 0) 106 else p.charset)
            }
            val ok = container.mms.insertStored(
                box = m.box,
                dateMs = m.date,
                read = m.read,
                subject = m.subject,
                messageType = m.messageType,
                addresses = m.addresses.map { it.address to it.type },
                parts = pieces,
            )
            if (ok) ajoutes++
        }
        return ajoutes to doublons
    }

    private fun restoreCalls(list: List<BackupCall>, mode: RestoreMode): Pair<Int, Int> {
        if (mode == RestoreMode.REPLACE) {
            runCatching { resolver.delete(CallLog.Calls.CONTENT_URI, null, null) }
        }
        val existants = HashSet<String>()
        if (mode == RestoreMode.MERGE) {
            resolver.safeQuery(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE))?.use { c ->
                while (c.moveToNext()) existants += "${PhoneNumbers.key(c.str(CallLog.Calls.NUMBER))}|${c.long(CallLog.Calls.DATE)}"
            }
        }
        var ajoutes = 0
        var doublons = 0
        list.forEach { a ->
            if (!existants.add("${PhoneNumbers.key(a.number)}|${a.date}")) {
                doublons++
                return@forEach
            }
            val v = ContentValues().apply {
                put(CallLog.Calls.NUMBER, a.number)
                put(CallLog.Calls.DATE, a.date)
                put(CallLog.Calls.DURATION, a.duration)
                put(CallLog.Calls.TYPE, a.type)
                put(CallLog.Calls.NEW, 0)
                put(CallLog.Calls.IS_READ, 1)
            }
            if (container.calls.insertRaw(v)) ajoutes++
        }
        return ajoutes to doublons
    }

    private suspend fun restoreFinday(f: BackupFinday, mode: RestoreMode) {
        val db = container.db
        val existantes = db.quickReplies().all()
        if (mode == RestoreMode.REPLACE) existantes.forEach { db.quickReplies().delete(it.id) }
        val gardees = if (mode == RestoreMode.REPLACE) emptyList() else existantes
        f.quickReplies.forEach { q ->
            if (gardees.none { it.kind == q.kind && it.text == q.text }) {
                db.quickReplies().insert(QuickReply(kind = q.kind, text = q.text, position = q.position))
            }
        }
        f.spamWords.forEach { db.spamWords().insert(SpamWord(it)) }
        f.localBlocks.forEach { db.localBlocks().upsert(LocalBlock(it.key, it.display, it.addedAt)) }
        f.senderCategories.forEach { (k, v) -> db.senderCategories().upsert(SenderCategory(k, v)) }
        // Conversations retrouvées par leurs destinataires sur ce téléphone.
        f.pinned.forEach { adresses ->
            val id = container.sms.threadIdFor(adresses)
            if (id > 0) container.sms.setPinned(listOf(id), true)
        }
        f.chatStyles.forEach { s ->
            val id = container.sms.threadIdFor(s.addresses)
            if (id > 0) container.prefs.setChatStyle(id, com.finday.app.core.theme.ChatStyle.decode(s.style))
        }
        f.archived.forEach { adresses ->
            val id = container.sms.threadIdFor(adresses)
            if (id > 0) container.sms.setArchived(listOf(id), true)
        }
    }
}
