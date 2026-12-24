package com.finday.app.ui.messages

import com.finday.app.core.ui.Mouvement
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Forward
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.finday.app.R
import com.finday.app.core.theme.FindayTheme
import com.finday.app.data.sms.Message

/** Texte des messages choisis, dans l'ordre de la discussion : copié ou partagé d'un bloc. */
internal fun texteSelection(messages: List<Message>): String =
    messages.sortedBy { it.date }.map { it.body.trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")

/**
 * Barre de la sélection de messages, à la place de la barre de la discussion.
 * Les actions courantes sont visibles ; les autres, et celles qui ne valent que
 * pour un seul message (détails, réponse, réaction), passent par le menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BarreSelectionMessages(
    nombre: Int,
    avecTexte: Boolean,
    toutesImportantes: Boolean,
    peutSupprimer: Boolean,
    onFermer: () -> Unit,
    onCopier: () -> Unit,
    onPartager: () -> Unit,
    onImportant: () -> Unit,
    onSupprimer: () -> Unit,
    onTransferer: () -> Unit,
    onToutSelectionner: () -> Unit,
    /** Un seul message choisi : ses détails et son menu complet. */
    onDetails: (() -> Unit)?,
    onPlus: (() -> Unit)?,
) {
    var menu by remember { mutableStateOf(false) }
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
        navigationIcon = {
            IconButton(onClick = onFermer) { Icon(Icons.Outlined.Close, stringResource(R.string.common_close)) }
        },
        title = {
            // Le compte change en fondu ; TalkBack l'annonce à chaque ajout ou retrait.
            AnimatedContent(nombre, transitionSpec = { fadeIn(tween(Mouvement.BREF)) togetherWith fadeOut(tween(Mouvement.BREF)) }, label = "nombre") { n ->
                Text(
                    androidx.compose.ui.res.pluralStringResource(R.plurals.common_selected, n, n),
                    modifier = Modifier.semantics {
                        heading()
                        liveRegion = LiveRegionMode.Polite
                    },
                )
            }
        },
        actions = {
            if (avecTexte) {
                IconButton(onClick = onCopier) { Icon(Icons.Outlined.ContentCopy, stringResource(R.string.common_copy)) }
                IconButton(onClick = onPartager) { Icon(Icons.Outlined.Share, stringResource(R.string.common_share)) }
            }
            IconButton(onClick = onImportant) {
                Icon(
                    if (toutesImportantes) Icons.Rounded.Star else Icons.Outlined.StarOutline,
                    stringResource(if (toutesImportantes) R.string.msg_unstar else R.string.msg_star),
                )
            }
            if (peutSupprimer) {
                IconButton(onClick = onSupprimer) { Icon(Icons.Outlined.Delete, stringResource(R.string.common_delete)) }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.common_more)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (avecTexte) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.msg_transferer)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Forward, null) },
                            onClick = {
                                menu = false
                                onTransferer()
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.common_select_all)) },
                        leadingIcon = { Icon(Icons.Outlined.SelectAll, null) },
                        onClick = {
                            menu = false
                            onToutSelectionner()
                        },
                    )
                    if (onDetails != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.msg_details)) },
                            leadingIcon = { Icon(Icons.Outlined.Info, null) },
                            onClick = {
                                menu = false
                                onDetails()
                            },
                        )
                    }
                    if (onPlus != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.msg_selection_plus)) },
                            leadingIcon = { Icon(Icons.Outlined.MoreHoriz, null) },
                            onClick = {
                                menu = false
                                onPlus()
                            },
                        )
                    }
                }
            }
        },
    )
}
