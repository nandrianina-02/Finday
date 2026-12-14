package com.finday.app.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.finday.app.R
import com.finday.app.core.theme.FindayTheme
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Visionneuse de photo plein écran (photo de contact, image d'un MMS) :
 * pincer pour zoomer, double toucher pour agrandir ou revenir, glisser vers
 * le haut ou le bas pour fermer, toucher simple pour masquer la barre.
 * Fond toujours noir : la photo reste lisible quel que soit le thème.
 */
@Composable
fun PhotoViewer(
    model: Any?,
    title: String?,
    onDismiss: () -> Unit,
    onOpenWith: (() -> Unit)? = null,
) {
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    var echelle by remember { mutableFloatStateOf(1f) }
    var decalage by remember { mutableStateOf(Offset.Zero) }
    var glisse by remember { mutableFloatStateOf(0f) }
    var barre by remember { mutableStateOf(true) }
    val entree = remember { Animatable(0f) }
    LaunchedEffect(Unit) { entree.animateTo(1f, tween(240, easing = FastOutSlowInEasing)) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = entree.value * (1f - (abs(glisse) / 900f).coerceIn(0f, 0.7f)) }
                .background(FindayTheme.colors.photoBackdrop),
        ) {
            AsyncImage(
                model = model,
                contentDescription = title,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { barre = !barre },
                            onDoubleTap = {
                                haptics.tap()
                                val cible = if (echelle > 1.05f) 1f else 2.5f
                                scope.launch {
                                    animate(echelle, cible, animationSpec = tween(220)) { v, _ -> echelle = v }
                                }
                                if (cible == 1f) decalage = Offset.Zero
                            },
                        )
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                if (zoom != 1f || echelle > 1f) {
                                    echelle = (echelle * zoom).coerceIn(1f, 5f)
                                    decalage = if (echelle > 1f) decalage + pan else Offset.Zero
                                } else if (event.changes.size == 1) {
                                    // Photo non agrandie : un glissement vertical prépare la fermeture.
                                    glisse += pan.y
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            } while (event.changes.any { it.pressed })
                            if (abs(glisse) > 220f) {
                                haptics.tap()
                                onDismiss()
                            } else if (glisse != 0f) {
                                val depart = glisse
                                scope.launch { animate(depart, 0f, animationSpec = tween(200)) { v, _ -> glisse = v } }
                            }
                        }
                    }
                    .graphicsLayer {
                        val e = 0.92f + 0.08f * entree.value
                        scaleX = echelle * e
                        scaleY = echelle * e
                        translationX = decalage.x
                        translationY = decalage.y + glisse
                    },
            )
            androidx.compose.animation.AnimatedVisibility(
                visible = barre,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(160)),
                modifier = Modifier.align(Alignment.TopStart),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(FindayTheme.colors.veil.copy(alpha = 0.45f))
                        .statusBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back), tint = FindayTheme.colors.onPhoto)
                    }
                    Text(
                        title.orEmpty(),
                        color = FindayTheme.colors.onPhoto,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (onOpenWith != null) {
                        IconButton(onClick = onOpenWith) {
                            Icon(Icons.Rounded.OpenInNew, stringResource(R.string.viewer_open_with), tint = FindayTheme.colors.onPhoto)
                        }
                    }
                }
            }
        }
    }
}
