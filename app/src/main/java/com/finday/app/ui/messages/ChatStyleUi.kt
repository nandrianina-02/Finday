package com.finday.app.ui.messages

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.finday.app.R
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
    val trait = teinte.copy(alpha = 0.16f)
    return when (style.background) {
        ChatBackground.UNI -> this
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
                drawLine(voile, Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = 1.dp.toPx())
                x += pas
            }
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
}

/** Feuille de personnalisation : chaque choix s'applique aussitôt à la discussion. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatStyleSheet(
    style: ChatStyle,
    onChange: (ChatStyle) -> Unit,
    onApplyAll: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text(stringResource(R.string.msg_style_title), style = MaterialTheme.typography.titleMedium)
            ChatColors(style.bubble) {
                Column(
                    Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surface).chatBackground(style).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val couleurs = FindayTheme.colors
                    val forme = RoundedCornerShape(18.dp)
                    Box(Modifier.clip(forme).background(couleurs.bubbleReceived).padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Text(stringResource(R.string.msg_style_sample_in), color = couleurs.onBubbleReceived)
                    }
                    Box(Modifier.align(Alignment.End).clip(forme).background(couleurs.bubbleSent).padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Text(stringResource(R.string.msg_style_sample_out), color = couleurs.onBubbleSent)
                    }
                }
            }
            Text(stringResource(R.string.msg_style_color), style = SectionLabelStyle, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                (listOf<Accent?>(null) + Accent.entries).forEach { accent ->
                    val couleur = accent?.let { if (FindayTheme.colors.isDark) it.dark else it.light }
                        ?: MaterialTheme.colorScheme.primary
                    val nom = accent?.key ?: stringResource(R.string.msg_style_default)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(couleur)
                                .selectable(selected = style.bubble == accent, role = Role.RadioButton) {
                                    onChange(style.copy(bubble = accent))
                                }
                                .semantics { contentDescription = nom },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (style.bubble == accent) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.surface)
                        }
                        // L'accent de l'application est nommé, pour le distinguer des couleurs fixes.
                        if (accent == null) {
                            Text(nom, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }
            Text(stringResource(R.string.msg_style_background), style = SectionLabelStyle, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChatBackground.entries.forEach { fond ->
                    FilterChip(
                        selected = style.background == fond,
                        onClick = { onChange(style.copy(background = fond)) },
                        label = { Text(stringResource(fond.label())) },
                    )
                }
            }
            Box(Modifier.height(12.dp).width(1.dp))
            TextButton(onClick = onApplyAll) { Text(stringResource(R.string.msg_style_apply_all)) }
            TextButton(onClick = onReset) { Text(stringResource(R.string.msg_style_reset)) }
        }
    }
}
