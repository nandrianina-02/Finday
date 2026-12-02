package com.finday.app.ui.messages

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
import androidx.compose.material.icons.rounded.ErrorOutline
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

internal fun avatarKind(c: Conversation): AvatarKind = when {
    c.isGroup -> AvatarKind.GROUP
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
    val brouillon = stringResource(R.string.msg_draft_prefix)
    val echec = stringResource(R.string.msg_preview_failed)
    val pieceJointe = stringResource(R.string.msg_preview_attachment)
    val apercu: AnnotatedString = remember(c.draft, c.hasError, c.snippet, c.hasAttachment, scheme.primary, scheme.error) {
        when {
            c.draft != null -> buildAnnotatedString {
                withStyle(SpanStyle(color = scheme.primary, fontWeight = FontWeight.Medium)) { append("$brouillon ") }
                append(c.draft.replace('\n', ' '))
            }
            c.hasError -> buildAnnotatedString { withStyle(SpanStyle(color = scheme.error)) { append(echec) } }
            c.snippet.isBlank() && c.hasAttachment -> AnnotatedString(pieceJointe)
            else -> AnnotatedString(c.snippet.replace('\n', ' '))
        }
    }
    // Une seule phrase pour TalkBack : nom, non-lus, épingle, aperçu, heure (CDC 20).
    val resources = LocalContext.current.resources
    val epinglee = stringResource(R.string.msg_pinned)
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
                } else {
                    val photo = onAvatarClick != null && c.photoUri != null
                    Avatar(
                        name = c.title,
                        key = c.address,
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
                Spacer(Modifier.width(8.dp))
                Text(
                    Dates.short(c.date, yesterday = stringResource(R.string.common_yesterday)),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (unread) scheme.primary else scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (c.hasError && c.draft == null) {
                    Icon(Icons.Rounded.ErrorOutline, null, tint = scheme.error, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                }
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

/**
 * Balayage vers la gauche pour archiver ou désarchiver (CDC 6). Volontairement
 * peu sensible : il faut tirer la ligne sur près de la moitié de sa largeur,
 * un simple lancer ne suffit pas, et une vibration signale le moment où
 * relâcher déclenchera l'action.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SwipeableRow(
    enabled: Boolean,
    icon: ImageVector,
    label: String,
    onSwipe: () -> Unit,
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
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { v ->
            when (v) {
                SwipeToDismissBoxValue.EndToStart -> {
                    // Un lancer rapide peut viser l'archivage sans que la ligne ait
                    // vraiment été tirée : on le refuse sous le seuil.
                    if (tiree(porteur[0]) >= seuil * 0.95f) {
                        action()
                        true
                    } else {
                        false
                    }
                }
                SwipeToDismissBoxValue.Settled -> true
                else -> false
            }
        },
        positionalThreshold = { distance -> distance * seuil },
    )
    porteur[0] = state
    LaunchedEffect(state) {
        snapshotFlow { state.targetValue }
            .drop(1)
            .collect { if (it == SwipeToDismissBoxValue.EndToStart) haptics.threshold() }
    }
    // Le balayage n'existe pas pour TalkBack : la même action est proposée
    // dans le menu des actions de la ligne (CDC 20).
    SwipeToDismissBox(
        modifier = Modifier.semantics {
            if (enabled) customActions = listOf(CustomAccessibilityAction(label) { action(); true })
        },
        state = state,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = enabled,
        backgroundContent = {
            val p = (tiree(state) / seuil).coerceIn(0f, 1f)
            val pret = state.targetValue == SwipeToDismissBoxValue.EndToStart
            val fondBalayage by animateColorAsState(
                if (pret) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                tween(160),
                label = "fondBalayage",
            )
            Row(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { largeur[0] = it.width }
                    .background(fondBalayage)
                    .padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.graphicsLayer {
                        alpha = p
                        val e = 0.8f + 0.2f * p
                        scaleX = e
                        scaleY = e
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    Spacer(Modifier.width(12.dp))
                    Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
        },
    ) { content() }
}

/** Lignes de conversations, partagées par l'onglet Messages et les archives. */
internal fun LazyListScope.conversationItems(
    list: List<Conversation>,
    selected: Set<Long>,
    swipeIcon: ImageVector,
    swipeLabel: String,
    onSwipe: (Conversation) -> Unit,
    onClick: (Conversation) -> Unit,
    onLongClick: (Conversation) -> Unit,
    highlighted: Long? = null,
    onAvatarClick: ((Conversation) -> Unit)? = null,
) {
    items(list, key = { c -> c.threadId }) { c ->
        Column(Modifier.animateItem().revealOnScroll()) {
            SwipeableRow(
                enabled = selected.isEmpty(),
                icon = swipeIcon,
                label = swipeLabel,
                onSwipe = { onSwipe(c) },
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
