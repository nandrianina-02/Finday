package com.finday.app.data.mms

import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import androidx.core.content.FileProvider
import com.finday.app.core.log.Journal
import com.finday.app.core.prefs.MmsDownload
import com.finday.app.core.prefs.Preferences
import com.finday.app.core.system.Roles
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.core.util.long
import com.finday.app.core.util.int
import com.finday.app.core.util.safeQuery
import com.finday.app.core.util.str
import com.finday.app.data.sim.SimRepository
import com.finday.app.data.sms.SendResult
import com.finday.app.sms.MmsResultReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/** Pièce choisie par l'utilisateur pour un MMS. */
data class Attachment(
    val uri: Uri,
    val mimeType: String,
    /** Nom affiché (fichier, contact) ; null pour une photo. */
    val name: String? = null,
    /** Taille en octets si connue, 0 sinon. */
    val size: Long = 0L,
) {
    val isImage: Boolean get() = mimeType.startsWith("image/")
    val isVideo: Boolean get() = mimeType.startsWith("video/")
    val isVcard: Boolean get() = mimeType.contains("vcard", ignoreCase = true)

    /** Une photo (hors GIF animé) peut être réduite ; le reste part tel quel (CDC 8). */
    val isCompressible: Boolean get() = isImage && !mimeType.equals("image/gif", ignoreCase = true)
}

/**
 * Réception et envoi des MMS (CDC 8). Android se charge du transport par les
 * données mobiles (APN de l'opérateur) ; Finday lit et écrit les messages et
 * les range dans la base MMS du système, comme le ferait toute application
 * SMS par défaut.
 */
