package com.finday.app.ui.settings

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
 * liste pleine largeur, à la manière des réglages d'Android.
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
        topBar = {
            TopAppBar(
                title = { Text(title, modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = { nav.back() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        snackbarHost = { if (snackbar != null) SnackbarHost(snackbar) },
    ) { p ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = p.calculateTopPadding(), bottom = p.calculateBottomPadding() + 32.dp),
            content = content,
        )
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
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
