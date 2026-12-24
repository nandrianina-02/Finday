package com.finday.app.ui.settings

import androidx.compose.material.icons.rounded.SystemUpdate
import com.finday.app.core.update.Updates
import com.finday.app.core.ui.SwitchRow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.AppSettingsAlt
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil.imageLoader
import com.finday.app.BuildConfig
import com.finday.app.R
import com.finday.app.core.system.Distribution
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.SettingRow
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.ui.navigation.SettingsSections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Stockage (CDC 15, 16) : cache et base de Finday, distincts des données d'Android. */
@OptIn(coil.annotation.ExperimentalCoilApi::class)
@Composable
internal fun StorageSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cache by remember { mutableLongStateOf(-1L) }
    var images by remember { mutableLongStateOf(-1L) }
    var base by remember { mutableLongStateOf(-1L) }
    var recalcul by remember { mutableIntStateOf(0) }
    val videOk = stringResource(R.string.set_cache_cleared)

    LaunchedEffect(recalcul) {
        withContext(Dispatchers.IO) {
            cache = dirSize(context.cacheDir)
            images = context.imageLoader.diskCache?.size ?: 0L
            val db = context.getDatabasePath("finday.db")
            base = listOf("", "-wal", "-shm").sumOf { java.io.File(db.path + it).let { f -> if (f.exists()) f.length() else 0L } }
        }
    }

    fun taille(v: Long) = if (v < 0) "…" else formatSize(context, v)

    SectionScaffold(stringResource(R.string.set_storage)) {
        item { SectionHeader(stringResource(R.string.set_storage_finday)) }
        item {
            SettingRow(
                title = stringResource(R.string.set_storage_cache),
                subtitle = taille(cache),
                icon = Icons.Rounded.CleaningServices,
            )
        }
        item {
            SettingRow(
                title = stringResource(R.string.set_storage_images),
                subtitle = taille(images),
                icon = Icons.Rounded.Image,
            )
        }
        item {
            SettingRow(
                title = stringResource(R.string.set_storage_db),
                subtitle = taille(base),
                icon = Icons.Rounded.Storage,
            )
        }
        item {
            SettingRow(
                title = stringResource(R.string.set_cache_clear),
                subtitle = stringResource(R.string.set_cache_clear_text),
                // Sans icône, le titre sortait de l'alignement des lignes au-dessus.
                icon = Icons.Rounded.DeleteSweep,
                onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            context.imageLoader.diskCache?.clear()
                            context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                        }
                        context.imageLoader.memoryCache?.clear()
                        Toast.makeText(context, videOk, Toast.LENGTH_SHORT).show()
                        recalcul++
                    }
                },
            )
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_storage_android)) }
        item { NoteText(stringResource(R.string.set_storage_android_text)) }
    }
}

