package com.finday.app.ui.contacts

import com.finday.app.core.util.Operators
import com.finday.app.data.birthdays.BirthDate
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.ui.platform.LocalConfiguration
import com.finday.app.ui.qr.QrDialog
import androidx.compose.foundation.shape.CircleShape
import com.finday.app.core.ui.PhotoViewer
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.ui.rememberHaptics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.WifiCalling
import com.finday.app.unichat.EtatCompte
import com.finday.app.unichat.Invitation
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.CallMade
import androidx.compose.material.icons.rounded.CallMissed
import androidx.compose.material.icons.rounded.CallReceived
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.finday.app.core.ui.pulsation
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.system.Perms
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Actions
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FullScreenLoader
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.PermissionRequest
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.rememberCallLauncher
import com.finday.app.core.ui.rememberPermissionState
import com.finday.app.core.util.Dates
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.core.appel.PhotosAppel
import com.finday.app.data.calls.CallEntry
import com.finday.app.data.calls.CallType
import com.finday.app.data.contacts.ContactDetail
import com.finday.app.data.contacts.ContactGroup
import com.finday.app.data.sms.Box
import com.finday.app.data.sms.Message
import com.finday.app.ui.navigation.LocalNavigator
import kotlinx.coroutines.launch

/** Événement de la chronologie commune d'un contact (CDC 11). */
private sealed interface HistoryEvent {
    val date: Long
    val key: String
}

private data class CallEvent(val call: CallEntry) : HistoryEvent {
    override val date: Long get() = call.date
    override val key: String get() = "c${call.id}"
}

private data class SmsEvent(val message: Message) : HistoryEvent {
    override val date: Long get() = message.date
    override val key: String get() = (if (message.isMms) "m" else "s") + message.id
}

private enum class HistoryFilter(val label: Int) {
    ALL(R.string.contact_filter_all),
    CALLS(R.string.contact_filter_calls),
    MISSED(R.string.contact_filter_missed),
    SMS_IN(R.string.contact_filter_sms_in),
    SMS_OUT(R.string.contact_filter_sms_out);

    fun accepts(e: HistoryEvent): Boolean = when (this) {
        ALL -> true
        CALLS -> e is CallEvent
        MISSED -> e is CallEvent && e.call.type == CallType.MISSED
        SMS_IN -> e is SmsEvent && e.message.box == Box.RECEIVED
        SMS_OUT -> e is SmsEvent && e.message.box != Box.RECEIVED
    }
}

/** Ce que l'utilisateur veut faire d'un numéro quand le contact en a plusieurs. */
private enum class NumberAction { CALL, MESSAGE }

private const val APERCU_HISTORIQUE = 30

@Composable
fun ContactDetailScreen(id: Long) {
    val nav = LocalNavigator.current
    ContactDetailContent(id = id, embedded = false, onGone = { nav.back() })
}

