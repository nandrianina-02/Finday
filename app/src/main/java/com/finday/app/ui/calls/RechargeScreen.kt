package com.finday.app.ui.calls

import android.Manifest
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import android.telephony.TelephonyManager
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.system.Perms
import com.finday.app.core.ui.Actions
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.PermissionRequest
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.ui.rememberPermissionState
import com.finday.app.core.util.Operator
import com.finday.app.core.util.Operators
import com.finday.app.data.recharge.CardColors
import com.finday.app.data.recharge.CardReader
import com.finday.app.data.recharge.RechargeCode
import com.finday.app.data.recharge.StableReading
import com.finday.app.data.sim.Sim
import com.finday.app.ui.navigation.LocalNavigator
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Zone lue, en fractions de l'aperçu : une bande horizontale, là où se trouve le code gratté. */
private const val CADRE_GAUCHE = 0.07f
private const val CADRE_LARGEUR = 0.86f
private const val CADRE_HAUT = 0.36f
private const val CADRE_HAUTEUR = 0.14f

private sealed interface Etat {
    data object Lecture : Etat
    data class Envoi(val code: String, val operateur: Operator?) : Etat
    data class Reponse(val code: String, val texte: String) : Etat
}

/**
 * Recharge par carte à gratter : la caméra lit le code dans le cadre, puis
 * Finday compose la demande de recharge de l'opérateur, en arrière-plan.
 *
 * Seule la bande du cadre est lue, pour ne pas confondre le code avec le
 * numéro de série de la carte. Comme l'envoi part sans confirmation (choix
 * de l'utilisateur), le code doit être lu trois fois à l'identique. Le code
 * n'est ni enregistré ni journalisé (CDC 17).
 */
