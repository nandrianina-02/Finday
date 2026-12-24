package com.finday.app.ui.messages

import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.MarkChatUnread
import androidx.compose.material.icons.outlined.MarkChatRead
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Unarchive
import kotlin.math.abs
import androidx.compose.ui.layout.onSizeChanged
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.theme.FindayTheme
import kotlinx.coroutines.flow.drop
import androidx.compose.runtime.snapshotFlow
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import android.content.Context
import android.provider.Telephony
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.finday.app.R
import com.finday.app.core.agent.AgentFinday
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.AvatarKind
import com.finday.app.core.ui.CountBadge
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.util.Category
import com.finday.app.core.util.Dates
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.sms.Conversation

/** Libellé d'une catégorie automatique (CDC 6). */
@Composable
internal fun categoryLabel(c: Category): String = stringResource(
    when (c) {
        Category.PERSONAL -> R.string.msg_cat_personal
        Category.SERVICES -> R.string.msg_cat_services
        Category.CODES -> R.string.msg_cat_codes
        Category.PROMOTIONS -> R.string.msg_cat_promotions
    },
)

/**
 * Clé de teinte d'avatar, la même que dans les Contacts (avatarKey : numéro ramené par
 * [PhoneNumbers.key]) : « +261 34… » et « 034… » donnaient deux couleurs, et l'interlocuteur
 * changeait de teinte entre l'onglet Messages et sa fiche. Vide, l'avatar se rabat sur le nom.
 */
internal fun cleAvatar(adresse: String?): String? = PhoneNumbers.key(adresse).takeIf { it.isNotEmpty() }

internal fun avatarKind(c: Conversation): AvatarKind = when {
    c.isGroup || c.address.startsWith(PhoneNumbers.INTERNAL_GROUP) -> AvatarKind.GROUP
    PhoneNumbers.isShortCode(c.address) -> AvatarKind.SERVICE
    else -> AvatarKind.PERSON
}

/**
 * Signale au fournisseur SMS qu'il faut relire les conversations : la liste
 * partagée a pu être chargée avant que l'autorisation soit accordée.
 */
internal fun refreshSmsProvider(context: Context) {
    runCatching { context.contentResolver.notifyChange(Telephony.Sms.CONTENT_URI, null) }
}

/**
 * État du dernier message quand il vient de l'utilisateur, affiché comme un mot court
 * devant l'aperçu. Les pictogrammes ne servent plus qu'aux bulles et aux détails.
 */
internal enum class EtatEnvoi(val icone: ImageVector, val libelle: Int) {
    EN_COURS(Icons.Outlined.Schedule, R.string.msg_status_sending),
    ENVOYE(Icons.Outlined.CheckCircle, R.string.etat_envoi_envoye),
    REMIS(Icons.Filled.CheckCircle, R.string.msg_status_delivered),
    NON_REMIS(Icons.Outlined.ErrorOutline, R.string.msg_status_not_delivered),
    ECHEC(Icons.Outlined.ErrorOutline, R.string.etat_court_echec),
    ;

    companion object {
        fun de(boite: com.finday.app.data.sms.Box, remise: com.finday.app.data.sms.Delivery): EtatEnvoi? = when (boite) {
            com.finday.app.data.sms.Box.SENDING -> EN_COURS
            com.finday.app.data.sms.Box.FAILED -> ECHEC
            com.finday.app.data.sms.Box.SENT -> when (remise) {
                com.finday.app.data.sms.Delivery.DELIVERED -> REMIS
                com.finday.app.data.sms.Delivery.FAILED -> NON_REMIS
                else -> ENVOYE
            }
            else -> null
        }
    }
}

/**
 * Aperçu d'une conversation : brouillon, ou mot d'état coloré suivi du dernier message.
 * Partagé par la liste et la recherche pour qu'une même conversation se lise pareil.
 * Rend aussi le libellé complet de l'état, destiné à TalkBack.
 */
