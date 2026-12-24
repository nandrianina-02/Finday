package com.finday.app.ui.contacts

import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.ui.rememberHaptics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.contacts.Contact
import com.finday.app.data.contacts.ContactGroup
import com.finday.app.data.contacts.GroupResult
import com.finday.app.ui.navigation.LocalNavigator
import kotlinx.coroutines.launch

/** Écran affiché dans le panneau des groupes. */
private sealed interface GroupScreen {
    data object List : GroupScreen
    data class Detail(val group: ContactGroup) : GroupScreen
    /** Choix de contacts : pour un nouveau groupe ([newTitle]) ou pour un groupe existant. */
    data class Picker(val group: ContactGroup?, val newTitle: String?) : GroupScreen
}

/**
 * Écran du panneau gardé quand l'onglet Contacts quitte l'affichage : la fiche
 * d'un membre ouverte depuis un groupe ramène à ce groupe, pas à la liste. Le
 * choix de membres en cours, lui, n'est pas repris.
 */
private val SauvegardeEcran = Saver<GroupScreen, List<Any?>>(
    save = { e ->
        when (e) {
            is GroupScreen.Detail -> with(e.group) { listOf(id, title, accountName, accountType, memberCount, readOnly) }
            else -> emptyList()
        }
    },
    restore = { l ->
        if (l.size != 6) {
            GroupScreen.List
        } else {
            runCatching {
                GroupScreen.Detail(
                    ContactGroup(
                        id = (l[0] as Number).toLong(),
                        title = l[1] as String,
                        accountName = l[2] as String?,
                        accountType = l[3] as String?,
                        memberCount = (l[4] as Number).toInt(),
                        readOnly = l[5] as Boolean,
                    ),
                )
            }.getOrNull() ?: GroupScreen.List
        }
    },
)

