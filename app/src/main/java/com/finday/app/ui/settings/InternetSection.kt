package com.finday.app.ui.settings

import androidx.compose.material.icons.outlined.Computer
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.provider.Telephony
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import com.finday.app.appels.NotificationsAppel
import com.finday.app.core.system.Perms
import com.finday.app.core.system.Roles
import com.finday.app.unichat.ConsentementSms
import com.finday.app.unichat.donnees.normaliserTelephone
import com.finday.app.unichat.nombreSimActives
import com.finday.app.unichat.numerosSim
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.NotificationsActive
import com.finday.app.unichat.DiagnosticNotifications
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.ScreenLockPortrait
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SettingRow
import com.finday.app.core.ui.SwitchRow
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.core.util.changes
import com.finday.app.unichat.EtatCompte
import com.finday.app.unichat.codeRecu
import com.finday.app.unichat.numeroSim
import com.finday.app.unichat.Resultat
import com.finday.app.sync.EtatSync
import com.finday.app.unichat.donnees.EtatChiffrement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flow
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.flow.merge
import com.finday.app.core.ui.ChampCode
import com.finday.app.unichat.CodesVerification
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Messagerie Internet, partagée avec UniChat. Désactivée par défaut : sans
 * elle, Finday reste entièrement locale (CDC 17). Une fois activée, on écrit
 * par Internet aux contacts qui utilisent Finday ou UniChat, et par SMS aux
 * autres, dans les mêmes conversations.
 */
