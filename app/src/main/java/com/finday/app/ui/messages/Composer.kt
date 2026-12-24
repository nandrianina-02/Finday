package com.finday.app.ui.messages

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Close
import com.finday.app.data.mms.Attachment
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.finday.app.core.ui.Mouvement
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SectionHeader

/** Marge commune du bas de l'écran : barre de navigation et clavier. */
@Composable
private fun basEcran(): WindowInsets = WindowInsets.navigationBars.union(WindowInsets.ime)

/**
 * Barre de saisie arrondie (CDC 7) : réponses rapides, texte, SIM d'envoi en
 * double SIM, nombre de SMS que coûtera le texte, bouton d'envoi.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Composer(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onSend: () -> Unit,
    segments: Int,
    simLabel: String?,
    onSimClick: (() -> Unit)?,
    onQuickReplies: () -> Unit,
    modifier: Modifier = Modifier,
    /** Fond de la zone : le cadre dans une discussion, posée sous la feuille des messages. */
    containerColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.background,
    attachments: List<Attachment> = emptyList(),
    attach: AttachActions? = null,
    onRemoveAttachment: (Attachment) -> Unit = {},
    /** Appui long sur Envoyer : programmer l'envoi (texte seul). */
    onSchedule: (() -> Unit)? = null,
    /** Canal d'envoi affiché quand le correspondant est joignable par Internet (« Internet » ou « SMS »). */
    channelLabel: String? = null,
    onChannelClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val actif = value.text.isNotBlank() || attachments.isNotEmpty()
    val echelle by animateFloatAsState(if (actif) 1f else 0.88f, tween(180), label = "echelle")
    val fondEnvoi by animateColorAsState(if (actif) scheme.primary else scheme.surfaceContainerHighest, tween(180), label = "fond")
    // Envol de la flèche au toucher d'Envoyer : elle part vers le haut à droite, puis une
    // nouvelle revient en place. Joué seulement à l'envoi, jamais à l'affichage.
    val envol = remember { Animatable(1f) }
    val portee = rememberCoroutineScope()
    val envoyer: () -> Unit = {
        onSend()
        portee.launch {
            envol.snapTo(0f)
            envol.animateTo(1f, tween(Mouvement.MOYEN, easing = LinearEasing))
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(containerColor)
            .windowInsetsPadding(basEcran())
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
    // Vignettes des photos jointes : le message partira en MMS (CDC 8).
    androidx.compose.animation.AnimatedVisibility(attachments.isNotEmpty()) {
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        ) {
            items(attachments, key = { it.uri.toString() }) { a ->
                Box {
                    AttachmentThumb(a)
                    // Pastille de 24 dp, mais zone tactile de 48 dp (CDC 20).
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .minimumInteractiveComponentSize()
                            .clickable(role = Role.Button) { onRemoveAttachment(a) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(scheme.inverseSurface.copy(alpha = 0.8f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                androidx.compose.material.icons.Icons.Outlined.Close,
                                stringResource(R.string.msg_attach_remove),
                                tint = scheme.inverseOnSurface,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
    ) {
        Row(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(24.dp))
                .background(scheme.surfaceContainerHigh)
                .heightIn(min = 48.dp)
                .padding(start = 2.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onQuickReplies) {
                Icon(Icons.Outlined.Bolt, stringResource(R.string.msg_quick_replies), tint = scheme.onSurfaceVariant)
            }
            if (attach != null) {
                Box {
                    var menuPieces by remember { mutableStateOf(false) }
                    IconButton(onClick = { menuPieces = true }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Outlined.AddPhotoAlternate, stringResource(R.string.msg_attach), tint = scheme.onSurfaceVariant)
                    }
                    AttachMenu(expanded = menuPieces, onDismiss = { menuPieces = false }, actions = attach)
                }
            }
            Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                if (value.text.isEmpty()) {
                    Text(
                        stringResource(R.string.msg_input_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary),
                    maxLines = 6,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            // Avec une pièce jointe, le message part en un seul MMS : un nombre de SMS serait faux.
            if (segments > 1 && attachments.isEmpty()) {
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.msg_segments, segments),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (simLabel != null && onSimClick != null) {
                val descriptionSim = stringResource(R.string.a11y_sim_send, simLabel)
                Spacer(Modifier.width(6.dp))
                Text(
                    simLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.primary,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onSimClick, onClickLabel = stringResource(R.string.sim_choose), role = Role.Button)
                        .clearAndSetSemantics { contentDescription = descriptionSim }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
            // Canal automatique (Internet ou SMS) : un toucher force l'autre canal.
            if (channelLabel != null && onChannelClick != null) {
                Spacer(Modifier.width(6.dp))
                Text(
                    channelLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.primary,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onChannelClick, onClickLabel = stringResource(R.string.internet_channel_toggle), role = Role.Button)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(48.dp)
                .graphicsLayer {
                    scaleX = echelle
                    scaleY = echelle
                }
                .clip(CircleShape)
                .background(fondEnvoi)
                .combinedClickable(
                    enabled = actif,
                    onClick = envoyer,
                    onLongClickLabel = if (onSchedule != null && attachments.isEmpty()) stringResource(R.string.msg_schedule) else null,
                    onLongClick = if (onSchedule != null && attachments.isEmpty()) onSchedule else null,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.AutoMirrored.Outlined.Send,
                stringResource(R.string.msg_send),
                tint = if (actif) scheme.onPrimary else scheme.onSurfaceVariant,
                modifier = Modifier.graphicsLayer {
                    val t = envol.value
                    val ecart = 18f * density
                    if (t < 0.5f) {
                        // Départ : la flèche file vers le haut à droite et s'efface.
                        val d = t / 0.5f
                        translationX = ecart * d
                        translationY = -ecart * d
                        alpha = 1f - d
                    } else {
                        // Retour : la suivante arrive d'en bas à gauche et se pose.
                        val r = 1f - (t - 0.5f) / 0.5f
                        translationX = -ecart * 0.5f * r
                        translationY = ecart * 0.5f * r
                        alpha = 1f - r
                    }
                },
            )
        }
    }
}
}

/** Remplace la saisie quand on ne peut pas répondre (expéditeur alphanumérique). */
@Composable
internal fun ComposerNotice(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .windowInsetsPadding(basEcran())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (action != null && onAction != null) {
            Button(onClick = onAction) {
                Icon(Icons.Outlined.Sms, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(action)
            }
        }
    }
}

/** Réponses rapides et modèles configurables (CDC 7). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickRepliesSheet(onPick: (String) -> Unit, onManage: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalContext.current.app
    val reponses by remember { c.db.quickReplies().observe("reply") }.collectAsStateWithLifecycle(emptyList())
    val modeles by remember { c.db.quickReplies().observe("template") }.collectAsStateWithLifecycle(emptyList())
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item { SectionHeader(stringResource(R.string.msg_quick_replies)) }
            items(reponses, key = { "r" + it.id }) { r ->
                Column {
                    Text(
                        r.text,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable { onPick(r.text) }.padding(horizontal = 20.dp, vertical = 14.dp),
                    )
                    ListDivider()
                }
            }
            if (modeles.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.msg_templates)) }
                items(modeles, key = { "m" + it.id }) { r ->
                    Column {
                        Text(
                            r.text,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clickable { onPick(r.text) }.padding(horizontal = 20.dp, vertical = 14.dp),
                        )
                        ListDivider()
                    }
                }
            }
            item {
                TextButton(onClick = onManage, modifier = Modifier.padding(start = 8.dp, top = 8.dp)) {
                    Text(stringResource(R.string.msg_manage_replies))
                }
            }
        }
    }
}
