package com.finday.app.ui.calls

import com.finday.app.telecom.CallReminders
import androidx.compose.material.icons.rounded.AlarmAdd
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import com.finday.app.core.ui.PhotoViewer
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.ui.rememberHaptics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Actions
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.AvatarKind
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.rememberCallLauncher
import com.finday.app.core.util.Dates
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.calls.CallEntry
import com.finday.app.data.calls.CallType
import com.finday.app.ui.navigation.LocalNavigator
import kotlinx.coroutines.launch

/** Détails d'un numéro : actions rapides et historique de ses appels (CDC 5). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallDetailsScreen(number: String) {
    val context = LocalContext.current
    val container = context.app
    val navigator = LocalNavigator.current
    val appeler = rememberCallLauncher()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val settings by container.prefs.settings.collectAsStateWithLifecycle(Settings())
    var version by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var confirmer by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()
    var photo by remember { mutableStateOf(false) }
    var rappel by remember { mutableStateOf(false) }

    val contact = rememberContactFor(number)
    val appels by produceState<List<CallEntry>?>(null, number, version) {
        value = container.calls.forNumbers(listOf(number))
    }
    val bloques by remember { container.blocks.observeKeys() }.collectAsStateWithLifecycle(emptySet())
    val bloque = PhoneNumbers.key(number) in bloques
    val joignable = PhoneNumbers.isDialable(number)
    val titre = contact?.name ?: PhoneNumbers.pretty(number)

    val texteBloque = stringResource(R.string.call_blocked_done)
    val texteDebloque = stringResource(R.string.call_unblocked_done)
    val texteEchec = stringResource(R.string.call_delete_failed)

    fun supprimerHistorique() {
        haptics.reject()
        val ids = appels.orEmpty().map { it.id }
        scope.launch {
            val n = container.calls.delete(ids)
            version++
            snackbar.showSnackbar(if (n > 0) context.resources.getQuantityString(R.plurals.call_delete_done, n, n) else texteEchec)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.call_details_title), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = { navigator.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.common_more)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (PhoneNumbers.isDialable(number)) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.call_remind_action)) },
                                    leadingIcon = { Icon(Icons.Rounded.AlarmAdd, null) },
                                    onClick = { haptics.tap(); menu = false; rappel = true },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.enreg_titre)) },
                                leadingIcon = { Icon(Icons.Rounded.Mic, null) },
                                onClick = { haptics.tap(); menu = false; navigator.enregistrements(number) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.call_copy_number)) },
                                leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                                onClick = {
                                    haptics.tap()
                                    menu = false
                                    Actions.copy(context, number)
                                    // Même confirmation que la copie depuis le journal d'appels.
                                    scope.launch { snackbar.showSnackbar(context.getString(R.string.call_numero_copie)) }
                                },
                            )
                            if (appels.orEmpty().isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.call_delete_history)) },
                                    leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                                    onClick = {
                                        menu = false
                                        if (settings.confirmDelete) confirmer = true else supprimerHistorique()
                                    },
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "tete") {
                Column {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    // La photo du contact s'ouvre en grand d'un toucher.
                    Avatar(
                        contact?.name, cleAvatar(number, contact?.name), contact?.photoUri, size = 88.dp,
                        kind = if (PhoneNumbers.isAlphanumeric(number)) AvatarKind.SERVICE else AvatarKind.PERSON,
                        modifier = if (contact?.photoUri != null) {
                            Modifier.clip(CircleShape).clickable(onClickLabel = stringResource(R.string.call_view_photo)) { photo = true }
                        } else {
                            Modifier
                        },
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(titre, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() })
                    if (contact != null) {
                        Text(PhoneNumbers.pretty(number), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OperatorTag(number, rememberSimCarrier(appels.orEmpty().firstOrNull()?.accountId), Modifier.padding(top = 2.dp))
                    if (bloque) {
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(R.string.call_is_blocked), style = MaterialTheme.typography.bodyMedium, color = FindayTheme.colors.missed)
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        if (joignable) {
                            QuickAction(Icons.Rounded.Call, stringResource(R.string.common_call)) { appeler(number) }
                            QuickAction(Icons.Rounded.Sms, stringResource(R.string.common_message)) { navigator.conversationWith(number) }
                        }
                        if (contact != null) {
                            QuickAction(Icons.Rounded.Person, stringResource(R.string.call_view_contact)) { navigator.contact(contact.id) }
                        } else if (joignable) {
                            QuickAction(Icons.Rounded.PersonAdd, stringResource(R.string.common_add_contact)) { navigator.editContact(number = number) }
                        }
                        QuickAction(Icons.Rounded.Block, stringResource(if (bloque) R.string.common_unblock else R.string.common_block)) {
                            if (bloque) haptics.confirm() else haptics.reject()
                            scope.launch {
                                if (bloque) container.blocks.unblock(number) else container.blocks.block(number)
                                snackbar.showSnackbar(if (bloque) texteDebloque else texteBloque)
                            }
                        }
                    }
                }
                ListDivider()
                }
            }
            item(key = "titre") { SectionHeader(stringResource(R.string.call_details_history)) }
            val liste = appels
            when {
                liste == null -> item(key = "charge") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { FindayLoader() }
                }
                liste.isEmpty() -> item(key = "vide") {
                    EmptyState(icon = Icons.Rounded.Call, title = stringResource(R.string.call_details_empty))
                }
                else -> items(liste, key = { it.id }) { e -> HistoryRow(e, Modifier.animateItem().revealOnScroll()) }
            }
        }
    }

    if (photo) {
        contact?.photoUri?.let { uri -> PhotoViewer(model = uri, title = titre, onDismiss = { photo = false }) }
    }

    if (rappel) {
        CallReminderSheet(
            name = titre,
            onPick = { at ->
                rappel = false
                scope.launch {
                    CallReminders.schedule(context, number, at)
                    snackbar.showSnackbar(context.getString(R.string.call_remind_done, titre))
                }
            },
            onDismiss = { rappel = false },
        )
    }

    if (confirmer) {
        ConfirmDialog(
            title = stringResource(R.string.common_confirm_delete_title),
            text = stringResource(R.string.common_confirm_delete_text),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = { supprimerHistorique() },
            onDismiss = { confirmer = false },
        )
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(80.dp)) {
        Surface(onClick = { haptics.tap(); onClick() }, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.size(52.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) }
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun HistoryRow(e: CallEntry, modifier: Modifier) {
    val container = LocalContext.current.app
    val v = visualOf(e.type)
    val sim = container.sims.shortLabel(container.sims.byAccountId(e.accountId))
    val duree = if (e.durationSeconds > 0 && e.type != CallType.MISSED) Dates.duration(e.durationSeconds) else null
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            CallTypeIcon(e.type, Modifier.size(20.dp))
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(v.label),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (v.alert) FindayTheme.colors.missed else MaterialTheme.colorScheme.onSurface,
                )
                Text(Dates.full(e.date), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val extra = listOfNotNull(duree, sim).joinToString(" · ")
                if (extra.isNotEmpty()) {
                    Text(extra, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        ListDivider(inset = true)
    }
}
