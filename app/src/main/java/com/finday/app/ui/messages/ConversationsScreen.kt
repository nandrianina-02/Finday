package com.finday.app.ui.messages

import com.finday.app.core.ui.Mouvement
import com.finday.app.core.ui.rememberEtatBoutonFlottant
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.ui.ListDivider
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Schedule
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.Haptics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.animation.slideInHorizontally
import com.finday.app.core.theme.FindayTheme
import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MarkChatRead
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.AppContainer
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.system.Perms
import com.finday.app.core.system.Roles
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FullScreenLoader
import com.finday.app.core.ui.InfoBanner
import com.finday.app.core.ui.PermissionRequest
import com.finday.app.core.ui.SearchPill
import com.finday.app.core.ui.rememberAccesParRole
import com.finday.app.core.util.Category
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.sms.Conversation
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.ui.navigation.SettingsSections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Filtre { AUCUN, NON_LUS, INCONNUS, SPAM }

/**
 * Onglet Messages. Sur un grand écran (tablette, pliable ouvert), la liste
 * et la conversation ouverte s'affichent côte à côte (CDC 14.2) ; sur un
 * téléphone, la conversation s'ouvre en pleine page.
 */
@Composable
fun ConversationsScreen() {
    val nav = LocalNavigator.current
    val large = LocalConfiguration.current.screenWidthDp >= 600
    if (!large) {
        ConversationListPane(opened = null, onOpen = { v -> if (v.threadId < 0) nav.conversationWith(v.address) else nav.conversation(v.threadId) })
        return
    }
    var ouverte by rememberSaveable { mutableStateOf<Long?>(null) }
    // Conversation joint seulement par Internet : pas de fil SMS, on l'ouvre par son numéro.
    var ouverteAdresse by rememberSaveable { mutableStateOf<String?>(null) }
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(0.4f).fillMaxHeight()) {
            ConversationListPane(opened = ouverte, onOpen = { v -> ouverteAdresse = v.address; ouverte = v.threadId })
        }
        VerticalDivider(thickness = 0.6.dp, color = FindayTheme.colors.divider)
        Box(Modifier.weight(0.6f).fillMaxHeight()) {
            AnimatedContent(
                targetState = ouverte,
                transitionSpec = {
                    (fadeIn(tween(220, 60)) + slideInHorizontally(tween(280)) { it / 16 }) togetherWith fadeOut(tween(Mouvement.BREF))
                },
                label = "conversation",
            ) { t ->
                if (t == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyState(
                            icon = Icons.Outlined.ChatBubbleOutline,
                            title = stringResource(R.string.msg_pane_empty_title),
                            text = stringResource(R.string.msg_pane_empty_text),
                        )
                    }
                } else {
                    key(t) {
                        ConversationScreen(threadId = t, address = if (t < 0) ouverteAdresse else null, body = null, embedded = true, onClose = { ouverte = null })
                    }
                }
            }
        }
    }
}

