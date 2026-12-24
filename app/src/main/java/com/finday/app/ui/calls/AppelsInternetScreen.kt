package com.finday.app.ui.calls

import android.text.format.Formatter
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
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Wifi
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.data.calls.CallType
import com.finday.app.appels.rememberAppelInternet
import com.finday.app.core.db.AppelInternetJournal
import com.finday.app.core.prefs.Settings
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.rememberCallLauncher
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.util.Dates
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.ui.messages.DialoguesModeration
import com.finday.app.ui.messages.EntreesModeration
import com.finday.app.ui.messages.rememberModerationInternet
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.unichat.AdresseInterne
import kotlinx.coroutines.launch

/** Totaux d'un historique d'appels Internet : appels, durée de voix, données échangées. */
internal data class BilanAppelsInternet(
    val appels: Int,
    val aboutis: Int,
    val dureeSecondes: Long,
    val octetsEnvoyes: Long,
    val octetsRecus: Long,
) {
    companion object {
        fun de(liste: List<AppelInternetJournal>) = BilanAppelsInternet(
            appels = liste.size,
            aboutis = liste.count { it.dureeSecondes > 0 },
            dureeSecondes = liste.sumOf { it.dureeSecondes },
            octetsEnvoyes = liste.sumOf { it.octetsEnvoyes },
            octetsRecus = liste.sumOf { it.octetsRecus },
        )
    }
}

