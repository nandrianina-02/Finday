package com.finday.app.ui.search

import com.finday.app.ui.contacts.avatarKey
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.ui.rememberHaptics
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.db.SearchEntry
import com.finday.app.core.prefs.Settings
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.AvatarKind
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.rememberCallLauncher
import com.finday.app.core.util.Dates
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.calls.CallEntry
import com.finday.app.data.calls.CallType
import com.finday.app.data.contacts.Contact
import com.finday.app.data.sms.Conversation
import com.finday.app.data.sms.Message
import com.finday.app.ui.messages.rechercherMessagesInternet
import com.finday.app.ui.messages.rememberApercuConversation
import com.finday.app.ui.navigation.LocalNavigator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Results(
    val query: String,
    val contacts: List<Contact> = emptyList(),
    val conversations: List<Conversation> = emptyList(),
    val messages: List<Message> = emptyList(),
    /** Titre de la discussion des messages Internet trouvés, par clé de message : leur adresse n'est pas toujours un numéro. */
    val titres: Map<String, String> = emptyMap(),
    val calls: List<CallEntry> = emptyList(),
) {
    val isEmpty get() = contacts.isEmpty() && conversations.isEmpty() && messages.isEmpty() && calls.isEmpty()
}

/** Saisie qui ressemble à un numéro : on propose d'appeler ou d'écrire directement. */
private fun looksLikeNumber(q: String): Boolean {
    val t = q.trim()
    return t.length >= 3 && t.count { it.isDigit() } >= 3 && t.all { it.isDigit() || it in "+ *#()-." }
}

/**
 * Recherche globale (CDC 12) : contacts, conversations, texte des SMS et
 * journal d'appels, avec un accès direct à l'action voulue.
 */
