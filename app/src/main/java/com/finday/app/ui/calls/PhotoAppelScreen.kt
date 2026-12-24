package com.finday.app.ui.calls

import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.appel.FiltrePhoto
import com.finday.app.core.appel.FondPhotoAppel
import com.finday.app.core.appel.PhotoResolue
import com.finday.app.core.appel.PhotosAppel
import com.finday.app.core.appel.ReglagePhotoAppel
import com.finday.app.core.appel.RenduPhoto
import com.finday.app.core.appel.flouDisponible
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.SettingRow
import com.finday.app.core.ui.SwitchRow
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.ui.settings.SectionScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Photo en plein écran à l'appel entrant. Sans [cle] : page générale (photo du
 * contact pour tous, son rendu, réglages par correspondant). Avec une clé
 * (« tel:… » ou « net:… ») : réglage propre à ce correspondant.
 */
@Composable
fun PhotoAppelScreen(cle: String?, nom: String?) {
    if (cle.isNullOrBlank()) PageGenerale() else Editeur(cle, nom)
}

@Composable
private fun libelleFiltre(f: FiltrePhoto): String = stringResource(
    when (f) {
        FiltrePhoto.AUCUN -> R.string.photo_appel_filtre_aucun
        FiltrePhoto.NOIR_BLANC -> R.string.photo_appel_filtre_nb
        FiltrePhoto.SEPIA -> R.string.photo_appel_filtre_sepia
        FiltrePhoto.CHAUD -> R.string.photo_appel_filtre_chaud
        FiltrePhoto.FROID -> R.string.photo_appel_filtre_froid
        FiltrePhoto.VIF -> R.string.photo_appel_filtre_vif
        FiltrePhoto.CONTRASTE -> R.string.photo_appel_filtre_contraste
    },
)

/** Photo du contact rattaché à une clé : par le numéro, ou par le numéro connu du compte Internet. */
@Composable
private fun photoContactPour(cle: String): String? {
    val context = LocalContext.current
    val numero = remember(cle) {
        when {
            cle.startsWith("tel:") -> cle.removePrefix("tel:")
            cle.startsWith("net:") -> runCatching {
                val id = cle.removePrefix("net:")
                context.app.internet.contactsInternet.value.values.firstOrNull { it.utilisateurId == id }?.numero
            }.getOrNull()
            else -> null
        }
    }
    return rememberContactFor(numero)?.photoUri
}

@Composable
private fun PageGenerale() {
    val context = LocalContext.current
    val container = context.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val snackbar = remember { SnackbarHostState() }
    val reglages by remember { PhotosAppel.reglages(context) }.collectAsStateWithLifecycle()
    val favoris by remember { container.contacts.favorites() }.collectAsStateWithLifecycle(emptyList())
    // Aperçu du rendu général sur un vrai visage : le premier favori qui a une photo.
    val exemple = favoris.firstOrNull { it.photoUri != null }
    var rendu by remember(reglages.defaut) { mutableStateOf(reglages.defaut) }
    val sansNumero = stringResource(R.string.photo_appel_sans_numero)
    val retire = stringResource(R.string.photo_appel_retire)

    val choisirContact = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val id = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.query(uri, arrayOf(ContactsContract.Contacts._ID), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getLong(0) else null
                    }
                }.getOrNull()
            }
            val detail = id?.let { container.contacts.detail(it) }
            val numero = detail?.phones?.let { p -> (p.firstOrNull { it.isPrimary } ?: p.firstOrNull())?.number }
            val cle = PhotosAppel.cleTelephone(numero)
            if (detail == null || cle == null) {
                snackbar.showSnackbar(sansNumero)
            } else {
                nav.photoAppel(cle, detail.name)
            }
        }
    }

    SectionScaffold(stringResource(R.string.photo_appel_titre), snackbar) {
        item {
            SwitchRow(
                title = stringResource(R.string.photo_appel_tous),
                subtitle = stringResource(R.string.photo_appel_tous_texte),
                checked = reglages.pleinEcran,
                icon = Icons.Outlined.Wallpaper,
                onChange = { v -> scope.launch { PhotosAppel.activerPleinEcran(context, v) } },
            )
        }
        if (reglages.pleinEcran) {
            item { SectionHeader(stringResource(R.string.photo_appel_rendu_defaut)) }
            item {
                Apercu(
                    photo = exemple?.photoUri?.let { PhotoResolue(null, it, rendu) },
                    nom = exemple?.name ?: stringResource(R.string.photo_appel_apercu),
                )
            }
            item {
                ReglagesRendu(
                    rendu = rendu,
                    onChange = { rendu = it },
                    onFini = { scope.launch { PhotosAppel.changerDefaut(context, rendu) } },
                )
            }
        }
        item { ListDivider() }
        item { SectionHeader(stringResource(R.string.photo_appel_personnalises)) }
        val perso = reglages.parCorrespondant.entries.sortedBy { it.value.nom.lowercase() }
        if (perso.isEmpty()) {
            item { Note(stringResource(R.string.photo_appel_aucun_perso)) }
        }
        perso.forEach { (cle, r) ->
            item(key = cle) {
                val titre = r.nom.ifBlank {
                    if (cle.startsWith("net:")) stringResource(R.string.photo_appel_compte_internet) else PhoneNumbers.pretty(cle.removePrefix("tel:"))
                }
                val source = stringResource(if (r.fichier != null) R.string.photo_appel_source_choisie else R.string.photo_appel_source_contact)
                SettingRow(
                    title = titre,
                    subtitle = source + " · " + libelleFiltre(r.rendu.filtre),
                    icon = if (cle.startsWith("net:")) Icons.Outlined.Language else Icons.Outlined.AccountCircle,
                    onClick = { nav.photoAppel(cle, r.nom.ifBlank { null }) },
                    trailing = {
                        IconButton(onClick = {
                            haptics.reject()
                            scope.launch {
                                PhotosAppel.retirer(context, cle)
                                snackbar.showSnackbar(retire)
                            }
                        }) {
                            Icon(Icons.Outlined.Delete, stringResource(R.string.photo_appel_retirer))
                        }
                    },
                )
            }
        }
        item {
            SettingRow(
                title = stringResource(R.string.photo_appel_ajouter),
                icon = Icons.Outlined.PersonAdd,
                onClick = { runCatching { choisirContact.launch(null) } },
            )
        }
        item { Note(stringResource(R.string.photo_appel_note)) }
    }
}

