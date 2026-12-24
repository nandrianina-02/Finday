package com.finday.app.ui.settings

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyItemScope
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.ui.rememberHaptics
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.finday.app.R
import com.finday.app.core.system.Roles
import com.finday.app.core.theme.Accent
import com.finday.app.core.theme.ThemeMode
import com.finday.app.ui.navigation.LocalNavigator

/**
 * Cadre commun des sous-écrans de paramètres : barre de titre avec retour et
 * liste pleine largeur, à la manière des réglages d'Android, posée sur une
 * feuille arrondie en haut et en bas comme les écrans principaux.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SectionScaffold(
    title: String,
    snackbar: SnackbarHostState? = null,
    content: LazyListScope.() -> Unit,
) {
    val nav = LocalNavigator.current
    val scroll = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = FindayTheme.colors.frame,
        topBar = {
            TopAppBar(
                title = { Text(title, modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = { nav.back() }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = FindayTheme.colors.frame,
                    scrolledContainerColor = FindayTheme.colors.frame,
                ),
            )
        },
        snackbarHost = { if (snackbar != null) SnackbarHost(snackbar) },
    ) { p ->
        SheetBox(Modifier.padding(p).padding(bottom = 6.dp).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
                // Chaque ligne de réglage apparaît en douceur au défilement.
                content = { RevealListScope(this).content() },
            )
        }
    }
}

/**
 * Enveloppe une liste paresseuse pour que chaque ligne ajoutée par une
 * section entre avec [revealOnScroll], sans répéter le modificateur dans
 * chacune des sections de réglages. Les en-têtes collants restent fixes.
 */
@OptIn(ExperimentalFoundationApi::class)
internal class RevealListScope(private val base: LazyListScope) : LazyListScope {
    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        base.item(key, contentType) {
            val scope = this
            Box(Modifier.revealOnScroll()) { scope.content() }
        }
    }

    override fun items(
        count: Int,
        key: ((index: Int) -> Any)?,
        contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
    ) {
        base.items(count, key, contentType) { i ->
            val scope = this
            Box(Modifier.revealOnScroll()) { scope.itemContent(i) }
        }
    }

    override fun stickyHeader(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        base.stickyHeader(key, contentType, content)
    }
}

/** Choix exclusif : bouton radio à gauche, comme dans les réglages système. */
@Composable
internal fun RadioRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    val haptics = rememberHaptics()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = { haptics.tap(); onClick() })
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
            )
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Choix exclusif présenté dans une fenêtre, pour les réglages à plusieurs
 * valeurs qui n'ont pas besoin d'occuper la liste (balayages, délais).
 */
@Composable
internal fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, modifier = Modifier.semantics { heading() }) },
        text = {
            Column {
                options.forEach { (valeur, libelle) ->
                    RadioRow(
                        label = libelle,
                        selected = valeur == selected,
                        onClick = {
                            onPick(valeur)
                            onDismiss()
                        },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}

/** Texte d'explication sous une section, court et discret. */
@Composable
internal fun NoteText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

/** État des rôles par défaut, relu à chaque retour au premier plan (CDC 2). */
internal class RoleState(
    val sms: Boolean,
    val dialer: Boolean,
    val requestSms: () -> Unit,
    val requestDialer: () -> Unit,
)

@Composable
internal fun rememberRoleState(): RoleState {
    val context = LocalContext.current
    var sms by remember { mutableStateOf(Roles.isDefaultSms(context)) }
    var dialer by remember { mutableStateOf(Roles.isDefaultDialer(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        sms = Roles.isDefaultSms(context)
        dialer = Roles.isDefaultDialer(context)
    }
    LifecycleResumeEffect(Unit) {
        sms = Roles.isDefaultSms(context)
        dialer = Roles.isDefaultDialer(context)
        onPauseOrDispose { }
    }
    return RoleState(
        sms = sms,
        dialer = dialer,
        requestSms = { Roles.requestSmsIntent(context)?.let { i -> runCatching { launcher.launch(i) } } },
        requestDialer = { Roles.requestDialerIntent(context)?.let { i -> runCatching { launcher.launch(i) } } },
    )
}

/** Page d'un canal de notification d'Android : son, vibration et priorité y sont réglés (CDC 13). */
internal fun openChannelSettings(context: Context, channelId: String) {
    runCatching {
        context.startActivity(
            Intent(AndroidSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(AndroidSettings.EXTRA_CHANNEL_ID, channelId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

internal fun openAppNotificationSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

internal fun safeStart(context: Context, intent: Intent): Boolean =
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

@Composable
internal fun accentName(accent: Accent): String = stringResource(
    when (accent) {
        Accent.BLEU -> R.string.set_accent_blue
        Accent.SARCELLE -> R.string.set_accent_teal
        Accent.VIOLET -> R.string.set_accent_violet
        Accent.CORAIL -> R.string.set_accent_coral
        Accent.ARDOISE -> R.string.set_accent_slate
    },
)

@Composable
internal fun themeName(mode: ThemeMode): String = stringResource(
    when (mode) {
        ThemeMode.SYSTEM -> R.string.set_theme_system
        ThemeMode.LIGHT -> R.string.set_theme_light
        ThemeMode.DARK -> R.string.set_theme_dark
    },
)

/** Taille lisible d'un fichier ou d'un dossier. */
internal fun formatSize(context: Context, bytes: Long): String =
    android.text.format.Formatter.formatShortFileSize(context, bytes)

internal fun dirSize(dir: java.io.File?): Long {
    if (dir == null || !dir.exists()) return 0L
    if (dir.isFile) return dir.length()
    return dir.listFiles()?.sumOf { dirSize(it) } ?: 0L
}