/**
 * Contenu de la fiche. [embedded] : affichée dans la colonne de droite sur
 * grand écran (CDC 14.2), sans bouton retour ; [onGone] est appelé quand le
 * contact vient d'être supprimé.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun ContactDetailContent(id: Long, embedded: Boolean, onGone: () -> Unit) {
    val context = LocalContext.current
    val container = context.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val appeler = rememberCallLauncher()
    val lecture = rememberPermissionState(Perms.CONTACTS_READ)
    val ecriture = rememberPermissionState(Perms.CONTACTS)
    val settings by container.prefs.settings.collectAsStateWithLifecycle(Settings())
    val etatInternet by container.internet.etat.collectAsStateWithLifecycle()
    val joignables by container.internet.contactsInternet.collectAsStateWithLifecycle()
    val internetAutorisee by container.internet.messagerieAutorisee.collectAsStateWithLifecycle()
    val appelInternet = com.finday.app.appels.rememberAppelInternet()

    var detail by remember { mutableStateOf<ContactDetail?>(null) }
    var charge by remember { mutableStateOf(false) }
    var historique by remember { mutableStateOf<List<HistoryEvent>>(emptyList()) }
    var filtre by remember { mutableStateOf(HistoryFilter.ALL) }
    var toutAfficher by remember { mutableStateOf(false) }
    var rafraichir by remember { mutableIntStateOf(0) }
    var choixNumero by remember { mutableStateOf<NumberAction?>(null) }
    var confirmerSuppression by remember { mutableStateOf(false) }
    var confirmerBlocage by remember { mutableStateOf(false) }
    var groupes by remember { mutableStateOf<List<ContactGroup>>(emptyList()) }
    val haptics = rememberHaptics()
    var photoOuverte by remember { mutableStateOf(false) }
    var qrOuvert by remember { mutableStateOf(false) }

    // Relu à chaque retour sur l'écran : le contact a pu être modifié ou
    // supprimé ailleurs, et on n'affiche jamais une donnée disparue (CDC 11).
    LifecycleResumeEffect(Unit) {
        rafraichir++
        onPauseOrDispose { }
    }
    LaunchedEffect(id, rafraichir, lecture.granted) {
        if (!lecture.granted) return@LaunchedEffect
        val d = container.contacts.detail(id)
        detail = d
        charge = true
        if (d != null) {
            val numeros = d.phones.map { it.number }
            val appels = container.calls.forNumbers(numeros)
            val messages = container.sms.forNumbers(numeros)
            historique = (appels.map { CallEvent(it) } + messages.map { SmsEvent(it) }).sortedByDescending { it.date }
            groupes = container.contacts.groupsOf(id)
        } else {
            historique = emptyList()
        }
    }

    val listState = rememberLazyListState()
    val titreVisible by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }

    Scaffold(
        // Intégrée sous la barre d'onglets, la fiche n'a pas à réserver la place de la barre système.
        contentWindowInsets = if (embedded) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Crossfade(targetState = titreVisible, animationSpec = tween(180), label = "titre") { visible ->
                        if (visible) Text(detail?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { if (!embedded) BackIcon { nav.back() } },
                actions = {
                    if (detail != null) {
                        IconButton(onClick = { nav.editContact(id) }) {
                            Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.contact_action_edit))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        val d = detail
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                !lecture.granted -> PermissionRequest(
                    icon = Icons.Rounded.Phone,
                    title = stringResource(R.string.perm_contacts_title),
                    text = stringResource(R.string.perm_contacts_text),
                    state = lecture,
                )
                !charge -> FullScreenLoader()
                d == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Rounded.Person,
                        title = stringResource(R.string.contact_not_found),
                        text = stringResource(R.string.contact_not_found_text),
                    ) {
                        if (!embedded) Button(onClick = { nav.back() }) { Text(stringResource(R.string.common_back)) }
                    }
                }
                else -> {
                    val filtres = historique.filter { filtre.accepts(it) }
                    val visibles = if (toutAfficher) filtres else filtres.take(APERCU_HISTORIQUE)
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(bottom = 32.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        item(key = "entete") { Header(d, onPhoto = { photoOuverte = true }) }
                        item(key = "actions") {
                            Column {
                                QuickActions(
                                    detail = d,
                                    onCall = {
                                        when {
                                            d.phones.size == 1 -> appeler(d.phones.first().number)
                                            d.phones.any { it.isPrimary } -> appeler(d.phones.first { it.isPrimary }.number)
                                            else -> choixNumero = NumberAction.CALL
                                        }
                                    },
                                    onMessage = {
                                        when {
                                            d.phones.size == 1 -> nav.conversationWith(d.phones.first().number)
                                            d.phones.any { it.isPrimary } -> nav.conversationWith(d.phones.first { it.isPrimary }.number)
                                            else -> choixNumero = NumberAction.MESSAGE
                                        }
                                    },
                                    onFavorite = {
                                        if (!ecriture.granted) {
                                            ecriture.request()
                                        } else {
                                            haptics.confirm()
                                            val nouveau = !d.starred
                                            // Mise à jour immédiate de l'icône, confirmée au prochain rechargement.
                                            detail = d.copy(starred = nouveau)
                                            scope.launch { container.contacts.setStarred(id, nouveau) }
                                        }
                                    },
                                    onShare = { shareContacts(context, listOf(d.lookupKey).filter { it.isNotEmpty() }) },
                                    onEdit = { nav.editContact(id) },
                                    onQr = { qrOuvert = true },
                                )
                                ListDivider()
                            }
                        }
                        if (d.phones.isNotEmpty()) {
                            item(key = "numeros") {
                                Column {
                                    SectionHeader(stringResource(R.string.contact_numbers))
                                    d.phones.forEach { p ->
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .combinedClickable(
                                                    onClick = { appeler(p.number) },
                                                    onLongClick = { Actions.copy(context, p.number) },
                                                )
                                                .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Rounded.Phone, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Spacer(Modifier.width(20.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(PhoneNumbers.pretty(p.number), style = MaterialTheme.typography.bodyLarge)
                                                // Opérateur d'après le préfixe : utile pour savoir si l'appel
                                                // ou le SMS sera « entre opérateurs ».
                                                val operateur = Operators.of(p.number)?.label
                                                Text(
                                                    listOfNotNull(container.contacts.typeLabel(p.type, p.label), operateur).joinToString(" · "),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            IconButton(onClick = { nav.conversationWith(p.number) }) {
                                                Icon(
                                                    Icons.Rounded.Sms,
                                                    contentDescription = stringResource(R.string.contact_send_message),
                                                    tint = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        // Messagerie Internet connectée, mais aucun de ses numéros n'est joignable par Internet : invitation par la feuille de partage.
                        // Contact joignable : bloc « Sur Finday » avec message et appel Internet à la place de l'invitation.
                        val numeroFinday = if (etatInternet is EtatCompte.Connecte && joignables.isNotEmpty()) {
                            d.phones.firstOrNull { container.internet.contactPour(it.number) != null }?.number
                        } else {
                            null
                        }
                        val compteFinday = container.internet.contactPour(numeroFinday)
                        if (numeroFinday != null && compteFinday != null) {
                            item(key = "sur_finday") {
                                Column(Modifier.animateItem()) {
                                    SectionHeader(stringResource(R.string.joignables_section))
                                    InfoRow(
                                        icon = Icons.Rounded.ChatBubbleOutline,
                                        primary = stringResource(R.string.joignables_detail_message),
                                        secondary = stringResource(R.string.joignables_detail_hint),
                                        onClick = { nav.conversationWith(numeroFinday) },
                                        onLongClick = null,
                                    )
                                    // Pas d'appel Internet quand l'administration a suspendu la messagerie Internet.
                                    if (internetAutorisee) {
                                        InfoRow(
                                            icon = Icons.Rounded.WifiCalling,
                                            primary = stringResource(R.string.appel_bouton),
                                            secondary = null,
                                            onClick = { appelInternet(compteFinday.utilisateurId, d.name) },
                                            onLongClick = null,
                                        )
                                    }
                                }
                            }
                        } else if (etatInternet is EtatCompte.Connecte && d.phones.any { PhoneNumbers.isDialable(it.number) } &&
                            d.phones.none { joignables.isNotEmpty() && container.internet.contactPour(it.number) != null }
                        ) {
                            item(key = "inviter") {
                                InfoRow(
                                    icon = Icons.Rounded.PersonAdd,
                                    primary = stringResource(R.string.internet_inviter),
                                    secondary = stringResource(R.string.internet_inviter_aide),
                                    onClick = { Invitation.partager(context) },
                                    onLongClick = null,
                                )
                            }
                        }
                        if (d.emails.isNotEmpty()) {
                            item(key = "emails") {
                                Column {
                                    SectionHeader(stringResource(R.string.contact_emails))
                                    d.emails.forEach { e ->
                                        InfoRow(
                                            icon = Icons.Rounded.Email,
                                            primary = e.value,
                                            secondary = container.contacts.emailTypeLabel(e.type, e.label),
                                            onClick = { Actions.email(context, e.value) },
                                            onLongClick = { Actions.copy(context, e.value) },
                                        )
                                    }
                                }
                            }
                        }
                        if (d.addresses.isNotEmpty()) {
                            item(key = "adresses") {
                                Column {
                                    SectionHeader(stringResource(R.string.contact_addresses))
                                    d.addresses.forEach { a ->
                                        InfoRow(
                                            icon = Icons.Rounded.LocationOn,
                                            primary = a.value,
                                            secondary = container.contacts.addressTypeLabel(a.type, a.label),
                                            onClick = { Actions.openUrl(context, "geo:0,0?q=" + Uri.encode(a.value)) },
                                            onLongClick = { Actions.copy(context, a.value) },
                                        )
                                    }
                                }
                            }
                        }
                        val naissance = d.birthday?.let { BirthDate.parse(it) }
                        if (naissance != null) {
                            item(key = "anniversaire") {
                                val locale = LocalConfiguration.current.locales[0]
                                val aujourdhui = java.time.LocalDate.now()
                                val jours = naissance.daysUntil(aujourdhui)
                                val age = naissance.ageAtNext(aujourdhui)
                                val quand = birthdayWhen(jours)
                                Column {
                                    SectionHeader(stringResource(R.string.contact_birthday))
                                    InfoRow(
                                        icon = Icons.Rounded.Cake,
                                        primary = formatBirthday(naissance, locale),
                                        secondary = if (age != null) stringResource(R.string.contact_birthday_when_age, quand, age) else quand,
                                        onClick = null,
                                        onLongClick = null,
                                    )
                                }
                            }
                        }
                        val note = d.note
                        if (note != null) {
                            item(key = "note") {
                                Column {
                                    SectionHeader(stringResource(R.string.contact_note))
                                    InfoRow(
                                        icon = Icons.Rounded.Notes,
                                        primary = note,
                                        secondary = null,
                                        onClick = null,
                                        onLongClick = { Actions.copy(context, note) },
                                    )
                                }
                            }
                        }
                        if (groupes.isNotEmpty()) {
                            item(key = "groupes") {
                                Column {
                                    SectionHeader(stringResource(R.string.contact_groups))
                                    InfoRow(
                                        icon = Icons.Rounded.Groups,
                                        primary = groupes.joinToString(", ") { it.title },
                                        secondary = null,
                                        onClick = null,
                                        onLongClick = null,
                                    )
                                }
                            }
                        }
                        // Photo en plein écran quand ce contact appelle : réglage propre à son numéro principal.
                        val clePhotoAppel = PhotosAppel.cleTelephone(d.phones.let { p -> (p.firstOrNull { it.isPrimary } ?: p.firstOrNull())?.number })
                        if (clePhotoAppel != null) {
                            item(key = "photo_appel") {
                                InfoRow(
                                    icon = Icons.Rounded.Wallpaper,
                                    primary = stringResource(R.string.photo_appel_contact),
                                    secondary = stringResource(R.string.photo_appel_contact_texte),
                                    onClick = { nav.photoAppel(clePhotoAppel, d.name) },
                                    onLongClick = null,
                                )
                            }
                        }
                        item(key = "origine") {
                            Column {
                                SectionHeader(stringResource(R.string.contact_accounts))
                                // La synchronisation des comptes reste contrôlée par Android (CDC 16).
                                InfoRow(
                                    icon = Icons.Rounded.Sync,
                                    primary = if (d.accounts.isEmpty()) {
                                        stringResource(R.string.contact_device_only)
                                    } else {
                                        stringResource(R.string.contact_synced_with, d.accounts.joinToString(", "))
                                    },
                                    secondary = null,
                                    onClick = null,
                                    onLongClick = null,
                                )
                            }
                        }

                        item(key = "historique") {
                            Column {
                                Spacer(Modifier.height(8.dp))
                                ListDivider()
                                SectionHeader(stringResource(R.string.contact_history))
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    HistoryFilter.entries.forEach { f ->
                                        FilterChip(
                                            selected = filtre == f,
                                            onClick = {
                                                haptics.tap()
                                                filtre = f
                                                toutAfficher = false
                                            },
                                            label = { Text(stringResource(f.label)) },
                                        )
                                    }
                                }
                                if (filtres.isEmpty()) {
                                    Text(
                                        stringResource(R.string.contact_history_empty),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                                    )
                                }
                            }
                        }
                        items(visibles, key = { it.key }) { e ->
                            HistoryRow(
                                event = e,
                                onClick = {
                                    when (e) {
                                        is SmsEvent -> if (e.message.threadId > 0) nav.conversation(e.message.threadId)
                                        is CallEvent -> nav.callDetails(e.call.number)
                                    }
                                },
                                modifier = Modifier.animateItem().revealOnScroll(),
                            )
                        }
                        if (!toutAfficher && filtres.size > APERCU_HISTORIQUE) {
                            item(key = "plus") {
                                TextButton(
                                    onClick = { toutAfficher = true },
                                    modifier = Modifier.padding(start = 8.dp),
                                ) { Text(stringResource(R.string.contact_history_more, filtres.size)) }
                            }
                        }

                        item(key = "fin") {
                            Column(Modifier.animateContentSize()) {
                                Spacer(Modifier.height(16.dp))
                                ListDivider()
                                DangerRow(
                                    icon = Icons.Rounded.Block,
                                    text = stringResource(R.string.contact_block),
                                    enabled = d.phones.any { PhoneNumbers.isDialable(it.number) },
                                    onClick = { confirmerBlocage = true },
                                )
                                DangerRow(
                                    icon = Icons.Rounded.Delete,
                                    text = stringResource(R.string.contact_delete),
                                    enabled = true,
                                    onClick = {
                                        if (!ecriture.granted) {
                                            ecriture.request()
                                        } else if (settings.confirmDelete) {
                                            confirmerSuppression = true
                                        } else {
                                            haptics.reject()
                                            scope.launch {
                                                container.contacts.delete(listOf(id))
                                                onGone()
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val d = detail
    val action = choixNumero
    if (d != null && action != null) {
        AlertDialog(
            onDismissRequest = { choixNumero = null },
            title = { Text(stringResource(R.string.contact_choose_number), modifier = Modifier.semantics { heading() }) },
            text = {
                Column {
                    d.phones.forEach { p ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    choixNumero = null
                                    if (action == NumberAction.CALL) appeler(p.number) else nav.conversationWith(p.number)
                                }
                                .padding(vertical = 12.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (action == NumberAction.CALL) Icons.Rounded.Call else Icons.Rounded.Sms,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(16.dp))
                            Column {
                                Text(PhoneNumbers.pretty(p.number), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    container.contacts.typeLabel(p.type, p.label),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choixNumero = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    if (confirmerSuppression) {
        ConfirmDialog(
            title = stringResource(R.string.common_confirm_delete_title),
            text = stringResource(R.string.common_confirm_delete_text),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                haptics.reject()
                scope.launch {
                    container.contacts.delete(listOf(id))
                    onGone()
                }
            },
            onDismiss = { confirmerSuppression = false },
        )
    }

    if (confirmerBlocage && d != null) {
        ConfirmDialog(
            title = stringResource(R.string.contact_block),
            text = d.phones.joinToString("\n") { PhoneNumbers.pretty(it.number) },
            confirmLabel = stringResource(R.string.common_block),
            onConfirm = {
                haptics.reject()
                scope.launch {
                    d.phones.filter { PhoneNumbers.isDialable(it.number) }.forEach { container.blocks.block(it.number) }
                    snackbar.showSnackbar(context.getString(R.string.contact_blocked_done))
                }
            },
            onDismiss = { confirmerBlocage = false },
        )
    }

    // Grande photo du contact, ouverte d'un toucher sur l'en-tête.
    if (photoOuverte) {
        val dd = detail
        if (dd?.photoUri != null) {
            PhotoViewer(model = dd.photoUri, title = dd.name, onDismiss = { photoOuverte = false })
        }
    }
    val fiche = detail
    if (qrOuvert && fiche != null) {
        QrDialog(detail = fiche, onDismiss = { qrOuvert = false })
    }
}

@Composable
private fun Header(d: ContactDetail, onPhoto: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(
            name = d.name,
            key = d.phones.firstOrNull()?.number?.let { PhoneNumbers.key(it) }?.takeIf { it.isNotEmpty() } ?: d.name,
            photoUri = d.photoUri,
            size = 104.dp,
            modifier = if (d.photoUri != null) {
                Modifier.clip(CircleShape).clickable(onClickLabel = stringResource(R.string.contact_view_photo), onClick = onPhoto)
            } else {
                Modifier
            },
        )
        Spacer(Modifier.height(16.dp))
        Text(
            d.name,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        val sousTitre = listOfNotNull(d.jobTitle, d.organization).joinToString(" · ")
        if (sousTitre.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                sousTitre,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** Rangée d'actions rapides de la fiche (CDC 11) : icônes nues avec libellé. */