@Composable
private fun Editeur(cle: String, nom: String?) {
    val context = LocalContext.current
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val snackbar = remember { SnackbarHostState() }
    val existant = remember(cle) { PhotosAppel.reglages(context).value.parCorrespondant[cle] }
    val defaut = remember { PhotosAppel.reglages(context).value.defaut }
    var reglage by remember(cle) {
        mutableStateOf(existant ?: ReglagePhotoAppel(rendu = defaut, nom = nom.orEmpty()))
    }
    val photoContact = photoContactPour(cle)
    val titre = nom?.takeIf { it.isNotBlank() } ?: reglage.nom.ifBlank {
        if (cle.startsWith("net:")) stringResource(R.string.photo_appel_compte_internet) else PhoneNumbers.pretty(cle.removePrefix("tel:"))
    }

    // Photos copiées pendant la visite : celles qui ne sont pas enregistrées sont effacées en partant.
    val importees = remember { mutableListOf<String>() }
    var enregistre by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            if (!enregistre) importees.forEach { n -> runCatching { PhotosAppel.fichier(context, n).delete() } }
        }
    }

    val illisible = stringResource(R.string.photo_appel_illisible)
    val sansPhoto = stringResource(R.string.photo_appel_sans_photo)
    val ok = stringResource(R.string.photo_appel_enregistre)
    val retire = stringResource(R.string.photo_appel_retire)
    val choisirPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val fichier = PhotosAppel.importer(context, uri)
            if (fichier == null) {
                snackbar.showSnackbar(illisible)
            } else {
                // Une photo choisie puis remplacée avant d'enregistrer n'a plus de raison d'exister.
                reglage.fichier?.takeIf { it in importees }?.let { ancien ->
                    importees.remove(ancien)
                    PhotosAppel.effacerFichier(context, ancien)
                }
                importees += fichier
                reglage = reglage.copy(fichier = fichier)
            }
        }
    }

    val apercu = when {
        reglage.fichier != null -> PhotoResolue(reglage.fichier, null, reglage.rendu)
        photoContact != null -> PhotoResolue(null, photoContact, reglage.rendu)
        else -> null
    }

    SectionScaffold(stringResource(R.string.photo_appel_contact), snackbar) {
        item { Apercu(apercu, titre) }
        item { SectionHeader(stringResource(R.string.photo_appel_source)) }
        item {
            SettingRow(
                title = stringResource(R.string.photo_appel_choisir_photo),
                subtitle = stringResource(R.string.photo_appel_choisir_photo_texte),
                icon = Icons.Outlined.PhotoLibrary,
                onClick = {
                    runCatching { choisirPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                },
                trailing = if (reglage.fichier != null) {
                    { Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary) }
                } else {
                    null
                },
            )
        }
        item {
            SettingRow(
                title = stringResource(R.string.photo_appel_photo_contact),
                subtitle = if (photoContact == null) stringResource(R.string.photo_appel_photo_contact_absente) else null,
                icon = Icons.Outlined.AccountCircle,
                enabled = photoContact != null,
                onClick = { reglage = reglage.copy(fichier = null) },
                trailing = if (reglage.fichier == null && photoContact != null) {
                    { Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary) }
                } else {
                    null
                },
            )
        }
        item { ListDivider() }
        item {
            ReglagesRendu(
                rendu = reglage.rendu,
                onChange = { reglage = reglage.copy(rendu = it) },
                onFini = {},
            )
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            ) {
                if (existant != null) {
                    OutlinedButton(onClick = {
                        haptics.reject()
                        scope.launch {
                            PhotosAppel.retirer(context, cle)
                            enregistre = true
                            importees.forEach { PhotosAppel.effacerFichier(context, it) }
                            Toast.makeText(context, retire, Toast.LENGTH_SHORT).show()
                            nav.back()
                        }
                    }) { Text(stringResource(R.string.photo_appel_retirer)) }
                }
                Button(onClick = {
                    if (reglage.fichier == null && photoContact == null) {
                        scope.launch { snackbar.showSnackbar(sansPhoto) }
                        return@Button
                    }
                    haptics.confirm()
                    scope.launch {
                        val aGarder = reglage.copy(nom = reglage.nom.ifBlank { nom.orEmpty() })
                        PhotosAppel.enregistrer(context, cle, aGarder)
                        enregistre = true
                        importees.filter { it != aGarder.fichier }.forEach { PhotosAppel.effacerFichier(context, it) }
                        Toast.makeText(context, ok, Toast.LENGTH_SHORT).show()
                        nav.back()
                    }
                }) { Text(stringResource(R.string.photo_appel_enregistrer)) }
            }
        }
        item { Note(stringResource(R.string.photo_appel_note)) }
    }
}

