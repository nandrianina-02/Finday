package com.finday.app.core.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finday.app.core.ui.Mouvement

/**
 * Palettes d'accent proposées dans les paramètres (CDC 15). Le bleu est la
 * couleur par défaut (CDC 14.2) ; chaque palette fournit sa variante claire
 * pour le thème sombre, plus lisible sur fond nuit.
 */
enum class Accent(val key: String, val light: Color, val dark: Color) {
    // Variantes claires assombries par rapport aux teintes de départ
    // (#1E6FE8, #0B8577, #D2492F), à teinte égale (seule la luminance Oklab
    // baisse) : un lien ou un libellé d'accent doit atteindre 4,5:1 (CDC 20)
    // sur le fond, sur chaque surfaceContainer et sur les conteneurs teintés
    // (secondaryContainer, primaryContainer). À #1C69DE, #0A7C6F et #C4432B,
    // le bouton du bandeau d'information tombait à 4,3:1 sur son conteneur.
    BLEU("bleu", Color(0xFF1261D6), Color(0xFF6AA4FF)),
    SARCELLE("sarcelle", Color(0xFF007367), Color(0xFF4CCDBD)),
    VIOLET("violet", Color(0xFF5E4AD6), Color(0xFFA596FF)),
    CORAIL("corail", Color(0xFFB93921), Color(0xFFFF8A70)),
    ARDOISE("ardoise", Color(0xFF3F5470), Color(0xFF9DB2CF));

    companion object {
        fun of(key: String?): Accent = entries.firstOrNull { it.key == key } ?: BLEU
    }
}

enum class ThemeMode(val key: String) {
    SYSTEM("system"), LIGHT("light"), DARK("dark");

