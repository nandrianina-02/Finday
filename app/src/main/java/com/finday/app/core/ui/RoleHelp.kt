package com.finday.app.core.ui

import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.finday.app.R
import com.finday.app.core.system.Roles

/**
 * Explication quand Finday n'a pas obtenu le rôle demandé (CDC 2).
 *
 * Depuis Android 13, une application installée par un fichier APK (hors
 * magasin) voit certains réglages sensibles « restreints » : le choix comme
 * application SMS ou Téléphone par défaut est alors refusé d'office, avec un
 * simple avis « Paramètre restreint ». Le déblocage se fait dans la page de
 * l'application, menu en haut à droite, « Autoriser les paramètres
 * restreints ». Placé une seule fois à la racine de l'interface.
 */
@Composable
fun RoleHelpHost() {
    val context = LocalContext.current
    var aide by remember { mutableStateOf<String?>(null) }

    LifecycleResumeEffect(Unit) {
        val kind = Roles.pending.value
        if (kind != null) {
            Roles.pending.value = null
            if (Build.VERSION.SDK_INT >= 33 && !Roles.isHeld(context, kind)) aide = kind
        }
        onPauseOrDispose { }
    }

    val kind = aide ?: return
    AlertDialog(
        onDismissRequest = { aide = null },
        title = {
            Text(stringResource(if (kind == Roles.SMS) R.string.role_help_title_sms else R.string.role_help_title_dialer))
        },
        text = {
            Column {
                Text(stringResource(R.string.role_help_intro))
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.role_help_steps), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.role_help_store),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                aide = null
                openAppSettings(context)
            }) { Text(stringResource(R.string.role_help_open)) }
        },
        dismissButton = { TextButton(onClick = { aide = null }) { Text(stringResource(R.string.common_close)) } },
    )
}
