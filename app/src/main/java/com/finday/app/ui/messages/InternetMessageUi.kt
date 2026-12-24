package com.finday.app.ui.messages

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.graphicsLayer
import com.finday.app.core.theme.FindayTheme
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.AddReaction
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finday.app.R
import com.finday.app.core.ui.Mouvement
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.unichat.CitationInternet
import com.finday.app.unichat.GroupeReaction
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/*
 * Éléments d'interface des actions sur les messages Internet : réponse,
 * réaction, modification, suppression. Rien de tout cela n'existe pour un
 * SMS, qui ne le permet pas (CDC 14.3).
 */

/** Ce que l'appelant branche sur une bulle Internet ; absent (null) pour un SMS ou un MMS. */
internal class GestesInternet(
    /** Nom affiché d'un compte (« Vous » pour moi), pour la citation. */
    val nomDe: (String) -> String,
    val peutRepondre: Boolean,
    val peutReagir: Boolean,
    val onRepondre: () -> Unit,
    /** Réaction choisie, ou null pour retirer la mienne. */
    val onReagir: (String?) -> Unit,
    val onAutresReactions: () -> Unit,
    /** Évalué à l'ouverture du menu : la fenêtre de 15 minutes se referme sans que la bulle soit recomposée. */
    val peutModifier: () -> Boolean,
    val onModifier: () -> Unit,
    val onSupprimerPourTous: (() -> Unit)?,
    val onAllerA: (String) -> Unit,
)

private fun car(vararg points: Int): String = buildString { points.forEach { appendCodePoint(it) } }

/**
 * Les six réactions proposées d'emblée. Ce sont des caractères que l'utilisateur
 * envoie, pas une décoration de l'interface ; ils sont écrits par leur point de code.
 */
internal val REACTIONS_COURANTES: List<String> = listOf(
    car(0x1F44D), car(0x2764, 0xFE0F), car(0x1F602), car(0x1F62E), car(0x1F622), car(0x1F64F),
)

/** Sélecteur de caractères : les visages usuels et quelques symboles. */
private val AUTRES_REACTIONS: List<String> =
    (0x1F600..0x1F64F).map { car(it) } +
        listOf(
            0x1F44E, 0x1F44F, 0x1F64C, 0x1F4AA, 0x1F525, 0x1F389, 0x1F440, 0x1F4AF, 0x1F914, 0x1F970,
            0x1F973, 0x1F494, 0x1F499, 0x1F49C, 0x2705, 0x274C, 0x2728,
        ).map { car(it) }

/**
 * Glisser la bulle vers la droite pour répondre : le geste est volontairement
 * court et résistant, il ne se déclenche qu'au-delà d'un seuil (repère tactile
 * au franchissement), et la bulle revient en 180 ms.
 */
@Composable
internal fun Modifier.glisserPourRepondre(actif: Boolean, onRepondre: () -> Unit): Modifier {
    if (!actif) return this
    val densite = LocalDensity.current
    val seuil = with(densite) { 56.dp.toPx() }
    val maximum = with(densite) { 72.dp.toPx() }
    val decalage = remember { Animatable(0f) }
    val portee = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val icone = rememberVectorPainter(Icons.AutoMirrored.Outlined.Reply)
    val couleur = MaterialTheme.colorScheme.onSurfaceVariant
    val courant by rememberUpdatedState(onRepondre)
    return this
        .drawBehind {
            val avancement = (decalage.value / seuil).coerceIn(0f, 1f)
            if (avancement > 0f) {
                val cote = 22.dp.toPx()
                translate(left = 8.dp.toPx(), top = (size.height - cote) / 2f) {
                    with(icone) { draw(Size(cote, cote), alpha = avancement, colorFilter = ColorFilter.tint(couleur)) }
                }
            }
        }
        .offset { IntOffset(decalage.value.roundToInt(), 0) }
        .pointerInput(Unit) {
            var franchi = false
            detectHorizontalDragGestures(
                onDragStart = { franchi = false },
                onHorizontalDrag = { change, dx ->
                    change.consume()
                    val cible = (decalage.value + dx * 0.6f).coerceIn(0f, maximum)
                    portee.launch { decalage.snapTo(cible) }
                    if (!franchi && cible >= seuil) {
                        franchi = true
                        haptics.tap()
                    } else if (franchi && cible < seuil) {
                        franchi = false
                    }
                },
                onDragEnd = {
                    if (franchi) {
                        haptics.confirm()
                        courant()
                    }
                    portee.launch { decalage.animateTo(0f, tween(180)) }
                },
                onDragCancel = { portee.launch { decalage.animateTo(0f, tween(180)) } },
            )
        }
}

