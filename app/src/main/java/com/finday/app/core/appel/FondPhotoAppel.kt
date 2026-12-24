package com.finday.app.core.appel

import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.finday.app.core.theme.FindayTheme

/** Matrice de couleur d'un filtre ; null pour l'image telle quelle. */
fun matriceFiltre(f: FiltrePhoto): ColorMatrix? = when (f) {
    FiltrePhoto.AUCUN -> null
    FiltrePhoto.NOIR_BLANC -> ColorMatrix().apply { setToSaturation(0f) }
    FiltrePhoto.VIF -> ColorMatrix().apply { setToSaturation(1.5f) }
    FiltrePhoto.SEPIA -> ColorMatrix(
        floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 0f,
            0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    FiltrePhoto.CHAUD -> ColorMatrix(
        floatArrayOf(
            1.08f, 0f, 0f, 0f, 12f,
            0f, 1f, 0f, 0f, 4f,
            0f, 0f, 0.86f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    FiltrePhoto.FROID -> ColorMatrix(
        floatArrayOf(
            0.9f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 2f,
            0f, 0f, 1.12f, 0f, 10f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    FiltrePhoto.CONTRASTE -> {
        val c = 1.35f
        val t = (1f - c) * 128f
        ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, t,
                0f, c, 0f, 0f, t,
                0f, 0f, c, 0f, t,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
    }
}

/** Le flou n'existe qu'à partir d'Android 12 : avant, le curseur n'est pas proposé. */
val flouDisponible: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * Photo d'appel résolue pour ces clés (compte Internet, numéro) et la photo
 * du contact. Null : l'écran d'appel garde son avatar rond.
 */
@Composable
fun rememberPhotoAppel(cles: List<String?>, photoContact: String?): PhotoResolue? {
    val context = LocalContext.current
    val reglages by remember { PhotosAppel.reglages(context) }.collectAsStateWithLifecycle()
    return remember(reglages, cles, photoContact) { PhotosAppel.resoudre(reglages, cles, photoContact) }
}

/**
 * Photo plein écran derrière l'écran d'appel : recadrée, filtrée, floutée si
 * demandé, sous un voile noir uni qui garde le texte blanc lisible.
 */
@Composable
fun FondPhotoAppel(photo: PhotoResolue, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val modele: Any? = remember(photo.fichier, photo.uriContact) {
        photo.fichier?.let { PhotosAppel.fichier(context, it) } ?: photo.uriContact
    }
    val rendu = photo.rendu
    Box(modifier.fillMaxSize().background(FindayTheme.colors.photoBackdrop)) {
        AsyncImage(
            model = ImageRequest.Builder(context).data(modele).crossfade(200).build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            colorFilter = matriceFiltre(rendu.filtre)?.let { ColorFilter.colorMatrix(it) },
            modifier = Modifier
                .fillMaxSize()
                .then(if (flouDisponible && rendu.flou > 0f) Modifier.blur(rendu.flou.dp) else Modifier),
        )
        if (rendu.assombrir > 0f) {
            Box(Modifier.fillMaxSize().background(FindayTheme.colors.veil.copy(alpha = rendu.assombrir)))
        }
    }
}

/**
 * Ondes qui partent de l'avatar pendant que l'appel sonne : trois anneaux
 * fins, décalés, qui s'élargissent en s'effaçant. [taille] est la zone
 * dessinée ; l'avatar en occupe le centre.
 */
@Composable
fun OndesAppel(couleur: Color, taille: Dp, rayonDepart: Dp) {
    val t = rememberInfiniteTransition(label = "ondes")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart), label = "p")
    Canvas(Modifier.requiredSize(taille)) {
        val depart = rayonDepart.toPx()
        val fin = size.minDimension / 2f
        val trait = 1.5.dp.toPx()
        for (i in 0 until 3) {
            val q = (p + i / 3f) % 1f
            drawCircle(
                couleur.copy(alpha = 0.38f * (1f - q)),
                radius = depart + (fin - depart) * q,
                style = Stroke(width = trait),
            )
        }
    }
}

/** Halo qui respire lentement autour du bouton Répondre. */
@Composable
fun HaloRespirant(couleur: Color, taille: Dp) {
    val t = rememberInfiniteTransition(label = "halo")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart), label = "p")
    Canvas(Modifier.requiredSize(taille)) {
        val base = size.minDimension / 2f / 1.5f
        drawCircle(couleur.copy(alpha = 0.32f * (1f - p)), radius = base * (1f + 0.5f * p))
    }
}

/**
 * Le bouton Répondre se soulève doucement toutes les deux secondes : l'appel attend
 * une réponse. Une seule montée en demi-sinusoïde (400 ms, 6 dp), puis le repos :
 * l'ancien double saut était un rebond, contraire au mouvement discret de Finday.
 */
fun Modifier.sautAppel(): Modifier = composed {
    val t = rememberInfiniteTransition(label = "saut")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(CYCLE_SAUT_MS, easing = LinearEasing), RepeatMode.Restart), label = "p")
    graphicsLayer {
        val phase = p * CYCLE_SAUT_MS / DUREE_SAUT_MS
        val dy = if (phase < 1f) -HAUTEUR_SAUT_DP * kotlin.math.sin(phase * kotlin.math.PI.toFloat()) else 0f
        translationY = dy * density
    }
}

private const val CYCLE_SAUT_MS = 2000
private const val DUREE_SAUT_MS = 400f
private const val HAUTEUR_SAUT_DP = 6f
