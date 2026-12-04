package com.finday.app.ui.messages

import com.finday.app.core.prefs.Settings
import com.finday.app.app
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.finday.app.data.chat.ChatPhotos
import coil.compose.AsyncImage
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.material3.Slider
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.semantics.heading
import com.finday.app.R
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.ui.settings.AccentDisk
import com.finday.app.ui.settings.accentName
import com.finday.app.core.theme.Accent
import com.finday.app.core.theme.ChatBackground
import com.finday.app.core.theme.ChatColors
import com.finday.app.core.theme.ChatStyle
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.theme.SectionLabelStyle

/** Fond dessiné par l'application : aucune image à embarquer (CDC 19). */
@Composable
internal fun Modifier.chatBackground(style: ChatStyle): Modifier {
    val teinte = style.bubble?.let { if (FindayTheme.colors.isDark) it.dark else it.light }
        ?: MaterialTheme.colorScheme.primary
    val voile = teinte.copy(alpha = 0.07f)
    val trait = teinte.copy(alpha = if (style.strongPattern) 0.32f else 0.16f)
    val ligne = teinte.copy(alpha = if (style.strongPattern) 0.16f else 0.07f)
    return when (style.background) {
        // La photo est une image à part, posée par ChatBackdrop.
        ChatBackground.UNI, ChatBackground.PHOTO -> this
        ChatBackground.TEINTE -> background(voile)
        ChatBackground.DEGRADE -> background(Brush.verticalGradient(listOf(teinte.copy(alpha = 0f), teinte.copy(alpha = 0.18f))))
        ChatBackground.POINTS -> drawBehind {
            val pas = 22.dp.toPx()
            var y = pas / 2
            while (y < size.height) {
                var x = pas / 2
                while (x < size.width) {
                    drawCircle(trait, radius = 1.5.dp.toPx(), center = Offset(x, y))
                    x += pas
                }
                y += pas
            }
        }
        ChatBackground.LIGNES -> drawBehind {
            val pas = 28.dp.toPx()
            var x = -size.height
            while (x < size.width) {
                drawLine(ligne, Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = 1.dp.toPx())
                x += pas
            }
        }
    }
}

/** Fond complet d'une discussion : couleur ou motif, ou photo voilée. */
@Composable
internal fun ChatBackdrop(style: ChatStyle, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Box(modifier.chatBackground(style)) {
        if (style.background == ChatBackground.PHOTO && style.photo.isNotEmpty()) {
            // Photo absente (restauration sur un autre téléphone) : fond uni.
            AsyncImage(
                model = ChatPhotos.file(context, style.photo),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            // Le voile suit le thème : il éclaircit en clair et assombrit en sombre.
            Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.surface.copy(alpha = style.dim)))
        }
    }
}

@StringRes
private fun ChatBackground.label(): Int = when (this) {
    ChatBackground.UNI -> R.string.msg_style_plain
    ChatBackground.TEINTE -> R.string.msg_style_tint
    ChatBackground.DEGRADE -> R.string.msg_style_gradient
    ChatBackground.POINTS -> R.string.msg_style_dots
    ChatBackground.LIGNES -> R.string.msg_style_lines
    ChatBackground.PHOTO -> R.string.msg_style_photo
}

/** Choix « aucune couleur » suivi des pastilles du réglage d'Apparence. */
@Composable
private fun ColorRow(selected: Accent?, noneLabel: String, onPick: (Accent?) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(selected = selected == null, onClick = { onPick(null) }, label = { Text(noneLabel) })
        Accent.entries.forEach { accent ->
            AccentDisk(accent = accent, selected = selected == accent, label = accentName(accent), onClick = { onPick(accent) })
        }
    }
}

@Composable
private fun SheetLabel(text: String) {
    Text(text, style = SectionLabelStyle, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp).semantics { heading() })
}

