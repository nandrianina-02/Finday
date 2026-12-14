package com.finday.app.ui.messages

import com.finday.app.core.prefs.Settings
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import com.finday.app.core.ui.FindayLoader
import com.finday.app.data.chat.FondsEnLigne
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import com.finday.app.app
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.finday.app.data.chat.ChatPhotos
import coil.compose.AsyncImage
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.material3.Slider
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.semantics.heading
import com.finday.app.R
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.ui.settings.AccentDisk
import com.finday.app.ui.settings.accentName
import com.finday.app.core.theme.Accent
import com.finday.app.core.theme.ChatBackground
import com.finday.app.core.theme.ChatColors
import com.finday.app.core.theme.ChatStyle
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.theme.SectionLabelStyle
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.blur
import coil.request.ImageRequest

/** Fond dessiné par l'application : aucune image à embarquer (CDC 19). */
@Composable
internal fun Modifier.chatBackground(style: ChatStyle): Modifier {
    val teinte = style.bubble?.let { if (FindayTheme.colors.isDark) it.dark else it.light }
        ?: MaterialTheme.colorScheme.primary
    val voile = teinte.copy(alpha = 0.07f)
    val trait = teinte.copy(alpha = if (style.strongPattern) 0.32f else 0.16f)
    val ligne = teinte.copy(alpha = if (style.strongPattern) 0.16f else 0.07f)
    return when (style.background) {
        // La photo est une image à part, posée par ChatBackdrop.
        ChatBackground.UNI, ChatBackground.PHOTO -> this
        ChatBackground.TEINTE -> background(voile)
        ChatBackground.DEGRADE -> background(Brush.verticalGradient(listOf(teinte.copy(alpha = 0f), teinte.copy(alpha = 0.18f))))
        ChatBackground.POINTS -> drawBehind {
            val pas = 22.dp.toPx()
            var y = pas / 2
            while (y < size.height) {
                var x = pas / 2
                while (x < size.width) {
                    drawCircle(trait, radius = 1.5.dp.toPx(), center = Offset(x, y))
                    x += pas
                }
                y += pas
            }
        }
        ChatBackground.LIGNES -> drawBehind {
            val pas = 28.dp.toPx()
            var x = -size.height
            while (x < size.width) {
                drawLine(ligne, Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = 1.dp.toPx())
                x += pas
            }
        }
        else -> illustration(style.background, teinte, style.strongPattern)
    }
}

/**
 * Illustrations dessinées à la teinte des bulles. Les tracés sont calculés une fois
 * par taille (drawWithCache) : le fond ne se recalcule pas pendant le défilement.
 * Intensités basses : le fond accompagne la lecture, il ne la gêne pas.
 */
