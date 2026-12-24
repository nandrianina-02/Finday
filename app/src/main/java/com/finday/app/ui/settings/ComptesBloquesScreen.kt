package com.finday.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SettingRow
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.ui.messages.DialoguesModeration
import com.finday.app.ui.messages.rememberModerationInternet
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.unichat.donnees.CarteProfil
import kotlinx.coroutines.launch

/**
 * Ligne des réglages de la messagerie Internet : le nombre de comptes
 * bloqués connus de l'appareil, et l'accès à leur liste.
 */
@Composable
internal fun LigneComptesBloques() {
    val c = LocalContext.current.app
    val nav = LocalNavigator.current
    val haptics = rememberHaptics()
    val bloques by remember { c.internet.blocages.bloques }.collectAsStateWithLifecycle(remember { c.internet.blocages.actuels() })
    SettingRow(
        title = stringResource(R.string.comptes_bloques_titre),
        subtitle = if (bloques.isEmpty()) stringResource(R.string.comptes_bloques_aide) else bloques.size.toString(),
        icon = Icons.Outlined.Block,
        onClick = { haptics.tap(); nav.comptesBloques() },
        trailing = {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        },
    )
}

/**
 * Comptes Internet bloqués, relus au serveur (la liste vaut pour tous les
 * appareils du compte, web compris). Distincte des numéros bloqués, qui
 * filtrent les appels et SMS sur ce téléphone seulement.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComptesBloquesScreen() {
    val c = LocalContext.current.app
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val moderation = rememberModerationInternet()
    val bloques by remember { c.internet.blocages.bloques }.collectAsStateWithLifecycle(remember { c.internet.blocages.actuels() })

    // null : chargement ; liste vide : aucun compte.
    var cartes by remember { mutableStateOf<List<CarteProfil>?>(null) }
    var erreur by remember { mutableStateOf(false) }
    var essai by remember { mutableIntStateOf(0) }
    LaunchedEffect(essai) {
        erreur = false
        c.internet.blocages.liste()
            .onSuccess { cartes = it }
            .onFailure { if (cartes == null) erreur = true }
    }

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.comptes_bloques_titre), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = { navigator.back() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.common_back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
            )
        },
    ) { padding ->
        SheetBox(Modifier.padding(padding).padding(bottom = 6.dp).fillMaxSize()) {
            val liste = cartes
            when {
                erreur -> EmptyState(
                    icon = Icons.Outlined.CloudOff,
                    title = stringResource(R.string.comptes_bloques_erreur),
                    action = { TextButton(onClick = { essai++ }) { Text(stringResource(R.string.comptes_bloques_reessayer)) } },
                )
                liste == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.TopCenter) { FindayLoader() }
                // Le dernier débloqué ici vide aussi la liste.
                liste.none { it.id in bloques } -> EmptyState(
                    icon = Icons.Outlined.Block,
                    title = stringResource(R.string.comptes_bloques_vide),
                    text = stringResource(R.string.comptes_bloques_vide_texte),
                )
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
                    items(liste, key = { it.id }) { carte ->
                        // Débloqué : la ligne se retire en douceur, la liste locale suit déjà.
                        AnimatedVisibility(
                            visible = carte.id in bloques,
                            exit = fadeOut(tween(200)) + shrinkVertically(tween(250)),
                            modifier = Modifier.animateItem(),
                        ) {
                            LigneCompteBloque(carte) { moderation.debloquer(carte.id, carte.nom) }
                        }
                    }
                }
            }
        }
    }

    DialoguesModeration(moderation) { avis -> scope.launch { snackbar.showSnackbar(avis) } }
}

@Composable
private fun LigneCompteBloque(carte: CarteProfil, onDebloquer: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(carte.nom, carte.id)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(carte.nom, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                carte.pseudo?.let {
                    Text(
                        "@$it",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            TextButton(onClick = onDebloquer) { Text(stringResource(R.string.blocage_debloquer)) }
        }
        ListDivider(inset = true)
    }
}
