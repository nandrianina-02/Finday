package com.finday.app.appels

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Avatar
import com.finday.app.core.util.Dates
import kotlinx.coroutines.delay

/**
 * Écran d'un appel Internet : appel entrant (accepter, refuser), appel
 * sortant, appel en cours (durée, micro, haut-parleur, raccrocher) et issue
 * de l'appel. L'état vient de [GestionnaireAppels].
 */
@Composable
fun EcranAppel(onFinish: () -> Unit, repondreAuto: Boolean = false) {
    val appel by LocalContext.current.app.appels.appel.collectAsStateWithLifecycle()

    // L'écran se ferme quand l'appel disparaît ; s'il n'y a jamais eu d'appel (écran rouvert trop tard), tout de suite.
    LaunchedEffect(appel == null) {
        if (appel == null) onFinish()
    }

    Surface(color = FindayTheme.colors.callBackground, contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxSize()) {
        val a = appel
        if (a != null) {
            AnimatedContent(
                targetState = a.etat to a.accepte,
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                label = "ecran_appel_internet",
            ) { (etat, _) ->
                Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    when {
                        etat == EtatAppel.ENTRANT && !a.accepte -> Entrant(a, repondreAuto)
                        else -> EnCours(a.copy(etat = etat))
                    }
                }
            }
        }
    }
}

@Composable
private fun Entete(a: AppelInternet, statut: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(statut, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        Avatar(name = a.nom, key = a.utilisateurId, size = 112.dp)
        Spacer(Modifier.height(18.dp))
        Text(a.nom, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
            Spacer(Modifier.size(6.dp))
            Text(
                stringResource(R.string.appel_chiffre),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Action(icone: ImageVector, libelle: String, fond: Color, contenu: Color, taille: Dp = 72.dp, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(onClick = onClick, shape = CircleShape, color = fond, contentColor = contenu, modifier = Modifier.size(taille)) {
            Box(contentAlignment = Alignment.Center) { Icon(icone, contentDescription = libelle, modifier = Modifier.size(taille * 0.42f)) }
        }
        Spacer(Modifier.height(8.dp))
        Text(libelle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.clearAndSetSemantics { })
    }
}

@Composable
private fun Entrant(a: AppelInternet, repondreAuto: Boolean) {
    val context = LocalContext.current
    val gestionnaire = context.app.appels
    var explication by remember { mutableStateOf(false) }
    // « Répondre » touché dans la notification : même chemin que le bouton, micro compris.
    LaunchedEffect(repondreAuto) {
        if (repondreAuto) {
            if (microAccorde(context)) gestionnaire.accepter() else explication = true
        }
    }
    val demande = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { accorde ->
        if (accorde) {
            gestionnaire.accepter()
        } else {
            Toast.makeText(context, R.string.appel_micro_refuse, Toast.LENGTH_LONG).show()
        }
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(56.dp))
        Entete(a, stringResource(R.string.appel_entrant))
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth().padding(horizontal = 40.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            Action(Icons.Rounded.CallEnd, stringResource(R.string.appel_refuser), FindayTheme.colors.callDecline, Color.White) { gestionnaire.refuser() }
            Action(Icons.Rounded.Call, stringResource(R.string.appel_accepter), FindayTheme.colors.callAccept, Color.White) {
                if (microAccorde(context)) gestionnaire.accepter() else explication = true
            }
        }
        Spacer(Modifier.height(48.dp))
    }
    if (explication) {
        ExplicationMicro(
            onContinuer = {
                explication = false
                demande.launch(Manifest.permission.RECORD_AUDIO)
            },
            onAnnuler = { explication = false },
        )
    }
}

@Composable
private fun EnCours(a: AppelInternet) {
    val gestionnaire = LocalContext.current.app.appels
    val maintenant by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1000)
        }
    }
    val statut = when {
        a.etat == EtatAppel.EN_COURS && a.connecteLe != null -> Dates.chrono(((maintenant - a.connecteLe) / 1000).coerceAtLeast(0))
        a.etat == EtatAppel.SORTANT -> stringResource(R.string.appel_sortant)
        a.etat == EtatAppel.SONNE -> stringResource(R.string.appel_sonne)
        a.etat == EtatAppel.ENTRANT -> stringResource(R.string.appel_connexion)
        a.etat == EtatAppel.TERMINE -> stringResource(R.string.appel_termine)
        a.etat == EtatAppel.REFUSE -> stringResource(R.string.appel_refuse)
        a.etat == EtatAppel.OCCUPE -> stringResource(R.string.appel_occupe)
        else -> stringResource(R.string.appel_echec)
    }
    val actif = !a.etat.termine
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(56.dp))
        Entete(a, statut)
        Spacer(Modifier.weight(1f))
        if (actif) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 40.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                val neutre = MaterialTheme.colorScheme.surfaceVariant
                val choisi = MaterialTheme.colorScheme.primary
                Action(
                    if (a.microCoupe) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                    stringResource(if (a.microCoupe) R.string.appel_micro_coupe else R.string.appel_micro),
                    if (a.microCoupe) choisi else neutre,
                    if (a.microCoupe) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    taille = 64.dp,
                ) { gestionnaire.couperMicro(!a.microCoupe) }
                Action(
                    Icons.Rounded.VolumeUp,
                    stringResource(R.string.appel_haut_parleur),
                    if (a.hautParleur) choisi else neutre,
                    if (a.hautParleur) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    taille = 64.dp,
                ) { gestionnaire.hautParleur(!a.hautParleur) }
            }
            Spacer(Modifier.height(32.dp))
            Action(Icons.Rounded.CallEnd, stringResource(R.string.appel_raccrocher), FindayTheme.colors.callDecline, Color.White) { gestionnaire.raccrocher() }
        }
        Spacer(Modifier.height(48.dp))
    }
}