private fun Modifier.illustration(fond: ChatBackground, teinte: Color, fort: Boolean): Modifier = drawWithCache {
    val k = if (fort) 1.9f else 1f
    val trait = 1.dp.toPx()
    when (fond) {
        ChatBackground.VAGUES -> {
            val pas = 34.dp.toPx()
            val amplitude = 6.dp.toPx()
            val onde = 120.dp.toPx()
            // Lues avant buildList : à l'intérieur, « size » serait la taille de la liste.
            val largeur = size.width
            val hauteur = size.height
            val chemins = buildList {
                var y = pas / 2
                var rang = 0
                while (y < hauteur + amplitude) {
                    val dephasage = if (rang % 2 == 0) 0f else onde / 2
                    val p = Path()
                    var x = 0f
                    p.moveTo(0f, y + amplitude * sin((x + dephasage) / onde * 2f * PI.toFloat()))
                    while (x < largeur) {
                        x += 4.dp.toPx()
                        p.lineTo(x, y + amplitude * sin((x + dephasage) / onde * 2f * PI.toFloat()))
                    }
                    add(p)
                    y += pas
                    rang++
                }
            }
            onDrawBehind { chemins.forEach { drawPath(it, teinte.copy(alpha = 0.10f * k), style = Stroke(trait * 1.2f)) } }
        }
        ChatBackground.COLLINES -> {
            // Trois plans de collines en bas de l'écran, du plus clair au plus marqué, et un soleil voilé.
            val w = size.width
            val h = size.height
            fun colline(base: Float, creux: Float, sommet: Float) = Path().apply {
                moveTo(0f, h * base)
                cubicTo(w * 0.25f, h * sommet, w * 0.45f, h * creux, w * 0.7f, h * (sommet + 0.03f))
                cubicTo(w * 0.85f, h * (sommet + 0.06f), w * 0.95f, h * base, w, h * (base - 0.02f))
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            val plans = listOf(
                colline(0.66f, 0.70f, 0.58f) to 0.05f,
                colline(0.76f, 0.74f, 0.68f) to 0.07f,
                colline(0.86f, 0.88f, 0.80f) to 0.09f,
            )
            onDrawBehind {
                drawCircle(teinte.copy(alpha = 0.06f * k), radius = w * 0.14f, center = Offset(w * 0.78f, h * 0.2f))
                plans.forEach { (p, a) -> drawPath(p, teinte.copy(alpha = a * k)) }
            }
        }
        ChatBackground.ONDES -> {
            // Cercles concentriques partant de deux coins, comme les courbes d'une carte.
            val pas = 26.dp.toPx()
            val diagonale = sqrt(size.width * size.width + size.height * size.height)
            val centres = listOf(Offset(size.width * 0.9f, size.height * 0.12f), Offset(size.width * 0.05f, size.height * 0.92f))
            onDrawBehind {
                centres.forEachIndexed { i, c ->
                    var r = pas
                    val limite = if (i == 0) diagonale * 0.6f else diagonale * 0.4f
                    while (r < limite) {
                        drawCircle(teinte.copy(alpha = 0.09f * k), radius = r, center = c, style = Stroke(trait))
                        r += pas
                    }
                }
            }
        }
        ChatBackground.CARREAUX -> {
            val pas = 24.dp.toPx()
            onDrawBehind {
                val couleur = teinte.copy(alpha = 0.07f * k)
                var x = pas
                while (x < size.width) {
                    drawLine(couleur, Offset(x, 0f), Offset(x, size.height), strokeWidth = trait)
                    x += pas
                }
                var y = pas
                while (y < size.height) {
                    drawLine(couleur, Offset(0f, y), Offset(size.width, y), strokeWidth = trait)
                    y += pas
                }
            }
        }
        ChatBackground.ETOILES -> {
            // Points semés d'après une graine fixe : le même ciel à chaque ouverture.
            val hasard = Random(7)
            val nombre = (size.width * size.height / (58.dp.toPx() * 58.dp.toPx())).toInt().coerceIn(12, 400)
            val etoiles = List(nombre) {
                Triple(Offset(hasard.nextFloat() * size.width, hasard.nextFloat() * size.height), 0.8f + hasard.nextFloat() * 1.6f, 0.08f + hasard.nextFloat() * 0.16f)
            }
            // Quelques constellations : chaque cinquième étoile reliée à sa voisine la plus proche.
            val liens = etoiles.filterIndexed { i, _ -> i % 5 == 0 }.mapNotNull { (a, _, _) ->
                etoiles.map { it.first }.filter { it != a }.minByOrNull { (it - a).getDistanceSquared() }?.let { a to it }
            }
            onDrawBehind {
                liens.forEach { (a, b) -> drawLine(teinte.copy(alpha = 0.06f * k), a, b, strokeWidth = trait * 0.8f) }
                etoiles.forEach { (c, r, a) -> drawCircle(teinte.copy(alpha = (a * k).coerceAtMost(1f)), radius = r.dp.toPx(), center = c) }
            }
        }
        ChatBackground.LOSANGES -> {
            val pas = 32.dp.toPx()
            onDrawBehind {
                val couleur = teinte.copy(alpha = 0.07f * k)
                var x = -size.height
                while (x < size.width + size.height) {
                    drawLine(couleur, Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = trait)
                    drawLine(couleur, Offset(x, 0f), Offset(x + size.height, size.height), strokeWidth = trait)
                    x += pas
                }
            }
        }
        else -> onDrawBehind { }
    }
}

/** Fond complet d'une discussion : couleur ou motif, ou photo voilée. */
@Composable
internal fun ChatBackdrop(style: ChatStyle, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Box(modifier.chatBackground(style)) {
        if (style.background == ChatBackground.PHOTO && style.photo.isNotEmpty()) {
            // Photo absente (restauration sur un autre téléphone) : fond uni.
            // Fondu à l'arrivée : la photo ne surgit pas d'un coup sur le fond uni.
            val requete = remember(style.photo) {
                ImageRequest.Builder(context).data(ChatPhotos.file(context, style.photo)).crossfade(250).build()
            }
            AsyncImage(
                model = requete,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                // Sans effet avant Android 12 : le réglage n'y est pas proposé.
                modifier = Modifier.matchParentSize().then(if (style.blur > 0f) Modifier.blur(style.blur.dp) else Modifier),
            )
            // Le voile suit le thème : il éclaircit en clair et assombrit en sombre.
            Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.surface.copy(alpha = style.dim)))
        }
    }
}

