package com.finday.app.ui.settings

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.ScreenLockPortrait
import androidx.compose.material.icons.outlined.AppSettingsAlt
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.imageLoader
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.system.Perms
import com.finday.app.core.system.Roles
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.PermissionState
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.SettingRow
import com.finday.app.core.ui.SwitchRow
import com.finday.app.core.ui.openAppSettings
import com.finday.app.core.ui.rememberAccesParRole
import com.finday.app.core.ui.rememberPermissionState
import com.finday.app.ui.lock.Biometrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Confidentialité et sécurité (CDC 16, 17). */
@OptIn(coil.annotation.ExperimentalCoilApi::class)
@Composable
internal fun PrivacySection() {
    val context = LocalContext.current
    val container = context.app
    val scope = rememberCoroutineScope()
    val s by container.prefs.settings.collectAsStateWithLifecycle(Settings())
    val disponible = remember { Biometrics.available(context) }
    var confirmeEffacement by remember { mutableStateOf(false) }
    val titreAuth = stringResource(R.string.lock_prompt_title)
    val effaceOk = stringResource(R.string.set_finday_data_deleted)
    val histOk = stringResource(R.string.set_search_history_cleared)

    if (confirmeEffacement) {
        ConfirmDialog(
            title = stringResource(R.string.set_finday_data_delete),
            text = stringResource(R.string.set_finday_data_delete_text),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        container.db.clearAllTables()
                        context.imageLoader.diskCache?.clear()
                        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                    }
                    context.imageLoader.memoryCache?.clear()
                    container.prefs.reset()
                    com.finday.app.core.prefs.TravauxReglages.replanifier(context)
                    Toast.makeText(context, effaceOk, Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { confirmeEffacement = false },
        )
    }

    // Activer comme désactiver le verrouillage demande une authentification :
    // sinon n'importe qui tenant le téléphone déverrouillé pourrait l'ôter.
    fun basculerVerrou(v: Boolean) {
        val activity = context as? FragmentActivity ?: return
        Biometrics.authenticate(activity, titreAuth, onSuccess = { scope.launch { container.prefs.setAppLock(v) } })
    }

    SectionScaffold(stringResource(R.string.set_privacy)) {
        item { SectionHeader(stringResource(R.string.set_app_lock_section)) }
        item {
            SwitchRow(
                title = stringResource(R.string.set_app_lock),
                subtitle = stringResource(if (disponible) R.string.set_app_lock_text else R.string.set_app_lock_unavailable),
                checked = s.appLock && disponible,
                enabled = disponible,
                icon = Icons.Outlined.Lock,
                onChange = { v -> basculerVerrou(v) },
            )
        }
        val delais = listOf(0 to R.string.set_lock_immediately, 30 to R.string.set_lock_30s, 60 to R.string.set_lock_1min, 300 to R.string.set_lock_5min)
        delais.forEach { (sec, label) ->
            item(key = "delai-$sec") {
                RadioRow(
                    label = stringResource(label),
                    selected = s.appLockDelaySeconds == sec,
                    enabled = s.appLock,
                    onClick = { scope.launch { container.prefs.setAppLockDelay(sec) } },
                )
            }
        }
        item {
            SwitchRow(
                title = stringResource(R.string.set_notif_lockscreen),
                subtitle = stringResource(R.string.set_notif_lockscreen_text),
                checked = s.showOnLockScreen,
                icon = Icons.Outlined.ScreenLockPortrait,
                onChange = { v -> scope.launch { container.prefs.setShowOnLockScreen(v) } },
            )
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_search_section)) }
        item {
            SwitchRow(
                title = stringResource(R.string.set_search_history),
                subtitle = stringResource(R.string.set_search_history_text),
                checked = s.searchHistory,
                icon = Icons.Outlined.History,
                onChange = { v ->
                    scope.launch {
                        container.prefs.setSearchHistory(v)
                        if (!v) container.db.searchHistory().clear()
                    }
                },
            )
        }
        item {
            // Icône comme les autres lignes de l'écran : sans elle, le titre sortait de l'alignement.
            SettingRow(
                title = stringResource(R.string.set_search_history_clear),
                icon = Icons.Outlined.DeleteSweep,
                onClick = {
                    scope.launch {
                        container.db.searchHistory().clear()
                        Toast.makeText(context, histOk, Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_crash_section)) }
        item {
            SwitchRow(
                title = stringResource(R.string.set_crash_reports),
                subtitle = stringResource(R.string.set_crash_reports_text),
                checked = s.crashReports,
                icon = Icons.Outlined.BugReport,
                onChange = { v -> scope.launch { container.prefs.setCrashReports(v) } },
            )
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_your_data)) }
        // CDC 16 : la différence entre données d'Android et données de Finday est expliquée.
        item { NoteText(stringResource(R.string.set_your_data_text)) }
        item {
            SettingRow(
                title = stringResource(R.string.set_finday_data_delete),
                subtitle = stringResource(R.string.set_finday_data_delete_hint),
                icon = Icons.Outlined.DeleteForever,
                // Irréversible, comme la suppression du compte Internet : même couleur d'alerte.
                danger = true,
                onClick = { confirmeEffacement = true },
            )
        }
    }
}

