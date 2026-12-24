package com.finday.app.ui.messages

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.finday.app.R

/**
 * Message à montrer à l'ouverture d'une conversation (depuis la liste des
 * messages importants). Relais en mémoire : la route de navigation ne
 * transporte que l'identifiant de la conversation.
 */
internal object PendingScroll {
    @Volatile
    var key: String? = null
}

/**
 * Barre de recherche dans une conversation : terme, position du résultat
 * courant (« 2 sur 7 »), flèches vers le résultat plus ancien ou plus récent.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConversationSearchBar(
    query: String,
    onQuery: (String) -> Unit,
    count: Int,
    position: Int,
    onOlder: () -> Unit,
    onNewer: () -> Unit,
    onClose: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val scheme = MaterialTheme.colorScheme
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, stringResource(R.string.msg_search_close)) }
        },
        title = {
            Box(Modifier.fillMaxWidth().heightIn(min = 40.dp), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        stringResource(R.string.msg_search_in_conversation_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onOlder() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
        },
        actions = {
            if (query.isNotBlank()) {
                Text(
                    if (count == 0) stringResource(R.string.msg_search_no_result) else stringResource(R.string.msg_search_position, position + 1, count),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            IconButton(onClick = onOlder, enabled = count > 1) {
                Icon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.msg_search_older))
            }
            IconButton(onClick = onNewer, enabled = count > 1) {
                Icon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.msg_search_newer))
            }
        },
    )
}

/** Durée de la sourdine d'une conversation (CDC 13 : notifications réglables). */
@Composable
internal fun MuteDialog(onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val heure = 60 * 60 * 1000L
    val choix = listOf(
        R.string.msg_mute_1h to { System.currentTimeMillis() + heure },
        R.string.msg_mute_8h to { System.currentTimeMillis() + 8 * heure },
        R.string.msg_mute_1d to { System.currentTimeMillis() + 24 * heure },
        R.string.msg_mute_always to { Long.MAX_VALUE },
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.msg_mute_title), modifier = Modifier.semantics { heading() }) },
        text = {
            Column {
                choix.forEach { (libelle, quand) ->
                    Text(
                        stringResource(libelle),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = false, role = Role.Button) { onPick(quand()) }
                            .padding(vertical = 14.dp),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
