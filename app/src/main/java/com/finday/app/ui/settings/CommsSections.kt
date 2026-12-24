package com.finday.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Mic
import com.finday.app.core.enregistrement.ModeAuto
import com.finday.app.ui.enregistrements.AvertissementEnregistrement
import androidx.compose.material.icons.outlined.SwipeLeft
import androidx.compose.material.icons.outlined.SwipeRight
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.PhoneDisabled
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material.icons.outlined.MarkChatUnread
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Quickreply
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.SimCard
import androidx.compose.material.icons.outlined.SimCardAlert
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.prefs.MmsDownload
import com.finday.app.core.prefs.Settings
import com.finday.app.core.system.Perms
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.SettingRow
import com.finday.app.core.ui.SwitchRow
import com.finday.app.core.ui.rememberPermissionState
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.ui.navigation.SettingsSections
import kotlinx.coroutines.launch

/** Ligne d'état d'un rôle par défaut, avec l'action pour l'obtenir. */
@Composable
internal fun RoleRow(
    title: String,
    isDefault: Boolean,
    onRequest: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    kind: String? = null,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val autreFinday = !isDefault && kind != null && com.finday.app.core.system.Roles.otherFindayHolds(context, kind)
    SettingRow(
        title = title,
        subtitle = stringResource(
            when {
                isDefault -> R.string.set_role_is_default
                autreFinday -> R.string.set_role_other_finday
                else -> R.string.set_role_not_default
            },
        ),
        icon = icon,
        onClick = if (isDefault) null else onRequest,
        trailing = {
            if (!isDefault) TextButton(onClick = onRequest) { Text(stringResource(R.string.role_sms_action)) }
        },
    )
}

