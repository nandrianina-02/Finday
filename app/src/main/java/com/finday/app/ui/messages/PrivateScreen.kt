package com.finday.app.ui.messages

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FullScreenLoader
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.ui.lock.Biometrics
import com.finday.app.ui.navigation.LocalNavigator

/**
 * Conversations privées : cachées de la liste principale, visibles ici après
 * authentification par empreinte, visage ou code du téléphone (CDC 17). La
 * page se reverrouille dès que Finday passe en arrière-plan.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivateScreen() {
    val context = LocalContext.current
    val c = context.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val snackbar = remember { SnackbarHostState() }
    val all by c.sms.conversations.collectAsStateWithLifecycle()
    val settings by c.prefs.settings.collectAsStateWithLifecycle(Settings())
    // Sans verrouillage d'écran sur l'appareil, rien ne peut être protégé :
    // la page s'ouvre, avec un avertissement.
    val protegeable = remember { Biometrics.available(context) }
    var ouvert by remember { mutableStateOf(!protegeable) }
    var enAuthentification by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(emptySet<Long>()) }
    val titre = stringResource(R.string.msg_private_title)

    fun deverrouiller() {
        val activite = context as? FragmentActivity
        if (activite == null) {
            ouvert = true
            return
        }
        enAuthentification = true
        Biometrics.authenticate(
            activity = activite,
            title = titre,
            onSuccess = {
                enAuthentification = false
                haptics.confirm()
                ouvert = true
            },
            onFailure = { enAuthentification = false },
        )
    }

    LaunchedEffect(Unit) { if (!ouvert) deverrouiller() }
    // Reverrouillage au passage en arrière-plan, sauf pendant l'authentification
    // (la saisie du code du téléphone ouvre un écran du système). Le cycle de vie suivi est
    // celui de l'application : celui de l'écran s'arrête aussi quand on ouvre une conversation
    // privée, et le retour à la liste redemandait alors l'empreinte à chaque fois.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP, ProcessLifecycleOwner.get()) {
        if (protegeable && !enAuthentification) {
            ouvert = false
            selection = emptySet()
        }
    }
    BackHandler(selection.isNotEmpty()) { selection = emptySet() }

    var enSuppression by remember { mutableStateOf(emptySet<Long>()) }
    val privees = remember(all, enSuppression) { all.orEmpty().filter { it.hidden && it.threadId !in enSuppression } }
    val aBalayer = rememberSwipeHandler(
        c, scope, snackbar, settings,
        onHide = { enSuppression = enSuppression + it },
        onShow = { enSuppression = enSuppression - it },
    )
    val actions = remember(c, scope, snackbar, haptics) { SelectionActions(c, scope, snackbar, context.resources, haptics) }

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
                title = {
                    Text(
                        if (selection.isEmpty()) titre else stringResource(R.string.common_selected, selection.size),
                        modifier = Modifier.semantics { heading() },
                    )
                },
                navigationIcon = {
                    if (selection.isEmpty()) {
                        IconButton(onClick = { nav.back() }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back))
                        }
                    } else {
                        IconButton(onClick = { selection = emptySet() }) {
                            Icon(Icons.Rounded.Close, stringResource(R.string.common_close))
                        }
                    }
                },
                actions = {
                    if (selection.isNotEmpty()) {
                        IconButton(onClick = {
                            actions.hide(selection, false)
                            selection = emptySet()
                        }) { Icon(Icons.Outlined.LockOpen, stringResource(R.string.msg_make_public)) }
                    }
                },
            )
        },
    ) { padding ->
        SheetBox(Modifier.padding(padding).padding(bottom = 6.dp).fillMaxSize()) {
            when {
                !ouvert -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Outlined.Lock,
                        title = stringResource(R.string.msg_private_locked_title),
                        text = stringResource(R.string.msg_private_locked_text),
                    ) {
                        Button(onClick = { deverrouiller() }) { Text(stringResource(R.string.msg_private_unlock)) }
                    }
                }
                all == null -> FullScreenLoader()
                else -> Column(Modifier.fillMaxSize()) {
                    if (!protegeable) {
                        Text(
                            stringResource(R.string.msg_private_no_lock),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                        )
                    }
                    if (privees.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            EmptyState(
                                icon = Icons.Outlined.Lock,
                                title = stringResource(R.string.msg_private_empty_title),
                                text = stringResource(R.string.msg_private_empty_text),
                            )
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp)) {
                            conversationItems(
                                list = privees,
                                selected = selection,
                                leftAction = SwipeAction.of(settings.swipeLeft, SwipeAction.ARCHIVE),
                                rightAction = SwipeAction.of(settings.swipeRight, SwipeAction.NONE),
                                archivedList = false,
                                onSwipe = { v, a -> aBalayer.handle(v, a, archivedList = v.archived) },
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
                            )
                        }
                    }
                }
            }
        }
    }
    aBalayer.Dialogs()
}
