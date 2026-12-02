package com.finday.app.data.mms

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.finday.app.core.util.safeQuery
import com.finday.app.core.util.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Pièces reçues par partage depuis une autre application (CDC 7), en attente
 * du choix du destinataire. Elles passent par la mémoire plutôt que par
 * l'adresse de navigation, qui ne transporte que du texte court.
 */
object PendingShare {
    private val _attachments = MutableStateFlow<List<Attachment>>(emptyList())
    val attachments: StateFlow<List<Attachment>> = _attachments

    fun set(list: List<Attachment>) {
        _attachments.value = list
    }

    /** Retourne les pièces en attente et les retire : un seul écran les reçoit. */
    fun take(): List<Attachment> {
        val l = _attachments.value
        _attachments.value = emptyList()
        return l
    }

    fun clear() {
        _attachments.value = emptyList()
    }
}

/**
 * Copie des pièces dans le cache de Finday. La permission de lecture qu'une
 * autre application accorde sur son fichier ne dure pas forcément jusqu'à
 * l'envoi : on garde notre propre copie, servie par le FileProvider.
 */
object Attachments {

    private fun dossier(context: Context) = File(context.cacheDir, "partages").apply { mkdirs() }

    private fun uriDe(context: Context, f: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fichiers", f)

    private fun nomSur(nom: String): String =
        nom.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60).ifBlank { "piece" }

    private fun nomAffiche(context: Context, uri: Uri): String? =
        context.contentResolver.safeQuery(uri, arrayOf(OpenableColumns.DISPLAY_NAME))?.use { c ->
            if (c.moveToFirst()) c.str(OpenableColumns.DISPLAY_NAME) else null
        }

    /** Copie le contenu de [source] ; null s'il est illisible. */
    suspend fun importer(context: Context, source: Uri, mimeHint: String? = null): Attachment? = withContext(Dispatchers.IO) {
        runCatching {
            val cr = context.contentResolver
            val type = cr.getType(source) ?: mimeHint?.takeIf { !it.endsWith("/*") } ?: "application/octet-stream"
            val nom = nomAffiche(context, source) ?: source.lastPathSegment ?: "piece"
            val f = File(dossier(context), "${System.nanoTime()}-${nomSur(nom)}")
            val copie = cr.openInputStream(source)?.use { input -> f.outputStream().use { input.copyTo(it) } }
            if (copie == null) {
                f.delete()
                null
            } else {
                Attachment(uriDe(context, f), type, nom, f.length())
            }
        }.getOrNull()
    }

    /**
     * Contact choisi dans le répertoire, joint en fiche vCard (CDC 8) :
     * le destinataire peut l'enregistrer d'un toucher.
     */
    suspend fun importContact(context: Context, contactUri: Uri): Attachment? = withContext(Dispatchers.IO) {
        runCatching {
            val cr = context.contentResolver
            val (lookup, nom) = cr.safeQuery(
                contactUri,
                arrayOf(ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
            )?.use { c ->
                if (c.moveToFirst()) c.str(ContactsContract.Contacts.LOOKUP_KEY) to c.str(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY) else null
            } ?: return@runCatching null
            if (lookup.isNullOrBlank()) return@runCatching null
            val vcard = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, lookup)
            val octets = cr.openAssetFileDescriptor(vcard, "r")?.use { fd -> fd.createInputStream().use { it.readBytes() } }
                ?: return@runCatching null
            val f = File(dossier(context), "${System.nanoTime()}-contact.vcf").apply { writeBytes(octets) }
            Attachment(uriDe(context, f), "text/x-vCard", nom ?: "contact", f.length())
        }.getOrNull()
    }
}