/**
 * Historique des appels Internet avec un compte : pour chacun, le sens et
 * l'issue, la date, la durée de la voix et les données envoyées et reçues ;
 * en tête, les totaux. Ces appels ne sont pas dans le journal du système : ils
 * viennent du journal de Finday, gardé sur le téléphone seulement.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppelsInternetScreen(utilisateurId: String, nom: String) {
    val context = LocalContext.current
    val container = context.app
    val navigator = LocalNavigator.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val appelerInternet = rememberAppelInternet()
    val appelerNumero = rememberCallLauncher()
    val settings by container.prefs.settings.collectAsStateWithLifecycle(Settings())
    var menu by remember { mutableStateOf(false) }
    var confirmer by remember { mutableStateOf(false) }
    // Blocage et signalement du compte : mêmes confirmations que dans la discussion.
    val moderation = rememberModerationInternet()
    val bloque by remember(utilisateurId) { container.internet.blocages.estBloque(utilisateurId) }.collectAsStateWithLifecycle(false)

    val appels by remember(utilisateurId) { container.db.appelsInternet().observePour(utilisateurId) }
        .collectAsStateWithLifecycle(null)
    val joignables by container.internet.contactsInternet.collectAsStateWithLifecycle()
    val numero = remember(joignables, utilisateurId) {
        joignables.filterValues { it.utilisateurId == utilisateurId }.keys.minOrNull()
    }
    val index by container.contacts.index.collectAsStateWithLifecycle()
    val contact = numero?.let { index.find(it) }
    val titre = contact?.name ?: nom.ifBlank { appels.orEmpty().firstOrNull()?.nom.orEmpty() }

    fun supprimerHistorique() {
        haptics.reject()
        scope.launch {
            val n = container.db.appelsInternet().supprimerPour(utilisateurId)
            snackbar.showSnackbar(context.resources.getQuantityString(R.plurals.call_delete_done, n, n))
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.appels_internet_titre), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = { navigator.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.common_more)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            EntreesModeration(
                                moderation = moderation,
                                compteId = utilisateurId,
                                nom = titre,
                                bloque = bloque,
                                complet = numero != null,
                                onFermerMenu = { menu = false },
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
                    Column(
                        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Avatar(titre, cleAvatar(numero, utilisateurId), contact?.photoUri, size = 88.dp)
                        Spacer(Modifier.height(14.dp))
                        Text(
                            titre,
                            style = MaterialTheme.typography.headlineSmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() },
                        )
                        Text(
                            numero?.let { PhoneNumbers.pretty(it) } ?: stringResource(R.string.appels_internet_compte),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(20.dp))
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                            // Compte bloqué : le serveur refuserait l'appel.
                            if (!bloque) {
                                ActionRapide(Icons.Rounded.Wifi, stringResource(R.string.call_action_appel_internet)) {
                                    appelerInternet(utilisateurId, titre)
                                }
                            }
                            ActionRapide(Icons.Rounded.Sms, stringResource(R.string.common_message)) {
                                navigator.conversationWith(numero ?: AdresseInterne.compte(utilisateurId))
                            }
                            if (numero != null) {
                                ActionRapide(Icons.Rounded.Call, stringResource(R.string.call_action_appel_telephone)) { appelerNumero(numero) }
                                if (contact != null) {
                                    ActionRapide(Icons.Rounded.Person, stringResource(R.string.call_view_contact)) { navigator.contact(contact.id) }
                                } else {
                                    ActionRapide(Icons.Rounded.PersonAdd, stringResource(R.string.common_add_contact)) {
                                        navigator.editContact(number = numero)
                                    }
                                }
                            }
                        }
                    }
                    ListDivider()
                }
            }
            val liste = appels
            when {
                liste == null -> item(key = "charge") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { FindayLoader() }
                }
                liste.isEmpty() -> item(key = "vide") {
                    EmptyState(icon = Icons.Rounded.Wifi, title = stringResource(R.string.call_details_empty))
                }
                else -> {
                    item(key = "bilan") { Bilan(BilanAppelsInternet.de(liste)) }
                    item(key = "titre") { SectionHeader(stringResource(R.string.call_details_history)) }
                    items(liste, key = { it.id }) { e -> LigneAppelInternet(e, Modifier.animateItem().revealOnScroll()) }
                }
            }
        }
    }

    DialoguesModeration(moderation) { avis -> scope.launch { snackbar.showSnackbar(avis) } }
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
private fun ActionRapide(icone: ImageVector, libelle: String, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(80.dp)) {
        Surface(
            onClick = { haptics.tap(); onClick() },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.size(52.dp),
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(icone, null, tint = MaterialTheme.colorScheme.primary) }
        }
        Spacer(Modifier.height(6.dp))
        Text(libelle, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
    }
}

/** Totaux en trois colonnes, séparées par des filets : appels, durée, données. */
@Composable
private fun Bilan(b: BilanAppelsInternet) {
    val context = LocalContext.current
    Column {
        SectionHeader(stringResource(R.string.appels_internet_bilan))
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
            Chiffre(
                b.appels.toString(),
                stringResource(R.string.appels_internet_bilan_appels, b.aboutis),
                Modifier.weight(1f),
            )
            Chiffre(Dates.duration(b.dureeSecondes), stringResource(R.string.appels_internet_bilan_duree), Modifier.weight(1f))
            Chiffre(
                Formatter.formatShortFileSize(context, b.octetsEnvoyes + b.octetsRecus),
                stringResource(
                    R.string.appels_internet_bilan_donnees,
                    Formatter.formatShortFileSize(context, b.octetsEnvoyes),
                    Formatter.formatShortFileSize(context, b.octetsRecus),
                ),
                Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        ListDivider()
    }
}

@Composable
private fun Chiffre(valeur: String, legende: String, modifier: Modifier) {
    Column(modifier.padding(end = 8.dp)) {
        Text(valeur, style = MaterialTheme.typography.titleLarge)
        Text(legende, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Un appel : sens et issue, date complète, puis durée et données échangées s'il a abouti. */
@Composable
private fun LigneAppelInternet(e: AppelInternetJournal, modifier: Modifier) {
    val context = LocalContext.current
    val type = typeDe(e)
    // Même règle que le journal de l'onglet Appels : manqué, ou refusé par cette personne.
    val alerte = type == CallType.MISSED || type == CallType.REJECTED
    val details = buildList {
        if (e.dureeSecondes > 0) add(Dates.duration(e.dureeSecondes))
        if (e.octetsEnvoyes > 0 || e.octetsRecus > 0) {
            add(
                context.getString(
                    R.string.appels_internet_donnees,
                    Formatter.formatShortFileSize(context, e.octetsEnvoyes),
                    Formatter.formatShortFileSize(context, e.octetsRecus),
                ),
            )
        }
    }.joinToString(" · ")
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            CallTypeIcon(type, Modifier.size(20.dp))
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(libelleIssueInternet(e)),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (alerte) FindayTheme.colors.missed else MaterialTheme.colorScheme.onSurface,
                )
                Text(Dates.full(e.date), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (details.isNotEmpty()) {
                    Text(details, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        ListDivider(inset = true)
    }
}