@Composable
private fun ExplicationMicro(onContinuer: () -> Unit, onAnnuler: () -> Unit) {
    AlertDialog(
        onDismissRequest = onAnnuler,
        title = { Text(stringResource(R.string.appel_micro_titre)) },
        text = { Text(stringResource(R.string.appel_micro_texte)) },
        confirmButton = { TextButton(onClick = onContinuer) { Text(stringResource(R.string.appel_micro_continuer)) } },
        dismissButton = { TextButton(onClick = onAnnuler) { Text(stringResource(R.string.common_cancel)) } },
    )
}

private fun microAccorde(contexte: android.content.Context): Boolean =
    ContextCompat.checkSelfPermission(contexte, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/**
 * Bouton « Appel Internet » d'une conversation : explique à quoi sert le
 * micro avant la première demande d'autorisation, puis lance l'appel et ouvre
 * l'écran d'appel. Rend la fonction à appeler avec (compte, nom).
 */
@Composable
fun rememberAppelInternet(): (String, String) -> Unit {
    val context = LocalContext.current
    var explique by remember { mutableStateOf<Pair<String, String>?>(null) }
    var enAttente by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun lancer(cible: Pair<String, String>) {
        if (context.app.appels.appeler(cible.first, cible.second)) {
            context.startActivity(Intent(context, AppelActivity::class.java))
        } else {
            Toast.makeText(context, R.string.appel_ligne_occupee, Toast.LENGTH_SHORT).show()
        }
    }

    val demande = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { accorde ->
        val cible = enAttente
        enAttente = null
        if (accorde && cible != null) lancer(cible) else Toast.makeText(context, R.string.appel_micro_refuse, Toast.LENGTH_LONG).show()
    }
    explique?.let { cible ->
        ExplicationMicro(
            onContinuer = {
                explique = null
                enAttente = cible
                demande.launch(Manifest.permission.RECORD_AUDIO)
            },
            onAnnuler = { explique = null },
        )
    }
    return { id, nom ->
        if (microAccorde(context)) lancer(id to nom) else explique = id to nom
    }
}