/** Filtre, flou et assombrissement. [onFini] : fin d'un glissement de curseur ou choix d'un filtre. */
@Composable
private fun ReglagesRendu(rendu: RenduPhoto, onChange: (RenduPhoto) -> Unit, onFini: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.photo_appel_filtre),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(FiltrePhoto.entries.toList()) { f ->
                FilterChip(
                    selected = f == rendu.filtre,
                    onClick = {
                        onChange(rendu.copy(filtre = f))
                        onFini()
                    },
                    label = { Text(libelleFiltre(f)) },
                    leadingIcon = if (f == rendu.filtre) {
                        { Icon(Icons.Rounded.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
                    } else {
                        null
                    },
                )
            }
        }
        if (flouDisponible) {
            Curseur(
                titre = stringResource(R.string.photo_appel_flou),
                aide = null,
                valeur = rendu.flou,
                bornes = PhotosAppel.FLOU,
                texte = stringResource(R.string.photo_appel_flou_valeur, rendu.flou.toInt()),
                onChange = { onChange(rendu.copy(flou = it)) },
                onFini = onFini,
            )
        }
        Curseur(
            titre = stringResource(R.string.photo_appel_assombrir),
            aide = stringResource(R.string.photo_appel_assombrir_texte),
            valeur = rendu.assombrir,
            bornes = PhotosAppel.ASSOMBRIR,
            // Unité et espace avant « % » selon la langue (« 50 % » en français, « 50% » en anglais).
            texte = stringResource(R.string.photo_appel_assombrir_valeur, (rendu.assombrir * 100).toInt()),
            onChange = { onChange(rendu.copy(assombrir = it)) },
            onFini = onFini,
        )
    }
}

@Composable
private fun Curseur(
    titre: String,
    aide: String?,
    valeur: Float,
    bornes: ClosedFloatingPointRange<Float>,
    texte: String,
    onChange: (Float) -> Unit,
    onFini: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(titre, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(texte, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (aide != null) {
            Text(aide, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(value = valeur.coerceIn(bornes), onValueChange = onChange, valueRange = bornes, onValueChangeFinished = onFini)
    }
}

/** Aperçu façon écran d'appel entrant, au format d'un téléphone. */
@Composable
private fun Apercu(photo: PhotoResolue?, nom: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .width(200.dp)
                .aspectRatio(9f / 16f)
                .clip(RoundedCornerShape(18.dp))
                .background(FindayTheme.colors.callBackground),
        ) {
            if (photo != null) FondPhotoAppel(photo)
            val encre = if (photo != null) FindayTheme.colors.onPhoto else MaterialTheme.colorScheme.onSurface
            val secondaire = if (photo != null) FindayTheme.colors.onPhoto.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
            Column(Modifier.fillMaxSize().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(18.dp))
                Text(stringResource(R.string.photo_appel_apercu_statut), style = MaterialTheme.typography.labelMedium, color = secondaire)
                Spacer(Modifier.height(10.dp))
                Text(
                    nom,
                    style = MaterialTheme.typography.titleMedium,
                    color = encre,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    BoutonFactice(Icons.Rounded.CallEnd, FindayTheme.colors.callDecline)
                    BoutonFactice(Icons.Rounded.Call, FindayTheme.colors.callAccept)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun BoutonFactice(icone: androidx.compose.ui.graphics.vector.ImageVector, fond: Color) {
    Box(Modifier.size(36.dp).clip(CircleShape).background(fond), contentAlignment = Alignment.Center) {
        Icon(icone, null, tint = FindayTheme.colors.onColorFill, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun Note(texte: String) {
    Text(
        texte,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
    )
}
