package com.finday.app.ui.contacts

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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.WifiCalling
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.appels.rememberAppelInternet
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.unichat.ContactInternet

/**
 * Contacts du répertoire trouvés sur Finday par la découverte : on y écrit ou on
 * les appelle par Internet d'un geste. La page est ouverte depuis les réglages de
 * la messagerie Internet et depuis l'invitation de la liste des conversations.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JoignablesScreen() {
    val c = LocalContext.current.app
    val nav = LocalNavigator.current
    val haptics = rememberHaptics()
    val appelInternet = rememberAppelInternet()
    val trouves by c.internet.contactsInternet.collectAsStateWithLifecycle()
    val autorisee by c.internet.messagerieAutorisee.collectAsStateWithLifecycle()
    val index by c.contacts.index.collectAsStateWithLifecycle()

    // Un compte à plusieurs numéros n'a qu'une ligne ; le nom du répertoire prime sur celui du profil.
    val lignes = remember(trouves, index) {
        trouves.values
            .sortedBy { it.numero }
            .distinctBy { it.utilisateurId }
            .map { j ->
                val fiche = index.find(j.numero)
                LigneJoignable(j, fiche?.name?.takeIf { it.isNotBlank() } ?: j.nom.takeIf { it.isNotBlank() } ?: PhoneNumbers.pretty(j.numero), fiche?.photoUri)
            }
            .sortedBy { it.nom.lowercase() }
    }

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
                title = { Text(stringResource(R.string.joignables_title), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = { nav.back() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back))
                    }
                },
            )
        },
    ) { padding ->
        SheetBox(Modifier.padding(padding).padding(bottom = 6.dp).fillMaxSize()) {
            if (lignes.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Outlined.Contacts,
                        title = stringResource(R.string.joignables_empty_title),
                        text = stringResource(R.string.joignables_empty_text),
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    item(key = "nombre") {
                        Text(
                            pluralStringResource(R.plurals.internet_reachable_count, lignes.size, lignes.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp),
                        )
                    }
                    items(lignes, key = { it.contact.utilisateurId }) { l ->
                        Column(Modifier.animateItem().revealOnScroll()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(onClickLabel = stringResource(R.string.joignables_message)) {
                                        haptics.tap()
                                        nav.conversationWith(l.contact.numero)
                                    }
                                    .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Avatar(name = l.nom, key = l.contact.numero, photoUri = l.photoUri, size = 42.dp)
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(l.nom, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        PhoneNumbers.pretty(l.contact.numero),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                IconButton(onClick = {
                                    haptics.tap()
                                    nav.conversationWith(l.contact.numero)
                                }) {
                                    Icon(
                                        Icons.Outlined.ChatBubbleOutline,
                                        contentDescription = stringResource(R.string.joignables_message_a, l.nom),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                // Pas d'appel Internet quand l'administration a suspendu la messagerie Internet.
                                if (autorisee) {
                                    IconButton(onClick = {
                                        haptics.tap()
                                        appelInternet(l.contact.utilisateurId, l.nom)
                                    }) {
                                        Icon(
                                            Icons.Outlined.WifiCalling,
                                            contentDescription = stringResource(R.string.joignables_appel_a, l.nom),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                            // Filet aligné sur le nom : 16 de marge, 42 d'avatar, 14 d'écart (le retrait standard de 76 tombait à côté).
                            Box(Modifier.padding(start = 72.dp)) { ListDivider() }
                        }
                    }
                }
            }
        }
    }
}

private class LigneJoignable(val contact: ContactInternet, val nom: String, val photoUri: String?)
