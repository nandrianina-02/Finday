package com.finday.app.ui.calls

import com.finday.app.core.ui.rememberEtatBoutonFlottant
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.finday.app.telecom.CallReminders
import androidx.compose.material.icons.rounded.AlarmAdd
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import com.finday.app.core.ui.PhotoViewer
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.ui.SheetBox
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import android.telecom.TelecomManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.Role
import com.finday.app.core.ui.Actions
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.system.Perms
import com.finday.app.core.system.Roles
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.Mouvement
import com.finday.app.core.ui.InfoBanner
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.PermissionRequest
import com.finday.app.core.ui.SearchPill
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.rememberCallLauncher
import com.finday.app.core.ui.rememberAccesParRole
import com.finday.app.core.util.Dates
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.unichat.AdresseInterne
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.rounded.Wifi
import com.finday.app.appels.IssueAppel
import com.finday.app.appels.fusionnerParDate
import com.finday.app.appels.rememberAppelInternet
import com.finday.app.core.db.AppelInternetJournal
import com.finday.app.data.calls.CallEntry
import com.finday.app.data.calls.CallGroup
import com.finday.app.data.calls.CallLogRepository
import com.finday.app.data.calls.CallType
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.ui.navigation.SettingsSections
import com.finday.app.ui.contacts.avatarKey
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** Filtre par type d'appel (CDC 5, 12). */
private enum class TypeFilter(val label: Int) {
    ALL(R.string.call_filter_all),
    MISSED(R.string.call_filter_missed),
    INCOMING(R.string.call_filter_incoming),
    OUTGOING(R.string.call_filter_outgoing),
    REJECTED(R.string.call_filter_rejected);

    fun matches(t: CallType): Boolean = when (this) {
        ALL -> true
        MISSED -> t == CallType.MISSED
        INCOMING -> t == CallType.INCOMING
        OUTGOING -> t == CallType.OUTGOING
        REJECTED -> t == CallType.REJECTED || t == CallType.BLOCKED
    }

    /** Un appel Internet se range comme un appel GSM : le type se déduit du sens et de l'issue. */
    fun matches(e: AppelInternetJournal): Boolean = matches(typeDe(e))
}

/**
 * Type d'appel du journal GSM le plus proche de l'issue d'un appel Internet, pour le filtre et le pictogramme.
 * Un appel sortant que le correspondant a refusé reste un appel sortant, comme dans le journal GSM :
 * « Rejeté » en rouge y désigne un appel entrant que cette personne a refusé.
 */
internal fun typeDe(e: AppelInternetJournal): CallType = when (IssueAppel.depuis(e.issue)) {
    IssueAppel.MANQUE -> CallType.MISSED
    IssueAppel.REFUSE -> if (e.sortant) CallType.OUTGOING else CallType.REJECTED
    else -> if (e.sortant) CallType.OUTGOING else CallType.INCOMING
}

/** Libellé de l'issue d'un appel Internet : manqué, refusé, échec, injoignable, entrant ou sortant. */
internal fun libelleIssueInternet(e: AppelInternetJournal): Int = when (IssueAppel.depuis(e.issue)) {
    IssueAppel.MANQUE -> R.string.call_type_missed
    IssueAppel.REFUSE -> R.string.call_type_rejected
    IssueAppel.ECHEC -> R.string.call_internet_echec
    IssueAppel.INJOIGNABLE -> R.string.call_internet_injoignable
    IssueAppel.TERMINE -> if (e.sortant) R.string.call_type_outgoing else R.string.call_type_incoming
}

/** Ce que l'onglet Appels affiche : un groupe d'appels GSM, ou un appel Internet. */
private sealed interface Element {
    val date: Long
    data class Gsm(val g: CallGroup) : Element {
        override val date: Long get() = g.first.date
    }
    data class Net(val e: AppelInternetJournal) : Element {
        override val date: Long get() = e.date
    }
}

