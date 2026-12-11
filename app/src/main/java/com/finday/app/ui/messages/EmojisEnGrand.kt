package com.finday.app.ui.messages

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finday.app.core.ui.rememberHaptics
import kotlinx.coroutines.launch

/**
 * Messages déjà animés pendant cette session : un émoji ne rejoue pas son entrée
 * chaque fois qu'il revient à l'écran en faisant défiler. Borné, pour ne pas
 * grossir sans fin dans une longue session.
 */
private object EmojisAnimes {
    private const val MAX = 500
    private val vus = LinkedHashSet<String>()

    @Synchronized
    fun premiereFois(cle: String): Boolean {
        if (!vus.add(cle)) return false
        if (vus.size > MAX) vus.remove(vus.first())
        return true
    }
}

/**
 * Message fait seulement d'émojis ([nombre] entre 1 et 3), affiché en grand et
 * sans bulle. Un émoji seul arrive avec un petit saut et se balance ; le toucher
 * rejoue l'animation. Deux ou trois émojis restent immobiles : l'animation garde
 * ainsi sa valeur de clin d'œil.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EmojisEnGrand(
    texte: String,
    nombre: Int,
    cle: String,
    liseret: Color,
    onLongClick: () -> Unit,
    libelleOptions: String,
    meta: @Composable RowScope.() -> Unit,
    /** Toucher imposé (sélection de messages en cours) ; null : le toucher rejoue l'animation. */
    onClick: (() -> Unit)? = null,
) {
    val seul = nombre == 1
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val entree = remember(cle) { seul && EmojisAnimes.premiereFois(cle) }
    val echelle = remember(cle) { Animatable(if (entree) 0.3f else 1f) }
    val angle = remember(cle) { Animatable(0f) }
    LaunchedEffect(cle) {
        if (entree) {
            launch { echelle.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow)) }
            angle.animateTo(
                0f,
                keyframes {
                    durationMillis = 700
                    -14f at 140
                    10f at 320
                    -5f at 480
                },
            )
        }
    }
    val rejouer: () -> Unit = {
        haptics.tap()
        scope.launch {
            launch {
                echelle.animateTo(
                    1f,
                    keyframes {
                        durationMillis = 460
                        1.35f at 150
                        0.92f at 310
                    },
                )
            }
            angle.animateTo(
                0f,
                keyframes {
                    durationMillis = 620
                    12f at 130
                    -10f at 290
                    5f at 450
                },
            )
        }
    }
    val taille = when (nombre) {
        1 -> 56.sp
        2 -> 42.sp
        else -> 36.sp
    }
    val forme = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .clip(forme)
            .border(2.dp, liseret, forme)
            .combinedClickable(onClick = onClick ?: if (seul) rejouer else ({}), onLongClick = onLongClick, onLongClickLabel = libelleOptions)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Text(
            texte,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = taille, lineHeight = taille * 1.2f),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.graphicsLayer {
                // Pivot près du bas : l'émoji rebondit sur sa base au lieu de gonfler depuis son centre.
                transformOrigin = TransformOrigin(0.5f, 0.8f)
                val e = echelle.value
                scaleX = e
                scaleY = e
                rotationZ = angle.value
                alpha = ((e - 0.3f) / 0.5f).coerceIn(0f, 1f)
            },
        )
        // Sans bulle, l'heure garde un petit fond pour rester lisible sur une photo de fond.
        Row(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
                .padding(horizontal = 6.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            content = meta,
        )
    }
}
