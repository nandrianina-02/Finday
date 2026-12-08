package com.finday.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.finday.app.BuildConfig
import com.finday.app.R
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.SettingRow
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.update.Release
import com.finday.app.core.update.Updates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Étapes de la mise à jour intégrée, telles que l'écran les montre. */
internal sealed interface UpdateStep {
    data object Idle : UpdateStep
    data object Checking : UpdateStep
    data object UpToDate : UpdateStep
    data object Error : UpdateStep
    data class Available(val release: Release) : UpdateStep
    data class Downloading(val release: Release, val progress: Float) : UpdateStep
    data class DownloadFailed(val release: Release) : UpdateStep
    data class NeedsPermission(val release: Release) : UpdateStep

    /** Déjà téléchargée, pas encore installée : un toucher ouvre l'installation, sans retélécharger. */
    data class Ready(val release: Release) : UpdateStep
}

internal class UpdateState(val scope: CoroutineScope) {
    var step by mutableStateOf<UpdateStep>(UpdateStep.Idle)
}

@Composable
internal fun rememberUpdateState(): UpdateState {
    val scope = rememberCoroutineScope()
    return remember { UpdateState(scope) }
}

/**
 * Recherche manuelle d'une nouvelle version : un geste explicite de
 * l'utilisateur, donc permise même si la vérification automatique est
 * désactivée (CDC 17). Le téléchargement et l'installation restent aussi à
 * son initiative ; Android affiche sa propre confirmation d'installation.
 */
@Composable
internal fun UpdateRow(state: UpdateState) {
    val context = LocalContext.current
    val haptics = rememberHaptics()

    fun verifier() {
        state.step = UpdateStep.Checking
        state.scope.launch {
            val r = Updates.fetch(context.applicationContext)
            state.step = when {
                r == null -> UpdateStep.Error
                r.isNewer -> UpdateStep.Available(r)
                else -> UpdateStep.UpToDate
            }
        }
    }

    // À l'ouverture : une version déjà téléchargée et pas encore installée se propose aussitôt.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (state.step != UpdateStep.Idle) return@LaunchedEffect
        val r = Updates.derniereConnue(context.applicationContext)?.takeIf { it.isNewer } ?: return@LaunchedEffect
        val pret = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Updates.apkPret(context.applicationContext, r) }
        if (pret != null && state.step == UpdateStep.Idle) state.step = UpdateStep.Ready(r)
    }

    fun installer(r: Release) {
        haptics.tap()
        state.step = UpdateStep.Downloading(r, -1f)
        state.scope.launch {
            val apk = Updates.download(context.applicationContext, r) { p -> state.step = UpdateStep.Downloading(r, p) }
            if (apk == null) {
                haptics.reject()
                state.step = UpdateStep.DownloadFailed(r)
                return@launch
            }
            if (!Updates.canInstall(context)) {
                state.step = UpdateStep.NeedsPermission(r)
                Updates.openInstallPermission(context)
                return@launch
            }
            haptics.confirm()
            Updates.install(context, apk)
            // Le fichier reste : si l'installation est remise à plus tard, elle reprend sans téléchargement.
            state.step = UpdateStep.Ready(r)
        }
    }

    when (val etape = state.step) {
        UpdateStep.Idle, UpdateStep.UpToDate, UpdateStep.Error -> SettingRow(
            title = stringResource(R.string.set_update_now),
            subtitle = when (etape) {
                UpdateStep.UpToDate -> stringResource(R.string.set_update_uptodate, BuildConfig.VERSION_NAME)
                UpdateStep.Error -> stringResource(R.string.set_update_error)
                else -> stringResource(R.string.set_about_version, BuildConfig.VERSION_NAME)
            },
            icon = Icons.Outlined.Refresh,
            onClick = { haptics.tap(); verifier() },
        )
        UpdateStep.Checking -> Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FindayLoader(size = 24.dp)
            Spacer(Modifier.width(18.dp))
            Text(stringResource(R.string.set_update_checking), style = MaterialTheme.typography.bodyLarge)
        }
        is UpdateStep.Available -> Disponible(etape.release, null) { installer(etape.release) }
        is UpdateStep.Ready -> Disponible(etape.release, null, pret = true) { installer(etape.release) }
        is UpdateStep.DownloadFailed -> Disponible(etape.release, stringResource(R.string.set_update_download_failed)) { installer(etape.release) }
        is UpdateStep.NeedsPermission -> Disponible(etape.release, stringResource(R.string.set_update_install_permission)) { installer(etape.release) }
        is UpdateStep.Downloading -> Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Text(stringResource(R.string.set_update_available, etape.release.versionName), style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(8.dp))
            if (etape.progress >= 0f) {
                LinearProgressIndicator(progress = { etape.progress }, modifier = Modifier.fillMaxWidth())
                Text(
                    stringResource(R.string.set_update_downloading, (etape.progress * 100).toInt()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    stringResource(R.string.set_update_downloading_unknown),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun Disponible(r: Release, message: String?, pret: Boolean = false, onInstall: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(stringResource(R.string.set_update_available, r.versionName), style = MaterialTheme.typography.bodyLarge)
        if (r.notes.isNotBlank()) {
            Text(
                r.notes,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (message != null) {
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Button(onClick = onInstall, modifier = Modifier.padding(top = 10.dp)) {
            Text(stringResource(if (pret) R.string.set_update_install_ready else R.string.set_update_install))
        }
    }
}