class MmsRepository(
    private val context: Context,
    private val prefs: Preferences,
    private val sims: SimRepository,
) {
    private val resolver = context.contentResolver

    private val _downloading = MutableStateFlow<Set<Long>>(emptySet())
    /** Avis de MMS en cours de téléchargement, pour l'indicateur de la discussion. */
    val downloading: StateFlow<Set<Long>> = _downloading

    private val _failed = MutableStateFlow<Set<Long>>(emptySet())
    /** Téléchargements échoués depuis le lancement, pour proposer de réessayer. */
    val failed: StateFlow<Set<Long>> = _failed

    private fun dossier() = File(context.cacheDir, "mms").apply { mkdirs() }

    private fun uriDe(f: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.fichiers", f)

    private fun manager(subId: Int): SmsManager {
        val base = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java) else null
        return when {
            subId < 0 -> base ?: @Suppress("DEPRECATION") SmsManager.getDefault()
            Build.VERSION.SDK_INT >= 31 && base != null -> base.createForSubscriptionId(subId)
            else -> @Suppress("DEPRECATION") SmsManager.getSmsManagerForSubscriptionId(subId)
        }
    }

    /** Taille maximale d'un MMS fixée par l'opérateur, 300 Ko à défaut. */
    fun maxSize(subId: Int): Int =
        runCatching { manager(subId).carrierConfigValues.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE, 300 * 1024) }
            .getOrDefault(300 * 1024).coerceIn(100 * 1024, 2 * 1024 * 1024)

    /** Les MMS passent par les données mobiles (CDC 8) : on le vérifie pour expliquer un échec. */
    fun mobileDataEnabled(): Boolean = runCatching {
        context.getSystemService(TelephonyManager::class.java)?.isDataEnabled ?: true
    }.getOrDefault(true)

    private fun surWifi(): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }.getOrDefault(false)

    // --- Réception ---

    /**
     * Avis de MMS reçu par WAP push : il est rangé tout de suite dans la base
     * (« MMS à télécharger »), puis téléchargé selon le réglage. Retourne
     * l'identifiant de l'avis et sa conversation, ou null s'il est invalide
     * ou déjà connu (les opérateurs renvoient parfois le même avis).
     */
    suspend fun onNotification(data: ByteArray, subId: Int): Pair<Long, Long>? = withContext(Dispatchers.IO) {
        val pdu = runCatching { MmsPdu.parse(data) }.getOrNull() ?: return@withContext null
        if (pdu.messageType != MmsType.NOTIFICATION_IND || pdu.contentLocation.isNullOrBlank()) return@withContext null
        val deja = resolver.safeQuery(
            Telephony.Mms.CONTENT_URI, arrayOf(Telephony.Mms._ID),
            "${Telephony.Mms.CONTENT_LOCATION} = ?", arrayOf(pdu.contentLocation), null,
        )?.use { it.count > 0 } ?: false
        if (deja) return@withContext null
        val de = pdu.from ?: ""
        val thread = runCatching { Telephony.Threads.getOrCreateThreadId(context, setOf(de.ifBlank { "?" })) }.getOrDefault(0L)
        val v = ContentValues().apply {
            put(Telephony.Mms.THREAD_ID, thread)
            put(Telephony.Mms.DATE, System.currentTimeMillis() / 1000)
            put(Telephony.Mms.MESSAGE_BOX, Telephony.Mms.MESSAGE_BOX_INBOX)
            put(Telephony.Mms.READ, 0)
            put(Telephony.Mms.SEEN, 0)
            put(Telephony.Mms.MESSAGE_TYPE, MmsType.NOTIFICATION_IND)
            put(Telephony.Mms.MMS_VERSION, 0x12)
            put(Telephony.Mms.CONTENT_LOCATION, pdu.contentLocation)
            put(Telephony.Mms.TRANSACTION_ID, pdu.transactionId)
            put(Telephony.Mms.MESSAGE_SIZE, pdu.messageSize)
            if (pdu.expiry > 0) put(Telephony.Mms.EXPIRY, pdu.expiry / 1000)
            pdu.subject?.let { put(Telephony.Mms.SUBJECT, it); put(Telephony.Mms.SUBJECT_CHARSET, 106) }
            if (subId >= 0) put(Telephony.Mms.SUBSCRIPTION_ID, subId)
        }
        val uri = runCatching { resolver.insert(Telephony.Mms.Inbox.CONTENT_URI, v) }.getOrNull() ?: return@withContext null
        val id = uri.lastPathSegment?.toLongOrNull() ?: return@withContext null
        if (de.isNotBlank()) insertAddress(id, de, ADDR_FROM)
        id to thread
    }

    /** Faut-il télécharger tout de suite selon le réglage (CDC 8) ? */
    suspend fun shouldAutoDownload(): Boolean = when (prefs.current().mmsDownload) {
        MmsDownload.ALWAYS -> true
        MmsDownload.WIFI -> surWifi()
        MmsDownload.NEVER -> false
    }

    /** Lance le téléchargement d'un avis ; le résultat arrive à [MmsResultReceiver]. */
    suspend fun download(notificationId: Long): Boolean = withContext(Dispatchers.IO) {
        if (!Roles.isDefaultSms(context)) return@withContext false
        val (location, subId) = resolver.safeQuery(
            Uri.parse("content://mms/$notificationId"),
            arrayOf(Telephony.Mms.CONTENT_LOCATION, Telephony.Mms.SUBSCRIPTION_ID),
        )?.use { c -> if (c.moveToFirst()) c.str(Telephony.Mms.CONTENT_LOCATION) to c.int(Telephony.Mms.SUBSCRIPTION_ID, -1) else null }
            ?: return@withContext false
        if (location.isNullOrBlank()) return@withContext false
        val fichier = File(dossier(), "recu-$notificationId.pdu").apply { delete(); createNewFile() }
        val retour = PendingIntent.getBroadcast(
            context, (notificationId % 100_000).toInt(),
            Intent(context, MmsResultReceiver::class.java)
                .setAction(MmsResultReceiver.ACTION_DOWNLOADED)
                .putExtra(MmsResultReceiver.EXTRA_ID, notificationId)
                .putExtra(MmsResultReceiver.EXTRA_FILE, fichier.absolutePath),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        _failed.value = _failed.value - notificationId
        _downloading.value = _downloading.value + notificationId
        runCatching {
            manager(subId).downloadMultimediaMessage(context, location, uriDe(fichier), null, retour)
        }.onFailure {
            Journal.error("mms-telechargement", it)
            _downloading.value = _downloading.value - notificationId
            _failed.value = _failed.value + notificationId
        }.isSuccess
    }

    /**
     * MMS téléchargé : il remplace l'avis dans la base. Retourne la
     * conversation et l'expéditeur pour la notification, ou null en cas d'échec.
     */
    suspend fun onDownloaded(notificationId: Long, path: String, ok: Boolean): Pair<Long, String>? = withContext(Dispatchers.IO) {
        _downloading.value = _downloading.value - notificationId
        val fichier = File(path)
        try {
            val octets = if (ok && fichier.exists()) fichier.readBytes() else null
            val pdu = octets?.takeIf { it.isNotEmpty() }?.let { runCatching { MmsPdu.parse(it) }.getOrNull() }
            if (pdu == null || pdu.messageType != MmsType.RETRIEVE_CONF) {
                Journal.event("mms-telechargement", "échec")
                _failed.value = _failed.value + notificationId
                return@withContext null
            }
            val avis = resolver.safeQuery(
                Uri.parse("content://mms/$notificationId"),
                arrayOf(Telephony.Mms.THREAD_ID, Telephony.Mms.TRANSACTION_ID, Telephony.Mms.SUBSCRIPTION_ID, Telephony.Mms.CONTENT_LOCATION),
            )?.use { c ->
                if (c.moveToFirst()) {
                    Triple(c.long(Telephony.Mms.THREAD_ID), c.str(Telephony.Mms.TRANSACTION_ID), c.int(Telephony.Mms.SUBSCRIPTION_ID, -1)) to c.str(Telephony.Mms.CONTENT_LOCATION)
                } else null
            }
            val de = pdu.from.orEmpty()
            val autres = (pdu.to + pdu.cc).filterNot { estMoi(it) }
            // Un MMS de groupe garde tous ses participants ; sinon, seul l'expéditeur.
            val participants = (listOf(de) + if (pdu.to.size + pdu.cc.size > 1) autres else emptyList())
                .filter { it.isNotBlank() }.distinctBy { PhoneNumbers.key(it) }
            val thread = runCatching { Telephony.Threads.getOrCreateThreadId(context, participants.toSet().ifEmpty { setOf("?") }) }
                .getOrDefault(avis?.first?.first ?: 0L)
            val subId = avis?.first?.third ?: -1
            val id = insertMessage(
                thread = thread,
                box = Telephony.Mms.MESSAGE_BOX_INBOX,
                type = MmsType.RETRIEVE_CONF,
                dateMs = if (pdu.date > 0) pdu.date else System.currentTimeMillis(),
                subject = pdu.subject,
                messageId = pdu.messageId,
                transactionId = avis?.first?.second ?: pdu.transactionId,
                subId = subId,
                read = false,
                contentLocation = avis?.second,
            ) ?: return@withContext null
            if (de.isNotBlank()) insertAddress(id, de, ADDR_FROM)
            pdu.to.forEach { insertAddress(id, it, ADDR_TO) }
            pdu.cc.forEach { insertAddress(id, it, ADDR_CC) }
            pdu.parts.forEach { insertPart(id, it) }
            runCatching { resolver.delete(Uri.parse("content://mms/$notificationId"), null, null) }
            (avis?.first?.second ?: pdu.transactionId)?.let { accuser(it, subId) }
            thread to de
        } finally {
            fichier.delete()
        }
    }

    private fun estMoi(address: String): Boolean = runCatching {
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return false
        @Suppress("DEPRECATION", "MissingPermission", "HardwareIds")
        val moi = tm.line1Number
        !moi.isNullOrBlank() && PhoneNumbers.same(moi, address)
    }.getOrDefault(false)

    /** Accusé de téléchargement envoyé au serveur de l'opérateur, sans attendre de réponse. */
    private fun accuser(transactionId: String, subId: Int) {
        runCatching {
            val f = File(dossier(), "accuse-${System.nanoTime()}.pdu")
            f.writeBytes(MmsPdu.notifyResponse(transactionId, MmsStatus.RETRIEVED))
            // Code propre à chaque accusé : avec un code commun, deux accusés proches partageaient la même
            // intention, et le fichier du premier n'était jamais effacé du cache.
            val retour = PendingIntent.getBroadcast(
                context, ACCUSE_CODE_BASE + (f.name.hashCode() and 0xFFFF),
                Intent(context, MmsResultReceiver::class.java)
                    .setAction(MmsResultReceiver.ACTION_ACK)
                    .putExtra(MmsResultReceiver.EXTRA_FILE, f.absolutePath),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            manager(subId).sendMultimediaMessage(context, uriDe(f), null, null, retour)
        }
    }

    // --- Envoi ---

    /**
     * Envoie un MMS : texte facultatif et images, réduites pour respecter la
     * taille maximale de l'opérateur (CDC 8). Plusieurs destinataires forment
     * une conversation de groupe, comme pour tout MMS.
     */
    suspend fun send(addresses: List<String>, text: String, attachments: List<Attachment>, subId: Int): SendResult = withContext(Dispatchers.IO) {
        val dest = addresses.map { it.trim() }.filter { it.isNotEmpty() }
        if (dest.isEmpty()) return@withContext SendResult.NoRecipient
        if (!Roles.isDefaultSms(context)) return@withContext SendResult.NoPermission
        val max = maxSize(subId)
        // Marge de 10 % pour les en-têtes et la présentation SMIL.
        val limite = (max * 0.9).toInt()
        val parts = mutableListOf<PduPart>()
        val visuels = mutableListOf<Pair<String, String>>()
        // Vidéos, fichiers et contacts partent tels quels : jamais réencodés.
        // Le budget restant est partagé entre les photos, qu'on réduit.
        val fixes = attachments.filterNot { it.isCompressible }.associateWith { a ->
            runCatching { resolver.openInputStream(a.uri)?.use { it.readBytes() } }.getOrNull()
                ?: return@withContext SendResult.Failed("lecture")
        }
        val poidsFixe = fixes.values.sumOf { it.size } + text.length * 2
        if (poidsFixe > limite) return@withContext SendResult.Failed(ECHEC_TAILLE)
        val photos = attachments.count { it.isCompressible }
        val parPhoto = if (photos == 0) 0 else (limite - poidsFixe) / photos
        if (photos > 0 && parPhoto < 20 * 1024) return@withContext SendResult.Failed(ECHEC_TAILLE)
        attachments.forEachIndexed { i, a ->
            val octets: ByteArray
            val type: String
            if (a.isCompressible) {
                octets = compresser(a.uri, parPhoto) ?: return@withContext SendResult.Failed(ECHEC_TAILLE)
                type = "image/jpeg"
            } else {
                octets = fixes.getValue(a)
                type = if (a.isVcard) "text/x-vCard" else a.mimeType
            }
            val nom = nomDePiece(a, type, i)
            when {
                type.startsWith("image/") -> visuels += "img" to nom
                type.startsWith("video/") -> visuels += "video" to nom
                type.startsWith("audio/") -> visuels += "audio" to nom
            }
            parts += PduPart(type, octets, name = nom, contentLocation = nom, contentId = "part$i")
        }
        val texte = text.trim().takeIf { it.isNotEmpty() }
        if (texte != null) {
            parts += PduPart("text/plain", texte.toByteArray(Charsets.UTF_8), name = "text0.txt", contentLocation = "text0.txt", contentId = "text0", charset = 106)
        }
        if (parts.isEmpty()) return@withContext SendResult.NoRecipient
        val smil = PduPart(
            "application/smil",
            MmsPdu.smilMedia(visuels, if (texte != null) "text0.txt" else null).toByteArray(Charsets.UTF_8),
            name = "smil.xml", contentLocation = "smil.xml", contentId = "smil", charset = 106,
        )
        val tout = listOf(smil) + parts
        val tx = UUID.randomUUID().toString().replace("-", "").take(20)
        val octets = MmsPdu.sendRequest(tx, dest, null, tout, System.currentTimeMillis() / 1000)

        val thread = runCatching { Telephony.Threads.getOrCreateThreadId(context, dest.toSet()) }.getOrDefault(0L)
        val id = insertMessage(
            thread = thread,
            box = Telephony.Mms.MESSAGE_BOX_OUTBOX,
            type = MmsType.SEND_REQ,
            dateMs = System.currentTimeMillis(),
            subject = null,
            messageId = null,
            transactionId = tx,
            subId = subId,
            read = true,
            contentLocation = null,
        ) ?: return@withContext SendResult.Failed("base")
        insertAddress(id, "insert-address-token", ADDR_FROM)
        dest.forEach { insertAddress(id, it, ADDR_TO) }
        tout.forEach { insertPart(id, it) }

        val f = File(dossier(), "envoi-$id.pdu").apply { writeBytes(octets) }
        val retour = PendingIntent.getBroadcast(
            context, (id % 100_000).toInt() + 100_000,
            Intent(context, MmsResultReceiver::class.java)
                .setAction(MmsResultReceiver.ACTION_SENT)
                .putExtra(MmsResultReceiver.EXTRA_ID, id)
                .putExtra(MmsResultReceiver.EXTRA_FILE, f.absolutePath),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        runCatching { manager(subId).sendMultimediaMessage(context, uriDe(f), null, null, retour) }
            .fold(
                { SendResult.Queued },
                {
                    Journal.error("mms-envoi", it)
                    setBox(id, Telephony.Mms.MESSAGE_BOX_FAILED)
                    f.delete()
                    SendResult.Failed(it.javaClass.simpleName)
                },
            )
    }

    /**
     * Nom de pièce en ASCII : certains serveurs MMS et téléphones anciens
     * refusent ou tronquent les noms accentués.
     */
    private fun nomDePiece(a: Attachment, type: String, i: Int): String {
        val ext = when {
            type == "image/jpeg" -> "jpg"
            type == "text/x-vCard" -> "vcf"
            else -> android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: "bin"
        }
        val base = a.name?.substringBeforeLast('.')
            ?.let { java.text.Normalizer.normalize(it, java.text.Normalizer.Form.NFD) }
            // Les accents détachés par NFD sont retirés : « Élodie » donne « Elodie », pas « E_lodie ».
            ?.replace(Regex("\\p{M}+"), "")
            ?.replace(Regex("[^A-Za-z0-9_-]"), "_")
            ?.trim('_')
            ?.take(40)
            ?.takeIf { it.isNotEmpty() }
        val prefixe = when {
            type.startsWith("image/") -> "image"
            type.startsWith("video/") -> "video"
            a.isVcard -> "contact"
            else -> "fichier"
        }
        return "${base ?: prefixe + i}.$ext"
    }

    fun onSent(id: Long, path: String?, ok: Boolean) {
        path?.let { File(it).delete() }
        setBox(id, if (ok) Telephony.Mms.MESSAGE_BOX_SENT else Telephony.Mms.MESSAGE_BOX_FAILED)
        if (!ok) Journal.event("mms-envoi", "échec")
    }

    private fun setBox(id: Long, box: Int) {
        runCatching {
            resolver.update(Uri.parse("content://mms/$id"), ContentValues().apply { put(Telephony.Mms.MESSAGE_BOX, box) }, null, null)
        }
    }

    /** Image ramenée à 1600 px au plus, puis compressée en JPEG jusqu'à tenir dans [max] octets. */
    private fun compresser(uri: Uri, max: Int): ByteArray? = runCatching {
        val bornes = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bornes) }
        var echantillon = 1
        while (maxOf(bornes.outWidth, bornes.outHeight) / echantillon > 1600) echantillon *= 2
        var bmp = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = echantillon })
        } ?: return null
        var qualite = 85
        // Au plus une quarantaine d'essais : qualité décroissante, puis taille réduite.
        repeat(40) {
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, qualite, out)
            if (out.size() <= max) return out.toByteArray()
            if (qualite > 45) {
                qualite -= 10
            } else {
                val w = (bmp.width * 0.75f).toInt()
                val h = (bmp.height * 0.75f).toInt()
                if (w < 160 || h < 160) return null
                val plusPetite = Bitmap.createScaledBitmap(bmp, w, h, true)
                if (plusPetite !== bmp) bmp.recycle()
                bmp = plusPetite
                qualite = 75
            }
        }
        null
    }.getOrNull()

    /**
     * Réinsère un MMS sauvegardé (CDC 16.1), par les mêmes écritures que la
     * réception et l'envoi. L'identifiant de SIM n'est pas restauré : il
     * change d'un appareil à l'autre. Retourne vrai si le message est écrit.
     */
    fun insertStored(
        box: Int,
        dateMs: Long,
        read: Boolean,
        subject: String?,
        messageType: Int,
        addresses: List<Pair<String, Int>>,
        parts: List<PduPart>,
    ): Boolean {
        val reel = addresses.filter { it.first.isNotBlank() && it.first != "insert-address-token" }
        val de = reel.filter { it.second == ADDR_FROM }.map { it.first }
        val autres = reel.filter { it.second != ADDR_FROM }.map { it.first }
        // Même règle qu'à la réception : un MMS reçu à deux ne garde que
        // l'expéditeur ; un envoi garde tous ses destinataires.
        val brut = if (box == Telephony.Mms.MESSAGE_BOX_INBOX) {
            de + (if (autres.size > 1) autres.filterNot { estMoi(it) } else emptyList())
        } else {
            autres
        }
        val participants = brut.distinctBy { PhoneNumbers.key(it) }
        if (participants.isEmpty()) return false
        val thread = runCatching { Telephony.Threads.getOrCreateThreadId(context, participants.toSet()) }.getOrNull() ?: return false
        val id = insertMessage(
            thread = thread, box = box, type = messageType, dateMs = dateMs, subject = subject,
            messageId = null, transactionId = null, subId = -1, read = read, contentLocation = null,
        ) ?: return false
        addresses.forEach { (adresse, type) -> insertAddress(id, adresse, type) }
        parts.forEach { insertPart(id, it) }
        return true
    }

    // --- Écriture dans la base MMS d'Android ---

    private fun insertMessage(
        thread: Long,
        box: Int,
        type: Int,
        dateMs: Long,
        subject: String?,
        messageId: String?,
        transactionId: String?,
        subId: Int,
        read: Boolean,
        contentLocation: String?,
    ): Long? {
        val v = ContentValues().apply {
            put(Telephony.Mms.THREAD_ID, thread)
            put(Telephony.Mms.DATE, dateMs / 1000)
            put(Telephony.Mms.DATE_SENT, dateMs / 1000)
            put(Telephony.Mms.MESSAGE_BOX, box)
            put(Telephony.Mms.READ, if (read) 1 else 0)
            put(Telephony.Mms.SEEN, if (read) 1 else 0)
            put(Telephony.Mms.MESSAGE_TYPE, type)
            put(Telephony.Mms.MMS_VERSION, 0x12)
            put(Telephony.Mms.CONTENT_TYPE, "application/vnd.wap.multipart.related")
            put(Telephony.Mms.MESSAGE_CLASS, "personal")
            put(Telephony.Mms.PRIORITY, 129)
            subject?.let { put(Telephony.Mms.SUBJECT, it); put(Telephony.Mms.SUBJECT_CHARSET, 106) }
            messageId?.let { put(Telephony.Mms.MESSAGE_ID, it) }
            transactionId?.let { put(Telephony.Mms.TRANSACTION_ID, it) }
            contentLocation?.let { put(Telephony.Mms.CONTENT_LOCATION, it) }
            if (subId >= 0) put(Telephony.Mms.SUBSCRIPTION_ID, subId)
        }
        val uri = runCatching { resolver.insert(Telephony.Mms.CONTENT_URI, v) }.getOrNull() ?: return null
        return uri.lastPathSegment?.toLongOrNull()
    }

    private fun insertAddress(id: Long, address: String, type: Int) {
        runCatching {
            resolver.insert(Uri.parse("content://mms/$id/addr"), ContentValues().apply {
                put(Telephony.Mms.Addr.ADDRESS, address)
                put(Telephony.Mms.Addr.TYPE, type)
                put(Telephony.Mms.Addr.CHARSET, 106)
                put(Telephony.Mms.Addr.MSG_ID, id)
            })
        }
    }

    private fun insertPart(id: Long, p: PduPart) {
        runCatching {
            val v = ContentValues().apply {
                put(Telephony.Mms.Part.MSG_ID, id)
                put(Telephony.Mms.Part.CONTENT_TYPE, p.contentType)
                p.name?.let { put(Telephony.Mms.Part.NAME, it) }
                p.contentLocation?.let { put(Telephony.Mms.Part.CONTENT_LOCATION, it) }
                p.contentId?.let { put(Telephony.Mms.Part.CONTENT_ID, if (it.startsWith("<")) it else "<$it>") }
                if (p.charset != 0) put(Telephony.Mms.Part.CHARSET, p.charset)
                // Texte et présentation SMIL vont dans la colonne texte ; le reste dans un fichier du fournisseur.
                if (p.isText || p.isSmil) put(Telephony.Mms.Part.TEXT, p.text())
            }
            val uri = resolver.insert(Uri.parse("content://mms/$id/part"), v) ?: return@runCatching
            if (!p.isText && !p.isSmil) {
                resolver.openOutputStream(uri)?.use { it.write(p.data) }
            }
        }.onFailure { Journal.error("mms-piece", it) }
    }

    companion object {
        /** Raison d'échec quand les pièces dépassent la taille permise par l'opérateur. */
        const val ECHEC_TAILLE = "taille"
        /** Codes des intentions d'accusé, à l'écart de ceux du téléchargement (0 à 99 999) et de l'envoi (à partir de 100 000). */
        private const val ACCUSE_CODE_BASE = 400_000
        private const val ADDR_FROM = 137
        private const val ADDR_TO = 151
        private const val ADDR_CC = 130
    }
}
