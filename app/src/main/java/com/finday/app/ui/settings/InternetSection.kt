package com.finday.app.ui.settings

import androidx.compose.material.icons.outlined.Computer
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.provider.Telephony
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.QrCodeScanner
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
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val etat by internet.etat.collectAsStateWithLifecycle()
    val chiffrement by internet.chiffrement.collectAsStateWithLifecycle()
    val joignables by internet.contactsInternet.collectAsStateWithLifecycle()
    var enCours by remember { mutableStateOf(false) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var confirmeDeconnexion by remember { mutableStateOf(false) }
    var notifications by remember { mutableStateOf(internet.notificationsActivees()) }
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
    val activationEnCours by c.activation.enCours.collectAsStateWithLifecycle()
    val erreurActivation by c.activation.erreur.collectAsStateWithLifecycle()

    fun lancer(action: suspend () -> Resultat) {
        if (enCours) return
        enCours = true
        erreur = null
        scope.launch {
            when (val r = action()) {
                Resultat.Reussi -> haptics.confirm()
                is Resultat.Echec -> {
                    // Message vide : la personne a fermé elle-même la feuille Google, rien à lui dire.
                    if (r.message.isNotBlank()) {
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


    if (confirmeDeconnexion) {
        ConfirmDialog(
            title = stringResource(R.string.internet_logout_title),
            text = stringResource(R.string.internet_logout_text),
            confirmLabel = stringResource(R.string.internet_logout),
            onConfirm = { scope.launch { internet.deconnecter() } },
            onDismiss = { confirmeDeconnexion = false },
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
        when (val e = etat) {
            EtatCompte.Deconnecte -> item {
                Column {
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
                        onEnvoyer = { numero -> lancer { internet.ajouterNumero(numero) } },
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
                SaisieCode(
                    numero = e.numero,
                    enCours = enCours,
                    erreur = erreur,
                    onValider = { code -> lancer { internet.verifierNumero(code) } },
                    onAutreNumero = {
                        erreur = null
                        internet.annulerNumero()
                    },
                )
            }
            is EtatCompte.CodeEnvoye -> item {
                SaisieCode(
                    numero = e.numero,
                    enCours = enCours || activationEnCours,
                    erreur = erreur ?: erreurActivation,
                    // L'activation en un geste lit déjà le code : pas de seconde vérification.
                    lectureAuto = !activationEnCours,
                    onValider = { code -> lancer { internet.verifierCode(code) } },
                    onAutreNumero = {
                        erreur = null
                        internet.annulerCode()
                    },
                )
            }
            is EtatCompte.NomRequis -> if (activationEnCours) {
                item {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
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
                            Button(onClick = {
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
                        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                            FindayLoader(size = 22.dp)
                            Spacer(Modifier.padding(start = 12.dp))
                            Text(stringResource(R.string.internet_preparing), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                item {
                    SettingRow(
                        title = stringResource(R.string.internet_reachable_title),
                        subtitle = pluralStringResource(R.plurals.internet_reachable_count, joignables.size, joignables.size),
                        icon = Icons.Outlined.Contacts,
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
                item { SectionHeader(stringResource(R.string.web_title)) }
                item {
                    SwitchRow(
                        title = stringResource(R.string.web_sync_title),
                        subtitle = stringResource(R.string.web_sync_hint),
                        icon = Icons.Outlined.Sync,
                        checked = syncActive,
                        // Activer demande un consentement explicite ; désactiver efface les copies (CDC 17).
                        onChange = { v -> if (v) consentement = true else scope.launch { effacementEchoue = !c.sync.desactiver() } },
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
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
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
            }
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
    var numero by remember { mutableStateOf(numeroSim(context)?.let { PhoneNumbers.pretty(it) }.orEmpty()) }
    // Sans numéro sur la SIM, la fiche « Moi » du téléphone peut le donner.
    LaunchedEffect(Unit) {
        if (numero.isEmpty()) context.app.activation.numeroDetecte()?.let { if (numero.isEmpty()) numero = PhoneNumbers.pretty(it) }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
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
 * Saisie du code reçu par SMS. Finday étant l'application SMS, elle le lit
 * elle-même dans le message qui arrive : l'utilisateur n'a rien à taper.
 */
@Composable
private fun SaisieCode(
    numero: String,
    enCours: Boolean,
    erreur: String?,
    onValider: (String) -> Unit,
    onAutreNumero: () -> Unit,
    lectureAuto: Boolean = true,
) {
    val context = LocalContext.current
    var code by remember { mutableStateOf("") }
    val depuis = remember { mutableLongStateOf(System.currentTimeMillis() - 60_000L) }
    LaunchedEffect(numero, lectureAuto) {
        if (!lectureAuto) return@LaunchedEffect
        context.contentResolver.changes(Telephony.Sms.Inbox.CONTENT_URI).collectLatest {
            val lu = withContext(Dispatchers.IO) { codeRecu(context, depuis.longValue) }
            if (lu != null && code.isEmpty()) {
                code = lu
                onValider(lu)
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.internet_code_sent, PhoneNumbers.pretty(numero)), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = code,
            onValueChange = { code = it.filter(Char::isDigit).take(8) },
            label = { Text(stringResource(R.string.internet_code)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            isError = erreur != null,
            supportingText = { Text(erreur ?: stringResource(R.string.internet_code_hint)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onValider(code) }, enabled = !enCours && code.length >= 4) { Text(stringResource(R.string.internet_verify)) }
            TextButton(onClick = onAutreNumero, enabled = !enCours) { Text(stringResource(R.string.internet_other_number)) }
        }
    }
}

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
