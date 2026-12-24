package com.finday.app.core.ui

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Ne garde que les chiffres, dans la limite de [longueur] : un collage « 482 913 » remplit les six cases. */
fun normaliserCode(texte: String, longueur: Int = 6): String = texte.filter { it.isDigit() }.take(longueur)

/**
 * Saisie d'un code à usage unique, une case par chiffre. Un seul champ de
 * texte reste dessous : le clavier numérique, l'effacement qui recule et le
 * collage d'un code entier fonctionnent comme dans un champ ordinaire, les
 * cases ne font qu'afficher. Le curseur clignote dans la case à remplir.
 *
 * [description] est lue par TalkBack à la place des cases (CDC 20).
 * [masquer] remplace les chiffres par des points : pour un code secret que
 * l'on choisit soi-même, et non un code reçu par SMS qu'il faut recopier.
 */
@Composable
fun ChampCode(
    valeur: String,
    onValeur: (String) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    longueur: Int = 6,
    enabled: Boolean = true,
    erreur: Boolean = false,
    masquer: Boolean = false,
    onComplet: (String) -> Unit = {},
) {
    val source = remember { MutableInteractionSource() }
    val focalise by source.collectIsFocusedAsState()
    val couleurs = MaterialTheme.colorScheme
    val clignote = rememberInfiniteTransition(label = "curseur_code")
    val visible by clignote.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 1000
                1f at 0
                1f at 499
                0f at 500
                0f at 999
            },
        ),
        label = "clignotement",
    )
    BasicTextField(
        // Le curseur du champ invisible reste en fin de saisie : l'effacement retire toujours le dernier chiffre.
        value = TextFieldValue(valeur, selection = TextRange(valeur.length)),
        onValueChange = { v ->
            val propre = normaliserCode(v.text, longueur)
            if (propre != valeur) {
                onValeur(propre)
                if (propre.length == longueur) onComplet(propre)
            }
        },
        enabled = enabled,
        singleLine = true,
        interactionSource = source,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (valeur.length == longueur) onComplet(valeur) }),
        modifier = modifier.semantics { contentDescription = description },
        decorationBox = {
          // Six cases de 44 dp et leurs écarts demandent 304 dp : sur un petit écran (ou une
          // taille d'affichage agrandie), la dernière case sortait du cadre. Les cases se
          // resserrent jusqu'à 32 dp pour tenir dans la largeur offerte.
          BoxWithConstraints {
            val ecart = 8.dp
            val disponible = if (constraints.hasBoundedWidth) maxWidth else Dp.Infinity
            val largeurCase = ((disponible - ecart * (longueur - 1)) / longueur).coerceIn(32.dp, 44.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(ecart), verticalAlignment = Alignment.CenterVertically) {
                repeat(longueur) { i ->
                    val chiffre = valeur.getOrNull(i)?.let { if (masquer) "\u2022" else it.toString() }.orEmpty()
                    val courante = focalise && enabled && i == valeur.length.coerceAtMost(longueur - 1) && valeur.length < longueur
                    val bord = when {
                        erreur -> couleurs.error
                        courante -> couleurs.primary
                        chiffre.isNotEmpty() -> couleurs.onSurfaceVariant
                        // Contour (3:1) et non contour discret : une case vide doit rester visible (CDC 20).
                        else -> couleurs.outline
                    }
                    val forme = RoundedCornerShape(10.dp)
                    Box(
                        Modifier
                            .width(largeurCase)
                            .height(54.dp)
                            .border(if (courante || erreur) 2.dp else 1.dp, bord, forme)
                            .drawBehind {
                                if (courante && visible > 0.5f) {
                                    val x = size.width / 2f
                                    drawLine(
                                        couleurs.primary,
                                        Offset(x, size.height * 0.28f),
                                        Offset(x, size.height * 0.72f),
                                        strokeWidth = 2.dp.toPx(),
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            chiffre,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (enabled) couleurs.onSurface else couleurs.onSurfaceVariant,
                        )
                    }
                }
            }
          }
        },
    )
}
