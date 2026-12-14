package com.finday.app.ui.settings

import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.finday.app.R
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.PermissionRequest
import com.finday.app.core.ui.rememberPermissionState
import com.finday.app.ui.qr.CameraQr
import com.finday.app.ui.qr.Viseur

/**
 * Lecteur plein écran du QR code de liaison affiché par un appareil déjà
 * relié (CDC 17). Quatre états, qui se succèdent : autorisation de la caméra,
 * visée, progression de la liaison, puis l'échec éventuel. La caméra n'est
 * allumée que pendant la visée : elle s'éteint dès qu'un code est lu.
 *
 * [etape] est non nul pendant la liaison (c'est le texte de progression) ;
 * [erreur] est le message d'un échec, à montrer avant de reprendre la visée.
 */
@Composable
internal fun LecteurLiaison(
    etape: String?,
    erreur: String?,
    onLu: (String) -> Unit,
    onReessayer: () -> Unit,
    onFermer: () -> Unit,
) {
    // Demandée seulement ici, au moment où la caméra sert (CDC 2).
    val camera = rememberPermissionState(arrayOf(Manifest.permission.CAMERA))
    val vise = camera.granted && etape == null && erreur == null
    Dialog(
        onDismissRequest = onFermer,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Box(Modifier.fillMaxSize()) {
                when {
                    !camera.granted -> PermissionRequest(
                        icon = Icons.Outlined.QrCodeScanner,
                        title = stringResource(R.string.internet_liaison_camera_title),
                        text = stringResource(R.string.internet_liaison_camera_text),
                        state = camera,
                    )
                    etape != null -> Row(Modifier.align(Alignment.Center).padding(horizontal = 32.dp)) {
                        FindayLoader(size = 28.dp)
                        Spacer(Modifier.width(16.dp))
                        Text(etape, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.align(Alignment.CenterVertically))
                    }
                    erreur != null -> Column(Modifier.align(Alignment.Center).padding(horizontal = 32.dp)) {
                        Text(stringResource(R.string.internet_liaison_echec_title), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        Text(erreur, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = onReessayer) { Text(stringResource(R.string.common_retry)) }
                    }
                    else -> Box(Modifier.fillMaxSize().background(FindayTheme.colors.photoBackdrop)) {
                        CameraQr(onRead = onLu)
                        Viseur(Modifier.fillMaxSize())
                        Text(
                            stringResource(R.string.internet_liaison_consigne),
                            style = MaterialTheme.typography.bodyMedium,
                            color = FindayTheme.colors.onPhoto,
                            modifier = Modifier.align(Alignment.BottomStart).safeDrawingPadding().padding(bottom = 32.dp, start = 24.dp, end = 24.dp),
                        )
                    }
                }
                IconButton(
                    onClick = onFermer,
                    enabled = etape == null,
                    modifier = Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(4.dp),
                ) {
                    Icon(
                        Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.common_close),
                        tint = if (vise) FindayTheme.colors.onPhoto else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