/** Messages (CDC 6, 7, 8, 15). */
@Composable
internal fun MessagesSection() {
    val context = LocalContext.current
    val container = context.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val s by container.prefs.settings.collectAsStateWithLifecycle(Settings())
    val sims by container.sims.sims.collectAsStateWithLifecycle()
    val roles = rememberRoleState()
    val snackbar = remember { SnackbarHostState() }
    var confirmeReset by remember { mutableStateOf(false) }
    val msgReset = stringResource(R.string.set_categories_reset_done)
    var choix by remember { mutableStateOf<String?>(null) }

    val actionsBalayage = listOf(
        "archive" to stringResource(R.string.set_swipe_archive),
        "delete" to stringResource(R.string.set_swipe_delete),
        "read" to stringResource(R.string.set_swipe_read),
        "none" to stringResource(R.string.set_swipe_none),
    )
    val delaisCodes = listOf(
        0 to stringResource(R.string.set_clean_never),
        24 to stringResource(R.string.set_clean_24h),
        168 to stringResource(R.string.set_clean_7d),
    )
    val delaisPromos = listOf(
        0 to stringResource(R.string.set_clean_never),
        30 to stringResource(R.string.set_clean_30d),
        90 to stringResource(R.string.set_clean_90d),
    )
    when (choix) {
        "gauche" -> ChoiceDialog(stringResource(R.string.set_swipe_left), actionsBalayage, s.swipeLeft, { v -> scope.launch { container.prefs.setSwipeLeft(v) } }, { choix = null })
        "droite" -> ChoiceDialog(stringResource(R.string.set_swipe_right), actionsBalayage, s.swipeRight, { v -> scope.launch { container.prefs.setSwipeRight(v) } }, { choix = null })
        "codes" -> ChoiceDialog(stringResource(R.string.set_clean_otp), delaisCodes, s.autoCleanOtpHours, { v -> scope.launch { container.prefs.setAutoCleanOtpHours(v); com.finday.app.data.cleanup.MessageCleanup.reschedule(context) } }, { choix = null })
        "promos" -> ChoiceDialog(stringResource(R.string.set_clean_promo), delaisPromos, s.autoCleanPromoDays, { v -> scope.launch { container.prefs.setAutoCleanPromoDays(v); com.finday.app.data.cleanup.MessageCleanup.reschedule(context) } }, { choix = null })
    }

    if (confirmeReset) {
        ConfirmDialog(
            title = stringResource(R.string.set_categories_reset),
            text = stringResource(R.string.set_categories_reset_text),
            confirmLabel = stringResource(R.string.set_reset),
            destructive = false,
            onConfirm = {
                scope.launch {
                    container.sms.resetCategories()
                    snackbar.showSnackbar(msgReset)
                }
            },
            onDismiss = { confirmeReset = false },
        )
    }

    SectionScaffold(stringResource(R.string.set_messages), snackbar) {
        item {
            RoleRow(stringResource(R.string.set_role_sms), roles.sms, roles.requestSms, Icons.Outlined.Sms, com.finday.app.core.system.Roles.SMS)
        }
        if (sims.size > 1) {
            item {
                SettingRow(
                    title = stringResource(R.string.set_sim_for_sms),
                    subtitle = container.sims.bySubscription(s.smsSubscriptionId)?.let { libelleSim(it) }
                        ?: stringResource(R.string.set_sim_ask),
                    icon = Icons.Outlined.SimCard,
                    onClick = { nav.settings(SettingsSections.SIMS) },
                )
            }
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_sorting)) }
        item {
            SwitchRow(
                title = stringResource(R.string.set_auto_categories),
                subtitle = stringResource(R.string.set_auto_categories_text),
                checked = s.autoCategories,
                icon = Icons.Outlined.Category,
                onChange = { v -> scope.launch { container.prefs.setAutoCategories(v) } },
            )
        }
        item {
            SettingRow(
                title = stringResource(R.string.set_categories_reset),
                icon = Icons.Outlined.Restore,
                onClick = { confirmeReset = true },
            )
        }
        item {
            SwitchRow(
                title = stringResource(R.string.set_spam_filter),
                subtitle = stringResource(R.string.set_spam_filter_text),
                checked = s.spamFilter,
                icon = Icons.Outlined.FilterAlt,
                onChange = { v -> scope.launch { container.prefs.setSpamFilter(v) } },
            )
        }
        item {
            SettingRow(
                title = stringResource(R.string.set_spam_words),
                icon = Icons.Outlined.Block,
                onClick = { nav.settings(SettingsSections.SPAM) },
            )
        }
        item {
            SettingRow(
                title = stringResource(R.string.set_quick_replies),
                subtitle = stringResource(R.string.set_quick_replies_text),
                icon = Icons.Outlined.Quickreply,
                onClick = { nav.settings(SettingsSections.QUICK_REPLIES) },
            )
        }
        item {
            SwitchRow(
                title = stringResource(R.string.set_confirm_delete),
                subtitle = stringResource(R.string.set_confirm_delete_text),
                checked = s.confirmDelete,
                icon = Icons.Outlined.Delete,
                onChange = { v -> scope.launch { container.prefs.setConfirmDelete(v) } },
            )
        }
        item { ListDivider() }
        // Balayage d'une conversation dans la liste : action choisie pour chaque sens.
        item { SectionHeader(stringResource(R.string.set_swipe_section)) }
        item {
            SettingRow(
                title = stringResource(R.string.set_swipe_left),
                subtitle = actionsBalayage.firstOrNull { it.first == s.swipeLeft }?.second,
                icon = Icons.Outlined.SwipeLeft,
                onClick = { choix = "gauche" },
            )
        }
        item {
            SettingRow(
                title = stringResource(R.string.set_swipe_right),
                subtitle = actionsBalayage.firstOrNull { it.first == s.swipeRight }?.second,
                icon = Icons.Outlined.SwipeRight,
                onClick = { choix = "droite" },
            )
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_clean_section)) }
        item {
            SettingRow(
                title = stringResource(R.string.set_clean_otp),
                subtitle = delaisCodes.firstOrNull { it.first == s.autoCleanOtpHours }?.second,
                icon = Icons.Outlined.Password,
                onClick = { choix = "codes" },
            )
        }
        item {
            SettingRow(
                title = stringResource(R.string.set_clean_promo),
                subtitle = delaisPromos.firstOrNull { it.first == s.autoCleanPromoDays }?.second,
                icon = Icons.Outlined.CleaningServices,
                onClick = { choix = "promos" },
            )
        }
        item { NoteText(stringResource(R.string.set_clean_note)) }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_mms_download)) }
        MmsDownload.entries.forEach { m ->
            item(key = "mms-${m.key}") {
                RadioRow(
                    label = stringResource(
                        when (m) {
                            MmsDownload.ALWAYS -> R.string.set_mms_always
                            MmsDownload.WIFI -> R.string.set_mms_wifi
                            MmsDownload.NEVER -> R.string.set_mms_never
                        },
                    ),
                    selected = s.mmsDownload == m,
                    onClick = { scope.launch { container.prefs.setMmsDownload(m) } },
                )
            }
        }
        // CDC 8 : le prérequis des données mobiles est dit clairement.
        item { NoteText(stringResource(R.string.set_mms_note)) }
    }
}

