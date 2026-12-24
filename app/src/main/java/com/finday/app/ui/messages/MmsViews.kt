package com.finday.app.ui.messages

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.TimerOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.core.system.Roles
import com.finday.app.app
import com.finday.app.core.ui.FindayLoader
import com.finday.app.data.sms.Message
import com.finday.app.data.sms.MmsPart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Avis de MMS pas encore téléchargé (CDC 8) : taille, état du téléchargement
 * et bouton pour le lancer ou le relancer. Un avis expiré ne peut plus être
 * récupéré : on le dit au lieu de proposer un essai voué à l'échec.
 */
@Composable
internal fun MmsPendingRow(m: Message, color: Color) {
    val context = LocalContext.current
    val mms = context.app.mms
    val enCours by mms.downloading.collectAsStateWithLifecycle()
    val echecs by mms.failed.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val expire = m.mmsExpiry in 1 until System.currentTimeMillis()
    val telechargement = m.id in enCours
    val echec = m.id in echecs

    Column(Modifier.padding(vertical = 2.dp)) {
        // État du téléchargement annoncé quand il change (CDC 20).
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            when {
                telechargement -> FindayLoader(size = 20.dp)
                echec -> Icon(Icons.Outlined.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                expire -> Icon(Icons.Outlined.TimerOff, null, tint = color, modifier = Modifier.size(20.dp))
                else -> Icon(Icons.Outlined.Download, null, tint = color, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text(
                when {
                    telechargement -> stringResource(R.string.msg_mms_downloading)
                    echec -> stringResource(R.string.msg_mms_download_failed)
                    m.mmsSize > 0 -> stringResource(R.string.msg_mms_pending_size, Formatter.formatShortFileSize(context, m.mmsSize))
                    else -> stringResource(R.string.msg_mms_pending)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = color,
            )
        }
        when {
            expire -> Text(
                stringResource(R.string.msg_mms_expired),
                style = MaterialTheme.typography.bodySmall,
                color = color.copy(alpha = 0.75f),
                modifier = Modifier.padding(top = 4.dp),
            )
            // Sans le rôle SMS, le téléchargement est refusé : on le dit au lieu d'un bouton sans effet.
            !telechargement && !Roles.isDefaultSms(context) -> Text(
                stringResource(R.string.msg_mms_download_needs_role),
                style = MaterialTheme.typography.bodySmall,
                color = color.copy(alpha = 0.75f),
                modifier = Modifier.padding(top = 4.dp),
            )
            !telechargement -> {
                if (echec && !mms.mobileDataEnabled()) {
                    Text(
                        stringResource(R.string.msg_mms_needs_data),
                        style = MaterialTheme.typography.bodySmall,
                        color = color.copy(alpha = 0.75f),
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                TextButton(onClick = { scope.launch { mms.download(m.id) } }) {
                    Text(stringResource(if (echec) R.string.common_retry else R.string.msg_mms_download))
                }
            }
        }
    }
}

/**
 * Ouvre une pièce de MMS dans l'application adaptée. La pièce appartient au
 * fournisseur MMS d'Android, qu'on ne peut pas partager tel quel : on en fait
 * une copie temporaire servie par Finday.
 */
internal suspend fun openMmsPart(context: Context, part: MmsPart) {
    val uri = withContext(Dispatchers.IO) {
        runCatching {
            val dossier = File(context.cacheDir, "partages").apply { mkdirs() }
            val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(part.contentType) ?: "bin"
            val f = File(dossier, "piece-${part.id}.$ext")
            context.contentResolver.openInputStream(part.uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
            FileProvider.getUriForFile(context, "${context.packageName}.fichiers", f)
        }.getOrNull()
    } ?: return
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, part.contentType)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** Nom de l'interlocuteur, fourni par la discussion pour le titre de la visionneuse. */
internal val LocalConversationTitle = androidx.compose.runtime.staticCompositionLocalOf<String?> { null }

/**
 * Photo d'un contact en grand. La vignette des listes est trop petite pour
 * un affichage plein écran : on prend la photo en haute définition du
 * contact quand elle existe, la vignette sinon.
 */
@Composable
internal fun ContactPhotoViewer(contactId: Long?, thumbnail: String?, title: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val modele by androidx.compose.runtime.produceState<Any?>(thumbnail, contactId) {
        value = withContext(Dispatchers.IO) {
            val grande = contactId?.let { id ->
                android.net.Uri.withAppendedPath(
                    android.content.ContentUris.withAppendedId(android.provider.ContactsContract.Contacts.CONTENT_URI, id),
                    android.provider.ContactsContract.Contacts.Photo.DISPLAY_PHOTO,
                )
            }
            val lisible = grande != null && runCatching {
                context.contentResolver.openAssetFileDescriptor(grande, "r")?.use { true } ?: false
            }.getOrDefault(false)
            if (lisible) grande else thumbnail
        }
    }
    com.finday.app.core.ui.PhotoViewer(model = modele, title = title, onDismiss = onDismiss)
}
