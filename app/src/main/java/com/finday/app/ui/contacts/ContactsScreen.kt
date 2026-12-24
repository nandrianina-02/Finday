package com.finday.app.ui.contacts

import com.finday.app.core.ui.rememberEtatBoutonFlottant
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.finday.app.data.birthdays.Birthday
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import com.finday.app.core.ui.PhotoViewer
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.ui.rememberHaptics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import com.finday.app.core.theme.FindayTheme
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.key
import androidx.compose.material3.VerticalDivider
import androidx.compose.material.icons.rounded.Person
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.Crossfade
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.system.Perms
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FullScreenLoader
import com.finday.app.core.ui.Mouvement
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.PermissionRequest
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.rememberPermissionState
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.core.util.VCard
import com.finday.app.data.contacts.Contact
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material3.FilterChip
import com.finday.app.ui.navigation.LocalNavigator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lignes de la liste : chacune est un élément de la LazyColumn, ce qui donne la position des initiales. */
private sealed interface Entry {
    val key: String

    data object Favorites : Entry {
        override val key: String get() = "favoris"
    }

    data object Groups : Entry {
        override val key: String get() = "groupes"
    }

    data object Birthdays : Entry {
        override val key: String get() = "anniversaires"
    }

    /** Puce de filtre « Sur Finday » : les contacts joignables par Internet. */
    data object SurFinday : Entry {
        override val key: String get() = "sur_finday"
    }

    data class Count(val n: Int) : Entry {
        override val key: String get() = "nombre"
    }

    data class Header(val letter: Char) : Entry {
        override val key: String get() = "h_$letter"
    }