/** Citation dans une bulle : filet d'accent, auteur, extrait ; toucher mène au message cité. */
@Composable
internal fun CitationBloc(
    citation: CitationInternet,
    auteur: String,
    couleurTexte: Color,
    couleurAccent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .padding(bottom = 6.dp)
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(8.dp))
            .background(couleurTexte.copy(alpha = 0.10f))
            .clickable(onClick = onClick),
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(couleurAccent))
        Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
            Text(
                auteur,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = couleurAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                citation.extrait,
                style = MaterialTheme.typography.bodySmall,
                color = couleurTexte,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Réactions déjà montrées, par message. La pastille ne s'anime qu'à l'arrivée d'une
 * réaction sur un message déjà affiché : sans cette mémoire, elle rejouait son entrée
 * chaque fois que la bulle revenait à l'écran au défilement. Lue pendant la composition,
 * écrite après elle ([SideEffect]), donc toujours depuis le fil principal.
 */
private object ReactionsVues {
    /** Au-delà, on repart de zéro : au pire, aucune pastille ne s'anime pendant un passage. */
    private const val MAX = 500
    private val vues = HashMap<String, Set<String>>()

    /** Vrai si le message était déjà à l'écran sans cette réaction. Message jamais vu : rien à animer. */
    fun nouvelle(idMessage: String, code: String): Boolean = vues[idMessage]?.let { code !in it } ?: false

    fun noter(idMessage: String, codes: Set<String>) {
        if (vues.size >= MAX && idMessage !in vues) vues.clear()
        vues[idMessage] = codes
    }
}

/** Réactions sous la bulle : un compteur par caractère, la mienne mise en valeur ; la toucher la retire. */
@Composable
internal fun RangeeReactions(
    idMessage: String,
    groupes: List<GroupeReaction>,
    onToucher: (GroupeReaction) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Noté même sans réaction : la première qui arrive sur une bulle visible doit pouvoir s'animer.
    val codes = groupes.mapTo(HashSet()) { it.code }
    SideEffect { ReactionsVues.noter(idMessage, codes) }
    if (groupes.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    val feuille = FindayTheme.colors.sheet
    Row(modifier.animateContentSize(tween(180)), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        groupes.forEach { g ->
            val forme = RoundedCornerShape(12.dp)
            // Petite entrée à l'arrivée d'une réaction ; une fois posée, elle ne bouge plus.
            // Courbe sans dépassement : l'ancien ressort faisait rebondir la pastille (règles d'animation).
            val echelle = remember(g.code) { Animatable(if (ReactionsVues.nouvelle(idMessage, g.code)) 0.8f else 1f) }
            LaunchedEffect(g.code) { if (echelle.value < 1f) echelle.animateTo(1f, Mouvement.standard()) }
            Row(
                Modifier
                    .graphicsLayer {
                        scaleX = echelle.value
                        scaleY = echelle.value
                    }
                    // Liseré à la couleur de la feuille : la pastille se détache de la bulle qu'elle chevauche.
                    .border(2.dp, feuille, forme)
                    .padding(2.dp)
                    .clip(forme)
                    .background(if (g.mienne) scheme.primaryContainer else scheme.surfaceContainerHigh)
                    .border(0.8.dp, if (g.mienne) scheme.primary else scheme.outlineVariant, forme)
                    .clickable { onToucher(g) }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(g.code, fontSize = 15.sp)
                if (g.nombre > 1) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        g.nombre.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (g.mienne) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Rangée en tête du menu d'un message : six réactions courantes, puis « autres ». */
@Composable
internal fun RangeeChoixReaction(mienne: String?, onChoisir: (String) -> Unit, onAutres: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        REACTIONS_COURANTES.forEach { code ->
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (code == mienne) scheme.primaryContainer else Color.Transparent)
                    .clickable { onChoisir(code) },
                contentAlignment = Alignment.Center,
            ) { Text(code, fontSize = 20.sp) }
        }
        IconButton(onClick = onAutres, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Outlined.AddReaction, stringResource(R.string.internet_reaction_plus), tint = scheme.onSurfaceVariant)
        }
    }
}

/** Sélecteur simple de caractères pour une réaction hors des six courantes. */
@Composable
internal fun SelecteurReaction(onChoisir: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.internet_reaction_titre)) },
        text = {
            LazyVerticalGrid(columns = GridCells.Adaptive(44.dp), modifier = Modifier.widthIn(max = 360.dp).height(260.dp)) {
                items(AUTRES_REACTIONS) { code ->
                    Box(Modifier.size(44.dp).clip(CircleShape).clickable { onChoisir(code) }, contentAlignment = Alignment.Center) {
                        Text(code, fontSize = 24.sp)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/**
 * Bandeau au-dessus de la zone d'écriture : réponse en cours ou modification.
 * Il se plie et se déplie en 180 ms, seul changement visible.
 */
@Composable
internal fun BandeauSaisie(
    visible: Boolean,
    icone: ImageVector,
    titre: String,
    extrait: String,
    descriptionFermer: String,
    onFermer: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().animateContentSize(tween(180))) {
        if (visible) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(scheme.surfaceContainer)
                    .height(IntrinsicSize.Min)
                    .padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(3.dp).fillMaxHeight().padding(vertical = 8.dp).background(scheme.primary))
                Icon(icone, null, tint = scheme.primary, modifier = Modifier.padding(start = 10.dp).size(20.dp))
                Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp)) {
                    Text(titre, style = MaterialTheme.typography.labelMedium, color = scheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(extrait, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = onFermer) {
                    Icon(Icons.Outlined.Close, descriptionFermer, tint = scheme.onSurfaceVariant)
                }
            }
        }
    }
}
