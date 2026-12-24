package com.finday.app.ui.messages

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.finday.app.AppContainer
import com.finday.app.R
import com.finday.app.core.prefs.Settings
import com.finday.app.core.system.Roles
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.Haptics
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.data.sms.Conversation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Exécute l'action d'un balayage de conversation (CDC 6) : archiver ou
 * désarchiver, marquer lu ou non lu, supprimer. La suppression demande une
 * confirmation si le réglage l'exige ; sinon elle reste annulable quelques
 * secondes, la conversation n'étant effacée qu'à la fin du délai.
 */
internal class SwipeHandler(
    private val c: AppContainer,
    private val scope: CoroutineScope,
    private val snackbar: SnackbarHostState,
    private val haptics: Haptics,
    private val context: android.content.Context,
    private val settings: () -> Settings,
    private val onHide: (Set<Long>) -> Unit,
    private val onShow: (Set<Long>) -> Unit,
) {
    private var aConfirmer by mutableStateOf<Conversation?>(null)

    fun handle(v: Conversation, action: SwipeAction, archivedList: Boolean) {
        val ids = setOf(v.threadId)
        when (action) {
            SwipeAction.ARCHIVE -> {
                haptics.confirm()
                val archiver = !archivedList
                scope.launch {
                    archiverTout(c, ids, archiver)
                    val texte = context.resources.getQuantityString(
                        if (archiver) R.plurals.msg_archived_count else R.plurals.msg_unarchived_count, 1, 1,
                    )
                    val r = snackbar.showSnackbar(texte, actionLabel = context.getString(R.string.msg_undo), duration = SnackbarDuration.Short)
                    if (r == SnackbarResult.ActionPerformed) archiverTout(c, ids, !archiver)
                }
            }
            SwipeAction.READ -> {
                // Une conversation Internet seule se marque lue sans le rôle SMS ; elle n'a pas de « non lu » manuel.
                if (v.threadId < 0) {
                    haptics.confirm()
                    scope.launch { if (v.unread > 0) lireInternet(c, ids) }
                    return
                }
                if (!Roles.isDefaultSms(context)) {
                    scope.launch { snackbar.showSnackbar(context.getString(R.string.msg_read_needs_role)) }
                    return
                }
                haptics.confirm()
                scope.launch {
                    if (v.unread > 0) {
                        lireInternet(c, ids)
                        c.sms.markRead(v.threadId)
                        c.messageNotifier.cancel(v.threadId)
                    } else {
                        c.sms.markUnread(v.threadId)
                    }
                }
            }
            SwipeAction.DELETE -> when {
                v.threadId > 0 && !Roles.isDefaultSms(context) ->
                    scope.launch { snackbar.showSnackbar(context.getString(R.string.msg_delete_needs_role)) }
                settings().confirmDelete -> aConfirmer = v
                else -> supprimerAvecAnnulation(ids)
            }
            SwipeAction.NONE -> Unit
        }
    }

    private fun supprimerAvecAnnulation(ids: Set<Long>) {
        haptics.reject()
        onHide(ids)
        scope.launch {
            val r = snackbar.showSnackbar(
                context.resources.getQuantityString(R.plurals.msg_deleted_count, ids.size, ids.size),
                actionLabel = context.getString(R.string.msg_undo),
                duration = SnackbarDuration.Short,
            )
            if (r != SnackbarResult.ActionPerformed) {
                supprimerFils(c, ids)
                ids.forEach { c.messageNotifier.cancel(it) }
            }
            onShow(ids)
        }
    }

    /** Confirmation de suppression, à placer une fois dans l'écran. */
    @Composable
    fun Dialogs() {
        val v = aConfirmer ?: return
        ConfirmDialog(
            title = stringResource(R.string.common_confirm_delete_title),
            text = stringResource(R.string.common_confirm_delete_text),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                haptics.reject()
                val ids = setOf(v.threadId)
                scope.launch {
                    supprimerFils(c, ids)
                    ids.forEach { c.messageNotifier.cancel(it) }
                }
            },
            onDismiss = { aConfirmer = null },
        )
    }
}

@Composable
internal fun rememberSwipeHandler(
    c: AppContainer,
    scope: CoroutineScope,
    snackbar: SnackbarHostState,
    settings: Settings,
    onHide: (Set<Long>) -> Unit,
    onShow: (Set<Long>) -> Unit,
): SwipeHandler {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val reglages by rememberUpdatedState(settings)
    val cacher by rememberUpdatedState(onHide)
    val montrer by rememberUpdatedState(onShow)
    return remember(c, scope, snackbar, haptics) {
        SwipeHandler(c, scope, snackbar, haptics, context, { reglages }, { cacher(it) }, { montrer(it) })
    }
}
