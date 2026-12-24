package com.finday.app.core.ui

import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween

/**
 * Durées et courbes des animations de Finday, en un seul endroit. Les écrans
 * écrivaient chacun leur tween (120, 160, 180, 200, 220, 240 ms…) : à l'usage,
 * des changements d'état semblables ne bougeaient pas au même rythme d'un écran
 * à l'autre. La règle du projet tient ici : de 150 à 400 ms, des courbes
 * douces, jamais de rebond ni de dépassement (pas de spring élastique).
 *
 * Exceptions assumées, hors de ces bornes : les indicateurs continus
 * (FindayLoader, clignotement d'un curseur), qui ne sont pas des transitions.
 */
object Mouvement {
    /** Petit changement : couleur d'une icône, apparition d'un pictogramme, sortie d'un élément. */
    const val BREF = 150

    /** Cas courant : entrée d'une ligne, fondu de couleur, bandeau qui s'ouvre. */
    const val COURT = 220

    /** Élément plus grand : panneau, feuille, contenu qui change de forme. */
    const val MOYEN = 300

    /** Borne haute : au-delà, l'interface paraît attendre l'animation. */
    const val LONG = 400

    /** Changement d'état sur place (couleur, taille, position). */
    fun <T> standard(duree: Int = COURT): TweenSpec<T> = tween(duree, easing = FastOutSlowInEasing)

    /** Élément qui arrive : rapide au départ, il se pose en douceur. */
    fun <T> entree(duree: Int = COURT): TweenSpec<T> = tween(duree, easing = LinearOutSlowInEasing)

    /** Élément qui s'en va : plus bref que l'entrée, il ne retient pas l'attention. */
    fun <T> sortie(duree: Int = BREF): TweenSpec<T> = tween(duree, easing = FastOutLinearInEasing)
}
