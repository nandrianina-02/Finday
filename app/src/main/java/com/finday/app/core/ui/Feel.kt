package com.finday.app.core.ui

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.finday.app.core.theme.FindayTheme

/*
 * Toucher et mouvement communs à tous les écrans : vibrations de
 * confirmation, apparition des lignes au défilement et feuille arrondie
 * des écrans principaux.
 */

/** Réglage « Vibrations » de Finday, fourni par MainActivity. */
val LocalHapticsEnabled = staticCompositionLocalOf { true }

/**
 * Vibrations courtes qui confirment un geste. Passent par la vue, donc
 * respectent aussi le réglage « retour tactile » d'Android ; les effets
 * récents ont un repli sur les anciennes versions.
 */
class Haptics internal constructor(private val view: View, private val enabled: Boolean) {

    private fun fire(constant: Int) {
        if (enabled) view.performHapticFeedback(constant)
    }

    /** Touche, choix dans une liste, onglet. */
    fun tap() = fire(HapticFeedbackConstants.VIRTUAL_KEY)

    /** Appui long : entrée en sélection, menu contextuel. */
    fun longPress() = fire(HapticFeedbackConstants.LONG_PRESS)

    /** Action accomplie : envoi, archivage, épinglage. */
    fun confirm() = fire(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)

    /** Action destructrice ou refusée : suppression, blocage, erreur. */
    fun reject() = fire(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS)

    /** Petit cran, comme une poignée de texte qui franchit un caractère. */
    fun tick() = fire(if (Build.VERSION.SDK_INT >= 27) HapticFeedbackConstants.TEXT_HANDLE_MOVE else HapticFeedbackConstants.CLOCK_TICK)

    /** Seuil franchi pendant un balayage : relâcher déclenchera l'action. */
    fun threshold() = fire(
        if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE
        else HapticFeedbackConstants.CONTEXT_CLICK,
    )

    /** Interrupteur basculé. */
    fun toggle(on: Boolean) = fire(
        when {
            Build.VERSION.SDK_INT >= 34 -> if (on) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
            else -> HapticFeedbackConstants.CLOCK_TICK
        },
    )
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    val enabled = LocalHapticsEnabled.current
    return remember(view, enabled) { Haptics(view, enabled) }
}

/**
 * Apparition d'une ligne quand elle entre à l'écran pendant le défilement :
 * fondu et légère montée, 220 ms. Une liste paresseuse compose ses lignes
 * au moment où elles deviennent visibles : l'effet accompagne donc le
 * défilement dans les deux sens, sans rien coûter aux lignes hors écran.
 */
fun Modifier.revealOnScroll(): Modifier = composed {
    val progres = remember { Animatable(0f) }
    // Décalage court et sans mise à l'échelle : en défilement rapide, des lignes qui
    // grossissent en glissant donnaient une impression de flottement.
    val decalage = with(LocalDensity.current) { 8.dp.toPx() }
    LaunchedEffect(Unit) { progres.animateTo(1f, Mouvement.standard(Mouvement.COURT)) }
    graphicsLayer {
        val p = progres.value
        alpha = 0.4f + 0.6f * p
        translationY = (1f - p) * decalage
    }
}

/** Rayon de la feuille des écrans principaux. */
val SheetShape = RoundedCornerShape(28.dp)

/**
 * Feuille arrondie en haut et en bas qui porte le contenu d'un écran
 * principal, posée sur le cadre ([com.finday.app.core.theme.FindayColors.frame]).
 */
@Composable
fun SheetBox(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier
            .clip(SheetShape)
            .background(FindayTheme.colors.sheet),
        content = content,
    )
}

/**
 * Pincement à deux doigts pour agrandir ou réduire le texte d'une liste.
 * Les événements sont lus avant la liste (passe initiale) : à deux doigts,
 * le geste est réservé au zoom ; à un doigt, la liste défile normalement.
 *
 * Le détecteur vit aussi longtemps que l'élément : sans rememberUpdatedState, il
 * garderait les rappels de la première composition. La discussion enregistrait
 * alors le zoom au mauvais endroit (réglage commun au lieu du style propre à la
 * discussion), parce que son style n'était pas encore lu à ce moment-là.
 */
fun Modifier.pinchToZoom(onZoom: (Float) -> Unit, onEnd: () -> Unit): Modifier = composed {
    val zoom by rememberUpdatedState(onZoom)
    val fin by rememberUpdatedState(onEnd)
    this.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var zoome = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2) {
                    val z = event.calculateZoom()
                    if (z != 1f) {
                        zoome = true
                        zoom(z)
                    }
                    event.changes.forEach { it.consume() }
                }
            } while (event.changes.any { it.pressed })
            if (zoome) fin()
        }
    }
}