/**
 * Groupes de contacts (CDC 10, V1.5), en panneau plein écran posé sur
 * l'onglet Contacts : liste des groupes, membres d'un groupe, ajout de
 * membres. Le retour ramène d'un niveau, puis ferme le panneau.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupsPanel(onClose: () -> Unit) {
    val haptics = rememberHaptics()
    val context = LocalContext.current
    val container = context.app
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var ecran by rememberSaveable(stateSaver = SauvegardeEcran) { mutableStateOf<GroupScreen>(GroupScreen.List) }
    var version by remember { mutableIntStateOf(0) }
    var nonPris by remember { mutableStateOf(false) }

    fun retour() {
        ecran = when (val e = ecran) {
            GroupScreen.List -> {
                onClose()
                GroupScreen.List
            }
            is GroupScreen.Detail -> GroupScreen.List
            is GroupScreen.Picker -> if (e.group != null) GroupScreen.Detail(e.group) else GroupScreen.List
        }
    }
    BackHandler { retour() }

    fun annoncerRefus(n: Int) {
        if (n > 0) scope.launch { snackbar.showSnackbar(context.resources.getQuantityString(R.plurals.contact_group_refused, n, n)) }
    }

    Surface(Modifier.fillMaxSize(), color = FindayTheme.colors.frame) {
        Box(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = ecran,
                transitionSpec = {
                    // Vers l'intérieur : de la droite ; retour : vers la droite (CDC 14.2).
                    val profondeur = { s: GroupScreen -> when (s) { GroupScreen.List -> 0; is GroupScreen.Detail -> 1; is GroupScreen.Picker -> 2 } }
                    val avant = profondeur(targetState) > profondeur(initialState)
                    (slideInHorizontally(tween(280)) { if (avant) it / 5 else -it / 10 } + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(240)) { if (avant) -it / 10 else it / 5 } + fadeOut(tween(160)))
                },
                contentKey = { it::class },
                label = "groupes",
            ) { e ->
                when (e) {
                    GroupScreen.List -> GroupList(
                        version = version,
                        snackbar = snackbar,
                        onBack = { retour() },
                        onOpen = { ecran = GroupScreen.Detail(it) },
                        onCreate = { titre -> ecran = GroupScreen.Picker(null, titre) },
                    )
                    is GroupScreen.Detail -> GroupDetail(
                        group = e.group,
                        version = version,
                        snackbar = snackbar,
                        onBack = { retour() },
                        onAdd = { ecran = GroupScreen.Picker(e.group, null) },
                        onRenamed = { g ->
                            ecran = GroupScreen.Detail(g)
                            version++
                        },
                        onDeleted = {
                            ecran = GroupScreen.List
                            version++
                        },
                    )
                    is GroupScreen.Picker -> MemberPicker(
                        title = e.newTitle ?: e.group?.title.orEmpty(),
                        exclude = e.group?.id,
                        onBack = { retour() },
                        onConfirm = { ids ->
                            scope.launch {
                                val g = e.group
                                if (g != null) {
                                    val refus = container.contacts.addMembers(g.id, ids)
                                    if (refus < ids.size) haptics.confirm()
                                    version++
                                    ecran = GroupScreen.Detail(g)
                                    annoncerRefus(refus)
                                } else {
                                    when (val r = container.contacts.createGroup(e.newTitle.orEmpty(), ids)) {
                                        GroupResult.Unsupported -> {
                                            nonPris = true
                                            ecran = GroupScreen.List
                                        }
                                        is GroupResult.Created -> {
                                            haptics.confirm()
                                            version++
                                            val cree = container.contacts.groups().firstOrNull { it.id == r.id }
                                            ecran = if (cree != null) GroupScreen.Detail(cree) else GroupScreen.List
                                            annoncerRefus(r.refused)
                                        }
                                    }
                                }
                            }
                        },
                    )
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
        }
    }

    // Fonction indisponible clairement signalée, jamais simulée (CDC 22).
    if (nonPris) {
        AlertDialog(
            onDismissRequest = { nonPris = false },
            title = { Text(stringResource(R.string.contact_group_unsupported_title), modifier = Modifier.semantics { heading() }) },
            text = { Text(stringResource(R.string.contact_group_unsupported_text)) },
            confirmButton = { TextButton(onClick = { nonPris = false }) { Text(stringResource(R.string.common_ok)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupList(
    version: Int,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onOpen: (ContactGroup) -> Unit,
    onCreate: (String) -> Unit,
) {
    val haptics = rememberHaptics()
    val container = LocalContext.current.app
    var groupes by remember { mutableStateOf<List<ContactGroup>?>(null) }
    var nom by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(version) { groupes = container.contacts.groups() }
    // Plusieurs comptes : on précise le compte pour distinguer deux groupes de même nom.
    val plusieursComptes = groupes.orEmpty().map { it.accountName }.distinct().size > 1

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.contact_groups), modifier = Modifier.semantics { heading() }) },
                navigationIcon = { BackIcon(onBack) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { nom = "" },
                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.contact_group_new)) },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        },
    ) { padding ->
        val liste = groupes
        SheetBox(Modifier.fillMaxSize().padding(padding).padding(bottom = 6.dp)) {
            when {
                liste == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { FindayLoader() }
                liste.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Rounded.Groups,
                        title = stringResource(R.string.contact_groups_empty),
                        text = stringResource(R.string.contact_groups_empty_text),
                    )
                }
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 96.dp), modifier = Modifier.fillMaxSize()) {
                    items(liste, key = { it.id }) { g ->
                        Column(Modifier.animateItem().revealOnScroll()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        haptics.tap()
                                        onOpen(g)
                                    }
                                    .padding(horizontal = 20.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(20.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(g.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val membres = LocalContext.current.resources.getQuantityString(R.plurals.contact_group_members, g.memberCount, g.memberCount)
                                    Text(
                                        if (plusieursComptes && g.accountName != null) "$membres · ${g.accountName}" else membres,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            // Filet aligné sur le nom du groupe (20 + 24 + 20 dp), pas sur un avatar absent.
                            HorizontalDivider(Modifier.padding(start = 64.dp), thickness = 0.6.dp, color = FindayTheme.colors.divider)
                        }
                    }
                }
            }
        }
    }

    nom?.let { valeur ->
        NameDialog(
            title = stringResource(R.string.contact_group_new),
            initial = valeur,
            onConfirm = { t ->
                nom = null
                onCreate(t)
            },
            onDismiss = { nom = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupDetail(
    group: ContactGroup,
    version: Int,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onRenamed: (ContactGroup) -> Unit,
    onDeleted: () -> Unit,
) {
    val haptics = rememberHaptics()
    val context = LocalContext.current
    val container = context.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val tous by container.contacts.contacts.collectAsStateWithLifecycle()
    var ids by remember { mutableStateOf<Set<Long>?>(null) }
    var rafraichir by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var renommer by remember { mutableStateOf(false) }
    var supprimer by remember { mutableStateOf(false) }
    LaunchedEffect(group.id, version, rafraichir) { ids = container.contacts.memberIds(group.id) }
    val membres = remember(ids, tous) { tous.orEmpty().filter { it.id in ids.orEmpty() } }
    val numeros = membres.mapNotNull { it.primaryNumber }.filter { PhoneNumbers.isDialable(it) }

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(group.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() }) },
                navigationIcon = { BackIcon(onBack) },
                actions = {
                    // Un SMS individuel à chaque membre : il n'existe pas de groupe en SMS (CDC 7).
                    IconButton(
                        onClick = { nav.compose(to = numeros.joinToString(",")) },
                        enabled = numeros.isNotEmpty(),
                    ) {
                        Icon(Icons.Outlined.Sms, contentDescription = stringResource(R.string.contact_group_write))
                    }
                    if (!group.readOnly) {
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.common_more))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.contact_group_rename)) },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                    onClick = {
                                        menu = false
                                        renommer = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.contact_group_delete)) },
                                    leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                                    onClick = {
                                        menu = false
                                        supprimer = true
                                    },
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
            )
        },
        floatingActionButton = {
            if (!group.readOnly) {
                ExtendedFloatingActionButton(
                    onClick = onAdd,
                    icon = { Icon(Icons.Rounded.PersonAdd, contentDescription = null) },
                    text = { Text(stringResource(R.string.contact_group_add_members)) },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        },
    ) { padding ->
        SheetBox(Modifier.fillMaxSize().padding(padding).padding(bottom = 6.dp)) {
            when {
                ids == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { FindayLoader() }
                membres.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(icon = Icons.Rounded.Groups, title = stringResource(R.string.contact_group_no_members))
                }
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 96.dp), modifier = Modifier.fillMaxSize()) {
                    item(key = "nombre") {
                        Text(
                            context.resources.getQuantityString(R.plurals.contact_group_members, membres.size, membres.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp),
                        )
                    }
                    items(membres, key = { it.id }) { c ->
                        Row(
                            Modifier
                                .animateItem()
                                .revealOnScroll()
                                .fillMaxWidth()
                                .clickable { nav.contact(c.id) }
                                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Avatar(name = c.name, key = c.avatarKey(), photoUri = c.photoUri, size = 42.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                c.primaryNumber?.let {
                                    Text(
                                        PhoneNumbers.pretty(it),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (!group.readOnly) {
                                IconButton(onClick = {
                                    haptics.reject()
                                    scope.launch {
                                        container.contacts.removeMembers(group.id, listOf(c.id))
                                        rafraichir++
                                    }
                                }) {
                                    Icon(
                                        Icons.Rounded.RemoveCircleOutline,
                                        contentDescription = stringResource(R.string.contact_group_remove_member, c.name),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (renommer) {
        NameDialog(
            title = stringResource(R.string.contact_group_rename),
            initial = group.title,
            onConfirm = { t ->
                renommer = false
                scope.launch {
                    if (container.contacts.renameGroup(group.id, t)) onRenamed(group.copy(title = t.trim()))
                    else snackbar.showSnackbar(context.getString(R.string.common_error))
                }
            },
            onDismiss = { renommer = false },
        )
    }
    if (supprimer) {
        ConfirmDialog(
            title = stringResource(R.string.contact_group_delete),
            text = stringResource(R.string.contact_group_delete_text, group.title),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                haptics.reject()
                scope.launch {
                    if (container.contacts.deleteGroup(group.id)) onDeleted()
                    else snackbar.showSnackbar(context.getString(R.string.common_error))
                }
            },
            onDismiss = { supprimer = false },
        )
    }
}

/** Sélection multiple dans le répertoire, avec recherche, pour peupler un groupe. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemberPicker(
    title: String,
    exclude: Long?,
    onBack: () -> Unit,
    onConfirm: (Set<Long>) -> Unit,
) {
    val haptics = rememberHaptics()
    val container = LocalContext.current.app
    val tous by container.contacts.contacts.collectAsStateWithLifecycle()
    var deja by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var choisis by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var query by remember { mutableStateOf("") }
    var envoi by remember { mutableStateOf(false) }
    LaunchedEffect(exclude) { if (exclude != null) deja = container.contacts.memberIds(exclude) }
    val proposes: List<Contact> = remember(tous, deja, query) {
        val q = query.trim()
        val chiffres = q.filter { it.isDigit() }
        tous.orEmpty().filter { it.id !in deja }.filter { c ->
            q.isEmpty() || c.name.contains(q, ignoreCase = true) ||
                (chiffres.length >= 2 && c.phones.any { it.number.filter(Char::isDigit).contains(chiffres) })
        }
    }

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            stringResource(R.string.contact_group_pick_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = { BackIcon(onBack) },
                actions = {
                    Button(
                        onClick = {
                            envoi = true
                            onConfirm(choisis)
                        },
                        // Un nouveau groupe peut être créé vide ; un groupe existant attend des ajouts.
                        enabled = !envoi && (choisis.isNotEmpty() || exclude == null),
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Text(
                            if (choisis.isEmpty()) stringResource(R.string.contact_group_create_empty)
                            else stringResource(R.string.contact_group_add_count, choisis.size),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
            )
        },
    ) { padding ->
        SheetBox(Modifier.fillMaxSize().padding(padding).padding(bottom = 6.dp)) {
        Column(Modifier.fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.contact_search_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LazyColumn(contentPadding = PaddingValues(bottom = 32.dp), modifier = Modifier.fillMaxSize()) {
                items(proposes, key = { it.id }) { c ->
                    val coche = c.id in choisis
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .revealOnScroll()
                            .background(if (coche) MaterialTheme.colorScheme.secondaryContainer else FindayTheme.colors.sheet)
                            .toggleable(value = coche, role = Role.Checkbox) {
                                haptics.tap()
                                choisis = if (it) choisis + c.id else choisis - c.id
                            }
                            .padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(name = c.name, key = c.avatarKey(), photoUri = c.photoUri, size = 40.dp)
                        Spacer(Modifier.width(14.dp))
                        Text(
                            c.name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Checkbox(checked = coche, onCheckedChange = null)
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun NameDialog(title: String, initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var texte by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, modifier = Modifier.semantics { heading() }) },
        text = {
            OutlinedTextField(
                value = texte,
                onValueChange = { texte = it },
                label = { Text(stringResource(R.string.contact_group_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(texte.trim()) }, enabled = texte.isNotBlank()) {
                Text(stringResource(R.string.common_ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** Entrée « Groupes » en tête du répertoire. */
@Composable
internal fun GroupsEntry(onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(20.dp))
        Text(stringResource(R.string.contact_groups), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}
