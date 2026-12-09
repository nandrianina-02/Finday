package com.finday.app.ui.enregistrements

import android.content.ClipData
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.db.Enregistrement
import com.finday.app.core.enregistrement.TypeEnregistrement
import com.finday.app.core.enregistrement.filtrerEnregistrements
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.util.Dates
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.ui.navigation.LocalNavigator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Page « Enregistrements » : les appels enregistrés par Finday, du plus récent
 * au plus ancien, avec lecture intégrée, partage, copie et suppression. Les
 * fichiers restent sur le téléphone. [numero] restreint la liste aux appels
 * d'un correspondant (accès depuis le détail d'un appel).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnregistrementsScreen(numero: String? = null) {
    val context = LocalContext.current
    val container = context.app
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val snackbar = remember { SnackbarHostState() }
    val tous by remember { container.db.enregistrements().observeTous() }.collectAsStateWithLifecycle(null)

    var recherche by remember { mutableStateOf(false) }
    var requete by remember { mutableStateOf("") }
    var filtreNumero by remember { mutableStateOf(numero) }
    var ouvert by remember { mutableStateOf<Long?>(null) }
    var aSupprimer by remember { mutableStateOf<Enregistrement?>(null) }
    var aCopier by remember { mutableStateOf<Enregistrement?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(recherche) { if (recherche) runCatching { focus.requestFocus() } }

    val copier = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/mp4")) { uri ->
        val e = aCopier
        aCopier = null
        if (uri != null && e != null) {
            scope.launch {
                val ok = container.enregistreur.copierVers(e, uri)
                snackbar.showSnackbar(context.getString(if (ok) R.string.enreg_copie_ok else R.string.enreg_copie_echec))
            }
        }
    }

    val liste = tous?.let { l ->
        val base = filtreNumero?.takeIf { it.isNotBlank() }?.let { n ->
            val cle = PhoneNumbers.key(n)
            l.filter { PhoneNumbers.key(it.numero) == cle }
        } ?: l
        filtrerEnregistrements(base, requete)
    }

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    if (recherche) {
                        TextField(
                            value = requete,
                            onValueChange = { requete = it.take(60) },
                            placeholder = { Text(stringResource(R.string.enreg_recherche)) },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    } else {
                        Text(stringResource(R.string.enreg_titre), modifier = Modifier.semantics { heading() })
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { navigator.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) }
                },
                actions = {
                    IconButton(onClick = {
                        if (recherche) requete = ""
                        recherche = !recherche
                    }) {
                        Icon(
                            if (recherche) Icons.Rounded.Close else Icons.Rounded.Search,
                            stringResource(if (recherche) R.string.enreg_fermer_recherche else R.string.enreg_rechercher),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
            )
        },
    ) { padding ->
        SheetBox(Modifier.padding(padding).padding(bottom = 6.dp).fillMaxSize()) {
            when {
                liste == null -> androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { FindayLoader() }
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) {
                    if (!filtreNumero.isNullOrBlank()) {
                        item(key = "filtre") {
                            Column(Modifier.animateItem()) {
                                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        stringResource(R.string.enreg_filtre_numero, PhoneNumbers.pretty(filtreNumero)),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { filtreNumero = null }) { Text(stringResource(R.string.enreg_tout_afficher)) }
                                }
                                ListDivider()
                            }
                        }
                    }
                    if (liste.isEmpty()) {
                        item(key = "vide") {
                            val filtre = requete.isNotBlank() || !filtreNumero.isNullOrBlank()
                            EmptyState(
                                icon = if (filtre) Icons.Rounded.Search else Icons.Rounded.Mic,
                                title = stringResource(if (filtre) R.string.enreg_aucun_resultat else R.string.enreg_vide_titre),
                                text = if (filtre) null else stringResource(R.string.enreg_vide_texte),
                            )
                        }
                    }
                    items(liste, key = { it.id }) { e ->
                        LigneEnregistrement(
                            e = e,
                            ouvert = ouvert == e.id,
                            onToggle = { haptics.tap(); ouvert = if (ouvert == e.id) null else e.id },
                            onPartager = {
                                scope.launch {
                                    val uri = container.enregistreur.uriPartage(e)
                                    if (uri == null) {
                                        snackbar.showSnackbar(context.getString(R.string.enreg_partage_echec))
                                    } else {
                                        val envoi = Intent(Intent.ACTION_SEND)
                                            .setType("audio/mp4")
                                            .putExtra(Intent.EXTRA_STREAM, uri)
                                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        envoi.clipData = ClipData.newRawUri("", uri)
                                        runCatching { context.startActivity(Intent.createChooser(envoi, context.getString(R.string.enreg_partage_titre))) }
                                    }
                                }
                            },
                            onCopier = { aCopier = e; runCatching { copier.launch(nomProposeDeCopie(e)) } },
                            onSupprimer = { aSupprimer = e },
                            onErreur = { scope.launch { snackbar.showSnackbar(context.getString(R.string.enreg_introuvable)) } },
                            modifier = Modifier.animateItem().revealOnScroll(),
                        )
                    }
                }
            }
        }
    }

    aSupprimer?.let { e ->
        ConfirmDialog(
            title = stringResource(R.string.enreg_supprimer_titre),
            text = stringResource(R.string.enreg_supprimer_texte),
            confirmLabel = stringResource(R.string.enreg_supprimer),
            onConfirm = {
                aSupprimer = null
                if (ouvert == e.id) ouvert = null
                haptics.reject()
                scope.launch {
                    container.enregistreur.supprimer(e)
                    snackbar.showSnackbar(context.getString(R.string.enreg_supprime))
                }
            },
            onDismiss = { aSupprimer = null },
        )
    }
}

