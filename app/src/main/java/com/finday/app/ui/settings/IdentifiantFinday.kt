package com.finday.app.ui.settings

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Actions
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.SettingRow
import com.finday.app.core.ui.SwitchRow
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.ui.qr.qrBitmap
import com.finday.app.unichat.CompteFinday
import com.finday.app.unichat.Resultat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * « Mon identifiant Finday » : le nom d'utilisateur du compte, à copier, partager
 * ou montrer en QR code. C'est ainsi qu'un compte sans numéro (téléphone sans
 * carte SIM) se fait trouver, puisque la découverte des contacts passe par le numéro.
 * Le réglage « trouvable par e-mail » est ici aussi : il décide du second moyen d'être trouvé.
 */
@Composable
internal fun IdentifiantFinday(pseudo: String) {
    val context = LocalContext.current
    val internet = context.app.internet
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val trouvableEmail by internet.trouvableParEmail.collectAsStateWithLifecycle()
    var qrOuvert by remember { mutableStateOf(false) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var enCours by remember { mutableStateOf(false) }
    val identifiant = CompteFinday.affiche(pseudo)

    fun copier() {
        haptics.confirm()
        Actions.copy(context, identifiant)
    }

    fun partager() {
        haptics.tap()
        Actions.shareText(context, context.getString(R.string.internet_id_partage, identifiant, CompteFinday.LIEN_TELECHARGEMENT))
    }

    Column {
        SettingRow(
            title = stringResource(R.string.internet_id_titre),
            subtitle = identifiant,
            icon = Icons.Outlined.AlternateEmail,
            onClick = { qrOuvert = true },
            trailing = {
                Row {
                    IconButton(onClick = { copier() }) { Icon(Icons.Outlined.ContentCopy, stringResource(R.string.common_copy)) }
                    IconButton(onClick = { partager() }) { Icon(Icons.Outlined.Share, stringResource(R.string.common_share)) }
                }
            },
        )
        trouvableEmail?.let { actuel ->
            SwitchRow(
                title = stringResource(R.string.internet_trouvable_email),
                subtitle = stringResource(if (actuel) R.string.internet_trouvable_email_oui else R.string.internet_trouvable_email_non),
                checked = actuel,
                enabled = !enCours,
                onChange = { voulu ->
                    enCours = true
                    erreur = null
                    scope.launch {
                        when (val r = internet.reglerTrouvableParEmail(voulu)) {
                            Resultat.Reussi -> Unit
                            is Resultat.Echec -> {
                                haptics.reject()
                                erreur = r.message
                            }
                        }
                        enCours = false
                    }
                },
            )
            erreur?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
        }
    }

    if (qrOuvert) {
        QrIdentifiant(identifiant = identifiant, pseudo = pseudo, onCopier = { copier() }, onPartager = { partager() }, onFermer = { qrOuvert = false })
    }
}

/** Le QR code de l'identifiant, noir sur blanc comme celui des contacts : le contraste maximal se lit le mieux. */
@Composable
private fun QrIdentifiant(identifiant: String, pseudo: String, onCopier: () -> Unit, onPartager: () -> Unit, onFermer: () -> Unit) {
    var image by remember(pseudo) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(pseudo) {
        image = withContext(Dispatchers.Default) { CompteFinday.contenuQr(pseudo)?.let { qrBitmap(it, 720) } }
    }
    AlertDialog(
        onDismissRequest = onFermer,
        title = { Text(stringResource(R.string.internet_id_qr_titre), modifier = Modifier.semantics { heading() }) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .widthIn(max = 260.dp)
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(FindayTheme.colors.qrBackground)
                        .padding(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val b = image
                    if (b == null) {
                        FindayLoader()
                    } else {
                        Image(
                            bitmap = b.asImageBitmap(),
                            contentDescription = stringResource(R.string.internet_id_qr_description, identifiant),
                            // Pas de lissage : les modules du code restent nets.
                            filterQuality = FilterQuality.None,
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(identifiant, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.internet_id_qr_aide),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onCopier) { Text(stringResource(R.string.common_copy)) }
                    TextButton(onClick = onPartager) { Text(stringResource(R.string.common_share)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onFermer) { Text(stringResource(R.string.common_close)) } },
    )
}