@Composable
internal fun rememberApercuConversation(c: Conversation): Pair<AnnotatedString, String?> {
    val scheme = MaterialTheme.colorScheme
    val brouillon = stringResource(R.string.msg_draft_prefix)
    val pieceJointe = stringResource(R.string.msg_preview_attachment)
    // Dernier message écrit par l'utilisateur : un mot d'état court devant l'aperçu
    // (« Envoyé · », « Remis · »…) plutôt qu'un préfixe « Vous : » ou des coches, que
    // toutes les messageries emploient déjà.
    // L'échec se lit aussi sur le dernier message : la date d'échec du fil ne coïncide pas sur tous les téléphones.
    val etatEnvoi = when {
        c.draft != null -> null
        c.hasError -> EtatEnvoi.ECHEC
        else -> EtatEnvoi.de(c.lastBox, c.lastDelivery)
    }
    val libelleEnvoi = etatEnvoi?.let { stringResource(it.libelle) }
    val motEnvoi = etatEnvoi?.let { stringResource(if (it == EtatEnvoi.EN_COURS) R.string.etat_court_envoi else it.libelle) }
    // Une couleur par état, distincte de celle de l'aperçu : le mot se détache du message.
    val couleurEnvoi = when (etatEnvoi) {
        EtatEnvoi.EN_COURS -> FindayTheme.colors.warning
        EtatEnvoi.ENVOYE -> scheme.primary
        EtatEnvoi.REMIS -> FindayTheme.colors.success
        EtatEnvoi.NON_REMIS, EtatEnvoi.ECHEC, null -> scheme.error
    }
    val apercu: AnnotatedString = remember(c.draft, c.snippet, c.hasAttachment, motEnvoi, couleurEnvoi, scheme.primary, scheme.error, scheme.onSurfaceVariant) {
        when {
            c.draft != null -> buildAnnotatedString {
                withStyle(SpanStyle(color = scheme.primary, fontWeight = FontWeight.Medium)) { append("$brouillon ") }
                append(c.draft.replace('\n', ' '))
            }
            else -> buildAnnotatedString {
                if (motEnvoi != null) {
                    withStyle(SpanStyle(color = couleurEnvoi, fontWeight = FontWeight.Medium)) { append("$motEnvoi \u00B7 ") }
                }
                append(if (c.snippet.isBlank() && c.hasAttachment) pieceJointe else c.snippet.replace('\n', ' '))
            }
        }
    }
    return apercu to libelleEnvoi
}