private fun nomProposeDeCopie(e: Enregistrement): String =
    com.finday.app.core.enregistrement.nomFichierEnregistrement(e.debut)

@Composable
private fun LigneEnregistrement(
    e: Enregistrement,
    ouvert: Boolean,
    onToggle: () -> Unit,
    onPartager: () -> Unit,
    onCopier: () -> Unit,
    onSupprimer: () -> Unit,
    onErreur: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val type = TypeEnregistrement.de(e.type)
    val numeroAffiche = if (type.internet || e.numero.isBlank()) null else PhoneNumbers.pretty(e.numero).takeIf { it != e.nom }
    val libelleType = stringResource(
        when (type) {
            TypeEnregistrement.GSM_MICRO -> R.string.enreg_type_gsm
            TypeEnregistrement.INTERNET_DEUX_VOIX -> R.string.enreg_type_internet
            TypeEnregistrement.INTERNET_PARTIEL -> R.string.enreg_type_partiel
        },
    )
    val sens = stringResource(if (e.sortant) R.string.enreg_sortant else R.string.enreg_entrant)
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (type.internet) Icons.Rounded.Language else Icons.Rounded.PhoneInTalk,
                null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f)) {
                Text(e.nom, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(numeroAffiche, Dates.full(e.debut)).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "$sens · $libelleType",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(Dates.duration(e.dureeSecondes), style = MaterialTheme.typography.bodyMedium)
                Text(
                    Formatter.formatShortFileSize(context, e.taille),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        AnimatedVisibility(
            visible = ouvert,
            enter = expandVertically(tween(220)) + fadeIn(tween(220)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(150)),
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 62.dp, end = 12.dp, bottom = 8.dp)) {
                Lecteur(e, onErreur)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ActionTexte(Icons.Rounded.Share, stringResource(R.string.enreg_partager), onPartager)
                    ActionTexte(Icons.Rounded.SaveAlt, stringResource(R.string.enreg_copier), onCopier)
                    ActionTexte(Icons.Rounded.Delete, stringResource(R.string.enreg_supprimer), onSupprimer)
                }
            }
        }
        ListDivider(inset = true)
    }
}

@Composable
private fun ActionTexte(icone: androidx.compose.ui.graphics.vector.ImageVector, libelle: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 10.dp)) {
        Icon(icone, null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(libelle)
    }
}

/**
 * Lecteur d'un enregistrement : lecture, pause et barre de progression sur
 * lesquelles on peut glisser. Le MediaPlayer naît au premier toucher et est
 * libéré quand la ligne se referme.
 */
@Composable
private fun Lecteur(e: Enregistrement, onErreur: () -> Unit) {
    val context = LocalContext.current
    val depot = context.app.enregistreur
    var lecteur by remember { mutableStateOf<MediaPlayer?>(null) }
    var pret by remember { mutableStateOf(false) }
    var enLecture by remember { mutableStateOf(false) }
    var position by remember { mutableIntStateOf(0) }
    var dureeLecteur by remember { mutableIntStateOf(0) }
    val total = (if (dureeLecteur > 0) dureeLecteur else (e.dureeSecondes * 1000L).toInt()).coerceAtLeast(1)

    DisposableEffect(e.id) {
        onDispose {
            lecteur?.release()
            lecteur = null
        }
    }
    LaunchedEffect(enLecture) {
        while (enLecture) {
            position = lecteur?.currentPosition ?: 0
            delay(200)
        }
    }

    fun echec() {
        lecteur?.release()
        lecteur = null
        pret = false
        enLecture = false
        onErreur()
    }

    fun basculer() {
        val l = lecteur
        if (l != null) {
            if (!pret) return
            if (enLecture) {
                l.pause()
                enLecture = false
            } else {
                l.start()
                enLecture = true
            }
            return
        }
        val nouveau = MediaPlayer()
        try {
            nouveau.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            nouveau.setDataSource(context, depot.uriLecture(e))
            nouveau.setOnPreparedListener {
                dureeLecteur = it.duration
                it.start()
                pret = true
                enLecture = true
            }
            nouveau.setOnCompletionListener {
                enLecture = false
                position = 0
                it.seekTo(0)
            }
            nouveau.setOnErrorListener { _, _, _ ->
                echec()
                true
            }
            lecteur = nouveau
            nouveau.prepareAsync()
        } catch (ex: Exception) {
            nouveau.release()
            lecteur = null
            onErreur()
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { basculer() }) {
            Icon(
                if (enLecture) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                stringResource(if (enLecture) R.string.enreg_pause else R.string.enreg_lire),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = position.coerceIn(0, total).toFloat(),
            onValueChange = {
                position = it.toInt()
                lecteur?.seekTo(it.toInt())
            },
            valueRange = 0f..total.toFloat(),
            enabled = pret,
            modifier = Modifier.weight(1f),
        )
        Text(
            Dates.chrono((position / 1000).toLong()) + " / " + Dates.chrono((total / 1000).toLong()),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, end = 4.dp),
        )
    }
}
