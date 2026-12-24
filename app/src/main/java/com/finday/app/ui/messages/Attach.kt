package com.finday.app.ui.messages

import com.finday.app.core.ui.rememberHaptics
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContactPage
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.finday.app.R
import com.finday.app.data.mms.Attachment
import com.finday.app.data.mms.Attachments
import kotlinx.coroutines.launch

/** Les trois façons de joindre une pièce à un MMS (CDC 8). */
internal class AttachActions(
    val media: () -> Unit,
    val file: () -> Unit,
    val contact: () -> Unit,
)

/**
 * Sélecteurs du système pour les pièces jointes : photos et vidéos par le
 * sélecteur de médias (aucune autorisation de stockage), fichiers par le
 * sélecteur de documents, contacts par le répertoire. Chaque pièce est
 * copiée dans le cache avant d'être proposée.
 */
@Composable
internal fun rememberAttachActions(onPicked: (Attachment?) -> Unit): AttachActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rappel = rememberUpdatedState(onPicked)
    val medias = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { rappel.value(Attachments.importer(context, uri)) }
    }
    val fichiers = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { rappel.value(Attachments.importer(context, uri)) }
    }
    val contacts = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        if (uri != null) scope.launch { rappel.value(Attachments.importContact(context, uri)) }
    }
    return remember(medias, fichiers, contacts) {
        AttachActions(
            media = { runCatching { medias.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) } },
            file = { runCatching { fichiers.launch(arrayOf("*/*")) } },
            contact = { runCatching { contacts.launch(null) } },
        )
    }
}

/** Menu du bouton de pièce jointe. */
@Composable
internal fun AttachMenu(expanded: Boolean, onDismiss: () -> Unit, actions: AttachActions) {
    val haptics = rememberHaptics()
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.msg_attach_media)) },
            leadingIcon = { Icon(Icons.Outlined.PermMedia, null) },
            onClick = { haptics.tap(); onDismiss(); actions.media() },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.msg_attach_file)) },
            leadingIcon = { Icon(Icons.Outlined.Description, null) },
            onClick = { haptics.tap(); onDismiss(); actions.file() },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.msg_attach_contact)) },
            leadingIcon = { Icon(Icons.Outlined.ContactPage, null) },
            onClick = { haptics.tap(); onDismiss(); actions.contact() },
        )
    }
}

/**
 * Vignette d'une pièce en attente d'envoi : la photo elle-même, sinon une
 * icône selon le type (vidéo, contact, fichier) avec son nom.
 */
@Composable
internal fun AttachmentThumb(a: Attachment, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val forme = RoundedCornerShape(12.dp)
    if (a.isImage) {
        AsyncImage(
            model = a.uri,
            contentDescription = stringResource(R.string.msg_part_image),
            contentScale = ContentScale.Crop,
            modifier = modifier.size(72.dp).clip(forme),
        )
        return
    }
    val (icone, libelle) = when {
        a.isVideo -> Icons.Outlined.PlayCircle to stringResource(R.string.msg_part_video)
        a.isVcard -> Icons.Outlined.ContactPage to (a.name ?: stringResource(R.string.msg_part_contact))
        else -> Icons.Outlined.Description to (a.name ?: stringResource(R.string.msg_part_file))
    }
    Box(
        modifier
            .size(width = 96.dp, height = 72.dp)
            .clip(forme)
            .background(scheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 6.dp)) {
            Icon(icone, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(26.dp))
            Text(
                libelle,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(84.dp),
            )
        }
    }
}