    companion object {
        fun of(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

/**
 * Couleurs propres à Finday, hors du schéma Material : bulles, cartes de
 * service, états d'appel. Les écrans les lisent par [FindayTheme.colors],
 * jamais par des valeurs écrites en dur.
 */
@Immutable
data class FindayColors(
    val bubbleSent: Color,
    val onBubbleSent: Color,
    val bubbleReceived: Color,
    val onBubbleReceived: Color,
    val bubbleMeta: Color,
    val serviceCard: Color,
    val serviceCardBorder: Color,
    val divider: Color,
    val missed: Color,
    val success: Color,
    val warning: Color,
    val callBackground: Color,
    val callAccept: Color,
    val callDecline: Color,
    val avatarPalette: List<Color>,
    val isDark: Boolean,
    /** Cadre des écrans principaux : barre du haut, barre de navigation, autour de la feuille. */
    val frame: Color,
    /** Feuille arrondie qui porte les listes, posée sur le cadre. */
    val sheet: Color,
    /**
     * Texte et icônes posés sur une photo ou une image de caméra (écran d'appel avec
     * photo, visionneuse, viseur QR). Identique dans les deux thèmes : c'est l'image,
     * assombrie par [veil], qui fait le fond, pas le thème.
     */
    val onPhoto: Color,
    /** Fond derrière une photo ou une caméra plein écran, visible pendant le chargement. */
    val photoBackdrop: Color,
    /** Voile d'assombrissement sur une image, dosé par alpha à l'usage pour garder [onPhoto] lisible. */
    val veil: Color,
    /**
     * Texte et icônes sur une pastille de couleur franche : avatar à initiale, boutons
     * d'appel, choix d'accent. Ces teintes sont choisies pour porter du blanc (CDC 20).
     */
    val onColorFill: Color,
    /**
     * Encre sombre pour une pastille de teinte claire, là où le blanc tomberait sous 4,5:1 :
     * les accents du thème sombre affichés dans le choix d'accent (CDC 20).
     */
    val onLightFill: Color,
    /** Fond d'un QR code : blanc dans les deux thèmes, les lecteurs lisent mal un code sur fond sombre. */
    val qrBackground: Color,
)

private val LocalFindayColors = staticCompositionLocalOf<FindayColors> {
    error("FindayTheme absent")
}

object FindayTheme {
    val colors: FindayColors
        @Composable get() = LocalFindayColors.current
}

// Teintes d'avatar par initiale (CDC 14.1) : sourdes, pour ne pas concurrencer l'accent.
// L'initiale est écrite en blanc ([FindayColors.onColorFill]) : chaque teinte porte le
// blanc à 4,5:1 au moins (CDC 20). Les anciennes teintes claires du thème sombre
// tombaient à 1,9:1 (initiale illisible sur l'ambre) ; ces teintes moyennes restent
// distinctes du fond nuit (3,4:1 au moins), d'où une seule liste pour les deux thèmes.
private val avatars = listOf(
    Color(0xFF3C76CD), Color(0xFF2C846E), Color(0xFF8A5CC2), Color(0xFFB85B3B),
    Color(0xFF52708F), Color(0xFFB0457A), Color(0xFF64802B), Color(0xFF967018),
)

private fun lightScheme(accent: Accent): ColorScheme {
    val a = accent.light
    val fond = Color(0xFFF5F8FD)
    return lightColorScheme(
        primary = a,
        onPrimary = Color.White,
        primaryContainer = lerp(Color.White, a, 0.16f),
        onPrimaryContainer = lerp(Color(0xFF0B1220), a, 0.35f),
        secondary = lerp(Color(0xFF3B4658), a, 0.25f),
        onSecondary = Color.White,
        secondaryContainer = lerp(Color.White, a, 0.10f),
        onSecondaryContainer = Color(0xFF1C2430),
        tertiary = Color(0xFF2E8B74),
        background = fond,
        onBackground = Color(0xFF1C2430),
        surface = fond,
        onSurface = Color(0xFF1C2430),
        surfaceVariant = Color(0xFFE6ECF5),
        onSurfaceVariant = Color(0xFF586374),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF9FBFE),
        surfaceContainer = Color(0xFFEEF2F9),
        surfaceContainerHigh = Color(0xFFE8EDF6),
        surfaceContainerHighest = Color(0xFFE1E8F2),
        surfaceBright = Color.White,
        // Contour des champs, des boutons à contour et pastille d'un interrupteur éteint :
        // 3:1 au moins sur la feuille et sur la piste de l'interrupteur (CDC 20). À #C2CBD8,
        // un interrupteur éteint semblait vide et un champ de saisie sans bord.
        outline = Color(0xFF76818F),
        outlineVariant = Color(0xFFDDE3EC),
        error = Color(0xFFC62E2E),
        onError = Color.White,
        errorContainer = Color(0xFFFCE3E1),
        onErrorContainer = Color(0xFF5C1010),
        inverseSurface = Color(0xFF252E3B),
        inverseOnSurface = Color(0xFFEFF3F9),
        inversePrimary = accent.dark,
        scrim = Color.Black,
    )
}

private fun darkScheme(accent: Accent): ColorScheme {
    val a = accent.dark
    val fond = Color(0xFF0F1722)
    return darkColorScheme(
        primary = a,
        onPrimary = Color(0xFF071226),
        primaryContainer = lerp(fond, a, 0.28f),
        onPrimaryContainer = lerp(Color.White, a, 0.25f),
        secondary = lerp(Color(0xFFB8C3D4), a, 0.25f),
        onSecondary = Color(0xFF0F1722),
        secondaryContainer = lerp(fond, a, 0.16f),
        onSecondaryContainer = Color(0xFFDCE4F0),
        tertiary = Color(0xFF5DBFA4),
        background = fond,
        onBackground = Color(0xFFE3E9F2),
        surface = fond,
        onSurface = Color(0xFFE3E9F2),
        surfaceVariant = Color(0xFF223044),
        onSurfaceVariant = Color(0xFF9AA8BC),
        surfaceContainerLowest = Color(0xFF0B121C),
        surfaceContainerLow = Color(0xFF131C29),
        surfaceContainer = Color(0xFF172131),
        surfaceContainerHigh = Color(0xFF1C2738),
        surfaceContainerHighest = Color(0xFF223044),
        surfaceBright = Color(0xFF263347),
        // Même règle qu'en clair : 3:1 sur le fond, la piste et le noir profond (CDC 20).
        outline = Color(0xFF718096),
        outlineVariant = Color(0xFF263345),
        error = Color(0xFFFF8A80),
        onError = Color(0xFF3A0A0A),
        errorContainer = Color(0xFF5A1C1C),
        onErrorContainer = Color(0xFFFFDAD6),
        inverseSurface = Color(0xFFE3E9F2),
        inverseOnSurface = Color(0xFF1C2430),
        inversePrimary = accent.light,
        scrim = Color.Black,
    )
}

private fun findayColors(scheme: ColorScheme, accent: Accent, dark: Boolean): FindayColors =
    if (!dark) {
        FindayColors(
            // #DCE9FD pour le bleu par défaut (CDC 14.2), dérivé pour les autres accents.
            bubbleSent = if (accent == Accent.BLEU) Color(0xFFDCE9FD) else lerp(Color.White, accent.light, 0.17f),
            onBubbleSent = Color(0xFF1C2430),
            bubbleReceived = Color.White,
            onBubbleReceived = Color(0xFF1C2430),
            // Heure et état dans les bulles : 4,5:1 sur toutes les bulles envoyées (CDC 20).
            bubbleMeta = Color(0xFF5A6576),
            serviceCard = Color.White,
            serviceCardBorder = Color(0xFFDDE3EC),
            divider = Color(0xFFE3E8F0),
            missed = Color(0xFFC62E2E),
            // Écrits en texte (« Remis », « Envoi » dans la liste des conversations) :
            // 4,5:1 sur la feuille blanche comme sur le fond (CDC 20).
            success = Color(0xFF1A7A43),
            warning = Color(0xFF9A5B00),
            callBackground = Color(0xFF101826),
            callAccept = Color(0xFF1F9D57),
            callDecline = Color(0xFFD93A32),
            avatarPalette = avatars,
            isDark = false,
            frame = Color(0xFFE8EEF7),
            sheet = Color.White,
            onPhoto = Color.White,
            photoBackdrop = Color.Black,
            veil = Color.Black,
            onColorFill = Color.White,
            onLightFill = Color(0xFF071226),
            qrBackground = Color.White,
        )
    } else {
        FindayColors(
            bubbleSent = lerp(Color(0xFF0F1722), accent.dark, 0.30f),
            onBubbleSent = Color(0xFFEAF0F8),
            bubbleReceived = Color(0xFF1C2738),
            onBubbleReceived = Color(0xFFE3E9F2),
            bubbleMeta = Color(0xFFAAB6C7),
            serviceCard = Color(0xFF172131),
            serviceCardBorder = Color(0xFF263345),
            divider = Color(0xFF1F2A3A),
            missed = Color(0xFFFF7B72),
            success = Color(0xFF5BD08A),
            warning = Color(0xFFF2B14B),
            callBackground = Color(0xFF0B111B),
            // Icône blanche lisible sur le bouton Répondre (3:1 au moins, CDC 20).
            callAccept = Color(0xFF1C9150),
            callDecline = Color(0xFFE5483F),
            avatarPalette = avatars,
            isDark = true,
            frame = Color(0xFF172131),
            sheet = Color(0xFF0F1722),
            onPhoto = Color.White,
            photoBackdrop = Color.Black,
            veil = Color.Black,
            onColorFill = Color.White,
            onLightFill = Color(0xFF071226),
            qrBackground = Color.White,
        )
    }

/** Remplace les couleurs des bulles dans une discussion personnalisée. */
@Composable
fun ChatColors(bubble: Accent?, received: Accent? = null, animate: Boolean = true, content: @Composable () -> Unit) {
    val courantes = LocalFindayColors.current
    // Mêmes dosages que le thème général, pour garder les contrastes (CDC 20).
    val cible = when {
        bubble == null -> courantes.bubbleSent
        courantes.isDark -> lerp(Color(0xFF0F1722), bubble.dark, 0.30f)
        else -> lerp(Color.White, bubble.light, 0.17f)
    }
    // Teinte très douce : la bulle reçue reste distincte de la bulle envoyée.
    val cibleRecue = when {
        received == null -> courantes.bubbleReceived
        courantes.isDark -> lerp(courantes.bubbleReceived, received.dark, 0.14f)
        else -> lerp(Color.White, received.light, 0.07f)
    }
    // Fondu entre deux couleurs ; immédiat à l'ouverture de la discussion.
    val fondu: AnimationSpec<Color> = if (animate) Mouvement.standard() else snap()
    val envoyee by animateColorAsState(cible, fondu, label = "bulle")
    val recue by animateColorAsState(cibleRecue, fondu, label = "bulle-recue")
    val couleurs = courantes.copy(bubbleSent = envoyee, bubbleReceived = recue)
    CompositionLocalProvider(LocalFindayColors provides couleurs, content = content)
}

/** Reprend la couleur d'une discussion dans son en-tête et sa barre de saisie. */
@Composable
fun ChatAccent(accent: Accent?, content: @Composable () -> Unit) {
    val general = MaterialTheme.colorScheme
    val sombre = FindayTheme.colors.isDark
    val a = accent?.let { if (sombre) it.dark else it.light }
    val primaire by animateColorAsState(a ?: general.primary, Mouvement.standard(), label = "accent")
    MaterialTheme(
        colorScheme = general.copy(primary = primaire),
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content,
    )
}

private val base = Typography()

/**
 * Typographie : la police du système (Roboto ou celle du fabricant) garde
 * l'APK léger (CDC 19) ; la hiérarchie vient des graisses et des tailles.
 */
private val typographie = Typography(
    displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Normal, letterSpacing = (-0.5).sp),
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 21.sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.15.sp),
    bodyMedium = base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    bodySmall = base.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    labelMedium = base.labelMedium.copy(fontWeight = FontWeight.Medium),
    labelSmall = base.labelSmall.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
)

