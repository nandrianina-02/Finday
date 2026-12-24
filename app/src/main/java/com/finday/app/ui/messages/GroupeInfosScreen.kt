package com.finday.app.ui.messages

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.AvatarKind
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.SettingRow
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.unichat.InfosGroupe
import com.finday.app.unichat.MembreGroupe
import com.finday.app.unichat.Resultat
import com.finday.app.unichat.ResultatInfosGroupe
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.ui.navigation.Routes
import kotlinx.coroutines.launch

/** Un compte du répertoire joignable par Internet, proposé à l'ajout dans le groupe. */
private class Candidat(val id: String, val nom: String)

/**
 * Infos d'un groupe Internet : nom, membres, administrateurs. Le serveur décide
 * de ce que chacun peut faire (renommer, ajouter, retirer et nommer sont réservés
 * aux administrateurs) : l'écran masque ces gestes aux autres, mais s'en remet à
 * la réponse du serveur et en affiche le message tel quel.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupeInfosScreen(groupeId: String) {
    val c = LocalContext.current.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val nomConnu by remember(groupeId) { c.internet.nomGroupe(groupeId) }.collectAsStateWithLifecycle(null)
    val joignables by c.internet.contactsInternet.collectAsStateWithLifecycle()
    val index by c.contacts.index.collectAsStateWithLifecycle()

    var infos by remember { mutableStateOf<InfosGroupe?>(null) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var enCours by remember { mutableStateOf(true) }
    var renommer by remember { mutableStateOf(false) }
    var ajouter by remember { mutableStateOf(false) }
    var aRetirer by remember { mutableStateOf<MembreGroupe?>(null) }
    var quitter by remember { mutableStateOf(false) }

    fun appliquer(r: ResultatInfosGroupe) {
        when (r) {
            is ResultatInfosGroupe.Ok -> {
                haptics.confirm()
                infos = r.infos
                erreur = null
            }
            is ResultatInfosGroupe.Echec -> {
                haptics.reject()
                erreur = r.message
            }
        }
    }

    fun agir(action: suspend () -> ResultatInfosGroupe) {
        if (enCours) return
        enCours = true
        scope.launch {
            appliquer(action())
            enCours = false
        }
    }

    LaunchedEffect(groupeId) {
        val r = c.internet.infosGroupe(groupeId)
        // Au chargement, un échec ne passe pas par le retour tactile : l'écran n'a rien fait de mal.
        if (r is ResultatInfosGroupe.Ok) infos = r.infos else if (r is ResultatInfosGroupe.Echec) erreur = r.message
        enCours = false
    }

    val sansNom = stringResource(R.string.internet_groupe_sans_nom)
    val titre = infos?.nom?.ifBlank { null } ?: nomConnu?.ifBlank { null } ?: sansNom
    val moiAdmin = infos?.moiAdmin == true

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.internet_groupe_infos), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.common_back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "entete") {
                Column(Modifier.animateContentSize(tween(220))) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(name = titre, key = groupeId, size = 56.dp, kind = AvatarKind.GROUP)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(titre, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            infos?.let {
                                Text(
                                    pluralStringResource(R.plurals.internet_groupe_membres_compte, it.membres.size, it.membres.size),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (moiAdmin) {
                            IconButton(onClick = { renommer = true }, enabled = !enCours) {
                                Icon(Icons.Outlined.Edit, stringResource(R.string.internet_groupe_renommer))
                            }
                        }
                    }
                    AnimatedVisibility(
                        visible = erreur != null,
                        enter = fadeIn(tween(180)) + expandVertically(tween(220)),
                        exit = fadeOut(tween(150)) + shrinkVertically(tween(180)),
                    ) {
                        Text(
                            erreur.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                    }
                    if (infos != null && !moiAdmin) {
                        Text(
                            stringResource(R.string.internet_groupe_admin_requis),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            val liste = infos
            if (liste == null) {
                item(key = "chargement") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        if (enCours) {
                            FindayLoader(size = 32.dp)
                        } else {
                            OutlinedButton(onClick = {
                                enCours = true
                                scope.launch {
                                    val r = c.internet.infosGroupe(groupeId)
                                    if (r is ResultatInfosGroupe.Ok) { infos = r.infos; erreur = null } else if (r is ResultatInfosGroupe.Echec) erreur = r.message
                                    enCours = false
                                }
                            }) { Text(stringResource(R.string.internet_groupe_recharger)) }
                        }
                    }
                }
            } else {
                if (moiAdmin) {
                    item(key = "ajouter") {
                        SettingRow(
                            title = stringResource(R.string.internet_groupe_ajouter),
                            icon = Icons.Outlined.GroupAdd,
                            enabled = !enCours,
                            onClick = { ajouter = true },
                        )
                    }
                }
                item(key = "membres-titre") { SectionHeader(stringResource(R.string.internet_groupe_membres_titre)) }
                items(liste.membres, key = { "m-" + it.id }) { m ->
                    // Un item de LazyColumn qui a deux enfants les superpose : la ligne et son filet vont dans une colonne.
                    Column(Modifier.animateItem()) {
                        MembreLigne(
                            membre = m,
                            gerable = moiAdmin && !m.estSoi && !enCours,
                            onNommer = { agir { c.internet.nommerAdmin(groupeId, m.id) } },
                            onRetirer = { aRetirer = m },
                        )
                        ListDivider(inset = true)
                    }
                }
                item(key = "quitter") {
                    Column(Modifier.padding(top = 12.dp)) {
                        SettingRow(
                            title = stringResource(R.string.internet_groupe_quitter),
                            icon = Icons.AutoMirrored.Outlined.ExitToApp,
                            enabled = !enCours,
                            onClick = { quitter = true },
                        )
                    }
                }
            }
        }
    }

    if (renommer) {
        var nom by remember { mutableStateOf(infos?.nom.orEmpty()) }
        AlertDialog(
            onDismissRequest = { renommer = false },
            title = { Text(stringResource(R.string.internet_groupe_renommer), modifier = Modifier.semantics { heading() }) },
            text = {
                OutlinedTextField(
                    value = nom,
                    onValueChange = { nom = it.take(100) },
                    label = { Text(stringResource(R.string.internet_groupe_nom)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = nom.isNotBlank() && nom.trim() != infos?.nom,
                    onClick = {
                        renommer = false
                        agir { c.internet.renommerGroupe(groupeId, nom) }
                    },
                ) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = { TextButton(onClick = { renommer = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    if (ajouter) {
        val presents = infos?.membres.orEmpty().map { it.id }.toSet()
        // Un compte peut avoir deux numéros dans le répertoire : une seule ligne par compte.
        val candidats = remember(joignables, presents, index) {
            joignables.values.distinctBy { it.utilisateurId }
                .filter { it.utilisateurId !in presents }
                .map { Candidat(it.utilisateurId, index.find(it.numero)?.name ?: it.nom.ifBlank { it.numero }) }
                .sortedBy { it.nom.lowercase() }
        }
        var choisis by remember { mutableStateOf(emptySet<String>()) }
        AlertDialog(
            onDismissRequest = { ajouter = false },
            title = { Text(stringResource(R.string.internet_groupe_ajouter), modifier = Modifier.semantics { heading() }) },
            text = {
                if (candidats.isEmpty()) {
                    Text(stringResource(R.string.internet_groupe_ajouter_aucun), style = MaterialTheme.typography.bodyMedium)
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(candidats, key = { it.id }) { cand ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    choisis = if (cand.id in choisis) choisis - cand.id else choisis + cand.id
                                }.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = cand.id in choisis, onCheckedChange = null)
                                Spacer(Modifier.width(12.dp))
                                Avatar(name = cand.nom, key = cand.id, size = 36.dp)
                                Spacer(Modifier.width(12.dp))
                                Text(cand.nom, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = choisis.isNotEmpty(),
                    onClick = {
                        ajouter = false
                        agir { c.internet.ajouterMembres(groupeId, choisis) }
                    },
                ) { Text(stringResource(R.string.internet_groupe_ajouter_action)) }
            },
            dismissButton = { TextButton(onClick = { ajouter = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    aRetirer?.let { m ->
        AlertDialog(
            onDismissRequest = { aRetirer = null },
            title = { Text(stringResource(R.string.internet_groupe_retirer_titre), modifier = Modifier.semantics { heading() }) },
            text = { Text(stringResource(R.string.internet_groupe_retirer_texte, m.nom.ifBlank { stringResource(R.string.internet_auteur_inconnu) })) },
            confirmButton = {
                TextButton(onClick = {
                    aRetirer = null
                    agir { c.internet.retirerMembre(groupeId, m.id) }
                }) { Text(stringResource(R.string.internet_groupe_retirer), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { aRetirer = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    if (quitter) {
        AlertDialog(
            onDismissRequest = { quitter = false },
            title = { Text(stringResource(R.string.internet_groupe_quitter_titre, titre), modifier = Modifier.semantics { heading() }) },
            text = { Text(stringResource(R.string.internet_groupe_quitter_texte)) },
            confirmButton = {
                TextButton(onClick = {
                    quitter = false
                    if (enCours) return@TextButton
                    enCours = true
                    scope.launch {
                        when (val r = c.internet.quitterGroupe(groupeId)) {
                            Resultat.Reussi -> {
                                haptics.confirm()
                                // La discussion n'existe plus ici : retour à la liste, pas à l'écran de la conversation.
                                if (!nav.controller.popBackStack(Routes.MESSAGES, false)) nav.tab(Routes.MESSAGES)
                            }
                            is Resultat.Echec -> {
                                haptics.reject()
                                erreur = r.message
                                enCours = false
                            }
                        }
                    }
                }) { Text(stringResource(R.string.internet_groupe_quitter), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { quitter = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
private fun MembreLigne(
    membre: MembreGroupe,
    gerable: Boolean,
    onNommer: () -> Unit,
    onRetirer: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val nom = membre.nom.ifBlank { stringResource(R.string.internet_auteur_inconnu) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(name = nom, key = membre.id, size = 40.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (membre.estSoi) stringResource(R.string.internet_groupe_vous, nom) else nom,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            membre.pseudo?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (membre.admin) {
            Text(
                stringResource(R.string.internet_groupe_admin),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
        if (gerable) {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.common_more)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (!membre.admin) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.internet_groupe_nommer_admin)) },
                            leadingIcon = { Icon(Icons.Outlined.AdminPanelSettings, null) },
                            onClick = {
                                menu = false
                                onNommer()
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.internet_groupe_retirer)) },
                        leadingIcon = { Icon(Icons.Outlined.PersonRemove, null) },
                        onClick = {
                            menu = false
                            onRetirer()
                        },
                    )
                }
            }
        } else {
            Spacer(Modifier.size(8.dp))
        }
    }
}