@Composable
private fun QuickActions(
    detail: ContactDetail,
    onCall: () -> Unit,
    onMessage: () -> Unit,
    onFavorite: () -> Unit,
    onShare: () -> Unit,
    onEdit: () -> Unit,
    onQr: () -> Unit,
) {
    val aDesNumeros = detail.phones.isNotEmpty()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        ActionItem(Icons.Rounded.Call, stringResource(R.string.common_call), aDesNumeros, onCall)
        ActionItem(Icons.Rounded.Sms, stringResource(R.string.common_message), aDesNumeros, onMessage)
        Column(
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onFavorite)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Fondu entre étoile vide et pleine ; l'étoile enfle un instant quand on la coche.
            Crossfade(targetState = detail.starred, animationSpec = tween(200), label = "favori", modifier = Modifier.pulsation(detail.starred)) { favori ->
                Icon(
                    if (favori) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.contact_action_favorite), style = MaterialTheme.typography.labelMedium)
        }
        ActionItem(Icons.Rounded.Share, stringResource(R.string.common_share), detail.lookupKey.isNotEmpty(), onShare)
        ActionItem(Icons.Rounded.QrCode2, stringResource(R.string.contact_qr), aDesNumeros || detail.emails.isNotEmpty(), onQr)
        ActionItem(Icons.Rounded.Edit, stringResource(R.string.contact_action_edit), true, onEdit)
    }
}