@OptIn(FlowPreview::class, ExperimentalFoundationApi::class)
@Composable
fun SearchScreen() {
    val context = LocalContext.current
    val container = context.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val appeler = rememberCallLauncher()
    val clavier = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val s by container.prefs.settings.collectAsStateWithLifecycle(Settings())
    val historique by remember { container.db.searchHistory().observeRecent() }.collectAsStateWithLifecycle(emptyList())
    // S'abonner garde la liste des conversations à jour pendant la recherche.
    val conversations by container.sms.conversations.collectAsStateWithLifecycle()

    var saisie by rememberSaveable { mutableStateOf("") }
    var resultats by remember { mutableStateOf<Results?>(null) }
    var enCours by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    LaunchedEffect(Unit) {
        snapshotFlow { saisie.trim() }
            .debounce(200)
            .distinctUntilChanged()
            .collectLatest { q ->
                if (q.isEmpty()) {
                    resultats = null
                    return@collectLatest
                }
                enCours = true
                val chiffres = q.filter { it.isDigit() }
                val contacts = runCatching { container.contacts.search(q) }.getOrDefault(emptyList()).take(20)
                val toutes = (container.sms.conversations.value ?: conversations).orEmpty()
                // Les conversations privées ne sortent jamais dans la recherche globale.
                val privees = toutes.filter { it.hidden }.map { it.threadId }.toSet()
                val convs = toutes.filter { c ->
                    !c.hidden && c.title.contains(q, ignoreCase = true) ||
                        !c.hidden &&
                        (chiffres.length >= 3 && c.addresses.any { it.filter(Char::isDigit).contains(chiffres) })
                }.take(10)
                val messagesSms = runCatching { container.sms.search(q, 40) }.getOrDefault(emptyList()).filter { it.threadId !in privees }
                // Messages Internet : base du téléphone, comme les SMS. Une discussion privée (SMS) garde aussi sa part Internet hors des résultats.
                val adressesPrivees = toutes.filter { it.hidden }.flatMap { it.addresses }.map { PhoneNumbers.key(it) }.toSet()
                val trouvesInternet = runCatching { rechercherMessagesInternet(container, q, 40) }.getOrDefault(emptyList())
                    .filter { PhoneNumbers.isInternal(it.message.address) || PhoneNumbers.key(it.message.address) !in adressesPrivees }
                val messages = (messagesSms + trouvesInternet.map { it.message }).sortedByDescending { it.date }.take(40)
                val titres = trouvesInternet.associate { it.message.key to it.titre }
                val appels = withContext(Dispatchers.IO) {
                    container.calls.query(300).orEmpty()
                        .filter { e ->
                            (chiffres.length >= 3 && e.number.filter(Char::isDigit).contains(chiffres)) ||
                                (e.name?.contains(q, ignoreCase = true) == true)
                        }
                        .distinctBy { PhoneNumbers.key(it.number) }
                        .take(8)
                }
                resultats = Results(q, contacts, convs, messages, titres, appels)
                enCours = false
            }
    }

    // Une recherche n'entre dans l'historique que lorsqu'elle a servi (CDC 12).
    fun retenir() {
        val q = saisie.trim()
        if (q.isEmpty() || !s.searchHistory) return
        scope.launch { container.db.searchHistory().upsert(SearchEntry(q, System.currentTimeMillis())) }
    }

    val haptics = rememberHaptics()

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        topBar = {
            Surface(color = FindayTheme.colors.frame) {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { nav.back() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                    TextField(
                        value = saisie,
                        onValueChange = { saisie = it },
                        placeholder = { Text(stringResource(R.string.common_search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { clavier?.hide(); retenir() }),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                        modifier = Modifier.weight(1f).focusRequester(focus),
                    )
                    if (saisie.isNotEmpty()) {
                        IconButton(onClick = { saisie = ""; runCatching { focus.requestFocus() } }) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_clear))
                        }
                    }
                }
            }
        },
    ) { p ->
        val r = resultats
        // Résultats sur une feuille arrondie en haut et en bas, posée sur le cadre.
        SheetBox(
            Modifier
                .fillMaxSize()
                .padding(top = p.calculateTopPadding(), bottom = p.calculateBottomPadding() + 6.dp)
                .imePadding(),
        ) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        ) {
            if (saisie.isBlank()) {
                if (s.searchHistory && historique.isNotEmpty()) {
                    item(key = "hist-titre") {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.search_recent),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                haptics.reject()
                                scope.launch { container.db.searchHistory().clear() }
                            }) {
                                Text(stringResource(R.string.search_clear_history))
                            }
                        }
                    }
                    historique.forEach { h ->
                        item(key = "hist-${h.query}") {
                            Row(
                                Modifier
                                    .animateItem()
                                    .revealOnScroll()
                                    .fillMaxWidth()
                                    .clickable {
                                        haptics.tap()
                                        saisie = h.query
                                    }
                                    .padding(start = 20.dp, end = 4.dp)
                                    .heightIn(min = 52.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(20.dp))
                                Text(h.query, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                IconButton(onClick = {
                                    haptics.reject()
                                    scope.launch { container.db.searchHistory().delete(h.query) }
                                }) {
                                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.search_remove), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                } else {
                    item(key = "invite") {
                        EmptyState(
                            icon = Icons.Outlined.ChatBubbleOutline,
                            title = stringResource(R.string.search_hint_title),
                            text = stringResource(R.string.search_hint_text),
                        )
                    }
                }
                return@LazyColumn
            }

            val q = saisie.trim()
            if (looksLikeNumber(q)) {
                item(key = "direct-appel") {
                    ActionRow(Icons.Outlined.Call, stringResource(R.string.search_call_number, q)) {
                        retenir()
                        appeler(PhoneNumbers.sanitizeDialString(q))
                    }
                }
                item(key = "direct-sms") {
                    ActionRow(Icons.Outlined.ChatBubbleOutline, stringResource(R.string.search_sms_number, q)) {
                        retenir()
                        nav.conversationWith(PhoneNumbers.sanitizeDialString(q))
                    }
                }
            }

            when {
                r == null || (enCours && r.query != q) -> item(key = "chargement") {
                    Row(Modifier.fillMaxWidth().padding(32.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                        FindayLoader(size = 32.dp)
                    }
                }
                r.isEmpty -> item(key = "vide") {
                    EmptyState(
                        icon = Icons.Rounded.SearchOff,
                        title = stringResource(R.string.search_no_result),
                        text = stringResource(R.string.search_no_result_text, q),
                    )
                }
                else -> results(r, onContact = { c -> retenir(); nav.contact(c.id) }, onCallContact = { n -> retenir(); appeler(n) },
                    onConversation = { c -> retenir(); nav.conversation(c.threadId) },
                    onMessage = { m ->
                        retenir()
                        // La discussion s'ouvre sur le message trouvé, le mot cherché surligné.
                        if (m.viaInternet) {
                            nav.conversationWith(m.address, recherche = r.query, message = m.key)
                        } else {
                            nav.conversation(m.threadId, recherche = r.query, message = m.key)
                        }
                    },
                    onCall = { e -> retenir(); nav.callDetails(e.number) })
            }
        }
        }
    }
}

