package com.finday.app.ui.qr

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.ui.navigation.Routes
import com.finday.app.unichat.AdresseInterne
import com.finday.app.unichat.CompteFinday
import com.finday.app.unichat.ResultatCherche
import com.finday.app.unichat.donnees.CarteProfil

private sealed interface EtatCompteQr {
    data object Recherche : EtatCompteQr
    data class Trouve(val carte: CarteProfil) : EtatCompteQr
    data class Echec(val message: String) : EtatCompteQr
}

/**
 * QR code d'un compte Finday (format de [CompteFinday]) : le nom d'utilisateur
 * lu est cherché sur le serveur, puis la personne trouvée est montrée avant
 * d'ouvrir la discussion. Un QR vient d'un tiers : rien ne s'ouvre sans cette étape.
 */
@Composable
internal fun DialogueCompteQr(pseudo: String, onRescan: () -> Unit) {
    val context = LocalContext.current
    val c = context.app
    val nav = LocalNavigator.current
    val haptics = rememberHaptics()
    var etat by remember(pseudo) { mutableStateOf<EtatCompteQr>(EtatCompteQr.Recherche) }

    LaunchedEffect(pseudo) {
        etat = EtatCompteQr.Recherche
        etat = when (val r = c.internet.chercherComptes("@$pseudo")) {
            is ResultatCherche.Trouves -> r.cartes.firstOrNull()?.let { EtatCompteQr.Trouve(it) }
                ?: EtatCompteQr.Echec(context.getString(R.string.internet_qr_compte_rien))
            is ResultatCherche.Echec -> EtatCompteQr.Echec(r.message)
        }
    }

    AlertDialog(
        onDismissRequest = onRescan,
        title = { Text(stringResource(R.string.internet_qr_compte_titre)) },
        text = {
            when (val e = etat) {
                EtatCompteQr.Recherche -> Row(verticalAlignment = Alignment.CenterVertically) {
                    FindayLoader(size = 24.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(CompteFinday.affiche(pseudo), style = MaterialTheme.typography.bodyLarge)
                }
                is EtatCompteQr.Trouve -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(e.carte.nom, style = MaterialTheme.typography.titleMedium)
                    Text(CompteFinday.affiche(e.carte.pseudo ?: pseudo), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is EtatCompteQr.Echec -> Column {
                    Text(e.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(4.dp))
                }
            }
        },
        confirmButton = {
            val e = etat
            if (e is EtatCompteQr.Trouve) {
                TextButton(onClick = {
                    haptics.confirm()
                    // Même règle que « Nouveau message » : un compte déjà joint par son numéro rouvre son fil habituel.
                    val adresse = c.internet.numerosDe(e.carte.id).firstOrNull() ?: AdresseInterne.compte(e.carte.id)
                    nav.controller.navigate("conversation/0?address=${Uri.encode(adresse)}&body=") {
                        popUpTo(Routes.QR) { inclusive = true }
                    }
                }) { Text(stringResource(R.string.internet_qr_compte_ouvrir)) }
            }
        },
        dismissButton = { TextButton(onClick = onRescan) { Text(stringResource(R.string.contact_qr_again)) } },
    )
}