/** À propos, confidentialité, aide et dépannage (CDC 15, 17, 25). */
@Composable
internal fun AboutSection() {
    val context = LocalContext.current
    val container = context.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    var confirmeReset by remember { mutableStateOf(false) }
    var batterieOk by remember { mutableStateOf(Reliability.isIgnoringBatteryOptimizations(context)) }
    LifecycleResumeEffect(Unit) {
        batterieOk = Reliability.isIgnoringBatteryOptimizations(context)
        onPauseOrDispose { }
    }
    val fabricant = remember { Reliability.manufacturerWithAutostart() }
    val enregistre = stringResource(R.string.set_log_saved)
    val resetOk = stringResource(R.string.set_prefs_reset_done)

    // Export manuel du journal technique, sans aucun envoi automatique (CDC 17).
    val sauverJournal = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(Journal.export(BuildConfig.VERSION_NAME).toByteArray()) }
                    }.isSuccess
                }
                if (ok) Toast.makeText(context, enregistre, Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (confirmeReset) {
        ConfirmDialog(
            title = stringResource(R.string.set_prefs_reset),
            text = stringResource(R.string.set_prefs_reset_text),
            confirmLabel = stringResource(R.string.set_reset),
            onConfirm = {
                scope.launch {
                    container.prefs.reset()
                    com.finday.app.core.prefs.TravauxReglages.replanifier(context)
                    Toast.makeText(context, resetOk, Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { confirmeReset = false },
        )
    }

    val s by container.prefs.settings.collectAsStateWithLifecycle(com.finday.app.core.prefs.Settings())
    val maj = rememberUpdateState()

    SectionScaffold(stringResource(R.string.set_about)) {
        item {
            SettingRow(
                title = stringResource(R.string.app_name),
                subtitle = stringResource(R.string.set_about_version, BuildConfig.VERSION_NAME),
                icon = Icons.Rounded.Info,
            )
        }
        item {
            SettingRow(
                title = stringResource(R.string.chg_title),
                subtitle = stringResource(R.string.chg_hint),
                icon = Icons.Rounded.History,
                onClick = { nav.settings(SettingsSections.CHANGELOG) },
            )
        }
        item {
            // Attribution exigée par la licence CC BY 4.0 des animations Noto.
            SettingRow(
                title = stringResource(R.string.set_about_credits),
                subtitle = stringResource(R.string.set_about_credits_text),
                icon = Icons.Rounded.EmojiEmotions,
            )
        }
        item { ListDivider() }
        if (com.finday.app.BuildConfig.MISE_A_JOUR_INTEGREE) {
            // Mises à jour (distribution en APK) : vérification active par défaut, désactivable ici ; elle n'envoie rien sur la personne.
            item { SectionHeader(stringResource(R.string.set_update_section)) }
            item {
                SwitchRow(
                    title = stringResource(R.string.set_update_auto),
                    subtitle = stringResource(R.string.set_update_auto_text),
                    checked = s.updateCheck,
                    icon = Icons.Rounded.SystemUpdate,
                    onChange = { v ->
                        scope.launch {
                            container.prefs.setUpdateCheck(v)
                            Updates.schedule(context.applicationContext, v)
                        }
                    },
                )
            }
            // Canal de test : chaque construction, avant validation. Les autres téléphones
            // restent sur les versions validées (Updates, canal « stable »).
            if (!context.packageName.endsWith(".test")) {
                item {
                    var versionsTest by remember { mutableStateOf(Updates.versionsDeTest(context)) }
                    SwitchRow(
                        title = stringResource(R.string.set_update_test),
                        subtitle = stringResource(R.string.set_update_test_text),
                        checked = versionsTest,
                        icon = Icons.Rounded.Science,
                        onChange = { v ->
                            versionsTest = v
                            Updates.setVersionsDeTest(context.applicationContext, v)
                            // L'état affiché venait de l'autre canal : nouvelle recherche à faire.
                            maj.step = UpdateStep.Idle
                        },
                    )
                }
            }
            item { UpdateRow(maj) }
            item { ListDivider() }
        }
        item { SectionHeader(stringResource(R.string.set_privacy_policy)) }
        item {
            // Google Play exige la politique de confidentialité dans l'application elle-même.
            SettingRow(
                title = stringResource(R.string.set_privacy_local),
                subtitle = stringResource(R.string.set_privacy_local_text),
                icon = Icons.Rounded.Shield,
                onClick = { com.finday.app.core.ui.Actions.openUrl(context, Distribution.POLITIQUE) },
            )
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.set_help)) }
        item {
            SettingRow(
                title = stringResource(R.string.set_battery),
                subtitle = stringResource(if (batterieOk) R.string.set_battery_ok else R.string.set_battery_text),
                icon = Icons.Rounded.BatteryAlert,
                onClick = { Reliability.openBatterySettings(context) },
            )
        }
        if (fabricant != null) {
            item {
                SettingRow(
                    title = stringResource(R.string.set_autostart),
                    subtitle = stringResource(R.string.set_autostart_text, fabricant),
                    icon = Icons.Rounded.PlayCircleOutline,
                    onClick = { Reliability.openAutostartSettings(context) },
                )
            }
        }
        item {
            SettingRow(
                title = stringResource(R.string.set_log_share),
                subtitle = stringResource(R.string.set_log_text),
                icon = Icons.Rounded.Share,
                onClick = {
                    val envoi = Intent(Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, "Finday ${BuildConfig.VERSION_NAME}")
                        .putExtra(Intent.EXTRA_TEXT, Journal.export(BuildConfig.VERSION_NAME))
                    safeStart(context, Intent.createChooser(envoi, null))
                },
            )
        }
        item {
            SettingRow(
                title = stringResource(R.string.set_log_save),
                icon = Icons.Rounded.SaveAlt,
                onClick = { sauverJournal.launch("finday-journal.txt") },
            )
        }
        item {
            SettingRow(
                title = stringResource(R.string.set_android_app_settings),
                // Même icône que la ligne identique de Autorisations et applications par défaut.
                icon = Icons.Rounded.AppSettingsAlt,
                onClick = { com.finday.app.core.ui.openAppSettings(context) },
            )
        }
        item { ListDivider() }
        item {
            SettingRow(
                title = stringResource(R.string.set_prefs_reset),
                subtitle = stringResource(R.string.set_prefs_reset_hint),
                icon = Icons.Rounded.RestartAlt,
                onClick = { confirmeReset = true },
            )
        }
    }
}