@Composable
internal fun InternetSection() {
    val context = LocalContext.current
    val c = context.app
    val internet = c.internet
    val nav = com.finday.app.ui.navigation.LocalNavigator.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val etat by internet.etat.collectAsStateWithLifecycle()
    val chiffrement by internet.chiffrement.collectAsStateWithLifecycle()
    val clePerdue by internet.cleSessionPerdue.collectAsStateWithLifecycle()
    val joignables by internet.contactsInternet.collectAsStateWithLifecycle()
    var enCours by remember { mutableStateOf(false) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var confirmeDeconnexion by remember { mutableStateOf(false) }
    // Discussions gardées d'un compte déconnecté ou ancien : on peut les effacer pour faire de la place.
    val anciennes by remember { internet.nombreDiscussionsArchivees() }.collectAsStateWithLifecycle(0)
    var confirmeAnciennes by remember { mutableStateOf(false) }
    // Suppression du compte : le serveur exige la recopie du nom d'utilisateur.
    var suppressionOuverte by remember { mutableStateOf(false) }
    var notifications by remember { mutableStateOf(internet.notificationsActivees()) }
    // Réveil d'essai : son résultat s'affiche dans un dialogue, une cause par cas.
    var essaiEnCours by remember { mutableStateOf(false) }
    var diagnostic by remember { mutableStateOf<DiagnosticNotifications?>(null) }
    // Plein écran des appels : relu au retour du réglage d'Android.
    var pleinEcran by remember { mutableStateOf(NotificationsAppel.peutPleinEcran(context)) }
    val lanceurPleinEcran = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        pleinEcran = NotificationsAppel.peutPleinEcran(context)
    }
    val syncActive by c.findayWeb.syncActive.collectAsStateWithLifecycle()
    val configFinday by c.findayWeb.config.collectAsStateWithLifecycle()
    val derniereSync by c.findayWeb.derniereSync.collectAsStateWithLifecycle()
    val etatSync by c.sync.etat.collectAsStateWithLifecycle(EtatSync.INACTIVE)
    var consentement by remember { mutableStateOf(false) }
    var confirmeEffacement by remember { mutableStateOf(false) }
    var effacementEchoue by remember { mutableStateOf(false) }
    var navigateurRelie by remember { mutableStateOf(false) }
    // Le lecteur de QR sert deux liaisons : recevoir les clés (A_RELIER) ou les donner à un navigateur.
    var modeDonneur by remember { mutableStateOf(false) }
    var avertirLiaison by remember { mutableStateOf(false) }
    // Sessions du compte : un navigateur relié par erreur se déconnecte ici.
    var appareils by remember { mutableStateOf<List<com.finday.app.unichat.donnees.AppareilConnecte>?>(null) }
    var erreurAppareils by remember { mutableStateOf(false) }
    var aDeconnecter by remember { mutableStateOf<com.finday.app.unichat.donnees.AppareilConnecte?>(null) }
    LaunchedEffect(etat is EtatCompte.Connecte, navigateurRelie) {
        if (etat is EtatCompte.Connecte) {
            internet.api { appareilsConnectes() }
                .onSuccess { appareils = it.appareils; erreurAppareils = false }
                .onFailure { erreurAppareils = true }
        }
    }
    var confirmeCles by remember { mutableStateOf(false) }
    // Le serveur n'accepte de nouvelles clés qu'après une connexion récente (403 reconnexion_requise).
    var reconnexionRequise by remember { mutableStateOf(false) }
    val activationEnCours by c.activation.enCours.collectAsStateWithLifecycle()
    val erreurActivation by c.activation.erreur.collectAsStateWithLifecycle()

    fun lancer(action: suspend () -> Resultat) {
        if (enCours) return
        enCours = true
        erreur = null
        reconnexionRequise = false
        scope.launch {
            when (val r = action()) {
                Resultat.Reussi -> haptics.confirm()
                is Resultat.Echec -> {
                    // Message vide : la personne a fermé elle-même la feuille Google, rien à lui dire.
                    if (r.code == "reconnexion_requise") {
                        haptics.reject()
                        reconnexionRequise = true
                    } else if (r.message.isNotBlank()) {
                        haptics.reject()
                        erreur = r.message
                    }
                }
            }
            enCours = false
        }
    }

    // État du lecteur de QR code de liaison : etapeLiaison non nul pendant la liaison (texte de progression).
    var lecteurOuvert by remember { mutableStateOf(false) }
    var etapeLiaison by remember { mutableStateOf<String?>(null) }
    var erreurLiaison by remember { mutableStateOf<String?>(null) }

    // Navigateur qui attend d'être connecté à ce compte : rien ne part sans un « oui » explicite.
    var connexionQr by remember { mutableStateOf<Pair<String, com.finday.app.unichat.donnees.InfosConnexionQr>?>(null) }

    fun relier(contenu: String, dejaApprouve: Boolean = false) {
        if (etapeLiaison != null || connexionQr != null) return
        if (modeDonneur && !dejaApprouve) {
            etapeLiaison = context.getString(R.string.internet_liaison_etape_lecture)
            scope.launch {
                val infos = internet.connexionNavigateurEnAttente(contenu)
                etapeLiaison = null
                if (infos != null) connexionQr = contenu to infos else relier(contenu, dejaApprouve = true)
            }
            return
        }
        etapeLiaison = context.getString(R.string.internet_liaison_etape_lecture)
        erreurLiaison = null
        scope.launch {
            val resultat = if (modeDonneur) internet.donnerAppareil(contenu) { etapeLiaison = it } else internet.relierAppareil(contenu) { etapeLiaison = it }
            when (val r = resultat) {
                Resultat.Reussi -> {
                    haptics.confirm()
                    if (modeDonneur) navigateurRelie = true
                    lecteurOuvert = false
                }
                is Resultat.Echec -> {
                    haptics.reject()
                    erreurLiaison = r.message.ifBlank { context.getString(R.string.internet_erreur_reessayer) }
                }
            }
            etapeLiaison = null
        }
    }

    if (lecteurOuvert) {
        LecteurLiaison(
            etape = etapeLiaison,
            erreur = erreurLiaison,
            onLu = { contenu -> relier(contenu) },
            onReessayer = { erreurLiaison = null },
            // Fermer pendant la liaison laisserait l'écran sans retour : on attend la fin.
            onFermer = { if (etapeLiaison == null) lecteurOuvert = false },
        )
    }

    // Après le lecteur : la confirmation doit passer au-dessus de lui.
    connexionQr?.let { (contenu, infos) ->
        val lieu = listOfNotNull(infos.ville, infos.pays).joinToString(", ")
        ConfirmDialog(
            title = stringResource(R.string.web_login_title),
            text = stringResource(
                R.string.web_login_text,
                infos.appareil.ifBlank { stringResource(R.string.web_login_unknown) } + if (lieu.isNotEmpty()) " ($lieu)" else "",
            ),
            confirmLabel = stringResource(R.string.web_login_confirm),
            destructive = false,
            onConfirm = {
                connexionQr = null
                etapeLiaison = context.getString(R.string.internet_liaison_etape_lecture)
                scope.launch {
                    when (val r = internet.approuverConnexionNavigateur(contenu)) {
                        Resultat.Reussi -> {
                            etapeLiaison = null
                            relier(contenu, dejaApprouve = true)
                        }
                        is Resultat.Echec -> {
                            haptics.reject()
                            etapeLiaison = null
                            erreurLiaison = r.message.ifBlank { context.getString(R.string.internet_erreur_reessayer) }
                        }
                    }
                }
            },
            onDismiss = { connexionQr = null },
        )
    }


    if (confirmeCles) {
        ConfirmDialog(
            title = stringResource(R.string.internet_use_phone_title),
            text = stringResource(R.string.internet_use_phone_text),
            confirmLabel = stringResource(R.string.internet_use_phone_confirm),
            onConfirm = { lancer { internet.utiliserCeTelephone() } },
            onDismiss = { confirmeCles = false },
        )
    }

    if (confirmeAnciennes) {
        ConfirmDialog(
            title = stringResource(R.string.internet_archive_effacer_titre),
            text = stringResource(R.string.internet_archive_effacer_texte),
            confirmLabel = stringResource(R.string.internet_archive_effacer),
            onConfirm = { scope.launch { internet.effacerDiscussionsArchivees() } },
            onDismiss = { confirmeAnciennes = false },
        )
    }

    if (confirmeDeconnexion) {
        ConfirmDialog(
            title = stringResource(R.string.internet_logout_title),
            text = stringResource(R.string.internet_logout_text),
            confirmLabel = stringResource(R.string.internet_logout),
            onConfirm = { scope.launch { internet.deconnecter() } },
            onDismiss = { confirmeDeconnexion = false },
        )
    }

    diagnostic?.let { d ->
        val texte = when (d) {
            is DiagnosticNotifications.Envoye -> stringResource(R.string.internet_essai_envoye) +
                if (d.economieBatterie) "\n\n" + stringResource(R.string.internet_essai_batterie) else ""
            is DiagnosticNotifications.ProjetDifferent -> stringResource(R.string.internet_essai_projet, d.serveur, d.application)
            is DiagnosticNotifications.Refuse -> stringResource(R.string.internet_essai_refuse, d.code)
            DiagnosticNotifications.AucunAppareil -> stringResource(R.string.internet_essai_aucun)
            DiagnosticNotifications.CoupeesDansAndroid -> stringResource(R.string.internet_essai_android)
            is DiagnosticNotifications.Echec -> d.message
        }
        // Économie de batterie ou notifications coupées : le réglage d'Android qui lève le blocage, en un geste.
        val reglage = when {
            // Fenêtre « Autoriser » en un appui (version directe), liste des réglages (version Play).
            d is DiagnosticNotifications.Envoye && d.economieBatterie -> com.finday.app.core.system.ArrierePlan.intention(context)
            d is DiagnosticNotifications.CoupeesDansAndroid ->
                android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            else -> null
        }
        AlertDialog(
            onDismissRequest = { diagnostic = null },
            title = { Text(stringResource(R.string.internet_essai_titre), modifier = Modifier.semantics { heading() }) },
            text = { Text(texte, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                if (reglage != null) {
                    TextButton(onClick = {
                        runCatching { context.startActivity(reglage) }
                        diagnostic = null
                    }) {
                        Text(
                            stringResource(
                                if (d is DiagnosticNotifications.Envoye && com.finday.app.BuildConfig.DEMANDE_ARRIERE_PLAN) {
                                    R.string.internet_essai_autoriser
                                } else {
                                    R.string.internet_essai_ouvrir_reglage
                                },
                            ),
                        )
                    }
                } else {
                    TextButton(onClick = { diagnostic = null }) { Text(stringResource(R.string.common_ok)) }
                }
            },
            dismissButton = if (reglage != null) {
                { TextButton(onClick = { diagnostic = null }) { Text(stringResource(R.string.common_cancel)) } }
            } else {
                null
            },
        )
    }

    if (suppressionOuverte) {
        var saisie by remember { mutableStateOf("") }
        var suppressionEnCours by remember { mutableStateOf(false) }
        var erreurSuppression by remember { mutableStateOf<String?>(null) }
        var reconnexionSuppression by remember { mutableStateOf(false) }
        val pseudo = remember { internet.pseudo() }
        val correspond = if (pseudo.isNotEmpty()) saisie.trim().equals(pseudo, ignoreCase = true) else saisie.isNotBlank()
        AlertDialog(
            onDismissRequest = { if (!suppressionEnCours) suppressionOuverte = false },
            title = { Text(stringResource(R.string.internet_delete_title), modifier = Modifier.semantics { heading() }) },
            text = {
                Column(Modifier.animateContentSize(tween(200))) {
                    Text(stringResource(R.string.internet_delete_text), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(16.dp))
                    OutlinedTextField(
                        value = saisie,
                        onValueChange = { saisie = it.take(60); erreurSuppression = null; reconnexionSuppression = false },
                        label = { Text(stringResource(R.string.internet_username)) },
                        supportingText = if (pseudo.isNotEmpty()) {
                            { Text(stringResource(R.string.internet_delete_recopier, pseudo)) }
                        } else {
                            null
                        },
                        singleLine = true,
                        enabled = !suppressionEnCours,
                        isError = erreurSuppression != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (reconnexionSuppression) {
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.internet_delete_relogin), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        // Déconnecter ramène à l'écran de connexion : la personne se reconnecte aussitôt.
                        TextButton(onClick = { scope.launch { internet.deconnecter() } }) {
                            Icon(Icons.Outlined.Logout, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.internet_use_phone_relogin_action))
                        }
                    } else {
                        erreurSuppression?.let {
                            Spacer(Modifier.height(8.dp))
                            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    if (suppressionEnCours) {
                        Spacer(Modifier.height(12.dp))
                        FindayLoader(size = 24.dp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = correspond && !suppressionEnCours,
                    onClick = {
                        suppressionEnCours = true
                        erreurSuppression = null
                        scope.launch {
                            when (val r = internet.supprimerCompte(saisie)) {
                                Resultat.Reussi -> {
                                    haptics.confirm()
                                    // La session est fermée : l'écran repasse à l'état déconnecté.
                                    suppressionOuverte = false
                                }
                                is Resultat.Echec -> {
                                    haptics.reject()
                                    if (r.code == "reconnexion_requise") reconnexionSuppression = true else erreurSuppression = r.message
                                    suppressionEnCours = false
                                }
                            }
                        }
                    },
                ) { Text(stringResource(R.string.internet_delete_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(enabled = !suppressionEnCours, onClick = { suppressionOuverte = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }

    if (consentement) {
        ConfirmDialog(
            title = stringResource(R.string.web_consent_title),
            text = stringResource(R.string.web_consent_text),
            confirmLabel = stringResource(R.string.web_consent_confirm),
            destructive = false,
            onConfirm = { c.sync.activer() },
            onDismiss = { consentement = false },
        )
    }

    if (avertirLiaison) {
        ConfirmDialog(
            title = stringResource(R.string.web_link_warn_title),
            text = stringResource(R.string.web_link_warn_text),
            confirmLabel = stringResource(R.string.web_link_warn_confirm),
            destructive = false,
            onConfirm = {
                erreurLiaison = null
                navigateurRelie = false
                modeDonneur = true
                lecteurOuvert = true
            },
            onDismiss = { avertirLiaison = false },
        )
    }

    aDeconnecter?.let { a ->
        ConfirmDialog(
            title = stringResource(R.string.devices_disconnect_title),
            text = stringResource(R.string.devices_disconnect_text, a.appareil.ifBlank { a.plateforme }),
            confirmLabel = stringResource(R.string.devices_disconnect),
            onConfirm = {
                scope.launch {
                    internet.api { deconnecterAppareil(a.id) }
                        .onSuccess { appareils = appareils?.filter { it.id != a.id } }
                        .onFailure { erreurAppareils = true }
                }
            },
            onDismiss = { aDeconnecter = null },
        )
    }

    if (confirmeEffacement) {
        ConfirmDialog(
            title = stringResource(R.string.web_erase_confirm_title),
            text = stringResource(R.string.web_erase_confirm_text),
            confirmLabel = stringResource(R.string.web_erase_confirm),
            onConfirm = { scope.launch { effacementEchoue = !c.sync.desactiver() } },
            onDismiss = { confirmeEffacement = false },
        )
    }

    SectionScaffold(stringResource(R.string.internet_title)) {
        item {
            Text(
                stringResource(R.string.internet_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        if (anciennes > 0) {
            item {
                SettingRow(
                    title = stringResource(R.string.internet_archive_titre),
                    subtitle = pluralStringResource(R.plurals.internet_archive_nombre, anciennes, anciennes),
                    icon = Icons.Outlined.DeleteSweep,
                ) {
                    TextButton(onClick = { confirmeAnciennes = true }) { Text(stringResource(R.string.internet_archive_effacer)) }
                }
            }
            item { ListDivider() }
        }
        when (val e = etat) {
            EtatCompte.Deconnecte -> item {
                Column {
                    if (clePerdue) {
                        Text(
                            stringResource(R.string.internet_cle_perdue),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                    // Information avant le geste de consentement : la découverte des contacts
                    // part seule dès la connexion (Internet.kt), par numéro comme par Google.
                    NoteText(stringResource(R.string.conf_decouverte_activation))
                    // Un seul geste : code demandé, lu dans le SMS, nom rempli (ActivationAuto).
                    Connexion(
                        enCours = enCours || activationEnCours,
                        erreur = erreur ?: erreurActivation,
                        libelle = stringResource(R.string.internet_activate),
                        onEnvoyer = { numero ->
                            erreur = null
                            c.activation.lancer(numero)
                        },
                    )
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(
                            stringResource(R.string.internet_google_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { context.activite()?.let { activite -> lancer { internet.connecterGoogle(activite) } } },
                            enabled = !enCours,
                        ) {
                            Icon(Icons.Outlined.AccountCircle, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.internet_google_continue))
                        }
                    }
                }
            }
            is EtatCompte.NumeroRequis -> {
                item {
                    Text(
                        stringResource(R.string.internet_numero_requis),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
                item {
                    Connexion(
                        enCours = enCours,
                        erreur = erreur,
                        libelle = stringResource(R.string.internet_send_code),
                        onEnvoyer = { numero ->
                            ConsentementSms.demarrer(context)
                            lancer { internet.ajouterNumero(numero) }
                        },
                    )
                }
                item {
                    // Téléphone sans SIM : le compte Google suffit pour écrire aux contacts qui utilisent Finday.
                    SettingRow(
                        title = stringResource(R.string.internet_sans_numero),
                        subtitle = stringResource(R.string.internet_sans_numero_hint),
                        icon = Icons.Outlined.AccountCircle,
                        onClick = { internet.continuerSansNumero() },
                    )
                }
                item {
                    SettingRow(
                        title = stringResource(R.string.internet_logout),
                        subtitle = stringResource(R.string.internet_logout_hint),
                        icon = Icons.Outlined.Logout,
                        onClick = { confirmeDeconnexion = true },
                    )
                }
            }
            is EtatCompte.NumeroEnVerification -> item {
                AttenteSms(
                    numero = e.numero,
                    enCours = enCours,
                    erreur = erreur,
                    onCode = { code -> lancer { internet.verifierNumero(code) } },
                    onRenvoyer = {
                        ConsentementSms.demarrer(context)
                        lancer { internet.ajouterNumero(e.numero) }
                    },
                    onAutreNumero = {
                        erreur = null
                        internet.annulerNumero()
                    },
                )
            }
            is EtatCompte.CodeEnvoye -> item {
                AttenteSms(
                    numero = e.numero,
                    enCours = enCours || activationEnCours,
                    erreur = erreur ?: erreurActivation,
                    // L'activation en un geste lit déjà le code : pas de seconde vérification.
                    lectureAuto = !activationEnCours,
                    onCode = { code -> lancer { internet.verifierCode(code) } },
                    // Même chemin que l'activation : nouveau code demandé, puis lu dans le SMS.
                    onRenvoyer = {
                        erreur = null
                        c.activation.lancer(e.numero)
                    },
                    onAutreNumero = {
                        erreur = null
                        internet.annulerCode()
                    },
                )
            }
            is EtatCompte.NomRequis -> if (activationEnCours) {
                item {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        FindayLoader(size = 22.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.internet_activating), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else item {
                ChoixNom(enCours = enCours, erreur = erreur, onValider = { nom, pseudo -> lancer { internet.choisirNom(nom, pseudo) } })
            }
            is EtatCompte.Connecte -> {
                item { SectionHeader(stringResource(R.string.internet_account)) }
                item {
                    SettingRow(
                        title = e.nom.ifBlank { PhoneNumbers.pretty(e.numero) },
                        subtitle = if (e.numero.isBlank()) {
                            stringResource(R.string.internet_connected_without_number)
                        } else {
                            stringResource(R.string.internet_connected_as, PhoneNumbers.pretty(e.numero))
                        },
                        icon = Icons.Outlined.Cloud,
                    )
                }
                if (e.numero.isBlank()) {
                    item {
                        SettingRow(
                            title = stringResource(R.string.internet_add_number),
                            subtitle = stringResource(R.string.internet_add_number_hint),
                            icon = Icons.Outlined.PhoneAndroid,
                            onClick = { internet.demanderNumero() },
                        )
                    }
                }
                item { NumerosDuCompte() }
                // Le nom d'utilisateur est ce qui permet d'être trouvé sans numéro (téléphone sans carte SIM).
                if (internet.pseudo().isNotEmpty()) item { IdentifiantFinday(internet.pseudo()) }
                if (chiffrement == EtatChiffrement.A_RELIER) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                            Text(stringResource(R.string.internet_link_needed_title), style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.internet_link_needed_text),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(12.dp))
                            if (reconnexionRequise) {
                                Text(
                                    stringResource(R.string.internet_use_phone_relogin),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                Spacer(Modifier.height(8.dp))
                                // Déconnecter ramène à l'écran de connexion : la personne se reconnecte aussitôt.
                                Button(onClick = { scope.launch { internet.deconnecter() } }) {
                                    Icon(Icons.Outlined.Logout, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.internet_use_phone_relogin_action))
                                }
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Button(onClick = { confirmeCles = true }, enabled = !enCours) {
                                        Icon(Icons.Outlined.PhoneAndroid, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.internet_use_phone_action))
                                    }
                                    if (enCours) {
                                        Spacer(Modifier.width(12.dp))
                                        FindayLoader(size = 22.dp)
                                    }
                                }
                            }
                            erreur?.let {
                                Spacer(Modifier.height(8.dp))
                                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                            }
                            Spacer(Modifier.height(4.dp))
                            TextButton(onClick = {
                                erreurLiaison = null
                                modeDonneur = false
                                lecteurOuvert = true
                            }) {
                                Icon(Icons.Outlined.QrCodeScanner, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.internet_link_action))
                            }
                        }
                    }
                } else if (chiffrement == EtatChiffrement.PREPARATION) {
                    item {
                        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            FindayLoader(size = 22.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(stringResource(R.string.internet_preparing), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                item {
                    SettingRow(
                        title = stringResource(R.string.internet_reachable_title),
                        subtitle = pluralStringResource(R.plurals.internet_reachable_count, joignables.size, joignables.size),
                        icon = Icons.Outlined.Contacts,
                        // La liste elle-même : écrire ou appeler chacun par Internet.
                        onClick = { haptics.tap(); nav.joignables() },
                        trailing = {
                            androidx.compose.material3.Icon(
                                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                }
                item { LigneComptesBloques() }
                item {
                    // Désactivé par défaut : prévenir d'une inscription est facultatif.
                    var annonce by remember { mutableStateOf(c.arrivants.annonceActivee()) }
                    SwitchRow(
                        title = stringResource(R.string.joignables_annonce_titre),
                        subtitle = stringResource(R.string.joignables_annonce_aide),
                        icon = Icons.Outlined.PersonAdd,
                        checked = annonce,
                        onChange = { v ->
                            annonce = v
                            c.arrivants.activerAnnonce(v)
                        },
                    )
                }
                if (!configFinday.messagerieInternet) {
                    item {
                        SettingRow(
                            title = stringResource(R.string.internet_suspendue_title),
                            subtitle = stringResource(R.string.internet_suspendue_hint),
                            icon = Icons.Outlined.Cloud,
                        )
                    }
                }
                item {
                    SwitchRow(
                        title = stringResource(R.string.internet_notifications),
                        subtitle = stringResource(R.string.internet_notifications_hint),
                        icon = Icons.Outlined.Notifications,
                        checked = notifications,
                        onChange = { v ->
                            notifications = v
                            scope.launch { if (v) internet.activerNotifications() else internet.desactiverNotifications() }
                        },
                    )
                }
                if (notifications) {
                    item {
                        SettingRow(
                            title = stringResource(R.string.internet_essai_titre),
                            subtitle = stringResource(if (essaiEnCours) R.string.internet_essai_en_cours else R.string.internet_essai_aide),
                            icon = Icons.Outlined.NotificationsActive,
                            enabled = !essaiEnCours,
                            onClick = {
                                essaiEnCours = true
                                scope.launch {
                                    diagnostic = internet.essayerNotifications()
                                    essaiEnCours = false
                                }
                            },
                        )
                    }
                }
                item {
                    val reglages by c.prefs.settings.collectAsStateWithLifecycle(com.finday.app.core.prefs.Settings())
                    SwitchRow(
                        title = stringResource(R.string.internet_appels_wifi),
                        subtitle = stringResource(R.string.internet_appels_wifi_hint),
                        icon = Icons.Outlined.Wifi,
                        checked = reglages.appelsWifiSeulement,
                        onChange = { v -> scope.launch { c.prefs.setAppelsWifiSeulement(v) } },
                    )
                }
                if (!pleinEcran) {
                    // N'apparaît que si Android 14 refuse le plein écran : l'appel sonnerait sans s'ouvrir.
                    item {
                        SettingRow(
                            title = stringResource(R.string.appel_plein_ecran_titre),
                            subtitle = stringResource(R.string.appel_plein_ecran_aide),
                            icon = Icons.Outlined.ScreenLockPortrait,
                            onClick = { runCatching { lanceurPleinEcran.launch(NotificationsAppel.intentionPleinEcran(context)) } },
                        )
                    }
                }
                item { SectionHeader(stringResource(R.string.web_title)) }
                item {
                    SwitchRow(
                        title = stringResource(R.string.web_sync_title),
                        subtitle = stringResource(R.string.web_sync_hint),
                        icon = Icons.Outlined.Sync,
                        checked = syncActive,
                        // Activer demande un consentement explicite ; désactiver efface les copies (CDC 17).
                        // L'effacement est confirmé comme depuis la ligne « Effacer » : c'est la même action.
                        onChange = { v -> if (v) consentement = true else confirmeEffacement = true },
                    )
                }
                if (syncActive) {
                    item {
                        val dernier = if (derniereSync > 0L) {
                            stringResource(R.string.web_last, android.text.format.DateUtils.getRelativeTimeSpanString(derniereSync).toString())
                        } else {
                            stringResource(R.string.web_state_never)
                        }
                        val libelle = when (etatSync) {
                            EtatSync.SUSPENDUE -> stringResource(R.string.web_state_suspendue)
                            EtatSync.QUOTA -> stringResource(R.string.web_state_quota)
                            EtatSync.ATTENTE_CLES -> stringResource(R.string.web_state_attente_cles)
                            EtatSync.ERREUR -> stringResource(R.string.web_state_erreur)
                            EtatSync.EN_COURS -> stringResource(R.string.web_state_en_cours)
                            else -> stringResource(R.string.web_state_a_jour)
                        }
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (etatSync == EtatSync.EN_COURS) {
                                FindayLoader(size = 18.dp)
                                Spacer(Modifier.width(12.dp))
                            }
                            Column {
                                Text(libelle, style = MaterialTheme.typography.bodyMedium)
                                Text(dernier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                item {
                    SettingRow(
                        title = stringResource(R.string.web_link_title),
                        subtitle = stringResource(if (chiffrement == EtatChiffrement.PRET) R.string.web_link_hint else R.string.web_link_unavailable),
                        icon = Icons.Outlined.QrCodeScanner,
                        enabled = chiffrement == EtatChiffrement.PRET,
                        // Avertir d'abord : lire le code de quelqu'un d'autre lui donnerait vos SMS.
                        onClick = { avertirLiaison = true },
                    )
                }
                // Avant les appareils : c'est ce qui permet de retrouver ses discussions sur un nouveau téléphone.
                item { SectionHeader(stringResource(R.string.restau_titre)) }
                item { SauvegardeEnLigneBloc() }
                item { SectionHeader(stringResource(R.string.devices_title)) }
                if (erreurAppareils) {
                    item {
                        Text(
                            stringResource(R.string.devices_error),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                    }
                }
                appareils.orEmpty().forEach { a ->
                    item(key = "appareil-" + a.id) {
                        SettingRow(
                            title = a.appareil.ifBlank { a.plateforme },
                            subtitle = if (a.actuel) {
                                stringResource(R.string.devices_this)
                            } else {
                                stringResource(R.string.devices_seen, com.finday.app.core.util.Dates.short(a.vuLe, yesterday = stringResource(R.string.common_yesterday)))
                            },
                            icon = if (a.plateforme == "web") Icons.Outlined.Computer else Icons.Outlined.PhoneAndroid,
                            trailing = if (a.actuel) null else {
                                { TextButton(onClick = { aDeconnecter = a }) { Text(stringResource(R.string.devices_disconnect)) } }
                            },
                        )
                    }
                }
                if (navigateurRelie) {
                    item {
                        Text(
                            stringResource(R.string.web_link_done),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                    }
                }
                item {
                    SettingRow(
                        title = stringResource(R.string.web_erase_title),
                        subtitle = stringResource(R.string.web_erase_hint),
                        icon = Icons.Outlined.DeleteSweep,
                        onClick = { confirmeEffacement = true },
                    )
                }
                if (effacementEchoue) {
                    item {
                        Text(
                            stringResource(R.string.web_erase_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                    }
                }
                item {
                    SettingRow(
                        title = stringResource(R.string.internet_logout),
                        subtitle = stringResource(R.string.internet_logout_hint),
                        icon = Icons.Outlined.Logout,
                        onClick = { confirmeDeconnexion = true },
                    )
                }
                item {
                    SettingRow(
                        title = stringResource(R.string.internet_delete_title),
                        subtitle = stringResource(R.string.internet_delete_hint),
                        icon = Icons.Outlined.DeleteForever,
                        danger = true,
                        onClick = { suppressionOuverte = true },
                    )
                }
            }
        }
    }
}

/**
 * Numéros du compte pour un téléphone à double SIM : les deux sont rattachés à un
 * seul compte, un message envoyé à l'un ou l'autre arrive au même endroit. Seul un
 * numéro installé sur ce téléphone peut être ajouté : le code de vérification part
 * par SMS vers lui et Finday le lit dans la boîte de réception (jamais saisi).
 */
@Composable
private fun NumerosDuCompte() {
    val context = LocalContext.current
    val c = context.app
    val internet = c.internet
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val telephones by internet.telephones.collectAsStateWithLifecycle()
    val enVerification by internet.numeroSecondaireEnVerification.collectAsStateWithLifecycle()
    val activationEnCours by c.activation.enCours.collectAsStateWithLifecycle()
    val erreurActivation by c.activation.erreur.collectAsStateWithLifecycle()
    var saisie by remember { mutableStateOf(false) }
    var aRetirer by remember { mutableStateOf<String?>(null) }
    var erreurRetrait by remember { mutableStateOf<String?>(null) }
    // Le numéro que la SIM 2 déclare, s'il n'est pas déjà rattaché ; sinon la saisie libre prend le relais (deux SIM actives).
    val candidat = remember(telephones) { numerosSim(context).mapNotNull { normaliserTelephone(it) }.firstOrNull { it !in telephones } }
    val deuxSim = remember(telephones) { nombreSimActives(context) >= 2 }

    if (saisie) {
        var numero by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { saisie = false },
            title = { Text(stringResource(R.string.internet_sim2_add)) },
            text = {
                Column {
                    Text(stringResource(R.string.internet_sim2_saisie_hint), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = numero,
                        onValueChange = { numero = it },
                        label = { Text(stringResource(R.string.internet_phone)) },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Outlined.PhoneAndroid, null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = numero.count(Char::isDigit) >= 9,
                    onClick = {
                        saisie = false
                        c.activation.lancerSecondaire(numero)
                    },
                ) { Text(stringResource(R.string.internet_sim2_send_code)) }
            },
            dismissButton = { TextButton(onClick = { saisie = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    aRetirer?.let { n ->
        ConfirmDialog(
            title = stringResource(R.string.internet_sim2_remove_title),
            text = stringResource(R.string.internet_sim2_remove_text, PhoneNumbers.pretty(n)),
            confirmLabel = stringResource(R.string.internet_sim2_remove),
            onConfirm = {
                scope.launch {
                    when (val r = internet.retirerNumeroSecondaire(n)) {
                        Resultat.Reussi -> { haptics.confirm(); erreurRetrait = null }
                        is Resultat.Echec -> { haptics.reject(); erreurRetrait = r.message }
                    }
                }
            },
            onDismiss = { aRetirer = null },
        )
    }

    Column {
        telephones.drop(1).forEach { n ->
            SettingRow(
                title = PhoneNumbers.pretty(n),
                subtitle = stringResource(R.string.internet_sim2_attached),
                icon = Icons.Outlined.PhoneAndroid,
                trailing = { TextButton(onClick = { aRetirer = n }) { Text(stringResource(R.string.internet_sim2_remove)) } },
            )
        }
        if (telephones.isNotEmpty() && telephones.size < 2) {
            if (enVerification != null || activationEnCours) {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    FindayLoader(size = 22.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.internet_sim2_waiting), style = MaterialTheme.typography.bodyMedium)
                }
            } else if (candidat != null || deuxSim) {
                SettingRow(
                    title = stringResource(R.string.internet_sim2_add),
                    subtitle = if (candidat != null) PhoneNumbers.pretty(candidat) else stringResource(R.string.internet_sim2_add_hint),
                    icon = Icons.Outlined.PhoneAndroid,
                    onClick = {
                        if (candidat != null) c.activation.lancerSecondaire(candidat) else saisie = true
                    },
                )
            }
        }
        (erreurRetrait ?: erreurActivation)?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
    }
}

/** L'activité qui porte ce contexte : la feuille Google doit s'ancrer à une activité, pas au contexte d'application. */
private fun Context.activite(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

@Composable
private fun Connexion(enCours: Boolean, erreur: String?, libelle: String, onEnvoyer: (String) -> Unit) {
    val context = LocalContext.current
    // Le numéro est celui de la carte SIM de ce téléphone (le code de vérification y arrive, CDC 17) :
    // la saisie libre n'existe que si Android ne connaît pas le numéro de la SIM.
    val numerosDeLaSim = remember { numerosSim(context) }
    var numero by remember { mutableStateOf(numerosDeLaSim.firstOrNull()?.let { PhoneNumbers.pretty(it) }.orEmpty()) }
    // Sans numéro sur la SIM, la fiche « Moi » du téléphone peut le suggérer.
    LaunchedEffect(Unit) {
        if (numerosDeLaSim.isEmpty() && numero.isEmpty()) {
            context.app.activation.numeroDetecte()?.let { if (numero.isEmpty()) numero = PhoneNumbers.pretty(it) }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        if (numerosDeLaSim.isEmpty()) {
            OutlinedTextField(
                value = numero,
                onValueChange = { numero = it },
                label = { Text(stringResource(R.string.internet_phone)) },
                singleLine = true,
                leadingIcon = { androidx.compose.material3.Icon(Icons.Outlined.PhoneAndroid, null) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                isError = erreur != null,
                supportingText = { Text(erreur ?: stringResource(R.string.internet_phone_hint)) },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Text(
                stringResource(if (numerosDeLaSim.size > 1) R.string.internet_sim_choose else R.string.internet_sim_number),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            numerosDeLaSim.forEach { n ->
                val joli = PhoneNumbers.pretty(n)
                Row(
                    Modifier.fillMaxWidth().selectable(selected = numero == joli, role = Role.RadioButton, onClick = { numero = joli }).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (numerosDeLaSim.size > 1) {
                        RadioButton(selected = numero == joli, onClick = null)
                    } else {
                        Icon(Icons.Outlined.PhoneAndroid, contentDescription = null)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(joli, style = MaterialTheme.typography.titleMedium)
                }
            }
            Text(
                erreur ?: stringResource(R.string.internet_sim_hint),
                style = MaterialTheme.typography.bodySmall,
                color = if (erreur != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Button(onClick = { onEnvoyer(numero) }, enabled = !enCours && numero.count(Char::isDigit) >= 9) {
                Text(libelle)
            }
            if (enCours) {
                Spacer(Modifier.width(12.dp))
                FindayLoader(size = 22.dp)
            }
        }
    }
}

/**
 * Saisie du code reçu par SMS. Quand Finday est l'application SMS, elle le reçoit
 * elle-même : le récepteur le transmet dès l'arrivée du message
 * ([CodesVerification]), sans qu'il faille l'ouvrir, et les cases se
 * remplissent seules ; la boîte de réception est relue en secours. Sinon,
 * Finday ne lit jamais la boîte (Google Play réserve READ_SMS à l'application
 * SMS par défaut) : Android demande l'accord de transmettre ce seul SMS
 * ([ConsentementSms]). Si rien n'est détecté, la personne tape ou colle le
 * code dans les cases.
 */
@Composable
private fun AttenteSms(
    numero: String,
    enCours: Boolean,
    erreur: String?,
    onCode: (String) -> Unit,
    onRenvoyer: () -> Unit,
    onAutreNumero: () -> Unit,
    lectureAuto: Boolean = true,
) {
    val context = LocalContext.current
    var parDefaut by remember { mutableStateOf(Roles.isDefaultSms(context)) }
    LifecycleResumeEffect(Unit) {
        parDefaut = Roles.isDefaultSms(context)
        onPauseOrDispose { }
    }
    // Lecture de la boîte en secours : seulement pour l'application SMS par défaut.
    val autorise = parDefaut && Perms.granted(context, Perms.SMS_READ)
    // Un nouvel envoi repart d'une page blanche : minuteur, SMS attendus, cases et essai de lecture.
    var envoi by remember { mutableIntStateOf(0) }
    var expire by remember { mutableStateOf(false) }
    var lu by remember { mutableStateOf(false) }
    var detecte by remember { mutableStateOf(false) }
    var saisie by remember(numero, envoi) { mutableStateOf("") }
    var depuis by remember { mutableLongStateOf(System.currentTimeMillis() - 60_000L) }
    LaunchedEffect(numero, envoi) {
        expire = false
        lu = false
        detecte = false
        // Écoute par consentement (sans effet si Finday est l'application SMS). Déjà lancée
        // avant la demande du code : relancée seulement si elle a expiré entre-temps.
        ConsentementSms.demarrer(context, relancer = false)
        delay(DELAI_SMS)
        expire = true
    }
    // Code détecté : il remplit les cases et, sauf si l'activation en un geste
    // s'en charge déjà, part aussitôt à la vérification. Il n'est jamais
    // journalisé (CDC 17) ; s'il a déjà été vérifié en arrière-plan par le
    // récepteur, consommer() évite de l'envoyer une seconde fois.
    val onCodeActuel by rememberUpdatedState(onCode)
    fun recu(code: String) {
        detecte = true
        saisie = code
        if (lectureAuto && !lu && CodesVerification.consommer(code)) {
            lu = true
            onCodeActuel(code)
        }
    }
    // Tant que l'écran est visible, c'est lui qui vérifie le code (et affiche un
    // éventuel refus) ; caché, il laisse le récepteur vérifier en arrière-plan.
    LifecycleStartEffect(Unit) {
        CodesVerification.ecranAffiche()
        onStopOrDispose { CodesVerification.ecranMasque() }
    }
    val dernier by CodesVerification.dernier.collectAsStateWithLifecycle()
    LaunchedEffect(dernier, depuis) {
        val r = dernier ?: return@LaunchedEffect
        if (!r.manuel && r.recuLe >= depuis) recu(r.code)
    }
    LaunchedEffect(numero, lectureAuto, autorise, envoi) {
        if (!autorise) return@LaunchedEffect
        val releve = flow {
            while (true) {
                delay(RELECTURE_BOITE)
                emit(Unit)
            }
        }
        merge(context.contentResolver.changes(Telephony.Sms.CONTENT_URI), releve).collectLatest {
            if (detecte) return@collectLatest
            val code = withContext(Dispatchers.IO) { codeRecu(context, depuis) } ?: return@collectLatest
            recu(code)
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.internet_code_sent, PhoneNumbers.pretty(numero)), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(16.dp))
        ChampCode(
            valeur = saisie,
            onValeur = { saisie = it },
            description = stringResource(R.string.code_sms_champ),
            enabled = !enCours,
            erreur = erreur != null,
            onComplet = { code ->
                // Saisie manuelle : pendant l'activation en un geste, c'est elle
                // qui attend le code ; sinon il part directement à la vérification.
                lu = true
                if (lectureAuto) onCode(code) else CodesVerification.saisir(code)
            },
        )
        Spacer(Modifier.height(12.dp))
        val bloque = erreur != null || (expire && !enCours)
        if (bloque) {
            Text(
                erreur ?: stringResource(R.string.internet_code_not_arrived),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (detecte) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FindayLoader(size = 22.dp)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.code_sms_detecte), style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FindayLoader(size = 22.dp)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.internet_waiting_sms), style = MaterialTheme.typography.bodyMedium)
            }
            if (!enCours) {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.code_sms_saisie),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!parDefaut && !detecte) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.conf_code_consentement),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (bloque) {
                Button(
                    onClick = {
                        depuis = System.currentTimeMillis() - 5_000L
                        envoi++
                        onRenvoyer()
                    },
                    enabled = !enCours,
                ) { Text(stringResource(R.string.internet_resend_code)) }
            }
            TextButton(onClick = onAutreNumero, enabled = !enCours) { Text(stringResource(R.string.internet_change_number)) }
        }
    }
}

/** Délai laissé au SMS de vérification (le même que celui de l'activation en un geste). */
private const val DELAI_SMS = 3 * 60_000L

/** Relecture de secours de la boîte de réception pendant l'attente du code. */
private const val RELECTURE_BOITE = 4_000L

@Composable
private fun ChoixNom(enCours: Boolean, erreur: String?, onValider: (String, String) -> Unit) {
    var nom by remember { mutableStateOf("") }
    var pseudo by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.internet_name_intro), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = nom,
            onValueChange = { nom = it.take(60) },
            label = { Text(stringResource(R.string.internet_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = pseudo,
            onValueChange = { pseudo = it.lowercase().filter { ch -> ch.isLetterOrDigit() || ch == '.' || ch == '_' }.take(30) },
            label = { Text(stringResource(R.string.internet_username)) },
            singleLine = true,
            isError = erreur != null,
            supportingText = { Text(erreur ?: stringResource(R.string.internet_username_hint)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = { onValider(nom.trim(), pseudo.trim()) }, enabled = !enCours && nom.isNotBlank() && pseudo.length >= 3) {
            Text(stringResource(R.string.internet_continue))
        }
    }
}