private fun LazyListScope.results(
    r: Results,
    onContact: (Contact) -> Unit,
    onCallContact: (String) -> Unit,
    onConversation: (Conversation) -> Unit,
    onMessage: (Message) -> Unit,
    onCall: (CallEntry) -> Unit,
) {
    if (r.contacts.isNotEmpty()) {
        item(key = "t-contacts") { SectionHeader(stringResource(R.string.nav_contacts)) }
        r.contacts.forEach { c ->
            item(key = "c-${c.id}") {
                ResultRow(
                    modifier = Modifier.animateItem().revealOnScroll(),
                    // Même teinte que dans l'onglet Contacts : la clé est le numéro principal, pas la clé du fournisseur.
                    avatar = { Avatar(c.name, c.avatarKey(), c.photoUri, size = 40.dp) },
                    title = AnnotatedString(c.name),
                    subtitle = c.primaryNumber?.let { PhoneNumbers.pretty(it) },
                    onClick = { onContact(c) },
                    onCallAction = c.primaryNumber?.let { n -> fun() { onCallContact(n) } },
                )
            }
        }
    }
    if (r.conversations.isNotEmpty()) {
        item(key = "t-convs") { SectionHeader(stringResource(R.string.search_conversations)) }
        r.conversations.forEach { c ->
            item(key = "v-${c.threadId}") {
                ResultRow(
                    modifier = Modifier.animateItem().revealOnScroll(),
                    avatar = {
                        Avatar(
                            c.title, c.address, c.photoUri, size = 40.dp,
                            kind = if (c.isGroup) AvatarKind.GROUP else if (PhoneNumbers.isAlphanumeric(c.address)) AvatarKind.SERVICE else AvatarKind.PERSON,
                        )
                    },
                    title = AnnotatedString(c.title),
                    // Même aperçu que la liste des conversations : mot d'état compris.
                    annotatedSubtitle = rememberApercuConversation(c).first,
                    meta = Dates.short(c.date, yesterday = stringResource(R.string.common_yesterday)),
                    onClick = { onConversation(c) },
                )
            }
        }
    }
    if (r.messages.isNotEmpty()) {
        item(key = "t-messages") { SectionHeader(stringResource(R.string.search_messages)) }
        r.messages.forEach { m ->
            item(key = "m-${m.key}") {
                val index = LocalContext.current.app.contacts.index.value
                val nom = r.titres[m.key] ?: index.find(m.address)?.name ?: PhoneNumbers.pretty(m.address)
                ResultRow(
                    modifier = Modifier.animateItem().revealOnScroll(),
                    avatar = { Avatar(nom, m.address, index.find(m.address)?.photoUri, size = 40.dp) },
                    title = AnnotatedString(nom),
                    annotatedSubtitle = highlight(extrait(m.body, r.query), r.query, MaterialTheme.colorScheme.onSurface),
                    meta = Dates.short(m.date, yesterday = stringResource(R.string.common_yesterday)),
                    onClick = { onMessage(m) },
                )
            }
        }
    }
    if (r.calls.isNotEmpty()) {
        item(key = "t-appels") { SectionHeader(stringResource(R.string.nav_calls)) }
        r.calls.forEach { e ->
            item(key = "a-${e.id}") {
                val missed = e.type == CallType.MISSED
                ResultRow(
                    modifier = Modifier.animateItem().revealOnScroll(),
                    avatar = { Avatar(e.name ?: e.number, e.number, e.photoUri, size = 40.dp) },
                    title = AnnotatedString(e.name ?: PhoneNumbers.pretty(e.number)),
                    subtitle = PhoneNumbers.pretty(e.number),
                    meta = Dates.short(e.date, yesterday = stringResource(R.string.common_yesterday)),
                    metaIcon = when (e.type) {
                        CallType.OUTGOING -> Icons.AutoMirrored.Rounded.CallMade
                        CallType.MISSED, CallType.REJECTED -> Icons.AutoMirrored.Rounded.CallMissed
                        else -> Icons.AutoMirrored.Rounded.CallReceived
                    },
                    metaColor = if (missed) FindayTheme.colors.missed else null,
                    onClick = { onCall(e) },
                )
            }
        }
    }
}

/** Extrait centré sur la première occurrence, pour que le terme soit visible sur deux lignes. */
private fun extrait(body: String, q: String): String {
    val i = body.indexOf(q, ignoreCase = true)
    if (i < 0 || body.length <= 120) return body
    val debut = (i - 40).coerceAtLeast(0)
    val fin = (i + q.length + 80).coerceAtMost(body.length)
    return (if (debut > 0) "…" else "") + body.substring(debut, fin) + (if (fin < body.length) "…" else "")
}

private fun highlight(text: String, q: String, color: Color): AnnotatedString = buildAnnotatedString {
    var i = 0
    if (q.isBlank()) {
        append(text)
        return@buildAnnotatedString
    }
    while (i < text.length) {
        val j = text.indexOf(q, i, ignoreCase = true)
        if (j < 0) {
            append(text.substring(i))
            break
        }
        append(text.substring(i, j))
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = color)) { append(text.substring(j, j + q.length)) }
        i = j + q.length
    }
}

@Composable
private fun ActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    Row(
        Modifier.fillMaxWidth().revealOnScroll().clickable { haptics.tap(); onClick() }.heightIn(min = 56.dp).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(28.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ResultRow(
    avatar: @Composable () -> Unit,
    title: AnnotatedString,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    annotatedSubtitle: AnnotatedString? = null,
    meta: String? = null,
    metaIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    metaColor: Color? = null,
    onCallAction: (() -> Unit)? = null,
) {
    val haptics = rememberHaptics()
    Row(
        modifier.fillMaxWidth().clickable { haptics.tap(); onClick() }.padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        avatar()
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (meta != null) {
                    Spacer(Modifier.width(8.dp))
                    if (metaIcon != null) {
                        Icon(metaIcon, null, tint = metaColor ?: MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = metaColor ?: MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            when {
                annotatedSubtitle != null -> Text(
                    annotatedSubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                subtitle != null -> Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onCallAction != null) {
            IconButton(onClick = onCallAction) {
                Icon(Icons.Rounded.Call, contentDescription = stringResource(R.string.common_call), tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
