package com.finday.app.ui.enregistrements

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.util.Dates
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Point rouge et durée de l'enregistrement en cours, dans l'écran d'appel : la
 * personne doit toujours voir qu'un enregistrement est actif. Le point
 * s'estompe lentement, sans mouvement, pour rester visible sans distraire.
 */
@Composable
fun IndicateurEnregistrement(depuis: Long, modifier: Modifier = Modifier) {
    val maintenant by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1000)
        }
    }
    val alpha by rememberInfiniteTransition(label = "voyant_enregistrement").animateFloat(
        initialValue = 1f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "voyant_alpha",
    )
    val libelle = stringResource(R.string.enreg_en_cours, Dates.chrono(((maintenant - depuis) / 1000).coerceAtLeast(0)))
    val description = stringResource(R.string.enreg_voyant)
    Row(modifier.semantics { contentDescription = description }, verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Box(
            Modifier.size(10.dp).alpha(alpha).background(FindayTheme.colors.callDecline, CircleShape),
        )
        Spacer(Modifier.width(8.dp))
        Text(libelle, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * Bouton « Enregistrer » ou, pendant l'enregistrement, voyant avec durée et
 * « Arrêter ». [explication] dit ce qui est réellement enregistré : rien n'est
 * promis au-delà.
 */
@Composable
fun BoutonEnregistrement(
    actif: Boolean,
    depuis: Long,
    explication: Int,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            // Inactif (appel pas encore décroché) : estompé comme les commandes voisines de l'écran
            // d'appel, sinon le bouton paraissait actif et le toucher ne faisait rien.
            modifier = Modifier.alpha(if (enabled) 1f else 0.38f),
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (actif) {
                    IndicateurEnregistrement(depuis)
                    Spacer(Modifier.width(12.dp))
                    Icon(Icons.Rounded.Stop, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.enreg_arreter), style = MaterialTheme.typography.labelLarge)
                } else {
                    Icon(Icons.Rounded.FiberManualRecord, null, tint = FindayTheme.colors.callDecline, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.enreg_enregistrer), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (actif) {
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(explication),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Commande « Enregistrer / Arrêter » d'un écran d'appel. Au premier usage, une
 * boîte rappelle qu'il faut prévenir son correspondant (formulation neutre) et,
 * pour un appel téléphonique, ce que le micro peut réellement capter ; puis le
 * micro est demandé si besoin. Rend la fonction à appeler au toucher du bouton.
 *
 * [demarrer] lance l'enregistrement et rend faux s'il n'a pas pu démarrer.
 */
@Composable
fun rememberBasculeEnregistrement(gsm: Boolean, cle: String, demarrer: () -> Boolean): () -> Unit {
    val context = LocalContext.current
    val container = context.app
    val scope = rememberCoroutineScope()
    var avertissement by remember { mutableStateOf(false) }

    val lancer: () -> Unit = {
        if (!demarrer()) Toast.makeText(context, R.string.enreg_echec, Toast.LENGTH_LONG).show()
    }
    val demande = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { accorde ->
        if (accorde) lancer() else Toast.makeText(context, R.string.enreg_micro_refuse, Toast.LENGTH_LONG).show()
    }
    val suite: () -> Unit = {
        if (container.enregistreur.microAccorde()) lancer() else demande.launch(Manifest.permission.RECORD_AUDIO)
    }

    if (avertissement) {
        AvertissementEnregistrement(
            gsm = gsm,
            onContinuer = {
                avertissement = false
                scope.launch { container.prefs.setEnregistrementAvertiVu(true) }
                suite()
            },
            onAnnuler = { avertissement = false },
        )
    }

    return {
        if (container.enregistreur.enCoursPour(cle)) {
            container.enregistreur.arreter()
        } else {
            scope.launch {
                if (container.prefs.current().enregistrementAvertiVu) suite() else avertissement = true
            }
        }
    }
}

/** Rappel à lire une fois avant le premier enregistrement ; aussi affiché à l'activation du mode automatique. */
@Composable
fun AvertissementEnregistrement(gsm: Boolean, onContinuer: () -> Unit, onAnnuler: () -> Unit) {
    AlertDialog(
        onDismissRequest = onAnnuler,
        title = { Text(stringResource(R.string.enreg_avert_titre)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.enreg_avert_texte))
                if (gsm) Text(stringResource(R.string.enreg_avert_gsm))
            }
        },
        confirmButton = { TextButton(onClick = onContinuer) { Text(stringResource(R.string.enreg_avert_continuer)) } },
        dismissButton = { TextButton(onClick = onAnnuler) { Text(stringResource(R.string.common_cancel)) } },
    )
}