/** Ligne de conversation (CDC 14.1) : avatar rond, nom, aperçu, heure et compteur à droite. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ConversationRow(
    c: Conversation,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    /** Conversation ouverte dans la colonne de droite (tablette). */
    highlighted: Boolean = false,
    /** Toucher la photo de l'interlocuteur l'affiche en grand, comme dans une messagerie. */
    onAvatarClick: (() -> Unit)? = null,
) {
    val unread = c.unread > 0
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    // Fond opaque à la couleur de la feuille : sans lui, le fond du balayage
    // d'archivage transparaîtrait sous la ligne au repos.
    val fond by animateColorAsState(
        when {
            selected -> scheme.primaryContainer
            highlighted -> scheme.surfaceContainerHigh
            else -> FindayTheme.colors.sheet
        },
        tween(180),
        label = "fond",
    )
    val (apercu, libelleEnvoi) = rememberApercuConversation(c)
    // Une seule phrase pour TalkBack : nom, non-lus, épingle, aperçu, heure (CDC 20).
    val resources = LocalContext.current.resources
    val epinglee = stringResource(R.string.msg_pinned)
    val sourdine = stringResource(R.string.msg_muted)
    val quand = Dates.short(c.date, yesterday = stringResource(R.string.common_yesterday))
    val libelleOuvrir = stringResource(R.string.a11y_open)
    val libelleSelection = stringResource(R.string.a11y_select)
    val ouvrir = onClick
    val choisir: () -> Unit = {
        haptics.longPress()
        onLongClick()
    }
    val description = listOfNotNull(
        c.title,
        if (unread) resources.getQuantityString(R.plurals.a11y_unread, c.unread, c.unread) else null,
        if (c.pinned) epinglee else null,
        if (c.muted) sourdine else null,
        libelleEnvoi,
        apercu.text.takeIf { it.isNotBlank() },
        quand,
    ).joinToString(", ")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(fond)
            .combinedClickable(onClick = onClick, onLongClick = choisir)
            .clearAndSetSemantics {
                contentDescription = description
                this.selected = selected
                // « this. » : le nom désigne l'action d'accessibilité, pas le paramètre homonyme.
                this.onClick(label = libelleOuvrir) { ouvrir(); true }
                this.onLongClick(label = libelleSelection) { choisir(); true }
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp)) {
            Crossfade(selected, animationSpec = tween(180), label = "selection") { s ->
                if (s) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(scheme.primary),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Check, null, tint = scheme.onPrimary) }
                } else if (c.threadId == AgentFinday.FIL) {
                    com.finday.app.core.ui.AvatarFinday(size = 48.dp)
                } else {
                    val photo = onAvatarClick != null && c.photoUri != null
                    Avatar(
                        name = c.title,
                        key = cleAvatar(c.address),
                        photoUri = c.photoUri,
                        size = 48.dp,
                        kind = avatarKind(c),
                        modifier = if (photo) Modifier.clip(CircleShape).clickable { onAvatarClick?.invoke() } else Modifier,
                    )
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    c.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (c.muted) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Outlined.NotificationsOff,
                        stringResource(R.string.msg_muted),
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    Dates.short(c.date, yesterday = stringResource(R.string.common_yesterday)),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (unread) scheme.primary else scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    apercu,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (unread) scheme.onSurface else scheme.onSurfaceVariant,
                    fontWeight = if (unread) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (c.pinned) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Rounded.PushPin, stringResource(R.string.msg_pinned), tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                }
                if (unread) CountBadge(c.unread, Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** Action d'un balayage de ligne, réglable dans les paramètres (CDC 6). */
internal enum class SwipeAction(val key: String) {
    ARCHIVE("archive"), DELETE("delete"), READ("read"), NONE("none");

    companion object {
        fun of(key: String?, defaut: SwipeAction): SwipeAction = entries.firstOrNull { it.key == key } ?: defaut
    }
}

/** Apparence d'une action de balayage pour une conversation donnée. */
private data class SwipeLook(val icon: ImageVector, val label: String, val destructive: Boolean)

@Composable
private fun lookOf(action: SwipeAction, c: Conversation, archivedList: Boolean): SwipeLook? = when (action) {
    SwipeAction.ARCHIVE -> if (archivedList) {
        SwipeLook(Icons.Outlined.Unarchive, stringResource(R.string.msg_unarchive), false)
    } else {
        SwipeLook(Icons.Outlined.Archive, stringResource(R.string.msg_archive), false)
    }
    SwipeAction.DELETE -> SwipeLook(Icons.Outlined.Delete, stringResource(R.string.common_delete), true)
    SwipeAction.READ -> if (c.unread > 0) {
        SwipeLook(Icons.Outlined.MarkChatRead, stringResource(R.string.msg_mark_read), false)
    } else {
        SwipeLook(Icons.Outlined.MarkChatUnread, stringResource(R.string.msg_mark_unread), false)
    }
    SwipeAction.NONE -> null
}

/**
 * Balayage d'une ligne de conversation, dans un sens ou dans les deux selon
 * les réglages (CDC 6). Volontairement peu sensible : il faut tirer la ligne
 * sur près de la moitié de sa largeur, un simple lancer ne suffit pas, et une
 * vibration signale le moment où relâcher déclenchera l'action.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SwipeableRow(
    enabled: Boolean,
    conversation: Conversation,
    /** Action quand la ligne est tirée vers la gauche. */
    leftAction: SwipeAction,
    /** Action quand la ligne est tirée vers la droite. */
    rightAction: SwipeAction,
    archivedList: Boolean,
    onSwipe: (SwipeAction) -> Unit,
    content: @Composable () -> Unit,
) {
    val action by rememberUpdatedState(onSwipe)
    val haptics = rememberHaptics()
    val seuil = 0.45f
    val porteur = remember { arrayOfNulls<SwipeToDismissBoxState>(1) }
    // Largeur de la ligne, pour mesurer la part réellement tirée.
    val largeur = remember { IntArray(1) }
    fun tiree(st: SwipeToDismissBoxState?): Float {
        val dx = runCatching { st?.requireOffset() }.getOrNull() ?: 0f
        val w = largeur[0]
        return if (w > 0) abs(dx) / w else 0f
    }
    val gauche by rememberUpdatedState(leftAction)
    val droite by rememberUpdatedState(rightAction)
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { v ->
            val choisie = when (v) {
                SwipeToDismissBoxValue.EndToStart -> gauche
                SwipeToDismissBoxValue.StartToEnd -> droite
                SwipeToDismissBoxValue.Settled -> null
            }
            when {
                v == SwipeToDismissBoxValue.Settled -> true
                choisie == null || choisie == SwipeAction.NONE -> false
                // Un lancer rapide peut viser l'action sans que la ligne ait
                // vraiment été tirée : on le refuse sous le seuil.
                tiree(porteur[0]) >= seuil * 0.95f -> {
                    action(choisie)
                    // La ligne revient en place : l'action (archivage, lecture)
                    // met à jour la liste, ou une confirmation est demandée.
                    false
                }
                else -> false
            }
        },
        positionalThreshold = { distance -> distance * seuil },
    )
    porteur[0] = state
    LaunchedEffect(state) {
        snapshotFlow { state.targetValue }
            .drop(1)
            .collect { if (it != SwipeToDismissBoxValue.Settled) haptics.threshold() }
    }
    val lookGauche = lookOf(leftAction, conversation, archivedList)
    val lookDroite = lookOf(rightAction, conversation, archivedList)
    // Le balayage n'existe pas pour TalkBack : les mêmes actions sont proposées
    // dans le menu des actions de la ligne (CDC 20).
    SwipeToDismissBox(
        modifier = Modifier.semantics {
            if (enabled) {
                customActions = listOfNotNull(
                    lookGauche?.let { l -> CustomAccessibilityAction(l.label) { action(leftAction); true } },
                    lookDroite?.let { l -> CustomAccessibilityAction(l.label) { action(rightAction); true } },
                )
            }
        },
        state = state,
        enableDismissFromStartToEnd = enabled && lookDroite != null,
        enableDismissFromEndToStart = enabled && lookGauche != null,
        backgroundContent = {
            val versGauche = state.dismissDirection == SwipeToDismissBoxValue.EndToStart
            val look = if (versGauche) lookGauche else lookDroite
            val p = (tiree(state) / seuil).coerceIn(0f, 1f)
            val pret = state.targetValue != SwipeToDismissBoxValue.Settled
            val scheme = MaterialTheme.colorScheme
            val fondBalayage by animateColorAsState(
                when {
                    !pret -> scheme.surfaceContainerHigh
                    look?.destructive == true -> scheme.errorContainer
                    else -> scheme.secondaryContainer
                },
                tween(160),
                label = "fondBalayage",
            )
            val encre = if (look?.destructive == true && pret) scheme.onErrorContainer else scheme.onSecondaryContainer
            Row(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { largeur[0] = it.width }
                    .background(fondBalayage)
                    .padding(horizontal = 24.dp),
                horizontalArrangement = if (versGauche) Arrangement.End else Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (look != null) {
                    Row(
                        Modifier.graphicsLayer {
                            alpha = p
                            val e = 0.8f + 0.2f * p
                            scaleX = e
                            scaleY = e
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (versGauche) {
                            Text(look.label, style = MaterialTheme.typography.labelLarge, color = encre)
                            Spacer(Modifier.width(12.dp))
                            Icon(look.icon, null, tint = encre)
                        } else {
                            Icon(look.icon, null, tint = encre)
                            Spacer(Modifier.width(12.dp))
                            Text(look.label, style = MaterialTheme.typography.labelLarge, color = encre)
                        }
                    }
                }
            }
        },
    ) { content() }
}

