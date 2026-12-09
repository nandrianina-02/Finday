package com.finday.app.ui.messages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.data.contacts.Contact
import com.finday.app.ui.contacts.avatarKey
import com.finday.app.unichat.Associations

/**
 * Entrées du menu d'une discussion pour rattacher un compte Internet à un
 * contact du répertoire, ou défaire ce rattachement. « Associer » n'est proposé
 * que sur la discussion d'un compte sans numéro (adresse interne) ; « Dissocier »
 * partout où le compte est déjà rattaché, y compris dans le fil du contact.
 */
@Composable
internal fun ActionsAssociation(
    compteId: String?,
    sansNumero: Boolean,
    onFermerMenu: () -> Unit,
    onAssocier: () -> Unit,
    onDissocier: () -> Unit,
) {
    if (compteId == null) return
    val associations by LocalContext.current.app.internet.associations.collectAsStateWithLifecycle()
    when {
        compteId in associations -> DropdownMenuItem(
            text = { Text(stringResource(R.string.internet_assoc_dissocier)) },
            leadingIcon = { Icon(Icons.Outlined.LinkOff, null) },
            onClick = {
                onFermerMenu()
                onDissocier()
            },
        )
        sansNumero -> DropdownMenuItem(
            text = { Text(stringResource(R.string.internet_assoc_action)) },
            leadingIcon = { Icon(Icons.Outlined.PersonAdd, null) },
            onClick = {
                onFermerMenu()
                onAssocier()
            },
        )
    }
}

/**
 * Choix du contact auquel rattacher le compte. Seuls les contacts qui ont au
 * moins un numéro mobile que la messagerie sait relier sont proposés : c'est
 * par ce numéro que les messages Internet rejoignent le fil SMS.
 */
@Composable
internal fun DialogueAssociation(compteId: String, onFait: (String) -> Unit, onFermer: () -> Unit) {
    val c = LocalContext.current.app
    val haptics = rememberHaptics()
    val contacts by c.contacts.contacts.collectAsStateWithLifecycle()
    var requete by remember { mutableStateOf("") }
    val proposes = remember(contacts, requete) {
        contacts.orEmpty()
            .filter { ct -> Associations.numerosUtilisables(ct.phones.map { it.number }).isNotEmpty() }
            .filter { ct -> requete.isBlank() || ct.name.contains(requete.trim(), ignoreCase = true) }
    }

    fun choisir(ct: Contact) {
        haptics.confirm()
        if (c.internet.associer(compteId, ct.id, ct.name, ct.phones.map { it.number })) onFait(ct.name)
        onFermer()
    }

    AlertDialog(
        onDismissRequest = onFermer,
        title = { Text(stringResource(R.string.internet_assoc_titre), modifier = Modifier.semantics { heading() }) },
        text = {
            Column {
                Text(
                    stringResource(R.string.internet_assoc_aide),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = requete,
                    onValueChange = { requete = it },
                    label = { Text(stringResource(R.string.internet_assoc_chercher)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                if (proposes.isEmpty()) {
                    Text(
                        stringResource(R.string.internet_assoc_aucun),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                } else {
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(proposes, key = { it.id }) { ct ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { choisir(ct) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Avatar(ct.name, ct.avatarKey(), ct.photoUri, size = 36.dp)
                                Spacer(Modifier.width(16.dp))
                                Text(ct.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            ListDivider()
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onFermer) { Text(stringResource(R.string.common_cancel)) } },
    )
}