/** Filtre par période (CDC 5, 12). */
private enum class Period(val label: Int) {
    TODAY(R.string.call_period_today),
    WEEK(R.string.call_period_week),
    MONTH(R.string.call_period_month),
    ALL(R.string.call_period_all);

    fun since(now: Long): Long = when (this) {
        TODAY -> LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        WEEK -> now - 7L * 24 * 3600 * 1000
        MONTH -> now - 30L * 24 * 3600 * 1000
        ALL -> 0L
    }
}

private sealed interface Ligne {
    val key: String
    data class Jour(val label: String, override val key: String) : Ligne
    data class Groupe(val g: CallGroup) : Ligne {
        override val key: String get() = "g" + g.first.id
    }
    data class Internet(val e: AppelInternetJournal) : Ligne {
        override val key: String get() = "i" + e.id
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CallsScreen() {
    val context = LocalContext.current
    val container = context.app
    val navigator = LocalNavigator.current
    val appeler = rememberCallLauncher()
    val scope = rememberCoroutineScope()
    // Journal d'appels : seulement avec le rôle Téléphone par défaut, sinon le rôle est proposé (règle Google Play).
    val acces = rememberAccesParRole(Roles.DIALER, Perms.CALL_LOG)
    val perm = acces.etat
    val settings by container.prefs.settings.collectAsStateWithLifecycle(Settings())
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    // Libellé replié en descendant, rouvert en remontant, avec un seuil pour ne pas clignoter.
    val boutonFlottant = rememberEtatBoutonFlottant(listState)

    var filtre by rememberSaveable { mutableStateOf(TypeFilter.ALL) }
    var periode by rememberSaveable { mutableStateOf(Period.ALL) }
    var selection by remember { mutableStateOf(setOf<Long>()) }
    // Appel dont le volet d'actions est déplié ; un seul à la fois, comme un accordéon.
    var ouvert by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmer by remember { mutableStateOf(false) }
    var surlignes by remember { mutableStateOf(setOf<Long>()) }
    val haptics = rememberHaptics()
    // Photo du contact ouverte en grand depuis son avatar.
    var photo by remember { mutableStateOf<Pair<String, String>?>(null) }
    // « Me rappeler de rappeler » : numéro et nom pour la feuille de choix de l'heure.
    var aRappeler by remember { mutableStateOf<Pair<String, String>?>(null) }
    val rappels by remember { CallReminders.observe(context) }.collectAsStateWithLifecycle(emptyList())
    val index by container.contacts.index.collectAsStateWithLifecycle()

    var telephoneParDefaut by remember { mutableStateOf(Roles.isDefaultDialer(context)) }
    var bandeauFerme by rememberSaveable { mutableStateOf(false) }
    val demandeRole = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        telephoneParDefaut = Roles.isDefaultDialer(context)
    }

    LifecycleResumeEffect(Unit) {
        telephoneParDefaut = Roles.isDefaultDialer(context)
        container.callNotifier.cancelMissed()
        if (telephoneParDefaut) {
            runCatching { context.getSystemService(TelecomManager::class.java)?.cancelMissedCallsNotification() }
        }
        onPauseOrDispose { }
    }

    val entries by remember(perm.granted) { container.calls.observe(1000) }.collectAsStateWithLifecycle(null)
    val favoris by remember { container.contacts.favorites() }.collectAsStateWithLifecycle(emptyList())
    // Appels voix par Internet : le système ne les connaît pas, ils se mêlent aux appels GSM par date.
    val internets by remember { container.db.appelsInternet().observe(500) }.collectAsStateWithLifecycle(emptyList())
    val rappelerInternet = rememberAppelInternet()
    // Numéros connus des comptes Internet : fiche, message, rappel et copie pour leurs appels.
    val joignables by container.internet.contactsInternet.collectAsStateWithLifecycle()
    var surlignesInternet by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(internets) {
        val nouveaux = internets.filter { it.nouveau }.map { it.id }
        if (nouveaux.isNotEmpty()) {
            surlignesInternet = surlignesInternet + nouveaux
            container.db.appelsInternet().marquerVus()
        }
    }

