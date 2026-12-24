package com.finday.app.ui.messages

import com.finday.app.core.ui.rememberHaptics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.activity.compose.BackHandler
import com.finday.app.data.mms.MmsRepository
import com.finday.app.data.mms.PendingShare
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.animation.AnimatedVisibility
import com.finday.app.core.ui.FindayLoader
import com.finday.app.unichat.EtatCompte
import com.finday.app.unichat.ResultatCherche
import com.finday.app.unichat.ResultatGroupe
import com.finday.app.unichat.donnees.CarteProfil
import com.finday.app.unichat.donnees.EtatChiffrement
import com.finday.app.unichat.donnees.TypeRecherche
import com.finday.app.unichat.donnees.proposerRechercheEnLigne
import com.finday.app.unichat.donnees.typeRecherche
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.system.Roles
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.contacts.Contact
import com.finday.app.data.sms.SendResult
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.unichat.AdresseInterne
import com.finday.app.ui.navigation.Routes
import com.finday.app.ui.navigation.SettingsSections
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Destinataire proposé : un numéro précis d'un contact, ou une conversation récente. */
private data class Suggestion(val name: String, val number: String, val label: String?, val photoUri: String?)

/**
 * Nouveau message (CDC 3, 7). Par défaut, choisir un destinataire ouvre sa
 * conversation ; le mode « plusieurs destinataires » envoie le même texte à
 * chacun, en SMS individuels : il n'existe pas de groupe en SMS.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ComposeScreen(to: String?, body: String?) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val c = context.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val initiaux = remember(to) { to.orEmpty().split(',', ';').map { it.trim() }.filter { it.isNotEmpty() } }
    var plusieurs by rememberSaveable { mutableStateOf(initiaux.size > 1) }
    // Destinataires et texte survivent à une rotation : les perdre obligerait à tout ressaisir.
    val destinataires = rememberSaveable(
        saver = listSaver<SnapshotStateList<String>, String>(save = { it.toList() }, restore = { it.toMutableStateList() }),
    ) { mutableStateListOf<String>().apply { if (initiaux.size > 1) addAll(initiaux) } }
    var recherche by rememberSaveable { mutableStateOf("") }
    var champ by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(body.orEmpty())) }
    var reponsesRapides by remember { mutableStateOf(false) }
    // Un second toucher pendant l'envoi groupé enverrait le même texte deux fois à chacun.
    var envoiEnCours by remember { mutableStateOf(false) }
    var clavierNumerique by rememberSaveable { mutableStateOf(false) }
    val contacts by c.contacts.contacts.collectAsStateWithLifecycle()
    val conversations by c.sms.conversations.collectAsStateWithLifecycle()
    val settings by c.prefs.settings.collectAsStateWithLifecycle(Settings())
    val focus = remember { FocusRequester() }
    // Groupe Internet : proposé quand tous les destinataires sont joignables par Internet.
    val etatInternet by c.internet.etat.collectAsStateWithLifecycle()
    val chiffrement by c.internet.chiffrement.collectAsStateWithLifecycle()
    val autorisee by c.internet.messagerieAutorisee.collectAsStateWithLifecycle()
    val joignables by c.internet.contactsInternet.collectAsStateWithLifecycle()
    var dialogueGroupe by rememberSaveable { mutableStateOf(false) }
    var nomGroupe by rememberSaveable { mutableStateOf("") }
    var creationEnCours by remember { mutableStateOf(false) }
    var erreurGroupe by remember { mutableStateOf<String?>(null) }
    val comptesDuGroupe = destinataires.mapNotNull { d -> c.internet.contactPour(d)?.utilisateurId }.distinct()
    val peutGroupe = plusieurs && joignables.isNotEmpty() && destinataires.size >= 2 && comptesDuGroupe.size == destinataires.size &&
        etatInternet is EtatCompte.Connecte && chiffrement == EtatChiffrement.PRET && autorisee
    var resultats by remember { mutableStateOf<List<Contact>>(emptyList()) }
    // Recherche d'un compte par e-mail ou nom d'utilisateur : lancée par un geste, jamais à la frappe (limite du serveur).
    val peutChercher = !plusieurs && proposerRechercheEnLigne(recherche) && etatInternet is EtatCompte.Connecte &&
        chiffrement == EtatChiffrement.PRET && autorisee
    var rechercheEnCours by remember { mutableStateOf(false) }
    var comptesTrouves by remember { mutableStateOf<List<CarteProfil>?>(null) }
    var erreurRecherche by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(recherche) {
        comptesTrouves = null
        erreurRecherche = null
    }
    // Pièces partagées depuis une autre application ou jointes ici (CDC 7, 8) :
    // la conversation choisie les reprend, ou l'envoi groupé les emporte.
    val pieces by PendingShare.attachments.collectAsStateWithLifecycle()
    val joindre = rememberAttachActions { a ->
        val dejaLa = PendingShare.attachments.value
        when {
            a == null -> scope.launch { snackbar.showSnackbar(context.getString(R.string.msg_attach_failed)) }
            dejaLa.any { it.uri == a.uri } -> Unit
            // Même limite que dans la discussion, et même avis plutôt qu'un ajout ignoré sans rien dire.
            dejaLa.size >= 5 -> scope.launch { snackbar.showSnackbar(context.getString(R.string.msg_attach_too_many)) }
            else -> PendingShare.set(dejaLa + a)
        }
    }

    fun quitter() {
        PendingShare.clear()
        nav.back()
    }
    BackHandler { quitter() }

    fun ouvrir(numero: String, texte: String) {
        nav.controller.navigate("conversation/0?address=${Uri.encode(numero)}&body=${Uri.encode(texte)}") {
            popUpTo(Routes.COMPOSE) { inclusive = true }
        }
    }

    fun choisir(numero: String) {
        val n = numero.trim()
        if (n.isEmpty()) return
        if (plusieurs) {
            if (destinataires.none { PhoneNumbers.same(it, n) }) destinataires += n
            recherche = ""
        } else {
            ouvrir(n, champ.text)
        }
    }

    fun chercherSurFinday() {
        if (rechercheEnCours || !peutChercher) return
        val saisie = recherche
        rechercheEnCours = true
        comptesTrouves = null
        erreurRecherche = null
        scope.launch {
            val r = c.internet.chercherComptes(saisie)
            rechercheEnCours = false
            // La saisie a changé pendant l'attente : ce résultat ne concerne plus l'écran.
            if (saisie != recherche) return@launch
            when (r) {
                is ResultatCherche.Trouves -> comptesTrouves = r.cartes
                is ResultatCherche.Echec -> {
                    haptics.reject()
                    erreurRecherche = r.message
                }
            }
        }
    }

    /** Un compte déjà joint par son numéro rouvre son fil habituel ; sinon, la discussion Internet à l'adresse interne. */
    fun ouvrirCompte(carte: CarteProfil) {
        haptics.tap()
        ouvrir(c.internet.numerosDe(carte.id).firstOrNull() ?: AdresseInterne.compte(carte.id), champ.text)
    }

    LaunchedEffect(Unit) {
        if (initiaux.size == 1) ouvrir(initiaux.first(), body.orEmpty()) else runCatching { focus.requestFocus() }
    }
    LaunchedEffect(recherche, contacts) {
        delay(120)
        resultats = if (recherche.isBlank()) {
            contacts.orEmpty().filter { it.phones.isNotEmpty() }
        } else {
            c.contacts.search(recherche).filter { it.phones.isNotEmpty() }
        }
    }

    val recents = remember(conversations, recherche) {
        if (recherche.isNotBlank()) {
            emptyList()
        } else {
            conversations.orEmpty()
                .filter { !it.isGroup && !it.spam && PhoneNumbers.isDialable(it.address) }
                .take(6)
                .map { Suggestion(it.title, it.address, null, it.photoUri) }
        }
    }
    val suggestions = remember(resultats) {
        resultats.flatMap { ct ->
            ct.phones.map { p -> Suggestion(ct.name, p.number, c.contacts.typeLabel(p.type, p.label), ct.photoUri) }
        }
    }
    // « Sur Finday » : quelques contacts joignables par Internet, les plus récemment contactés d'abord,
    // proposés seulement tant que la saisie est vide.
    val indexContacts by c.contacts.index.collectAsStateWithLifecycle()
    val conversationsInternet by remember { c.internet.conversations() }.collectAsStateWithLifecycle(emptyList())
    val surFinday = remember(joignables, conversations, conversationsInternet, indexContacts, recherche, etatInternet, autorisee) {
        if (recherche.isNotBlank() || etatInternet !is EtatCompte.Connecte || !autorisee) {
            emptyList()
        } else {
            val dates = com.finday.app.unichat.derniersContacts(
                joignables.values,
                conversations.orEmpty().filter { !it.isGroup }.flatMap { cv -> cv.addresses.map { a -> a to cv.date } },
                conversationsInternet.associate { it.utilisateurId to it.date },
            )
            com.finday.app.unichat.suggestionsJoignables(joignables.values, dates, 4).map { j ->
                val fiche = indexContacts.find(j.numero)
                Suggestion(fiche?.name ?: j.nom.ifBlank { PhoneNumbers.pretty(j.numero) }, j.numero, null, fiche?.photoUri)
            }
        }
    }
    val saisieNumero = recherche.trim().takeIf { q -> PhoneNumbers.isDialable(q) && q.count { it.isDigit() } >= 3 }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.msg_new_message), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = { quitter() }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.common_back))
                    }
                },
                actions = {
                    IconButton(onClick = { plusieurs = !plusieurs }) {
                        Icon(
                            Icons.Outlined.GroupAdd,
                            stringResource(R.string.msg_several_recipients),
                            tint = if (plusieurs) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
        bottomBar = {
            if (plusieurs && destinataires.isNotEmpty()) {
              Column {
                AnimatedVisibility(peutGroupe) {
                    Column {
                        ListDivider()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.background)
                                .clickable {
                                    haptics.tap()
                                    erreurGroupe = null
                                    dialogueGroupe = true
                                }
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Groups, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.internet_groupe_creer), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                                Text(
                                    stringResource(R.string.internet_groupe_creer_aide, destinataires.size),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (!Roles.isDefaultSms(context)) {
                    ComposerNotice(stringResource(R.string.msg_not_default_compose))
                } else {
                    Composer(
                        value = champ,
                        onValueChange = { champ = it },
                        attachments = pieces,
                        attach = joindre,
                        onRemoveAttachment = { a -> PendingShare.set(PendingShare.attachments.value - a) },
                        onSend = {
                            val texte = champ.text.trim()
                            val dest = destinataires.toList()
                            val aJoindre = pieces
                            if ((texte.isNotEmpty() || aJoindre.isNotEmpty()) && !envoiEnCours) {
                                haptics.confirm()
                                envoiEnCours = true
                                scope.launch {
                                    // Avec des pièces, un seul MMS de groupe ; sinon un SMS à chacun.
                                    val resultat = if (aJoindre.isNotEmpty()) c.mms.send(dest, texte, aJoindre, settings.smsSubscriptionId)
                                    else c.smsSender.send(dest, texte, settings.smsSubscriptionId)
                                    // Rendu avant l'avis : l'avis reste affiché plusieurs secondes.
                                    envoiEnCours = false
                                    when (resultat) {
                                        SendResult.Queued -> {
                                            champ = TextFieldValue("")
                                            PendingShare.clear()
                                            if (dest.size == 1) ouvrir(dest.first(), "") else nav.back()
                                        }
                                        SendResult.Failed(MmsRepository.ECHEC_TAILLE) -> snackbar.showSnackbar(
                                            context.getString(
                                                R.string.msg_mms_too_big_size,
                                                android.text.format.Formatter.formatShortFileSize(context, c.mms.maxSize(settings.smsSubscriptionId).toLong()),
                                            ),
                                        )
                                        SendResult.NoPermission -> snackbar.showSnackbar(context.getString(R.string.msg_send_no_permission))
                                        else -> snackbar.showSnackbar(context.getString(R.string.msg_send_failed))
                                    }
                                }
                            }
                        },
                        segments = remember(champ.text) { if (champ.text.length > 60) c.smsSender.segmentCount(champ.text) else 1 },
                        simLabel = null,
                        onSimClick = null,
                        // Même bouton que dans une discussion : il doit ouvrir les mêmes réponses rapides.
                        onQuickReplies = { haptics.tap(); reponsesRapides = true },
                    )
                }
              }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.msg_to),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(12.dp))
                FlowRow(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    destinataires.forEach { d ->
                        InputChip(
                            selected = false,
                            onClick = {
                                haptics.tap()
                                destinataires.remove(d)
                            },
                            label = { Text(nomDe(d, contacts), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingIcon = { Icon(Icons.Outlined.Close, stringResource(R.string.msg_remove_recipient), Modifier.size(InputChipDefaults.IconSize)) },
                        )
                    }
                    BasicTextField(
                        value = recherche,
                        onValueChange = { recherche = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (clavierNumerique) KeyboardType.Phone else KeyboardType.Text,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = {
                            if (peutChercher) chercherSurFinday() else saisieNumero?.let { choisir(it) }
                        }),
                        modifier = Modifier.padding(vertical = 12.dp).width(160.dp).focusRequester(focus),
                        decorationBox = { inner ->
                            if (recherche.isEmpty() && destinataires.isEmpty()) {
                                Text(
                                    stringResource(R.string.msg_to_hint),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            inner()
                        },
                    )
                }
                IconButton(onClick = { clavierNumerique = !clavierNumerique }) {
                    Icon(Icons.Outlined.Dialpad, stringResource(R.string.msg_numeric_keyboard))
                }
            }
            if (!plusieurs && pieces.isNotEmpty()) {
                Text(
                    pluralStringResource(R.plurals.msg_share_pending, pieces.size, pieces.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp),
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                ) {
                    items(pieces, key = { it.uri.toString() }) { a -> AttachmentThumb(a) }
                }
            }
            ListDivider()
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (peutChercher) {
                    item(key = "chercher") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !rechercheEnCours, onClick = { haptics.tap(); chercherSurFinday() })
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Search, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.internet_chercher_action), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                                Text(
                                    recherche.trim(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (rechercheEnCours) FindayLoader(size = 22.dp)
                        }
                    }
                    val trouves = comptesTrouves
                    if (trouves != null && trouves.isEmpty()) {
                        item(key = "rien") {
                            Text(
                                stringResource(
                                    if (typeRecherche(recherche) == TypeRecherche.EMAIL) R.string.internet_chercher_rien_email else R.string.internet_chercher_rien_pseudo,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            )
                        }
                    }
                    if (!trouves.isNullOrEmpty()) {
                        items(trouves, key = { "compte-" + it.id }) { carte ->
                            SuggestionRow(
                                Suggestion(carte.nom, AdresseInterne.compte(carte.id), null, null),
                                sousTitre = carte.pseudo?.let { "@$it" },
                            ) { ouvrirCompte(carte) }
                        }
                    }
                    erreurRecherche?.let { message ->
                        item(key = "erreur-recherche") {
                            Text(
                                message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            )
                        }
                    }
                    item(key = "separateur-recherche") { ListDivider() }
                }
                if (saisieNumero != null) {
                    item(key = "saisie") {
                        SuggestionRow(
                            Suggestion(context.getString(R.string.msg_send_to, PhoneNumbers.pretty(saisieNumero)), saisieNumero, null, null),
                            showNumber = false,
                        ) { choisir(saisieNumero) }
                    }
                }
                if (surFinday.isNotEmpty()) {
                    item(key = "titre-finday") { SectionHeader(stringResource(R.string.joignables_section)) }
                    items(surFinday) { s -> SuggestionRow(s) { choisir(s.number) } }
                }
                if (recents.isNotEmpty()) {
                    item(key = "titre-recents") { SectionHeader(stringResource(R.string.msg_recent)) }
                    items(recents) { s -> SuggestionRow(s) { choisir(s.number) } }
                }
                if (suggestions.isNotEmpty()) {
                    item(key = "titre-contacts") { SectionHeader(stringResource(R.string.nav_contacts)) }
                    items(suggestions) { s -> SuggestionRow(s) { choisir(s.number) } }
                }
            }
        }
    }

    if (reponsesRapides) {
        QuickRepliesSheet(
            onPick = { t ->
                haptics.tap()
                reponsesRapides = false
                val actuel = champ.text
                val nouveau = if (actuel.isBlank()) t else "$actuel $t"
                champ = TextFieldValue(nouveau, TextRange(nouveau.length))
            },
            onManage = {
                reponsesRapides = false
                nav.settings(SettingsSections.QUICK_REPLIES)
            },
            onDismiss = { reponsesRapides = false },
        )
    }

    if (dialogueGroupe) {
        AlertDialog(
            onDismissRequest = { if (!creationEnCours) dialogueGroupe = false },
            title = { Text(stringResource(R.string.internet_groupe_creer), modifier = Modifier.semantics { heading() }) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = nomGroupe,
                        onValueChange = { nomGroupe = it.take(100); erreurGroupe = null },
                        label = { Text(stringResource(R.string.internet_groupe_nom)) },
                        singleLine = true,
                        enabled = !creationEnCours,
                        isError = erreurGroupe != null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    erreurGroupe?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    if (creationEnCours) FindayLoader(size = 28.dp)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !creationEnCours && nomGroupe.isNotBlank(),
                    onClick = {
                        creationEnCours = true
                        scope.launch {
                            when (val r = c.internet.creerGroupe(nomGroupe, comptesDuGroupe)) {
                                is ResultatGroupe.Cree -> {
                                    haptics.confirm()
                                    dialogueGroupe = false
                                    nomGroupe = ""
                                    ouvrir(AdresseInterne.groupe(r.id), "")
                                }
                                is ResultatGroupe.Echec -> erreurGroupe = r.message
                            }
                            creationEnCours = false
                        }
                    },
                ) { Text(stringResource(R.string.internet_groupe_creer_action)) }
            },
            dismissButton = {
                TextButton(enabled = !creationEnCours, onClick = { dialogueGroupe = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}

private fun nomDe(numero: String, contacts: List<Contact>?): String =
    contacts.orEmpty().firstOrNull { ct -> ct.phones.any { PhoneNumbers.same(it.number, numero) } }?.name
        ?: PhoneNumbers.pretty(numero)

@Composable
private fun SuggestionRow(s: Suggestion, showNumber: Boolean = true, sousTitre: String? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(name = s.name, key = cleAvatar(s.number), photoUri = s.photoUri, size = 40.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(s.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sousTitre != null) {
                Text(sousTitre, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            } else if (showNumber) {
                Text(
                    listOfNotNull(s.label, PhoneNumbers.pretty(s.number)).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}
