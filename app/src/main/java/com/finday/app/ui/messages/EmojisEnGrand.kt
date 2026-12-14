package com.finday.app.ui.messages

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieAnimatable
import com.airbnb.lottie.compose.rememberLottieComposition
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.app
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.util.Emojis
import com.finday.app.core.util.PosesEmoji
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.ceil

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
 * Animations Noto (Google, licence CC BY 4.0) : celles de Google Messages, au
 * format Lottie. Le fichier est téléchargé à la première apparition de l'émoji
 * puis gardé dans le cache de Lottie, ce qui le rend disponible hors connexion.
 * Seul le code de l'émoji part vers Google, jamais le message. Uniquement si
 * le réglage « Animations d'émojis de Google » est activé (désactivé par
 * défaut) : sinon aucune requête ne part, le mouvement intégré suffit.
 */
private object Noto {
    private const val ADRESSE = "https://fonts.gstatic.com/s/e/notoemoji/latest/%s/lottie.json"

    fun adresse(code: String) = ADRESSE.format(code)

    /**
     * Codes sans animation (absents du catalogue, ou échec de téléchargement) :
     * on ne les redemande pas pendant la session, l'animation de repli suffit.
     */
    private val absents = HashSet<String>()

    @Synchronized
    fun absent(code: String) = code in absents

    @Synchronized
    fun marquerAbsent(code: String) {
        absents += code
    }
}

/** Durée minimale d'une animation, en millisecondes. */
private const val DUREE_MIN_MS = PosesEmoji.DUREE * 1000f

/** Temps laissé au téléchargement avant de jouer l'animation de repli. */
private const val ATTENTE_NOTO_MS = 1500L

/**
 * Message fait seulement d'émojis (1 à 3), affiché en grand et sans bulle.
 * Chaque émoji a sa propre animation, d'au moins trois secondes : celle de
 * Noto quand elle existe, sinon un mouvement propre à sa famille (un cœur
 * bat, une main salue). L'animation se joue à la première apparition, et le
 * toucher la rejoue.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EmojisEnGrand(
    emojis: List<String>,
    cle: String,
    liseret: Color,
    onLongClick: () -> Unit,
    libelleOptions: String,
    meta: @Composable RowScope.() -> Unit,
    /** Toucher imposé (sélection de messages en cours) ; null : le toucher rejoue l'animation. */
    onClick: (() -> Unit)? = null,
) {
    val haptics = rememberHaptics()
    val container = LocalContext.current.app
    val google by remember(container) {
        container.prefs.settings.map { it.animationsEmojisGoogle }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(false)
    val entree = remember(cle) { EmojisAnimes.premiereFois(cle) }
    // Chaque nouvelle valeur demande une lecture ; 0 : rien à jouer (message déjà vu).
    var lecture by remember(cle) { mutableIntStateOf(if (entree) 1 else 0) }
    val rejouer: () -> Unit = {
        haptics.tap()
        lecture++
    }
    val taille = when (emojis.size) {
        1 -> 64.sp
        2 -> 48.sp
        else -> 40.sp
    }
    val forme = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .clip(forme)
            .border(2.dp, liseret, forme)
            .combinedClickable(onClick = onClick ?: rejouer, onLongClick = onLongClick, onLongClickLabel = libelleOptions)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            emojis.forEach { emoji ->
                EmojiAnime(emoji, taille, lecture, entree = entree && lecture == 1, google = google)
            }
        }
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

@Composable
private fun EmojiAnime(emoji: String, taille: TextUnit, lecture: Int, entree: Boolean, google: Boolean) {
    // Sans le réglage, aucun code Noto : rien n'est demandé à fonts.gstatic.com.
    val candidats = remember(emoji, google) { if (google) Emojis.codesNoto(emoji).filterNot(Noto::absent) else emptyList() }
    var essai by remember(emoji, google) { mutableIntStateOf(0) }
    val code = candidats.getOrNull(essai)
    val composition: LottieComposition? = if (code != null) {
        val resultat = rememberLottieComposition(LottieCompositionSpec.Url(Noto.adresse(code)))
        LaunchedEffect(resultat.isFailure) {
            if (resultat.isFailure) {
                // Absent du catalogue sous ce nom : on essaie le suivant, puis le repli.
                Noto.marquerAbsent(code)
                essai++
            }
        }
        resultat.value
    } else {
        null
    }

    val famille = remember(emoji) { Emojis.famille(emoji) }
    // Au repos tant que rien ne joue : l'émoji reste visible pendant le téléchargement.
    val temps = remember(emoji) { Animatable(PosesEmoji.DUREE) }
    val lottie = rememberLottieAnimatable()
    LaunchedEffect(lecture, composition, code) {
        if (lecture == 0) return@LaunchedEffect
        if (composition == null && code != null) {
            // Téléchargement en cours : on lui laisse un instant avant de jouer le repli.
            delay(ATTENTE_NOTO_MS)
        }
        if (composition != null) {
            temps.snapTo(PosesEmoji.DUREE)
            // Les animations Noto durent une à deux secondes : rejouées pour tenir au moins trois secondes.
            val tours = ceil(DUREE_MIN_MS / composition.duration.coerceAtLeast(1f)).toInt().coerceIn(1, 8)
            lottie.animate(composition, iterations = tours)
        } else {
            temps.snapTo(0f)
            temps.animateTo(PosesEmoji.DUREE, tween(DUREE_MIN_MS.toInt(), easing = LinearEasing))
        }
    }

    val cote = with(LocalDensity.current) { taille.toDp() } * 1.25f
    Box(
        Modifier
            .size(cote)
            .clearAndSetSemantics { contentDescription = emoji },
        contentAlignment = Alignment.Center,
    ) {
        if (composition != null) {
            LottieAnimation(composition, progress = { lottie.progress }, modifier = Modifier.size(cote))
        } else {
            Text(
                emoji,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = taille, lineHeight = taille * 1.1f),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.graphicsLayer {
                    val p = PosesEmoji.pose(famille, temps.value, entree)
                    transformOrigin = TransformOrigin(0.5f, p.pivotY)
                    scaleX = p.echelleX
                    scaleY = p.echelleY
                    rotationZ = p.angle
                    translationX = p.decalageX * density
                    translationY = p.decalageY * density
                    alpha = p.opacite
                },
            )
        }
    }
}