/** Appels (CDC 4, 4 bis, 5). */
@Composable
internal fun CallsSection() {
    val container = LocalContext.current.app
    val nav = LocalNavigator.current
    val s by container.prefs.settings.collectAsStateWithLifecycle(Settings())
    val sims by container.sims.sims.collectAsStateWithLifecycle()
    val roles = rememberRoleState()
    val scope = rememberCoroutineScope()
    var avertirInconnus by remember { mutableStateOf(false) }

    // Refuser tous les inconnus a des conséquences réelles : on prévient avant d'activer.
    if (avertirInconnus) {
        ConfirmDialog(
            title = stringResource(R.string.set_block_unknown),
            text = stringResource(R.string.set_block_unknown_warning),
            confirmLabel = stringResource(R.string.set_enable),
            onConfirm = { scope.launch { container.prefs.setBlockUnknownCalls(true) } },
            onDismiss = { avertirInconnus = false },
        )
    }

    // Enregistrement des appels : mode automatique (désactivé par défaut) et dossier de destination.
    var choixAuto by remember { mutableStateOf(false) }
    var choixDossier by remember { mutableStateOf(false) }
    var autoEnAttente by remember { mutableStateOf<ModeAuto?>(null) }
    val context = LocalContext.current
    val choisirDossier = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            scope.launch { container.prefs.setEnregistrementDossier(uri.toString()) }
        }
    }
    val libelleAuto = { m: ModeAuto ->
        context.getString(
            when (m) {
                ModeAuto.NON -> R.string.enreg_auto_non
                ModeAuto.TOUS -> R.string.enreg_auto_tous
                ModeAuto.CONTACTS -> R.string.enreg_auto_contacts
                ModeAuto.INCONNUS -> R.string.enreg_auto_inconnus
            },
        )
    }
    if (choixAuto) {
        ChoiceDialog(
            title = stringResource(R.string.enreg_set_auto),
            options = ModeAuto.entries.map { it to libelleAuto(it) },
            selected = s.enregistrementAuto,
            onPick = { m ->
                // Activer l'enregistrement automatique sans avoir lu le rappel serait enregistrer sans prévenir.
                if (m != ModeAuto.NON && !s.enregistrementAvertiVu) autoEnAttente = m
                else scope.launch { container.prefs.setEnregistrementAuto(m) }
            },
            onDismiss = { choixAuto = false },
        )
    }
    autoEnAttente?.let { m ->
        AvertissementEnregistrement(
            gsm = true,
            onContinuer = {
                autoEnAttente = null
                scope.launch {
                    container.prefs.setEnregistrementAvertiVu(true)
                    container.prefs.setEnregistrementAuto(m)
                }
            },
            onAnnuler = { autoEnAttente = null },
        )
    }
    if (choixDossier) {
        ChoiceDialog(
            title = stringResource(R.string.enreg_set_dossier),
            options = listOf(
                "finday" to stringResource(R.string.enreg_dossier_finday),
                "autre" to stringResource(R.string.enreg_dossier_choisir),
            ),
            selected = if (s.enregistrementDossier.isBlank()) "finday" else "autre",
            onPick = { v ->
                if (v == "finday") scope.launch { container.prefs.setEnregistrementDossier("") }
                else runCatching { choisirDossier.launch(null) }
            },
            onDismiss = { choixDossier = false },
        )
    }

    SectionScaffold(stringResource(R.string.set_calls)) {
        item {
            RoleRow(stringResource(R.string.set_role_dialer), roles.dialer, roles.requestDialer, Icons.Outlined.Dialpad, com.finday.app.core.system.Roles.DIALER)
        }
        if (sims.size > 1) {
            item {
                SettingRow(
                    title = stringResource(R.string.set_sim_for_calls),
                    subtitle = container.sims.byAccountId(s.callAccountId)?.let { libelleSim(it) }
                        ?: stringResource(R.string.set_sim_ask),
                    icon = Icons.Outlined.SimCard,
                    onClick = { nav.settings(SettingsSections.SIMS) },
                )
            }
        }
        item {
            SettingRow(
                title = stringResource(R.string.set_reject_messages),
                subtitle = stringResource(R.string.set_reject_messages_text),
                icon = Icons.Outlined.Quickreply,
                onClick = { nav.settings(SettingsSections.QUICK_REPLIES) },
            )
        }
        item {
            SettingRow(
                title = stringResource(R.string.photo_appel_titre),
                subtitle = stringResource(R.string.photo_appel_reglage_texte),
                icon = Icons.Outlined.Wallpaper,
                onClick = { nav.photoAppel() },
            )
        }
        item {
            SettingRow(
                title = stringResource(R.string.set_blocked_numbers),
                subtitle = stringResource(R.string.set_blocked_numbers_text),
                icon = Icons.Outlined.Block,
                onClick = { nav.blocked() },
            )
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_block_section)) }
        item {
            SwitchRow(
                title = stringResource(R.string.set_block_hidden),
                subtitle = stringResource(R.string.set_block_hidden_text),
                checked = s.blockHiddenCalls,
                icon = Icons.Outlined.PhoneDisabled,
                onChange = { v -> scope.launch { container.prefs.setBlockHiddenCalls(v) } },
            )
        }
        item {
            SwitchRow(
                title = stringResource(R.string.set_block_unknown),
                subtitle = stringResource(R.string.set_block_unknown_text),
                checked = s.blockUnknownCalls,
                icon = Icons.Outlined.PersonOff,
                onChange = { v ->
                    if (v) avertirInconnus = true else scope.launch { container.prefs.setBlockUnknownCalls(false) }
                },
            )
        }
        item {
            SwitchRow(
                title = stringResource(R.string.set_block_unknown_sms),
                subtitle = stringResource(R.string.set_block_unknown_sms_text),
                checked = s.unknownSmsToSpam,
                icon = Icons.Outlined.MarkChatUnread,
                onChange = { v -> scope.launch { container.prefs.setUnknownSmsToSpam(v) } },
            )
        }
        // Le refus des appels passe par l'écran d'appel de Finday : il faut le rôle Téléphone.
        // La note suit les réglages qu'elle concerne, pas la fin de la page.
        if (!roles.dialer) {
            item { NoteText(stringResource(R.string.role_dialer_text)) }
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.enreg_set_section)) }
        item {
            SettingRow(
                title = stringResource(R.string.enreg_titre),
                subtitle = stringResource(R.string.enreg_set_liste_texte),
                icon = Icons.Outlined.Mic,
                onClick = { nav.enregistrements() },
            )
        }
        item {
            SettingRow(
                title = stringResource(R.string.enreg_set_auto),
                subtitle = libelleAuto(s.enregistrementAuto),
                icon = Icons.Outlined.FiberManualRecord,
                onClick = { choixAuto = true },
            )
        }
        item {
            SettingRow(
                title = stringResource(R.string.enreg_set_dossier),
                subtitle = nomDossierEnregistrements(s.enregistrementDossier)
                    ?: (stringResource(R.string.enreg_dossier_finday) + " · " + stringResource(R.string.enreg_dossier_finday_texte)),
                icon = Icons.Outlined.FolderOpen,
                onClick = { choixDossier = true },
            )
        }
        item { NoteText(stringResource(R.string.enreg_set_auto_note)) }
    }
}

