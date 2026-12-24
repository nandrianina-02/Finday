package com.finday.app.ui.qr

import android.Manifest
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.system.Perms
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FullScreenLoader
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.PermissionRequest
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.ui.rememberPermissionState
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.data.contacts.ContactDetail
import com.finday.app.data.contacts.ContactDraft
import com.finday.app.data.contacts.PendingContact
import com.finday.app.ui.contacts.BackIcon
import com.finday.app.ui.contacts.avatarKey
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.ui.navigation.Routes
import com.finday.app.unichat.CompteFinday
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * QR code de contact. [scan] : lecture par la caméra puis ajout au
 * répertoire ; sinon « Mon QR code », la fiche « Moi » du téléphone ou, à
 * défaut, un contact au choix.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrScreen(scan: Boolean) {
    val nav = LocalNavigator.current
    Scaffold(
        containerColor = FindayTheme.colors.frame,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(if (scan) R.string.contact_qr_scan else R.string.contact_qr_mine),
                        modifier = Modifier.semantics { heading() },
                    )
                },
                navigationIcon = { BackIcon { nav.back() } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
            )
        },
    ) { padding ->
        SheetBox(Modifier.padding(padding).padding(bottom = 6.dp).fillMaxSize()) {
            if (scan) Scanner() else MonQr()
        }
    }
}

/** Lecture d'un QR code de contact par la caméra arrière. */
@Composable
private fun Scanner() {
    val nav = LocalNavigator.current
    val haptics = rememberHaptics()
    // Demandée seulement ici, au moment où la caméra sert (CDC 2).
    val camera = rememberPermissionState(arrayOf(Manifest.permission.CAMERA))
    var lu by remember { mutableStateOf<String?>(null) }

    if (!camera.granted) {
        PermissionRequest(
            icon = Icons.Rounded.PhotoCamera,
            title = stringResource(R.string.contact_qr_camera_title),
            text = stringResource(R.string.contact_qr_camera_text),
            state = camera,
        )
        return
    }

    Box(Modifier.fillMaxSize()) {
        // La caméra s'arrête pendant la confirmation, puis reprend si l'on rescanne.
        if (lu == null) {
            CameraQr(onRead = { texte ->
                haptics.confirm()
                lu = texte
            })
        }
        Viseur(Modifier.fillMaxSize())
        Text(
            stringResource(R.string.contact_qr_aim),
            style = MaterialTheme.typography.bodyMedium,
            color = FindayTheme.colors.onPhoto,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp, start = 24.dp, end = 24.dp),
        )
    }

    lu?.let { texte ->
        val brouillon = remember(texte) { draftFromQr(texte) }
        // Le QR d'un compte Finday (Paramètres, messagerie Internet) ouvre la discussion, pas l'éditeur de contact.
        val compte = remember(texte) { CompteFinday.pseudoDepuisQr(texte) }
        if (compte != null) {
            DialogueCompteQr(pseudo = compte, onRescan = { lu = null })
        } else if (brouillon == null) {
            AlertDialog(
                onDismissRequest = { lu = null },
                title = { Text(stringResource(R.string.contact_qr_not_contact)) },
                text = { Text(texte.take(300)) },
                confirmButton = { TextButton(onClick = { lu = null }) { Text(stringResource(R.string.contact_qr_again)) } },
            )
        } else {
            AlertDialog(
                onDismissRequest = { lu = null },
                title = { Text(stringResource(R.string.contact_qr_found)) },
                text = { ResumeBrouillon(brouillon) },
                confirmButton = {
                    TextButton(onClick = {
                        // L'éditeur s'ouvre prérempli : l'utilisateur vérifie avant d'enregistrer.
                        PendingContact.put(brouillon)
                        nav.controller.navigate("contact_edit?id=-1&number=") {
                            popUpTo(Routes.QR) { inclusive = true }
                        }
                    }) { Text(stringResource(R.string.common_add_contact)) }
                },
                dismissButton = { TextButton(onClick = { lu = null }) { Text(stringResource(R.string.contact_qr_again)) } },
            )
        }
    }
}

@Composable
private fun ResumeBrouillon(d: ContactDraft) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        val nom = listOf(d.givenName, d.familyName).filter { it.isNotBlank() }.joinToString(" ")
        if (nom.isNotBlank()) Text(nom, style = MaterialTheme.typography.titleMedium)
        d.phones.forEach { Text(it.number, style = MaterialTheme.typography.bodyMedium) }
        d.emails.forEach { Text(it.value, style = MaterialTheme.typography.bodyMedium) }
        if (d.organization.isNotBlank()) Text(d.organization, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Aperçu de la caméra et analyse des images. Le décodage tourne sur un fil
 * dédié et ne garde que la dernière image : l'aperçu reste fluide même sur
 * un téléphone d'entrée de gamme (CDC 19).
 */
@Composable
internal fun CameraQr(onRead: (String) -> Unit) {
    val context = LocalContext.current
    val cycle = LocalLifecycleOwner.current
    val surLecture by rememberUpdatedState(onRead)
    val vue = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }

    DisposableEffect(cycle) {
        val executeur = Executors.newSingleThreadExecutor()
        val fini = AtomicBoolean(false)
        val futur = ProcessCameraProvider.getInstance(context)
        var fournisseur: ProcessCameraProvider? = null
        futur.addListener({
            val p = runCatching { futur.get() }.getOrNull() ?: return@addListener
            fournisseur = p
            val apercu = Preview.Builder().build()
            apercu.setSurfaceProvider(vue.surfaceProvider)
            val lecteur = MultiFormatReader().apply {
                setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true))
            }
            val analyse = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analyse.setAnalyzer(executeur) { image ->
                val texte = if (fini.get()) null else decoder(lecteur, image)
                image.close()
                if (texte != null && fini.compareAndSet(false, true)) {
                    ContextCompat.getMainExecutor(context).execute { surLecture(texte) }
                }
            }
            runCatching {
                p.unbindAll()
                p.bindToLifecycle(cycle, CameraSelector.DEFAULT_BACK_CAMERA, apercu, analyse)
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            runCatching { fournisseur?.unbindAll() }
            executeur.shutdown()
        }
    }
    AndroidView(factory = { vue }, modifier = Modifier.fillMaxSize())
}