/**
 * Feuille de personnalisation : chaque choix s'applique aussitôt.
 * [onApplyAll] et [onReset] sont absents quand on règle le style commun.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatStyleSheet(
    style: ChatStyle,
    title: String,
    onChange: (ChatStyle) -> Unit,
    onDismiss: () -> Unit,
    onApplyAll: (() -> Unit)? = null,
    onReset: (() -> Unit)? = null,
) {
    val haptics = rememberHaptics()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var echec by remember { mutableStateOf(false) }
    // La copie de la photo finit après coup : on repart du style du moment.
    val actuel by rememberUpdatedState(style)
    val choix: (ChatStyle) -> Unit = {
        haptics.tap()
        onChange(it)
    }
    val choixPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val nom = ChatPhotos.import(context, uri)
                echec = nom == null
                if (nom != null) choix(actuel.copy(background = ChatBackground.PHOTO, photo = nom))
            }
        }
    }
    val ouvrirGalerie: () -> Unit = {
        runCatching { choixPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            .onFailure { echec = true }
    }
    // Valeurs suivies pendant le glissement, enregistrées au relâchement.
    var voile by remember(style.dim) { mutableFloatStateOf(style.dim) }
    val reglages by remember { context.app.prefs.settings }.collectAsStateWithLifecycle(Settings())
    val commune = reglages.conversationZoom
    var taille by remember(style.textScale, commune) { mutableFloatStateOf(style.textScale ?: commune) }
    // En fermant, les anciennes photos de fond sont effacées.
    val fermer: () -> Unit = {
        onDismiss()
        val app = context.applicationContext
        // Portée de l'application : la feuille disparaît avant la fin du nettoyage.
        context.app.scope.launch { ChatPhotos.prune(app, context.app.prefs.usedChatPhotos()) }
    }

    ModalBottomSheet(onDismissRequest = fermer) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            ChatColors(style.bubble, style.received) {
                Box(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface)) {
                    // Le voile suit le curseur sans relancer le fondu à chaque pas.
                    Crossfade(style.copy(dim = ChatStyle.DIM_DEFAULT), Modifier.matchParentSize(), tween(220), label = "apercu") {
                        ChatBackdrop(it.copy(dim = voile), Modifier.fillMaxSize())
                    }
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val couleurs = FindayTheme.colors
                        val forme = RoundedCornerShape(18.dp)
                        val base = MaterialTheme.typography.bodyLarge
                        val texte = base.copy(fontSize = base.fontSize * taille, lineHeight = base.lineHeight * taille)
                        Box(Modifier.clip(forme).background(couleurs.bubbleReceived).padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Text(stringResource(R.string.msg_style_sample_in), color = couleurs.onBubbleReceived, style = texte)
                        }
                        Box(Modifier.align(Alignment.End).clip(forme).background(couleurs.bubbleSent).padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Text(stringResource(R.string.msg_style_sample_out), color = couleurs.onBubbleSent, style = texte)
                        }
                    }
                }
            }

            SheetLabel(stringResource(R.string.msg_style_color))
            ColorRow(style.bubble, stringResource(R.string.msg_style_default)) { choix(style.copy(bubble = it)) }
            SheetLabel(stringResource(R.string.msg_style_color_received))
            ColorRow(style.received, stringResource(R.string.msg_style_neutral)) { choix(style.copy(received = it)) }

            SheetLabel(stringResource(R.string.msg_style_background))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChatBackground.entries.forEach { fond ->
                    FilterChip(
                        selected = style.background == fond,
                        onClick = {
                            if (fond == ChatBackground.PHOTO && style.photo.isEmpty()) ouvrirGalerie() else choix(style.copy(background = fond))
                        },
                        label = { Text(stringResource(fond.label())) },
                    )
                }
            }
            if (style.background == ChatBackground.PHOTO) {
                TextButton(onClick = ouvrirGalerie) { Text(stringResource(R.string.msg_style_photo_change)) }
                val libelle = stringResource(R.string.msg_style_dim)
                Text(libelle, style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = voile,
                    onValueChange = { voile = it },
                    onValueChangeFinished = { onChange(style.copy(dim = voile)) },
                    valueRange = ChatStyle.DIM_RANGE,
                    modifier = Modifier.semantics { contentDescription = libelle },
                )
            }
            if (echec) {
                Text(stringResource(R.string.msg_style_photo_failed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            if (style.background == ChatBackground.POINTS || style.background == ChatBackground.LIGNES) {
                SheetLabel(stringResource(R.string.msg_style_pattern))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(false to R.string.msg_style_pattern_soft, true to R.string.msg_style_pattern_medium).forEach { (fort, nom) ->
                        FilterChip(
                            selected = style.strongPattern == fort,
                            onClick = { choix(style.copy(strongPattern = fort)) },
                            label = { Text(stringResource(nom)) },
                        )
                    }
                }
            }

            SheetLabel(stringResource(R.string.msg_style_text_size))
            val libelleTaille = stringResource(R.string.msg_style_text_size)
            Slider(
                value = taille,
                onValueChange = { taille = it },
                onValueChangeFinished = { onChange(style.copy(textScale = taille)) },
                valueRange = ChatStyle.TEXT_RANGE,
                modifier = Modifier.semantics { contentDescription = libelleTaille },
            )
            if (style.textScale != null) {
                TextButton(onClick = { choix(style.copy(textScale = null)) }) { Text(stringResource(R.string.msg_style_text_common)) }
            }

            if (onApplyAll != null) {
                TextButton(onClick = onApplyAll, modifier = Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.msg_style_apply_all)) }
            }
            if (onReset != null) TextButton(onClick = onReset) { Text(stringResource(R.string.msg_style_reset)) }
        }
    }
}
