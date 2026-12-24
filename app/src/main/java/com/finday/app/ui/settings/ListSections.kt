package com.finday.app.ui.settings

import com.finday.app.core.ui.rememberHaptics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.db.QuickReply
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.SettingRow
import com.finday.app.ui.navigation.LocalNavigator
import kotlinx.coroutines.launch

/** Filtre anti-spam local (CDC 6) : mots surveillés, comparés sur l'appareil. */
@Composable
internal fun SpamSection() {
    val container = LocalContext.current.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val mots by remember { container.blocks.observeSpamWords() }.collectAsStateWithLifecycle(emptyList())
    var saisie by remember { mutableStateOf("") }
    val haptics = rememberHaptics()

    fun ajouter() {
        val m = saisie.trim()
        if (m.length < 2) return
        haptics.confirm()
        scope.launch { container.blocks.addSpamWord(m) }
        saisie = ""
    }

    SectionScaffold(stringResource(R.string.set_spam_words)) {
        item { NoteText(stringResource(R.string.set_spam_words_text)) }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = saisie,
                    onValueChange = { saisie = it },
                    label = { Text(stringResource(R.string.set_spam_word_add)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { ajouter() }),
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { ajouter() }, enabled = saisie.trim().length >= 2) {
                    Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.set_add))
                }
            }
        }
        if (mots.isEmpty()) {
            item { NoteText(stringResource(R.string.set_spam_words_empty)) }
        }
        mots.forEach { mot ->
            item(key = "mot-$mot") {
                SettingRow(
                    title = mot,
                    trailing = {
                        IconButton(onClick = {
                            haptics.reject()
                            scope.launch { container.blocks.removeSpamWord(mot) }
                        }) {
                            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.common_delete))
                        }
                    },
                )
            }
        }
        item { ListDivider() }
        item {
            SettingRow(
                title = stringResource(R.string.set_blocked_numbers),
                subtitle = stringResource(R.string.set_blocked_numbers_text),
                icon = Icons.Outlined.Block,
                onClick = { nav.blocked() },
            )
        }
    }
}

/** Réponses rapides, modèles et messages de rejet d'appel (CDC 4 bis, 7). */
@Composable
internal fun QuickRepliesSection() {
    val container = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val dao = container.db.quickReplies()
    val reponses by remember { dao.observe("reply") }.collectAsStateWithLifecycle(emptyList())
    val modeles by remember { dao.observe("template") }.collectAsStateWithLifecycle(emptyList())
    val rejets by remember { dao.observe("reject") }.collectAsStateWithLifecycle(emptyList())
    // Ligne en cours d'édition ; un identifiant 0 signifie un ajout.
    var edition by remember { mutableStateOf<QuickReply?>(null) }
    val haptics = rememberHaptics()

    edition?.let { r ->
        val supprimer: (() -> Unit)? = if (r.id != 0L) {
            fun() {
                haptics.reject()
                scope.launch { dao.delete(r.id) }
                edition = null
            }
        } else {
            null
        }
        QuickReplyDialog(
            initial = r.text,
            isNew = r.id == 0L,
            onSave = { texte ->
                scope.launch {
                    if (r.id == 0L) dao.insert(r.copy(text = texte)) else dao.upsert(r.copy(text = texte))
                }
                edition = null
            },
            onDelete = supprimer,
            onDismiss = { edition = null },
        )
    }

    SectionScaffold(stringResource(R.string.set_quick_replies)) {
        groupe(R.string.set_qr_replies, R.string.set_qr_replies_text, "reply", reponses) { edition = it }
        item { ListDivider() }
        groupe(R.string.set_qr_templates, R.string.set_qr_templates_text, "template", modeles) { edition = it }
        item { ListDivider() }
        groupe(R.string.set_qr_reject, R.string.set_qr_reject_text, "reject", rejets) { edition = it }
    }
}

private fun LazyListScope.groupe(
    titre: Int,
    texte: Int,
    kind: String,
    lignes: List<QuickReply>,
    onEdit: (QuickReply) -> Unit,
) {
    item(key = "titre-$kind") { SectionHeader(stringResource(titre)) }
    item(key = "texte-$kind") { NoteText(stringResource(texte)) }
    lignes.forEach { r ->
        item(key = "qr-${r.id}") {
            Text(
                r.text,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onEdit(r) }
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            )
        }
    }
    item(key = "ajout-$kind") {
        SettingRow(
            title = stringResource(R.string.set_add),
            icon = Icons.Outlined.Add,
            onClick = { onEdit(QuickReply(kind = kind, text = "", position = lignes.size)) },
        )
    }
}

@Composable
private fun QuickReplyDialog(
    initial: String,
    isNew: Boolean,
    onSave: (String) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var texte by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (isNew) R.string.set_qr_new else R.string.set_qr_edit), modifier = Modifier.semantics { heading() }) },
        text = {
            OutlinedTextField(
                value = texte,
                onValueChange = { texte = it.take(300) },
                minLines = 2,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(texte.trim()) }, enabled = texte.isNotBlank()) {
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
            }
        },
    )
}
