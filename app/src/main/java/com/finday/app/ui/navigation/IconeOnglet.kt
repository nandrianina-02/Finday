package com.finday.app.ui.navigation

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import com.finday.app.core.ui.Mouvement
import kotlin.math.PI
import kotlin.math.sin

/**
 * Icône d'un onglet de la barre de navigation. À la sélection, le trait se remplit en
 * fondu et l'icône fait un geste qui lui est propre, à la manière de l'Horloge de Google :
 * la bulle de Messages se soulève, le combiné d'Appels sonne, la fiche de Contacts se
 * présente, la roue des Paramètres tourne d'un cran.
 *
 * Exception voulue par le propriétaire à la règle « sans rotation » : le combiné qui sonne
 * et la roue qui tourne sont l'objet même de la demande. Les gestes restent brefs (450 ms
 * au plus), ne se jouent qu'au toucher d'un onglet (jamais à l'ouverture de l'écran ni au
 * retour de la barre) et suivent l'échelle d'animation du système : coupée dans les
 * options d'accessibilité, l'icône change sans bouger.
 */
@Composable
internal fun IconeOnglet(route: String, selectionne: Boolean, normale: ImageVector, pleine: ImageVector) {
    val geste = remember(route) { GesteOnglet.de(route) }
    // 1 : au repos. Le geste joue de 0 à 1 ; la valeur n'est lue qu'au dessin (graphicsLayer).
    val avancement = remember { Animatable(1f) }
    var dejaAffiche by remember { mutableStateOf(false) }
    LaunchedEffect(selectionne) {
        // Première composition : l'onglet courant s'affiche sans geste.
        if (!dejaAffiche) {
            dejaAffiche = true
            return@LaunchedEffect
        }
        if (selectionne) {
            avancement.snapTo(0f)
            avancement.animateTo(1f, tween(geste.duree, easing = LinearEasing))
        } else {
            avancement.snapTo(1f)
        }
    }
    Crossfade(targetState = selectionne, animationSpec = Mouvement.standard(Mouvement.COURT), label = "onglet") { plein ->
        Icon(
            imageVector = if (plein) pleine else normale,
            contentDescription = null,
            modifier = Modifier.graphicsLayer {
                val t = avancement.value
                // Cloche : 0 aux deux bouts, 1 au milieu ; le geste part et revient au repos.
                val cloche = sin(PI.toFloat() * t)
                when (geste) {
                    GesteOnglet.BULLE -> {
                        val s = 1f + 0.14f * cloche
                        scaleX = s
                        scaleY = s
                        translationY = -3f * density * cloche
                    }
                    GesteOnglet.SONNERIE -> {
                        // Trois oscillations qui s'amortissent, comme un téléphone qui sonne.
                        rotationZ = 14f * sin(3f * PI.toFloat() * t) * (1f - t)
                    }
                    GesteOnglet.FICHE -> {
                        val s = 1f + 0.10f * cloche
                        scaleX = s
                        scaleY = s
                        translationY = -2f * density * cloche
                    }
                    GesteOnglet.ROUE -> {
                        // Un cran de 90° : la roue retombe sur la même silhouette.
                        rotationZ = 90f * FastOutSlowInEasing.transform(t)
                    }
                    GesteOnglet.AUCUN -> Unit
                }
            },
        )
    }
}

private enum class GesteOnglet(val duree: Int) {
    BULLE(Mouvement.MOYEN),
    SONNERIE(450),
    FICHE(Mouvement.MOYEN),
    ROUE(Mouvement.LONG),
    AUCUN(Mouvement.BREF),
    ;

    companion object {
        fun de(route: String) = when (route) {
            Routes.MESSAGES -> BULLE
            Routes.CALLS -> SONNERIE
            Routes.CONTACTS -> FICHE
            Routes.SETTINGS -> ROUE
            else -> AUCUN
        }
    }
}