/** Autorisations et applications par défaut (CDC 2, 16.2). */
@Composable
internal fun PermissionsSection() {
    val context = LocalContext.current
    val roles = rememberRoleState()
    val contacts = rememberPermissionState(Perms.CONTACTS)
    // SMS et journal d'appels : accordés avec le rôle par défaut ; sans lui, c'est le rôle qui est proposé (règle Google Play).
    val journal = rememberAccesParRole(Roles.DIALER, Perms.CALL_LOG)
    val sms = rememberAccesParRole(Roles.SMS, Perms.SMS)
    val telephone = rememberPermissionState(Perms.PHONE)
    val notifications = rememberPermissionState(Perms.NOTIFICATIONS)

    SectionScaffold(stringResource(R.string.set_permissions)) {
        item { SectionHeader(stringResource(R.string.set_default_apps)) }
        item { RoleRow(stringResource(R.string.set_role_sms), roles.sms, roles.requestSms, Icons.Outlined.Sms, com.finday.app.core.system.Roles.SMS) }
        item { RoleRow(stringResource(R.string.set_role_dialer), roles.dialer, roles.requestDialer, Icons.Outlined.Dialpad, com.finday.app.core.system.Roles.DIALER) }
        item { NoteText(stringResource(R.string.set_roles_independent)) }
        item {
            SettingRow(
                title = stringResource(R.string.set_previous_app),
                subtitle = stringResource(R.string.set_previous_app_text),
                icon = Icons.Outlined.SwapHoriz,
                onClick = { safeStart(context, Roles.defaultAppsSettings()) },
            )
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_permissions_section)) }
        item { PermissionRow(Icons.Outlined.Contacts, stringResource(R.string.perm_contacts_title), stringResource(R.string.perm_contacts_text), contacts) }
        item {
            PermissionRow(
                Icons.Outlined.Call,
                stringResource(R.string.perm_calllog_title),
                stringResource(if (journal.roleTenu) R.string.perm_calllog_text else R.string.conf_calllog_role_court),
                journal.etat,
                if (journal.roleTenu) null else stringResource(R.string.role_dialer_action),
            )
        }
        item {
            PermissionRow(
                Icons.Outlined.Sms,
                stringResource(R.string.perm_sms_title),
                stringResource(if (sms.roleTenu) R.string.perm_sms_text else R.string.conf_sms_role_court),
                sms.etat,
                if (sms.roleTenu) null else stringResource(R.string.role_sms_action),
            )
        }
        item { PermissionRow(Icons.Outlined.PhoneAndroid, stringResource(R.string.perm_phone_title), stringResource(R.string.perm_phone_text), telephone) }
        if (Perms.NOTIFICATIONS.isNotEmpty()) {
            item {
                PermissionRow(Icons.Outlined.Notifications, stringResource(R.string.perm_notifications_title), stringResource(R.string.perm_notifications_text), notifications)
            }
        }
        item { ListDivider() }
        item {
            SettingRow(
                title = stringResource(R.string.set_android_app_settings),
                icon = Icons.Outlined.AppSettingsAlt,
                onClick = { openAppSettings(context) },
            )
        }
    }
}

@Composable
private fun PermissionRow(icon: ImageVector, title: String, text: String, state: PermissionState, actionLabel: String? = null) {
    SettingRow(
        title = title,
        subtitle = if (state.granted) stringResource(R.string.set_perm_granted) else text,
        icon = icon,
        onClick = if (state.granted) null else state.request,
        trailing = {
            if (!state.granted) {
                TextButton(onClick = state.request) {
                    Text(if (state.permanentlyDenied) stringResource(R.string.set_open) else actionLabel ?: stringResource(R.string.perm_allow))
                }
            } else {
                Text(stringResource(R.string.set_perm_ok), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        },
    )
}