/** Liste des conversations, en pleine page ou en colonne de gauche. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConversationListPane(opened: Long?, onOpen: (Conversation) -> Unit) {
    val context = LocalContext.current
    val c = context.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    // Lecture des SMS : seulement avec le rôle SMS par défaut, sinon le rôle est proposé (règle Google Play).
    val acces = rememberAccesParRole(Roles.SMS, Perms.SMS_READ) { ok -> if (ok) refreshSmsProvider(context) }
    val perm = acces.etat
    // SMS et messagerie Internet réunis dans une même liste.
    val all by remember { conversationsAvecInternet(c) }.collectAsStateWithLifecycle(null)
    val settings by c.prefs.settings.collectAsStateWithLifecycle(Settings())
    var categorie by rememberSaveable { mutableStateOf<String?>(null) }
    var filtre by rememberSaveable { mutableStateOf(Filtre.AUCUN) }
    val changementFiltre = remember { Animatable(1f) }
    val filtreDejaVu = remember { booleanArrayOf(false) }
    LaunchedEffect(categorie, filtre) {
        // Pas de fondu à l'ouverture de l'onglet : seulement quand la personne change de filtre.
        if (!filtreDejaVu[0]) {
            filtreDejaVu[0] = true
            return@LaunchedEffect
        }
        changementFiltre.snapTo(0f)
        changementFiltre.animateTo(1f, Mouvement.entree(Mouvement.COURT))
    }
    var selection by remember { mutableStateOf(emptySet<Long>()) }
    var parDefaut by remember { mutableStateOf(Roles.isDefaultSms(context)) }
    var bandeauFerme by rememberSaveable { mutableStateOf(false) }
    // Invitation « Vos contacts sur Finday » : refermée une fois pour toutes (réglage gardé sur le téléphone).
    var invitationFermee by remember { mutableStateOf(c.arrivants.invitationFermee()) }
    val joignablesInternet by c.internet.contactsInternet.collectAsStateWithLifecycle()
    val etatInternet by c.internet.etat.collectAsStateWithLifecycle()
    val nbJoignables = remember(joignablesInternet) { joignablesInternet.values.map { it.utilisateurId }.toSet().size }
    var menu by remember { mutableStateOf(false) }
    var confirmerSuppression by remember { mutableStateOf<Set<Long>?>(null) }
    var dialogueCategorie by remember { mutableStateOf<Conversation?>(null) }
    var sourdinePour by remember { mutableStateOf<Set<Long>?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    // Libellé replié en descendant, rouvert en remontant, avec un seuil pour ne pas clignoter.
    val boutonFlottant = rememberEtatBoutonFlottant(listState)

    LifecycleResumeEffect(Unit) {
        parDefaut = Roles.isDefaultSms(context)
        onPauseOrDispose { }
    }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        parDefaut = Roles.isDefaultSms(context)
        if (parDefaut) refreshSmsProvider(context)
    }
    // Une conversation supprimée entre-temps sort de la sélection.
    LaunchedEffect(all) {
        val ids = all.orEmpty().map { it.threadId }.toSet()
        if (!ids.containsAll(selection)) selection = selection.intersect(ids)
    }
    BackHandler(selection.isNotEmpty()) { selection = emptySet() }

    // Suppression par balayage annulable : la ligne disparaît tout de suite,
    // la conversation n'est effacée qu'à la fin du délai d'annulation.
    var enSuppression by remember { mutableStateOf(emptySet<Long>()) }
    val cat = Category.of(categorie)
    val visibles = remember(all, cat, filtre, enSuppression) {
        all.orEmpty().filter { v ->
            !v.archived && !v.hidden && v.threadId !in enSuppression &&
                (if (filtre == Filtre.SPAM) v.spam else !v.spam) &&
                (cat == null || v.category == cat) &&
                (filtre != Filtre.NON_LUS || v.unread > 0) &&
                (filtre != Filtre.INCONNUS || v.isUnknown)
        }
    }
    val archiveesSms = remember(all) { all.orEmpty().count { it.archived && !it.spam && !it.hidden } }
    val messagesAgent by remember { c.agent.visibles }.collectAsStateWithLifecycle(emptyList())
    val agentArchive by c.agent.archivee.collectAsStateWithLifecycle()
    val agentSourdine by c.agent.sourdine.collectAsStateWithLifecycle()
    val agentTout = remember(messagesAgent, agentSourdine) { conversationAgent(messagesAgent, sourdine = agentSourdine) }
    // Archivé, l'agent rejoint les archives et compte parmi elles.
    val agent = agentTout.takeIf { !agentArchive }
    val archivees = archiveesSms + if (agentTout != null && agentArchive) 1 else 0
    val privees = remember(all) { all.orEmpty().count { it.hidden } }
    val aBalayer = rememberSwipeHandler(c, scope, snackbar, settings, onHide = { enSuppression = enSuppression + it }, onShow = { enSuppression = enSuppression - it })
    val choisies = all.orEmpty().filter { it.threadId in selection }
    val haptics = rememberHaptics()
    val actions = remember(c, scope, snackbar, haptics) { SelectionActions(c, scope, snackbar, context.resources, haptics) }
    var photo by remember { mutableStateOf<Conversation?>(null) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = FindayTheme.colors.frame,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            AnimatedContent(
                targetState = selection.isEmpty(),
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(Mouvement.BREF)) },
                label = "barre",
            ) { normale ->
                if (normale) {
                    Column(Modifier.background(FindayTheme.colors.frame).statusBarsPadding()) {
                        Row(
                            Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SearchPill(
                                hint = stringResource(R.string.msg_search_hint),
                                onClick = { nav.search() },
                                modifier = Modifier.weight(1f),
                            )
                            Box {
                                IconButton(onClick = { menu = true }) {
                                    Icon(Icons.Outlined.MoreVert, stringResource(R.string.common_more))
                                }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.msg_mark_all_read)) },
                                        leadingIcon = { Icon(Icons.Outlined.MarkChatRead, null) },
                                        enabled = parDefaut,
                                        onClick = {
                                            menu = false
                                            scope.launch { c.sms.markAllRead() }
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.msg_archives)) },
                                        leadingIcon = { Icon(Icons.Outlined.Archive, null) },
                                        onClick = {
                                            menu = false
                                            nav.archived()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.msg_starred_title)) },
                                        leadingIcon = { Icon(Icons.Outlined.StarOutline, null) },
                                        onClick = {
                                            menu = false
                                            nav.starred()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (privees > 0) stringResource(R.string.msg_private_title_count, privees)
                                                else stringResource(R.string.msg_private_title),
                                            )
                                        },
                                        leadingIcon = { Icon(Icons.Outlined.Lock, null) },
                                        onClick = {
                                            menu = false
                                            nav.privateConversations()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.msg_money_title)) },
                                        leadingIcon = { Icon(Icons.Outlined.AccountBalanceWallet, null) },
                                        onClick = {
                                            menu = false
                                            nav.money()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.msg_scheduled_title)) },
                                        leadingIcon = { Icon(Icons.Outlined.Schedule, null) },
                                        onClick = {
                                            menu = false
                                            nav.scheduled()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.msg_blocked_numbers)) },
                                        leadingIcon = { Icon(Icons.Outlined.Block, null) },
                                        onClick = {
                                            menu = false
                                            nav.blocked()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.msg_settings)) },
                                        leadingIcon = { Icon(Icons.Outlined.Sms, null) },
                                        onClick = {
                                            menu = false
                                            nav.settings(SettingsSections.MESSAGES)
                                        },
                                    )
                                }
                            }
                        }
                        FiltersRow(
                            category = cat,
                            filtre = filtre,
                            onCategory = {
                                haptics.tap()
                                categorie = it?.key
                                if (filtre == Filtre.SPAM) filtre = Filtre.AUCUN
                            },
                            onFiltre = {
                                haptics.tap()
                                filtre = if (filtre == it) Filtre.AUCUN else it
                            },
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                } else {
                    SelectionBar(
                        count = selection.size,
                        allPinned = choisies.isNotEmpty() && choisies.all { it.pinned },
                        allSpam = choisies.isNotEmpty() && choisies.all { it.spam },
                        archived = false,
                        // Spam et conversation privée sont des notions SMS (liste de blocage, base des fils) : sans sens pour une conversation Internet seule.
                        canSpam = selection.all { it > 0 },
                        canCategorize = choisies.size == 1 && !choisies.first().isGroup && !PhoneNumbers.isInternal(choisies.first().address),
                        canBlock = choisies.any { !it.isGroup && it.address.isNotBlank() && !PhoneNumbers.isInternal(it.address) },
                        onClose = { selection = emptySet() },
                        onPin = {
                            actions.pin(choisies)
                            selection = emptySet()
                        },
                        onArchive = {
                            actions.archive(selection, true)
                            selection = emptySet()
                        },
                        onMarkRead = {
                            actions.markRead(selection)
                            selection = emptySet()
                        },
                        onDelete = {
                            // Le rôle SMS ne sert qu'aux fils SMS : une conversation Internet seule se vide sans lui.
                            if (selection.any { it > 0 } && !Roles.isDefaultSms(context)) {
                                scope.launch { snackbar.showSnackbar(context.getString(R.string.msg_delete_needs_role)) }
                            } else if (settings.confirmDelete) {
                                confirmerSuppression = selection
                            } else {
                                actions.delete(selection)
                                selection = emptySet()
                            }
                        },
                        onBlock = {
                            actions.block(choisies)
                            selection = emptySet()
                        },
                        onSpam = {
                            actions.spam(selection, !choisies.all { it.spam })
                            selection = emptySet()
                        },
                        onCategory = { dialogueCategorie = choisies.firstOrNull() },
                        onSelectAll = { selection = visibles.map { it.threadId }.toSet() },
                        allMuted = choisies.isNotEmpty() && choisies.all { it.muted },
                        onMute = {
                            if (choisies.all { it.muted }) {
                                actions.mute(selection, 0L)
                                selection = emptySet()
                            } else {
                                sourdinePour = selection
                            }
                        },
                        onPrivate = if (selection.all { it > 0 }) {
                            {
                                actions.hide(selection, true)
                                selection = emptySet()
                            }
                        } else {
                            null
                        },
                    )
                }
            }
        },
        floatingActionButton = {
            androidx.compose.animation.AnimatedVisibility(
                visible = selection.isEmpty() && perm.granted,
                enter = scaleIn(tween(200), initialScale = 0.85f) + fadeIn(tween(200)),
                exit = scaleOut(tween(150), targetScale = 0.85f) + fadeOut(tween(150)),
            ) {
                ExtendedFloatingActionButton(
                    onClick = { nav.compose() },
                    expanded = boutonFlottant.etendu,
                    icon = { Icon(Icons.Outlined.Edit, null) },
                    text = { Text(stringResource(R.string.msg_compose)) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
    ) { padding ->
      // Feuille arrondie en haut et en bas, posée sur le cadre (CDC 14.1).
      SheetBox(Modifier.padding(padding).padding(bottom = 6.dp).fillMaxSize()) {
        when {
            !perm.granted -> PermissionRequest(
                icon = Icons.Outlined.Sms,
                title = stringResource(R.string.perm_sms_title),
                text = stringResource(if (acces.roleTenu) R.string.perm_sms_text else R.string.conf_sms_role_texte),
                state = perm,
                actionLabel = if (acces.roleTenu) null else stringResource(R.string.role_sms_action),
            )
            all == null -> FullScreenLoader()
            else -> LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(boutonFlottant.connexion)
                    .graphicsLayer {
                        // Changement de catégorie ou de filtre : la nouvelle liste se pose en fondu,
                        // en montant de quelques pixels, au lieu de remplacer l'ancienne d'un coup.
                        val t = changementFiltre.value
                        alpha = t
                        translationY = (1f - t) * 8f * density
                    },
            ) {
                item(key = "bandeau") {
                    InfoBanner(
                        visible = !parDefaut && !bandeauFerme,
                        icon = Icons.Outlined.Sms,
                        title = stringResource(R.string.role_sms_title),
                        text = stringResource(R.string.role_sms_text),
                        actionLabel = stringResource(R.string.role_sms_action),
                        onAction = { Roles.requestSmsIntent(context)?.let { runCatching { roleLauncher.launch(it) } } },
                        onDismiss = { bandeauFerme = true },
                    )
                }
                item(key = "joignables") {
                    InfoBanner(
                        visible = nbJoignables > 0 && !invitationFermee && etatInternet is com.finday.app.unichat.EtatCompte.Connecte &&
                            filtre == Filtre.AUCUN && cat == null,
                        icon = Icons.Outlined.Contacts,
                        title = stringResource(R.string.joignables_invite_titre),
                        text = androidx.compose.ui.res.pluralStringResource(R.plurals.joignables_invite_texte, nbJoignables, nbJoignables),
                        actionLabel = stringResource(R.string.joignables_invite_action),
                        onAction = { nav.joignables() },
                        onDismiss = {
                            invitationFermee = true
                            c.arrivants.fermerInvitation()
                        },
                    )
                }
                if (archivees > 0 && filtre == Filtre.AUCUN && cat == null) {
                    item(key = "archives") { ArchivesRow(archivees) { nav.archived() } }
                }
                if (visibles.isEmpty()) {
                    item(key = "vide") {
                        val filtreActif = cat != null || filtre != Filtre.AUCUN
                        EmptyState(
                            icon = Icons.Outlined.ChatBubbleOutline,
                            title = stringResource(if (filtreActif) R.string.msg_empty_filter_title else R.string.msg_empty_title),
                            text = stringResource(if (filtreActif) R.string.msg_empty_filter_text else R.string.msg_empty_text),
                        )
                    }
                }
                // L'agent Finday n'est montré que dans la liste principale, à sa place par date.
                val agentVisible = agent != null && filtre == Filtre.AUCUN && cat == null
                val (avant, apres) = if (agentVisible) visibles.partition { it.pinned || it.date >= agent!!.date } else visibles to emptyList()
                val lignes: androidx.compose.foundation.lazy.LazyListScope.(List<Conversation>) -> Unit = { liste ->
                    conversationItems(
                        list = liste,
                        selected = selection,
                        leftAction = SwipeAction.of(settings.swipeLeft, SwipeAction.ARCHIVE),
                        rightAction = SwipeAction.of(settings.swipeRight, SwipeAction.NONE),
                        archivedList = false,
                        onSwipe = { v, a -> aBalayer.handle(v, a, archivedList = false) },
                        onClick = { v ->
                            if (selection.isNotEmpty()) {
                                selection = if (v.threadId in selection) selection - v.threadId else selection + v.threadId
                            } else {
                                onOpen(v)
                            }
                        },
                        onLongClick = { v ->
                            selection = if (v.threadId in selection) selection - v.threadId else selection + v.threadId
                        },
                        highlighted = opened,
                        onAvatarClick = { v -> photo = v },
                    )
                }
                lignes(avant)
                if (agentVisible && agent != null) {
                    item(key = agent.threadId) {
                        Column(Modifier.animateItem().revealOnScroll()) {
                            ConversationRow(
                                c = agent,
                                selected = false,
                                onClick = { if (selection.isEmpty()) nav.agent() },
                                onLongClick = {},
                            )
                            ListDivider(inset = true)
                        }
                    }
                }
                lignes(apres)
            }
        }
      }
    }

    photo?.let { v ->
        ContactPhotoViewer(contactId = v.contactId, thumbnail = v.photoUri, title = v.title, onDismiss = { photo = null })
    }

    confirmerSuppression?.let { ids ->
        ConfirmDialog(
            title = stringResource(R.string.common_confirm_delete_title),
            text = stringResource(R.string.common_confirm_delete_text),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                actions.delete(ids)
                selection = emptySet()
            },
            onDismiss = { confirmerSuppression = null },
        )
    }
    dialogueCategorie?.let { v ->
        CategoryDialog(
            current = v.category,
            onPick = { choix ->
                haptics.confirm()
                scope.launch { c.sms.setCategory(v.address, choix) }
                selection = emptySet()
            },
            onDismiss = { dialogueCategorie = null },
        )
    }
    sourdinePour?.let { ids ->
        MuteDialog(
            onPick = { until ->
                actions.mute(ids, until)
                sourdinePour = null
                selection = emptySet()
            },
            onDismiss = { sourdinePour = null },
        )
    }
    aBalayer.Dialogs()
}

/** Archives : conversations mises de côté, que l'on peut ressortir (CDC 6). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchivedScreen() {
    val context = LocalContext.current
    val c = context.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    // Les archives comprennent aussi les conversations Internet seules archivées sur ce téléphone.
    val all by remember { conversationsAvecInternet(c) }.collectAsStateWithLifecycle(null)
    val settings by c.prefs.settings.collectAsStateWithLifecycle(Settings())
    var selection by remember { mutableStateOf(emptySet<Long>()) }
    var confirmerSuppression by remember { mutableStateOf<Set<Long>?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val haptics = rememberHaptics()
    val actions = remember(c, scope, snackbar, haptics) { SelectionActions(c, scope, snackbar, context.resources, haptics) }
    var photo by remember { mutableStateOf<Conversation?>(null) }
    var enSuppression by remember { mutableStateOf(emptySet<Long>()) }
    val archivees = remember(all, enSuppression) { all.orEmpty().filter { it.archived && !it.spam && !it.hidden && it.threadId !in enSuppression } }
    val aBalayer = rememberSwipeHandler(c, scope, snackbar, settings, onHide = { enSuppression = enSuppression + it }, onShow = { enSuppression = enSuppression - it })
    val choisies = archivees.filter { it.threadId in selection }
    BackHandler(selection.isNotEmpty()) { selection = emptySet() }
    // L'agent Finday archivé, en tête des archives ; il se désarchive depuis son menu.
    val messagesAgent by remember { c.agent.visibles }.collectAsStateWithLifecycle(emptyList())
    val agentArchive by c.agent.archivee.collectAsStateWithLifecycle()
    val agentSourdine by c.agent.sourdine.collectAsStateWithLifecycle()
    val agent = remember(messagesAgent, agentArchive, agentSourdine) {
        if (agentArchive) conversationAgent(messagesAgent, archivee = true, sourdine = agentSourdine) else null
    }

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            AnimatedContent(
                targetState = selection.isEmpty(),
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(Mouvement.BREF)) },
                label = "barre",
            ) { normale ->
                if (normale) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
                        title = { Text(stringResource(R.string.msg_archives), modifier = Modifier.semantics { heading() }) },
                        navigationIcon = {
                            IconButton(onClick = { nav.back() }) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.common_back))
                            }
                        },
                    )
                } else {
                    SelectionBar(
                        count = selection.size,
                        allPinned = choisies.isNotEmpty() && choisies.all { it.pinned },
                        allSpam = false,
                        archived = true,
                        canCategorize = false,
                        canBlock = false,
                        onClose = { selection = emptySet() },
                        onPin = {
                            actions.pin(choisies)
                            selection = emptySet()
                        },
                        onArchive = {
                            actions.archive(selection, false)
                            selection = emptySet()
                        },
                        onMarkRead = {
                            actions.markRead(selection)
                            selection = emptySet()
                        },
                        onDelete = {
                            // Le rôle SMS ne sert qu'aux fils SMS : une conversation Internet seule se vide sans lui.
                            if (selection.any { it > 0 } && !Roles.isDefaultSms(context)) {
                                scope.launch { snackbar.showSnackbar(context.getString(R.string.msg_delete_needs_role)) }
                            } else if (settings.confirmDelete) {
                                confirmerSuppression = selection
                            } else {
                                actions.delete(selection)
                                selection = emptySet()
                            }
                        },
                        onBlock = {},
                        onSpam = {},
                        onCategory = {},
                        onSelectAll = { selection = archivees.map { it.threadId }.toSet() },
                    )
                }
            }
        },
    ) { padding ->
      SheetBox(Modifier.padding(padding).padding(bottom = 6.dp).fillMaxSize()) {
        when {
            all == null -> FullScreenLoader()
            archivees.isEmpty() && agent == null -> Box(Modifier.fillMaxSize()) {
                EmptyState(
                    icon = Icons.Outlined.Archive,
                    title = stringResource(R.string.msg_archives_empty_title),
                    text = stringResource(R.string.msg_archives_empty_text),
                )
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp)) {
                if (agent != null) {
                    item(key = agent.threadId) {
                        Column(Modifier.animateItem().revealOnScroll()) {
                            ConversationRow(
                                c = agent,
                                selected = false,
                                onClick = { if (selection.isEmpty()) nav.agent() },
                                onLongClick = {},
                            )
                            ListDivider(inset = true)
                        }
                    }
                }
                conversationItems(
                    list = archivees,
                    selected = selection,
                    leftAction = SwipeAction.of(settings.swipeLeft, SwipeAction.ARCHIVE),
                    rightAction = SwipeAction.of(settings.swipeRight, SwipeAction.NONE),
                    archivedList = true,
                    onSwipe = { v, a -> aBalayer.handle(v, a, archivedList = true) },
                    onClick = { v ->
                        if (selection.isNotEmpty()) {
                            selection = if (v.threadId in selection) selection - v.threadId else selection + v.threadId
                        } else {
                            nav.conversation(v.threadId)
                        }
                    },
                    onLongClick = { v ->
                        selection = if (v.threadId in selection) selection - v.threadId else selection + v.threadId
                    },
                    onAvatarClick = { v -> photo = v },
                )
            }
        }
      }
    }

    photo?.let { v ->
        ContactPhotoViewer(contactId = v.contactId, thumbnail = v.photoUri, title = v.title, onDismiss = { photo = null })
    }

    confirmerSuppression?.let { ids ->
        ConfirmDialog(
            title = stringResource(R.string.common_confirm_delete_title),
            text = stringResource(R.string.common_confirm_delete_text),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                actions.delete(ids)
                selection = emptySet()
            },
            onDismiss = { confirmerSuppression = null },
        )
    }
    aBalayer.Dialogs()
}

/** Puces de catégories et de filtres (CDC 6, 12). */
@Composable
private fun FiltersRow(
    category: Category?,
    filtre: Filtre,
    onCategory: (Category?) -> Unit,
    onFiltre: (Filtre) -> Unit,
) {
    val filtres = listOf(
        Filtre.NON_LUS to R.string.msg_filter_unread,
        Filtre.INCONNUS to R.string.msg_filter_unknown,
        Filtre.SPAM to R.string.msg_filter_spam,
    )
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        item {
            FilterChip(
                selected = category == null && filtre != Filtre.SPAM,
                onClick = { onCategory(null) },
                label = { Text(stringResource(R.string.msg_filter_all)) },
            )
        }
        items(Category.entries) { cat ->
            FilterChip(
                selected = category == cat,
                onClick = { onCategory(if (category == cat) null else cat) },
                label = { Text(categoryLabel(cat)) },
            )
        }
        item { VerticalDivider(Modifier.height(24.dp).padding(horizontal = 4.dp)) }
        items(filtres) { paire ->
            val f = paire.first
            FilterChip(
                selected = filtre == f,
                onClick = { onFiltre(f) },
                label = { Text(stringResource(paire.second)) },
                leadingIcon = if (filtre == f) {
                    { Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) }
                } else {
                    null
                },
            )
        }
    }
}

