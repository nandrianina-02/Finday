package com.finday.app.ui.settings

import com.finday.app.data.backup.AutoBackupWorker
import androidx.compose.material.icons.outlined.FolderOpen
import com.finday.app.core.ui.rememberHaptics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.finday.app.core.prefs.Settings
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.SettingRow
import com.finday.app.core.util.Dates
import com.finday.app.data.backup.BackupException
import com.finday.app.data.backup.BackupManager
import com.finday.app.data.backup.BackupOptions
import com.finday.app.data.backup.BackupReminderWorker
import com.finday.app.data.backup.BackupStep
import com.finday.app.data.backup.BackupSummary
import com.finday.app.data.backup.RestoreMode
import kotlinx.coroutines.launch
import java.time.LocalDate

private data class Restauration(
    val uri: Uri,
    val summary: BackupSummary,
)

/** Sauvegarde et restauration locales (CDC 16.1). */
@Composable
internal fun BackupSection() {
    val context = LocalContext.current
    val container = context.app
    val scope = rememberCoroutineScope()
    val manager = remember { BackupManager(context.applicationContext) }
    val s by container.prefs.settings.collectAsStateWithLifecycle(Settings())
    val roles = rememberRoleState()

    var avecSms by remember { mutableStateOf(true) }
    var avecAppels by remember { mutableStateOf(true) }
    var avecReglages by remember { mutableStateOf(true) }
    var avecMms by remember { mutableStateOf(true) }
    var avecInternet by remember { mutableStateOf(true) }
    var motDePasse by remember { mutableStateOf("") }
    var voirMotDePasse by remember { mutableStateOf(false) }
    var etape by remember { mutableStateOf<BackupStep?>(null) }
    var compteRendu by remember { mutableStateOf<String?>(null) }
    var restauration by remember { mutableStateOf<Restauration?>(null) }

    val msgExport = stringResource(R.string.backup_export_done)
    val msgSmsSautes = stringResource(R.string.backup_export_sms_skipped)
    val msgAppelsSautes = stringResource(R.string.backup_export_calls_skipped)
    val msgNotBackup = stringResource(R.string.backup_error_not_backup)
    val msgCorrompu = stringResource(R.string.backup_error_corrupted)
    val msgMotDePasse = stringResource(R.string.backup_error_password)
    val msgErreur = stringResource(R.string.backup_error_generic)
    val msgRestaure = stringResource(R.string.backup_restore_done)
    val msgSmsRole = stringResource(R.string.backup_restore_sms_role)
    val msgAppelsPerm = stringResource(R.string.backup_restore_calls_perm)
    val msgReglages = stringResource(R.string.backup_restore_settings_done)
    val msgMmsExport = stringResource(R.string.backup_export_mms_done)
    val msgMmsRestaure = stringResource(R.string.backup_restore_mms_done)
    val msgInternetExport = stringResource(R.string.backup_export_internet_done)
    val msgInternetRestaure = stringResource(R.string.backup_restore_internet_done)

    val haptics = rememberHaptics()

    // Sauvegarde automatique : le dossier est choisi une fois, l'accès est
    // conservé par Android (autorisation persistante) pour les prochaines fois.
    var frequenceEnAttente by remember { mutableStateOf(0) }
    val choisirDossier = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) {
            frequenceEnAttente = 0
            return@rememberLauncherForActivityResult
        }
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        scope.launch {
            container.prefs.setAutoBackupFolder(uri.toString())
            val jours = if (frequenceEnAttente > 0) frequenceEnAttente else s.autoBackupDays
            if (frequenceEnAttente > 0) container.prefs.setAutoBackupDays(frequenceEnAttente)
            frequenceEnAttente = 0
            AutoBackupWorker.schedule(context.applicationContext, jours, uri.toString())
            haptics.confirm()
        }
    }

    fun message(e: Throwable): String = when (e) {
        // Un fichier de sauvegarde en ligne (mode 3) ne se restaure que par Paramètres > Messagerie Internet.
        is BackupException.NotABackup, is BackupException.CleRequise -> msgNotBackup
        is BackupException.Corrupted -> msgCorrompu
        is BackupException.WrongPassword, is BackupException.PasswordRequired -> msgMotDePasse
        else -> msgErreur
    }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            etape = BackupStep.READING_SMS
            runCatching {
                manager.export(uri, BackupOptions(avecSms, avecAppels, avecReglages, avecMms, avecInternet), motDePasse.ifEmpty { null }) { etape = it }
            }.onSuccess { r ->
                haptics.confirm()
                compteRendu = buildString {
                    append(String.format(msgExport, r.sms, r.calls))
                    if (r.mms > 0) append("\n").append(String.format(msgMmsExport, r.mms))
                    // Le compte rendu nommait les MMS mais taisait les messages Internet, pourtant sauvegardés.
                    if (r.internet > 0) append("\n").append(String.format(msgInternetExport, r.internet))
                    if (r.smsSkipped) append("\n").append(msgSmsSautes)
                    if (r.callsSkipped) append("\n").append(msgAppelsSautes)
                }
            }.onFailure { e ->
                haptics.reject()
                Journal.error("sauvegarde-export", e)
                compteRendu = message(e)
            }
            etape = null
        }
    }

    val ouvrir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { manager.inspect(uri) }
                .onSuccess { restauration = Restauration(uri, it) }
                .onFailure { compteRendu = message(it) }
        }
    }

    restauration?.let { r ->
        RestoreDialog(
            summary = r.summary,
            smsRole = roles.sms,
            onDismiss = { restauration = null },
            onConfirm = { mdp, mode, options ->
                restauration = null
                scope.launch {
                    runCatching { manager.restore(r.uri, mdp, mode, options) { etape = it } }
                        .onSuccess { rep ->
                            haptics.confirm()
                            compteRendu = buildString {
                                append(String.format(msgRestaure, rep.smsAdded, rep.callsAdded, rep.smsDuplicates + rep.callsDuplicates))
                                if (rep.mmsAdded > 0 || rep.mmsDuplicates > 0) {
                                    append("\n").append(String.format(msgMmsRestaure, rep.mmsAdded, rep.mmsDuplicates))
                                }
                                if (rep.internetAdded > 0 || rep.internetDuplicates > 0) {
                                    append("\n").append(String.format(msgInternetRestaure, rep.internetAdded, rep.internetDuplicates))
                                }
                                if (rep.smsNeedsRole) append("\n").append(msgSmsRole)
                                if (rep.callsNeedPermission) append("\n").append(msgAppelsPerm)
                                if (rep.settingsRestored) append("\n").append(msgReglages)
                            }
                        }
                        .onFailure { e ->
                            haptics.reject()
                            Journal.error("sauvegarde-restauration", e)
                            compteRendu = message(e)
                        }
                    etape = null
                }
            },
        )
    }

    compteRendu?.let { texte ->
        AlertDialog(
            onDismissRequest = { compteRendu = null },
            title = { Text(stringResource(R.string.set_backup), modifier = Modifier.semantics { heading() }) },
            text = { Text(texte) },
            confirmButton = { TextButton(onClick = { compteRendu = null }) { Text(stringResource(R.string.common_ok)) } },
        )
    }

    val occupe = etape != null

    SectionScaffold(stringResource(R.string.set_backup)) {
        item {
            NoteText(
                if (s.lastBackupAt > 0) {
                    stringResource(R.string.set_backup_last, Dates.full(s.lastBackupAt))
                } else {
                    stringResource(R.string.set_backup_never)
                },
            )
        }
        item {
            androidx.compose.animation.AnimatedVisibility(occupe, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FindayLoader(size = 32.dp)
                    Spacer(Modifier.width(16.dp))
                    Text(stepLabel(etape), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        item { SectionHeader(stringResource(R.string.backup_export_section)) }
        item { CheckRow(stringResource(R.string.backup_include_sms), avecSms, !occupe) { avecSms = it } }
        item { CheckRow(stringResource(R.string.backup_include_mms), avecMms, !occupe) { avecMms = it } }
        item { CheckRow(stringResource(R.string.backup_include_internet), avecInternet, !occupe) { avecInternet = it } }
        if (avecMms) {
            item {
                // Les photos et vidéos des MMS pèsent bien plus que le texte des SMS.
                Text(
                    stringResource(R.string.backup_include_mms_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp),
                )
            }
        }
        item { CheckRow(stringResource(R.string.backup_include_calls), avecAppels, !occupe) { avecAppels = it } }
        item { CheckRow(stringResource(R.string.backup_include_settings), avecReglages, !occupe) { avecReglages = it } }
        item {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                OutlinedTextField(
                    value = motDePasse,
                    onValueChange = { motDePasse = it },
                    label = { Text(stringResource(R.string.backup_password_optional)) },
                    singleLine = true,
                    enabled = !occupe,
                    visualTransformation = if (voirMotDePasse) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { voirMotDePasse = !voirMotDePasse }) {
                            Icon(
                                if (voirMotDePasse) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = stringResource(R.string.backup_password_show),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                // CDC 16.1 : l'avertissement est explicite, sans détour.
                Text(
                    stringResource(if (motDePasse.isEmpty()) R.string.backup_password_hint else R.string.backup_password_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (motDePasse.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        item {
            SettingRow(
                title = stringResource(R.string.backup_export),
                subtitle = stringResource(R.string.backup_export_text),
                icon = Icons.Outlined.SaveAlt,
                // Les discussions Internet seules forment une sauvegarde valable, comme à la restauration.
                enabled = !occupe && (avecSms || avecMms || avecInternet || avecAppels || avecReglages),
                onClick = { exporter.launch("finday-${LocalDate.now()}.fdy") },
            )
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.backup_restore_section)) }
        item {
            SettingRow(
                title = stringResource(R.string.backup_restore),
                subtitle = stringResource(if (roles.sms) R.string.backup_restore_text else R.string.backup_restore_text_no_role),
                icon = Icons.Outlined.Restore,
                enabled = !occupe,
                onClick = { ouvrir.launch(arrayOf("*/*")) },
            )
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.backup_auto_section)) }
        listOf(
            0 to R.string.backup_auto_off,
            1 to R.string.backup_auto_daily,
            7 to R.string.backup_auto_weekly,
            30 to R.string.backup_auto_monthly,
        ).forEach { (jours, libelle) ->
            item(key = "auto-$jours") {
                RadioRow(
                    label = stringResource(libelle),
                    selected = s.autoBackupDays == jours,
                    onClick = {
                        if (jours > 0 && s.autoBackupFolder.isBlank()) {
                            // Sans dossier, on le demande d'abord ; la fréquence est appliquée au retour.
                            frequenceEnAttente = jours
                            runCatching { choisirDossier.launch(null) }
                        } else {
                            scope.launch {
                                container.prefs.setAutoBackupDays(jours)
                                AutoBackupWorker.schedule(context.applicationContext, jours, s.autoBackupFolder)
                            }
                        }
                    },
                )
            }
        }
        item {
            SettingRow(
                title = stringResource(R.string.backup_auto_folder),
                subtitle = nomDossier(s.autoBackupFolder) ?: stringResource(R.string.backup_auto_folder_none),
                icon = Icons.Outlined.FolderOpen,
                onClick = { runCatching { choisirDossier.launch(null) } },
            )
        }
        item { NoteText(stringResource(R.string.backup_auto_note)) }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.backup_reminder_section)) }
        listOf(0, 7, 14, 30).forEach { jours ->
            item(key = "rappel-$jours") {
                RadioRow(
                    label = if (jours == 0) stringResource(R.string.backup_reminder_off) else stringResource(R.string.backup_reminder_every, jours),
                    selected = s.backupReminderDays == jours,
                    onClick = {
                        scope.launch {
                            container.prefs.setBackupReminderDays(jours)
                            BackupReminderWorker.schedule(context.applicationContext, jours)
                        }
                    },
                )
            }
        }
        item { NoteText(stringResource(R.string.backup_reminder_note)) }
    }
}

/** Nom lisible d'un dossier choisi (« Documents/Finday »), d'après son URI d'arborescence. */
private fun nomDossier(uri: String): String? {
    if (uri.isBlank()) return null
    return runCatching {
        val id = android.provider.DocumentsContract.getTreeDocumentId(Uri.parse(uri))
        val chemin = id.substringAfter(':', id)
        val volume = id.substringBefore(':', "")
        when {
            chemin.isNotBlank() -> chemin
            volume.isNotBlank() -> volume
            else -> id
        }
    }.getOrNull()
}

@Composable
private fun stepLabel(step: BackupStep?): String = stringResource(
    when (step) {
        BackupStep.READING_SMS, null -> R.string.backup_step_reading_sms
        BackupStep.READING_MMS -> R.string.backup_step_reading_mms
        BackupStep.READING_INTERNET -> R.string.backup_step_reading_internet
        BackupStep.RESTORING_INTERNET -> R.string.backup_step_restoring_internet
        BackupStep.RESTORING_MMS -> R.string.backup_step_restoring_mms
        BackupStep.READING_CALLS -> R.string.backup_step_reading_calls
        BackupStep.ENCRYPTING -> R.string.backup_step_encrypting
        BackupStep.WRITING -> R.string.backup_step_writing
        BackupStep.DECRYPTING -> R.string.backup_step_decrypting
        BackupStep.RESTORING_SMS -> R.string.backup_step_restoring_sms
        BackupStep.RESTORING_CALLS -> R.string.backup_step_restoring_calls
        BackupStep.RESTORING_SETTINGS -> R.string.backup_step_restoring_settings
    },
)

@Composable
private fun CheckRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    SettingRow(
        title = label,
        enabled = enabled,
        onClick = { onChange(!checked) },
        // La ligne porte le clic ; la case ne fait qu'afficher l'état (un seul élément annoncé, CDC 20).
        trailing = { Checkbox(checked = checked, onCheckedChange = null, enabled = enabled) },
    )
}

