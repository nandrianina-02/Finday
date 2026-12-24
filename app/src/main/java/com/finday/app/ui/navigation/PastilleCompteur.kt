package com.finday.app.ui.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.Badge
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.finday.app.core.ui.Mouvement

/**
 * Pastille de compteur d'un onglet (messages non lus, appels manqués). Elle apparaît en
 * grandissant et le chiffre défile quand il change : vers le haut quand il monte (un message
 * vient d'arriver), vers le bas quand il baisse. Rien ne bouge à l'ouverture de l'écran.
 */
@Composable
internal fun PastilleCompteur(compteur: Int, couleur: Color) {
    // Dernière valeur non nulle : la pastille qui s'efface garde son chiffre au lieu d'afficher 0.
    val dernier = remember { intArrayOf(compteur) }
    if (compteur > 0) dernier[0] = compteur
    androidx.compose.animation.AnimatedVisibility(
        visible = compteur > 0,
        enter = scaleIn(Mouvement.entree()) + fadeIn(Mouvement.entree()),
        exit = scaleOut(Mouvement.sortie()) + fadeOut(Mouvement.sortie()),
    ) {
        Badge(containerColor = couleur) {
            AnimatedContent(
                targetState = dernier[0],
                transitionSpec = {
                    val monte = targetState > initialState
                    (slideInVertically(Mouvement.entree()) { h -> if (monte) h else -h } + fadeIn(Mouvement.entree()))
                        .togetherWith(slideOutVertically(Mouvement.sortie()) { h -> if (monte) -h else h } + fadeOut(Mouvement.sortie()))
                        .using(SizeTransform(clip = true))
                },
                label = "compteur",
            ) { n ->
                Text(if (n > 99) "99+" else n.toString())
            }
        }
    }
}
