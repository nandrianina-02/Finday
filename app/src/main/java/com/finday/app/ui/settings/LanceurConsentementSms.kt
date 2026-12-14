package com.finday.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.core.log.Journal
import com.finday.app.unichat.ConsentementSms

/**
 * Lance la fenêtre d'Android qui demande l'accord pour transmettre le SMS de
 * vérification à Finday ([ConsentementSms]). Posé une fois à la racine de
 * l'interface : l'activation peut se poursuivre pendant l'accueil comme dans
 * les réglages. La collecte ne se fait qu'écran visible : une fenêtre arrivée
 * Finday en arrière-plan s'ouvre au retour.
 */
@Composable
fun LanceurConsentementSms() {
    val demande by ConsentementSms.demande.collectAsStateWithLifecycle()
    val lanceur = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        ConsentementSms.resultat(r.resultCode, r.data)
    }
    LaunchedEffect(demande) {
        val intention = demande ?: return@LaunchedEffect
        ConsentementSms.lancee()
        runCatching { lanceur.launch(intention) }
            .onFailure { e -> Journal.event("code_sms", "fenêtre de consentement : " + e.javaClass.simpleName) }
    }
}
