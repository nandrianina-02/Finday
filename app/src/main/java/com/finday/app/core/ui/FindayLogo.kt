package com.finday.app.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Logotype de Finday dessiné en Compose : la bulle de l'icône et son F
 * découpé. Même géométrie que res/drawable/ic_launcher_foreground.xml
 * (repère 108, bulle entre 32 et 76).
 */

private fun bulle(): Path = Path().apply {
    moveTo(44f, 32f); lineTo(64f, 32f)
    arcTo(Rect(52f, 32f, 76f, 56f), -90f, 90f, false)
    lineTo(76f, 58f)
    arcTo(Rect(52f, 46f, 76f, 70f), 0f, 90f, false)
    lineTo(47f, 70f); lineTo(36f, 79f); lineTo(38f, 68.2f)
    arcTo(Rect(32f, 46f, 56f, 70f), 120f, 60f, false)
    lineTo(32f, 44f)
    arcTo(Rect(32f, 32f, 56f, 56f), 180f, 90f, false)
    close()
}

private fun lettreF(): Path = Path().apply {
    moveTo(46f, 40f); lineTo(63f, 40f); lineTo(63f, 45.5f); lineTo(52f, 45.5f)
    lineTo(52f, 49f); lineTo(60f, 49f); lineTo(60f, 54.5f); lineTo(52f, 54.5f)
    lineTo(52f, 62f); lineTo(46f, 62f); close()
}

/**
 * Logo animé une fois : le contour de la bulle se trace, puis elle se remplit
 * et le F apparaît. Sert à l'accueil du premier lancement.
 */
@Composable
fun FindayLogo(size: Dp = 96.dp, animate: Boolean = true, color: Color = MaterialTheme.colorScheme.primary, modifier: Modifier = Modifier) {
    val trace = remember { Animatable(if (animate) 0f else 1f) }
    val remplissage = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(animate) {
        if (animate) {
            // Deux temps dans la borne des 400 ms chacun : à 520 ms, le tracé faisait attendre l'accueil.
            trace.animateTo(1f, Mouvement.standard(Mouvement.LONG))
            remplissage.animateTo(1f, tween(Mouvement.COURT, easing = LinearEasing))
        }
    }
    val contour = remember { bulle() }
    val plein = remember {
        Path().apply {
            addPath(bulle()); addPath(lettreF())
            fillType = PathFillType.EvenOdd
        }
    }
    val mesure = remember { PathMeasure().apply { setPath(contour, false) } }
    Canvas(modifier.size(size).semantics { contentDescription = "Finday" }) {
        val k = this.size.minDimension / 50f
        // On recadre le repère 108 sur la zone utile de la bulle (32..76 x 32..79).
        scale(k, k, pivot = Offset.Zero) {
            translate(-29f, -30.5f) {
                if (remplissage.value < 1f) {
                    val segment = Path()
                    mesure.getSegment(0f, mesure.length * trace.value, segment, true)
                    drawPath(segment, color, style = Stroke(width = 3f, cap = StrokeCap.Round))
                }
                if (remplissage.value > 0f) {
                    drawPath(plein, color, alpha = remplissage.value)
                }
            }
        }
    }
}

/**
 * Avatar de l'agent Finday : le logo, en blanc sur un disque à la couleur
 * d'accent, comme l'icône de l'application. Il distingue l'expéditeur officiel
 * d'un contact dont le nom commencerait par F.
 */
@Composable
fun AvatarFinday(size: Dp = 48.dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).background(MaterialTheme.colorScheme.primary, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        FindayLogo(size = size * 0.56f, animate = false, color = MaterialTheme.colorScheme.onPrimary)
    }
}

/**
 * Indicateur de chargement propre à Finday : un segment parcourt le contour
 * de la bulle. Remplace la roue générique partout où l'attente est visible.
 */
@Composable
fun FindayLoader(size: Dp = 40.dp, color: Color = MaterialTheme.colorScheme.primary, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "chargement")
    val p = t.animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart), label = "p")
    val contour = remember { bulle() }
    val mesure = remember { PathMeasure().apply { setPath(contour, false) } }
    val piste = color.copy(alpha = 0.18f)
    val description = androidx.compose.ui.res.stringResource(com.finday.app.R.string.common_loading)
    Canvas(modifier.size(size).semantics { contentDescription = description }) {
        val k = this.size.minDimension / 50f
        scale(k, k, pivot = Offset.Zero) {
            translate(-30f, -30f) {
                drawPath(contour, piste, style = Stroke(width = 4f))
                val longueur = mesure.length
                val debut = p.value * longueur
                val fin = debut + longueur * 0.28f
                val seg = Path()
                mesure.getSegment(debut, minOf(fin, longueur), seg, true)
                if (fin > longueur) mesure.getSegment(0f, fin - longueur, seg, true)
                drawPath(seg, color, style = Stroke(width = 4f, cap = StrokeCap.Round))
            }
        }
    }
}

/** Chargement d'un écran entier : le loader centré. */
@Composable
fun FullScreenLoader(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { FindayLoader() }
}