private val formes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** Style du libellé d'une section de liste (petit texte d'accent, casse normale). */
val SectionLabelStyle: TextStyle
    @Composable get() = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.primary)

/**
 * Variante « noir profond » du thème sombre (réglage d'Apparence) : fond et
 * feuille en noir pur, ce qui éteint les pixels des écrans AMOLED et
 * économise la batterie. Les conteneurs gardent un léger relief pour que
 * les zones restent distinctes.
 */
private fun noirProfond(scheme: ColorScheme): ColorScheme = scheme.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceVariant = Color(0xFF1C1C1C),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF050505),
    surfaceContainer = Color(0xFF0A0A0A),
    surfaceContainerHigh = Color(0xFF141414),
    surfaceContainerHighest = Color(0xFF1C1C1C),
    surfaceBright = Color(0xFF222222),
    outlineVariant = Color(0xFF1F1F1F),
)

private fun noirProfond(c: FindayColors): FindayColors = c.copy(
    frame = Color(0xFF0A0A0A),
    sheet = Color.Black,
    bubbleReceived = Color(0xFF161616),
    serviceCard = Color(0xFF0D0D0D),
    serviceCardBorder = Color(0xFF222222),
    divider = Color(0xFF1A1A1A),
    callBackground = Color.Black,
)

@Composable
fun FindayTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    accent: Accent = Accent.BLEU,
    textScale: Float = 1f,
    forceDark: Boolean = false,
    /** Noir profond, appliqué seulement quand le thème est sombre. */
    pureBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = forceDark || when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val noir = dark && pureBlack
    val scheme = remember(dark, accent, noir) {
        if (dark) darkScheme(accent).let { if (noir) noirProfond(it) else it } else lightScheme(accent)
    }
    val couleurs = remember(dark, accent, noir) {
        findayColors(scheme, accent, dark).let { if (noir) noirProfond(it) else it }
    }
    val densite = LocalDensity.current
    // Taille du texte réglable dans Finday (CDC 15), cumulée à celle du système.
    val densiteTexte = remember(densite, textScale) {
        Density(densite.density, densite.fontScale * textScale)
    }
    CompositionLocalProvider(
        LocalFindayColors provides couleurs,
        LocalDensity provides densiteTexte,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typographie,
            shapes = formes,
            content = content,
        )
    }
}
