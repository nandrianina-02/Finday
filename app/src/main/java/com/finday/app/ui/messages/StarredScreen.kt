package com.finday.app.ui.messages

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FullScreenLoader
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.util.Dates
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.sms.StarredItem
import com.finday.app.unichat.AdresseInterne
import kotlinx.coroutines.flow.flowOf
import com.finday.app.ui.navigation.LocalNavigator
import kotlinx.coroutines.launch

/**
 * Messages importants : ceux que l'utilisateur a marqués d'une étoile. Leur
 * texte est une copie chiffrée (CDC 17) : il reste lisible même si le SMS
 * d'origine a été supprimé.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StarredScreen() {
    val context = LocalContext.current
    val c = context.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val liste by remember { c.sms.observeStarred() }.collectAsStateWithLifecycle(null)
    val index by c.contacts.index.collectAsStateWithLifecycle()

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
                title = { Text(stringResource(R.string.msg_starred_title), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = { nav.back() }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.common_back))
                    }
                },
            )
        },
    ) { padding ->
        SheetBox(Modifier.padding(padding).padding(bottom = 6.dp).fillMaxSize()) {
            val l = liste
            when {
                l == null -> FullScreenLoader()
                l.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Outlined.StarOutline,
                        title = stringResource(R.string.msg_starred_empty_title),
                        text = stringResource(R.string.msg_starred_empty_text),
                    )
                }
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(l, key = { it.key }) { e ->
                        val contact = index.find(e.address)
                        val nomInterne = nomDeAdresseInterne(e.address)
                        val nom = nomInterne ?: contact?.name ?: PhoneNumbers.pretty(e.address)
                        Column(Modifier.animateItem().revealOnScroll()) {
                            StarredRow(
                                e = e,
                                name = if (e.outgoing) stringResource(R.string.msg_starred_to, nom) else nom,
                                avatarName = nom,
                                photoUri = contact?.photoUri,
                                onOpen = {
                                    haptics.tap()
                                    PendingScroll.key = e.key
                                    // Un message Internet n'a pas toujours de fil SMS : on rouvre la conversation par son adresse.
                                    if (e.key.startsWith("i")) nav.conversationWith(e.address) else nav.conversation(e.threadId)
                                },
                                onUnstar = {
                                    haptics.confirm()
                                    scope.launch { c.sms.unstar(e.key) }
                                },
                            )
                            ListDivider(inset = true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StarredRow(
    e: StarredItem,
    name: String,
    avatarName: String,
    photoUri: String?,
    onOpen: () -> Unit,
    onUnstar: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Avatar(name = avatarName, key = cleAvatar(e.address), photoUri = photoUri, size = 44.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    Dates.short(e.date, yesterday = stringResource(R.string.common_yesterday)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                e.body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onUnstar) {
            Icon(Icons.Rounded.Star, stringResource(R.string.msg_unstar), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/**
 * Nom d'un compte ou d'un groupe Internet sans numéro (adresse interne), suivi dans la
 * base ; null pour une adresse ordinaire. Un nom pas encore connu laisse un libellé neutre.
 */
@Composable
private fun nomDeAdresseInterne(adresse: String): String? {
    val groupe = AdresseInterne.idGroupe(adresse)
    val compte = AdresseInterne.idCompte(adresse)
    val c = LocalContext.current.app
    val flux = remember(adresse) {
        when {
            groupe != null -> c.internet.nomGroupe(groupe)
            compte != null -> c.internet.nomPersonne(compte)
            else -> flowOf(null)
        }
    }
    val nom by flux.collectAsStateWithLifecycle(null)
    return when {
        groupe != null -> nom ?: stringResource(R.string.internet_groupe_sans_nom)
        compte != null -> nom ?: stringResource(R.string.internet_compte_sans_nom)
        else -> null
    }
}