/** Nom lisible du dossier choisi (« Documents/Appels »), d'après son URI d'arborescence ; null pour le dossier de Finday. */
private fun nomDossierEnregistrements(uri: String): String? {
    if (uri.isBlank()) return null
    return runCatching {
        val id = android.provider.DocumentsContract.getTreeDocumentId(android.net.Uri.parse(uri))
        id.substringAfter(':', id).ifBlank { id }
    }.getOrNull()
}

/** « SIM 1 · Orange » : le mot SIM et son emplacement passent par les textes traduits (CDC 15). */
@Composable
private fun libelleSim(sim: com.finday.app.data.sim.Sim): String =
    stringResource(R.string.sim_slot, sim.slotIndex + 1) + " · " + sim.label

/** Cartes SIM et SIM préférées (CDC 9). */
@Composable
internal fun SimsSection() {
    val container = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val s by container.prefs.settings.collectAsStateWithLifecycle(Settings())
    val sims by container.sims.sims.collectAsStateWithLifecycle()
    val permission = rememberPermissionState(Perms.PHONE_STATE) { ok -> if (ok) container.sims.refresh() }
    LaunchedEffect(permission.granted) { if (permission.granted) container.sims.refresh() }

    SectionScaffold(stringResource(R.string.set_sims)) {
        if (!permission.granted) {
            item {
                Box(Modifier.fillMaxWidth()) {
                    EmptyState(
                        icon = Icons.Outlined.SimCard,
                        title = stringResource(R.string.perm_phone_title),
                        text = stringResource(if (permission.permanentlyDenied) R.string.perm_denied_forever else R.string.set_sims_perm_text),
                    ) {
                        Button(onClick = permission.request) {
                            Text(stringResource(if (permission.permanentlyDenied) R.string.perm_open_settings else R.string.perm_allow))
                        }
                    }
                }
            }
            return@SectionScaffold
        }
        if (sims.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Outlined.SimCardAlert,
                    title = stringResource(R.string.set_sims_none),
                    text = stringResource(R.string.set_sims_none_text),
                )
            }
            return@SectionScaffold
        }
        item { SectionHeader(stringResource(R.string.set_sims_cards)) }
        sims.forEach { sim ->
            item(key = "sim-${sim.subscriptionId}") {
                SettingRow(
                    title = libelleSim(sim),
                    subtitle = sim.carrier.takeIf { it.isNotBlank() && it != sim.label },
                    trailing = {
                        Icon(
                            Icons.Outlined.SimCard, null,
                            tint = if (sim.color != 0) Color(sim.color) else MaterialTheme.colorScheme.primary,
                        )
                    },
                )
            }
        }
        if (sims.size < 2) {
            item { NoteText(stringResource(R.string.set_sims_single)) }
            return@SectionScaffold
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_sim_for_sms)) }
        item {
            RadioRow(
                label = stringResource(R.string.set_sim_ask),
                selected = container.sims.bySubscription(s.smsSubscriptionId) == null,
                onClick = { scope.launch { container.prefs.setSmsSubscriptionId(-1) } },
            )
        }
        sims.forEach { sim ->
            item(key = "sms-${sim.subscriptionId}") {
                RadioRow(
                    label = libelleSim(sim),
                    selected = s.smsSubscriptionId == sim.subscriptionId,
                    onClick = { scope.launch { container.prefs.setSmsSubscriptionId(sim.subscriptionId) } },
                )
            }
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_sim_for_calls)) }
        item {
            RadioRow(
                label = stringResource(R.string.set_sim_ask),
                selected = container.sims.byAccountId(s.callAccountId) == null,
                onClick = { scope.launch { container.prefs.setCallAccountId("") } },
            )
        }
        sims.forEach { sim ->
            item(key = "appel-${sim.subscriptionId}") {
                // Sans compte téléphonique associé, Android ne permet pas de forcer cette SIM (CDC 9).
                RadioRow(
                    label = libelleSim(sim),
                    selected = sim.accountId != null && s.callAccountId == sim.accountId,
                    enabled = sim.account != null,
                    subtitle = if (sim.account == null) stringResource(R.string.set_sim_not_selectable) else null,
                    onClick = { sim.accountId?.let { id -> scope.launch { container.prefs.setCallAccountId(id) } } },
                )
            }
        }
    }
}