@StringRes
private fun ChatBackground.label(): Int = when (this) {
    ChatBackground.UNI -> R.string.msg_style_plain
    ChatBackground.TEINTE -> R.string.msg_style_tint
    ChatBackground.DEGRADE -> R.string.msg_style_gradient
    ChatBackground.POINTS -> R.string.msg_style_dots
    ChatBackground.LIGNES -> R.string.msg_style_lines
    ChatBackground.PHOTO -> R.string.msg_style_photo
    ChatBackground.VAGUES -> R.string.msg_style_vagues
    ChatBackground.COLLINES -> R.string.msg_style_collines
    ChatBackground.ONDES -> R.string.msg_style_ondes
    ChatBackground.CARREAUX -> R.string.msg_style_carreaux
    ChatBackground.ETOILES -> R.string.msg_style_etoiles
    ChatBackground.LOSANGES -> R.string.msg_style_losanges
}

/** Vignette d'un fond : aperçu au format d'un écran, nom dessous, filet d'accent si choisi. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Vignette(
    nom: String,
    choisie: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    libelleAppuiLong: String? = null,
    contenu: @Composable BoxScope.() -> Unit,
) {
    val forme = RoundedCornerShape(10.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(72.dp)) {
        Box(
            Modifier
                .size(width = 64.dp, height = 104.dp)
                .clip(forme)
                .background(MaterialTheme.colorScheme.surface)
                .border(if (choisie) 2.dp else 0.6.dp, if (choisie) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, forme)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = libelleAppuiLong)
                .semantics(mergeDescendants = true) {
                    contentDescription = nom
                    selected = choisie
                },
            contentAlignment = Alignment.Center,
        ) { contenu() }
        Text(
            nom,
            style = MaterialTheme.typography.labelSmall,
            color = if (choisie) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/**
 * Fonds en ligne : photos à télécharger, montrées seulement à la demande (les
 * vignettes coûtent des données). Une photo téléchargée devient une photo de fond
 * comme celles de la galerie, et reste sur le téléphone pour les fois suivantes.
 */