/**
 * Choix de la restauration : mot de passe si le fichier est chiffré,
 * fusion ou remplacement, contenu à reprendre. Le remplacement demande une
 * seconde confirmation : il efface définitivement les données concernées.
 */
@Composable
private fun RestoreDialog(
    summary: BackupSummary,
    smsRole: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String?, RestoreMode, BackupOptions) -> Unit,
) {
    var motDePasse by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(RestoreMode.MERGE) }
    var avecSms by remember { mutableStateOf(true) }
    var avecAppels by remember { mutableStateOf(true) }
    var avecReglages by remember { mutableStateOf(true) }
    var avecMms by remember { mutableStateOf(true) }
    var avecInternet by remember { mutableStateOf(true) }
    var confirmeRemplacement by remember { mutableStateOf(false) }

    if (confirmeRemplacement) {
        AlertDialog(
            onDismissRequest = { confirmeRemplacement = false },
            title = { Text(stringResource(R.string.backup_replace_confirm_title), modifier = Modifier.semantics { heading() }) },
            text = { Text(stringResource(R.string.backup_replace_confirm_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmeRemplacement = false
                    onConfirm(motDePasse.ifEmpty { null }, mode, BackupOptions(avecSms, avecAppels, avecReglages, avecMms, avecInternet))
                }) { Text(stringResource(R.string.backup_replace), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmeRemplacement = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_restore), modifier = Modifier.semantics { heading() }) },
        text = {
            // Défilable : mot de passe, cinq cases et deux modes dépassent l'écran d'un petit téléphone.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (summary.encrypted) {
                    Text(stringResource(R.string.backup_file_encrypted), style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = motDePasse,
                        onValueChange = { motDePasse = it },
                        label = { Text(stringResource(R.string.backup_password)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                } else {
                    Text(
                        stringResource(
                            R.string.backup_file_summary,
                            summary.sms ?: 0,
                            summary.calls ?: 0,
                            summary.createdAt?.let { Dates.full(it) }.orEmpty(),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(Modifier.padding(top = 8.dp))
                RestoreCheck(stringResource(R.string.backup_include_sms), avecSms) { avecSms = it }
                if (avecSms && !smsRole) {
                    Text(
                        stringResource(R.string.backup_restore_sms_role),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (summary.mms != 0) {
                    RestoreCheck(stringResource(R.string.backup_include_mms), avecMms) { avecMms = it }
                }
                if (summary.encrypted || (summary.internet ?: 0) != 0) {
                    RestoreCheck(stringResource(R.string.backup_include_internet), avecInternet) { avecInternet = it }
                }
                RestoreCheck(stringResource(R.string.backup_include_calls), avecAppels) { avecAppels = it }
                RestoreCheck(stringResource(R.string.backup_include_settings), avecReglages) { avecReglages = it }
                Spacer(Modifier.padding(top = 4.dp))
                RestoreModeRow(stringResource(R.string.backup_mode_merge), stringResource(R.string.backup_mode_merge_text), mode == RestoreMode.MERGE) {
                    mode = RestoreMode.MERGE
                }
                RestoreModeRow(stringResource(R.string.backup_mode_replace), stringResource(R.string.backup_mode_replace_text), mode == RestoreMode.REPLACE) {
                    mode = RestoreMode.REPLACE
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = (!summary.encrypted || motDePasse.isNotEmpty()) && (avecSms || avecMms || avecInternet || avecAppels || avecReglages),
                onClick = {
                    if (mode == RestoreMode.REPLACE) {
                        confirmeRemplacement = true
                    } else {
                        onConfirm(motDePasse.ifEmpty { null }, mode, BackupOptions(avecSms, avecAppels, avecReglages, avecMms, avecInternet))
                    }
                },
            ) { Text(stringResource(R.string.backup_restore_action)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun RestoreCheck(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    // Ligne entière cochable, annoncée comme case à cocher (CDC 20).
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun RestoreModeRow(label: String, text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 2.dp),
    ) {
        androidx.compose.material3.RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(top = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
