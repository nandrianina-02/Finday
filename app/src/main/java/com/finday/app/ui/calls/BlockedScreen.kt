package com.finday.app.ui.calls

import com.finday.app.data.block.BlockRepository
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.ui.rememberHaptics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.block.BlockedNumber
import com.finday.app.ui.navigation.LocalNavigator
import kotlinx.coroutines.launch

/**
 * Numéros bloqués (CDC 5, 6). On indique honnêtement si le blocage est
 * appliqué par Android (appels et SMS filtrés) ou seulement par Finday.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockedScreen() {
    val container = LocalContext.current.app
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    // Null tant que la base n'a pas répondu : sinon l'état vide s'affichait un instant avant la liste.
    val liste by remember { container.blocks.observe() }.collectAsStateWithLifecycle(null)
    var ajout by remember { mutableStateOf(false) }
    var ajoutPrefixe by remember { mutableStateOf(false) }
    val systeme = remember { container.blocks.canUseSystem() }
    val haptics = rememberHaptics()

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.call_blocked_title), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = { navigator.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { ajout = true },
                icon = { Icon(Icons.Rounded.Add, null) },
                text = { Text(stringResource(R.string.call_blocked_add)) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { padding ->
        SheetBox(Modifier.padding(padding).padding(bottom = 6.dp).fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp)) {
            if (!systeme) {
                item(key = "note") {
                    Column {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                        Icon(Icons.Rounded.Shield, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(16.dp))
                        Text(
                            stringResource(R.string.call_blocked_local_note),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    ListDivider()
                    }
                }
            }
            item(key = "prefixe") {
                Column {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { haptics.tap(); ajoutPrefixe = true }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.FilterList, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.call_block_prefix), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(R.string.call_block_prefix_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    ListDivider()
                }
            }
            val bloques = liste
            if (bloques == null) {
                item(key = "charge") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { FindayLoader() }
                }
            } else if (bloques.isEmpty()) {
                item(key = "vide") {
                    EmptyState(
                        icon = Icons.Rounded.Block,
                        title = stringResource(R.string.call_blocked_empty_title),
                        text = stringResource(R.string.call_blocked_empty_text),
                    )
                }
            }
            items(bloques.orEmpty(), key = { it.key }) { b ->
                BlockedRow(b, Modifier.animateItem().revealOnScroll()) {
                    haptics.confirm()
                    scope.launch { container.blocks.unblockEntry(b) }
                }
            }
        }
        }
    }

    if (ajoutPrefixe) {
        var saisie by remember { mutableStateOf("") }
        val valide = BlockRepository.cleanPrefix(saisie).count { it.isDigit() } >= 2
        AlertDialog(
            onDismissRequest = { ajoutPrefixe = false },
            title = { Text(stringResource(R.string.call_block_prefix), modifier = Modifier.semantics { heading() }) },
            text = {
                Column {
                    Text(stringResource(R.string.call_block_prefix_text), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = saisie,
                        onValueChange = { saisie = it.take(12) },
                        label = { Text(stringResource(R.string.call_block_prefix_field)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = valide,
                    onClick = {
                        val v = saisie
                        ajoutPrefixe = false
                        haptics.reject()
                        scope.launch { container.blocks.blockPrefix(v) }
                    },
                ) { Text(stringResource(R.string.common_block)) }
            },
            dismissButton = { TextButton(onClick = { ajoutPrefixe = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    if (ajout) {
        var saisie by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { ajout = false },
            title = { Text(stringResource(R.string.call_blocked_add), modifier = Modifier.semantics { heading() }) },
            text = {
                OutlinedTextField(
                    value = saisie,
                    onValueChange = { saisie = it.take(40) },
                    label = { Text(stringResource(R.string.call_blocked_number_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = saisie.isNotBlank(),
                    onClick = {
                        val v = saisie.trim()
                        ajout = false
                        haptics.reject()
                        scope.launch { container.blocks.block(v) }
                    },
                ) { Text(stringResource(R.string.common_block)) }
            },
            dismissButton = { TextButton(onClick = { ajout = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
private fun BlockedRow(b: BlockedNumber, modifier: Modifier, onUnblock: () -> Unit) {
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Block, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (b.prefix) stringResource(R.string.call_blocked_prefix_row, b.display) else PhoneNumbers.pretty(b.display),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(
                        when {
                            b.prefix -> R.string.call_blocked_prefix_note
                            b.system -> R.string.call_blocked_system
                            else -> R.string.call_blocked_local
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onUnblock) { Text(stringResource(R.string.common_unblock)) }
        }
        ListDivider(inset = true)
    }
}