    // Les manqués non consultés restent mis en évidence le temps de la visite,
    // puis sont marqués vus dans le journal système (CDC 5).
    LaunchedEffect(entries) {
        val nouveaux = entries.orEmpty().filter { it.isNew && it.type == CallType.MISSED }.map { it.id }
        if (nouveaux.isNotEmpty()) {
            surlignes = surlignes + nouveaux
            container.calls.markMissedSeen()
        }
    }

    val groupes = remember(entries, filtre, periode) {
        val limite = periode.since(System.currentTimeMillis())
        CallLogRepository.group(entries.orEmpty().filter { filtre.matches(it.type) && it.date >= limite })
    }
    val appelsNet = remember(internets, filtre, periode) {
        val limite = periode.since(System.currentTimeMillis())
        internets.filter { filtre.matches(it) && it.date >= limite }
    }
    val aujourdhui = stringResource(R.string.common_today)
    val hier = stringResource(R.string.common_yesterday)
    val lignes = remember(groupes, appelsNet, aujourdhui, hier) {
        val elements = fusionnerParDate(
            groupes.map<CallGroup, Element> { Element.Gsm(it) },
            appelsNet.map<AppelInternetJournal, Element> { Element.Net(it) },
        ) { it.date }
        buildList<Ligne> {
            var jour: LocalDate? = null
            elements.forEach { el ->
                val d = Dates.dayOf(el.date)
                if (d != jour) {
                    jour = d
                    add(Ligne.Jour(Dates.day(el.date, today = aujourdhui, yesterday = hier), "j$d"))
                }
                add(
                    when (el) {
                        is Element.Gsm -> Ligne.Groupe(el.g)
                        is Element.Net -> Ligne.Internet(el.e)
                    },
                )
            }
        }
    }

    fun idsSelectionnes(): List<Long> = groupes.filter { it.first.id in selection }.flatMap { g -> g.entries.map { it.id } }