/** Plan de luminance de l'image (le seul utile à un QR code), décodé par ZXing. */
private fun decoder(lecteur: MultiFormatReader, image: ImageProxy): String? = runCatching {
    val plan = image.planes[0]
    val tampon = plan.buffer
    val donnees = ByteArray(tampon.remaining())
    tampon.get(donnees)
    val source = PlanarYUVLuminanceSource(donnees, plan.rowStride, image.height, 0, 0, image.width, image.height, false)
    try {
        lecteur.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
    } catch (_: NotFoundException) {
        null
    } finally {
        lecteur.reset()
    }
}.getOrNull()

/** Cadre de visée : coins arrondis et trait de lecture qui balaie doucement. */
@Composable
internal fun Viseur(modifier: Modifier) {
    val transition = rememberInfiniteTransition(label = "viseur")
    val balayage by transition.animateFloat(
        initialValue = 0.1f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse),
        label = "balayage",
    )
    val accent = MaterialTheme.colorScheme.primary
    // Lues hors du dessin : le thème n'est accessible qu'en composition.
    val couleurVoile = FindayTheme.colors.veil
    val couleurCadre = FindayTheme.colors.onPhoto
    Canvas(modifier) {
        val cote = size.minDimension * 0.68f
        val gauche = (size.width - cote) / 2f
        val haut = (size.height - cote) / 2.4f
        val coin = 28.dp.toPx()
        // Voile autour du cadre pour guider le regard.
        val voile = couleurVoile.copy(alpha = 0.45f)
        drawRect(voile, Offset.Zero, Size(size.width, haut))
        drawRect(voile, Offset(0f, haut + cote), Size(size.width, size.height - haut - cote))
        drawRect(voile, Offset(0f, haut), Size(gauche, cote))
        drawRect(voile, Offset(gauche + cote, haut), Size(size.width - gauche - cote, cote))
        drawRoundRect(
            color = couleurCadre,
            topLeft = Offset(gauche, haut),
            size = Size(cote, cote),
            cornerRadius = CornerRadius(coin, coin),
            style = Stroke(width = 4.dp.toPx()),
        )
        val y = haut + cote * balayage
        drawLine(accent.copy(alpha = 0.8f), Offset(gauche + coin, y), Offset(gauche + cote - coin, y), strokeWidth = 3.dp.toPx())
    }
}

/** « Mon QR code » : la fiche « Moi » du téléphone, sinon un contact au choix. */
@Composable
private fun MonQr() {
    val context = LocalContext.current
    val c = context.app
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val lecture = rememberPermissionState(Perms.CONTACTS_READ)
    var charge by remember { mutableStateOf(false) }
    var fiche by remember { mutableStateOf<ContactDetail?>(null) }
    var choisi by remember { mutableStateOf<ContactDetail?>(null) }
    val tous by c.contacts.contacts.collectAsStateWithLifecycle()

    LaunchedEffect(lecture.granted) {
        if (!lecture.granted) return@LaunchedEffect
        fiche = c.contacts.profile()
        charge = true
    }
    // Un contact choisi dans la liste : le retour ramène à la liste, comme « Choisir un autre contact ».
    BackHandler(enabled = choisi != null) { choisi = null }

    when {
        !lecture.granted -> PermissionRequest(
            icon = Icons.Rounded.QrCode2,
            title = stringResource(R.string.perm_contacts_title),
            text = stringResource(R.string.perm_contacts_text),
            state = lecture,
        )
        !charge -> FullScreenLoader()
        else -> {
            val affiche = choisi ?: fiche
            if (affiche != null) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    QrCard(affiche)
                    if (choisi != null) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { choisi = null }) { Text(stringResource(R.string.contact_qr_pick_other)) }
                    }
                }
            } else {
                // Pas de fiche « Moi » : on choisit le contact à partager.
                val liste = tous.orEmpty()
                if (liste.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyState(icon = Icons.Rounded.QrCode2, title = stringResource(R.string.contact_qr_no_profile))
                    }
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        item(key = "intro") {
                            Text(
                                stringResource(R.string.contact_qr_no_profile),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(20.dp),
                            )
                        }
                        items(liste, key = { it.id }) { contact ->
                            Column(Modifier.animateItem().revealOnScroll()) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            haptics.tap()
                                            // La fiche complète porte numéros et e-mails.
                                            scope.launch { choisi = c.contacts.detail(contact.id) }
                                        }
                                        .padding(horizontal = 20.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Avatar(contact.name, contact.avatarKey(), contact.photoUri, size = 40.dp)
                                    Spacer(Modifier.width(16.dp))
                                    Text(contact.name, style = MaterialTheme.typography.bodyLarge)
                                }
                                ListDivider(inset = true)
                            }
                        }
                    }
                }
            }
        }
    }
}
