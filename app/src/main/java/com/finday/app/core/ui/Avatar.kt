package com.finday.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.util.PhoneNumbers

enum class AvatarKind { PERSON, SERVICE, GROUP }

/**
 * Avatar rond (CDC 14.1) : photo du contact, sinon initiale sur une teinte
 * stable dérivée de [key] (le même interlocuteur garde toujours sa couleur),
 * sinon pictogramme pour un numéro inconnu, un service ou un groupe.
 */
@Composable
fun Avatar(
    name: String?,
    key: String?,
    photoUri: String? = null,
    size: Dp = 44.dp,
    kind: AvatarKind = AvatarKind.PERSON,
    modifier: Modifier = Modifier,
) {
    val palette = FindayTheme.colors.avatarPalette
    val teinte = remember(key, palette) {
        val h = (key ?: name ?: "").hashCode()
        palette[Math.floorMod(h, palette.size)]
    }
    val initiale = remember(name) { PhoneNumbers.initial(name) }
    // Taille de l'initiale tirée du diamètre, pas de l'échelle du texte : avec la taille du
    // texte d'Android et celle de Finday cumulées, une initiale en sp débordait du disque.
    val tailleInitiale = with(LocalDensity.current) { (size * 0.42f).toSp() }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(teinte),
        contentAlignment = Alignment.Center,
    ) {
        when {
            kind == AvatarKind.GROUP -> Icon(Icons.Rounded.Groups, null, tint = FindayTheme.colors.onColorFill, modifier = Modifier.size(size * 0.55f))
            initiale.isNotEmpty() && kind == AvatarKind.PERSON || initiale.isNotEmpty() && photoUri == null && kind != AvatarKind.SERVICE ->
                Text(
                    initiale,
                    color = FindayTheme.colors.onColorFill,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = tailleInitiale,
                )
            kind == AvatarKind.SERVICE -> Icon(Icons.Rounded.Storefront, null, tint = FindayTheme.colors.onColorFill, modifier = Modifier.size(size * 0.5f))
            else -> Icon(Icons.Rounded.Person, null, tint = FindayTheme.colors.onColorFill, modifier = Modifier.size(size * 0.58f))
        }
        if (photoUri != null) {
            AsyncImage(
                model = photoUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size).clip(CircleShape),
            )
        }
    }
}