@Composable
private fun ActionItem(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    val teinte = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = { haptics.tap(); onClick() })
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = teinte)
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InfoRow(
    icon: ImageVector,
    primary: String,
    secondary: String?,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null || onLongClick != null) {
                    Modifier.combinedClickable(onClick = { onClick?.invoke() }, onLongClick = onLongClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Text(primary, style = MaterialTheme.typography.bodyLarge)
            if (secondary != null) {
                Text(secondary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DangerRow(icon: ImageVector, text: String, enabled: Boolean, onClick: () -> Unit) {
    val couleur = if (enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = couleur)
        Spacer(Modifier.width(20.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = couleur)
    }
}

/** Libellé de date d'un événement : l'heure seule aujourd'hui, sinon le jour et l'heure. */
private fun quand(ms: Long, hier: String): String {
    val maintenant = System.currentTimeMillis()
    return if (Dates.sameDay(ms, maintenant)) Dates.time(ms) else "${Dates.short(ms, maintenant, yesterday = hier)}, ${Dates.time(ms)}"
}

/** Présentation d'une ligne d'historique. */
private data class Apparence(val icon: ImageVector, val tint: Color, val title: String, val detail: String?, val alert: Boolean)

@Composable
private fun HistoryRow(event: HistoryEvent, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val couleurs = FindayTheme.colors
    val neutre = MaterialTheme.colorScheme.onSurfaceVariant
    val a: Apparence = when (event) {
        is CallEvent -> {
            val c = event.call
            val alerte = c.type == CallType.MISSED || c.type == CallType.REJECTED || c.type == CallType.BLOCKED
            val icone = when (c.type) {
                CallType.INCOMING -> Icons.Rounded.CallReceived
                CallType.OUTGOING -> Icons.Rounded.CallMade
                CallType.MISSED -> Icons.Rounded.CallMissed
                CallType.REJECTED -> Icons.Rounded.CallEnd
                CallType.BLOCKED -> Icons.Rounded.Block
                CallType.VOICEMAIL -> Icons.Rounded.Voicemail
                CallType.OTHER -> Icons.Rounded.Call
            }
            val libelle = when (c.type) {
                CallType.INCOMING, CallType.OTHER -> R.string.contact_call_incoming
                CallType.OUTGOING -> R.string.contact_call_outgoing
                CallType.MISSED -> R.string.contact_call_missed
                CallType.REJECTED -> R.string.contact_call_rejected
                CallType.BLOCKED -> R.string.contact_call_blocked
                CallType.VOICEMAIL -> R.string.contact_call_voicemail
            }
            val duree = if (c.durationSeconds > 0) Dates.duration(c.durationSeconds) else null
            Apparence(
                icon = icone,
                tint = if (alerte) couleurs.missed else neutre,
                title = stringResource(libelle),
                detail = listOfNotNull(PhoneNumbers.pretty(c.number), duree).joinToString(" · "),
                alert = alerte,
            )
        }
        is SmsEvent -> {
            val m = event.message
            val recu = m.box == Box.RECEIVED
            val echec = m.box == Box.FAILED
            Apparence(
                // Trait pour un SMS reçu, plein pour un SMS envoyé : la différence de jeu est voulue.
                icon = if (recu) Icons.Outlined.Sms else Icons.Rounded.Sms,
                tint = if (echec) couleurs.missed else neutre,
                title = stringResource(if (recu) R.string.contact_sms_received else R.string.contact_sms_sent),
                detail = m.body.replace('\n', ' ').takeIf { it.isNotBlank() },
                alert = echec,
            )
        }
    }
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(a.icon, contentDescription = null, tint = a.tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    a.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (a.alert) couleurs.missed else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    quand(event.date, stringResource(R.string.common_yesterday)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val detail = a.detail
            if (detail != null) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
