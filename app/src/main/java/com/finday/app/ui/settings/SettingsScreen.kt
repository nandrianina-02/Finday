package com.finday.app.ui.settings

import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.foundation.layout.padding
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.theme.FindayTheme
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.SimCard
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.BuildConfig
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.SettingRow
import com.finday.app.core.util.Dates
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.ui.navigation.SettingsSections

/**
 * Onglet Paramètres (CDC 15) : une entrée par domaine, avec un sous-titre
 * qui donne l'état courant plutôt qu'une description générique.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val container = context.app
    val nav = LocalNavigator.current
    val s by container.prefs.settings.collectAsStateWithLifecycle(Settings())
    val sims by container.sims.sims.collectAsStateWithLifecycle()
    val roles = rememberRoleState()
    var notifActives by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    LifecycleResumeEffect(Unit) {
        notifActives = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose { }
    }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val hier = stringResource(R.string.common_yesterday)

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = FindayTheme.colors.frame,
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.nav_settings), modifier = Modifier.semantics { heading() }) },
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.largeTopAppBarColors(
                    containerColor = FindayTheme.colors.frame,
                    scrolledContainerColor = FindayTheme.colors.frame,
                ),
            )
        },
    ) { p ->
        // Feuille arrondie en haut et en bas, posée sur le cadre, comme les autres onglets.
        SheetBox(Modifier.padding(p).padding(bottom = 6.dp).fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
          RevealListScope(this).apply {
            item { SectionHeader(stringResource(R.string.set_group_general)) }
            item {
                SettingRow(
                    title = stringResource(R.string.set_appearance),
                    subtitle = themeName(s.theme) + " · " + accentName(s.accent),
                    icon = Icons.Outlined.Palette,
                    onClick = { nav.settings(SettingsSections.APPEARANCE) },
                )
            }
            item {
                SettingRow(
                    title = stringResource(R.string.set_notifications),
                    subtitle = stringResource(if (notifActives) R.string.set_notifications_on else R.string.set_notifications_off),
                    icon = Icons.Outlined.Notifications,
                    onClick = { nav.settings(SettingsSections.NOTIFICATIONS) },
                )
            }
            item { ListDivider() }
            item { SectionHeader(stringResource(R.string.set_group_communications)) }
            item {
                SettingRow(
                    title = stringResource(R.string.set_messages),
                    subtitle = stringResource(R.string.set_messages_summary),
                    icon = Icons.Outlined.ChatBubbleOutline,
                    onClick = { nav.settings(SettingsSections.MESSAGES) },
                )
            }
            item {
                val compte by container.internet.etat.collectAsStateWithLifecycle()
                SettingRow(
                    title = stringResource(R.string.internet_title),
                    subtitle = (compte as? com.finday.app.unichat.EtatCompte.Connecte)?.let {
                        stringResource(R.string.internet_settings_subtitle_on, com.finday.app.core.util.PhoneNumbers.pretty(it.numero))
                    } ?: stringResource(R.string.internet_settings_subtitle_off),
                    icon = Icons.Outlined.Cloud,
                    onClick = { nav.settings(SettingsSections.INTERNET) },
                )
            }
            item {
                SettingRow(
                    title = stringResource(R.string.set_calls),
                    subtitle = stringResource(R.string.set_calls_summary),
                    icon = Icons.Outlined.Call,
                    onClick = { nav.settings(SettingsSections.CALLS) },
                )
            }
            item {
                SettingRow(
                    title = stringResource(R.string.set_sims),
                    subtitle = when (sims.size) {
                        0 -> stringResource(R.string.set_sims_none)
                        1 -> stringResource(R.string.set_sims_one, sims.first().label)
                        else -> stringResource(R.string.set_sims_many, sims.size)
                    },
                    icon = Icons.Outlined.SimCard,
                    onClick = { nav.settings(SettingsSections.SIMS) },
                )
            }
            item { ListDivider() }
            item { SectionHeader(stringResource(R.string.set_group_security)) }
            item {
                SettingRow(
                    title = stringResource(R.string.set_privacy),
                    subtitle = stringResource(if (s.appLock) R.string.set_privacy_locked else R.string.set_privacy_unlocked),
                    icon = Icons.Outlined.Lock,
                    onClick = { nav.settings(SettingsSections.PRIVACY) },
                )
            }
            item {
                SettingRow(
                    title = stringResource(R.string.set_permissions),
                    subtitle = when {
                        roles.sms && roles.dialer -> stringResource(R.string.set_roles_both)
                        roles.sms -> stringResource(R.string.set_roles_sms_only)
                        roles.dialer -> stringResource(R.string.set_roles_dialer_only)
                        else -> stringResource(R.string.set_roles_none)
                    },
                    icon = Icons.Outlined.VerifiedUser,
                    onClick = { nav.settings(SettingsSections.PERMISSIONS) },
                )
            }
            item {
                SettingRow(
                    title = stringResource(R.string.set_backup),
                    subtitle = if (s.lastBackupAt > 0) {
                        stringResource(R.string.set_backup_last, Dates.short(s.lastBackupAt, yesterday = hier))
                    } else {
                        stringResource(R.string.set_backup_never)
                    },
                    icon = Icons.Outlined.Backup,
                    onClick = { nav.settings(SettingsSections.BACKUP) },
                )
            }
            item {
                SettingRow(
                    title = stringResource(R.string.set_storage),
                    subtitle = stringResource(R.string.set_storage_summary),
                    icon = Icons.Outlined.Storage,
                    onClick = { nav.settings(SettingsSections.STORAGE) },
                )
            }
            item {
                SettingRow(
                    title = stringResource(R.string.set_stats),
                    subtitle = stringResource(R.string.set_stats_text),
                    icon = Icons.Outlined.Insights,
                    onClick = { nav.stats() },
                )
            }
            item { ListDivider() }
            item {
                SettingRow(
                    title = stringResource(R.string.set_about),
                    subtitle = stringResource(R.string.set_about_version, BuildConfig.VERSION_NAME),
                    icon = Icons.Outlined.Info,
                    onClick = { nav.settings(SettingsSections.ABOUT) },
                )
            }
          }
        }
        }
    }
}

/** Aiguillage vers le sous-écran demandé par la navigation. */
@Composable
fun SettingsSectionScreen(section: String) {
    when (section) {
        SettingsSections.APPEARANCE -> AppearanceSection()
        SettingsSections.NOTIFICATIONS -> NotificationsSection()
        SettingsSections.MESSAGES -> MessagesSection()
        SettingsSections.CALLS -> CallsSection()
        SettingsSections.SIMS -> SimsSection()
        SettingsSections.PRIVACY -> PrivacySection()
        SettingsSections.PERMISSIONS -> PermissionsSection()
        SettingsSections.BACKUP -> BackupSection()
        SettingsSections.SPAM -> SpamSection()
        SettingsSections.QUICK_REPLIES -> QuickRepliesSection()
        SettingsSections.STORAGE -> StorageSection()
        SettingsSections.ABOUT -> AboutSection()
        SettingsSections.INTERNET -> InternetSection()
        SettingsSections.CHANGELOG -> ChangelogSection()
        else -> SettingsScreen()
    }
}