@SuppressLint("MissingPermission")
@Composable
fun RechargeScreen() {
    val context = LocalContext.current
    val c = context.app
    val nav = LocalNavigator.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current
    val settings by c.prefs.settings.collectAsStateWithLifecycle(Settings())
    val sims by c.sims.sims.collectAsStateWithLifecycle()
    val camera = rememberPermissionState(arrayOf(Manifest.permission.CAMERA))
    val appel = rememberPermissionState(arrayOf(Manifest.permission.CALL_PHONE))

    var etat by remember { mutableStateOf<Etat>(Etat.Lecture) }
    var lampe by remember { mutableStateOf(false) }
    var cameraActive by remember { mutableStateOf<Camera?>(null) }
    // Format à demander quand l'opérateur n'a pas encore de format enregistré.
    var formatPour by remember { mutableStateOf<Pair<String, Operator>?>(null) }
    var choixOperateur by remember { mutableStateOf<String?>(null) }
    val tailleVue = remember { AtomicReference(Size.Zero) }
    val analyse = remember { AtomicBoolean(true) }

    // L'autorisation d'appeler sert à composer la recharge : demandée dès l'ouverture,
    // pour que l'envoi parte sans interruption une fois le code lu.
    LaunchedEffect(camera.granted) { if (camera.granted && !appel.granted) appel.request() }

    fun simPour(op: Operator?): Sim? {
        if (op != null) {
            sims.firstOrNull { Operators.ofCarrierName(it.carrier) == op || Operators.ofCarrierName(it.label) == op }?.let { return it }
        }
        return c.sims.byAccountId(settings.callAccountId) ?: sims.firstOrNull()
    }

    fun operateurDe(sim: Sim?): Operator? =
        sim?.let { Operators.ofCarrierName(it.carrier) ?: Operators.ofCarrierName(it.label) }

    fun format(op: Operator): String = when (op) {
        Operator.YAS -> settings.rechargeYas
        Operator.ORANGE -> settings.rechargeOrange
        Operator.AIRTEL -> settings.rechargeAirtel
        else -> ""
    }

    fun envoyer(code: String, op: Operator) {
        val modele = format(op)
        if (!RechargeCode.isValidTemplate(modele)) {
            formatPour = code to op
            return
        }
        if (!appel.granted) {
            appel.request()
            return
        }
        val sim = simPour(op)
        val ussd = RechargeCode.ussd(modele, code)
        if (!RechargeCode.isUssd(modele)) {
            // Recharge par appel (Orange : 202 suivi du code) : l'appel part tout seul.
            haptics.confirm()
            Actions.placeCall(context, ussd, sim?.account)
            etat = Etat.Reponse(code, context.getString(R.string.recharge_call_started))
            return
        }
        etat = Etat.Envoi(code, op)
        val base = context.getSystemService(TelephonyManager::class.java)
        val tm = if (sim != null) base?.createForSubscriptionId(sim.subscriptionId) else base
        if (tm == null) {
            Actions.placeCall(context, ussd, sim?.account)
            return
        }
        runCatching {
            tm.sendUssdRequest(
                ussd,
                object : TelephonyManager.UssdResponseCallback() {
                    override fun onReceiveUssdResponse(t: TelephonyManager, request: String, response: CharSequence) {
                        haptics.confirm()
                        etat = Etat.Reponse(code, response.toString())
                    }

                    override fun onReceiveUssdResponseFailed(t: TelephonyManager, request: String, failureCode: Int) {
                        // Pas de réponse lisible : la session d'Android affiche la réponse elle-même.
                        Actions.placeCall(context, ussd, sim?.account)
                        etat = Etat.Reponse(code, context.getString(R.string.recharge_opened_menu))
                    }
                },
                Handler(Looper.getMainLooper()),
            )
        }.onFailure {
            Actions.placeCall(context, ussd, sim?.account)
            etat = Etat.Reponse(code, context.getString(R.string.recharge_opened_menu))
        }
    }

    fun codeLu(code: String, marque: Operator?) {
        haptics.confirm()
        val op = marque ?: operateurDe(simPour(null))
        if (op == null) choixOperateur = code else envoyer(code, op)
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            !camera.granted -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                PermissionRequest(
                    icon = Icons.Rounded.PhotoCamera,
                    title = stringResource(R.string.recharge_camera_title),
                    text = stringResource(R.string.recharge_camera_text),
                    state = camera,
                )
            }
            else -> {
                AndroidView(
                    modifier = Modifier.fillMaxSize().onSizeChanged { tailleVue.set(Size(it.width.toFloat(), it.height.toFloat())) },
                    factory = { ctx -> PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } },
                    update = { vue ->
                        if (vue.tag == null) {
                            vue.tag = true
                            val fournisseur = ProcessCameraProvider.getInstance(context)
                            fournisseur.addListener({
                                val p = runCatching { fournisseur.get() }.getOrNull() ?: return@addListener
                                val apercu = Preview.Builder().build().also { it.setSurfaceProvider(vue.surfaceProvider) }
                                val lecteur = CardReader(context)
                                val stable = StableReading(3)
                                val executeur = Executors.newSingleThreadExecutor()
                                var dernier = 0L
                                val analyseur = ImageAnalysis.Builder()
                                    // 1280 x 720 : par défaut CameraX analyse en 640 x 480, trop flou
                                    // pour des chiffres imprimés petits.
                                    .setResolutionSelector(
                                        ResolutionSelector.Builder()
                                            .setResolutionStrategy(
                                                ResolutionStrategy(
                                                    android.util.Size(1280, 720),
                                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                                ),
                                            )
                                            .build(),
                                    )
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                analyseur.setAnalyzer(executeur) { image ->
                                    try {
                                        val maintenant = System.currentTimeMillis()
                                        if (!analyse.get() || maintenant - dernier < 150) return@setAnalyzer
                                        dernier = maintenant
                                        if (!lecteur.open()) return@setAnalyzer
                                        val brute = image.toBitmap()
                                        val droite = tourner(brute, image.imageInfo.rotationDegrees)
                                        val zone = zoneDuCadre(droite, tailleVue.get()) ?: return@setAnalyzer
                                        val code = stable.offer(RechargeCode.extract(lecteur.readDigits(zone)))
                                        if (code != null && analyse.compareAndSet(true, false)) {
                                            // Chemin rapide : couleur de la carte et longueur du code concordent
                                            // (Airtel, Yas), sans lire le texte, qui est la partie la plus lente.
                                            // Sinon une lecture du texte libre (nom, format de recharge imprimé),
                                            // puis la couleur à défaut : la carte Yas ne porte aucun nom.
                                            val petite = reduire(droite)
                                            val couleur = couleurDe(petite)
                                            val marque = RechargeCode.brandFromColorAndLength(couleur, code.length)
                                                ?: RechargeCode.brandOf(lecteur.readText(petite))
                                                ?: couleur
                                            stable.reset()
                                            ContextCompat.getMainExecutor(context).execute { codeLu(code, marque) }
                                        }
                                    } catch (_: Throwable) {
                                        // Une image illisible ne doit jamais arrêter la lecture.
                                    } finally {
                                        image.close()
                                    }
                                }
                                runCatching {
                                    p.unbindAll()
                                    cameraActive = p.bindToLifecycle(lifecycle, CameraSelector.DEFAULT_BACK_CAMERA, apercu, analyseur)
                                }
                            }, ContextCompat.getMainExecutor(context))
                        }
                    },
                )
                Viseur(lecture = etat == Etat.Lecture)
            }
        }

        // Barre du haut : retour, titre, lampe.
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { nav.back() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back), tint = Color.White)
            }
            Text(
                stringResource(R.string.recharge_title),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (camera.granted) {
                IconButton(onClick = {
                    lampe = !lampe
                    haptics.tap()
                    cameraActive?.cameraControl?.enableTorch(lampe)
                }) {
                    Icon(
                        if (lampe) Icons.Rounded.FlashlightOff else Icons.Rounded.FlashlightOn,
                        stringResource(R.string.recharge_torch),
                        tint = Color.White,
                    )
                }
            }
        }

        // Panneau du bas : consigne, puis code lu et réponse de l'opérateur.
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
        ) {
            Column(
                Modifier.navigationBarsPadding().padding(horizontal = 24.dp, vertical = 20.dp).heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when (val e = etat) {
                    Etat.Lecture -> {
                        Text(stringResource(R.string.recharge_hint), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.recharge_privacy),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                    is Etat.Envoi -> {
                        CodeAffiche(e.code)
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FindayLoader(size = 24.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(R.string.recharge_sending, e.operateur?.label.orEmpty()), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    is Etat.Reponse -> {
                        CodeAffiche(e.code)
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(stringResource(R.string.recharge_response), style = MaterialTheme.typography.titleSmall)
                                Text(e.texte, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = {
                            haptics.tap()
                            etat = Etat.Lecture
                            analyse.set(true)
                        }) { Text(stringResource(R.string.recharge_again)) }
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { runCatching { cameraActive?.cameraControl?.enableTorch(false) } }
    }

    // Opérateur introuvable (carte sans marque lisible, SIM inconnue) : on le demande.
    choixOperateur?.let { code ->
        AlertDialog(
            onDismissRequest = { choixOperateur = null; etat = Etat.Lecture; analyse.set(true) },
            title = { Text(stringResource(R.string.recharge_pick_operator)) },
            text = {
                Column {
                    listOf(Operator.YAS, Operator.ORANGE, Operator.AIRTEL).forEach { op ->
                        Text(
                            op.label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clickable {
                                choixOperateur = null
                                envoyer(code, op)
                            }.padding(vertical = 14.dp),
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choixOperateur = null; etat = Etat.Lecture; analyse.set(true) }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    // Premier usage pour un opérateur : son format de recharge, enregistré pour la suite.
    formatPour?.let { (code, op) ->
        var saisie by remember(op) { mutableStateOf(format(op).ifBlank { "" }) }
        val valide = RechargeCode.isValidTemplate(saisie)
        AlertDialog(
            onDismissRequest = { formatPour = null; etat = Etat.Lecture; analyse.set(true) },
            title = { Text(stringResource(R.string.recharge_format_title, op.label)) },
            text = {
                Column {
                    Text(stringResource(R.string.recharge_format_text, op.label))
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = saisie,
                        onValueChange = { saisie = it.trim() },
                        singleLine = true,
                        placeholder = { Text("*000*{code}#") },
                        isError = saisie.isNotEmpty() && !valide,
                        supportingText = { if (saisie.isNotEmpty() && !valide) Text(stringResource(R.string.recharge_format_invalid)) },
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = valide, onClick = {
                    scope.launch {
                        when (op) {
                            Operator.YAS -> c.prefs.setRechargeYas(saisie)
                            Operator.ORANGE -> c.prefs.setRechargeOrange(saisie)
                            Operator.AIRTEL -> c.prefs.setRechargeAirtel(saisie)
                            else -> Unit
                        }
                        formatPour = null
                        // Le réglage vient d'être écrit : on compose directement avec la saisie.
                        envoyerAvec(context, saisie, code, simPour(op), onEtat = { etat = it }, onReponse = { etat = Etat.Reponse(code, it) })
                    }
                }) { Text(stringResource(R.string.recharge_format_save)) }
            },
            dismissButton = { TextButton(onClick = { formatPour = null; etat = Etat.Lecture; analyse.set(true) }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

/** Envoi direct avec un format donné (juste après sa première saisie). */
@SuppressLint("MissingPermission")
private fun envoyerAvec(
    context: android.content.Context,
    modele: String,
    code: String,
    sim: Sim?,
    onEtat: (Etat) -> Unit,
    onReponse: (String) -> Unit,
) {
    val ussd = RechargeCode.ussd(modele, code)
    if (!RechargeCode.isUssd(modele)) {
        Actions.placeCall(context, ussd, sim?.account)
        onReponse(context.getString(R.string.recharge_call_started))
        return
    }
    onEtat(Etat.Envoi(code, null))
    val base = context.getSystemService(TelephonyManager::class.java)
    val tm = if (sim != null) base?.createForSubscriptionId(sim.subscriptionId) else base
    val repli = {
        Actions.placeCall(context, ussd, sim?.account)
        onReponse(context.getString(R.string.recharge_opened_menu))
    }
    if (tm == null || !Perms.granted(context, Manifest.permission.CALL_PHONE)) {
        repli()
        return
    }
    runCatching {
        tm.sendUssdRequest(
            ussd,
            object : TelephonyManager.UssdResponseCallback() {
                override fun onReceiveUssdResponse(t: TelephonyManager, request: String, response: CharSequence) {
                    onReponse(response.toString())
                }

                override fun onReceiveUssdResponseFailed(t: TelephonyManager, request: String, failureCode: Int) {
                    repli()
                }
            },
            Handler(Looper.getMainLooper()),
        )
    }.onFailure { repli() }
}

/** Code lu, en groupes de quatre chiffres, grand et lisible. */
@Composable
private fun CodeAffiche(code: String) {
    Text(stringResource(R.string.recharge_found), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    Text(
        code.chunked(4).joinToString(" "),
        style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum", letterSpacing = 1.sp),
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
    )
}

/** Masque sombre autour du cadre de lecture, avec un trait qui balaie lentement. */
@Composable
private fun Viseur(lecture: Boolean) {
    val t = rememberInfiniteTransition(label = "viseur")
    val p = t.animateFloat(0f, 1f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "balayage")
    val accent = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxSize()) {
        val l = size.width * CADRE_GAUCHE
        val h = size.height * CADRE_HAUT
        val w = size.width * CADRE_LARGEUR
        val ht = size.height * CADRE_HAUTEUR
        val voile = Color.Black.copy(alpha = 0.55f)
        drawRect(voile, Offset.Zero, Size(size.width, h))
        drawRect(voile, Offset(0f, h + ht), Size(size.width, size.height - h - ht))
        drawRect(voile, Offset(0f, h), Size(l, ht))
        drawRect(voile, Offset(l + w, h), Size(size.width - l - w, ht))
        drawRoundRect(
            color = if (lecture) Color.White else accent,
            topLeft = Offset(l, h),
            size = Size(w, ht),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(18f, 18f),
            style = Stroke(width = 5f),
        )
        if (lecture) {
            val y = h + ht * p.value
            drawLine(accent.copy(alpha = 0.8f), Offset(l + 12f, y), Offset(l + w - 12f, y), strokeWidth = 3f)
        }
    }
}

private fun tourner(source: Bitmap, degres: Int): Bitmap {
    if (degres == 0) return source
    val m = Matrix().apply { postRotate(degres.toFloat()) }
    return Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
}

private fun reduire(source: Bitmap): Bitmap {
    val echelle = 900f / maxOf(source.width, source.height)
    if (echelle >= 1f) return source
    return Bitmap.createScaledBitmap(source, (source.width * echelle).toInt(), (source.height * echelle).toInt(), true)
}

/** Opérateur d'après la couleur dominante de la carte (rouge Airtel, jaune Yas), sur une vignette. */
private fun couleurDe(source: Bitmap): Operator? {
    val l = 64
    val h = (source.height * l / source.width.coerceAtLeast(1)).coerceAtLeast(1)
    val vignette = Bitmap.createScaledBitmap(source, l, h, true)
    val pixels = IntArray(l * h)
    vignette.getPixels(pixels, 0, l, 0, 0, l, h)
    return CardColors.brandOf(pixels)
}

/**
 * Découpe dans l'image la bande visible dans le cadre. L'aperçu remplit
 * l'écran en rognant l'image (FILL_CENTER) : on applique le même calcul.
 */
private fun zoneDuCadre(image: Bitmap, vue: Size): Bitmap? {
    if (vue.width <= 0f || vue.height <= 0f) return null
    val echelle = maxOf(vue.width / image.width, vue.height / image.height)
    val dx = (vue.width - image.width * echelle) / 2f
    val dy = (vue.height - image.height * echelle) / 2f
    val x = ((vue.width * CADRE_GAUCHE - dx) / echelle).toInt().coerceIn(0, image.width - 1)
    val y = ((vue.height * CADRE_HAUT - dy) / echelle).toInt().coerceIn(0, image.height - 1)
    val w = (vue.width * CADRE_LARGEUR / echelle).toInt().coerceIn(1, image.width - x)
    val h = (vue.height * CADRE_HAUTEUR / echelle).toInt().coerceIn(1, image.height - y)
    return Bitmap.createBitmap(image, x, y, w, h)
}
