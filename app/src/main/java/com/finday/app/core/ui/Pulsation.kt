package com.finday.app.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.PI
import kotlin.math.sin

/**
 * Petit grossissement quand [declencheur] devient vrai : l'élément enfle puis revient à sa
 * taille, en cloche, sans dépasser ni rebondir. Il souligne un changement que la personne
 * vient de faire (étoile cochée, favori), jamais l'affichage de l'écran : la première
 * composition ne joue rien, et une valeur déjà vraie à l'arrivée ne pulse pas.
 */
fun Modifier.pulsation(declencheur: Boolean, amplitude: Float = 0.2f, duree: Int = Mouvement.MOYEN): Modifier = composed {
    val avancement = remember { Animatable(1f) }
    // Tableau et non état : savoir si l'effet a déjà tourné ne doit pas recomposer.
    val premier = remember { booleanArrayOf(true) }
    LaunchedEffect(declencheur) {
        if (premier[0]) {
            premier[0] = false
            return@LaunchedEffect
        }
        if (declencheur) {
            avancement.snapTo(0f)
            avancement.animateTo(1f, tween(duree, easing = LinearEasing))
        }
    }
    graphicsLayer {
        val s = 1f + amplitude * sin(PI.toFloat() * avancement.value)
        scaleX = s
        scaleY = s
    }
}
