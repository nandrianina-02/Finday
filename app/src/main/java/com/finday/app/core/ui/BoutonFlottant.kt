package com.finday.app.core.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Libellé du bouton flottant étendu : replié en descendant, rouvert en remontant.
 *
 * Basculer au moindre pixel (lastScrolledForward) faisait clignoter le bouton :
 * deux petits coups de doigt relançaient l'animation dans les deux sens avant
 * qu'elle ait fini. Ici le sens ne compte qu'après [seuil] parcouru d'une traite
 * dans une même direction ; un changement de sens remet le compteur à zéro.
 * En haut de liste, le libellé est toujours affiché.
 */
@Stable
class EtatBoutonFlottant internal constructor(private val seuilPx: Float) {
    var etendu by mutableStateOf(true)
        internal set

    private var cumul = 0f

    internal fun enHaut() {
        cumul = 0f
        etendu = true
    }

    /** À poser sur la liste avec Modifier.nestedScroll. */
    val connexion = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            val dy = consumed.y
            if (dy == 0f) return Offset.Zero
            // dy < 0 : le contenu monte, on descend dans la liste.
            if (cumul != 0f && (cumul < 0f) != (dy < 0f)) cumul = 0f
            cumul += dy
            if (cumul <= -seuilPx && etendu) {
                etendu = false
                cumul = 0f
            } else if (cumul >= seuilPx && !etendu) {
                etendu = true
                cumul = 0f
            }
            return Offset.Zero
        }
    }
}

@Composable
fun rememberEtatBoutonFlottant(listState: LazyListState, seuil: Dp = 72.dp): EtatBoutonFlottant {
    val px = with(LocalDensity.current) { seuil.toPx() }
    val etat = remember(px) { EtatBoutonFlottant(px) }
    // Un défilement programmé (saut de lettre, retour en haut) ne passe pas par
    // la connexion : on rouvre quand même dès que la liste est revenue en haut.
    LaunchedEffect(listState, etat) {
        snapshotFlow { listState.canScrollBackward }.collect { if (!it) etat.enHaut() }
    }
    return etat
}
