package com.finday.app.ui.messages

import com.finday.app.core.ui.Mouvement
import com.finday.app.core.theme.ChatAccent
import androidx.compose.material3.TopAppBarDefaults
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Search
import com.finday.app.core.ui.pinchToZoom
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import com.finday.app.core.ui.rememberHaptics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.WifiCalling
import com.finday.app.appels.rememberAppelInternet
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.automirrored.outlined.Reply
import com.finday.app.unichat.EtatMessageInternet
import com.finday.app.unichat.MessageInternet
import com.finday.app.unichat.modifiableDansLeDelai
import kotlinx.coroutines.delay
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import com.finday.app.R
import com.finday.app.core.ui.SheetShape
import com.finday.app.core.theme.FindayTheme
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.system.Roles
import com.finday.app.core.theme.ChatColors
import com.finday.app.core.theme.ChatStyle
import androidx.compose.material.icons.outlined.Palette
import com.finday.app.core.ui.Actions
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.AvatarKind
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.InfoBanner
import com.finday.app.core.ui.SimPickerDialog
import com.finday.app.core.ui.rememberCallLauncher
import com.finday.app.core.util.Categorizer
import com.finday.app.core.util.Dates
import com.finday.app.core.util.LinkSpan
import com.finday.app.core.util.LinkType
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.sms.Box as BoiteMessage
import com.finday.app.data.sms.Message
import com.finday.app.sms.MessageNotifier
import com.finday.app.unichat.Invitation
import com.finday.app.unichat.ModeEcritureInternet
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.ui.navigation.SettingsSections
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Écran de discussion (CDC 7). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationScreen(
    threadId: Long,
    address: String?,
    body: String?,
    /** Affichée dans la colonne de droite d'un grand écran, à côté de la liste (CDC 14.2). */
    embedded: Boolean = false,
    onClose: (() -> Unit)? = null,
    /** Terme de la recherche générale : la recherche interne s'ouvre déjà remplie. */
    rechercheInitiale: String? = null,
    /** Clé du message touché dans la recherche générale, à rejoindre à l'ouverture. */
    messageCible: String? = null,
) {
    val context = LocalContext.current
    val c = context.app
    val nav = LocalNavigator.current
    val quitter: () -> Unit = { if (embedded) onClose?.invoke() else nav.back() }
    val scope = rememberCoroutineScope()
    val appeler = rememberCallLauncher()
    val appelInternet = rememberAppelInternet()
    val vm: ConversationViewModel = viewModel(key = "conversation-$threadId-${address.orEmpty()}") {
        ConversationViewModel(c, threadId, address, body)
    }
    val pieces by vm.attachments.collectAsStateWithLifecycle()
    // Photos, vidéos, fichiers et contacts joints : le message part en MMS (CDC 8).
    val joindre = rememberAttachActions { vm.addAttachment(it) }
    val messages by vm.messages.collectAsStateWithLifecycle()
    val conv by vm.conversation.collectAsStateWithLifecycle()
    val adresses by vm.addresses.collectAsStateWithLifecycle()
    val tid by vm.threadId.collectAsStateWithLifecycle()
    val texte by vm.text.collectAsStateWithLifecycle()
    val bloque by vm.blocked.collectAsStateWithLifecycle()
    // Messagerie Internet (UniChat) : correspondant joignable, et canal choisi.
    val joignable by vm.contactInternet.collectAsStateWithLifecycle()
    val parInternet by vm.parInternet.collectAsStateWithLifecycle()
    val internetAutorisee by c.internet.messagerieAutorisee.collectAsStateWithLifecycle()
    // Compte sans numéro ou groupe : adresse interne, canal Internet seul, aucun chemin SMS.
    val internetSeul = vm.internetSeul
    val nomInterne by vm.nomInterne.collectAsStateWithLifecycle()
    val ecrit by vm.ecriture.collectAsStateWithLifecycle()
    // Discussions gardées d'un compte déconnecté : lisibles, sans écriture par Internet.
    val modeEcriture by vm.modeEcriture.collectAsStateWithLifecycle()
    val peutInviter by vm.peutInviter.collectAsStateWithLifecycle()
    val index by c.contacts.index.collectAsStateWithLifecycle()
    val settings by c.prefs.settings.collectAsStateWithLifecycle(Settings())
    val sims by c.sims.sims.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    val programmes by vm.scheduled.collectAsStateWithLifecycle()
    // Zoom du texte des bulles par pincement, commun ou propre à la discussion.
    var zoomTexte by remember { mutableFloatStateOf(1f) }
    var indicateurZoom by remember { mutableStateOf(false) }
    var programmer by remember { mutableStateOf(false) }
    var champ by remember { mutableStateOf(TextFieldValue(texte, TextRange(texte.length))) }
    // Le texte peut changer hors du champ : brouillon chargé, envoi, réponse rapide.
    LaunchedEffect(texte) {
        if (texte != champ.text) champ = TextFieldValue(texte, TextRange(texte.length))
    }

    var parDefaut by remember { mutableStateOf(Roles.isDefaultSms(context)) }
    LifecycleResumeEffect(Unit) {
        parDefaut = Roles.isDefaultSms(context)
        onPauseOrDispose { }
    }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        parDefaut = Roles.isDefaultSms(context)
    }

    var menu by remember { mutableStateOf(false) }
    var personnaliser by rememberSaveable { mutableStateOf(false) }
    var reponses by remember { mutableStateOf(false) }
    var choixSim by remember { mutableStateOf(false) }
    var simManuelle by rememberSaveable { mutableStateOf<Int?>(null) }
    var details by remember { mutableStateOf<Message?>(null) }
    var aSupprimer by remember { mutableStateOf<Message?>(null) }
    var supprimerConversation by remember { mutableStateOf(false) }
    var categorie by remember { mutableStateOf(false) }
    var lienNumero by remember { mutableStateOf<String?>(null) }
    var bandeauInconnuFerme by rememberSaveable { mutableStateOf(false) }
    // Recherche dans la conversation : null = barre normale.
    var recherche by rememberSaveable { mutableStateOf(rechercheInitiale) }
    // Message à rejoindre une seule fois : effacé dès qu'il est atteint.
    var cibleRestante by rememberSaveable { mutableStateOf(messageCible) }
    var resultat by remember { mutableIntStateOf(0) }
    var dialogueSourdine by remember { mutableStateOf(false) }
    var associer by remember { mutableStateOf(false) }
    val etoiles by vm.starredKeys.collectAsStateWithLifecycle()
    val seulInternet by vm.seulementInternet.collectAsStateWithLifecycle()
    val coupees by vm.notificationsCoupees.collectAsStateWithLifecycle()
    // Actions propres aux messages Internet : réponse, réaction, modification, suppression pour tous.
    val detailsInternet by vm.details.collectAsStateWithLifecycle()
    val reponseEnCours by vm.reponse.collectAsStateWithLifecycle()
    val modification by vm.edition.collectAsStateWithLifecycle()
    var supprimerPourTous by remember { mutableStateOf<MessageInternet?>(null) }
    var autresReactions by remember { mutableStateOf<MessageInternet?>(null) }
    // Blocage du compte Internet (filtré par le serveur UniChat) : bandeau, ni saisie ni appel par Internet.
    val compteCible = if (vm.estGroupe) null else vm.compteInterne ?: joignable?.utilisateurId
    val compteBloque by vm.compteBloque.collectAsStateWithLifecycle()
    val moderation = rememberModerationInternet()
    // Un blocage posé sur le web doit aussi valoir ici : relecture discrète, bornée dans le temps.
    LaunchedEffect(compteCible) { if (compteCible != null) runCatching { c.internet.blocages.rafraichir() } }
    // Message cité à rejoindre, puis mis brièvement en évidence.
    var versCite by remember { mutableStateOf<String?>(null) }
    var enEvidence by remember { mutableStateOf<String?>(null) }

    val styleFlux = remember(tid) { c.prefs.chatStyle(tid) }
    val styleLu by styleFlux.collectAsStateWithLifecycle(null as ChatStyle?)
    val style = styleLu ?: ChatStyle()
    // Pas de fondu au premier affichage : le style enregistré apparaît tel quel.
    var stylePret by remember { mutableStateOf(false) }
    // Taille propre à la discussion, sinon la taille commune.
    LaunchedEffect(styleLu?.textScale) { zoomTexte = styleLu?.textScale ?: c.prefs.current().conversationZoom }
    LaunchedEffect(styleLu != null) { if (styleLu != null) stylePret = true }
    val premiere = adresses.firstOrNull().orEmpty()
    val contact = if (adresses.size == 1 && !internetSeul) index.find(premiere) else null
    val titre = if (internetSeul) {
        nomInterne ?: stringResource(if (vm.estGroupe) R.string.internet_groupe_sans_nom else R.string.internet_compte_sans_nom)
    } else {
        conv?.title ?: contact?.name ?: adresses.joinToString(", ") { PhoneNumbers.pretty(it) }
    }
    val categorieActuelle = conv?.category
        ?: Categorizer.categorize(premiere, messages?.firstOrNull { !it.isOutgoing }?.body, contact != null)
    val enCartes = adresses.size == 1 && Categorizer.showsAsCards(categorieActuelle)
    val peutRepondre = internetSeul || adresses.any { PhoneNumbers.isDialable(it) }
    val inconnu = adresses.size == 1 && contact == null && PhoneNumbers.isDialable(premiere)
    val kind = when {
        adresses.size > 1 || vm.estGroupe -> AvatarKind.GROUP
        PhoneNumbers.isShortCode(premiere) -> AvatarKind.SERVICE
        else -> AvatarKind.PERSON
    }

    // SIM d'envoi (CDC 9) : choix manuel, sinon SIM préférée, sinon celle des derniers messages reçus.
    val derniereSimRecue = messages?.firstOrNull { !it.isOutgoing && it.subscriptionId >= 0 }?.subscriptionId
    val simEnvoi: Int = simManuelle
        ?: settings.smsSubscriptionId.takeIf { s -> sims.any { it.subscriptionId == s } }
        ?: derniereSimRecue?.takeIf { s -> sims.any { it.subscriptionId == s } }
        ?: -1
    val libelleSim = if (sims.size > 1) {
        val sim = c.sims.bySubscription(simEnvoi) ?: c.sims.bySubscription(c.sims.defaultSmsSubscriptionId())
        sim?.let { context.getString(R.string.sim_slot, it.slotIndex + 1) } ?: context.getString(R.string.sim_choose)
    } else {
        null
    }

    if (programmer) {
        ScheduleSheet(
            onPick = { at ->
                programmer = false
                vm.schedule(at, simEnvoi)
                val quand = libelleProgramme(
                    at,
                    aujourdhui = context.getString(R.string.common_today),
                    hier = context.getString(R.string.common_yesterday),
                    demain = context.getString(R.string.msg_schedule_tomorrow),
                )
                scope.launch { snackbar.showSnackbar(context.getString(R.string.msg_scheduled_done, quand)) }
            },
            onDismiss = { programmer = false },
        )
    }
    // Conversation visible : lue, et pas de notification pour elle tant qu'elle reste affichée.
    val lifecycleOwner = LocalLifecycleOwner.current
    val etat by lifecycleOwner.lifecycle.currentStateFlow.collectAsState()
    val visible = etat.isAtLeast(Lifecycle.State.RESUMED)
    val dernierMessage = messages?.firstOrNull()?.key
    LaunchedEffect(visible, tid, dernierMessage) {
        if (visible && tid > 0) {
            MessageNotifier.activeThreadId = tid
            vm.markRead()
        } else if (visible && (internetSeul || joignable != null)) {
            // Conversation sans fil SMS : seuls les messages Internet sont à marquer lus.
            vm.markRead()
        }
    }
    DisposableEffect(visible, tid) {
        onDispose { if (MessageNotifier.activeThreadId == tid) MessageNotifier.activeThreadId = 0L }
    }

    // Son à la réception d'un message dans la discussion ouverte (aucune notification ne s'y affiche).
    LaunchedEffect(dernierMessage, messages != null) { vm.messagesAffiches(messages, visible) }

    // Nouveau message : on descend si l'on était déjà en bas de la discussion, ou si c'est le
    // sien qui vient de partir (sinon, envoyé en relisant plus haut, il restait hors de vue).
    LaunchedEffect(dernierMessage) {
        val envoye = messages?.firstOrNull()?.isOutgoing == true
        if (dernierMessage != null && (envoye || listState.firstVisibleItemIndex <= 2)) listState.animateScrollToItem(0)
    }
    // Arrivée en haut : page suivante de messages plus anciens.
    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            info.totalItemsCount > 0 && (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 5
        }.distinctUntilChanged().collect { enHaut -> if (enHaut) vm.loadMore() }
    }
    // La limite citée doit être celle de la SIM qui a servi à l'envoi, pas celle du réglage par défaut.
    val simDuDernierEnvoi by rememberUpdatedState(simEnvoi)
    LaunchedEffect(Unit) {
        vm.events.collect { e ->
            val res = when (e) {
                ConversationEvent.SEND_FAILED -> R.string.msg_send_failed
                ConversationEvent.NO_PERMISSION -> R.string.msg_send_no_permission
                ConversationEvent.RETRY_FAILED -> R.string.msg_send_failed
                ConversationEvent.DELETE_FAILED -> R.string.msg_delete_needs_role
                ConversationEvent.ATTACH_FAILED -> R.string.msg_attach_failed
                ConversationEvent.TOO_BIG -> R.string.msg_mms_too_big_size
                ConversationEvent.SENT_BY_SMS -> R.string.internet_sent_by_sms
                ConversationEvent.SENT_BY_INTERNET -> R.string.internet_sent_by_internet
                ConversationEvent.ACTION_FAILED -> R.string.internet_action_echec
                ConversationEvent.TOO_MANY_ATTACHMENTS -> R.string.msg_attach_too_many
            }
            val texte = if (e == ConversationEvent.TOO_BIG) {
                // La limite vient de l'opérateur : on l'indique pour que l'utilisateur sache quoi retirer.
                context.getString(res, android.text.format.Formatter.formatShortFileSize(context, c.mms.maxSize(simDuDernierEnvoi).toLong()))
            } else {
                context.getString(res)
            }
            snackbar.showSnackbar(texte)
        }
    }

    val aujourdhui = stringResource(R.string.common_today)
    val hier = stringResource(R.string.common_yesterday)
    val elements: List<ChatItem> = remember(messages, aujourdhui, hier) { buildItems(messages.orEmpty(), aujourdhui, hier) }

    // Indices (dans la liste inversée) des messages contenant le terme cherché,
    // du plus récent au plus ancien.
    val terme = recherche?.trim()?.takeIf { it.isNotEmpty() }
    val trouves: List<Int> = remember(elements, terme) {
        if (terme == null) emptyList() else elements.mapIndexedNotNull { i, el ->
            if (el is MsgItem && el.message.body.contains(terme, ignoreCase = true)) i else null
        }
    }
    LaunchedEffect(terme) { resultat = 0 }
    LaunchedEffect(trouves, resultat) {
        if (cibleRestante != null) return@LaunchedEffect
        trouves.getOrNull(resultat)?.let { listState.animateScrollToItem(it) }
    }
    // Arrivée depuis la recherche générale : tout l'historique est chargé, puis on se place
    // sur le message touché. Il peut n'apparaître qu'après le chargement complet.
    LaunchedEffect(Unit) { if (cibleRestante != null) vm.loadAllForSearch() }
    LaunchedEffect(elements, trouves, cibleRestante) {
        val cle = cibleRestante ?: return@LaunchedEffect
        val i = elements.indexOfFirst { it is MsgItem && it.message.key == cle }
        if (i < 0) return@LaunchedEffect
        val position = trouves.indexOf(i)
        if (position >= 0) resultat = position
        cibleRestante = null
        listState.scrollToItem(i)
    }
    BackHandler(recherche != null) { recherche = null; cibleRestante = null }

    // Sélection de messages (« Sélectionner » du menu de l'appui long) : clés des messages choisis.
    var choisis by remember(tid) { mutableStateOf(setOf<String>()) }
    // Message dont le menu complet est demandé depuis la barre de sélection.
    var menuPour by remember { mutableStateOf<String?>(null) }
    var confirmerSuppressionChoisis by remember { mutableStateOf(false) }
    BackHandler(choisis.isNotEmpty()) { choisis = emptySet() }
    val messagesChoisis = remember(choisis, messages) { messages.orEmpty().filter { it.key in choisis } }
    // Un message disparu (supprimé, effacé ailleurs) quitte aussi la sélection.
    LaunchedEffect(messages) {
        val presents = messages.orEmpty().map { it.key }.toHashSet()
        if (choisis.any { it !in presents }) choisis = choisis.filter { it in presents }.toSet()
    }

    // Message important ouvert depuis la liste des messages importants : on le montre une seule fois.
    // Sans l'effacer une fois atteint, chaque nouveau message ramenait la liste sur lui.
    var cible by remember { mutableStateOf(PendingScroll.key.also { PendingScroll.key = null }) }
    LaunchedEffect(elements, cible) {
        val cle = cible ?: return@LaunchedEffect
        val i = elements.indexOfFirst { it.key == cle }
        if (i >= 0) {
            cible = null
            listState.animateScrollToItem(i)
        }
    }

    // Toucher une citation : défiler jusqu'au message cité (il peut être plus ancien que la page chargée).
    LaunchedEffect(elements, versCite) {
        val id = versCite ?: return@LaunchedEffect
        val i = elements.indexOfFirst { it is MsgItem && it.message.internetId == id }
        if (i >= 0) {
            listState.animateScrollToItem(i)
            enEvidence = id
            versCite = null
        }
    }
    LaunchedEffect(enEvidence) {
        if (enEvidence != null) {
            delay(1200)
            enEvidence = null
        }
    }

    val surLien: (LinkSpan) -> Unit = { s ->
        when (s.type) {
            LinkType.URL -> Actions.openUrl(context, s.value)
            LinkType.EMAIL -> Actions.email(context, s.value)
            LinkType.USSD -> nav.dialer(s.value)
            LinkType.PHONE -> lienNumero = s.value
        }
    }

    val haptics = rememberHaptics()
    var photoEnGrand by remember { mutableStateOf(false) }
    fun supprimerChoisis() {
        haptics.reject()
        messagesChoisis.filter { parDefaut || it.viaInternet }.forEach { vm.deleteMessage(it) }
        choisis = emptySet()
    }

    val vous = stringResource(R.string.internet_vous)
    val auteurInconnu = stringResource(R.string.internet_auteur_inconnu)
    val gestesDe: (MessageInternet) -> GestesInternet = { mi ->
        // Une réponse ou une réaction n'a de sens que pour un message arrivé ; une modification ou une
        // suppression pour tous, que pour un message de moi déjà confirmé par le serveur.
        val vivant = mi.etat != EtatMessageInternet.SUPPRIME && mi.etat != EtatMessageInternet.ILLISIBLE && mi.etat != EtatMessageInternet.ECHEC
        val confirme = vivant && mi.etat != EtatMessageInternet.ATTENTE
        GestesInternet(
            nomDe = { vm.nomAuteur(it, vous, auteurInconnu) },
            // La citation ne part que par Internet : si l'envoi est forcé en SMS, on ne la propose pas.
            peutRepondre = vivant && (internetSeul || parInternet),
            peutReagir = confirme,
            onRepondre = { vm.repondreA(mi) },
            onReagir = { vm.reagir(mi, it) },
            onAutresReactions = { autresReactions = mi },
            peutModifier = { mi.sortant && confirme && mi.texte.isNotEmpty() && modifiableDansLeDelai(mi.date, System.currentTimeMillis()) },
            onModifier = { vm.commencerModification(mi) },
            onSupprimerPourTous = if (mi.sortant && confirme) ({ supprimerPourTous = mi }) else null,
            onAllerA = {
                vm.loadAllForSearch()
                versCite = it
            },
        )
    }

    // Le nom de l'interlocuteur sert de titre à la visionneuse des photos reçues.
    CompositionLocalProvider(LocalConversationTitle provides titre) {
    // Même construction que l'agent Finday : barre et saisie sur le cadre, messages
    // sur une feuille arrondie posée dessus.
    Scaffold(
        containerColor = FindayTheme.colors.frame,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
          ChatAccent(style.bubble) {
          // Sélection, recherche ou barre normale : la barre change en fondu, comme dans la liste des conversations.
          val modeBarre = when {
              choisis.isNotEmpty() -> BARRE_SELECTION
              recherche != null -> BARRE_RECHERCHE
              else -> BARRE_NORMALE
          }
          AnimatedContent(modeBarre, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(Mouvement.BREF)) }, label = "barre") { mode ->
          if (mode == BARRE_SELECTION) {
            val texteChoisi = texteSelection(messagesChoisis)
            val seul = messagesChoisis.singleOrNull()
            BarreSelectionMessages(
                nombre = choisis.size,
                avecTexte = texteChoisi.isNotEmpty(),
                toutesImportantes = messagesChoisis.isNotEmpty() && messagesChoisis.all { it.key in etoiles },
                peutSupprimer = messagesChoisis.any { parDefaut || it.viaInternet },
                onFermer = { choisis = emptySet() },
                onCopier = {
                    haptics.confirm()
                    Actions.copy(context, texteChoisi)
                    choisis = emptySet()
                },
                onPartager = {
                    Actions.shareText(context, texteChoisi)
                    choisis = emptySet()
                },
                onImportant = {
                    haptics.confirm()
                    val retirer = messagesChoisis.all { it.key in etoiles }
                    messagesChoisis.forEach { vm.setStarred(it, !retirer) }
                    choisis = emptySet()
                },
                onSupprimer = { if (settings.confirmDelete) confirmerSuppressionChoisis = true else supprimerChoisis() },
                onTransferer = {
                    choisis = emptySet()
                    nav.compose(body = texteChoisi)
                },
                onToutSelectionner = {
                    haptics.tap()
                    choisis = messages.orEmpty().map { it.key }.toSet()
                },
                onDetails = seul?.let { m -> { details = m; choisis = emptySet() } },
                onPlus = seul?.let { m -> { menuPour = m.key; choisis = emptySet() } },
            )
          } else if (mode == BARRE_RECHERCHE) {
            ConversationSearchBar(
                query = recherche.orEmpty(),
                onQuery = { recherche = it; cibleRestante = null },
                count = trouves.size,
                position = resultat,
                onOlder = {
                    haptics.tap()
                    cibleRestante = null
                    if (trouves.isNotEmpty()) resultat = (resultat + 1) % trouves.size
                },
                onNewer = {
                    haptics.tap()
                    cibleRestante = null
                    if (trouves.isNotEmpty()) resultat = (resultat - 1 + trouves.size) % trouves.size
                },
                onClose = { recherche = null; cibleRestante = null },
            )
          } else {
            TopAppBar(
                colors = if (style.bubble == null) {
                    TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame)
                } else {
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = FindayTheme.colors.frame,
                        navigationIconContentColor = MaterialTheme.colorScheme.primary,
                        actionIconContentColor = MaterialTheme.colorScheme.primary,
                    )
                },
                navigationIcon = {
                    if (!embedded) {
                        IconButton(onClick = { nav.back() }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.common_back))
                        }
                    }
                },
                title = {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = adresses.size == 1 && !internetSeul) {
                                when {
                                    contact != null -> nav.contact(contact.id)
                                    PhoneNumbers.isDialable(premiere) -> nav.editContact(number = premiere)
                                }
                            }
                            .padding(vertical = 4.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Toucher la photo du contact l'affiche en grand ; sans photo,
                        // l'avatar fait partie de la zone qui ouvre la fiche.
                        Avatar(
                            name = titre,
                            key = cleAvatar(premiere),
                            photoUri = contact?.photoUri,
                            size = 38.dp,
                            kind = kind,
                            modifier = if (contact?.photoUri != null) {
                                Modifier.clip(CircleShape).clickable { photoEnGrand = true }
                            } else {
                                Modifier
                            },
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(titre, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (ecrit != null) {
                                // Signal reçu par Internet : il remplace le sous-titre le temps de la saisie.
                                Text(
                                    if (ecrit.orEmpty().isEmpty()) stringResource(R.string.internet_ecrit) else stringResource(R.string.internet_ecrit_groupe, ecrit.orEmpty()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                )
                            } else if (contact != null && adresses.size == 1) {
                                Text(
                                    PhoneNumbers.pretty(premiere),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            } else if (internetSeul) {
                                Text(
                                    when {
                                        vm.estGroupe -> stringResource(R.string.internet_groupe_sous_titre)
                                        joignable?.pseudo != null -> "@" + joignable?.pseudo
                                        else -> stringResource(R.string.internet_compte_sous_titre)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                },
                actions = {
                    if (tid > 0) {
                        IconButton(onClick = {
                            haptics.tap()
                            vm.loadAllForSearch()
                            recherche = ""
                        }) { Icon(Icons.Outlined.Search, stringResource(R.string.msg_search_in_conversation)) }
                    }
                    // Appel voix par Internet : seulement vers un compte joignable (jamais un groupe), en plus de l'appel classique.
                    val cibleInternet = if (vm.estGroupe || !internetAutorisee || compteBloque) null else vm.compteInterne ?: joignable?.utilisateurId
                    if (cibleInternet != null) {
                        IconButton(onClick = { appelInternet(cibleInternet, titre) }) {
                            Icon(Icons.Outlined.WifiCalling, stringResource(R.string.appel_bouton))
                        }
                    }
                    if (adresses.size == 1 && PhoneNumbers.isDialable(premiere)) {
                        IconButton(onClick = { appeler(premiere) }) {
                            Icon(Icons.Outlined.Call, stringResource(R.string.common_call))
                        }
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.common_more)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            ActionsAssociation(
                                compteId = vm.compteInterne ?: joignable?.utilisateurId,
                                sansNumero = vm.compteInterne != null,
                                onFermerMenu = { menu = false },
                                onAssocier = { associer = true },
                                onDissocier = {
                                    (vm.compteInterne ?: joignable?.utilisateurId)?.let { c.internet.dissocier(it) }
                                    scope.launch { snackbar.showSnackbar(context.getString(R.string.internet_assoc_retiree)) }
                                },
                            )
                            if (compteCible != null) {
                                EntreesModeration(
                                    moderation = moderation,
                                    compteId = compteCible,
                                    nom = titre,
                                    bloque = compteBloque,
                                    complet = !internetSeul,
                                    onFermerMenu = { menu = false },
                                )
                            }
                            if (!internetSeul) {
                            if (inconnu) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.common_add_contact)) },
                                    leadingIcon = { Icon(Icons.Outlined.PersonAdd, null) },
                                    onClick = {
                                        menu = false
                                        nav.editContact(number = premiere)
                                    },
                                )
                            }
                            if (peutInviter) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.internet_inviter)) },
                                    leadingIcon = { Icon(Icons.Outlined.PersonAdd, null) },
                                    onClick = {
                                        menu = false
                                        Invitation.partager(context)
                                    },
                                )
                            }
                            if (adresses.size == 1) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (bloque) R.string.common_unblock else R.string.common_block)) },
                                    leadingIcon = { Icon(Icons.Outlined.Block, null) },
                                    onClick = {
                                        menu = false
                                        if (bloque) haptics.confirm() else haptics.reject()
                                        vm.toggleBlock()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.msg_change_category)) },
                                    leadingIcon = { Icon(Icons.Outlined.Category, null) },
                                    onClick = {
                                        menu = false
                                        categorie = true
                                    },
                                )
                            }
                            if (tid > 0) {
                                val enSourdine = conv?.muted == true
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (enSourdine) R.string.msg_unmute else R.string.msg_mute)) },
                                    leadingIcon = { Icon(if (enSourdine) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff, null) },
                                    onClick = {
                                        menu = false
                                        if (enSourdine) {
                                            haptics.confirm()
                                            vm.setMuted(0L)
                                        } else {
                                            dialogueSourdine = true
                                        }
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.msg_style_title)) },
                                    leadingIcon = { Icon(Icons.Outlined.Palette, null) },
                                    onClick = {
                                        menu = false
                                        personnaliser = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.msg_notification_sound)) },
                                    leadingIcon = { Icon(Icons.Outlined.MusicNote, null) },
                                    onClick = {
                                        menu = false
                                        runCatching { context.startActivity(c.messageNotifier.conversationSoundIntent(tid, titre)) }
                                    },
                                )
                                val privee = conv?.hidden == true
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (privee) R.string.msg_make_public else R.string.msg_make_private)) },
                                    leadingIcon = { Icon(Icons.Outlined.Lock, null) },
                                    onClick = {
                                        menu = false
                                        haptics.confirm()
                                        vm.setHidden(!privee)
                                        scope.launch {
                                            snackbar.showSnackbar(context.getString(if (privee) R.string.msg_made_public else R.string.msg_made_private))
                                        }
                                    },
                                )
                                val archivee = conv?.archived == true
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (archivee) R.string.msg_unarchive else R.string.msg_archive)) },
                                    leadingIcon = { Icon(if (archivee) Icons.Outlined.Unarchive else Icons.Outlined.Archive, null) },
                                    onClick = {
                                        menu = false
                                        haptics.confirm()
                                        vm.setArchived(!archivee)
                                        if (!archivee) quitter()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.msg_delete_conversation)) },
                                    leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                                    onClick = {
                                        menu = false
                                        if (!parDefaut) {
                                            scope.launch { snackbar.showSnackbar(context.getString(R.string.msg_delete_needs_role)) }
                                        } else if (settings.confirmDelete) {
                                            supprimerConversation = true
                                        } else {
                                            haptics.reject()
                                            vm.deleteConversation { quitter() }
                                        }
                                    },
                                )
                            }
                            }
                            if (seulInternet) {
                                vm.groupeId?.let { gid ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.internet_groupe_infos)) },
                                        leadingIcon = { Icon(Icons.Outlined.Info, null) },
                                        onClick = {
                                            menu = false
                                            nav.groupInfo(gid)
                                        },
                                    )
                                }
                                // Données Internet sur le téléphone : sourdine et suppression locales, sans rôle SMS.
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (coupees) R.string.msg_unmute else R.string.msg_mute)) },
                                    leadingIcon = { Icon(if (coupees) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff, null) },
                                    onClick = {
                                        menu = false
                                        haptics.confirm()
                                        vm.couperNotificationsInternet(!coupees)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.msg_delete_conversation)) },
                                    leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                                    onClick = {
                                        menu = false
                                        if (settings.confirmDelete) {
                                            supprimerConversation = true
                                        } else {
                                            haptics.reject()
                                            vm.deleteConversation { quitter() }
                                        }
                                    },
                                )
                            }
                        }
                    }
                },
            )
          }
          }
          }
        },
        bottomBar = {
          ChatAccent(style.bubble) {
           Column {
            // Réponse en cours ou modification : un bandeau au-dessus de la zone d'écriture.
            val enReponse = reponseEnCours != null && (internetSeul || parInternet)
            BandeauSaisie(
                visible = modification != null || enReponse,
                icone = if (modification != null) Icons.Outlined.Edit else Icons.AutoMirrored.Outlined.Reply,
                titre = if (modification != null) {
                    stringResource(R.string.internet_modification_titre)
                } else {
                    stringResource(R.string.internet_reponse_a, reponseEnCours?.let { vm.nomAuteur(it.de, vous, auteurInconnu) }.orEmpty())
                },
                extrait = modification?.texte ?: reponseEnCours?.extrait.orEmpty(),
                descriptionFermer = stringResource(if (modification != null) R.string.internet_modification_annuler else R.string.internet_citation_fermer),
                onFermer = { if (modification != null) vm.annulerModification() else vm.annulerReponse() },
            )
            // Messages programmés de la conversation, au-dessus de la saisie. Ils sont gardés par Finday
            // et partent par son alarme, rôle SMS ou non : ils restent visibles et modifiables sans lui.
            val bullesProgrammees: @Composable () -> Unit = {
                programmes.forEach { s ->
                    ScheduledBubble(
                        s = s,
                        onSendNow = { scope.launch { c.scheduled.sendNow(s.id) } },
                        onEdit = {
                            // Le texte revient dans la saisie ; l'utilisateur le renvoie ou le reprogramme.
                            vm.text.value = s.text
                            scope.launch { c.scheduled.cancel(s.id) }
                        },
                        onCancel = { scope.launch { c.scheduled.cancel(s.id) } },
                    )
                }
            }
            when {
                modeEcriture == ModeEcritureInternet.LECTURE_SEULE -> ComposerNotice(stringResource(R.string.internet_archive_lecture_seule))
                internetSeul && compteBloque && compteCible != null -> BandeauCompteBloque(
                    texte = stringResource(R.string.blocage_bandeau),
                    onDebloquer = { moderation.debloquer(compteCible, titre) },
                    basEcran = true,
                )
                internetSeul -> Composer(
                    containerColor = FindayTheme.colors.frame,
                    value = champ,
                    onValueChange = {
                        champ = it
                        vm.text.value = it.text
                    },
                    onSend = {
                        haptics.confirm()
                        vm.send(-1)
                    },
                    segments = 1,
                    simLabel = null,
                    onSimClick = null,
                    onQuickReplies = { haptics.tap(); reponses = true },
                )
                !peutRepondre && adresses.isNotEmpty() -> ComposerNotice(stringResource(R.string.msg_cannot_reply))
                !parDefaut -> Column {
                    bullesProgrammees()
                    ComposerNotice(
                        text = stringResource(R.string.msg_not_default_compose),
                        action = stringResource(R.string.role_sms_action),
                        onAction = { Roles.requestSmsIntent(context)?.let { runCatching { roleLauncher.launch(it) } } },
                    )
                }
                else -> Column {
                  // Compte Internet bloqué : les SMS restent possibles (le numéro, lui, n'est pas bloqué).
                  if (compteBloque && compteCible != null) {
                      BandeauCompteBloque(
                          texte = stringResource(R.string.blocage_bandeau_sms),
                          onDebloquer = { moderation.debloquer(compteCible, titre) },
                      )
                  }
                  // Compte déconnecté : les SMS restent possibles, seul l'envoi par Internet manque.
                  if (modeEcriture == ModeEcritureInternet.AVIS) {
                      Text(
                          stringResource(R.string.internet_archive_avis_sms),
                          style = MaterialTheme.typography.bodySmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                          modifier = Modifier
                              .fillMaxWidth()
                              .background(MaterialTheme.colorScheme.surfaceContainer)
                              .padding(horizontal = 20.dp, vertical = 8.dp),
                      )
                  }
                  bullesProgrammees()
                  Composer(
                    containerColor = FindayTheme.colors.frame,
                    onSchedule = { haptics.longPress(); programmer = true },
                    channelLabel = if (joignable != null) {
                        stringResource(if (parInternet) R.string.internet_channel_internet else R.string.internet_channel_sms)
                    } else {
                        null
                    },
                    onChannelClick = if (joignable != null) ({ haptics.tap(); vm.basculerCanal() }) else null,
                    attachments = pieces,
                    attach = joindre,
                    onRemoveAttachment = { vm.removeAttachment(it) },
                    value = champ,
                    onValueChange = {
                        champ = it
                        vm.text.value = it.text
                    },
                    onSend = {
                        haptics.confirm()
                        vm.send(simEnvoi)
                    },
                    segments = remember(champ.text) {
                        if (champ.text.length > 60) c.smsSender.segmentCount(champ.text) else 1
                    },
                    simLabel = libelleSim,
                    onSimClick = if (sims.size > 1) ({ haptics.tap(); choixSim = true }) else null,
                    onQuickReplies = { haptics.tap(); reponses = true },
                  )
                }
            }
           }
          }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            InfoBanner(
                visible = inconnu && !bandeauInconnuFerme && (messages?.isNotEmpty() == true),
                icon = Icons.Outlined.PersonAdd,
                title = stringResource(R.string.msg_unknown_title),
                text = stringResource(R.string.msg_unknown_text),
                actionLabel = stringResource(R.string.common_add_contact),
                onAction = { nav.editContact(number = premiere) },
                onDismiss = { bandeauInconnuFerme = true },
            )
            Box(Modifier.weight(1f).fillMaxWidth().clip(SheetShape).background(FindayTheme.colors.sheet)) {
                // Fond sur sa propre couche : il change en fondu sans toucher aux messages.
                styleLu?.let { lu ->
                    Crossfade(lu, Modifier.matchParentSize(), tween(220), label = "fond") {
                        ChatBackdrop(it, Modifier.fillMaxSize())
                    }
                }
                when {
                    messages == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { FindayLoader() }
                    elements.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text(
                            stringResource(R.string.msg_conversation_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    else -> Box(
                        Modifier.fillMaxSize().pinchToZoom(
                            onZoom = { z ->
                                val avant = zoomTexte
                                zoomTexte = (zoomTexte * z).coerceIn(0.8f, 1.8f)
                                // Petit repère tactile en passant par la taille normale.
                                if ((avant < 1f) != (zoomTexte < 1f)) haptics.tap()
                                indicateurZoom = true
                            },
                            onEnd = {
                                indicateurZoom = false
                                val propre = styleLu?.takeIf { it.textScale != null }
                                scope.launch {
                                    if (propre != null && tid > 0) {
                                        c.prefs.setChatStyle(tid, propre.copy(textScale = zoomTexte))
                                    } else {
                                        c.prefs.setConversationZoom(zoomTexte)
                                    }
                                }
                            },
                        ),
                    ) {
                      val densite = LocalDensity.current
                      CompositionLocalProvider(LocalDensity provides Density(densite.density, densite.fontScale * zoomTexte)) {
                      ChatColors(style.bubble, style.received, animate = stylePret) {
                      LazyColumn(
                        state = listState,
                        reverseLayout = true,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(elements, key = { _, it -> it.key }, contentType = { _, it -> if (it is DayItem) 0 else 1 }) { i, el ->
                            when (el) {
                                is DayItem -> DayHeader(el.label, Modifier.animateItem())
                                is MsgItem -> MessageItem(
                                    item = el,
                                    asCard = enCartes,
                                    simLabel = if (el.message.viaInternet) {
                                        stringResource(R.string.internet_channel_internet)
                                    } else if (sims.size > 1 && el.message.subscriptionId >= 0) {
                                        c.sims.bySubscription(el.message.subscriptionId)?.let { stringResource(R.string.sim_slot, it.slotIndex + 1) }
                                    } else {
                                        null
                                    },
                                    onLink = surLien,
                                    onRetry = { vm.retry(el.message) },
                                    onCopy = {
                                        haptics.confirm()
                                        Actions.copy(context, el.message.body)
                                    },
                                    onCopyCode = { code ->
                                        haptics.confirm()
                                        Actions.copy(context, code, sensitive = true)
                                    },
                                    onShare = { Actions.shareText(context, el.message.body) },
                                    onDelete = if (parDefaut || el.message.viaInternet) {
                                        {
                                            if (settings.confirmDelete) {
                                                aSupprimer = el.message
                                            } else {
                                                haptics.reject()
                                                vm.deleteMessage(el.message)
                                            }
                                        }
                                    } else {
                                        null
                                    },
                                    onDetails = { details = el.message },
                                    modifier = Modifier.animateItem(),
                                    starred = el.message.key in etoiles,
                                    onToggleStar = { vm.setStarred(el.message, el.message.key !in etoiles) },
                                    highlight = terme,
                                    current = trouves.getOrNull(resultat) == i,
                                    internet = el.message.internetId?.let { detailsInternet[it] },
                                    gestes = el.message.internetId?.let { detailsInternet[it] }?.let(gestesDe),
                                    enEvidence = el.message.internetId != null && el.message.internetId == enEvidence,
                                    selectionActive = choisis.isNotEmpty(),
                                    selectionne = el.message.key in choisis,
                                    onSelectionner = {
                                        val k = el.message.key
                                        if (k !in choisis) haptics.tap()
                                        choisis = if (k in choisis) choisis - k else choisis + k
                                    },
                                    menuDemande = menuPour == el.message.key,
                                    onMenuDemandeVu = { menuPour = null },
                                )
                            }
                        }
                    }
                      }
                      }
                      // Pourcentage affiché pendant le pincement, puis effacé.
                      androidx.compose.animation.AnimatedVisibility(
                          visible = indicateurZoom,
                          enter = androidx.compose.animation.fadeIn(),
                          exit = androidx.compose.animation.fadeOut(),
                          modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
                      ) {
                          androidx.compose.material3.Surface(
                              shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                              color = MaterialTheme.colorScheme.inverseSurface,
                          ) {
                              Text(
                                  "${(zoomTexte * 100).toInt()} %",
                                  color = MaterialTheme.colorScheme.inverseOnSurface,
                                  style = MaterialTheme.typography.labelLarge,
                                  modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                              )
                          }
                      }
                    }
                }
            }
        }
    }
    }

    if (personnaliser) {
        ChatStyleSheet(
            style = style,
            title = stringResource(R.string.msg_style_title),
            onChange = { scope.launch { c.prefs.setChatStyle(tid, it) } },
            onApplyAll = {
                haptics.confirm()
                personnaliser = false
                scope.launch { c.prefs.setChatStyleForAll(style) }
            },
            onReset = { scope.launch { c.prefs.clearChatStyle(tid) } },
            onDismiss = { personnaliser = false },
        )
    }

    val compteAssociable = vm.compteInterne
    if (associer && compteAssociable != null) {
        DialogueAssociation(
            compteId = compteAssociable,
            onFait = { nom -> scope.launch { snackbar.showSnackbar(context.getString(R.string.internet_assoc_faite, nom)) } },
            onFermer = { associer = false },
        )
    }

    if (dialogueSourdine) {
        MuteDialog(
            onPick = { until ->
                dialogueSourdine = false
                haptics.confirm()
                vm.setMuted(until)
            },
            onDismiss = { dialogueSourdine = false },
        )
    }

    if (photoEnGrand && contact != null) {
        ContactPhotoViewer(contactId = contact.id, thumbnail = contact.photoUri, title = titre, onDismiss = { photoEnGrand = false })
    }

    if (reponses) {
        QuickRepliesSheet(
            onPick = { t ->
                haptics.tap()
                reponses = false
                val actuel = vm.text.value
                vm.text.value = if (actuel.isBlank()) t else "$actuel $t"
            },
            onManage = {
                reponses = false
                nav.settings(SettingsSections.QUICK_REPLIES)
            },
            onDismiss = { reponses = false },
        )
    }
    if (choixSim) {
        SimPickerDialog(
            sims = sims,
            onPick = { sim, retenir ->
                haptics.tap()
                choixSim = false
                simManuelle = sim.subscriptionId
                if (retenir) scope.launch { c.prefs.setSmsSubscriptionId(sim.subscriptionId) }
            },
            onDismiss = { choixSim = false },
        )
    }
    details?.let { m ->
        MessageDetailsDialog(
            m = m,
            adresse = if (PhoneNumbers.isInternal(m.address)) (if (m.isOutgoing) titre else m.author ?: titre) else PhoneNumbers.pretty(m.address),
            simLabel = c.sims.shortLabel(c.sims.bySubscription(m.subscriptionId)),
            onDismiss = { details = null },
        )
    }
    if (confirmerSuppressionChoisis) {
        ConfirmDialog(
            title = pluralStringResource(R.plurals.msg_supprimer_choisis_titre, choisis.size, choisis.size),
            text = stringResource(R.string.common_confirm_delete_text),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                confirmerSuppressionChoisis = false
                supprimerChoisis()
            },
            onDismiss = { confirmerSuppressionChoisis = false },
        )
    }
    aSupprimer?.let { m ->
        ConfirmDialog(
            title = stringResource(R.string.msg_delete_message_title),
            text = stringResource(R.string.common_confirm_delete_text),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                haptics.reject()
                vm.deleteMessage(m)
            },
            onDismiss = { aSupprimer = null },
        )
    }
    supprimerPourTous?.let { m ->
        ConfirmDialog(
            title = stringResource(R.string.internet_supprimer_tous_titre),
            text = stringResource(R.string.internet_supprimer_tous_texte),
            confirmLabel = stringResource(R.string.internet_supprimer_pour_tous),
            onConfirm = {
                haptics.reject()
                vm.supprimerPourTous(m)
            },
            onDismiss = { supprimerPourTous = null },
        )
    }
    autresReactions?.let { m ->
        SelecteurReaction(
            onChoisir = { code ->
                autresReactions = null
                haptics.tap()
                val mienne = m.reactions.firstOrNull { it.mienne }?.code
                vm.reagir(m, if (code == mienne) null else code)
            },
            onDismiss = { autresReactions = null },
        )
    }
    DialoguesModeration(moderation) { avis -> scope.launch { snackbar.showSnackbar(avis) } }
    if (supprimerConversation) {
        ConfirmDialog(
            title = stringResource(R.string.common_confirm_delete_title),
            text = stringResource(R.string.common_confirm_delete_text),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                haptics.reject()
                vm.deleteConversation { quitter() }
            },
            onDismiss = { supprimerConversation = false },
        )
    }
    if (categorie) {
        CategoryDialog(
            current = categorieActuelle,
            onPick = {
                haptics.confirm()
                vm.setCategory(it)
            },
            onDismiss = { categorie = false },
        )
    }
    lienNumero?.let { n ->
        PhoneLinkDialog(
            number = n,
            onCall = {
                lienNumero = null
                appeler(n)
            },
            onMessage = {
                lienNumero = null
                nav.conversationWith(n)
            },
            onCopy = {
                lienNumero = null
                haptics.confirm()
                Actions.copy(context, n)
            },
            onDismiss = { lienNumero = null },
        )
    }
}