/** Barre d'actions de la sélection multiple. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(
    count: Int,
    allPinned: Boolean,
    allSpam: Boolean,
    archived: Boolean,
    canSpam: Boolean = true,
    canCategorize: Boolean,
    canBlock: Boolean,
    onClose: () -> Unit,
    onPin: () -> Unit,
    onArchive: () -> Unit,
    onMarkRead: () -> Unit,
    onDelete: () -> Unit,
    onBlock: () -> Unit,
    onSpam: () -> Unit,
    onCategory: () -> Unit,
    onSelectAll: () -> Unit,
    allMuted: Boolean = false,
    onMute: (() -> Unit)? = null,
    onPrivate: (() -> Unit)? = null,
) {
    var menu by remember { mutableStateOf(false) }
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
        navigationIcon = {
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, stringResource(R.string.common_close)) }
        },
        title = { Text(androidx.compose.ui.res.pluralStringResource(R.plurals.common_selected, count, count), modifier = Modifier.semantics { heading() }) },
        actions = {
            IconButton(onClick = onPin) {
                Icon(Icons.Outlined.PushPin, stringResource(if (allPinned) R.string.msg_unpin else R.string.msg_pin))
            }
            IconButton(onClick = onArchive) {
                Icon(
                    if (archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                    stringResource(if (archived) R.string.msg_unarchive else R.string.msg_archive),
                )
            }
            IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, stringResource(R.string.common_delete)) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.common_more)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    // Pictogrammes comme dans le menu de la discussion et la sélection de messages.
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.msg_mark_read)) },
                        leadingIcon = { Icon(Icons.Outlined.MarkChatRead, null) },
                        onClick = {
                            menu = false
                            onMarkRead()
                        },
                    )
                    if (canBlock) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.common_block)) },
                            leadingIcon = { Icon(Icons.Outlined.Block, null) },
                            onClick = {
                                menu = false
                                onBlock()
                            },
                        )
                    }
                    if (!archived && canSpam) {
                        DropdownMenuItem(
                            text = { Text(stringResource(if (allSpam) R.string.msg_not_spam else R.string.msg_report_spam)) },
                            leadingIcon = { Icon(Icons.Outlined.Report, null) },
                            onClick = {
                                menu = false
                                onSpam()
                            },
                        )
                    }
                    if (onMute != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(if (allMuted) R.string.msg_unmute else R.string.msg_mute)) },
                            leadingIcon = { Icon(if (allMuted) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff, null) },
                            onClick = {
                                menu = false
                                onMute()
                            },
                        )
                    }
                    if (onPrivate != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.msg_make_private)) },
                            leadingIcon = { Icon(Icons.Outlined.Lock, null) },
                            onClick = {
                                menu = false
                                onPrivate()
                            },
                        )
                    }
                    if (canCategorize) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.msg_change_category)) },
                            leadingIcon = { Icon(Icons.Outlined.Category, null) },
                            onClick = {
                                menu = false
                                onCategory()
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.common_select_all)) },
                        leadingIcon = { Icon(Icons.Outlined.SelectAll, null) },
                        onClick = {
                            menu = false
                            onSelectAll()
                        },
                    )
                }
            }
        },
    )
}

/** Actions de sélection, communes à la liste et aux archives. */
internal class SelectionActions(
    private val c: AppContainer,
    private val scope: CoroutineScope,
    private val snackbar: SnackbarHostState,
    private val res: Resources,
    private val haptics: Haptics,
) {
    fun pin(list: List<Conversation>) {
        haptics.confirm()
        val epingler = !list.all { it.pinned }
        scope.launch { epinglerTout(c, list.map { it.threadId }, epingler) }
    }

    /** Archivage annulable depuis la barre d'information. */
    fun archive(ids: Set<Long>, archive: Boolean) {
        haptics.confirm()
        scope.launch {
            archiverTout(c, ids, archive)
            val texte = res.getQuantityString(
                if (archive) R.plurals.msg_archived_count else R.plurals.msg_unarchived_count,
                ids.size,
                ids.size,
            )
            val r = snackbar.showSnackbar(texte, actionLabel = res.getString(R.string.msg_undo), duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) archiverTout(c, ids, !archive)
        }
    }

    fun markRead(ids: Set<Long>) {
        haptics.confirm()
        scope.launch {
            // La part Internet d'abord : elle ne dépend pas du rôle SMS.
            lireInternet(c, ids)
            val fils = ids.filter { it > 0 }
            // Même règle que le balayage « Lu » : sans le rôle SMS, on le dit au lieu de ne rien faire.
            if (fils.isNotEmpty() && !c.sms.isDefault()) {
                snackbar.showSnackbar(res.getString(R.string.msg_read_needs_role))
                return@launch
            }
            fils.forEach {
                c.sms.markRead(it)
                c.messageNotifier.cancel(it)
            }
        }
    }

    fun delete(ids: Set<Long>) {
        haptics.reject()
        scope.launch {
            supprimerFils(c, ids)
            ids.forEach { c.messageNotifier.cancel(it) }
            snackbar.showSnackbar(res.getQuantityString(R.plurals.msg_deleted_count, ids.size, ids.size))
        }
    }

    fun block(list: List<Conversation>) {
        haptics.reject()
        scope.launch {
            val numeros = list.filter { !it.isGroup && it.address.isNotBlank() && !PhoneNumbers.isInternal(it.address) }
            numeros.forEach { c.blocks.block(it.address) }
            c.sms.setSpam(numeros.map { it.threadId }, true)
            snackbar.showSnackbar(res.getString(R.string.msg_blocked_done))
        }
    }

    fun mute(ids: Set<Long>, until: Long) {
        haptics.confirm()
        scope.launch {
            c.sms.setMuted(ids.filter { it > 0 }, until)
            couperTout(c, ids, until)
            snackbar.showSnackbar(res.getString(if (until == 0L) R.string.msg_unmuted_done else R.string.msg_muted_done))
        }
    }

    fun hide(ids: Set<Long>, hidden: Boolean) {
        haptics.confirm()
        scope.launch {
            c.sms.setHidden(ids.filter { it > 0 }, hidden)
            ids.forEach { c.messageNotifier.cancel(it) }
            snackbar.showSnackbar(res.getString(if (hidden) R.string.msg_made_private else R.string.msg_made_public))
        }
    }

    fun spam(ids: Set<Long>, spam: Boolean) {
        if (spam) haptics.reject() else haptics.confirm()
        scope.launch {
            c.sms.setSpam(ids.filter { it > 0 }, spam)
            snackbar.showSnackbar(res.getString(if (spam) R.string.msg_spam_done else R.string.msg_not_spam_done))
        }
    }
}
