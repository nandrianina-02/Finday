package com.finday.app.ui.messages

import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.rounded.Star
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.ui.rememberHaptics
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.ContactPage
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.text.font.FontStyle
import com.finday.app.unichat.EtatMessageInternet
import com.finday.app.unichat.MessageInternet
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import com.finday.app.core.ui.Mouvement
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import com.finday.app.R
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.util.Dates
import com.finday.app.core.util.Emojis
import com.finday.app.core.util.LinkSpan
import com.finday.app.core.util.Links
import com.finday.app.core.util.Otp
import com.finday.app.data.sms.Box as BoiteMessage
import com.finday.app.data.sms.Delivery
import com.finday.app.data.sms.Message
import com.finday.app.data.sms.MmsPart

/** Élément de la liste d'une discussion : séparateur de journée ou message. */
internal sealed interface ChatItem {
    val key: String
}

internal data class DayItem(val label: String, override val key: String) : ChatItem

internal data class MsgItem(
    val message: Message,
    /** Le message précédent (plus ancien) vient du même côté, peu avant : bulles resserrées. */
    val olderSame: Boolean,
    val newerSame: Boolean,
) : ChatItem {
    override val key: String get() = message.key
}

/** Séparateur de journée (CDC 7). */
@Composable
internal fun DayHeader(label: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Texte d'un message avec ses liens, numéros, adresses et codes USSD
 * cliquables (CDC 7).
 */
@Composable
internal fun LinkText(
    text: String,
    color: Color,
    linkColor: Color,
    style: TextStyle,
    onLink: (LinkSpan) -> Unit,
    /** Terme recherché dans la conversation, surligné partout où il apparaît. */
    highlight: String? = null,
    highlightColor: Color = Color.Transparent,
) {
    val courant by rememberUpdatedState(onLink)
    val annote = remember(text, linkColor, highlight, highlightColor) {
        val spans = Links.find(text)
        buildAnnotatedString {
            append(text)
            if (!highlight.isNullOrBlank()) {
                var i = text.indexOf(highlight, ignoreCase = true)
                while (i >= 0) {
                    addStyle(SpanStyle(background = highlightColor), i, i + highlight.length)
                    i = text.indexOf(highlight, i + highlight.length, ignoreCase = true)
                }
            }
            spans.forEach { s ->
                addLink(
                    LinkAnnotation.Clickable(
                        tag = s.type.name,
                        styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                        linkInteractionListener = LinkInteractionListener { courant(s) },
                    ),
                    s.start,
                    s.end,
                )
            }
        }
    }
    Text(annote, style = style, color = color)
}

/**
 * Un message de la discussion : bulle pour une conversation entre personnes,
 * carte pleine largeur pour un message de service (CDC 6). La forme des
 * bulles est propre à Finday : coins de 18 dp, le coin côté expéditeur réduit
 * en bas de groupe, sans pointe (CDC 14.3).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MessageItem(
    item: MsgItem,
    asCard: Boolean,
    simLabel: String?,
    onLink: (LinkSpan) -> Unit,
    onRetry: () -> Unit,
    onCopy: () -> Unit,
    onCopyCode: (String) -> Unit,
    onShare: () -> Unit,
    onDelete: (() -> Unit)?,
    onDetails: () -> Unit,
    modifier: Modifier = Modifier,
    /** Message marqué important : étoile dans la bulle. */
    starred: Boolean = false,
    onToggleStar: (() -> Unit)? = null,
    /** Terme recherché, et vrai si ce message est le résultat courant. */
    highlight: String? = null,
    current: Boolean = false,
    /** Message Internet et actions qui lui sont propres (réponse, réaction, modification) ; null pour un SMS ou un MMS. */
    internet: MessageInternet? = null,
    gestes: GestesInternet? = null,
    /** Mis brièvement en évidence quand on arrive depuis une citation. */
    enEvidence: Boolean = false,
    /** Sélection de messages en cours : un toucher choisit le message au lieu d'agir. */
    selectionActive: Boolean = false,
    selectionne: Boolean = false,
    /** Ajoute ou retire ce message de la sélection ; null : pas de sélection possible (pas d'entrée « Sélectionner »). */
    onSelectionner: (() -> Unit)? = null,
    /** Menu du message demandé depuis la barre de sélection (« Plus d'options »). */
    menuDemande: Boolean = false,
    onMenuDemandeVu: () -> Unit = {},
) {
    val m = item.message
    val sortant = m.isOutgoing
    val supprime = internet?.etat == EtatMessageInternet.SUPPRIME
    val liseret by animateColorAsState(if (enEvidence) MaterialTheme.colorScheme.primary else Color.Transparent, tween(300), label = "liseret")
    val couleurs = FindayTheme.colors
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()
    // Appui long : vibration puis menu du message (réactions, répondre, copier…, et
    // « Sélectionner » pour choisir plusieurs messages). Une sélection déjà en cours
    // coche ou décoche simplement le message, comme le toucher.
    val ouvrirMenu: () -> Unit = {
        haptics.longPress()
        if (selectionActive && onSelectionner != null) onSelectionner() else menu = true
    }
    // Toucher simple : ne fait rien hors sélection (les liens ont leur propre toucher).
    val toucher: () -> Unit = { if (selectionActive) onSelectionner?.invoke() }
    LaunchedEffect(menuDemande) {
        if (menuDemande) {
            menu = true
            onMenuDemandeVu()
        }
    }
    val fondSelection by animateColorAsState(
        if (selectionne) scheme.primary.copy(alpha = 0.14f) else Color.Transparent,
        tween(160),
        label = "selection",
    )
    val libelleOptions = stringResource(R.string.common_more)
    val code = remember(m.body, sortant) { if (sortant) null else Otp.extract(m.body) }
    val largeurMax = (LocalConfiguration.current.screenWidthDp * 0.8f).dp
    // Le résultat courant est plus marqué que les autres occurrences.
    val surlignage = scheme.primary.copy(alpha = if (current) 0.45f else 0.2f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(fondSelection)
            .semantics { selected = selectionne }
            .padding(top = if (item.olderSame) 2.dp else 8.dp)
            .revealOnScroll()
            .glisserPourRepondre(gestes?.peutRepondre == true && !supprime && !selectionActive) { gestes?.onRepondre?.invoke() },
        horizontalAlignment = if (sortant) Alignment.End else Alignment.Start,
    ) {
        // Groupe Internet : le nom de l'auteur précède son premier message d'une série (jamais pour les miens).
        val auteur = m.author
        if (auteur != null && !sortant && !item.olderSame) {
            Text(
                auteur,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.primary,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp, bottom = 2.dp),
            )
        }
        Box {
            if (asCard && !sortant && internet == null) {
                val forme = RoundedCornerShape(14.dp)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(forme)
                        .background(couleurs.serviceCard)
                        .border(0.8.dp, couleurs.serviceCardBorder, forme)
                        .combinedClickable(onClick = toucher, onLongClick = ouvrirMenu, onLongClickLabel = libelleOptions)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    m.subject?.let {
                        Text(it, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                        Spacer(Modifier.size(4.dp))
                    }
                    if (m.mmsPending) MmsPendingRow(m, scheme.onSurface) else MmsParts(m.parts, scheme.onSurface)
                    if (m.body.isNotBlank()) {
                        LinkText(m.body, scheme.onSurface, scheme.primary, MaterialTheme.typography.bodyLarge, onLink, highlight, surlignage)
                    }
                    Spacer(Modifier.size(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        EtoileImportant(starred, couleurs.bubbleMeta, espace = true)
                        Text(
                            listOfNotNull(simLabel, Dates.time(m.date)).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = couleurs.bubbleMeta,
                        )
                    }
                }
            } else {
                // Même arrondi que les messages de l'agent Finday, pour toutes les discussions
                // (SMS et Internet) : coin adouci en haut côté expéditeur, les autres larges ;
                // dans une série, les coins qui se touchent restent adoucis.
                val grand = 18.dp
                val serre = 6.dp
                val forme = if (sortant) {
                    RoundedCornerShape(
                        topStart = grand,
                        topEnd = serre,
                        bottomEnd = if (item.newerSame) serre else grand,
                        bottomStart = grand,
                    )
                } else {
                    RoundedCornerShape(
                        topStart = serre,
                        topEnd = grand,
                        bottomEnd = grand,
                        bottomStart = if (item.newerSame) serre else grand,
                    )
                }
                val fond = if (sortant) couleurs.bubbleSent else couleurs.bubbleReceived
                val texte = if (sortant) couleurs.onBubbleSent else couleurs.onBubbleReceived
                // Message fait seulement d'émojis, sans pièce jointe ni citation : en grand, sans bulle.
                val enGrand = remember(m.body) { Emojis.decouper(m.body) }
                    ?.takeIf { !supprime && m.subject == null && m.parts.isEmpty() && !m.mmsPending && internet?.citation == null }
                if (enGrand != null) {
                    EmojisEnGrand(
                        emojis = enGrand,
                        cle = m.key,
                        liseret = liseret,
                        onLongClick = ouvrirMenu,
                        onClick = if (selectionActive) onSelectionner else null,
                        libelleOptions = libelleOptions,
                        meta = {
                            EtoileImportant(starred, couleurs.bubbleMeta)
                            if (simLabel != null) {
                                Text(simLabel, style = MaterialTheme.typography.labelSmall, color = couleurs.bubbleMeta)
                            }
                            Text(Dates.time(m.date), style = MaterialTheme.typography.labelSmall, color = couleurs.bubbleMeta)
                            when {
                                m.box == BoiteMessage.SENDING -> Icon(
                                    Icons.Outlined.Schedule,
                                    stringResource(R.string.msg_status_sending),
                                    tint = couleurs.bubbleMeta,
                                    modifier = Modifier.size(13.dp),
                                )
                                m.seen -> Text(stringResource(R.string.msg_status_seen), style = MaterialTheme.typography.labelSmall, color = couleurs.bubbleMeta)
                                m.delivery == Delivery.DELIVERED -> Text(stringResource(R.string.msg_status_delivered), style = MaterialTheme.typography.labelSmall, color = couleurs.bubbleMeta)
                                m.delivery == Delivery.FAILED -> Text(stringResource(R.string.msg_status_not_delivered), style = MaterialTheme.typography.labelSmall, color = scheme.error)
                            }
                        },
                    )
                } else Column(
                    Modifier
                        .widthIn(max = largeurMax)
                        .clip(forme)
                        .background(fond)
                        .then(if (!sortant && !couleurs.isDark) Modifier.border(0.6.dp, couleurs.serviceCardBorder, forme) else Modifier)
                        .border(2.dp, liseret, forme)
                        .combinedClickable(onClick = toucher, onLongClick = ouvrirMenu, onLongClickLabel = libelleOptions)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    val citation = internet?.citation
                    if (citation != null && gestes != null) {
                        CitationBloc(
                            citation = citation,
                            auteur = gestes.nomDe(citation.de),
                            couleurTexte = texte,
                            couleurAccent = if (sortant) texte else scheme.primary,
                            onClick = { gestes.onAllerA(citation.id) },
                        )
                    }
                    m.subject?.let {
                        Text(it, style = MaterialTheme.typography.titleSmall, color = texte)
                    }
                    if (m.mmsPending) MmsPendingRow(m, texte) else MmsParts(m.parts, texte)
                    if (supprime) {
                        Text(
                            stringResource(R.string.internet_message_supprime),
                            style = MaterialTheme.typography.bodyLarge,
                            fontStyle = FontStyle.Italic,
                            color = texte.copy(alpha = 0.7f),
                        )
                    } else if (m.body.isNotBlank()) {
                        LinkText(m.body, texte, if (sortant) texte else scheme.primary, MaterialTheme.typography.bodyLarge, onLink, highlight, surlignage)
                    }
                    Row(
                        Modifier.align(Alignment.End).padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        EtoileImportant(starred, couleurs.bubbleMeta)
                        if (simLabel != null) {
                            Text(simLabel, style = MaterialTheme.typography.labelSmall, color = couleurs.bubbleMeta)
                        }
                        if (internet?.modifie == true) {
                            Text(stringResource(R.string.internet_modifie), style = MaterialTheme.typography.labelSmall, color = couleurs.bubbleMeta)
                        }
                        Text(Dates.time(m.date), style = MaterialTheme.typography.labelSmall, color = couleurs.bubbleMeta)
                        when {
                            m.box == BoiteMessage.SENDING -> Icon(
                                Icons.Outlined.Schedule,
                                stringResource(R.string.msg_status_sending),
                                tint = couleurs.bubbleMeta,
                                modifier = Modifier.size(13.dp),
                            )
                            // Lecture accusée par le correspondant : message Internet seulement, jamais un SMS (CDC 9, 14.3).
                            m.seen -> Text(
                                stringResource(R.string.msg_status_seen),
                                style = MaterialTheme.typography.labelSmall,
                                color = couleurs.bubbleMeta,
                            )
                            // Accusé de remise affiché seulement s'il a été fourni par l'opérateur (CDC 9).
                            m.delivery == Delivery.DELIVERED -> Text(
                                stringResource(R.string.msg_status_delivered),
                                style = MaterialTheme.typography.labelSmall,
                                color = couleurs.bubbleMeta,
                            )
                            m.delivery == Delivery.FAILED -> Text(
                                stringResource(R.string.msg_status_not_delivered),
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.error,
                            )
                        }
                    }
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (gestes != null && internet != null && !supprime) {
                    val mienne = internet.reactions.firstOrNull { it.mienne }?.code
                    if (gestes.peutReagir) {
                        RangeeChoixReaction(
                            mienne = mienne,
                            onChoisir = { code ->
                                menu = false
                                haptics.tap()
                                gestes.onReagir(if (code == mienne) null else code)
                            },
                            onAutres = {
                                menu = false
                                gestes.onAutresReactions()
                            },
                        )
                    }
                    if (gestes.peutRepondre) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.internet_repondre)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Reply, null) },
                            onClick = {
                                menu = false
                                gestes.onRepondre()
                            },
                        )
                    }
                }
                if (m.body.isNotBlank() && !supprime) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.common_copy)) },
                        leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                        onClick = {
                            menu = false
                            onCopy()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.common_share)) },
                        leadingIcon = { Icon(Icons.Outlined.Share, null) },
                        onClick = {
                            menu = false
                            onShare()
                        },
                    )
                }
                if (gestes != null && !supprime && gestes.peutModifier()) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.internet_modifier)) },
                        leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                        onClick = {
                            menu = false
                            gestes.onModifier()
                        },
                    )
                }
                if (onToggleStar != null && !supprime) {
                    DropdownMenuItem(
                        text = { Text(stringResource(if (starred) R.string.msg_unstar else R.string.msg_star)) },
                        leadingIcon = { Icon(if (starred) Icons.Outlined.StarOutline else Icons.Rounded.Star, null) },
                        onClick = {
                            menu = false
                            haptics.confirm()
                            onToggleStar()
                        },
                    )
                }
                if (onDelete != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(if (gestes?.onSupprimerPourTous != null && !supprime) R.string.internet_supprimer_pour_moi else R.string.common_delete)) },
                        leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                        onClick = {
                            menu = false
                            onDelete()
                        },
                    )
                }
                val pourTous = gestes?.onSupprimerPourTous
                if (pourTous != null && !supprime) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.internet_supprimer_pour_tous)) },
                        leadingIcon = { Icon(Icons.Outlined.DeleteForever, null) },
                        onClick = {
                            menu = false
                            pourTous()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_details)) },
                    leadingIcon = { Icon(Icons.Outlined.Info, null) },
                    onClick = {
                        menu = false
                        onDetails()
                    },
                )
                // Entrée dans la sélection de plusieurs messages, ce message déjà choisi.
                if (onSelectionner != null && !selectionActive) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.msg_selectionner)) },
                        leadingIcon = { Icon(Icons.Outlined.CheckCircle, null) },
                        onClick = {
                            menu = false
                            onSelectionner()
                        },
                    )
                }
            }
        }

        if (internet != null && gestes != null) {
            // À cheval sur le bas de la bulle, côté de l'expéditeur : la réaction se lit comme
            // attachée au message, pas comme une ligne de plus. Composée même vide (elle n'affiche
            // alors rien) pour savoir quelles réactions la bulle montrait déjà.
            RangeeReactions(
                idMessage = internet.id,
                groupes = internet.reactions,
                onToucher = { g ->
                    haptics.tap()
                    gestes.onReagir(if (g.mienne) null else g.code)
                },
                modifier = Modifier.offset(y = (-8).dp).padding(horizontal = 10.dp),
            )
        }

        if (m.box == BoiteMessage.FAILED) {
            Row(
                Modifier
                    .padding(top = 4.dp)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onRetry, role = Role.Button)
                    // Annoncé dès qu'il apparaît : l'envoi vient d'échouer (CDC 20).
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.ErrorOutline, null, tint = scheme.error, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.msg_failed_retry), style = MaterialTheme.typography.labelMedium, color = scheme.error)
            }
        }

        // Code à usage unique : copié sans être affiché ailleurs ni journalisé (CDC 7, 17).
        if (code != null) {
            AssistChip(
                onClick = { onCopyCode(code) },
                label = { Text(stringResource(R.string.msg_copy_code)) },
                leadingIcon = { Icon(Icons.Outlined.ContentCopy, null, Modifier.size(AssistChipDefaults.IconSize)) },
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/**
 * Pièces jointes d'un MMS : images en vignette, autres médias sur une ligne (CDC 8).
 * [color] : encre de la bulle. Sans elle, le libellé prenait la couleur du thème et
 * devenait illisible sur une bulle de couleur personnalisée.
 */
@Composable
private fun MmsParts(parts: List<MmsPart>, color: Color) {
    if (parts.isEmpty()) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Toucher une pièce l'ouvre dans l'application adaptée (galerie, lecteur).
    val ouvrir: (MmsPart) -> Unit = { p -> scope.launch { openMmsPart(context, p) } }
    // Une photo s'affiche d'abord en grand dans Finday ; « Ouvrir avec » reste
    // proposé dans la visionneuse. Vidéos et fichiers vont à l'application adaptée.
    var enGrand by remember { mutableStateOf<MmsPart?>(null) }
    val titre = LocalConversationTitle.current
    enGrand?.let { p ->
        com.finday.app.core.ui.PhotoViewer(
            model = p.uri,
            title = titre,
            onDismiss = { enGrand = null },
            onOpenWith = { ouvrir(p) },
        )
    }
    Column(Modifier.padding(bottom = 4.dp)) {
        parts.forEach { p ->
            if (p.isImage) {
                AsyncImage(
                    model = p.uri,
                    contentDescription = stringResource(R.string.msg_part_image),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .padding(vertical = 2.dp)
                        .width(220.dp)
                        .heightIn(min = 120.dp, max = 260.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { enGrand = p },
                )
            } else {
                val (icone, libelle) = when {
                    p.isVideo -> Icons.Outlined.Movie to R.string.msg_part_video
                    p.isAudio -> Icons.Outlined.AudioFile to R.string.msg_part_audio
                    p.isVcard -> Icons.Outlined.ContactPage to R.string.msg_part_contact
                    else -> Icons.Outlined.AttachFile to R.string.msg_part_file
                }
                Row(Modifier.clickable { ouvrir(p) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icone, null, tint = color.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(libelle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = color,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Étoile d'un message important, dans la ligne d'heure de la bulle. Elle apparaît en
 * grandissant quand on marque le message, et s'efface quand on retire la marque ; une bulle
 * déjà marquée qui arrive à l'écran l'affiche sans animation.
 */
@Composable
private fun EtoileImportant(starred: Boolean, teinte: Color, espace: Boolean = false) {
    androidx.compose.animation.AnimatedVisibility(
        visible = starred,
        enter = scaleIn(Mouvement.entree()) + fadeIn(Mouvement.entree()),
        exit = scaleOut(Mouvement.sortie()) + fadeOut(Mouvement.sortie()),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Star, stringResource(R.string.msg_starred_label), tint = teinte, modifier = Modifier.size(13.dp))
            if (espace) Spacer(Modifier.width(4.dp))
        }
    }
}
