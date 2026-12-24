package com.finday.app.ui.contacts

import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.ui.rememberHaptics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.system.Perms
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FullScreenLoader
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.PermissionRequest
import com.finday.app.core.ui.rememberPermissionState
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.contacts.Contact
import com.finday.app.ui.navigation.LocalNavigator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Doublons probables du répertoire (CDC 10). La fusion est contrôlée :
 * l'utilisateur valide chaque groupe, et Android ne fait que regrouper les
 * fiches, sans rien effacer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicatesScreen() {
    val context = LocalContext.current
    val container = context.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val perm = rememberPermissionState(Perms.CONTACTS)
    val contacts by container.contacts.contacts.collectAsStateWithLifecycle()

    var groupes by remember { mutableStateOf<List<List<Contact>>?>(null) }
    var aFusionner by remember { mutableStateOf<List<Contact>?>(null) }

    // Recalculé quand le répertoire change, donc aussi après une fusion.
    LaunchedEffect(contacts) {
        if (contacts == null) return@LaunchedEffect
        groupes = withContext(Dispatchers.Default) { container.contacts.duplicates() }
    }

    val haptics = rememberHaptics()

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.contact_duplicates), modifier = Modifier.semantics { heading() }) },
                navigationIcon = { BackIcon { nav.back() } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
            )
        },
    ) { padding ->
        SheetBox(Modifier.fillMaxSize().padding(padding).padding(bottom = 6.dp)) {
            val g = groupes
            when {
                !perm.granted -> PermissionRequest(
                    icon = Icons.Rounded.Contacts,
                    title = stringResource(R.string.perm_contacts_title),
                    text = stringResource(R.string.contact_write_needed),
                    state = perm,
                )
                g == null -> FullScreenLoader()
                g.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Rounded.DoneAll,
                        title = stringResource(R.string.contact_duplicates_empty),
                        text = stringResource(R.string.contact_duplicates_empty_text),
                    )
                }
                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item(key = "intro") {
                        Text(
                            pluralStringResource(R.plurals.contact_duplicates_intro, g.size, g.size),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                        )
                    }
                    items(g, key = { groupe -> groupe.joinToString("-") { it.id.toString() } }) { groupe ->
                        // Une carte par groupe : ici elle regroupe vraiment des fiches liées.
                        OutlinedCard(
                            colors = CardDefaults.outlinedCardColors(containerColor = FindayTheme.colors.serviceCard),
                            border = BorderStroke(1.dp, FindayTheme.colors.serviceCardBorder),
                            modifier = Modifier.fillMaxWidth().animateItem().revealOnScroll(),
                        ) {
                            Column {
                                groupe.forEachIndexed { i, c ->
                                    // Filet aligné sur le nom : 16 de marge, 40 d'avatar, 14 d'écart (le retrait standard de 76 tombait à côté).
                                    if (i > 0) Box(Modifier.padding(start = 70.dp)) { ListDivider() }
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable { nav.contact(c.id) }
                                            .padding(horizontal = 16.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Avatar(name = c.name, key = c.avatarKey(), photoUri = c.photoUri, size = 40.dp)
                                        Spacer(Modifier.width(14.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(c.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (c.phones.isNotEmpty()) {
                                                Text(
                                                    c.phones.joinToString(", ") { PhoneNumbers.pretty(it.number) },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                                Row(
                                    Modifier.fillMaxWidth().padding(end = 8.dp, bottom = 4.dp),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    TextButton(onClick = {
                                        haptics.tap()
                                        aFusionner = groupe
                                    }) {
                                        Text(stringResource(R.string.contact_merge))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val groupe = aFusionner
    if (groupe != null) {
        ConfirmDialog(
            title = stringResource(R.string.contact_merge_title),
            text = stringResource(R.string.contact_merge_text),
            confirmLabel = stringResource(R.string.contact_merge),
            destructive = false,
            onConfirm = {
                scope.launch {
                    val ok = container.contacts.merge(groupe.map { it.id })
                    if (ok) haptics.confirm() else haptics.reject()
                    snackbar.showSnackbar(context.getString(if (ok) R.string.contact_merge_done else R.string.contact_merge_failed))
                }
            },
            onDismiss = { aFusionner = null },
        )
    }
}