/** Barre du haut de la discussion, pour la transition entre ses trois formes. */
private const val BARRE_NORMALE = 0
private const val BARRE_RECHERCHE = 1
private const val BARRE_SELECTION = 2

/**
 * Construit la liste affichée (du plus récent au plus ancien, la liste étant
 * inversée) : regroupe les messages proches du même côté et insère un
 * séparateur au-dessus du premier message de chaque journée.
 */
private fun buildItems(list: List<Message>, today: String, yesterday: String): List<ChatItem> {
    fun proches(a: Message, b: Message) =
        a.isOutgoing == b.isOutgoing && a.author == b.author &&
            abs(a.date - b.date) < 3 * 60_000L &&
            Dates.sameDay(a.date, b.date) &&
            a.box != BoiteMessage.FAILED && b.box != BoiteMessage.FAILED
    val out = ArrayList<ChatItem>(list.size + 16)
    list.forEachIndexed { i, m ->
        val plusRecent = list.getOrNull(i - 1)
        val plusAncien = list.getOrNull(i + 1)
        out += MsgItem(
            message = m,
            olderSame = plusAncien != null && proches(plusAncien, m),
            newerSame = plusRecent != null && proches(m, plusRecent),
        )
        if (plusAncien == null || !Dates.sameDay(plusAncien.date, m.date)) {
            out += DayItem(Dates.day(m.date, today = today, yesterday = yesterday), "j" + Dates.dayOf(m.date))
        }
    }
    return out
}