    data class Item(val contact: Contact) : Entry {
        override val key: String get() = "c_${contact.id}"
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ContactsScreen() {
    val context = LocalContext.current
    val container = context.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val perm = rememberPermissionState(Perms.CONTACTS) { accorde ->
        // Le dépôt n'observe que les changements du répertoire : on lui en
        // signale un pour qu'il relise la liste dès l'autorisation accordée.
        if (accorde) runCatching { context.contentResolver.notifyChange(ContactsContract.Contacts.CONTENT_URI, null) }
    }
    val tous by container.contacts.contacts.collectAsStateWithLifecycle()
    val settings by container.prefs.settings.collectAsStateWithLifecycle(Settings())
    // Contacts trouvés sur Finday par la découverte : marque sur la ligne et filtre dédié.
    val joignables by container.internet.contactsInternet.collectAsStateWithLifecycle()
    var surFinday by rememberSaveable { mutableStateOf(false) }

    // Gardée en revenant d'une fiche : la liste filtrée reste celle qu'on parcourait.
    var query by rememberSaveable { mutableStateOf("") }
    var resultats by remember { mutableStateOf<List<Contact>?>(null) }
    var selection by remember { mutableStateOf(setOf<Long>()) }
    var menu by remember { mutableStateOf(false) }
    var confirmerSuppression by remember { mutableStateOf(false) }
    var importation by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var clesExport by remember { mutableStateOf<List<String>>(emptyList()) }
    val selectionActive = selection.isNotEmpty()
    val listState = rememberLazyListState()
    // Libellé replié en descendant, rouvert en remontant, avec un seuil pour ne pas clignoter.
    val boutonFlottant = rememberEtatBoutonFlottant(listState)
    // Gardé lui aussi : la fiche d'un membre ouverte depuis un groupe ramène au groupe.
    var groupesOuverts by rememberSaveable { mutableStateOf(false) }
    // Grand écran (tablette, pliable ouvert) : liste et fiche côte à côte (CDC 14.2).
    val large = LocalConfiguration.current.screenWidthDp >= 600
    var choisi by rememberSaveable { mutableStateOf<Long?>(null) }
    val haptics = rememberHaptics()
    // Photo d'un contact ouverte en grand depuis son avatar.
    var photo by remember { mutableStateOf<Contact?>(null) }

    fun ouvrir(c: Contact) {
        if (large) choisi = c.id else nav.contact(c.id)
    }

    // Recherche : filtrage immédiat par nom et numéro, puis recherche complète
    // (e-mails compris) après une courte pause de frappe (CDC 10).
    LaunchedEffect(query, tous) {
        val q = query.trim()
        if (q.isEmpty()) {
            resultats = null
            return@LaunchedEffect
        }
        delay(220)
        resultats = container.contacts.search(q)
    }

    val liste = tous.orEmpty()
    val parRecherche = remember(liste, query, resultats) {
        val q = query.trim()
        val r = resultats
        when {
            q.isEmpty() -> liste
            r != null -> r
            else -> {
                val chiffres = q.filter { it.isDigit() }
                liste.filter { c ->
                    c.name.contains(q, ignoreCase = true) ||
                        (chiffres.length >= 2 && c.phones.any { it.number.filter(Char::isDigit).contains(chiffres) })
                }
            }
        }
    }
    val nombreSurFinday = remember(liste, joignables) { liste.count { it.estSurFinday(joignables) } }
    val affiches = remember(parRecherche, surFinday, joignables) {
        if (surFinday) parRecherche.filter { it.estSurFinday(joignables) } else parRecherche
    }
    val recherche = query.isNotBlank()
    val favoris = remember(liste) { liste.filter { it.starred } }
    // Anniversaires des 30 prochains jours, relus quand le répertoire change.
    var anniversaires by remember { mutableStateOf<List<Birthday>>(emptyList()) }
    LaunchedEffect(tous) {
        if (tous == null) return@LaunchedEffect
        val aujourdhui = java.time.LocalDate.now()
        anniversaires = container.contacts.birthdays()
            .filter { it.date.daysUntil(aujourdhui) <= 30 }
            .sortedBy { it.date.daysUntil(aujourdhui) }
    }

    val entrees = remember(affiches, favoris, recherche, anniversaires, nombreSurFinday, surFinday) {
        buildList {
            // Filtre actif : la liste se resserre sur les contacts joignables, sans anniversaires ni favoris au-dessus.
            val complet = !recherche && !surFinday
            if (complet && anniversaires.isNotEmpty()) add(Entry.Birthdays)
            if (complet && favoris.isNotEmpty()) add(Entry.Favorites)
            if (complet) add(Entry.Groups)
            // La puce reste affichée tant que le filtre est actif, même à zéro : c'est elle qui le lève.
            if (!recherche && (nombreSurFinday > 0 || surFinday)) add(Entry.SurFinday)
            add(Entry.Count(affiches.size))
            // Regroupement par initiale en gardant l'ordre du fournisseur : un
            // en-tête n'apparaît qu'une fois même si le tri système les entrelace.
            val groupes = affiches.groupBy { initialOf(it.name) }
            val lettres = groupes.keys.sortedWith(compareBy<Char> { it == '#' }.thenBy { it })
            lettres.forEach { l ->
                add(Entry.Header(l))
                groupes.getValue(l).forEach { add(Entry.Item(it)) }
            }
        }
    }
    val indexLettres = remember(entrees) {
        entrees.withIndex()
            .filter { it.value is Entry.Header }
            .associate { (it.value as Entry.Header).letter to it.index }
    }
    val lettreCourante by remember(entrees) {
        derivedStateOf {
            val i = listState.firstVisibleItemIndex
            (i downTo 0).firstNotNullOfOrNull { (entrees.getOrNull(it) as? Entry.Header)?.letter }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-vcard")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val cles = clesExport
        scope.launch {
            val flux = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri) }.getOrNull()
            }
            val ok = flux?.use { container.contacts.exportVcf(cles, it) } ?: false
            selection = emptySet()
            snackbar.showSnackbar(context.getString(if (ok) R.string.contact_export_done else R.string.contact_export_failed))
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val texte = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
            }
            val fiches = withContext(Dispatchers.Default) { VCard.parse(texte.orEmpty()) }
            if (fiches.isEmpty()) {
                snackbar.showSnackbar(context.getString(R.string.contact_import_empty))
                return@launch
            }
            var reussis = 0
            fiches.forEachIndexed { i, f ->
                importation = i to fiches.size
                if (container.contacts.save(f.toDraft(), null) != null) reussis++
            }
            importation = null
            snackbar.showSnackbar(context.resources.getQuantityString(R.plurals.contact_import_done, reussis, reussis, fiches.size))
        }
    }

    fun basculer(c: Contact) {
        selection = if (c.id in selection) selection - c.id else selection + c.id
    }

    fun supprimerSelection() {
        haptics.reject()
        val ids = selection
        scope.launch {
            val n = container.contacts.delete(ids)
            selection = emptySet()
            snackbar.showSnackbar(context.resources.getQuantityString(R.plurals.contact_deleted, n, n))
        }
    }

    BackHandler(enabled = selectionActive) { selection = emptySet() }
    BackHandler(enabled = !selectionActive && recherche) { query = "" }

    Box(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxSize()) {
    Scaffold(
        modifier = Modifier.weight(if (large) 0.4f else 1f),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = FindayTheme.colors.frame,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            AnimatedContent(
                targetState = selectionActive,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(150)) },
                label = "barre",
            ) { enSelection ->
                if (enSelection) {
                    TopAppBar(
                        title = { Text(androidx.compose.ui.res.pluralStringResource(R.plurals.common_selected, selection.size, selection.size), modifier = Modifier.semantics { heading() }) },
                        navigationIcon = {
                            IconButton(onClick = { selection = emptySet() }) {
                                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_close))
                            }
                        },
                        actions = {
                            val cles = liste.filter { it.id in selection }.map { it.lookupKey }.filter { it.isNotEmpty() }
                            IconButton(onClick = { shareContacts(context, cles) }) {
                                Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.common_share))
                            }
                            IconButton(onClick = {
                                clesExport = cles
                                exportLauncher.launch(context.getString(R.string.contact_export_file))
                            }) {
                                Icon(Icons.Rounded.FileDownload, contentDescription = stringResource(R.string.contact_export_selected))
                            }
                            IconButton(onClick = {
                                if (settings.confirmDelete) confirmerSuppression = true else supprimerSelection()
                            }) {
                                Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.common_delete))
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
                    )
                } else {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text(stringResource(R.string.contact_search_hint)) },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            trailingIcon = {
                                if (query.isNotEmpty()) {
                                    IconButton(onClick = { query = "" }) {
                                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_clear))
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(28.dp),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent,
                            ),
                            enabled = perm.granted,
                            modifier = Modifier.weight(1f),
                        )
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.common_more))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.contact_import)) },
                                    leadingIcon = { Icon(Icons.Rounded.FileUpload, contentDescription = null) },
                                    enabled = perm.granted,
                                    onClick = {
                                        haptics.tap()
                                        menu = false
                                        importLauncher.launch(arrayOf("text/x-vcard", "text/vcard", "text/directory", "*/*"))
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.contact_export_all)) },
                                    leadingIcon = { Icon(Icons.Rounded.FileDownload, contentDescription = null) },
                                    enabled = perm.granted && liste.isNotEmpty(),
                                    onClick = {
                                        haptics.tap()
                                        menu = false
                                        clesExport = liste.map { it.lookupKey }.filter { it.isNotEmpty() }
                                        exportLauncher.launch(context.getString(R.string.contact_export_file))
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.contact_qr_scan)) },
                                    leadingIcon = { Icon(Icons.Rounded.QrCodeScanner, contentDescription = null) },
                                    onClick = {
                                        haptics.tap()
                                        menu = false
                                        nav.qr(scan = true)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.contact_qr_mine)) },
                                    leadingIcon = { Icon(Icons.Rounded.QrCode2, contentDescription = null) },
                                    onClick = {
                                        haptics.tap()
                                        menu = false
                                        nav.qr(scan = false)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.contact_duplicates)) },
                                    leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                                    enabled = perm.granted,
                                    onClick = {
                                        haptics.tap()
                                        menu = false
                                        nav.duplicates()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.contact_blocked)) },
                                    leadingIcon = { Icon(Icons.Rounded.Block, contentDescription = null) },
                                    onClick = {
                                        haptics.tap()
                                        menu = false
                                        nav.blocked()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            androidx.compose.animation.AnimatedVisibility(
                visible = perm.granted && !selectionActive,
                enter = scaleIn(tween(200), initialScale = 0.85f) + fadeIn(tween(200)),
                exit = scaleOut(tween(150), targetScale = 0.85f) + fadeOut(tween(150)),
            ) {
                ExtendedFloatingActionButton(
                    onClick = { nav.editContact() },
                    expanded = boutonFlottant.etendu,
                    icon = { Icon(Icons.Rounded.PersonAdd, contentDescription = null) },
                    text = { Text(stringResource(R.string.contact_add)) },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        },
    ) { padding ->
        // Feuille arrondie en haut et en bas, posée sur le cadre (comme Google Messages).
        SheetBox(Modifier.fillMaxSize().padding(padding).padding(bottom = 6.dp)) {
            when {
                !perm.granted -> PermissionRequest(
                    icon = Icons.Rounded.Contacts,
                    title = stringResource(R.string.perm_contacts_title),
                    text = stringResource(R.string.perm_contacts_text),
                    state = perm,
                )
                tous == null -> FullScreenLoader()
                liste.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Rounded.Contacts,
                        title = stringResource(R.string.contact_empty_title),
                        text = stringResource(R.string.contact_empty_text),
                    )
                }
                recherche && affiches.isEmpty() -> EmptyState(
                    icon = Icons.Rounded.Search,
                    title = stringResource(R.string.contact_no_result, query.trim()),
                )
                else -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(bottom = 96.dp),
                        modifier = Modifier.fillMaxSize().nestedScroll(boutonFlottant.connexion),
                    ) {
                        entrees.forEach { e ->
                            when (e) {
                                Entry.Birthdays -> item(key = e.key, contentType = "anniversaires") {
                                    Column(Modifier.animateItem()) {
                                        UpcomingBirthdays(anniversaires) { b ->
                                            if (large) choisi = b.contactId else nav.contact(b.contactId)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        ListDivider()
                                    }
                                }
                                Entry.Favorites -> item(key = e.key, contentType = "favoris") {
                                    Column(Modifier.animateItem()) {
                                        SectionHeader(stringResource(R.string.contact_favorites))
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 12.dp),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            items(favoris, key = { it.id }) { c ->
                                                FavoriteChip(
                                                    c,
                                                    onClick = {
                                                        haptics.tap()
                                                        ouvrir(c)
                                                    },
                                                    modifier = Modifier.revealOnScroll(),
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        ListDivider()
                                    }
                                }
                                Entry.Groups -> item(key = e.key, contentType = "groupes") {
                                    Column(Modifier.animateItem()) {
                                        GroupsEntry(onClick = {
                                            haptics.tap()
                                            groupesOuverts = true
                                        })
                                        ListDivider()
                                    }
                                }
                                Entry.SurFinday -> item(key = e.key, contentType = "filtre") {
                                    Row(Modifier.animateItem().padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
                                        FilterChip(
                                            selected = surFinday,
                                            onClick = {
                                                haptics.tap()
                                                surFinday = !surFinday
                                            },
                                            label = { Text(stringResource(R.string.joignables_filtre, nombreSurFinday)) },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                            },
                                        )
                                    }
                                }
                                is Entry.Count -> item(key = e.key, contentType = "nombre") {
                                    Text(
                                        pluralStringResource(R.plurals.contact_count, e.n, e.n),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp),
                                    )
                                }
                                is Entry.Header -> stickyHeader(key = e.key) {
                                    Text(
                                        e.letter.toString(),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(FindayTheme.colors.sheet)
                                            .padding(start = 20.dp, top = 10.dp, bottom = 4.dp)
                                            .semantics { heading() },
                                    )
                                }
                                is Entry.Item -> item(key = e.key, contentType = "contact") {
                                    val c = e.contact
                                    ContactRow(
                                        contact = c,
                                        selected = c.id in selection,
                                        current = large && c.id == choisi,
                                        surFinday = c.estSurFinday(joignables),
                                        onClick = {
                                            if (selectionActive) {
                                                haptics.tap()
                                                basculer(c)
                                            } else {
                                                ouvrir(c)
                                            }
                                        },
                                        onLongClick = {
                                            haptics.longPress()
                                            basculer(c)
                                        },
                                        modifier = Modifier.animateItem().revealOnScroll(),
                                        onAvatar = if (c.photoUri != null && !selectionActive) {
                                            { photo = c }
                                        } else {
                                            null
                                        },
                                    )
                                }
                            }
                        }
                    }
                    val lettres = indexLettres.keys.toList()
                    if (!recherche && lettres.size > 1 && affiches.size > 12) {
                        LetterIndex(
                            letters = lettres,
                            current = lettreCourante,
                            onLetter = { l -> indexLettres[l]?.let { i -> scope.launch { listState.scrollToItem(i) } } },
                            modifier = Modifier.align(Alignment.CenterEnd),
                        )
                    }
                }
            }
        }
    }

    if (large) {
        VerticalDivider(thickness = 0.6.dp, color = FindayTheme.colors.divider)
        Box(Modifier.weight(0.6f).fillMaxHeight()) {
            val id = choisi
            Crossfade(targetState = id, animationSpec = tween(220), label = "fiche") { cible ->
                if (cible != null && perm.granted) {
                    // Une fiche neuve par contact : filtres et défilement repartent de zéro.
                    key(cible) {
                        ContactDetailContent(id = cible, embedded = true, onGone = { choisi = null })
                    }
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyState(
                            icon = Icons.Rounded.Person,
                            title = stringResource(R.string.contact_pick_one),
                        )
                    }
                }
            }
        }
    }
    }

    androidx.compose.animation.AnimatedVisibility(
        visible = groupesOuverts,
        enter = slideInHorizontally(tween(300)) { it / 5 } + fadeIn(tween(220)),
        exit = slideOutHorizontally(tween(240)) { it / 5 } + fadeOut(tween(180)),
    ) {
        GroupsPanel(onClose = { groupesOuverts = false })
    }
    }

    photo?.let { c ->
        PhotoViewer(model = c.photoUri, title = c.name, onDismiss = { photo = null })
    }

    if (confirmerSuppression) {
        ConfirmDialog(
            title = stringResource(R.string.common_confirm_delete_title),
            text = stringResource(R.string.common_confirm_delete_text),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = { supprimerSelection() },
            onDismiss = { confirmerSuppression = false },
        )
    }

    val enCours = importation
    if (enCours != null) {
        val (fait, total) = enCours
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.contact_import), modifier = Modifier.semantics { heading() }) },
            text = {
                Column {
                    Text(stringResource(R.string.contact_import_progress, fait + 1, total))
                    Spacer(Modifier.height(16.dp))
                    LinearProgressIndicator(
                        progress = { (fait + 1f) / total.coerceAtLeast(1) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {},
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContactRow(
    contact: Contact,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    current: Boolean = false,
    /** Contact trouvé sur Finday : petite icône discrète à côté du nom. */
    surFinday: Boolean = false,
    /** Ouvre la photo en grand ; null si le contact n'en a pas. */
    onAvatar: (() -> Unit)? = null,
) {
    val fond by animateColorAsState(
        when {
            selected -> MaterialTheme.colorScheme.primaryContainer
            // Contact affiché dans la colonne de droite sur grand écran.
            current -> MaterialTheme.colorScheme.secondaryContainer
            else -> Color.Transparent
        },
        animationSpec = tween(180),
        label = "fond",
    )
    Row(
        modifier
            .fillMaxWidth()
            .background(fond)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onClickLabel = stringResource(R.string.a11y_open),
                onLongClickLabel = stringResource(R.string.a11y_select),
            )
            .semantics { this.selected = selected }
            .padding(start = 16.dp, end = 28.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = if (onAvatar != null) {
                Modifier.clip(CircleShape).clickable(onClickLabel = stringResource(R.string.contact_view_photo), onClick = onAvatar)
            } else {
                Modifier
            },
        ) {
            Avatar(name = contact.name, key = contact.avatarKey(), photoUri = contact.photoUri, size = 42.dp)
            androidx.compose.animation.AnimatedVisibility(
                visible = selected,
                enter = fadeIn(tween(Mouvement.BREF)) + scaleIn(tween(Mouvement.BREF), initialScale = 0.7f),
                exit = fadeOut(tween(Mouvement.BREF)),
            ) {
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    contact.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (surFinday) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Rounded.ChatBubbleOutline,
                        contentDescription = stringResource(R.string.joignables_badge),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            val numero = contact.primaryNumber
            if (numero != null) {
                Text(
                    PhoneNumbers.pretty(numero),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun FavoriteChip(contact: Contact, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .width(76.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            // Seul le prénom est affiché ; TalkBack lit le nom complet (CDC 20).
            .clearAndSetSemantics {
                contentDescription = contact.name
                role = Role.Button
            }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(name = contact.name, key = contact.avatarKey(), photoUri = contact.photoUri, size = 54.dp)
        Spacer(Modifier.height(6.dp))
        Text(
            contact.name.substringBefore(' '),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Index des initiales à droite de la liste, que l'on parcourt au doigt pour
 * sauter d'une lettre à l'autre (CDC 10). Une vibration légère marque chaque
 * changement de lettre, comme dans les répertoires natifs.
 */
@Composable
private fun LetterIndex(
    letters: List<Char>,
    current: Char?,
    onLetter: (Char) -> Unit,
    modifier: Modifier = Modifier,
) {
    var hauteur by remember { mutableIntStateOf(0) }
    var derniere by remember { mutableStateOf<Char?>(null) }
    val haptic = rememberHaptics()
    // Les gestes ne sont relancés que si les lettres changent : sans cette référence
    // à jour, une ligne ajoutée au-dessus (anniversaires, favoris) décalait le saut.
    val surLettre by rememberUpdatedState(onLetter)

    fun choisir(y: Float) {
        if (hauteur <= 0 || letters.isEmpty()) return
        val i = ((y / hauteur) * letters.size).toInt().coerceIn(0, letters.size - 1)
        val l = letters[i]
        if (l != derniere) {
            derniere = l
            haptic.tap()
            surLettre(l)
        }
    }

    Column(
        modifier
            // Ignoré par TalkBack : la liste elle-même se parcourt lettre par
            // lettre grâce aux en-têtes annoncés comme titres (CDC 20).
            .clearAndSetSemantics { }
            .onSizeChanged { hauteur = it.height }
            .pointerInput(letters) {
                detectTapGestures(onTap = { offset ->
                    choisir(offset.y)
                    derniere = null
                })
            }
            .pointerInput(letters) {
                detectVerticalDragGestures(
                    onDragStart = { offset -> choisir(offset.y) },
                    onDragEnd = { derniere = null },
                    onDragCancel = { derniere = null },
                ) { change, _ ->
                    change.consume()
                    choisir(change.position.y)
                }
            }
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        letters.forEach { l ->
            Text(
                l.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = if (l == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 1.dp),
            )
        }
    }
}