    val supprimeTexte = stringResource(R.string.call_delete_failed)
    fun supprimer() {
        haptics.reject()
        val ids = idsSelectionnes()
        selection = emptySet()
        scope.launch {
            val n = container.calls.delete(ids)
            snackbar.showSnackbar(if (n > 0) context.resources.getQuantityString(R.plurals.call_delete_done, n, n) else supprimeTexte)
        }
    }


    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = FindayTheme.colors.frame,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (selection.isEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { navigator.dialer() },
                    expanded = boutonFlottant.etendu,
                    icon = { Icon(Icons.Rounded.Dialpad, null) },
                    text = { Text(stringResource(R.string.call_dialpad)) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).statusBarsPadding()) {
            AnimatedContent(
                targetState = selection.isNotEmpty(),
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(Mouvement.BREF)) },
                label = "barre",
            ) { selectionne ->
                if (selectionne) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { selection = emptySet() }) { Icon(Icons.Rounded.Close, stringResource(R.string.common_close)) }
                        Text(
                            androidx.compose.ui.res.pluralStringResource(R.plurals.common_selected, selection.size, selection.size),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f).padding(start = 8.dp),
                        )
                        // Un seul appel choisi : on peut poser un rappel sur son numéro.
                        val seul = groupes.firstOrNull { it.first.id in selection }?.first
                        if (selection.size == 1 && seul != null && !seul.isHidden) {
                            IconButton(onClick = {
                                haptics.tap()
                                aRappeler = seul.number to (seul.name ?: PhoneNumbers.pretty(seul.number))
                                selection = emptySet()
                            }) {
                                Icon(Icons.Rounded.AlarmAdd, stringResource(R.string.call_remind_action))
                            }
                        }
                        IconButton(onClick = {
                            haptics.tap()
                            selection = groupes.map { it.first.id }.toSet()
                        }) {
                            Icon(Icons.Rounded.SelectAll, stringResource(R.string.common_select_all))
                        }
                        IconButton(onClick = { if (settings.confirmDelete) confirmer = true else supprimer() }) {
                            Icon(Icons.Rounded.Delete, stringResource(R.string.call_delete_entries))
                        }
                    }
                } else {
                    var menu by remember { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 6.dp)) {
                        SearchPill(stringResource(R.string.call_search_hint), onClick = { navigator.search() }) {
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.common_more)) }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.money_title)) },
                                        leadingIcon = { Icon(Icons.Rounded.AccountBalanceWallet, null) },
                                        onClick = { haptics.tap(); menu = false; navigator.money() },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.stats_title)) },
                                        leadingIcon = { Icon(Icons.Rounded.BarChart, null) },
                                        onClick = { haptics.tap(); menu = false; navigator.stats() },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.call_blocked_numbers)) },
                                        leadingIcon = { Icon(Icons.Rounded.Block, null) },
                                        onClick = { haptics.tap(); menu = false; navigator.blocked() },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.enreg_titre)) },
                                        leadingIcon = { Icon(Icons.Rounded.Mic, null) },
                                        onClick = { haptics.tap(); menu = false; navigator.enregistrements() },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.call_settings)) },
                                        leadingIcon = { Icon(Icons.Rounded.Settings, null) },
                                        onClick = { haptics.tap(); menu = false; navigator.settings(SettingsSections.CALLS) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Feuille arrondie en haut et en bas, posée sur le cadre.
            SheetBox(Modifier.weight(1f).fillMaxWidth().padding(bottom = 6.dp)) {
            when {
                !perm.granted -> PermissionRequest(
                    icon = Icons.Rounded.Call,
                    title = stringResource(R.string.perm_calllog_title),
                    text = stringResource(if (acces.roleTenu) R.string.perm_calllog_text else R.string.conf_calllog_role_texte),
                    state = perm,
                    actionLabel = if (acces.roleTenu) null else stringResource(R.string.role_dialer_action),
                )
                entries == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { FindayLoader() }
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().nestedScroll(boutonFlottant.connexion),
                    contentPadding = PaddingValues(bottom = 96.dp),
                ) {
                    item(key = "role") {
                        InfoBanner(
                            visible = !telephoneParDefaut && !bandeauFerme && Roles.hasTelephony(context),
                            icon = Icons.Rounded.Phone,
                            title = stringResource(R.string.role_dialer_title),
                            text = stringResource(R.string.role_dialer_text),
                            actionLabel = stringResource(R.string.role_dialer_action),
                            onAction = { Roles.requestDialerIntent(context)?.let { runCatching { demandeRole.launch(it) } } },
                            onDismiss = { bandeauFerme = true },
                        )
                    }
                    if (favoris.isNotEmpty() && selection.isEmpty()) {
                        item(key = "favoris") {
                            Column {
                                SectionHeader(stringResource(R.string.call_favorites))
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    items(favoris, key = { it.id }) { f ->
                                        Column(
                                            Modifier
                                                .width(76.dp)
                                                .revealOnScroll()
                                                .combinedClickable(
                                                    onClick = {
                                                        haptics.tap()
                                                        f.primaryNumber?.let { appeler(it) } ?: navigator.contact(f.id)
                                                    },
                                                    onLongClick = {
                                                        haptics.longPress()
                                                        navigator.contact(f.id)
                                                    },
                                                )
                                                .padding(vertical = 8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Avatar(f.name, f.avatarKey(), f.photoUri, size = 56.dp)
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                f.name.substringBefore(' '),
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (rappels.isNotEmpty() && selection.isEmpty()) {
                        item(key = "rappels-titre") { SectionHeader(stringResource(R.string.call_reminders_title), Modifier.animateItem()) }
                        items(rappels, key = { "rappel" + it.id }) { r ->
                            ReminderRow(r, index.find(r.number)?.name, Modifier.animateItem().revealOnScroll()) {
                                haptics.reject()
                                scope.launch { CallReminders.cancel(context, r.id) }
                            }
                        }
                    }
                    item(key = "filtres") {
                        Filtres(filtre, { haptics.tap(); filtre = it }, periode, { haptics.tap(); periode = it })
                    }
                    if (lignes.isEmpty()) {
                        item(key = "vide") {
                            EmptyState(
                                icon = Icons.Rounded.Call,
                                title = stringResource(R.string.call_empty_title),
                                text = stringResource(
                                    if (entries.orEmpty().isEmpty() && internets.isEmpty()) R.string.call_empty_text else R.string.call_empty_filter,
                                ),
                            )
                        }
                    }
                    items(lignes, key = { it.key }, contentType = { if (it is Ligne.Jour) 0 else 1 }) { l ->
                        when (l) {
                            is Ligne.Jour -> SectionHeader(l.label, Modifier.animateItem().revealOnScroll())
                            is Ligne.Internet -> {
                                val e = l.e
                                val numero = remember(joignables, e.utilisateurId) {
                                    joignables.filterValues { it.utilisateurId == e.utilisateurId }.keys.minOrNull()
                                }
                                val contact = numero?.let { index.find(it) }
                                val rappelerParInternet = { haptics.tap(); rappelerInternet(e.utilisateurId, e.nom) }
                                InternetRow(
                                    e = e,
                                    highlighted = e.id in surlignesInternet,
                                    modifier = Modifier.animateItem().revealOnScroll(),
                                    // Comme un appel GSM : le toucher déplie les actions ; la sélection ne concerne que le journal GSM.
                                    onClick = {
                                        if (selection.isEmpty()) {
                                            haptics.tap()
                                            ouvert = if (ouvert == l.key) null else l.key
                                        }
                                    },
                                    ouvert = ouvert == l.key && selection.isEmpty(),
                                    actions = ActionsAppel(
                                        appeler = rappelerParInternet,
                                        liste = listOfNotNull(
                                            ActionVolet(Icons.Rounded.Wifi, stringResource(R.string.call_action_appel_internet), rappelerParInternet),
                                            ActionVolet(Icons.Rounded.Sms, stringResource(R.string.common_message)) {
                                                navigator.conversationWith(numero ?: AdresseInterne.compte(e.utilisateurId))
                                            },
                                            ActionVolet(Icons.Rounded.History, stringResource(R.string.call_action_historique)) {
                                                navigator.appelsInternet(e.utilisateurId, contact?.name ?: e.nom)
                                            },
                                            when {
                                                contact != null -> ActionVolet(Icons.Rounded.Person, stringResource(R.string.call_action_fiche)) { navigator.contact(contact.id) }
                                                numero != null -> ActionVolet(Icons.Rounded.PersonAdd, stringResource(R.string.call_action_ajouter)) {
                                                    navigator.editContact(number = numero)
                                                }
                                                else -> null
                                            },
                                            numero?.let { n ->
                                                ActionVolet(Icons.Rounded.Call, stringResource(R.string.call_action_appel_telephone)) { haptics.tap(); appeler(n) }
                                            },
                                            numero?.let { n ->
                                                ActionVolet(Icons.Rounded.AlarmAdd, stringResource(R.string.call_action_rappel)) {
                                                    haptics.tap()
                                                    aRappeler = n to (contact?.name ?: e.nom)
                                                }
                                            },
                                            numero?.let { n ->
                                                ActionVolet(Icons.Rounded.ContentCopy, stringResource(R.string.common_copy)) {
                                                    Actions.copy(context, n)
                                                    scope.launch { snackbar.showSnackbar(context.getString(R.string.call_numero_copie)) }
                                                }
                                            },
                                        ),
                                    ),
                                )
                            }
                            is Ligne.Groupe -> {
                                val g = l.g
                                val choisi = g.first.id in selection
                                CallRow(
                                    group = g,
                                    highlighted = g.entries.any { it.id in surlignes } || g.hasNewMissed,
                                    selected = choisi,
                                    simLabel = container.sims.shortLabel(container.sims.byAccountId(g.first.accountId)),
                                    modifier = Modifier.animateItem().revealOnScroll(),
                                    onClick = {
                                        when {
                                            selection.isNotEmpty() -> selection = if (choisi) selection - g.first.id else selection + g.first.id
                                            !g.first.isHidden -> {
                                                haptics.tap()
                                                ouvert = if (ouvert == l.key) null else l.key
                                            }
                                        }
                                    },
                                    onLongClick = {
                                        haptics.longPress()
                                        ouvert = null
                                        selection = if (choisi) selection - g.first.id else selection + g.first.id
                                    },
                                    ouvert = ouvert == l.key,
                                    actions = if (g.first.isHidden) null else {
                                        val numero = g.first.number
                                        val nom = g.first.name ?: PhoneNumbers.pretty(numero)
                                        val contact = index.find(numero)
                                        val rappelerNumero = { haptics.tap(); appeler(numero) }
                                        ActionsAppel(
                                            appeler = rappelerNumero,
                                            liste = listOf(
                                                ActionVolet(Icons.Rounded.Call, stringResource(R.string.common_call), rappelerNumero),
                                                ActionVolet(Icons.Rounded.Sms, stringResource(R.string.common_message)) { navigator.conversationWith(numero) },
                                                ActionVolet(Icons.Rounded.History, stringResource(R.string.call_action_historique)) { navigator.callDetails(numero) },
                                                if (contact != null) {
                                                    ActionVolet(Icons.Rounded.Person, stringResource(R.string.call_action_fiche)) { navigator.contact(contact.id) }
                                                } else {
                                                    ActionVolet(Icons.Rounded.PersonAdd, stringResource(R.string.call_action_ajouter)) { navigator.editContact(number = numero) }
                                                },
                                                ActionVolet(Icons.Rounded.AlarmAdd, stringResource(R.string.call_action_rappel)) {
                                                    haptics.tap()
                                                    aRappeler = numero to nom
                                                },
                                                ActionVolet(Icons.Rounded.ContentCopy, stringResource(R.string.common_copy)) {
                                                    Actions.copy(context, numero)
                                                    scope.launch { snackbar.showSnackbar(context.getString(R.string.call_numero_copie)) }
                                                },
                                            ),
                                        )
                                    },
                                    onAvatar = g.first.photoUri?.takeIf { selection.isEmpty() }?.let { uri ->
                                        { photo = uri to (g.first.name ?: PhoneNumbers.pretty(g.first.number)) }
                                    },
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }

    photo?.let { (uri, nom) ->
        PhotoViewer(model = uri, title = nom, onDismiss = { photo = null })
    }

    aRappeler?.let { (numero, nom) ->
        CallReminderSheet(
            name = nom,
            onPick = { at ->
                aRappeler = null
                scope.launch {
                    CallReminders.schedule(context, numero, at)
                    snackbar.showSnackbar(context.getString(R.string.call_remind_done, nom))
                }
            },
            onDismiss = { aRappeler = null },
        )
    }

    if (confirmer) {
        ConfirmDialog(
            title = stringResource(R.string.common_confirm_delete_title),
            text = stringResource(R.string.common_confirm_delete_text),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = { supprimer() },
            onDismiss = { confirmer = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Filtres(filtre: TypeFilter, onFiltre: (TypeFilter) -> Unit, periode: Period, onPeriode: (Period) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Box {
                FilterChip(
                    selected = periode != Period.ALL,
                    onClick = { menu = true },
                    label = { Text(stringResource(periode.label)) },
                    leadingIcon = { Icon(Icons.Rounded.DateRange, null, Modifier.size(FilterChipDefaults.IconSize)) },
                )
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    Period.entries.forEach { p ->
                        DropdownMenuItem(
                            text = { Text(stringResource(p.label)) },
                            trailingIcon = { if (p == periode) Icon(Icons.Rounded.Check, null) },
                            onClick = { menu = false; onPeriode(p) },
                        )
                    }
                }
            }
        }
        items(TypeFilter.entries.toList()) { f ->
            FilterChip(
                selected = f == filtre,
                onClick = { onFiltre(f) },
                label = { Text(stringResource(f.label)) },
                leadingIcon = if (f == filtre) {
                    { Icon(Icons.Rounded.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
                } else {
                    null
                },
            )
        }
    }
}

/**
 * Un appel voix par Internet dans le journal : même gabarit qu'un appel GSM,
 * avec la mention « Internet » et un pictogramme Wi-Fi pour le distinguer.
 */
@Composable
private fun InternetRow(
    e: AppelInternetJournal,
    highlighted: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    /** Volet d'actions déplié sous la ligne. */
    ouvert: Boolean,
    actions: ActionsAppel,
) {
    val type = typeDe(e)
    // Même règle que pour un appel GSM (CallRow) : manqué ou rejeté par cette personne.
    val manque = type == CallType.MISSED || type == CallType.REJECTED
    val libelle = stringResource(libelleIssueInternet(e))
    val details = listOfNotNull(
        libelle,
        stringResource(R.string.call_internet_mention),
        Dates.short(e.date, yesterday = stringResource(R.string.common_yesterday)),
        if (e.dureeSecondes > 0) Dates.chrono(e.dureeSecondes) else null,
    ).joinToString(" · ")
    Column(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(FindayTheme.colors.sheet)
                .clickable(
                    onClickLabel = stringResource(if (ouvert) R.string.call_actions_masquer else R.string.call_actions_afficher),
                    onClick = onClick,
                )
                .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(e.nom, e.utilisateurId, null, size = 44.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    e.nom,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                    color = if (manque) FindayTheme.colors.missed else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CallTypeIcon(type)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        details,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // Rappel direct par Internet ; le pictogramme Wi-Fi distingue la ligne d'un appel GSM.
            IconButton(onClick = actions.appeler) {
                Icon(
                    Icons.Rounded.Wifi,
                    contentDescription = stringResource(R.string.call_internet_rappeler),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        AnimatedVisibility(
            visible = ouvert,
            enter = fadeIn(tween(180)) + expandVertically(tween(220)),
            exit = fadeOut(tween(Mouvement.BREF)) + shrinkVertically(tween(180)),
        ) {
            VoletAppel(actions)
        }
        ListDivider(inset = true)
    }
}

/** Une action du volet déplié sous un appel. */
private class ActionVolet(val icone: ImageVector, val libelle: String, val onClick: () -> Unit)

/**
 * Actions du volet déplié sous un appel, dans leur ordre d'affichage. La
 * première est l'appel : le bouton de droite de la ligne la reprend.
 */
private class ActionsAppel(val appeler: () -> Unit, val liste: List<ActionVolet>)

/** Au-delà, les actions suivantes passent sous « Plus » : le volet tient dans la largeur de l'écran. */
private const val ACTIONS_VISIBLES = 5

/** Une action du volet : pictogramme et libellé courts, cible de toucher pleine. */
@Composable
private fun BoutonVolet(icone: ImageVector, libelle: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick, role = Role.Button)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icone, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(
            libelle,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Volet d'actions d'un appel, déplié d'un toucher sur la ligne. Les actions se
 * partagent la largeur à parts égales ; s'il y en a trop, les dernières passent
 * dans un menu « Plus » au lieu de déborder hors de l'écran.
 */
@Composable
private fun VoletAppel(a: ActionsAppel) {
    val trop = a.liste.size > ACTIONS_VISIBLES
    val visibles = if (trop) a.liste.take(ACTIONS_VISIBLES - 1) else a.liste
    val autres = if (trop) a.liste.drop(ACTIONS_VISIBLES - 1) else emptyList()
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .background(FindayTheme.colors.sheet)
            .padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
    ) {
        visibles.forEach { BoutonVolet(it.icone, it.libelle, Modifier.weight(1f), it.onClick) }
        if (autres.isNotEmpty()) {
            Box(Modifier.weight(1f)) {
                BoutonVolet(Icons.Rounded.MoreHoriz, stringResource(R.string.call_actions_plus), Modifier.fillMaxWidth()) { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    autres.forEach { action ->
                        DropdownMenuItem(
                            text = { Text(action.libelle) },
                            leadingIcon = { Icon(action.icone, null) },
                            onClick = {
                                menu = false
                                action.onClick()
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CallRow(
    group: CallGroup,
    highlighted: Boolean,
    selected: Boolean,
    simLabel: String?,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    /** Volet d'actions déplié sous la ligne. */
    ouvert: Boolean,
    actions: ActionsAppel?,
    /** Ouvre la photo du contact en grand ; null s'il n'a pas de photo. */
    onAvatar: (() -> Unit)? = null,
) {
    val e: CallEntry = group.first
    val manque = e.type == CallType.MISSED || e.type == CallType.REJECTED
    val titre = when {
        e.isHidden -> stringResource(R.string.common_private_number)
        e.name != null -> e.name
        else -> PhoneNumbers.pretty(e.number)
    }
    val v = visualOf(e.type)
    val details = listOfNotNull(stringResource(v.label), simLabel, Dates.short(e.date, yesterday = stringResource(R.string.common_yesterday)))
        .joinToString(" · ")
    Column(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(if (selected) MaterialTheme.colorScheme.primaryContainer else FindayTheme.colors.sheet)
                // TalkBack annonce l'action réelle du toucher (rappeler) et l'état de sélection (CDC 20).
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                    onClickLabel = stringResource(if (ouvert) R.string.call_actions_masquer else R.string.call_actions_afficher),
                    onLongClickLabel = stringResource(R.string.a11y_select),
                )
                .semantics { this.selected = selected }
                .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = if (onAvatar != null) {
                    Modifier.clip(CircleShape).clickable(onClickLabel = stringResource(R.string.call_view_photo), onClick = onAvatar)
                } else {
                    Modifier
                },
            ) {
                Avatar(e.name, cleAvatar(e.number, e.name), e.photoUri, size = 44.dp)
                if (selected) {
                    Box(
                        Modifier.size(44.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onPrimary) }
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        titre,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                        color = if (manque) FindayTheme.colors.missed else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (group.count > 1) {
                        Text(
                            " (${group.count})",
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (manque) FindayTheme.colors.missed else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CallTypeIcon(e.type)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        details,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (!e.isHidden) {
                        Spacer(Modifier.width(6.dp))
                        OperatorTag(e.number, rememberSimCarrier(e.accountId))
                    }
                }
            }
            // Appel direct depuis la ligne : le toucher sur la ligne ouvre le volet d'actions.
            if (actions != null && selected.not()) {
                IconButton(onClick = actions.appeler) {
                    Icon(Icons.Rounded.Call, stringResource(R.string.common_call), tint = MaterialTheme.colorScheme.primary)
                }
            } else {
                Spacer(Modifier.width(48.dp))
            }
        }
        AnimatedVisibility(
            visible = ouvert && actions != null && !selected,
            enter = fadeIn(tween(180)) + expandVertically(tween(220)),
            exit = fadeOut(tween(Mouvement.BREF)) + shrinkVertically(tween(180)),
        ) {
            actions?.let { VoletAppel(it) }
        }
        ListDivider(inset = true)
    }
}