/** Détails d'un message : date complète, sens, SIM, état réel (CDC 9). */
@Composable
private fun MessageDetailsDialog(m: Message, adresse: String, simLabel: String?, onDismiss: () -> Unit) {
    val lignes = buildList {
        add(stringResource(if (m.isOutgoing) R.string.msg_detail_to else R.string.msg_detail_from, adresse))
        add(stringResource(if (m.isOutgoing) R.string.msg_detail_sent_at else R.string.msg_detail_received_at, Dates.full(m.date)))
        if (simLabel != null) add(simLabel)
        // Message lu dans la base d'un compte déconnecté ou ancien : le compte est nommé, discrètement.
        m.compteArchive?.let { compte ->
            add(
                if (compte.isBlank()) stringResource(R.string.internet_archive_compte_inconnu)
                else stringResource(R.string.internet_archive_compte, compte),
            )
        }
        add(
            stringResource(
                when {
                    m.viaInternet -> R.string.internet_channel_internet
                    m.isMms -> R.string.msg_detail_type_mms
                    else -> R.string.msg_detail_type_sms
                },
            ),
        )
        when (m.box) {
            BoiteMessage.SENDING -> add(stringResource(R.string.msg_status_sending))
            BoiteMessage.FAILED -> add(stringResource(R.string.msg_status_failed))
            else -> Unit
        }
        if (m.viaInternet && m.isOutgoing && m.box != BoiteMessage.FAILED && m.box != BoiteMessage.SENDING) {
            // Message Internet : les trois dates, celles des accusés étant celles du serveur. Une date
            // inconnue (message d'avant leur enregistrement) ne s'invente pas : l'état seul est dit.
            val remis = m.delivery == com.finday.app.data.sms.Delivery.DELIVERED
            add(
                when {
                    m.deliveredAt > 0L -> stringResource(R.string.msg_detail_delivered_at, Dates.full(m.deliveredAt))
                    remis -> stringResource(R.string.msg_status_delivered)
                    else -> stringResource(R.string.msg_detail_not_delivered)
                },
            )
            add(
                when {
                    m.readAt > 0L -> stringResource(R.string.msg_detail_read_at, Dates.full(m.readAt))
                    m.seen -> stringResource(R.string.msg_detail_read)
                    else -> stringResource(R.string.msg_detail_not_read)
                },
            )
        } else if (m.delivery == com.finday.app.data.sms.Delivery.DELIVERED) {
            add(stringResource(R.string.msg_status_delivered))
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.msg_details), modifier = Modifier.semantics { heading() }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                lignes.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_ok)) } },
    )
}

/** Numéro trouvé dans un message : appeler, écrire ou copier. */
@Composable
private fun PhoneLinkDialog(
    number: String,
    onCall: () -> Unit,
    onMessage: () -> Unit,
    onCopy: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(PhoneNumbers.pretty(number), modifier = Modifier.semantics { heading() }) },
        text = {
            Column {
                listOf(
                    Triple(Icons.Outlined.Call, R.string.common_call, onCall),
                    Triple(Icons.Outlined.Sms, R.string.common_message, onMessage),
                    Triple(Icons.Outlined.ContentCopy, R.string.common_copy, onCopy),
                ).forEach { (icone, libelle, action) ->
                    Row(
                        Modifier.fillMaxWidth().clickable(onClick = action).padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(icone, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(16.dp))
                        Text(stringResource(libelle), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