/** Lignes de conversations, partagées par l'onglet Messages, les archives et les conversations privées. */
internal fun LazyListScope.conversationItems(
    list: List<Conversation>,
    selected: Set<Long>,
    leftAction: SwipeAction,
    rightAction: SwipeAction,
    archivedList: Boolean,
    onSwipe: (Conversation, SwipeAction) -> Unit,
    onClick: (Conversation) -> Unit,
    onLongClick: (Conversation) -> Unit,
    highlighted: Long? = null,
    onAvatarClick: ((Conversation) -> Unit)? = null,
) {
    items(list, key = { c -> c.threadId }) { c ->
        Column(Modifier.animateItem().revealOnScroll()) {
            SwipeableRow(
                enabled = selected.isEmpty(),
                conversation = c,
                leftAction = leftAction,
                rightAction = rightAction,
                // La liste privée mêle conversations archivées ou non, et son balayage suit l'état de
                // chacune : le libellé doit annoncer ce que fera le geste, donc « Désarchiver » ici.
                archivedList = archivedList || c.archived,
                onSwipe = { a -> onSwipe(c, a) },
            ) {
                ConversationRow(
                    c = c,
                    selected = c.threadId in selected,
                    highlighted = c.threadId == highlighted,
                    onClick = { onClick(c) },
                    onLongClick = { onLongClick(c) },
                    onAvatarClick = onAvatarClick?.let { f -> { f(c) } },
                )
            }
            ListDivider(inset = true)
        }
    }
}

/** Accès aux archives en tête de liste. */
@Composable
internal fun ArchivesRow(count: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().revealOnScroll().clickable(onClick = onClick).padding(horizontal = 28.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Archive, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(30.dp))
        Text(stringResource(R.string.msg_archives), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(count.toString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Correction de la catégorie d'un expéditeur par l'utilisateur (CDC 6). */
@Composable
internal fun CategoryDialog(current: Category?, onPick: (Category) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.msg_change_category), modifier = Modifier.semantics { heading() }) },
        text = {
            Column {
                Category.entries.forEach { cat ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = cat == current, role = Role.RadioButton) { onPick(cat); onDismiss() }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = cat == current, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(categoryLabel(cat), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