@Composable
private fun FondsEnLigneSection(style: ChatStyle, onChoisir: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ouverte by remember { mutableStateOf(false) }
    var enCours by remember { mutableStateOf<Int?>(null) }
    var echec by remember { mutableStateOf(false) }
    // Relu après chaque téléchargement : la pastille « sur le téléphone » suit.
    var presents by remember { mutableStateOf(FondsEnLigne.CATALOGUE.filter { FondsEnLigne.present(context, it) }.map { it.id }.toSet()) }
    val haptics = rememberHaptics()
    val texteUtilisee = stringResource(R.string.msg_style_en_ligne_utilisee)
    val texteRetiree = stringResource(R.string.msg_style_en_ligne_retiree)
    val libelleRetirer = stringResource(R.string.msg_style_en_ligne_retirer)
    Text(
        stringResource(R.string.msg_style_en_ligne_aide),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (!ouverte) {
        TextButton(onClick = { ouverte = true }) {
            Icon(Icons.Outlined.CloudDownload, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.msg_style_en_ligne_afficher))
        }
        return
    }
    Row(
        Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FondsEnLigne.CATALOGUE.forEach { fond ->
            val fichier = FondsEnLigne.nomFichier(fond)
            val retirer: () -> Unit = {
                haptics.longPress()
                scope.launch {
                    if (fichier in context.app.prefs.usedChatPhotos()) {
                        Toast.makeText(context, texteUtilisee, Toast.LENGTH_SHORT).show()
                    } else {
                        FondsEnLigne.retirer(context, fond)
                        presents = presents - fond.id
                        Toast.makeText(context, texteRetiree, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            Vignette(
                nom = fond.nom,
                choisie = style.background == ChatBackground.PHOTO && style.photo == fichier,
                onClick = clic@{
                    if (enCours != null) return@clic
                    if (fond.id in presents) {
                        onChoisir(fichier)
                        return@clic
                    }
                    enCours = fond.id
                    echec = false
                    scope.launch {
                        val nom = FondsEnLigne.telecharger(context, fond)
                        enCours = null
                        if (nom == null) {
                            echec = true
                        } else {
                            presents = presents + fond.id
                            onChoisir(nom)
                        }
                    }
                },
                // Appui long sur une photo déjà téléchargée : la retirer pour libérer la place,
                // sauf si une discussion s'en sert encore (elle retomberait sur un fond uni).
                onLongClick = retirer.takeIf { fond.id in presents && enCours == null },
                libelleAppuiLong = if (fond.id in presents) libelleRetirer else null,
            ) {
                AsyncImage(
                    model = if (fond.id in presents) ChatPhotos.file(context, fichier) else FondsEnLigne.miniature(fond),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                when {
                    enCours == fond.id -> Box(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center,
                    ) { FindayLoader(size = 22.dp) }
                    fond.id !in presents -> Icon(
                        Icons.Outlined.CloudDownload,
                        null,
                        tint = FindayTheme.colors.onPhoto,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp).size(16.dp),
                    )
                }
            }
        }
    }
    if (echec) {
        Text(stringResource(R.string.msg_style_en_ligne_echec), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
}

/** Choix « aucune couleur » suivi des pastilles du réglage d'Apparence. */
@Composable
private fun ColorRow(selected: Accent?, noneLabel: String, onPick: (Accent?) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(selected = selected == null, onClick = { onPick(null) }, label = { Text(noneLabel) })
        Accent.entries.forEach { accent ->
            AccentDisk(accent = accent, selected = selected == accent, label = accentName(accent), onClick = { onPick(accent) })
        }
    }
}

@Composable
private fun SheetLabel(text: String) {
    Text(text, style = SectionLabelStyle, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp).semantics { heading() })
}

/**
 * Feuille de personnalisation : chaque choix s'applique aussitôt.
 * [onApplyAll] et [onReset] sont absents quand on règle le style commun.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatStyleSheet(
    style: ChatStyle,
    title: String,
    onChange: (ChatStyle) -> Unit,
    onDismiss: () -> Unit,
    onApplyAll: (() -> Unit)? = null,
    onReset: (() -> Unit)? = null,
) {
    val haptics = rememberHaptics()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var echec by remember { mutableStateOf(false) }
    // La copie de la photo finit après coup : on repart du style du moment.
    val actuel by rememberUpdatedState(style)
    val choix: (ChatStyle) -> Unit = {
        haptics.tap()
        onChange(it)
    }
    val choixPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val nom = ChatPhotos.import(context, uri)
                echec = nom == null
                if (nom != null) choix(actuel.copy(background = ChatBackground.PHOTO, photo = nom))
            }
        }
    }
    val ouvrirGalerie: () -> Unit = {
        runCatching { choixPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            .onFailure { echec = true }
    }
    // Valeurs suivies pendant le glissement, enregistrées au relâchement.
    var voile by remember(style.dim) { mutableFloatStateOf(style.dim) }
    var flou by remember(style.blur) { mutableFloatStateOf(style.blur) }
    val reglages by remember { context.app.prefs.settings }.collectAsStateWithLifecycle(Settings())
    val commune = reglages.conversationZoom
    var taille by remember(style.textScale, commune) { mutableFloatStateOf(style.textScale ?: commune) }
    // En fermant, les anciennes photos de fond sont effacées.
    val fermer: () -> Unit = {
        onDismiss()
        val app = context.applicationContext
        // Portée de l'application : la feuille disparaît avant la fin du nettoyage.
        context.app.scope.launch { ChatPhotos.prune(app, context.app.prefs.usedChatPhotos()) }
    }

    ModalBottomSheet(onDismissRequest = fermer) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            ChatColors(style.bubble, style.received) {
                Box(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface)) {
                    // Le voile suit le curseur sans relancer le fondu à chaque pas.
                    Crossfade(style.copy(dim = ChatStyle.DIM_DEFAULT, blur = 0f), Modifier.matchParentSize(), tween(220), label = "apercu") {
                        ChatBackdrop(it.copy(dim = voile, blur = flou), Modifier.fillMaxSize())
                    }
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val couleurs = FindayTheme.colors
                        val forme = RoundedCornerShape(18.dp)
                        val base = MaterialTheme.typography.bodyLarge
                        val texte = base.copy(fontSize = base.fontSize * taille, lineHeight = base.lineHeight * taille)
                        Box(Modifier.clip(forme).background(couleurs.bubbleReceived).padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Text(stringResource(R.string.msg_style_sample_in), color = couleurs.onBubbleReceived, style = texte)
                        }
                        Box(Modifier.align(Alignment.End).clip(forme).background(couleurs.bubbleSent).padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Text(stringResource(R.string.msg_style_sample_out), color = couleurs.onBubbleSent, style = texte)
                        }
                    }
                }
            }

            SheetLabel(stringResource(R.string.msg_style_color))
            ColorRow(style.bubble, stringResource(R.string.msg_style_default)) { choix(style.copy(bubble = it)) }
            SheetLabel(stringResource(R.string.msg_style_color_received))
            ColorRow(style.received, stringResource(R.string.msg_style_neutral)) { choix(style.copy(received = it)) }

            SheetLabel(stringResource(R.string.msg_style_background))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChatBackground.entries.filter { !it.illustration }.forEach { fond ->
                    FilterChip(
                        selected = style.background == fond,
                        onClick = {
                            if (fond == ChatBackground.PHOTO && style.photo.isEmpty()) ouvrirGalerie() else choix(style.copy(background = fond))
                        },
                        label = { Text(stringResource(fond.label())) },
                    )
                }
            }
            if (style.background == ChatBackground.PHOTO) {
                TextButton(onClick = ouvrirGalerie) { Text(stringResource(R.string.msg_style_photo_change)) }
                val libelle = stringResource(R.string.msg_style_dim)
                Text(libelle, style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = voile,
                    onValueChange = { voile = it },
                    onValueChangeFinished = { onChange(style.copy(dim = voile)) },
                    valueRange = ChatStyle.DIM_RANGE,
                    modifier = Modifier.semantics { contentDescription = libelle },
                )
                // Android ne sait flouter une image qu'à partir de la version 12.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val libelleFlou = stringResource(R.string.msg_style_flou)
                    Text(libelleFlou, style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = flou,
                        onValueChange = { flou = it },
                        onValueChangeFinished = { onChange(style.copy(blur = flou)) },
                        valueRange = ChatStyle.BLUR_RANGE,
                        modifier = Modifier.semantics { contentDescription = libelleFlou },
                    )
                }
            }
            if (echec) {
                Text(stringResource(R.string.msg_style_photo_failed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }

            // Illustrations dessinées sur le téléphone, prêtes sans téléchargement.
            SheetLabel(stringResource(R.string.msg_style_illustrations))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChatBackground.entries.filter { it.illustration }.forEach { fond ->
                    Vignette(
                        nom = stringResource(fond.label()),
                        choisie = style.background == fond,
                        onClick = { choix(style.copy(background = fond)) },
                    ) {
                        Box(Modifier.fillMaxSize().chatBackground(style.copy(background = fond)))
                    }
                }
            }

            SheetLabel(stringResource(R.string.msg_style_en_ligne))
            FondsEnLigneSection(style) { fichier -> choix(actuel.copy(background = ChatBackground.PHOTO, photo = fichier)) }

            if (style.background.motif) {
                SheetLabel(stringResource(R.string.msg_style_pattern))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(false to R.string.msg_style_pattern_soft, true to R.string.msg_style_pattern_medium).forEach { (fort, nom) ->
                        FilterChip(
                            selected = style.strongPattern == fort,
                            onClick = { choix(style.copy(strongPattern = fort)) },
                            label = { Text(stringResource(nom)) },
                        )
                    }
                }
            }

            SheetLabel(stringResource(R.string.msg_style_text_size))
            val libelleTaille = stringResource(R.string.msg_style_text_size)
            Slider(
                value = taille,
                onValueChange = { taille = it },
                onValueChangeFinished = { onChange(style.copy(textScale = taille)) },
                valueRange = ChatStyle.TEXT_RANGE,
                modifier = Modifier.semantics { contentDescription = libelleTaille },
            )
            if (style.textScale != null) {
                TextButton(onClick = { choix(style.copy(textScale = null)) }) { Text(stringResource(R.string.msg_style_text_common)) }
            }

            if (onApplyAll != null) {
                TextButton(onClick = onApplyAll, modifier = Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.msg_style_apply_all)) }
            }
            if (onReset != null) TextButton(onClick = onReset) { Text(stringResource(R.string.msg_style_reset)) }
        }
    }
}
